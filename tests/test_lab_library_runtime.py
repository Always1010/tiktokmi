from network_doubles import with_network
"""Saved covers survive restarts; playback stays inside the selected result set."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT
from test_lab_export_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class LabLibraryRuntimeTest(unittest.TestCase):
    def test_cover_cache_reuses_disk_without_network_and_respects_deletion(self):
        sources = {
            "org/json/JSONObject.java": JSON_OBJECT,
            "org/json/JSONArray.java": JSON_ARRAY,
            "android/content/Context.java": '''package android.content;import java.io.File;public class Context{final File root;public Context(File root){this.root=root;}public File getFilesDir(){return new File(root,"files");}public File getCacheDir(){File cache=new File(root,"cache");cache.mkdirs();return cache;}public Context getApplicationContext(){return this;}}''',
            "android/graphics/Bitmap.java": '''package android.graphics;public class Bitmap{public static class CompressFormat{public static final CompressFormat JPEG=new CompressFormat();}public int getByteCount(){return 100;}public int getWidth(){return 320;}public int getHeight(){return 480;}public void recycle(){}public static Bitmap createScaledBitmap(Bitmap b,int w,int h,boolean f){return b;}public boolean compress(CompressFormat f,int q,java.io.OutputStream out){try{out.write("jpeg-valid".getBytes());return true;}catch(Exception e){return false;}}}''',
            "android/graphics/BitmapFactory.java": '''package android.graphics;public class BitmapFactory{public static class Options{public boolean inJustDecodeBounds;public int inSampleSize,outWidth,outHeight;}public static Bitmap decodeFile(String path,Options p){java.io.File f=new java.io.File(path);try(java.io.FileInputStream in=new java.io.FileInputStream(f)){byte[] header=new byte[10];if(in.read(header)!=10||!new String(header).equals("jpeg-valid"))return null;}catch(Exception e){return null;}int w=f.length()>8*1024*1024?12000:320,h=f.length()>8*1024*1024?8000:480;if(p.inJustDecodeBounds){p.outWidth=w;p.outHeight=h;return null;}if(Math.max(w,h)/p.inSampleSize>720)throw new AssertionError("full image decoded without sampling");if(mi.tiktokmi.Test.blockDecode){mi.tiktokmi.Test.decodeEntered.countDown();try{mi.tiktokmi.Test.decodeRelease.await(5,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){throw new RuntimeException(e);}}return new Bitmap();}}''',
            "android/media/MediaMetadataRetriever.java": '''package android.media;public class MediaMetadataRetriever{public static final int OPTION_CLOSEST_SYNC=2;public void setDataSource(String p){}public static int scaled,full;public static boolean available;public android.graphics.Bitmap getFrameAtTime(long p,int m){full++;return available?new android.graphics.Bitmap():null;}public android.graphics.Bitmap getScaledFrameAtTime(long p,int m,int w,int h){scaled++;if(w>480||h>480)throw new AssertionError("unbounded thumbnail");return available?new android.graphics.Bitmap():null;}public void release(){}}''',
            "android/os/Build.java": "package android.os;public class Build{public static class VERSION{public static int SDK_INT=34;}}",
            "android/os/SystemClock.java": 'package android.os;public class SystemClock{public static long elapsedRealtime(){return System.nanoTime()/1000000;}}',
            "android/util/LruCache.java": '''package android.util;public class LruCache<K,V>{final java.util.Map<K,V> map=new java.util.concurrent.ConcurrentHashMap<>();public LruCache(int n){}protected int sizeOf(K k,V v){return 1;}public V get(K k){return map.get(k);}public V put(K k,V v){return map.put(k,v);}public void evictAll(){map.clear();}}''',
            "android/widget/ImageView.java": '''package android.widget;public class ImageView{public volatile android.graphics.Bitmap image;Object tag;android.content.Context c;public ImageView(android.content.Context c){this.c=c;}public android.content.Context getContext(){return c;}public void setTag(Object t){tag=t;}public Object getTag(){return tag;}public void setImageDrawable(Object d){image=null;}public void setImageBitmap(android.graphics.Bitmap b){image=b;}}''',
            "mi/tiktokmi/Lab.java": '''package mi.tiktokmi;class Lab{static final Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}}''',
            "mi/tiktokmi/LabPlayback.java": '''package mi.tiktokmi;class LabPlayback{static volatile String owner="one";static String scope(){return owner;}}''',
            "mi/tiktokmi/Test.java": r'''package mi.tiktokmi;
import java.io.*;import java.net.*;import java.util.*;import java.util.concurrent.*;import java.util.concurrent.atomic.*;import javax.net.ssl.*;import android.widget.ImageView;
public class Test{
 public static volatile boolean blockDecode;public static CountDownLatch decodeEntered,decodeRelease;
 static AtomicInteger requests=new AtomicInteger();static CountDownLatch entered,release;static volatile boolean fail,large;
 static class Connection extends HttpsURLConnection{
  Connection(URL u){super(u);}public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}public String getCipherSuite(){return "test";}public java.security.cert.Certificate[] getLocalCertificates(){return null;}public java.security.cert.Certificate[] getServerCertificates(){return null;}
  public int getContentLength(){return large?9*1024*1024+1:10;}public int getResponseCode(){return fail?500:200;}public InputStream getInputStream()throws IOException{requests.incrementAndGet();if(entered!=null){entered.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){throw new IOException(e);}}if(large)return new InputStream(){final byte[] header="jpeg-valid".getBytes();int offset;public int read(){return offset>=9*1024*1024+1?-1:offset<header.length?header[offset++]:zero();}int zero(){offset++;return 0;}public int read(byte[] b,int off,int n){int count=Math.min(n,9*1024*1024+1-offset);if(count<=0)return -1;Arrays.fill(b,off,off+count,(byte)0);for(int i=0;i<count&&offset+i<header.length;i++)b[off+i]=header[offset+i];offset+=count;return count;}};return new ByteArrayInputStream("jpeg-valid".getBytes());}
 }
 static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
 static LabRecord record(String scope,String id){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.coverUrl="https://images.test/"+id;return r;}
 static void drain()throws Exception{java.lang.reflect.Field f=LabCovers.class.getDeclaredField("FLIGHTS");f.setAccessible(true);Map<?,?> flights=(Map<?,?>)f.get(null);java.lang.reflect.Field w=LabCovers.class.getDeclaredField("WORK");w.setAccessible(true);ThreadPoolExecutor work=(ThreadPoolExecutor)w.get(null);for(int i=0;i<300;i++){synchronized(flights){if(flights.isEmpty()&&work.getActiveCount()==0&&work.getQueue().isEmpty())return;}Thread.sleep(10);}throw new AssertionError("cover worker did not finish");}
 static void forget()throws Exception{java.lang.reflect.Field f=LabCovers.class.getDeclaredField("MEMORY");f.setAccessible(true);((android.util.LruCache<?,?>)f.get(null)).evictAll();}
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(protocol->protocol.equals("https")?new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Connection(u);}}:null);
  android.content.Context c=new android.content.Context(new File(args[0]));LabRecord a=record("one","a");
  if(args.length>1){ImageView view=new ImageView(c);LabCovers.bind(view,a);drain();check(view.image!=null&&requests.get()==0,"fresh process reads cover entirely from persistent storage");return;}
  LabStore.remember(c,a);ImageView first=new ImageView(c);LabCovers.bind(first,a);drain();check(first.image!=null&&requests.get()==1&&LabStore.cover(c,a)!=null,"first access downloads and persists cover");
  forget();a.coverUrl="https://images.test/expired";fail=true;ImageView again=new ImageView(c);LabCovers.bind(again,a);drain();check(again.image!=null&&requests.get()==1,"existing cover bypasses the network even with an expired URL");
  LabStore.clearWork(c);forget();LabCovers.bind(again,a);drain();check(again.image!=null&&requests.get()==1,"temporary cache cleanup preserves persistent covers");
  check(!LabStore.saveCover(c,a,new byte[0])&&new String(LabStore.cover(c,a)).equals("jpeg-valid"),"invalid replacement preserves the previous file");
  LabRecord other=record("two","a");LabStore.remember(c,other);check(LabStore.cover(c,other)==null,"same video in another account has a separate cache");
  LabRecord gone=record("one","gone");LabStore.remember(c,gone);fail=false;entered=new CountDownLatch(1);release=new CountDownLatch(1);ImageView reused=new ImageView(c);LabCovers.bind(reused,gone);check(entered.await(3,TimeUnit.SECONDS),"download started");
  for(int i=0;i<20;i++)LabCovers.prefetch(c,gone);reused.setTag("one:another-video");LabStore.delete(c,"one","gone");release.countDown();drain();
  check(requests.get()==2&&reused.image==null&&LabStore.get(c,"one","gone")==null&&!LabStore.existingVideo(c,gone).getParentFile().exists(),"deduplicated late cover cannot target a recycled view or recreate a deleted record");
  entered=null;release=null;LabRecord switched=record("one","switched");LabStore.remember(c,switched);entered=new CountDownLatch(1);release=new CountDownLatch(1);ImageView hidden=new ImageView(c);LabCovers.bind(hidden,switched);check(entered.await(3,TimeUnit.SECONDS),"second download started");LabPlayback.owner="two";release.countDown();drain();check(hidden.image==null&&LabStore.cover(c,switched)==null,"account switch rejects a delayed cover before publication");LabPlayback.owner="one";
  check(LabStore.get(c,"one","a")!=null,"other covers and records remain intact");
  entered=null;release=null;large=true;LabRecord big=record("one","large-cover");LabStore.remember(c,big);ImageView bigView=new ImageView(c);LabCovers.bind(bigView,big);drain();check(bigView.image!=null&&LabStore.hasCover(c,big),"cover above 8MiB and 40MP downloads through disk and decodes with sampling");
  byte[] saved=new byte[2*1024*1024+1];System.arraycopy("jpeg-valid".getBytes(),0,saved,0,10);check(LabStore.saveCover(c,big,saved)&&LabStore.hasCover(c,big),"persistent cover has no 2MiB quota");int before=requests.get();forget();LabCovers.bind(bigView,big);drain();check(bigView.image!=null&&requests.get()==before&&LabStore.cover(c,big).length==saved.length,"large persistent cover reuses disk without network");
  for(File pending:c.getCacheDir().listFiles())check(!pending.getName().startsWith("mi-cover-"),"download temporary file cleaned after success or account cancellation");
  LabRecord disk=record("one","deleted-during-decode");LabStore.remember(c,disk);check(LabStore.saveCover(c,disk,"jpeg-valid".getBytes()),"disk fixture");forget();decodeEntered=new CountDownLatch(1);decodeRelease=new CountDownLatch(1);blockDecode=true;ImageView late=new ImageView(c);LabCovers.bind(late,disk);check(decodeEntered.await(3,TimeUnit.SECONDS),"disk decode paused");LabStore.delete(c,disk.scope,disk.id);decodeRelease.countDown();drain();blockDecode=false;check(LabStore.get(c,disk.scope,disk.id)==null&&late.image==null,"deleted cached cover cannot publish after decode");
  LabStore.remember(c,disk);large=false;before=requests.get();LabCovers.bind(late,disk);drain();check(late.image!=null&&requests.get()==before+1,"recreated record does not reuse deleted memory cover or failure cooldown");
  LabStore.delete(c,disk.scope,disk.id);LabStore.remember(c,disk);before=requests.get();LabCovers.bind(late,disk);drain();check(late.image!=null&&requests.get()==before+1,"completed memory cover invalidates when its record is deleted");
  entered=null;release=null;android.media.MediaMetadataRetriever.available=true;
  for(int api:new int[]{23,26,27,34}){android.os.Build.VERSION.SDK_INT=api;LabRecord local=record("one","local-"+api);LabStore.remember(c,local);java.nio.file.Files.write(LabStore.video(c,local).toPath(),new byte[]{1});int oldScaled=android.media.MediaMetadataRetriever.scaled,oldFull=android.media.MediaMetadataRetriever.full,oldRequests=requests.get();ImageView frame=new ImageView(c);LabCovers.bind(frame,local);drain();check(frame.image!=null&&LabStore.hasCover(c,local)&&requests.get()==oldRequests,"offline cover is persisted without network on API "+api);check(api>=27?android.media.MediaMetadataRetriever.scaled==oldScaled+1&&android.media.MediaMetadataRetriever.full==oldFull:android.media.MediaMetadataRetriever.full==oldFull+1,"scaled extraction on newer systems with legacy compatibility");}

 }
}''',
        }
        with_network(sources)
        for name in ("LabCue", "LabRecord", "LabStore", "LabCovers"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                file = work / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(source)
            built = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            for suffix in ([], ["restart"]):
                run = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.Test", str(work / "app")] + suffix, capture_output=True, text=True, timeout=30)
                self.assertEqual(run.returncode, 0, run.stdout + run.stderr)

    def test_result_order_boundaries_and_filters(self):
        harness = r'''package mi.tiktokmi;import java.util.*;
public class Player {
 static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
 public static void main(String[] args){
  List<String> ids=new ArrayList<>(Arrays.asList("a","b","b","c"));LabVideoQueue queue=new LabVideoQueue("one",ids,"b");ids.clear();
  check(queue.id().equals("b")&&queue.ids.size()==3,"queue freezes and deduplicates selected results");
  check(queue.move(1)&&queue.id().equals("c")&&!queue.move(1),"last item never wraps");
  check(queue.move(-1)&&queue.move(-1)&&!queue.move(-1),"first item never wraps");
  LabRecord a=new LabRecord();a.id="a";a.title="Drone";a.favorite=true;a.tags.add("tech");
  LabRecord b=new LabRecord();b.id="b";b.summary="saved coffee";LabRecord c=new LabRecord();c.id="c";c.author="WALKS";
  List<LabRecord> records=Arrays.asList(a,b,c);Set<String> offline=new HashSet<>(Arrays.asList("b","c"));
  check(LabVideoQueue.filter(records,offline,"favorites","tech","drone").equals(Arrays.asList(a)),"favorite, tag and query intersect");
  check(LabVideoQueue.filter(records,offline,"offline","","saved").equals(Arrays.asList(b)),"summary search obeys offline filter");
  check(LabVideoQueue.filter(records,offline,"all","","walks").equals(Arrays.asList(c)),"author search is case insensitive");
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            sources = {"mi/tiktokmi/Player.java": harness, "org/json/JSONObject.java": JSON_OBJECT, "org/json/JSONArray.java": JSON_ARRAY}
            for name in ("LabCue", "LabRecord", "LabVideoQueue"):
                sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
            for name, source in sources.items():
                file = work / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(source)
            built = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            run = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.Player"], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


    def test_nonempty_library_touch_layout_and_scroll_restore(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabLibraryView.java").read_text()
        methods = [method(source, signature) for signature in (
            "String anchorId(", "int anchorTop(", "void restore(", "void submit(",
        )]
        if "@Override protected void onLayout(" in source:
            methods.append(method(source, "protected void onLayout("))
        harness = r'''package mi.tiktokmi;import java.util.*;
class LabRecord { final String id; LabRecord(String value){id=value;} }
class View {int top;View(int y){top=y;}int getTop(){return top;}}
// Model the AOSP GridView selection paths: LAYOUT_SPECIFIC passes mSelectedPosition
// to fillSpecific, while LAYOUT_SET_SELECTION reconciles the touch resurrection position.
abstract class GridView {
 boolean touch=true;int selected=-1,resurrect=-1,mode,first,columns=1;List<View> children=new ArrayList<>();
 abstract List<LabRecord> data();
 void setSelectionFromTop(int position,int y){if(touch)resurrect=position;else selected=position;mode=1;}
 void setSelection(int position){if(touch)resurrect=position;else selected=position;mode=2;}
 int getFirstVisiblePosition(){return first;}int getChildCount(){return children.size();}
 View getChildAt(int index){return index<0||index>=children.size()?null:children.get(index);}
 void scrollListBy(int delta){for(View child:children)child.top-=delta;}
 protected void onLayout(boolean changed,int left,int top,int right,int bottom){
  children.clear();if(data().isEmpty()){first=0;return;}
  int position=mode==1?selected:Math.min(data().size()-1,Math.max(0,selected<0?resurrect:selected));
  first=position-position%columns;
  data().get(first); // The actual adapter access which fails for position -1 in a one-column grid.
  for(int i=first;i<Math.min(data().size(),first+columns*3);i++)children.add(new View(8+((i-first)/columns)*100));
 }
}
public class Library extends GridView {
 List<LabRecord> items=new ArrayList<>();Set<String> offline=Collections.emptySet();boolean grid;
 String anchor="";int anchorTop,restorePosition=-1;Adapter adapter=new Adapter();
 class Adapter{void notifyDataSetChanged(){}}
 List<LabRecord> data(){return items;}
 Library(boolean grid,boolean touch){this.grid=grid;this.touch=touch;columns=grid?3:1;}
 void layout(){onLayout(true,0,0,360,600);}
''' + "\n".join(methods) + r'''
 static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
 static List<LabRecord> records(){List<LabRecord> rows=new ArrayList<>();for(int i=0;i<18;i++)rows.add(new LabRecord("video-"+i));return rows;}
 public static void main(String[] args){
  for(boolean touch:new boolean[]{true,false})for(boolean grid:new boolean[]{false,true}){
   Library library=new Library(grid,touch);library.restore("",0);library.layout();
   library.submit(records(),Collections.emptySet());library.layout();
   check(library.first==0,"first nonempty load is safe in both layouts and input modes");
   library.restore("video-6",-23);library.layout();check(library.anchorId().equals("video-6")&&library.anchorTop()==-23,"return restores video and row offset");
   List<LabRecord> changed=records();changed.remove(0);library.submit(changed,Collections.emptySet());library.layout();
   check(library.getFirstVisiblePosition()>=0&&library.getChildCount()>0,"refresh after deletion never requests a negative index");
   library.submit(Collections.emptyList(),Collections.emptySet());library.layout();check(library.getChildCount()==0,"empty filtered results are safe");
   library.submit(records(),Collections.emptySet());library.layout();check(library.getChildCount()>0,"clearing an empty filter restores rows");
   library.restore("missing-video",0);library.layout();check(library.first==0,"missing saved anchor falls back to first row");
   Library returned=new Library(grid,touch);returned.restore("video-12",-17);returned.submit(records(),Collections.emptySet());returned.layout();
   check(returned.anchorId().equals("video-12")&&returned.anchorTop()==-17,"saved anchor survives asynchronous data load after recreation");
  }
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            file = pathlib.Path(directory) / "Library.java"
            file.write_text(harness)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory, str(file)], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            run = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.Library"], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


    def test_management_deletes_only_confirmed_visible_records_and_preserves_failures(self):
        source = (ROOT / 'inject/java/mi/tiktokmi/LabPage.java').read_text()
        methods = '\n'.join(method(source, name) for name in ('private void removeSelected(', 'private void deleteSelection(', 'private boolean active(', 'private boolean owns(', 'private boolean browsing('))
        harness = r'''package mi.tiktokmi;
import java.util.*;
class Context{}
class LabRecord{String scope="one",id;LabRecord(String s){id=s;}LabRecord copy(){return new LabRecord(id);}}
class LabPlayback{static String owner="one";static String scope(){return owner;}}
class LabJobs{static Set<String> running=new HashSet<>();static boolean busy(LabRecord r){return running.contains(r.id);}}
class LabStore{static Set<String> deleted=new LinkedHashSet<>(),files=new LinkedHashSet<>();static void delete(Context c,String s,String id){if(id.equals("bad"))throw new IllegalStateException();deleted.add(id);}static void removeVideo(Context c,LabRecord r){files.add(r.id);}}
class LabNativeLibrary{static Set<String> removed;static void recordsRemoved(String owner,Set<String> ids){removed=ids;}}
class Lab{static boolean accept=true;static Queue<Runnable> tasks=new ArrayDeque<>();static Main MAIN=new Main();static boolean enqueue(Runnable r){if(!accept)return false;tasks.add(r);return true;}static class Main{Queue<Runnable> tasks=new ArrayDeque<>();void post(Runnable r){tasks.add(r);}void drain(){while(!tasks.isEmpty())tasks.remove().run();}}}
class LabUi{interface Click{void run(Object d,int w);}static String message="",title="";static Dialog open;static void notice(Object a,String s){message=s;}static Dialog dialog(Object a,String s){title=s;return new Dialog();}static class Dialog{Click positive;Dialog setMessage(String s){return this;}Dialog setPositiveButton(String s,Click c){positive=c;return this;}Dialog setNegativeButton(String s,Click c){return this;}}}
public class Management extends Context{
 final Management activity=this;String scope="one",page="library";int generation;long managementOperation;boolean managing=true,deleting,dead;Set<String> selectedRecords=new LinkedHashSet<>();List<LabRecord> visibleRecords=new ArrayList<>();
 boolean isFinishing(){return false;}boolean isDestroyed(){return dead;}Context getApplicationContext(){return this;}void paintCards(){}void reload(){}void showRecordDialog(LabUi.Dialog d){LabUi.open=d;}
''' + methods + r'''
 static void check(boolean v,String s){if(!v)throw new AssertionError(s);}
 static Management rows(String... ids){Management m=new Management();for(String id:ids){m.visibleRecords.add(new LabRecord(id));m.selectedRecords.add(id);}return m;}
 public static void main(String[] args){
  Management m=rows("good","busy","bad");m.selectedRecords.add("hidden");LabJobs.running.add("busy");m.removeSelected(true);check(LabUi.title.contains("3"),"confirmation freezes only selected visible rows");check(LabStore.deleted.isEmpty(),"opening confirmation cannot delete anything");
  LabUi.open.positive.run(null,0);check(m.deleting&&Lab.tasks.size()==1,"accepted deletion has one background operation");m.removeSelected(true);check(Lab.tasks.size()==1,"repeat click cannot enqueue another delete");
  m.visibleRecords.clear();m.visibleRecords.add(new LabRecord("other"));Lab.tasks.remove().run();Lab.MAIN.drain();check(LabStore.deleted.equals(Collections.singleton("good")),"frozen selection survives filter changes; hidden and busy rows are untouched");check(!m.deleting&&!m.selectedRecords.contains("good")&&m.selectedRecords.contains("bad")&&m.selectedRecords.contains("busy"),"failed and running rows remain retryable");check(LabUi.message.contains("已删除 1")&&LabUi.message.contains("已跳过")&&LabUi.message.contains("失败"),"partial success is reported accurately");
  Management files=rows("offline");files.removeSelected(false);LabUi.open.positive.run(null,0);Lab.tasks.remove().run();Lab.MAIN.drain();check(LabStore.files.contains("offline")&&!LabStore.deleted.contains("offline"),"offline-only removal preserves record");
  Management stale=rows("stale");stale.removeSelected(true);LabPlayback.owner="two";LabUi.open.positive.run(null,0);check(Lab.tasks.isEmpty(),"account switch invalidates confirmation");LabPlayback.owner="one";
  stale.removeSelected(true);LabUi.open.positive.run(null,0);LabPlayback.owner="two";Lab.tasks.remove().run();Lab.MAIN.drain();check(!LabStore.deleted.contains("stale"),"queued mutation stops after account switch");LabPlayback.owner="one";
  Management rejected=rows("retry");Lab.accept=false;rejected.removeSelected(true);LabUi.open.positive.run(null,0);check(!rejected.deleting&&LabUi.message.contains("重试"),"queue rejection releases pending state");
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            file = pathlib.Path(directory) / 'Management.java'
            file.write_text(harness)
            run = subprocess.run(['javac', '-encoding', 'UTF-8', '-d', directory, str(file)], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stderr)
            run = subprocess.run(['java', '-cp', directory, 'mi.tiktokmi.Management'], capture_output=True, text=True, timeout=10)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


if __name__ == "__main__":
    unittest.main()
