package mi.tiktokmi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** Explicit, cancellable record jobs. Nothing resumes automatically after process death. */
final class LabJobs {
    static final class Failure extends IOException {Failure(String message){super(message);}}
    static final class Control {
        volatile boolean cancelled;volatile HttpsURLConnection connection;volatile Thread thread;
        final long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(20);
        void check()throws Failure{if(cancelled||Thread.currentThread().isInterrupted())throw new Failure("已取消；已完成的字幕会保留");if(System.nanoTime()>deadline)throw new Failure("任务超时；已完成的字幕会保留，请手动重试");}
        synchronized void attach(HttpsURLConnection c)throws Failure{check();connection=c;}
        synchronized void detach(HttpsURLConnection c){if(connection==c)connection=null;}
        void cancel(){cancelled=true;Thread t=thread;if(t!=null)t.interrupt();HttpsURLConnection c=connection;if(c!=null)DISCONNECT.execute(c::disconnect);}
    }
    private static final ThreadFactory THREADS=r->{Thread t=new Thread(r,"mi-lab-worker");t.setDaemon(true);return t;};
    private static final ThreadPoolExecutor WORKERS=new ThreadPoolExecutor(2,2,30,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(6),THREADS,new ThreadPoolExecutor.AbortPolicy());
    private static final ThreadPoolExecutor DISCONNECT=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8),THREADS,new ThreadPoolExecutor.DiscardPolicy());
    private static final LinkedHashMap<String,Job> JOBS=new LinkedHashMap<>();
    private static final Set<Runnable> LISTENERS=new CopyOnWriteArraySet<>();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static final class Job {final LabRecord snapshot;final String kind;final Control ctl=new Control();volatile String status="等待处理";volatile int progress;volatile boolean busy=true;Job(LabRecord r,String kind){snapshot=r.copy();this.kind=kind;}}
    private interface Action {void run(Context context,Job job)throws Exception;}
    static void addListener(Runnable listener){if(listener!=null)LISTENERS.add(listener);}
    static void removeListener(Runnable listener){LISTENERS.remove(listener);}
    private static void changed(){MAIN.post(()->{for(Runnable listener:LISTENERS)try{listener.run();}catch(Exception ignored){}});}
    static synchronized boolean busy(LabRecord record){Job j=JOBS.get(record.key());return j!=null&&j.busy;}
    static synchronized boolean anyBusy(){for(Job j:JOBS.values())if(j.busy)return true;return false;}
    static synchronized String status(LabRecord record){Job j=JOBS.get(record.key());return j==null?"":j.status;}
    static synchronized int progress(LabRecord record){Job j=JOBS.get(record.key());return j==null?0:j.progress;}
    static synchronized String kind(LabRecord record){Job j=JOBS.get(record.key());return j==null?"":j.kind;}
    static void cancel(LabRecord record){Job j;synchronized(LabJobs.class){j=JOBS.get(record.key());if(j==null||!j.busy)return;j.status="正在取消";}j.ctl.cancel();changed();}
    static void generate(Context context,LabRecord record){start(context,record,"subtitles",(c,j)->{ensureSubtitles(c,j);});}
    static void summarize(Context context,LabRecord record,boolean visual){start(context,record,visual?"visual":"summary",(c,j)->analyze(c,j,null,visual));}
    static void ask(Context context,LabRecord record,String question,boolean visual){
        final String q=question==null?"":question.trim();if(q.isEmpty()||q.length()>4000)return;
        start(context,record,"question",(c,j)->analyze(c,j,q,visual));
    }
    static void download(Context context,LabRecord record){start(context,record,"download",(c,j)->{
        LabRecord current=LabStore.remember(c,j.snapshot);File saved=LabStore.video(c,current);if(saved.isFile()&&saved.length()>0)return;
        stage(j,"正在保存离线视频",5);File source=media(c,current,j),part=new File(saved.getParentFile(),"video.part");
        try{copy(source,part,j.ctl);j.ctl.check();if(!part.renameTo(saved))throw new Failure("无法保存离线视频，请检查可用空间");}finally{part.delete();}
    });}
    private static void start(Context context,LabRecord record,String kind,Action action){
        if(context==null||record==null||record.scope==null||record.scope.isEmpty()||record.id==null||record.id.isEmpty())return;
        final Context app=context.getApplicationContext();final Job job;
        synchronized(LabJobs.class){Job old=JOBS.get(record.key());if(old!=null&&old.busy)return;job=new Job(record,kind);JOBS.remove(record.key());JOBS.put(record.key(),job);trim();}
        try{WORKERS.execute(()->{
            job.ctl.thread=Thread.currentThread();
            try{job.ctl.check();LabStore.remember(app,job.snapshot);LabStore.update(app,job.snapshot.scope,job.snapshot.id,r->r.error="");action.run(app,job);job.ctl.check();job.status="已完成";job.progress=100;}
            catch(Exception e){String message=job.ctl.cancelled?"已取消；已完成的字幕会保留":e instanceof Failure?e.getMessage():"处理失败，请检查网络、模型和可用空间后重试；已完成字幕会保留";job.status=message;try{LabStore.update(app,job.snapshot.scope,job.snapshot.id,r->r.error=message);}catch(Exception ignored){}}
            finally{job.ctl.thread=null;job.busy=false;Thread.interrupted();changed();}
        });}catch(RejectedExecutionException e){job.status="任务队列已满，请稍后重试";job.busy=false;}
        changed();
    }
    private static void trim(){Iterator<Job> iterator=JOBS.values().iterator();while(JOBS.size()>32&&iterator.hasNext()){if(!iterator.next().busy)iterator.remove();}}
    private static void stage(Job job,String status,int progress)throws Failure{job.ctl.check();job.status=status;job.progress=progress;changed();}
    private static LabRecord current(Context c,Job j){return LabStore.get(c,j.snapshot.scope,j.snapshot.id);}
    private static LabOpenAi client(Context c,Job j)throws Exception{return new LabOpenAi(LabConfig.key(c),LabConfig.model(c),j.ctl);}
    private static LabRecord ensureSubtitles(Context c,Job job)throws Exception{
        LabRecord record=current(c,job);
        if(record.asrModel.isEmpty()&&!record.cues.isEmpty())record=LabStore.update(c,record.scope,record.id,r->r.asrModel="segments".equals(r.timing)?"whisper-1":"gpt-transcribe");
        if(record.bilingualComplete())return record;
        LabOpenAi ai=client(c,job);
        if(!record.transcriptionComplete){
            String configured="gpt-transcribe".equals(LabConfig.transcriber(c))?"gpt-transcribe":"whisper-1";
            String engine="gpt-transcribe".equals(record.asrModel)||"whisper-1".equals(record.asrModel)?record.asrModel:configured;
            final String initialEngine=engine;
            if(!engine.equals(record.asrModel))record=LabStore.update(c,record.scope,record.id,r->{r.asrModel=initialEngine;r.timing="whisper-1".equals(initialEngine)?"segments":"chunks";});
            stage(job,"正在读取视频原始音轨",5);File file=media(c,record,job);File work=LabStore.work(c,record);LabAudio.Audio audio=LabAudio.decode(file,work,job.ctl);
            job.ctl.check();
            if(!audio.hash.equals(record.mediaHash)){
                if(!record.mediaHash.isEmpty())engine=configured;
                final String selectedEngine=engine;
                record=LabStore.update(c,record.scope,record.id,r->{r.cues.clear();r.transcript="";r.transcriptionComplete=false;r.mediaHash=audio.hash;r.summary="";r.visualSummary="";r.messages.clear();r.durationMs=Math.max(r.durationMs,audio.duration);r.asrModel=selectedEngine;r.timing="whisper-1".equals(selectedEngine)?"segments":"chunks";});
            }
            if("whisper-1".equals(engine)){
                stage(job,"Whisper 正在识别原始音轨",15);File whole=LabAudio.fullWav(audio,work,job.ctl);
                List<LabCue> cues=ai.transcribeWhisper(whole,audio.chunks.get(0).startMs,(whole.length()-44)/32.0);job.ctl.check();
                record=LabStore.update(c,record.scope,record.id,r->{r.cues=new ArrayList<>(cues);r.transcript=transcript(r.cues);r.transcriptionComplete=true;r.timing="segments";});changed();
            }else{
                Set<Integer> completed=new HashSet<>();for(LabCue cue:record.cues)completed.add(cue.id);
                for(LabAudio.Chunk chunk:audio.chunks){
                    if(completed.contains(chunk.id))continue;
                    stage(job,"正在生成原文字幕 "+(chunk.id+1)+"/"+audio.chunks.size(),10+chunk.id*45/audio.chunks.size());
                    String text=ai.transcribe(chunk.file);job.ctl.check();
                    LabStore.update(c,record.scope,record.id,r->{r.cues.add(new LabCue(chunk.id,chunk.startMs,chunk.endMs,text,""));Collections.sort(r.cues,(a,b)->Integer.compare(a.id,b.id));});changed();
                }
                record=LabStore.update(c,record.scope,record.id,r->{r.transcript=transcript(r.cues);r.transcriptionComplete=true;r.timing="chunks";});changed();
            }
        }
        if(!record.hasSubtitles())throw new Failure("未识别到语音，已保留音轨检查点；此视频无法生成语音字幕");
        while(!record.bilingualComplete()){
            List<LabCue> batch=new ArrayList<>();int chars=0;
            for(LabCue cue:record.cues){if(!cue.translation.trim().isEmpty())continue;if(batch.size()>=12||(!batch.isEmpty()&&chars+cue.text.length()>16000))break;batch.add(new LabCue(cue.id,cue.startMs,cue.endMs,cue.text,cue.translation));chars+=cue.text.length();}
            if(batch.isEmpty())throw new Failure("字幕状态不完整，请重试");
            int done=0;for(LabCue cue:record.cues)if(!cue.translation.trim().isEmpty())done++;
            stage(job,"正在翻译字幕 "+done+"/"+record.cues.size(),55+done*35/Math.max(1,record.cues.size()));
            Map<Integer,String> translated=ai.translate(batch);job.ctl.check();
            record=LabStore.update(c,record.scope,record.id,r->{for(LabCue cue:r.cues){String text=translated.get(cue.id);if(text!=null&&cue.translation.trim().isEmpty())cue.translation=text;}});changed();
        }
        return record;
    }
    private static String transcript(List<LabCue> cues){StringBuilder text=new StringBuilder();for(LabCue cue:cues)if(!cue.text.isEmpty()){if(text.length()>0)text.append('\n');text.append(cue.text);}return text.toString();}
    private static void analyze(Context c,Job job,String question,boolean visual)throws Exception{
        // Every entry point shares the persisted subtitle state and its partial checkpoints.
        LabRecord record=ensureSubtitles(c,job);job.ctl.check();
        if(!record.bilingualComplete())throw new Failure("双语字幕尚未完成，请重试");
        String fingerprint=fingerprint(record,LabConfig.model(c),visual);File marker=new File(LabStore.directory(c,record.scope,record.id),visual?"visual-input.sha256":"summary-input.sha256");
        String cached=visual?record.visualSummary:record.summary;
        if(question==null&&!cached.isEmpty()&&marker.isFile()&&marker.length()<256&&fingerprint.equals(new String(LabAudio.read(marker,256),"UTF-8")))return;
        org.json.JSONArray frames=null;if(visual){stage(job,"正在抽取视频画面",91);frames=LabAudio.frames(media(c,record,job),record.durationMs,job.ctl);}
        stage(job,question==null?"正在生成解读":"正在回答追问",95);String answer=client(c,job).analyze(record,question,frames);job.ctl.check();
        if(question!=null){LabStore.update(c,record.scope,record.id,r->{r.messages.add(new LabRecord.Message("user",question));r.messages.add(new LabRecord.Message("assistant",answer));while(r.messages.size()>80)r.messages.remove(0);});}
        else{
            marker.delete();LabStore.update(c,record.scope,record.id,r->{if(visual)r.visualSummary=answer;else r.summary=answer;});
            try(OutputStream out=new FileOutputStream(marker)){out.write(fingerprint.getBytes("UTF-8"));}
        }
        changed();
    }
    private static String fingerprint(LabRecord record,String model,boolean visual)throws Exception{
        MessageDigest hash=MessageDigest.getInstance("SHA-256");hash.update(("v1\n"+model+"\n"+visual+"\n"+record.mediaHash+"\n"+record.title).getBytes("UTF-8"));
        for(LabCue cue:record.cues)hash.update(("\n"+cue.id+":"+cue.startMs+":"+cue.endMs+":"+cue.text+"\n"+cue.translation).getBytes("UTF-8"));
        StringBuilder text=new StringBuilder();for(byte b:hash.digest())text.append(String.format(Locale.US,"%02x",b&255));return text.toString();
    }
    private static File media(Context c,LabRecord record,Job job)throws Exception{
        File saved=LabStore.video(c,record);if(saved.isFile()&&saved.length()>0)return saved;
        File work=LabStore.work(c,record),cached=new File(work,"source.mp4");if(cached.isFile()&&cached.length()>0&&cached.length()<=320L*1024*1024)return cached;
        List<String> sources=new ArrayList<>(record.sources);if(sources.isEmpty())throw new Failure("视频地址不可用，请回到原视频后重试");
        File part=new File(work,"source.part");
        try{
            for(int i=0;i<Math.min(8,sources.size());i++){
                job.ctl.check();try{fetch(sources.get(i),part,job);job.ctl.check();if(!part.renameTo(cached))throw new Failure("无法缓存原始视频，请检查可用空间");return cached;}
                catch(Exception e){part.delete();job.ctl.check();}
            }
        }finally{part.delete();}
        throw new Failure("视频下载失败或地址已过期，请回到原视频后重试");
    }
    private static URL safeUrl(String value)throws Exception{
        URL u=new URL(value);if(!"https".equalsIgnoreCase(u.getProtocol())||u.getHost().isEmpty()||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))throw new IOException();return u;
    }
    private static void fetch(String value,File target,Job job)throws Exception{
        URL url=safeUrl(value);long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(3);
        for(int redirect=0;redirect<=5;redirect++){
            job.ctl.check();HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
            try{
                job.ctl.attach(connection);connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(20000);connection.setRequestProperty("Accept","video/*,application/octet-stream;q=0.9,*/*;q=0.1");
                int status=connection.getResponseCode();if(status==301||status==302||status==303||status==307||status==308){String location=connection.getHeaderField("Location");if(location==null)throw new IOException();url=safeUrl(new URL(url,location).toString());continue;}
                if(status!=200)throw new IOException();long length=connection.getContentLengthLong();if(length>320L*1024*1024)throw new Failure("视频超过 320 MB 限制");String type=connection.getContentType();if(type!=null&&(type.startsWith("text/")||type.contains("json")))throw new IOException();
                long total=0;try(InputStream in=connection.getInputStream();OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] buffer=new byte[32768];int n;while((n=in.read(buffer))!=-1){job.ctl.check();if(System.nanoTime()>deadline)throw new IOException();total+=n;if(total>320L*1024*1024)throw new Failure("视频超过 320 MB 限制");out.write(buffer,0,n);}}
                if(total==0||(length>=0&&total!=length))throw new IOException();return;
            }finally{job.ctl.detach(connection);connection.disconnect();}
        }
        throw new IOException();
    }
    private static void copy(File source,File target,Control ctl)throws Exception{
        try(InputStream in=new FileInputStream(source);OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){ctl.check();out.write(b,0,n);}}
    }
}
