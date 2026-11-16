"""The library returns to its actual caller, and settings pages unwind in order."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_export_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class LabNavigationRuntimeTest(unittest.TestCase):
    def test_video_origin_settings_origin_and_api_editor(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabPage.java").read_text()
        harness = '''package mi.tiktokmi;import java.util.*;
class LabPanels {static void close(LabActivity a){a.finished=true;}}
class Activity {boolean finished;public void onBackPressed(){finished=true;}}
class Field {String text="draft";void setText(String v){text=v;}}
class LabRecord {String scope="one",id="video";long durationMs=10000;}
class LabNativeLibrary {static boolean returning;static int returns;static boolean returnTo(Object activity,String id,long position){if(returning)returns++;return returning;}}
class LabPlayback {static String owner="one",current="video";static int seeks;static String scope(){return owner;}static String id(){return current;}static boolean visible(Object a){return showing;}static boolean showing;static boolean seek(String id,long p){if(!id.equals(current))return false;seeks++;return true;}}
class Intent {Map<String,String> extras=new HashMap<>();String getStringExtra(String key){return extras.get(key);}Intent put(String key,String value){extras.put(key,value);return this;}}
class Lab {static boolean internalNavigation(Intent intent){return intent!=null;}static int opened;static void openTikTok(Object a){opened++;}}
class LabUi {static String notice="";static void notice(Object a,String text){notice=text;}}
class LabApiSettings {boolean blocked;boolean confirmLeave(Runnable leave){return blocked;}}
class LabAiSettings {boolean blocked;boolean confirmLeave(Runnable leave){return blocked;}}
public class LabActivity extends Activity {
 final LabActivity activity=this;
 String query="",tag="",libraryAnchor="";int libraryTop;Object libraryView;
 boolean managing,deleting;Set<String> selectedRecords=new HashSet<>();
 String filter="all",page="library",recordId="",detailTab="subtitles",scope="one";boolean visual,autoSummary,waitingForSubtitles,descriptionExpanded,startAfterSeek;int savedPosition;
 Field question=new Field();LabApiSettings apiEditor;LabAiSettings aiEditor;ArrayList<String> backPages=new ArrayList<>(),backIds=new ArrayList<>();
 List<LabRecord> visibleRecords=new ArrayList<>();LabRecord record;int opens;long nativePosition;void openNative(LabRecord r,long position){opens++;nativePosition=position;}boolean destroyed;boolean isFinishing(){return false;}boolean isDestroyed(){return destroyed;}
 void build(){}
''' + "\n".join(method(source, name) for name in (
            "private boolean browsing(", "private static String safePage(", "private static String safeId(", "private void navigate(", "private void acceptIntent(",
            "public void onBackPressed(", "private void performBack(", "void seekSummary(", "private void seek(",
        )) + '''
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 public static void main(String[] args){
  LabActivity video=new LabActivity();video.onBackPressed();
  check(video.finished,"a library opened from the video finishes back to that video");
  LabActivity settings=new LabActivity();settings.page="settings";settings.navigate("library","",false);settings.onBackPressed();
  check(settings.page.equals("settings")&&!settings.finished,"a library opened from settings returns to settings");
  settings.navigate("api","",false);settings.navigate("api_edit","profile-id",false);
  settings.apiEditor=new LabApiSettings();settings.apiEditor.blocked=true;settings.onBackPressed();
  check(settings.page.equals("api_edit"),"pending save or discard confirmation keeps editor open");
  settings.apiEditor.blocked=false;settings.onBackPressed();
  check(settings.page.equals("api")&&settings.recordId.isEmpty(),"editor save or back returns to API list");
  settings.apiEditor=null;settings.onBackPressed();check(settings.page.equals("settings"),"API list returns to settings");
  settings.navigate("prompts","",false);settings.aiEditor=new LabAiSettings();settings.aiEditor.blocked=true;settings.onBackPressed();
  check(settings.page.equals("prompts"),"unsaved prompt changes keep editor open");
  settings.aiEditor.blocked=false;settings.onBackPressed();check(settings.page.equals("settings"),"prompt editor returns to its actual settings parent");
  LabActivity nested=new LabActivity();nested.navigate("detail","first-video",false);nested.navigate("ai","first-video",false);
  nested.onBackPressed();check(nested.page.equals("detail")&&nested.recordId.equals("first-video"),"legacy question view preserves selected record");
  nested.onBackPressed();check(nested.page.equals("library")&&!nested.finished,"record returns to library");
  nested.onBackPressed();check(nested.finished,"library then returns to originating video");
  check(safePage("history").equals("library"),"legacy history route uses library");
  check(safePage("watch").equals("library"),"old custom playback state restores safely to library");
  LabActivity history=new LabActivity();history.navigate("history","",false);history.navigate("detail","video",false);history.onBackPressed();
  check(history.page.equals("library")&&history.filter.equals("all"),"legacy history detail returns to the unified complete library");history.onBackPressed();check(history.finished,"history filter does not add a duplicate library back stack entry");
  LabActivity saved=new LabActivity();saved.query="old search";saved.tag="old tag";saved.filter="history";saved.libraryAnchor="old";saved.libraryTop=100;
  saved.navigate("offline","",false);
  check(saved.page.equals("library")&&saved.filter.equals("offline")&&saved.query.isEmpty()&&saved.tag.isEmpty()&&saved.libraryAnchor.isEmpty()&&saved.libraryTop==0,"offline route clears hidden filters and scrolls to the saved files");
  saved.navigate("detail","video",false);saved.onBackPressed();
  check(saved.page.equals("library")&&saved.filter.equals("offline"),"offline details return to offline library");
  LabActivity firstOffline=new LabActivity();firstOffline.acceptIntent(new Intent().put("page","offline"));
  check(firstOffline.page.equals("library")&&firstOffline.filter.equals("offline"),"new page accepts offline route on its first launch");
  LabActivity wrongAccount=new LabActivity();wrongAccount.acceptIntent(new Intent().put("page","offline").put("scope","other"));
  check(wrongAccount.page.equals("library")&&wrongAccount.filter.equals("all"),"another account cannot select an offline route");
  LabActivity reader=new LabActivity();reader.page="detail";reader.recordId="video";reader.record=new LabRecord();
  reader.seekSummary("one","video",4321);check(reader.opens==1&&reader.nativePosition==4321,"summary timestamp opens native playback");
  int opens=reader.opens;reader.seekSummary("two","video",1000);reader.seekSummary("one","other",1000);
  LabPlayback.owner="two";reader.seekSummary("one","video",1000);LabPlayback.owner="one";reader.destroyed=true;reader.seekSummary("one","video",1000);reader.destroyed=false;
  check(reader.opens==opens,"stale account, video and destroyed reader cannot open playback");
  LabPlayback.showing=true;reader.seekSummary("one","video",2000);check(reader.opens==opens&&reader.finished&&LabPlayback.seeks==1,"current video seeks in place and closes its tool page without opening another player");
  LabPlayback.showing=false;LabNativeLibrary.returning=true;reader.seekSummary("one","video",2500);check(reader.opens==opens&&LabNativeLibrary.returns==1,"existing native queue is reused for timestamp jump");
  LabActivity library=new LabActivity();library.visibleRecords.add(new LabRecord());library.seekSummary("one","video",3000);
  check(library.opens==1&&library.nativePosition==3000&&library.page.equals("library"),"library summary keeps library page and opens native queue at time");
  LabPlayback.showing=true;int libraryOpens=library.opens;library.seekSummary("one","video",3500);check(library.opens==libraryOpens&&library.finished&&LabPlayback.seeks==2,"library timestamp also seeks matching current video without reloading");LabPlayback.showing=false;
  library.seekSummary("one","missing",3000);check(library.opens==1,"missing result cannot escape the visible queue");
  for(String page:new String[]{"api","api_edit","models","prompts","subtitles","storage","appearance","menu_appearance","menu_tools"})check(safePage(page).equals(page),"settings child page is accepted");
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / "LabActivity.java"
            path.write_text(harness)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory, str(path)], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.LabActivity"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
