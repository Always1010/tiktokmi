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
        source = (ROOT / "inject/java/mi/tiktokmi/LabPage.java").read_text()
        methods = "\n".join(method(source, signature) for signature in (
            "private boolean browsing(", "private boolean active(", "private boolean beginLoad(", "private void finishLoad(",
            "private void loadLibrary(", "private void libraryLoadError(", "private void loadRecord(",
            "private void reload(", "private boolean owns(", "private void edit(",
            "private void generate(", "private void submitSummary(", "private void summarize(", "private void requestSummary(", "private void paintSummary(",
        ))
        activity = '''package mi.tiktokmi;import android.content.*;import java.util.*;import java.io.*;
public class LabActivity extends Context{
 final LabActivity activity=this;
 String filter="all",page="library",scope="one",recordId="",answer="";int generation,paints,apiChecks;boolean resumed=true,loading,reloadPending,recordBuilt,autoSummary,waitingForSubtitles,visual;
 LabRecord record;File playerFile;List<LabRecord> records=new ArrayList<>();Set<String> offline=new LinkedHashSet<>();
 List<String> backPages=new ArrayList<>(),backIds=new ArrayList<>();Box cards=new Box();LabLibraryPlayer libraryPlayer;
 boolean isFinishing(){return false;}boolean isDestroyed(){return false;}
 Text summaryHint=new Text();static class Text{String value;void setText(String s){value=s;}}
 Object label(String s){return s;}void paintStatus(){}void paintTags(){}void paintCards(){paints++;}void paintRecord(){paints++;if(page.equals("ai"))paintSummary();}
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
  a.loadLibrary();a.filter="history";a.build();int beforeHistory=a.paints;Lab.one();check(a.paints==beforeHistory&&a.loading,"old all-results callback cannot paint or unlock history filter");Lab.one();check(LabStore.histories==0&&a.records.isEmpty()&&!a.loading,"legacy history uses the same complete library without its old index");
  a.filter="all";a.build();Lab.one();check(a.records.isEmpty(),"all filter returns to the complete library query");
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
 static boolean missing,fail;static int writes,histories;static LabRecord saved=new LabRecord();interface Editor{void apply(LabRecord r);}static LabRecord updateIfPresent(Context c,String owner,String id,Editor e){writes++;return saved;}
 static List<LabRecord> history(Context c,String owner){histories++;return java.util.Collections.singletonList(saved);}
 static List<LabRecord> list(Context c,String owner){if(fail)throw new IllegalStateException();return new ArrayList<>();}
 static LabRecord get(Context c,String owner,String id){return missing?null:saved;}static boolean offline(Context c,LabRecord r){return false;}static File video(Context c,LabRecord r){return null;}}''',
            "mi/tiktokmi/LabJobs.java": '''package mi.tiktokmi;class LabJobs{static int summaries;static boolean forced,selectedVisual;static boolean canSummarize(LabRecord r){return true;}static String status(LabRecord r){return "";}static boolean busy(LabRecord r){return false;}static String kind(LabRecord r){return "";}
 static void generate(android.content.Context c,LabRecord r){}static boolean summarize(android.content.Context c,LabRecord r,boolean visual){return summarize(c,r,visual,false);}static boolean summarize(android.content.Context c,LabRecord r,boolean visual,boolean force){summaries++;forced=force;selectedVisual=visual;return true;}}''',
            "mi/tiktokmi/LabPlayback.java": 'package mi.tiktokmi;class LabPlayback{static String owner="one";static String scope(){return owner;}}',
            "mi/tiktokmi/LabUi.java": '''package mi.tiktokmi;class LabUi{static Dialog open;static void notice(android.content.Context c,String s){}static Object button(android.content.Context c,String s,Runnable r){return r;}
 interface Click{void click(Object d,int w);}static Dialog dialog(android.content.Context c,String s){return new Dialog();}static class Dialog{Click positive;Dialog setMessage(String s){return this;}Dialog setPositiveButton(String s,Click c){positive=c;return this;}Dialog setNegativeButton(String s,Click c){return this;}}}''',
            "mi/tiktokmi/Lab.java": '''package mi.tiktokmi;class Lab{static void confirmAi(android.content.Context c,LabRecord r,Runnable action){((LabActivity)c).apiChecks++;action.run();}static boolean accept=true;static final java.util.List<Runnable> queue=new java.util.ArrayList<>();static boolean enqueue(Runnable r){if(!accept)return false;queue.add(r);return true;}static void io(Runnable r){enqueue(r);}static void one(){queue.remove(0).run();}static final Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}}''',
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


    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_library_generation_details_use_selected_record_and_reject_stale_callbacks(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabPage.java").read_text()
        methods = "\n".join(method(source, signature) for signature in (
            "private void showAiDetails()", "private void showAiDetails(LabRecord", "private boolean active(", "private boolean owns(",
        ))
        harness = r'''package mi.tiktokmi;import android.widget.*;
public class LabActivity {
 final LabActivity activity=this;
 String scope="one";int generation,shown,history;boolean visual;LabRecord record;TextView question;LabUi.Dialog dialog,recordDialog;
 boolean isFinishing(){return false;}boolean isDestroyed(){return false;}Object getApplicationContext(){return this;}int dp(int n){return n;}
 void showRecordDialog(LabUi.Dialog d){dialog=d;recordDialog=d;shown++;}void showAiHistory(LabRecord r,boolean summaries,int offset){history++;}
''' + methods + r'''
 static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
 public static void main(String[] args){
  LabRecord selected=new LabRecord();selected.id="selected";selected.summaryGeneration="selected report";
  LabActivity a=new LabActivity();a.showAiDetails(selected);check(a.shown==1&&a.record==null,"library opens selected record without a detail-page record");
  a.dialog.items.click(null,2);check(Lab.queue.size()==1,"selected report read queued");Lab.run();check(a.shown==2&&TextView.last.equals("selected report"),"library displays selected report");
  a.showAiDetails(selected);a.dialog.items.click(null,0);Lab.run();check(LabOpenAi.id.equals("selected"),"preview belongs to selected library video");
  a.showAiDetails(selected);a.dialog.items.click(null,2);a.showAiDetails(new LabRecord());int dialogs=a.shown;Lab.run();check(a.shown==dialogs,"late result cannot replace another selected video menu on the same page");
  a.showAiDetails(selected);a.dialog.items.click(null,4);check(a.history==1,"all request history is reachable from library");
  a.showAiDetails(selected);LabUi.Dialog stale=a.dialog;a.generation++;stale.items.click(null,2);check(Lab.queue.isEmpty(),"old page cannot enqueue report read");
  a.showAiDetails(selected);a.dialog.items.click(null,2);int before=a.shown;a.generation++;Lab.run();check(a.shown==before,"late report does not reopen on another page");
  a.showAiDetails(selected);a.dialog.items.click(null,2);before=a.shown;LabPlayback.owner="two";Lab.run();check(a.shown==before,"account switch rejects queued report display");
  LabPlayback.owner="one";a.showAiDetails(selected);a.dialog.items.click(null,1);check(Lab.queue.isEmpty(),"library has no unrelated question draft to preview");
  Lab.accept=false;before=a.shown;a.showAiDetails(selected);a.dialog.items.click(null,2);check(Lab.queue.isEmpty()&&a.shown==before+1,"rejected queue leaves no pending work");
 }
}
class LabRecord {String scope="one",id="",summary="saved",visualSummary="",summaryGeneration="",visualGeneration="",lastGeneration="";LabRecord copy(){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.summary=summary;r.visualSummary=visualSummary;r.summaryGeneration=summaryGeneration;r.visualGeneration=visualGeneration;r.lastGeneration=lastGeneration;return r;}boolean bilingualComplete(){return true;}}
class LabPlayback {static String owner="one";static String scope(){return owner;}}
class Lab {static boolean accept=true;static java.util.List<Runnable> queue=new java.util.ArrayList<>();static boolean enqueue(Runnable r){if(!accept)return false;queue.add(r);return true;}static void run(){queue.remove(0).run();}static Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}}
class LabAiConfig {static class Snapshot{}static Snapshot load(Object c){return new Snapshot();}}
class LabOpenAi {static String id;static org.json.JSONObject preview(LabAiConfig.Snapshot c,LabRecord r,String q,boolean v){id=r.id;return new org.json.JSONObject("preview "+id);}}
class LabUi {static final int INK=0;interface Click{void click(Object d,int w);}static Dialog dialog(Object a,String s){return new Dialog();}static TextView text(Object a,String s,int size,int color){return new TextView(s);}static void notice(Object a,String s){}static class Dialog{Click items;Dialog setItems(String[] s,Click c){items=c;return this;}Dialog setNegativeButton(String s,Click c){return this;}Dialog setPositiveButton(String s,Click c){return this;}Dialog setView(Object v){return this;}}}
'''
        sources = {
            "mi/tiktokmi/LabActivity.java": harness,
            "org/json/JSONObject.java": 'package org.json;public class JSONObject{String s;public JSONObject(String s){this.s=s;}public String toString(int indent){return s;}}',
            "android/widget/TextView.java": 'package android.widget;public class TextView{public static String last;String s;public TextView(String s){this.s=s;last=s;}public String getText(){return s;}public void setTextIsSelectable(boolean b){}public void setPadding(int a,int b,int c,int d){}}',
            "android/widget/ScrollView.java": 'package android.widget;public class ScrollView{public ScrollView(Object c){}public void addView(Object v){}}',
        }
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
            result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / p) for p in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.LabActivity"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
