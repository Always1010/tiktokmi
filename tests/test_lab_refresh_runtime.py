"""Bursts of job notifications must not fill the library worker queue."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_export_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]


class LabRefreshRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_refresh_bursts_rejection_navigation_and_deleted_records(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabActivity.java").read_text()
        methods = "\n".join(method(source, signature) for signature in (
            "private boolean active(", "private boolean beginLoad(", "private void finishLoad(",
            "private void loadLibrary(", "private void libraryLoadError(", "private void loadRecord(",
            "private void reload(", "private boolean owns(", "private void edit(",
            "private void generate(", "private void summarize(", "private void requestSummary(", "private void paintSummary(",
        ))
        activity = '''package mi.tiktokmi;import android.content.*;import java.util.*;import java.io.*;
public class LabActivity extends Context{
 String page="library",scope="one",recordId="",answer="";int generation,paints,apiChecks;boolean resumed=true,loading,reloadPending,recordBuilt,autoSummary,waitingForSubtitles,visual;
 LabRecord record;File playerFile;List<LabRecord> records=new ArrayList<>();Set<String> offline=new LinkedHashSet<>();
 List<String> backPages=new ArrayList<>(),backIds=new ArrayList<>();Box cards=new Box();LabLibraryPlayer libraryPlayer;
 boolean isFinishing(){return false;}boolean isDestroyed(){return false;}
 Text summaryHint=new Text();static class Text{String value;void setText(String s){value=s;}}
 Object label(String s){return s;}void paintTags(){}void paintCards(){paints++;}void paintRecord(){paints++;if(page.equals("ai"))paintSummary();}
 void renderVideo(File f){playerFile=f;}void fail(String s){LabUi.notice(this,s);}
 String generationState(boolean visual){return "";}void retranslate(){}void renderAnswer(String s){answer=s;}void runAi(Runnable action){apiChecks++;action.run();}void showRecordDialog(LabUi.Dialog dialog){LabUi.open=dialog;}
 void build(){generation++;loading=false;reloadPending=false;record=null;if(page.equals("library"))loadLibrary();else loadRecord(true);}
 static class Box{void setVisibility(int v){}void removeAllViews(){}void addView(Object v){}}
 static class View{static final int VISIBLE=0;}static class LabLibraryPlayer{void refresh(){}}
''' + methods + r'''
 static void check(boolean v,String m){if(!v)throw new AssertionError(m);}
 public static void main(String[] args){
  LabActivity a=new LabActivity();
  for(int i=0;i<200;i++)a.loadLibrary();
  check(Lab.queue.size()==1,"a refresh burst queues one library read instead of exhausting the worker queue");
  Lab.one();check(Lab.queue.size()==1&&a.paints==1,"display completed data while scheduling one follow-up for intervening notifications");
  Lab.one();check(Lab.queue.isEmpty()&&!a.loading&&a.paints==2,"coalesced refresh settles without a loop");
  Lab.accept=false;a.loadLibrary();check(!a.loading,"rejected library read can be retried");Lab.accept=true;a.loadLibrary();Lab.one();check(a.paints==3,"retry paints library");
  a.page="detail";a.recordId="video";a.build();for(int i=0;i<200;i++)a.loadRecord(false);
  check(Lab.queue.size()==1,"record notifications also share one read");Lab.one();Lab.one();check(a.record!=null&&!a.loading,"record refresh settles");
  a.loadRecord(false);a.page="library";a.recordId="";a.build();int painted=a.paints;
  Lab.one();check(a.loading&&a.paints==painted,"old page completion cannot unlock or paint the current page");Lab.one();check(!a.loading,"new page owns its load state");
  a.page="detail";a.recordId="video";a.build();a.resumed=false;Lab.one();check(!a.loading,"background callback releases the read state");a.resumed=true;a.loadRecord(false);Lab.one();check(a.record!=null,"resume reads again");
  Lab.accept=false;a.loadRecord(false);check(!a.loading,"rejected record load is retryable");Lab.accept=true;
  LabStore.missing=true;a.loadRecord(false);Lab.one();check(a.page.equals("library")&&a.record==null&&a.loading,"deleted record discards stale actions and begins library load");Lab.one();check(!a.loading,"old record completion cannot clear the new library request");LabStore.missing=false;
  LabStore.fail=true;a.loadLibrary();Lab.one();check(!a.loading,"disk read failure releases loading state");LabStore.fail=false;
  LabRecord selected=new LabRecord();a.edit(selected,r->{} ,"saved");LabPlayback.owner="two";Lab.one();check(LabStore.writes==0,"account switch rejects a queued edit before storage mutation");
  LabPlayback.owner="one";a.edit(selected,r->{},"saved");Lab.one();check(LabStore.writes==1,"valid edit writes once");while(!Lab.queue.isEmpty())Lab.one();
  a.page="ai";a.recordId="video";LabStore.saved.visualSummary="saved visual";a.autoSummary=true;a.build();Lab.one();
  check(a.apiChecks==0&&LabJobs.summaries==0&&a.answer.equals("saved visual")&&a.summaryHint.value.contains("画面解读"),"default entry displays the saved visual result without generating a text summary");
  a.generate();check(a.apiChecks==0,"saved subtitles can be read without API configuration");
  a.visual=true;a.summarize();check(a.apiChecks==0&&a.answer.equals("saved visual"),"reading the selected saved mode does not check credentials");
  a.requestSummary();check(a.apiChecks==0&&LabUi.open!=null,"saved mode requires an explicit regeneration action");
  LabPlayback.owner="two";LabUi.open.positive.click(null,0);check(a.apiChecks==0,"old-account confirmation cannot regenerate");LabPlayback.owner="one";
  a.requestSummary();a.recordId="other";LabUi.open.positive.click(null,0);check(a.apiChecks==0,"confirmation cannot target a different video after navigation");a.recordId="video";
  a.requestSummary();LabUi.open.positive.click(null,0);check(a.apiChecks==1&&LabJobs.forced&&LabJobs.selectedVisual,"confirmed regeneration preserves the chosen mode");
  LabStore.saved.summary="saved text";a.visual=false;a.autoSummary=true;a.loadRecord(false);Lab.one();check(a.apiChecks==1&&a.answer.equals("saved text"),"another entry reuses the saved text mode without a request");
  LabStore.saved.visualSummary="";a.visual=true;a.paintSummary();check(a.answer.equals("saved text")&&a.summaryHint.value.contains("字幕解读"),"switching to an absent visual mode retains the saved text answer");
  a.requestSummary();check(a.apiChecks==2&&!LabJobs.forced&&LabJobs.selectedVisual,"an explicit request can generate the missing mode");
  LabStore.saved.summary="";a.autoSummary=true;a.loadRecord(false);Lab.one();check(a.apiChecks==3,"a video with no saved result can still start its first summary");
 }
}'''
        sources = {
            "mi/tiktokmi/LabActivity.java": activity,
            "android/content/Context.java": 'package android.content;public class Context{public Context getApplicationContext(){return this;}}',
            "mi/tiktokmi/LabRecord.java": 'package mi.tiktokmi;class LabRecord{String scope="one",id="video",error="",summary="",visualSummary="";boolean sentenceTranslationPending;LabRecord copy(){return this;}boolean bilingualComplete(){return true;}}',
            "mi/tiktokmi/LabStore.java": '''package mi.tiktokmi;import java.util.*;import java.io.*;import android.content.*;class LabStore{
 static boolean missing,fail;static int writes;static LabRecord saved=new LabRecord();interface Editor{void apply(LabRecord r);}static void update(Context c,String owner,String id,Editor e){writes++;}
 static List<LabRecord> list(Context c,String owner){if(fail)throw new IllegalStateException();return new ArrayList<>();}
 static LabRecord get(Context c,String owner,String id){return missing?null:saved;}static boolean offline(Context c,LabRecord r){return false;}static File video(Context c,LabRecord r){return null;}}''',
            "mi/tiktokmi/LabJobs.java": '''package mi.tiktokmi;class LabJobs{static int summaries;static boolean forced,selectedVisual;static boolean busy(LabRecord r){return false;}static String kind(LabRecord r){return "";}
 static void generate(android.content.Context c,LabRecord r){}static void summarize(android.content.Context c,LabRecord r,boolean visual){summarize(c,r,visual,false);}static void summarize(android.content.Context c,LabRecord r,boolean visual,boolean force){summaries++;forced=force;selectedVisual=visual;}}''',
            "mi/tiktokmi/LabPlayback.java": 'package mi.tiktokmi;class LabPlayback{static String owner="one";static String scope(){return owner;}}',
            "mi/tiktokmi/LabUi.java": '''package mi.tiktokmi;class LabUi{static Dialog open;static void notice(android.content.Context c,String s){}static Object button(android.content.Context c,String s,Runnable r){return r;}
 interface Click{void click(Object d,int w);}static Dialog dialog(android.content.Context c,String s){return new Dialog();}static class Dialog{Click positive;Dialog setMessage(String s){return this;}Dialog setPositiveButton(String s,Click c){positive=c;return this;}Dialog setNegativeButton(String s,Click c){return this;}}}''',
            "mi/tiktokmi/Lab.java": '''package mi.tiktokmi;class Lab{static boolean accept=true;static final java.util.List<Runnable> queue=new java.util.ArrayList<>();static boolean enqueue(Runnable r){if(!accept)return false;queue.add(r);return true;}static void io(Runnable r){enqueue(r);}static void one(){queue.remove(0).run();}static final Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}}''',
        }
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
            result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / p) for p in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.LabActivity"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
