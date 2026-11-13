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
        source = (ROOT / "inject/java/mi/tiktokmi/LabActivity.java").read_text()
        harness = '''package mi.tiktokmi;import java.util.*;
class Activity {boolean finished;public void onBackPressed(){finished=true;}}
class Field {String text="draft";void setText(String v){text=v;}}
class LabRecord {String scope="one",id="video";long durationMs=10000;}
class FakePlayer {int position,starts;void seekTo(int p){position=p;}void start(){starts++;}}
class LabPlayback {static String owner="one",current="video";static int seeks;static String scope(){return owner;}static boolean seek(String id,long p){if(!id.equals(current))return false;seeks++;return true;}}
class Lab {static int opened;static void openTikTok(Object a){opened++;}}
class LabUi {static String notice="";static void notice(Object a,String text){notice=text;}}
class LabApiSettings {boolean blocked;boolean confirmLeave(Runnable leave){return blocked;}}
class LabAiSettings {boolean blocked;boolean confirmLeave(Runnable leave){return blocked;}}
public class LabActivity extends Activity {
 String page="library",recordId="",detailTab="subtitles",scope="one";boolean visual,autoSummary,waitingForSubtitles,descriptionExpanded,startAfterSeek;int savedPosition;
 Field question=new Field();LabApiSettings apiEditor;LabAiSettings aiEditor;ArrayList<String> backPages=new ArrayList<>(),backIds=new ArrayList<>();
 LabRecord record;FakePlayer player;boolean destroyed;boolean isFinishing(){return false;}boolean isDestroyed(){return destroyed;}
 void build(){}
''' + "\n".join(method(source, name) for name in (
            "private static String safePage(", "private void navigate(",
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
  nested.navigate("watch","first-video",false);nested.recordId="second-video";nested.navigate("detail","second-video",false);nested.onBackPressed();
  check(nested.page.equals("watch")&&nested.recordId.equals("second-video"),"details return to the selected video in the playback queue");nested.onBackPressed();check(nested.page.equals("library"),"playback returns directly to library without traversing swiped videos");
  LabActivity reader=new LabActivity();reader.page="detail";reader.recordId="video";reader.record=new LabRecord();reader.player=new FakePlayer();
  reader.seekSummary("one","video",4321);check(reader.player.position==4321&&reader.player.starts==1&&reader.savedPosition==4321,"summary time seeks and starts the offline player");
  reader.seekSummary("one","video",50000);check(reader.player.position==9999,"offline summary seek is clamped to video duration");
  int starts=reader.player.starts;reader.seekSummary("two","video",1000);reader.seekSummary("one","other",1000);
  LabPlayback.owner="two";reader.seekSummary("one","video",1000);LabPlayback.owner="one";reader.destroyed=true;reader.seekSummary("one","video",1000);reader.destroyed=false;
  check(reader.player.starts==starts,"stale account, video and destroyed reader cannot control offline playback");
  reader.player=null;reader.seekSummary("one","video",2500);check(LabPlayback.seeks==1&&Lab.opened==1,"same native video seeks and returns to TikTok");
  LabPlayback.current="other";reader.seekSummary("one","video",2500);check(LabPlayback.seeks==1&&Lab.opened==1&&!LabUi.notice.isEmpty(),"unrelated native video is never controlled");
  LabActivity library=new LabActivity();library.seekSummary("one","video",3000);
  check(library.page.equals("detail")&&library.recordId.equals("video")&&library.savedPosition==3000&&library.startAfterSeek,"a summary opened from the library enters its own video and defers the requested seek");
  for(String page:new String[]{"api","api_edit","models","prompts","subtitles","storage","appearance","menu_appearance"})check(safePage(page).equals(page),"settings child page is accepted");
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
