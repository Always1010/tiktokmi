"""Keep decoded caption timelines aligned before sending audio to a paid API."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT

ROOT = pathlib.Path(__file__).resolve().parents[1]

HARNESS = r'''package mi.tiktokmi;
import java.io.*;import java.lang.reflect.*;import java.nio.*;
public class Test {
 static Constructor<?> constructor;static Method consume,finish;
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static Object writer(File root,String name)throws Exception{File dir=new File(root,name);dir.mkdirs();return constructor.newInstance(dir);}
 static void samples(Object writer,int frames,int rate,int channels,long pts)throws Exception{
  ByteBuffer pcm=ByteBuffer.allocate(frames*channels*2).order(ByteOrder.LITTLE_ENDIAN);
  for(int i=0;i<frames;i++)for(int c=0;c<channels;c++)pcm.putShort((short)(c==0?12000:-4000));pcm.flip();
  consume.invoke(writer,pcm,rate,channels,2,pts,new LabJobs.Control());
 }
 static void reject(File root,String name,long pts)throws Exception{
  Object writer=writer(root,name);try{
   samples(writer,16000,16000,1,0);try{samples(writer,16000,16000,1,pts);throw new AssertionError("timestamp discontinuity accepted");}
   catch(InvocationTargetException e){check(e.getCause() instanceof LabJobs.Failure&&e.getCause().getMessage().contains("时间戳不连续"),"clear failure before upload");}
  }finally{((Closeable)writer).close();}
 }
 public static void main(String[] args)throws Exception{
  Class<?> type=Class.forName("mi.tiktokmi.LabAudio$Wavs");constructor=type.getDeclaredConstructor(File.class);constructor.setAccessible(true);
  consume=type.getDeclaredMethod("consume",ByteBuffer.class,int.class,int.class,int.class,long.class,LabJobs.Control.class);consume.setAccessible(true);finish=type.getDeclaredMethod("finish");finish.setAccessible(true);
  File root=new File(args[0]);Object writer=writer(root,"continuous");
  samples(writer,48000,48000,2,123456);samples(writer,48000*10,48000,2,1123456);
  LabAudio.Audio audio=(LabAudio.Audio)finish.invoke(writer);check(audio.chunks.size()==2&&audio.chunks.get(0).startMs==123&&audio.duration==11123,"resampled chunks preserve original offset");
  try(RandomAccessFile wav=new RandomAccessFile(audio.chunks.get(0).file,"r")){wav.seek(44);check((short)(wav.read()|(wav.read()<<8))==4000,"stereo downmix");}
  check(LabAudio.fullWav(audio,audio.chunks.get(0).file.getParentFile(),new LabJobs.Control()).length()==352044,"whole-track WAV payload");
  File dir=audio.chunks.get(0).file.getParentFile(),video=new File(root,"source.mp4");try(FileOutputStream out=new FileOutputStream(video)){out.write(1);}
  org.json.JSONArray chunks=new org.json.JSONArray();for(LabAudio.Chunk chunk:audio.chunks)chunks.put(new org.json.JSONObject().put("start",chunk.startMs).put("end",chunk.endMs));
  org.json.JSONObject index=new org.json.JSONObject().put("source",LabAudio.hash(video,new LabJobs.Control())).put("hash",audio.hash).put("duration",audio.duration).put("chunks",chunks);
  File cache=new File(dir,"audio-index.json");try(FileOutputStream out=new FileOutputStream(cache)){out.write(index.toString().getBytes("UTF-8"));}
  try{LabAudio.decode(video,dir,new LabJobs.Control());throw new AssertionError("legacy unchecked PCM cache reused");}catch(UnsupportedOperationException expected){}
  index.put("version",2);try(FileOutputStream out=new FileOutputStream(cache)){out.write(index.toString().getBytes("UTF-8"));}
  try{LabAudio.decode(video,dir,new LabJobs.Control());throw new AssertionError("old fractional resampling cache reused");}catch(UnsupportedOperationException expected){}
  index.put("version",3);try(FileOutputStream out=new FileOutputStream(cache)){out.write(index.toString().getBytes("UTF-8"));}
  check(LabAudio.decode(video,dir,new LabJobs.Control()).hash.equals(audio.hash),"checked PCM cache reused");
  writer=writer(root,"rounding");samples(writer,16000,16000,1,750000);samples(writer,16000,16000,1,1830000);samples(writer,16000,16000,1,2670000);
  audio=(LabAudio.Audio)finish.invoke(writer);check(audio.duration==3750,"bounded timestamp rounding does not accumulate into caption drift");
  reject(root,"gap",5000000);reject(root,"overlap",500000);
  for(int rate:new int[]{11025,22050,44100}){
   writer=writer(root,"fractional-"+rate);samples(writer,rate*10,rate,1,0);audio=(LabAudio.Audio)finish.invoke(writer);
   check(audio.chunks.size()==1&&audio.duration==10000&&audio.chunks.get(0).file.length()==320044,"fractional rates finish exactly on the chunk boundary without a phantom tail");
  }
  writer=writer(root,"maximum");for(int second=0;second<600;second++)samples(writer,44100,44100,1,second*1000000L);
  audio=(LabAudio.Audio)finish.invoke(writer);check(audio.chunks.size()==60&&audio.duration==600000,"exactly ten minutes of 44.1kHz audio stays within the duration limit");
 }
}'''


class LabAudioRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_original_audio_timeline_rejects_discontinuities(self):
        json_object = JSON_OBJECT.replace("public JSONObject(){}", 'public long getLong(String k){return ((Number)data.get(k)).longValue();}public JSONArray getJSONArray(String k){return (JSONArray)data.get(k);}public JSONObject(){}')
        json_array = JSON_ARRAY.replace("final List<Object>", 'public JSONObject getJSONObject(int i){return (JSONObject)data.get(i);}final List<Object>')
        sources = {
            "org/json/JSONObject.java": json_object,
            "org/json/JSONArray.java": json_array,
            "android/graphics/Bitmap.java": 'package android.graphics;public class Bitmap{public enum CompressFormat{JPEG}public boolean compress(CompressFormat f,int quality,java.io.OutputStream out){throw new UnsupportedOperationException();}public void recycle(){}}',
            "android/media/AudioFormat.java": 'package android.media;public class AudioFormat{public static final int ENCODING_PCM_16BIT=2,ENCODING_PCM_FLOAT=4;}',
            "android/media/MediaFormat.java": 'package android.media;public class MediaFormat{public static final String KEY_MIME="mime",KEY_DURATION="durationUs",KEY_SAMPLE_RATE="sample-rate",KEY_CHANNEL_COUNT="channel-count";public String getString(String k){throw new UnsupportedOperationException();}public int getInteger(String k){throw new UnsupportedOperationException();}public long getLong(String k){throw new UnsupportedOperationException();}public boolean containsKey(String k){return false;}}',
            "android/media/MediaExtractor.java": 'package android.media;public class MediaExtractor{public void setDataSource(String path){throw new UnsupportedOperationException();}public int getTrackCount(){return 0;}public MediaFormat getTrackFormat(int i){return null;}public void selectTrack(int i){}public int readSampleData(java.nio.ByteBuffer b,int o){return -1;}public long getSampleTime(){return 0;}public boolean advance(){return false;}public void release(){}}',
            "android/media/MediaCodec.java": 'package android.media;import java.nio.ByteBuffer;public class MediaCodec{public static final int BUFFER_FLAG_END_OF_STREAM=4,BUFFER_FLAG_CODEC_CONFIG=2,INFO_OUTPUT_FORMAT_CHANGED=-2;public static class BufferInfo{public int offset,size,flags;public long presentationTimeUs;}public static MediaCodec createDecoderByType(String s){throw new UnsupportedOperationException();}public void configure(MediaFormat f,Object s,Object c,int flags){}public void start(){}public void stop(){}public void release(){}public int dequeueInputBuffer(long t){return -1;}public ByteBuffer getInputBuffer(int i){return null;}public void queueInputBuffer(int i,int o,int size,long pts,int flags){}public int dequeueOutputBuffer(BufferInfo b,long t){return -1;}public MediaFormat getOutputFormat(){return null;}public ByteBuffer getOutputBuffer(int i){return null;}public void releaseOutputBuffer(int i,boolean r){}}',
            "android/media/MediaMetadataRetriever.java": 'package android.media;public class MediaMetadataRetriever{public static final int METADATA_KEY_DURATION=9,OPTION_CLOSEST_SYNC=2;public void setDataSource(String s){throw new UnsupportedOperationException();}public String extractMetadata(int k){return null;}public android.graphics.Bitmap getScaledFrameAtTime(long t,int option,int w,int h){return null;}public void release(){}}',
            "android/os/Build.java": 'package android.os;public class Build{public static class VERSION{public static int SDK_INT=23;}}',
            "android/util/Base64.java": 'package android.util;public class Base64{public static final int NO_WRAP=2;public static String encodeToString(byte[] b,int flags){throw new UnsupportedOperationException();}}',
            "mi/tiktokmi/LabJobs.java": 'package mi.tiktokmi;class LabJobs{static class Failure extends java.io.IOException{Failure(String text){super(text);}}static class Control{void check()throws Failure{}}}',
            "mi/tiktokmi/LabAudio.java": (ROOT / "inject/java/mi/tiktokmi/LabAudio.java").read_text(),
            "mi/tiktokmi/Test.java": HARNESS,
        }
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                target = work / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(source)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", str(work / "audio")], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
