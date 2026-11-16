"""Run the native playback bridge against reused cells and a shared player manager."""
import pathlib
import re
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

DOUBLES = {
    "mi/tiktokmi/LabNativeLibrary.java": "package mi.tiktokmi;class LabNativeLibrary{static android.app.Activity host;static int progressEvents;static boolean owns(android.app.Activity a){return a!=null&&a==host;}static void progress(Object controller,String id){progressEvents++;}}",
    "android/content/Context.java": "package android.content;public class Context{}",
    "android/graphics/Rect.java": "package android.graphics;public class Rect{public int left,top,right=400,bottom=800;public int width(){return right-left;}public int height(){return bottom-top;}public int centerX(){return (left+right)/2;}public int centerY(){return (top+bottom)/2;}public boolean contains(int x,int y){return left<=x&&x<right&&top<=y&&y<bottom;}}",
    "android/view/View.java": """package android.view;public class View{public View root=this;public boolean shown=true,attached=true,visible=true;public int x,y,screenX,screenY,width=400,height=800;public boolean isShown(){return shown;}public boolean isAttachedToWindow(){return attached;}public View getRootView(){return root;}public boolean getGlobalVisibleRect(android.graphics.Rect r){r.left=Math.max(0,x);r.top=Math.max(0,y);r.right=Math.min(400,x+width);r.bottom=Math.min(800,y+height);return visible&&r.width()>0&&r.height()>0;}public void getWindowVisibleDisplayFrame(android.graphics.Rect r){r.left=root.screenX;r.top=root.screenY;r.right=r.left+400;r.bottom=r.top+800;}public void getLocationOnScreen(int[] at){at[0]=root.screenX+x;at[1]=root.screenY+y;}public int getWidth(){return width;}public int getHeight(){return height;}}""",
    "android/view/Window.java": "package android.view;public class Window{final View root=new View();public View getDecorView(){return root;}}",
    "android/app/Activity.java": "package android.app;public class Activity extends android.content.Context{final android.view.Window window=new android.view.Window();public android.view.Window getWindow(){return window;}}",
    "android/os/Looper.java": """package android.os;public class Looper{private static final Looper MAIN=new Looper();public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return MAIN;}}""",
    "android/os/Handler.java": "package android.os;public class Handler{public Handler(Looper looper){}public boolean post(Runnable task){task.run();return true;}}",
    "android/os/SystemClock.java": "package android.os;public class SystemClock{public static long now=1000;public static long uptimeMillis(){return now;}}",
    "android/net/Uri.java": "package android.net;public class Uri{public static String encode(String value){return java.net.URLEncoder.encode(value,java.nio.charset.StandardCharsets.UTF_8);}}",
    "mi/tiktokmi/LabConfig.java": """package mi.tiktokmi;class LabConfig{
 static final Prefs values=new Prefs();static Prefs prefs(android.content.Context c){return values;}
 static boolean autoCaptions(android.content.Context c){return values.visible;}
 static class Prefs{boolean visible=true;Prefs edit(){return this;}Prefs putBoolean(String key,boolean value){if(!key.equals("auto_captions"))throw new AssertionError(key);visible=value;return this;}void apply(){}}
}
""",
    "mi/tiktokmi/Lab.java": "package mi.tiktokmi;class Lab{static boolean active;static final android.os.Handler MAIN=new android.os.Handler(android.os.Looper.getMainLooper());static boolean enabled(){return active;}}",
    "mi/tiktokmi/LabOverlay.java": "package mi.tiktokmi;class LabOverlay{static int changes;static void playbackChanged(){changes++;}}",
    "mi/tiktokmi/Version.java": 'package mi.tiktokmi;class Version{static String TIKTOK="47.2.41";}',
    "mi/tiktokmi/Account.java": 'package mi.tiktokmi;class Account{static String current="123",live="123";static boolean known;static String id(){return current;}static String liveId(){return live;}static boolean identityKnown(){return known;}}',
    "mi/tiktokmi/Margy.java": "package mi.tiktokmi;class Margy{static android.content.Context current=new android.content.Context();static android.content.Context context(){return current;}}",
    "mi/tiktokmi/VideoActions.java": """package mi.tiktokmi;class VideoActions{static Object current;static final java.util.Map<android.app.Activity,Object> visible=new java.util.IdentityHashMap<>();static Object downloadPost(){return current;}static Object downloadPost(android.app.Activity activity){return visible.get(activity);}static void selected(Object holder,Object post){current=post;visible.put(Watch.here(),post);LabPlayback.selected(holder,post);}}""",
    "mi/tiktokmi/Watch.java": "package mi.tiktokmi;class Watch{static android.app.Activity current;static android.app.Activity here(){return current;}}",
    "mi/tiktokmi/SponsorBlock.java": "package mi.tiktokmi;class SponsorBlock{static boolean photos(Object value){return ((Test.Post)value).photos;}}",
    "mi/tiktokmi/DownloadQuality.java": """package mi.tiktokmi;import java.util.*;class DownloadQuality{static List<String> all(Object value){return value instanceof List?(List<String>)value:Collections.emptyList();}static String first(Object value){List<String> values=all(value);return values.isEmpty()?null:values.get(0);}}""",
    "mi/tiktokmi/LabRecord.java": """package mi.tiktokmi;import java.util.*;class LabRecord{String scope="",id="",title="",author="",shareUrl="",coverUrl="";long durationMs;List<String> sources=new ArrayList<>();}""",
}

HARNESS = r'''package mi.tiktokmi;import android.app.Activity;import android.view.View;import java.util.*;
public class Test {
 public static class Post{
  String id;boolean photos;Video video=new Video();Post(String id){this.id=id;}
  public String getAid(){return id;}public Video getVideo(){return video;}
  public String getDesc(){return "A video";}public Author getAuthor(){return new Author();}
  public Object getMusic(){throw new AssertionError("video snapshots must never use the unrelated music track");}
 }
 public static class Author{public String getUniqueId(){return "creator";}public String getNickname(){return "Creator";}}
 public static class Video{
  public long getDuration(){return 10000;}
  public List<String> getPlayAddr(){return Arrays.asList("https://video.test/play","http://video.test/insecure");}
  public List<String> getDownloadNoWatermarkAddr(){return Arrays.asList("https://video.test/play","https://video.test/original");}
  public List<String> getDownloadAddr(){return Arrays.asList("https://video.test/download");}
  public List<String> getCover(){return Arrays.asList("https://video.test/cover");}
 }
 public static class Holder{final View view;Holder(View view){this.view=view;}public View getContentView(){return view;}}
 public static class Manager{
  String source="a";boolean running=true;int pauses,resumes,seeks;float seekValue;long length=10000;
  public String LJLIIIL(){return source;}public boolean isPlaying(){return running;}
  public long getCurrentPosition(){return 3000;}public long getDuration(){return length;}
  public void LIZ(){pauses++;running=false;}public void LJIILLIIL(){resumes++;running=true;}
  public void seek(float percent){seeks++;seekValue=percent;}
 }
 public static class Owner{
  Post post;NativeCell cell;final Manager manager;Owner(Post post,Manager manager){this.post=post;this.manager=manager;}
  public Post LLJJJIL(){return post;}public Manager getPlayerManager(){return manager;}
  public NativeCell LLLILZ(){return cell;}
 }
 public static class NativeCell{
  Post post;final Renderer renderer;NativeCell(Post post,View view){this.post=post;renderer=new Renderer(view);}
  public Post getAweme(){return post;}public Renderer V(){return renderer;}
 }
 public static class Renderer{final View view;Renderer(View view){this.view=view;}public View getVideoView(){return view;}}
 static final Post A=new Post("a"),B=new Post("b");
 static final Manager manager=new Manager();static final Owner owner=new Owner(A,manager);
 static final Activity activity=new Activity();static final View cell=new View();
 static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
 static void start(){Lab.active=true;VideoActions.current=A;cell.root=activity.getWindow().getDecorView();LabPlayback.selected(new Holder(cell),A);LabPlayback.event(owner,"a",true);}
 static void observations(){
  Lab.active=false;VideoActions.current=A;LabPlayback.selected(new Holder(cell),A);LabPlayback.event(owner,"a",true);LabPlayback.paused(owner,"a");
  check(LabPlayback.id().isEmpty()&&LabOverlay.changes==0,"disabled lab ignores all player observations");
  LabNativeLibrary.host=activity;Watch.current=activity;cell.root=activity.getWindow().getDecorView();
  LabPlayback.selected(new Holder(cell),A);LabPlayback.event(owner,"a",true);
  check(LabNativeLibrary.progressEvents==1&&LabPlayback.matches(activity,"a"),"an explicitly opened library player reports readiness with the laboratory disabled");
  LabPlayback.paused(owner,"a");
  LabNativeLibrary.host=null;LabPlayback.clear();LabOverlay.changes=0;
  Lab.active=true;VideoActions.visible.put(activity,A);LabPlayback.seed(activity);
  check(LabPlayback.id().equals("a")&&LabPlayback.visible(activity),"enabling on an already paused visible video seeds the floating entry without a playback callback");
  LabPlayback.clear();VideoActions.visible.clear();
  Lab.active=true;cell.root=activity.getWindow().getDecorView();LabPlayback.selected(new Holder(cell),A);
  Owner prefetched=new Owner(B,new Manager());LabPlayback.event(prefetched,"a",true);
  check(LabPlayback.position()==0,"callback ID must match the controller's actual post");
  LabPlayback.event(prefetched,"b",true);check(LabPlayback.id().equals("a")&&LabPlayback.position()==0,"prefetched controller cannot replace visible video");
  LabPlayback.event(owner,"a",true);check(LabPlayback.position()==3000&&LabPlayback.playing(),"visible controller is observed");
  VideoActions.current=B;LabPlayback.selected(new Holder(cell),B);
  check(LabPlayback.id().equals("b")&&LabPlayback.position()==0&&!LabPlayback.toggle("a"),"new cell selection clears the old manager");
  LabPlayback.event(owner,"a",true);check(LabPlayback.id().equals("b"),"late callback cannot steal visible selection");
  VideoActions.current=null;LabPlayback.event(owner,"a",true);
  check(LabPlayback.id().equals("b"),"late callback cannot steal selected cell while the native lookup is temporarily unavailable");
  LabPlayback.clear();check(LabPlayback.id().isEmpty()&&LabPlayback.position()==0&&LabPlayback.duration()==0&&!LabPlayback.visible(activity),"account reset drops selected video and player");
 }
 static void controls(){
  start();check(LabPlayback.toggle("a")&&manager.pauses==1&&!manager.running,"verified native pause operation dispatched");
  check(LabPlayback.toggle("a")&&manager.resumes==1&&manager.running,"verified native resume operation dispatched");
  check(!LabPlayback.toggle("b")&&!LabPlayback.seek("b",20),"wrong requested video cannot control player");
  check(LabPlayback.matches(activity,"a")&&!LabPlayback.matches(new Activity(),"a")&&!LabPlayback.matches(activity,"b"),"transcript observation belongs to the matching native video and host");
  manager.source="b";int seeks=manager.seeks;
  check(!LabPlayback.matches(activity,"a"),"a reused manager with another source cannot highlight a stale transcript");
  check(!LabPlayback.toggle("a")&&!LabPlayback.seek("a",20)&&manager.pauses==1&&manager.resumes==1&&manager.seeks==seeks,"reused shared manager source blocks stale controls");
  manager.source="a";owner.post=B;
  check(!LabPlayback.toggle("a")&&!LabPlayback.seek("a",20),"reused controller post blocks stale controls");owner.post=A;
  check(LabPlayback.seek("a",2500)&&Math.abs(manager.seekValue-25f)<.001f,"seek uses native percent units");
  check(LabPlayback.seek("a",Long.MAX_VALUE)&&Math.abs(manager.seekValue-99.99f)<.002f,"seek clamps before the media end");
  check(LabPlayback.seek("a",-100)&&manager.seekValue==0f,"negative seek clamps to start");
  manager.length=0;check(!LabPlayback.seek("a",10),"unknown duration cannot seek");manager.length=10000;
  Version.TIKTOK="unverified";check(!LabPlayback.toggle("a"),"obfuscated control names are gated to verified version");Version.TIKTOK="47.2.41";
  manager.running=false;LabPlayback.paused(new Owner(A,manager),"a");LabPlayback.paused(owner,"b");LabPlayback.paused(owner,"a");
  check(!LabPlayback.playing(),"paused state agrees with the native player");
  LabPlayback.clear();check(!LabPlayback.toggle("a")&&!LabPlayback.seek("a",10),"cleared account cannot control old player");
 }
 static void visibility(){
  start();Activity other=new Activity();
  check(LabPlayback.visible(activity)&&!LabPlayback.visible(other),"selected cell belongs only to its owning activity root");
  cell.shown=false;check(!LabPlayback.visible(activity),"hidden cell does not claim visibility");cell.shown=true;
  cell.attached=false;check(!LabPlayback.visible(activity),"detached cell does not claim visibility");cell.attached=true;
  VideoActions.visible.put(activity,B);
  check(!LabPlayback.visible(activity),"a stale shown cell cannot override the actually visible native post");
  VideoActions.visible.put(activity,A);check(LabPlayback.visible(activity),"matching native current post remains visible");
 }
 static void repeatedVideo(){
  start();LabPlayback.selected(new Holder(cell),A);
  check(LabPlayback.position()==3000,"repeated selection of the same cell retains its player");
  Activity other=new Activity();View next=new View();next.root=other.getWindow().getDecorView();
  owner.cell=new NativeCell(A,cell);Watch.current=other;
  LabPlayback.selected(new Holder(next),A);
  VideoActions.current=new Post("a");
  LabRecord reopened=LabPlayback.snapshot();
  check(reopened!=null&&reopened.id.equals("a")&&reopened.scope.equals("123"),"a separate native post instance on another screen retains the same storage identity");
  check(LabPlayback.position()==0&&!LabPlayback.playing(),"same video in another cell drops the previous player observation");
  check(!LabPlayback.toggle("a")&&manager.pauses==0,"new cell cannot control the old screen's same-ID player");
  LabPlayback.event(owner,"a",true);
  check(LabPlayback.position()==0&&!LabPlayback.toggle("a"),"late same-ID callback from another activity cannot restore the old player");
  Manager nextManager=new Manager();Owner nextOwner=new Owner(A,nextManager);nextOwner.cell=new NativeCell(A,next);
  LabPlayback.event(nextOwner,"a",true);
  check(LabPlayback.toggle("a")&&nextManager.pauses==1&&manager.pauses==0,"new cell binds its own same-ID player callback");
  LabPlayback.event(owner,"a",true);
  check(LabPlayback.toggle("a")&&nextManager.resumes==1&&manager.pauses==0,"late old-screen playback event cannot replace an already bound foreground player");
 }
 static void missedSelection(){
  start();Watch.current=activity;VideoActions.visible.put(activity,A);
  View next=new View();next.root=activity.getWindow().getDecorView();next.visible=false;
  Manager nextManager=new Manager();nextManager.source="b";
  Owner nextOwner=new Owner(B,nextManager);nextOwner.cell=new NativeCell(B,next);
  LabPlayback.event(nextOwner,"b",true);
  check(LabPlayback.id().equals("a"),"off-screen prefetched holder cannot replace selection");
  next.visible=true;next.y=700;
  LabPlayback.event(nextOwner,"b",true);
  check(LabPlayback.id().equals("a"),"an adjacent partly visible card cannot replace the current video");
  next.y=0;next.root=new View();LabPlayback.event(nextOwner,"b",true);
  check(LabPlayback.id().equals("a"),"a player in another activity cannot replace the foreground video");
  next.root=activity.getWindow().getDecorView();next.shown=false;
  LabPlayback.event(nextOwner,"b",true);check(LabPlayback.id().equals("a"),"hidden renderer cannot recover a selected video");
  next.shown=true;next.attached=false;
  LabPlayback.event(nextOwner,"b",true);check(LabPlayback.id().equals("a"),"detached renderer cannot recover a selected video");
  next.attached=true;nextManager.source="a";
  LabPlayback.event(nextOwner,"b",true);check(LabPlayback.id().equals("a"),"shared player source must match before recovery");
  nextManager.source="b";nextOwner.cell.post=A;
  LabPlayback.event(nextOwner,"b",true);check(LabPlayback.id().equals("a"),"native holder post must match before recovery");
  nextOwner.cell.post=B;cell.visible=false;
  LabPlayback.event(nextOwner,"b",true);
  check(LabPlayback.id().equals("b")&&LabPlayback.visible(activity),"native current holder recovers a missed description selection while the old cell stays attached and shown");
  check(VideoActions.current==B&&LabPlayback.snapshot().id.equals("b"),"recovery also updates menu actions and the captured video");
  check(LabPlayback.toggle("b")&&nextManager.pauses==1,"recovered selection controls its own player");
  LabPlayback.event(owner,"a",true);check(LabPlayback.id().equals("b"),"late old-video callback cannot undo recovery");
  LabPlayback.clear();VideoActions.current=A;VideoActions.visible.put(activity,A);LabPlayback.seed(activity);
  android.os.SystemClock.now+=200;LabPlayback.event(nextOwner,"b",false);
  check(LabPlayback.id().equals("b")&&LabPlayback.visible(activity),"progress recovers a seeded selection even without resume or description callbacks");
 }
 static void snapshot(){
  check(LabPlayback.scope().equals("123"),"initial library can use persisted identity before native service confirms it");
  Account.known=true;Account.live=null;check(LabPlayback.scope().equals("guest")&&Account.current.equals("123"),"confirmed logout cannot expose the persisted account library");
  Account.live="123";
  start();LabRecord r=LabPlayback.snapshot();
  check(r!=null&&r.id.equals("a")&&r.scope.equals("123")&&r.durationMs==10000,"snapshot captures selected video and account");
  check(r.sources.equals(Arrays.asList("https://video.test/play","https://video.test/original","https://video.test/download")),"snapshot uses deduplicated HTTPS video URLs");
  check(r.coverUrl.endsWith("/cover")&&r.shareUrl.endsWith("/@creator/video/a"),"snapshot carries cover and original link");
  VideoActions.current=null;check(LabPlayback.snapshot()!=null,"selected native cell provides temporary lookup fallback");
  VideoActions.current=B;check(LabPlayback.snapshot()==null,"snapshot cannot capture a different visible video");
  VideoActions.current=A;A.photos=true;check(LabPlayback.snapshot()==null,"photo posts are excluded");A.photos=false;
  Video old=A.video;A.video=null;check(LabPlayback.snapshot()==null,"missing source video is excluded");A.video=old;
  Account.current="invalid";Account.live="invalid";check(LabPlayback.scope().equals("guest"),"invalid account identifier is isolated as guest");
  Margy.current=null;check(LabPlayback.snapshot()==null,"no retained context fallback is used");
 }
 static void captionVisibility(){
  LabCaptionState captions=new LabCaptionState();captions.select("123:a");
  check(captions.wanted(activity,"123:a"),"existing automatic caption default remains enabled");
  captions.set(activity,"123:a",false);captions.select("123:b");
  check(!captions.wanted(activity,"123:b"),"closing captions persists on the next video");
  captions.select("123:a");check(!captions.wanted(activity,"123:a"),"returning to the video keeps captions closed");
  captions=new LabCaptionState();captions.select("123:a");
  check(!captions.wanted(new Activity(),"123:a"),"new state and activity read the saved closed preference");
  captions.set(activity,"123:a",true);captions.select("123:b");captions.set(activity,"123:a",false);
  check(captions.wanted(activity,"123:b"),"showing captions persists and stale video callbacks cannot hide them");
  captions.select("123:a");check(captions.wanted(activity,"123:a"),"returning to the video keeps captions shown");
  captions.clear();captions.set(activity,"123:a",false);captions.select("456:a");
  check(captions.wanted(activity,"456:a"),"account reset keeps the app display preference and rejects old callbacks");
  LabConfig.prefs(activity).edit().putBoolean("auto_captions",false).apply();
  check(!captions.wanted(activity,"456:a"),"settings changes apply immediately without a temporary override");
  captions.set(activity,"456:a",true);captions=new LabCaptionState();captions.select("456:a");
  check(captions.wanted(new Activity(),"456:a"),"new state restores the saved open preference");
  check(!captions.wanted(activity,"123:a"),"wrong video cannot render captions");
  captions.clear();captions.set(activity,"",false);captions.select("456:a");
  check(captions.wanted(activity,"456:a"),"empty selection cannot write the preference");
 }
 public static void main(String[] args){check(android.os.Looper.myLooper()==android.os.Looper.getMainLooper(),"harness starts on the main looper");switch(args[0]){case "observations":observations();break;case "controls":controls();break;case "visibility":visibility();break;case "snapshot":snapshot();break;case "captions":captionVisibility();break;case "missedSelection":missedSelection();break;case "missedSelectionLower":activity.getWindow().getDecorView().screenY=600;missedSelection();break;case "missedSelectionFloating":activity.getWindow().getDecorView().screenX=260;activity.getWindow().getDecorView().screenY=170;missedSelection();break;case "missedSelectionFloatingVertical":activity.getWindow().getDecorView().screenX=70;activity.getWindow().getDecorView().screenY=470;missedSelection();break;case "repeatedVideo":repeatedVideo();break;default:throw new AssertionError();}}
}'''


class LabPlaybackRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_native_bridge_rejects_stale_video_control(self):
        sources = dict(DOUBLES)
        for name in ("LabPlayback", "LabCaptionState", "NativeRead"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text(encoding="utf-8")
        player_tools = (ROOT / "inject/java/mi/tiktokmi/PlayerTools.java").read_text(encoding="utf-8")
        percent = re.search(r"static float percent\(long position,long duration\)\{[^}]+\}", player_tools)
        self.assertIsNotNone(percent, "production seek conversion must be available")
        sources["mi/tiktokmi/PlayerTools.java"] = "package mi.tiktokmi;class PlayerTools{static String aid(){return \"\";}static Object manager(){return null;}" + percent.group() + "}"
        sources["mi/tiktokmi/Test.java"] = HARNESS
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            built = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            for scenario in ("observations", "controls", "visibility", "snapshot", "captions", "missedSelection", "missedSelectionLower", "missedSelectionFloating", "missedSelectionFloatingVertical", "repeatedVideo"):
                with self.subTest(scenario=scenario):
                    run = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", scenario], capture_output=True, text=True, timeout=15)
                    self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


if __name__ == "__main__":
    unittest.main()
