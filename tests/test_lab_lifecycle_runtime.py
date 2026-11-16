"""Account changes invalidate queued UI actions and pending paid-request consent."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

DOUBLES = {
    "android/app/AlertDialog.java": "package android.app;public class AlertDialog{public interface Dismiss{void dismissed(Object d);}public static AlertDialog last;Dismiss listener;public void setOnDismissListener(Dismiss value){listener=value;}public void show(){last=this;}public void dismiss(){if(listener!=null)listener.dismissed(this);}}",
    "mi/tiktokmi/LabNativeLibrary.java": "package mi.tiktokmi;class LabNativeLibrary{static void accountChanged(){}static void resumed(android.app.Activity a){}static void capture(android.content.Context c,LabRecord r,Object post,long revision){}}",
    "mi/tiktokmi/VideoActions.java": "package mi.tiktokmi;class VideoActions{static Object downloadPost(android.app.Activity a){return null;}}",
    "mi/tiktokmi/LabCovers.java": "package mi.tiktokmi;class LabCovers{static void prefetch(android.content.Context c,LabRecord r){}}",
    "android/content/Context.java": "package android.content;public class Context{public Context getApplicationContext(){return this;}}",
    "android/content/Intent.java": "package android.content;public class Intent{public static final int FLAG_ACTIVITY_NEW_TASK=1,FLAG_ACTIVITY_REORDER_TO_FRONT=2;final java.util.Map<String,String> extras=new java.util.HashMap<>();public Intent(){}public Intent(Context c,Class<?> type){}public Intent putExtra(String key,String value){extras.put(key,value);return this;}public String getStringExtra(String key){return extras.get(key);}public Intent setClassName(String pkg,String name){return this;}public Intent addFlags(int flags){return this;}}",
    "android/app/Activity.java": "package android.app;public class Activity extends android.content.Context{public boolean finishing,destroyed;public int starts;public android.content.Intent lastIntent;public boolean isFinishing(){return finishing;}public boolean isDestroyed(){return destroyed;}public String getPackageName(){return \"test\";}public void startActivity(android.content.Intent i){starts++;lastIntent=i;}public void finish(){finishing=true;}}",
    "android/os/Looper.java": "package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}",
    "android/os/Handler.java": "package android.os;public class Handler{final java.util.Queue<Runnable> tasks=new java.util.concurrent.ConcurrentLinkedQueue<>();public Handler(Looper l){}public boolean post(Runnable task){tasks.add(task);return true;}public void drain(){for(Runnable task;(task=tasks.poll())!=null;)task.run();}}",
    "mi/tiktokmi/Version.java": "package mi.tiktokmi;class Version{static boolean LITE;}",
    "mi/tiktokmi/Watch.java": "package mi.tiktokmi;class Watch{static android.app.Activity current;static android.app.Activity here(){return current;}}",
    "mi/tiktokmi/LabPanels.java": "package mi.tiktokmi;class LabPanels{static int opens;static boolean canOpen=true;static android.content.Intent last;static boolean shown(android.app.Activity a){return false;}static boolean open(android.app.Activity a,android.content.Intent i){if(!canOpen)return false;opens++;last=i;return true;}static void accountChanged(android.app.Activity a){}static void close(android.app.Activity a){}}",
    "mi/tiktokmi/LabInlineDialog.java": "package mi.tiktokmi;class LabInlineDialog{static void dismissAll(android.app.Activity a){}}",
    "mi/tiktokmi/LabActivity.java": "package mi.tiktokmi;class LabActivity extends android.app.Activity{void accountChanged(){}}",
    "mi/tiktokmi/LabSummaryWindow.java": "package mi.tiktokmi;class LabSummaryWindow{static android.app.Activity remembered,restored;static void rememberForReturn(android.app.Activity a){remembered=a;}static void restoreAfterReturn(android.app.Activity a){restored=a;}}",
    "mi/tiktokmi/LabOverlay.java": "package mi.tiktokmi;class LabOverlay{static void attach(android.app.Activity a){}static void detach(android.app.Activity a){}static void accountChanged(){}}",
    "mi/tiktokmi/LabPlayback.java": "package mi.tiktokmi;class LabPlayback{static String owner=\"one\";static LabRecord next;static boolean showing;static boolean visible(android.app.Activity a){return showing;}static String scope(){return owner;}static LabRecord snapshot(){return next;}static void clear(){}static void seed(android.app.Activity a){}}",
    "mi/tiktokmi/LabRecord.java": "package mi.tiktokmi;class LabRecord{String scope,id;LabRecord(String owner){scope=owner;id=\"video\";}}",
    "mi/tiktokmi/LabStore.java": "package mi.tiktokmi;class LabStore{static int writes;static long revision;static long coverRevision(){return revision;}static LabRecord remember(android.content.Context c,LabRecord r,long expected){if(expected!=revision)return null;writes++;return r;}}",
    "mi/tiktokmi/LabJobs.java": "package mi.tiktokmi;class LabJobs{static boolean anyBusy(){return false;}}",
    "mi/tiktokmi/LabConfig.java": """package mi.tiktokmi;class LabConfig{
        static boolean configured=true,consent;static boolean enabled(android.content.Context c){return false;}
        static String key(android.content.Context c){return configured?"test-key":"";}static String model(android.content.Context c){return "test-model";}
        static Prefs prefs(android.content.Context c){return new Prefs();}static class Prefs{boolean getBoolean(String key,boolean fallback){return consent;}Prefs edit(){return this;}Prefs putBoolean(String key,boolean value){consent=value;return this;}void apply(){}}
    }""",
    "mi/tiktokmi/LabUi.java": """package mi.tiktokmi;class LabUi{
        interface Click{void run(Object dialog,int which);}static Click positive;static int dialogs,notices;
        static void notice(android.app.Activity a,String text){notices++;}static Builder dialog(android.app.Activity a,String text){dialogs++;return new Builder();}
        static class Builder{Builder setMessage(String text){return this;}Builder setPositiveButton(String text,Click action){positive=action;return this;}Builder setNegativeButton(String text,Click action){return this;}android.app.AlertDialog create(){return new android.app.AlertDialog();}}
    }""",
}

HARNESS = r'''package mi.tiktokmi;
import android.app.Activity;import java.util.concurrent.*;
public class Test {
 static int actions,finished,hidden;static boolean active=true;
 static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
 static void flush()throws Exception{CountDownLatch idle=new CountDownLatch(1);Lab.io(idle::countDown);check(idle.await(3,TimeUnit.SECONDS),"library queue drained");Lab.MAIN.drain();}
 public static void main(String[] args)throws Exception{
  Activity activity=new Activity();Watch.current=activity;LabRecord selected=new LabRecord("one");LabPlayback.next=selected;
  Lab.current(activity,r->actions++);flush();check(actions==1,"same-account foreground callback delivered");
  CountDownLatch blocked=new CountDownLatch(1),release=new CountDownLatch(1);
  Lab.io(()->{blocked.countDown();try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
  check(blocked.await(3,TimeUnit.SECONDS),"library worker blocked before queued snapshot");
  Lab.current(activity,r->actions++);LabPlayback.owner="two";release.countDown();flush();
  check(actions==1&&LabStore.writes==1,"account switch discards delayed old-account action before writing its snapshot");
  LabPlayback.owner="one";Lab.current(activity,r->actions++);activity.destroyed=true;flush();
  check(actions==1,"destroyed activity cannot receive delayed action");activity.destroyed=false;
  Lab.current(activity,r->actions++);Watch.current=new Activity();flush();
  check(actions==1,"background activity cannot receive delayed action");Watch.current=activity;
  LabUi.positive=null;Lab.confirmAi(activity,selected,()->actions++);check(LabUi.positive!=null&&!LabConfig.consent,"first request waits for consent");
  LabPlayback.owner="two";LabUi.positive.run(null,0);
  check(actions==1&&!LabConfig.consent,"old-account confirmation starts no request and grants no consent");
  Lab.confirmAi(activity,selected,()->actions++);check(actions==1&&LabUi.dialogs==1,"already stale record cannot open consent");
  LabPlayback.owner="one";Lab.confirmAi(activity,selected,()->actions++);LabUi.positive.run(null,0);
  check(actions==2&&LabConfig.consent,"valid confirmation grants consent and starts action");
  Lab.confirmAi(activity,selected,()->actions++);check(actions==3,"prior valid consent permits explicit current-account action");
  LabPlayback.owner="two";Lab.confirmAi(activity,selected,()->actions++);check(actions==3,"prior consent does not bypass account check");
  LabPlayback.owner="one";LabConfig.consent=false;
  Lab.confirmAi(activity,selected,()->actions++,()->active,()->hidden++,()->finished++);
  check(hidden==1&&finished==0,"prompt hides menu until it is dismissed");active=false;LabUi.positive.run(null,0);android.app.AlertDialog.last.dismiss();
  check(actions==3&&finished==1&&!LabConfig.consent,"expired menu consent neither runs nor grants permission, but finishes");
  active=true;Lab.confirmAi(activity,selected,()->actions++,()->active,()->hidden++,()->finished++);android.app.AlertDialog.last.dismiss();
  check(actions==3&&finished==2,"cancel invokes completion without starting action");
  Lab.confirmAi(activity,selected,()->actions++,()->active,()->hidden++,()->finished++);LabUi.positive.run(null,0);android.app.AlertDialog.last.dismiss();
  check(actions==4&&finished==3&&LabConfig.consent,"accept runs once and finishes after dismissal");
  Lab.confirmAi(activity,selected,()->actions++,()->active,()->hidden++,()->finished++);
  check(actions==5&&finished==4&&hidden==3,"prior consent finishes without temporarily hiding menu");
  LabPlayback.owner="two";actions=3;
  LabActivity library=new LabActivity();Lab.openTikTok(library);
  check(library.starts==1&&library.finishing,"return to video removes the laboratory screen from the task");
  Lab.openTikTok(activity);check(activity.starts==1&&!activity.finishing,"host activity is retained");
  Lab.open(activity,"appearance",null);check(Lab.internalNavigation(activity.lastIntent),"appearance settings use authenticated internal navigation");
  check(!Lab.internalNavigation(new android.content.Intent()),"external intents cannot impersonate laboratory navigation");
  check(LabSummaryWindow.remembered==activity,"opening settings remembers originating summary owner");
  LabConfig.configured=false;LabPlayback.owner="one";Lab.confirmAi(activity,selected,()->actions++);LabUi.positive.run(null,0);
  check("api".equals(activity.lastIntent.getStringExtra("page")),"missing key routes directly to API management");LabConfig.configured=true;
  LabPlayback.showing=true;int starts=activity.starts;
  for(String page:new String[]{"settings","library","detail","api","subtitles","models","prompts"})Lab.open(activity,page,selected);
  check(activity.starts==starts&&LabPanels.opens==7&&Lab.internalNavigation(LabPanels.last),"all video tool pages stay in their native player Activity");
  LabPanels.canOpen=false;check(!Lab.tryOpen(activity,"library",selected)&&activity.starts==starts,"failed panel handoff reports failure without launching another Activity");LabPanels.canOpen=true;
  LabConfig.configured=false;Lab.confirmAi(activity,selected,()->actions++);int opens=LabPanels.opens;LabPlayback.owner="two";LabUi.positive.run(null,0);
  check(LabPanels.opens==opens,"old-account API setup confirmation cannot navigate");LabPlayback.owner="one";LabUi.positive.run(null,0);
  check(activity.starts==starts&&"api".equals(LabPanels.last.getStringExtra("page")),"missing API setup does not take playback to another Activity");LabConfig.configured=true;LabPlayback.showing=false;
  LabPlayback.owner="one";CountDownLatch busy=new CountDownLatch(1),unblock=new CountDownLatch(1),drained=new CountDownLatch(64);
  Lab.io(()->{busy.countDown();try{unblock.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});
  check(busy.await(3,TimeUnit.SECONDS),"worker blocked for queue capacity check");for(int i=0;i<64;i++)check(Lab.enqueue(drained::countDown),"bounded queue has room");
  int notices=LabUi.notices;Lab.current(activity,r->actions++,()->finished++);check(finished==5,"rejected current read releases pending operation");check(LabUi.notices==notices+1,"rejected user action reports a retryable busy state");
  unblock.countDown();check(drained.await(3,TimeUnit.SECONDS),"queued work drains");flush();check(actions==3,"rejected action is not executed later");
  CountDownLatch reading=new CountDownLatch(1),allowRead=new CountDownLatch(1);Lab.io(()->{reading.countDown();try{allowRead.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){throw new AssertionError(e);}});check(reading.await(3,TimeUnit.SECONDS),"worker paused for deletion race");int writes=LabStore.writes,wasFinished=finished;Lab.current(activity,r->actions++,()->finished++);LabStore.revision++;allowRead.countDown();flush();check(actions==3&&LabStore.writes==writes&&finished==wasFinished+1,"deletion invalidates pending snapshot without recreating data or leaving the action pending");
 }
}'''


class LabLifecycleRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_account_switch_cancels_pending_ui_actions(self):
        sources = dict(DOUBLES)
        sources["mi/tiktokmi/Lab.java"] = (ROOT / "inject/java/mi/tiktokmi/Lab.java").read_text()
        sources["mi/tiktokmi/Test.java"] = HARNESS
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                target = work / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(source)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=10)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
