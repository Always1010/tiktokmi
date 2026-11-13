package mi.tiktokmi;

import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.util.Base64;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.*;

/** Original-video PCM for timed transcription and deterministic fallback chunks. */
final class LabAudio {
    static final long MAX_UPLOAD_BYTES = 24L * 1024 * 1024;
    static final int CHUNK_MS = 10_000;
    static final class Chunk {
        final int id; final long startMs,endMs; final File file;
        Chunk(int i,long s,long e,File f){id=i;startMs=s;endMs=e;file=f;}
    }
    static final class Audio {
        final List<Chunk> chunks; final String hash; final long duration;
        Audio(List<Chunk> c,String h,long d){chunks=c;hash=h;duration=d;}
    }
    static String hash(File f,LabJobs.Control ctl)throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(f)){byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){ctl.check();digest.update(b,0,n);}}
        return hex(digest.digest());
    }
    private static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format(Locale.US,"%02x",b&255));return s.toString();}
    static Audio decode(File video,File work,LabJobs.Control ctl)throws Exception {
        String source=hash(video,ctl); File index=new File(work,"audio-index.json");
        if(index.isFile())try{
            JSONObject j=new JSONObject(new String(read(index,Integer.MAX_VALUE),"UTF-8"));
            if(j.optInt("version",0)==3&&source.equals(j.getString("source"))){
                JSONArray a=j.getJSONArray("chunks");List<Chunk> saved=new ArrayList<>();
                if(a.length()>0){
                    for(int i=0;i<a.length();i++){JSONObject v=a.getJSONObject(i);File f=new File(work,"audio-"+i+".wav");if(!f.isFile()||f.length()<44||f.length()>400000)throw new IOException();saved.add(new Chunk(i,v.getLong("start"),v.getLong("end"),f));}
                    Audio cached=new Audio(saved,j.getString("hash"),j.getLong("duration"));validate(cached,ctl);return cached;
                }
            }
        }catch(Exception ignored){}
        ctl.check();
        MediaExtractor extractor=new MediaExtractor();MediaCodec codec=null;Wavs wavs=new Wavs(work);boolean started=false;
        try{
            extractor.setDataSource(video.getPath());MediaFormat input=null;
            for(int i=0;i<extractor.getTrackCount();i++){MediaFormat candidate=extractor.getTrackFormat(i);String mime=candidate.getString(MediaFormat.KEY_MIME);if(mime!=null&&mime.startsWith("audio/")){input=candidate;extractor.selectTrack(i);break;}}
            if(input==null)throw new LabJobs.Failure("视频没有可识别的原始音轨");
            codec=MediaCodec.createDecoderByType(input.getString(MediaFormat.KEY_MIME));
            codec.configure(input,null,null,0);codec.start();started=true;
            boolean inputEnd=false,outputEnd=false;int rate=input.getInteger(MediaFormat.KEY_SAMPLE_RATE),channels=input.getInteger(MediaFormat.KEY_CHANNEL_COUNT),encoding=AudioFormat.ENCODING_PCM_16BIT;
            MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long idle=System.nanoTime();
            while(!outputEnd){
                ctl.check();if(System.nanoTime()-idle>30_000_000_000L)throw new LabJobs.Failure("原始音频解码超时");
                if(!inputEnd){int slot=codec.dequeueInputBuffer(10000);if(slot>=0){ByteBuffer b=codec.getInputBuffer(slot);int size=extractor.readSampleData(b,0);if(size<0){codec.queueInputBuffer(slot,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}else{long pts=extractor.getSampleTime();codec.queueInputBuffer(slot,0,size,pts,0);extractor.advance();}idle=System.nanoTime();}}
                int slot=codec.dequeueOutputBuffer(info,10000);
                if(slot==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){MediaFormat output=codec.getOutputFormat();rate=output.getInteger(MediaFormat.KEY_SAMPLE_RATE);channels=output.getInteger(MediaFormat.KEY_CHANNEL_COUNT);encoding=output.containsKey("pcm-encoding")?output.getInteger("pcm-encoding"):AudioFormat.ENCODING_PCM_16BIT;wavs.format(rate,channels,encoding);}
                else if(slot>=0){
                    try{if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){ByteBuffer b=codec.getOutputBuffer(slot);b.position(info.offset);b.limit(info.offset+info.size);wavs.consume(b.slice().order(ByteOrder.LITTLE_ENDIAN),rate,channels,encoding,info.presentationTimeUs,ctl);}}
                    finally{codec.releaseOutputBuffer(slot,false);}
                    outputEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;idle=System.nanoTime();
                }
            }
            Audio audio=wavs.finish();if(audio.chunks.isEmpty())throw new LabJobs.Failure("视频的原始音轨为空");
            JSONArray a=new JSONArray();for(Chunk c:audio.chunks)a.put(new JSONObject().put("start",c.startMs).put("end",c.endMs));
            JSONObject j=new JSONObject().put("version",3).put("source",source).put("hash",audio.hash).put("duration",audio.duration).put("chunks",a);
            File tmp=new File(work,"audio-index.tmp");try(OutputStream out=new FileOutputStream(tmp)){out.write(j.toString().getBytes("UTF-8"));}if(!tmp.renameTo(index))throw new IOException();return audio;
        }finally{wavs.close();if(codec!=null){try{if(started)codec.stop();}catch(Exception ignored){}try{codec.release();}catch(Exception ignored){}}extractor.release();}
    }
    /** Bound individual uploads while keeping the original audio timeline. */
    static List<Chunk> whisperParts(Audio audio,File work,LabJobs.Control ctl)throws Exception {
        validate(audio,ctl);List<Chunk> parts=new ArrayList<>();int first=0;long size=0;
        try{
            for(int i=0;i<=audio.chunks.size();i++){
                ctl.check();long next=i<audio.chunks.size()?audio.chunks.get(i).file.length()-44:0;
                if(i>first&&(i==audio.chunks.size()||size+next+44>MAX_UPLOAD_BYTES)){
                    File destination=new File(work,"audio-whisper-"+parts.size()+".wav");
                    writeWav(audio.chunks.subList(first,i),size,destination,ctl);
                    parts.add(new Chunk(parts.size(),audio.chunks.get(first).startMs,audio.chunks.get(i-1).endMs,destination));first=i;size=0;
                }
                size+=next;
            }
            return parts;
        }catch(Exception e){for(Chunk part:parts)part.file.delete();throw e;}
    }
    private static void writeWav(List<Chunk> chunks,long size,File destination,LabJobs.Control ctl)throws Exception {
        File part=new File(destination.getPath()+".part");
        try{
            try(RandomAccessFile out=new RandomAccessFile(part,"rw")){
                out.setLength(0);out.writeBytes("RIFF");Wavs.le(out,(int)size+36,4);out.writeBytes("WAVEfmt ");Wavs.le(out,16,4);Wavs.le(out,1,2);Wavs.le(out,1,2);Wavs.le(out,16000,4);Wavs.le(out,32000,4);Wavs.le(out,2,2);Wavs.le(out,16,2);out.writeBytes("data");Wavs.le(out,(int)size,4);
                for(Chunk chunk:chunks)try(RandomAccessFile in=new RandomAccessFile(chunk.file,"r")){in.seek(44);byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){ctl.check();out.write(b,0,n);}}
                if(out.length()!=size+44)throw new LabJobs.Failure("原始音频缓存已变化，请清理临时缓存后重试");
            }
            ctl.check();if(!part.renameTo(destination))throw new IOException();
        }finally{part.delete();}
    }
    private static long validate(Audio audio,LabJobs.Control ctl)throws Exception {
        if(audio.chunks.isEmpty())throw new IOException();
        long offset=audio.chunks.get(0).startMs,total=0;MessageDigest digest=MessageDigest.getInstance("SHA-256");
        if(offset<0)throw new IOException();
        for(int i=0;i<audio.chunks.size();i++){
            ctl.check();Chunk chunk=audio.chunks.get(i);long length=chunk.file.length(),payload=length-44;
            if(chunk.id!=i||payload<2||payload>320000||(payload&1)!=0||chunk.startMs!=offset+total/32||chunk.endMs!=offset+(total+payload)/32)throw new IOException();
            try(RandomAccessFile in=new RandomAccessFile(chunk.file,"r")){
                byte[] header=new byte[44];in.readFully(header);ByteBuffer h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
                if(h.getInt(0)!=0x46464952||h.getInt(4)!=payload+36||h.getInt(8)!=0x45564157||h.getInt(12)!=0x20746d66||h.getInt(16)!=16||h.getShort(20)!=1||h.getShort(22)!=1||h.getInt(24)!=16000||h.getInt(28)!=32000||h.getShort(32)!=2||h.getShort(34)!=16||h.getInt(36)!=0x61746164||h.getInt(40)!=payload)throw new IOException();
                byte[] b=new byte[32768];int n;while((n=in.read(b))!=-1){ctl.check();digest.update(b,0,n);}
            }
            total+=payload;
        }
        digest.update(Long.toString(offset).getBytes("UTF-8"));
        if(audio.duration!=offset+total/32||!hex(digest.digest()).equals(audio.hash))throw new IOException();return total;
    }
    private static final class Wavs implements Closeable {
        final File directory;final List<Chunk> chunks=new ArrayList<>();final MessageDigest digest;
        RandomAccessFile out;ByteArrayOutputStream pcm;long frames,baseMs=-1,chunkStart,basePtsUs;int bytes,rate0,channels0,encoding0;long inputFrames;
        Wavs(File dir)throws Exception{directory=dir;digest=MessageDigest.getInstance("SHA-256");}
        void format(int rate,int channels,int encoding)throws Exception{
            if(rate<8000||rate>192000||channels<1||channels>8||(encoding!=AudioFormat.ENCODING_PCM_16BIT&&encoding!=AudioFormat.ENCODING_PCM_FLOAT))throw new LabJobs.Failure("暂不支持此原始音轨的采样格式");
            if(rate0!=0&&(rate0!=rate||channels0!=channels||encoding0!=encoding))throw new LabJobs.Failure("音轨格式中途发生变化");rate0=rate;channels0=channels;encoding0=encoding;
        }
        void consume(ByteBuffer b,int rate,int channels,int encoding,long pts,LabJobs.Control ctl)throws Exception {
            format(rate,channels,encoding);
            if(baseMs<0){baseMs=Math.max(0,pts/1000);basePtsUs=pts;}
            long expectedPts=basePtsUs+inputFrames*1_000_000L/rate;
            if(pts<expectedPts-100_000L||pts>expectedPts+100_000L)throw new LabJobs.Failure("原始音轨时间戳不连续，无法准确同步字幕；尚未发送识别请求");
            int sampleBytes=encoding==AudioFormat.ENCODING_PCM_FLOAT?4:2;
            while(b.remaining()>=sampleBytes*channels){
                if((inputFrames&4095)==0)ctl.check();double sample=0;
                for(int c=0;c<channels;c++)sample+=encoding==AudioFormat.ENCODING_PCM_FLOAT?Math.max(-1,Math.min(1,b.getFloat()))*32767:b.getShort();
                while(frames*rate<(inputFrames+1)*16000L){
                    if(out==null){chunkStart=baseMs+frames*1000/16000;out=new RandomAccessFile(new File(directory,"audio-"+chunks.size()+".wav"),"rw");out.setLength(0);out.write(new byte[44]);pcm=new ByteArrayOutputStream(320000);bytes=0;}
                    int value=(int)(sample/channels);pcm.write(value&255);pcm.write((value>>8)&255);digest.update((byte)value);digest.update((byte)(value>>8));bytes+=2;frames++;
                    if(bytes==16000*2*CHUNK_MS/1000)finishChunk();
                }
                inputFrames++;
            }
        }
        void finishChunk()throws IOException{if(out==null)return;out.seek(0);out.writeBytes("RIFF");le(out,bytes+36,4);out.writeBytes("WAVEfmt ");le(out,16,4);le(out,1,2);le(out,1,2);le(out,16000,4);le(out,32000,4);le(out,2,2);le(out,16,2);out.writeBytes("data");le(out,bytes,4);pcm.writeTo(new OutputStream(){public void write(int b)throws IOException{out.write(b);}public void write(byte[] b,int offset,int size)throws IOException{out.write(b,offset,size);}});pcm=null;out.close();out=null;chunks.add(new Chunk(chunks.size(),chunkStart,baseMs+frames*1000/16000,new File(directory,"audio-"+chunks.size()+".wav")));}
        Audio finish()throws Exception{finishChunk();digest.update(Long.toString(baseMs).getBytes("UTF-8"));return new Audio(chunks,hex(digest.digest()),baseMs+frames*1000/16000);}
        public void close(){if(out!=null)try{out.close();}catch(IOException ignored){}}
        static void le(RandomAccessFile f,int v,int count)throws IOException{for(int i=0;i<count;i++){f.write(v&255);v>>>=8;}}
    }
    static JSONArray frames(File video,long duration,LabJobs.Control ctl)throws Exception {
        if(Build.VERSION.SDK_INT<27)throw new LabJobs.Failure("画面分析需要 Android 8.1 或更新版本");
        MediaMetadataRetriever retriever=new MediaMetadataRetriever();JSONArray content=new JSONArray();int total=0;
        try{
            retriever.setDataSource(video.getPath());String d=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);if(d!=null)duration=Long.parseLong(d);
            if(duration<=0)throw new LabJobs.Failure("无法读取画面时长");
            int count=(int)Math.min(8,Math.max(1,(duration+9999)/10000));
            for(int i=0;i<count;i++){
                ctl.check();long time=duration*(2L*i+1)/(2L*count);Bitmap image=null;
                try{image=retriever.getScaledFrameAtTime(time*1000,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,512,512);if(image==null)continue;ByteArrayOutputStream out=new ByteArrayOutputStream();image.compress(Bitmap.CompressFormat.JPEG,72,out);byte[] jpg=out.toByteArray();total+=jpg.length;if(total>2*1024*1024)throw new LabJobs.Failure("视频画面数据超过限制");content.put(new JSONObject().put("type","input_text").put("text","Frame near "+time+" ms (sampled, not continuous video)."));content.put(new JSONObject().put("type","input_image").put("image_url","data:image/jpeg;base64,"+Base64.encodeToString(jpg,Base64.NO_WRAP)).put("detail","low"));}finally{if(image!=null)image.recycle();}
            }
            if(content.length()==0)throw new LabJobs.Failure("无法从原始视频读取画面");return content;
        }finally{retriever.release();}
    }
    static byte[] read(File f,int max)throws IOException{if(f.length()>max)throw new IOException();try(InputStream in=new FileInputStream(f);ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>max)throw new IOException();out.write(b,0,n);}return out.toByteArray();}}
}
