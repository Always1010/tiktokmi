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
class LabApiSettings {boolean blocked;boolean confirmLeave(Runnable leave){return blocked;}}
public class LabActivity extends Activity {
 String page="library",recordId="",detailTab="subtitles";boolean visual,autoSummary,waitingForSubtitles,descriptionExpanded;int savedPosition;
 Field question=new Field();LabApiSettings apiEditor;ArrayList<String> backPages=new ArrayList<>(),backIds=new ArrayList<>();
 void build(){}
''' + "\n".join(method(source, name) for name in (
            "private static String safePage(", "private void navigate(",
            "public void onBackPressed(", "private void performBack(",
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
  LabActivity nested=new LabActivity();nested.navigate("detail","first-video",false);nested.navigate("ai","first-video",false);
  nested.onBackPressed();check(nested.page.equals("detail")&&nested.recordId.equals("first-video"),"legacy question view preserves selected record");
  nested.onBackPressed();check(nested.page.equals("library")&&!nested.finished,"record returns to library");
  nested.onBackPressed();check(nested.finished,"library then returns to originating video");
  for(String page:new String[]{"api","api_edit","models","subtitles","storage","appearance","menu_appearance"})check(safePage(page).equals(page),"settings child page is accepted");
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
