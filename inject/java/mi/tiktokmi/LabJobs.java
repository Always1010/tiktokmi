package mi.tiktokmi;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.util.*;
import java.util.concurrent.*;

/** Explicit, cancellable record jobs. Nothing resumes automatically after process death. */
final class LabJobs {
    static final class Failure extends IOException {Failure(String message){super(message);}}
    static final class Control {
        volatile boolean cancelled;volatile HttpsURLConnection connection;volatile Thread thread;
        void check()throws Failure{if(cancelled||Thread.currentThread().isInterrupted())throw new Failure("已取消；已完成的字幕会保留");}
        synchronized void attach(HttpsURLConnection c)throws Failure{check();connection=c;}
        synchronized void detach(HttpsURLConnection c){if(connection==c)connection=null;}
        synchronized void finished(){thread=null;}
        synchronized void cancel(){cancelled=true;Thread t=thread;if(t!=null)t.interrupt();HttpsURLConnection c=connection;if(c!=null)DISCONNECT.execute(c::disconnect);}
    }
    private static final int PARALLEL=2,MAX_JOBS=PARALLEL+6;
    private static final ThreadFactory THREADS=r->{Thread t=new Thread(r,"mi-lab-worker");t.setDaemon(true);return t;};
    // Admission also counts dependencies. A finishing worker can enqueue its
    // successor before returning its own executor slot.
    private static final ThreadPoolExecutor WORKERS=new ThreadPoolExecutor(PARALLEL,PARALLEL,30,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(MAX_JOBS),THREADS,new ThreadPoolExecutor.AbortPolicy());
    private static final ThreadPoolExecutor DISCONNECT=new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8),THREADS,new ThreadPoolExecutor.DiscardPolicy());
    private static final LinkedHashMap<String,Job> JOBS=new LinkedHashMap<>();
    private static final Set<Runnable> LISTENERS=new CopyOnWriteArraySet<>();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static long nextTicket;
    enum State { WAITING, DEPENDENT, RUNNING, CANCELLING, SUCCEEDED, FAILED, CANCELLED }
    static final class Task {
        final long ticket;
        final String scope,id,title,kind,status;
        final State state;
        final int progress,position;
        final boolean busy;
        Task(Job job,int position){
            ticket=job.ticket;scope=job.snapshot.scope;id=job.snapshot.id;title=job.snapshot.title;
            kind=job.kind;status=job.status;state=job.state;progress=job.progress;busy=job.busy;this.position=position;
        }
        LabRecord record(){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.title=title;return r;}
    }
    private static final class Job implements Runnable {
        final long ticket=++nextTicket;
        final Context context;
        String credential="",credentialFailure="";
        final String transcriber;
        final LabAiConfig.Snapshot config;
        final boolean sentenceTranslation;
        final LabRecord snapshot;
        final String kind;
        final Control ctl=new Control();
        LabOpenAi ai;
        Action action;
        Job next;
        volatile State state=State.WAITING;
        volatile String status="等待处理";
        volatile int progress;
        volatile boolean busy=true;
        Job(Context c,LabRecord r,String kind){
            context=c;
            snapshot=r.copy();this.kind=kind;config=LabAiConfig.load(c).copy();transcriber=LabConfig.transcriber(c);
            sentenceTranslation=LabConfig.prefs(c).getBoolean("sentence_translation",true);
            if(!"download".equals(kind))try{credential=LabConfig.key(c);}catch(Exception e){credentialFailure="已保存密钥不可用，请重新保存 API 配置";}
        }
        @Override public void run(){runJob(this);}
    }
    private interface Action {void run(Context context,Job job)throws Exception;}
    static void addListener(Runnable listener){if(listener!=null)LISTENERS.add(listener);}
    static void removeListener(Runnable listener){LISTENERS.remove(listener);}
    private static void changed(){MAIN.post(()->{for(Runnable listener:LISTENERS)try{listener.run();}catch(Exception ignored){}});}
    static synchronized boolean busy(LabRecord record){Job j=JOBS.get(record.key());return j!=null&&j.busy;}
    static synchronized boolean anyBusy(String scope){for(Job j:JOBS.values())if(j.busy&&j.snapshot.scope.equals(scope))return true;return false;}
    static synchronized boolean anyBusy(){for(Job j:JOBS.values())if(j.busy)return true;return false;}
    static synchronized String status(LabRecord record){Job j=JOBS.get(record.key());return j==null?"":j.status+(j.next!=null&&j.next.busy?"；字幕完成后自动总结":"");}
    static synchronized int progress(LabRecord record){Job j=JOBS.get(record.key());return j==null?0:j.progress;}
    static synchronized String kind(LabRecord record){Job j=JOBS.get(record.key());return j==null?"":j.kind;}
    static synchronized boolean canSummarize(LabRecord record){
        Job j=JOBS.get(record.key());return j==null||!j.busy||canFollow(j);
    }
    private static boolean canFollow(Job job){return job.busy&&!job.ctl.cancelled&&("subtitles".equals(job.kind)||"sentence_translation".equals(job.kind))&&(job.next==null||!job.next.busy);}
    static synchronized List<Task> tasks(String scope){
        Map<Runnable,Integer> positions=new IdentityHashMap<>();int position=0;
        for(Runnable queued:WORKERS.getQueue())positions.put(queued,++position);
        List<Task> result=new ArrayList<>();
        for(Job j:JOBS.values())if(j.snapshot.scope.equals(scope)){
            result.add(new Task(j,positions.containsKey(j)?positions.get(j):0));
            if(j.next!=null)result.add(new Task(j.next,0));
        }
        return result;
    }
    static String activity(String scope){
        int running=0,waiting=0;
        for(Task t:tasks(scope))if(t.busy){if(t.state==State.RUNNING||t.state==State.CANCELLING)running++;else waiting++;}
        return "处理中 "+running+" · 等待中 "+waiting;
    }
    static void cancel(LabRecord record){
        synchronized(LabJobs.class){Job j=JOBS.get(record.key());if(j==null)return;cancelJob(j);}
        changed();
    }
    static void cancel(Task task){
        synchronized(LabJobs.class){
            Job j=JOBS.get(task.record().key());if(j==null)return;
            if(j.ticket==task.ticket)cancelJob(j);else if(j.next!=null&&j.next.ticket==task.ticket)cancelJob(j.next);
        }
        changed();
    }
    private static void cancelJob(Job job){
        if(job.next!=null)cancelJob(job.next);
        if(!job.busy)return;
        job.ctl.cancel();
        if(job.state==State.WAITING||job.state==State.DEPENDENT){
            WORKERS.remove(job);finish(job,State.CANCELLED,"已取消；已完成的字幕会保留");
        }else{job.state=State.CANCELLING;job.status="正在取消";}
    }
    static void generate(Context context,LabRecord record){start(context,record,"subtitles",(c,j)->{ensureSubtitles(c,j);});}
    static void retranslateSentences(Context context,LabRecord record){start(context,record,"sentence_translation",(c,j)->{translateSentences(c,j,true);});}
    static boolean summarize(Context context,LabRecord record,boolean visual){return summarize(context,record,visual,false);}
    static boolean summarize(Context context,LabRecord record,boolean visual,boolean regenerate){return start(context,record,visual?"visual":"summary",(c,j)->analyze(c,j,null,visual,regenerate));}
    static void ask(Context context,LabRecord record,String question,boolean visual){
        final String q=question==null?"":question.trim();if(q.isEmpty()||q.length()>4000)return;
        start(context,record,"question",(c,j)->analyze(c,j,q,visual,false));
    }
    static void download(Context context,LabRecord record){start(context,record,"download",(c,j)->{
        LabRecord current=LabStore.remember(c,j.snapshot);File saved=LabStore.video(c,current);if(saved.isFile()&&saved.length()>0)return;
        stage(j,"正在保存离线视频",5);File source=media(c,current,j),part=new File(saved.getParentFile(),"video.part");
        try{copy(source,part,j.ctl);j.ctl.check();if(!part.renameTo(saved))throw new Failure("无法保存离线视频，请检查可用空间");}finally{part.delete();}
    });}
    private static boolean start(Context context,LabRecord record,String kind,Action action){
        if(context==null||record==null||record.scope==null||record.scope.isEmpty()||record.id==null||record.id.isEmpty())return false;
        boolean accepted;
        synchronized(LabJobs.class){
            Job old=JOBS.get(record.key());
            if(old!=null&&old.busy){
                if(!("summary".equals(kind)||"visual".equals(kind))||!canFollow(old)||activeJobs()>=MAX_JOBS)return false;
                Job next=new Job(context.getApplicationContext(),record,kind);next.action=action;next.state=State.DEPENDENT;next.status="等待字幕完成后自动总结";old.next=next;accepted=true;
            }else{
                Job job=new Job(context.getApplicationContext(),record,kind);job.action=action;
                boolean full=activeJobs()>=MAX_JOBS;
                JOBS.remove(record.key());JOBS.put(record.key(),job);trim();
                if(full){finish(job,State.FAILED,"任务队列已满，请稍后重试");accepted=false;}else accepted=submit(job);
            }
        }
        changed();return accepted;
    }
    private static int activeJobs(){int count=0;for(Job j:JOBS.values()){if(j.busy)count++;if(j.next!=null&&j.next.busy)count++;}return count;}
    private static boolean submit(Job job){
        job.state=State.WAITING;job.status="等待处理";
        try{WORKERS.execute(job);return true;}
        catch(RejectedExecutionException e){finish(job,State.FAILED,"任务队列已满，请稍后重试");return false;}
    }
    private static void finish(Job job,State state,String status){
        job.ctl.finished();job.credential="";job.credentialFailure="";job.ai=null;job.state=state;job.status=status;job.busy=false;
        if(state==State.SUCCEEDED)job.progress=100;
    }
    private static void runJob(Job job){
        synchronized(LabJobs.class){
            if(!job.busy||job.state!=State.WAITING)return;
            synchronized(job.ctl){job.ctl.thread=Thread.currentThread();}
            job.state=State.RUNNING;job.status="正在准备任务";
        }
        changed();Context app=job.context;boolean success=false;String failure="";
        try{
            job.ctl.check();
            synchronized(LabJobs.class){if(LabStore.get(app,job.snapshot.scope,job.snapshot.id)==null&&LabStore.remember(app,job.snapshot,job.snapshot.storageRevision)==null)throw new Failure("资料已删除，请回到原视频重新操作");}
            LabStore.remember(app,job.snapshot);LabStore.update(app,job.snapshot.scope,job.snapshot.id,r->r.error="");
            job.action.run(app,job);job.ctl.check();success=true;
        }catch(Exception e){failure=e instanceof Failure?e.getMessage():"处理失败，请检查网络、模型和可用空间后重试；已完成字幕会保留";}
        finally{
            saveReport(app,job);
            synchronized(LabJobs.class){
                boolean cancelled=job.ctl.cancelled;
                String message=cancelled?"已取消；已完成的字幕会保留":success?"已完成":failure;
                if(!success||cancelled)try{LabStore.updateIfPresent(app,job.snapshot.scope,job.snapshot.id,r->r.error=message);}catch(Exception ignored){}
                finish(job,cancelled?State.CANCELLED:success?State.SUCCEEDED:State.FAILED,message);
                Thread.interrupted();
                if(job.next!=null&&job.next.busy){
                    if(success&&!cancelled){JOBS.put(job.snapshot.key(),job.next);submit(job.next);}
                    else finish(job.next,cancelled?State.CANCELLED:State.FAILED,cancelled?"字幕任务已取消，总结未启动":"字幕处理失败，总结未启动；请先重试字幕");
                }
            }
            changed();
        }
    }
    private static void trim(){Iterator<Job> iterator=JOBS.values().iterator();while(JOBS.size()>32&&iterator.hasNext()){if(!iterator.next().busy)iterator.remove();}}
    private static void stage(Job job,String status,int progress)throws Failure{job.ctl.check();job.status=status;job.progress=progress;changed();}
    private static LabRecord current(Context c,Job j){return LabStore.get(c,j.snapshot.scope,j.snapshot.id);}
    private static LabOpenAi client(Context c,Job j)throws Exception{
        if(!j.credentialFailure.isEmpty())throw new Failure(j.credentialFailure);
        if(j.ai==null)j.ai=new LabOpenAi(j.credential,j.config,j.ctl);
        return j.ai;
    }
    private static String report(Job job){
        if(job.ai==null)return "";
        try{
            org.json.JSONObject report=job.ai.lastReport();
            if(report==null||report.toString().equals("{}"))return "";
            report.put("jobKind",job.kind);return report.toString();
        }catch(Exception ignored){return "";}
    }
    private static void saveReport(Context c,Job job){
        if(job.ai==null)return;
        List<String> reports=job.ai.drainReports();if(reports.isEmpty())return;
        try{LabStore.update(c,job.snapshot.scope,job.snapshot.id,r->{for(String value:reports)r.addGeneration(withJobKind(value,job.kind));});}catch(Exception ignored){}
    }
    private static String withJobKind(String value,String kind){
        try{return new org.json.JSONObject(value).put("jobKind",kind).toString();}catch(Exception ignored){return value;}
    }
    private static LabRecord ensureSubtitles(Context c,Job job)throws Exception{
        LabRecord record=current(c,job);
        if(record.asrModel.isEmpty()&&!record.cues.isEmpty())record=LabStore.update(c,record.scope,record.id,r->r.asrModel="segments".equals(r.timing)?"whisper-1":"gpt-transcribe");
        if(record.bilingualComplete()){
            if("subtitles".equals(job.kind)&&record.sentenceTranslationPending)return translateSentences(c,job,false);
            return record;
        }
        LabOpenAi ai=client(c,job);
        if(!record.transcriptionComplete){
            String configured="gpt-transcribe".equals(job.transcriber)?"gpt-transcribe":"whisper-1";
            String engine="gpt-transcribe".equals(record.asrModel)||"whisper-1".equals(record.asrModel)?record.asrModel:configured;
            final String initialEngine=engine;
            if(!engine.equals(record.asrModel))record=LabStore.update(c,record.scope,record.id,r->{r.asrModel=initialEngine;r.timing="whisper-1".equals(initialEngine)?"segments":"chunks";});
            stage(job,"正在读取视频原始音轨",5);File file=media(c,record,job);File work=LabStore.work(c,record);LabAudio.Audio audio=LabAudio.decode(file,work,job.ctl);
            job.ctl.check();
            if(!audio.hash.equals(record.mediaHash)){
                if(!record.mediaHash.isEmpty())engine=configured;
                final String selectedEngine=engine;
                record=LabStore.update(c,record.scope,record.id,r->{r.cues.clear();r.sentenceCues.clear();r.sentenceDraft.clear();r.sentenceSourceHash="";r.sentenceDraftSourceHash="";r.sentenceTranslationPending=false;r.transcript="";r.transcriptionComplete=false;r.mediaHash=audio.hash;r.summary="";r.visualSummary="";r.summaryGeneration="";r.visualGeneration="";r.messages.clear();r.durationMs=Math.max(r.durationMs,audio.duration);r.asrModel=selectedEngine;r.timing="whisper-1".equals(selectedEngine)?"segments":"chunks";});
            }
            if("whisper-1".equals(engine)){
                stage(job,"正在准备原始音轨",10);List<LabAudio.Chunk> parts=LabAudio.whisperParts(audio,work,job.ctl);List<LabCue> cues=new ArrayList<>();
                try{
                    for(LabAudio.Chunk part:parts){
                        stage(job,"Whisper 正在识别原始音轨 "+(part.id+1)+"/"+parts.size(),10+(int)(part.id*45L/parts.size()));
                        for(LabCue cue:ai.transcribeWhisper(part.file,part.startMs,(part.file.length()-44)/32.0))cues.add(new LabCue(cues.size(),cue.startMs,cue.endMs,cue.text,""));
                        job.ctl.check();part.file.delete();
                    }
                }finally{for(LabAudio.Chunk part:parts)part.file.delete();}
                if(cues.isEmpty())throw new Failure("Whisper 未识别到可用的语音字幕");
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
            Map<Integer,String> translated=ai.translate(batch,record.cues);job.ctl.check();
            record=LabStore.update(c,record.scope,record.id,r->{for(LabCue cue:r.cues){String text=translated.get(cue.id);if(text!=null&&cue.translation.trim().isEmpty())cue.translation=text;}});changed();
        }
        return job.sentenceTranslation?translateSentences(c,job,false):record;
    }
    private static LabRecord translateSentences(Context c,Job job,boolean explicit)throws Exception{
        LabRecord record=current(c,job);
        if(record==null||!record.hasSubtitles())throw new Failure("请先生成原文字幕，再按整句翻译");
        final String source=LabSubtitleReading.fingerprint(record.cues);
        if(!explicit&&!record.sentenceTranslationPending&&LabSubtitleReading.savedValid(record))return record;
        List<LabCue> units=LabSubtitleReading.translationUnits(record.cues);
        if(units.isEmpty())throw new Failure("没有可翻译的完整字幕");
        for(LabCue cue:units)if(cue.text.length()>16000)throw new Failure("无标点的连续字幕过长，请使用原始分段翻译");
        boolean resume=record.sentenceTranslationPending&&source.equals(record.sentenceDraftSourceHash)&&LabSubtitleReading.sameUnits(units,record.sentenceDraft);
        if(!resume){
            // Preserve a successful prior translation until every new sentence has been translated.
            if(!explicit&&sameUnits(units,record.cues))for(int i=0;i<units.size();i++)units.get(i).translation=record.cues.get(i).translation;
            final List<LabCue> draft=units;
            record=LabStore.update(c,record.scope,record.id,r->{checkTranslationActive(job);checkSource(r,source);r.sentenceDraft=new ArrayList<>();for(LabCue cue:draft)r.sentenceDraft.add(cue.copy());r.sentenceDraftSourceHash=source;r.sentenceTranslationPending=true;});
        }
        LabOpenAi ai=null;
        while(true){
            List<LabCue> batch=new ArrayList<>();int chars=0,done=0;
            for(LabCue cue:record.sentenceDraft){
                if(!cue.translation.trim().isEmpty()){done++;continue;}
                if(batch.size()>=12||(!batch.isEmpty()&&chars+cue.text.length()>6000))break;
                batch.add(cue.copy());chars+=cue.text.length();
            }
            if(batch.isEmpty())break;
            stage(job,"正在按整句翻译 "+done+"/"+record.sentenceDraft.size(),60+done*30/Math.max(1,record.sentenceDraft.size()));
            if(ai==null)ai=client(c,job);
            Map<Integer,String> translated=ai.translate(batch,record.sentenceDraft);job.ctl.check();
            record=LabStore.update(c,record.scope,record.id,r->{checkTranslationActive(job);checkSource(r,source);if(!source.equals(r.sentenceDraftSourceHash))throw new IllegalStateException();for(LabCue cue:r.sentenceDraft){String text=translated.get(cue.id);if(text!=null&&cue.translation.trim().isEmpty())cue.translation=text;}});changed();
        }
        job.ctl.check();
        record=LabStore.update(c,record.scope,record.id,r->{
            checkTranslationActive(job);checkSource(r,source);if(!source.equals(r.sentenceDraftSourceHash)||r.sentenceDraft.isEmpty())throw new IllegalStateException();
            for(LabCue cue:r.sentenceDraft)if(cue.translation.trim().isEmpty())throw new IllegalStateException();
            r.sentenceCues=r.sentenceDraft;r.sentenceSourceHash=source;r.sentenceDraft=new ArrayList<>();r.sentenceDraftSourceHash="";r.sentenceTranslationPending=false;
        });changed();return record;
    }
    private static void checkTranslationActive(Job job){if(job.ctl.cancelled||Thread.currentThread().isInterrupted())throw new IllegalStateException("Translation cancelled");}
    private static void checkSource(LabRecord record,String expected){if(!expected.equals(LabSubtitleReading.fingerprint(record.cues)))throw new IllegalStateException("Subtitle source changed");}
    private static boolean sameUnits(List<LabCue> left,List<LabCue> right){
        if(left.size()!=right.size())return false;
        for(int i=0;i<left.size();i++){LabCue a=left.get(i),b=right.get(i);if(a.startMs!=b.startMs||a.endMs!=b.endMs||!a.text.equals(b.text))return false;}
        return true;
    }
    private static String transcript(List<LabCue> cues){StringBuilder text=new StringBuilder();for(LabCue cue:cues)if(!cue.text.isEmpty()){if(text.length()>0)text.append('\n');text.append(cue.text);}return text.toString();}
    private static void analyze(Context c,Job job,String question,boolean visual,boolean regenerate)throws Exception{
        // Saved results belong to the video, even after settings or source URLs change.
        LabRecord saved=current(c,job);
        if(question==null&&!regenerate&&!(visual?saved.visualSummary:saved.summary).isEmpty())return;
        // Every entry point shares the persisted subtitle state and its partial checkpoints.
        LabRecord record=ensureSubtitles(c,job);job.ctl.check();
        if(!record.bilingualComplete())throw new Failure("双语字幕尚未完成，请重试");
        org.json.JSONArray frames=null;if(visual){stage(job,"正在抽取视频画面",91);frames=LabAudio.frames(media(c,record,job),record.durationMs,job.ctl);}
        stage(job,question==null?"正在生成解读":"正在回答追问",95);String answer=client(c,job).analyze(record,question,frames);job.ctl.check();
        final String generation=report(job);
        if(question!=null){LabStore.update(c,record.scope,record.id,r->{r.messages.add(new LabRecord.Message("user",question));r.messages.add(new LabRecord.Message("assistant",answer));});}
        else{
            LabStore.update(c,record.scope,record.id,r->r.saveSummary(visual,answer,generation));
        }
        changed();
    }
    private static File media(Context c,LabRecord record,Job job)throws Exception{
        File saved=LabStore.video(c,record);if(saved.isFile()&&saved.length()>0)return saved;
        File work=LabStore.work(c,record),cached=new File(work,"source.mp4");if(cached.isFile()&&cached.length()>0)return cached;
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
        if(!Net.allowed(value))throw new IOException();
        URL u=new URL(value);if(!"https".equalsIgnoreCase(u.getProtocol())||u.getHost().isEmpty()||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443))throw new IOException();return u;
    }
    private static void fetch(String value,File target,Job job)throws Exception{
        URL url=safeUrl(value);
        for(int redirect=0;redirect<=5;redirect++){
            job.ctl.check();HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
            try{
                job.ctl.attach(connection);connection.setInstanceFollowRedirects(false);connection.setConnectTimeout(15000);connection.setReadTimeout(20000);connection.setRequestProperty("Accept","video/*,application/octet-stream;q=0.9,*/*;q=0.1");
                int status=connection.getResponseCode();if(status==301||status==302||status==303||status==307||status==308){String location=connection.getHeaderField("Location");if(location==null)throw new IOException();url=safeUrl(new URL(url,location).toString());continue;}
                if(status!=200)throw new IOException();long length=connection.getContentLength();String type=connection.getContentType();if(type!=null&&(type.startsWith("text/")||type.contains("json")))throw new IOException();
                long total=0;try(InputStream in=connection.getInputStream();OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] buffer=new byte[32768];int n;while((n=in.read(buffer))!=-1){job.ctl.check();total+=n;out.write(buffer,0,n);}}
                if(total==0||(length>=0&&total!=length))throw new IOException();return;
            }finally{job.ctl.detach(connection);connection.disconnect();}
        }
        throw new IOException();
    }
    private static void copy(File source,File target,Control ctl)throws Exception{
        try(InputStream in=new FileInputStream(source);OutputStream out=new BufferedOutputStream(new FileOutputStream(target))){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){ctl.check();out.write(b,0,n);}}
    }
}
