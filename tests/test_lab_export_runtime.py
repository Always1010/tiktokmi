"""The document picker may return to a recreated laboratory Activity."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]


def method(source, signature):
    start = source.index(signature)
    opening = source.index("{", start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


class LabExportRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_picker_result_survives_recreation_and_keeps_account_boundary(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabPage.java").read_text()
        self.assertIn("restoreExportState(state);", method(source, "public void onCreate("))
        self.assertIn("saveExportState(out);", method(source, "public void onSaveInstanceState("))
        methods = "\n".join(method(source, signature) for signature in (
            "private void saveExportState(", "private void restoreExportState(",
            "private static String safeId(", "private void export(",
            "public void onActivityResult(", "private String cueText(", "static String srtTime(",
        ))
        activity = r'''package mi.tiktokmi;
import android.app.Activity;import android.content.*;import android.net.Uri;import android.os.Bundle;
import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
public class LabActivity extends Activity {
 final LabActivity activity=this;
 static final int EXPORT_SRT=6213;String scope="one",pendingExportScope="",pendingExportId="",pendingExportMode="raw";
 boolean owns(LabRecord r){return r!=null&&scope.equals(r.scope)&&scope.equals(LabPlayback.scope());}
 void fail(String message){throw new AssertionError(message);}
''' + methods + r'''
 static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
 public static void main(String[] args)throws Exception{
  LabRecord selected=new LabRecord();selected.scope="one";selected.id="video";
  selected.cues.add(new LabCue(1500,3000,"hello","你好"));selected.sentenceCues.add(new LabCue(1500,4000,"hello world","你好世界"));LabStore.record=selected;
  LabActivity original=new LabActivity();original.export(selected);Bundle state=new Bundle();original.saveExportState(state);
  LabActivity restored=new LabActivity();restored.restoreExportState(state);
  check(restored.pendingExportScope.equals("one")&&restored.pendingExportId.equals("video"),"same account restores pending identity");
  Intent result=new Intent().setData(Uri.parse("content://picked/subtitles"));
  restored.onActivityResult(EXPORT_SRT,RESULT_OK,result);
  String actual=Context.output.toString("UTF-8");
  check(actual.equals("1\n00:00:01,500 --> 00:00:03,000\n你好\nhello\n\n"),"recreated activity writes persisted bilingual SRT");
  check(restored.pendingExportId.isEmpty()&&restored.pendingExportScope.isEmpty(),"successful result consumes pending identity");
  Context.output.reset();LabSubtitleReading.sentence=true;LabActivity sentence=new LabActivity();sentence.export(selected);Bundle sentenceState=new Bundle();sentence.saveExportState(sentenceState);
  LabSubtitleReading.sentence=false;LabActivity frozen=new LabActivity();frozen.restoreExportState(sentenceState);frozen.onActivityResult(EXPORT_SRT,RESULT_OK,result);
  check(Context.output.toString("UTF-8").equals("1\n00:00:01,500 --> 00:00:04,000\n你好世界\nhello world\n\n"),"sentence export freezes selected mode across recreation and later settings changes");
  Context.output.reset();restored.onActivityResult(EXPORT_SRT,RESULT_OK,result);check(Context.output.size()==0,"duplicate result cannot export again");
  LabActivity other=new LabActivity();other.scope="two";LabPlayback.owner="two";other.restoreExportState(state);
  check(other.pendingExportId.isEmpty(),"different account discards saved export");
  other.onActivityResult(EXPORT_SRT,RESULT_OK,result);check(Context.output.size()==0,"different account writes no data");
  LabPlayback.owner="one";LabActivity cancelled=new LabActivity();cancelled.restoreExportState(state);
  cancelled.onActivityResult(EXPORT_SRT,0,null);check(cancelled.pendingExportId.isEmpty()&&Context.output.size()==0,"cancellation consumes export without writing");
  LabActivity switched=new LabActivity();switched.restoreExportState(state);LabPlayback.owner="two";
  switched.onActivityResult(EXPORT_SRT,RESULT_OK,result);check(Context.output.size()==0&&switched.pendingExportId.isEmpty(),"account switch before result rejects export");
  LabPlayback.owner="one";LabActivity queued=new LabActivity();queued.restoreExportState(state);Lab.defer=true;
  queued.onActivityResult(EXPORT_SRT,RESULT_OK,result);LabPlayback.owner="two";Lab.pending.run();
  check(Context.output.size()==0,"account switch before queued write rejects export");
 }
}'''
        sources = {
            "mi/tiktokmi/LabActivity.java": activity,
            "android/app/Activity.java": 'package android.app;import android.content.*;public class Activity extends Context{public static final int RESULT_OK=-1;public void startActivityForResult(Intent i,int request){}protected void onActivityResult(int request,int result,Intent data){}public boolean isFinishing(){return false;}}',
            "android/content/Context.java": 'package android.content;public class Context{public static final java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();public Context getApplicationContext(){return this;}public Context getContentResolver(){return this;}public java.io.OutputStream openOutputStream(android.net.Uri uri,String mode){return output;}}',
            "android/content/Intent.java": 'package android.content;public class Intent{public static final String ACTION_CREATE_DOCUMENT="create",CATEGORY_OPENABLE="open",EXTRA_TITLE="title";android.net.Uri uri;public Intent(){}public Intent(String action){}public Intent addCategory(String category){return this;}public Intent setType(String type){return this;}public Intent putExtra(String key,String value){return this;}public Intent setData(android.net.Uri uri){this.uri=uri;return this;}public android.net.Uri getData(){return uri;}}',
            "android/net/Uri.java": 'package android.net;public class Uri{final String value;Uri(String value){this.value=value;}public static Uri parse(String value){return new Uri(value);}public String getScheme(){return value.substring(0,value.indexOf(":"));}}',
            "android/os/Bundle.java": 'package android.os;public class Bundle{final java.util.Map<String,String> values=new java.util.HashMap<>();public void putString(String key,String value){values.put(key,value);}public String getString(String key,String fallback){return values.getOrDefault(key,fallback);}}',
            "mi/tiktokmi/LabRecord.java": 'package mi.tiktokmi;class LabRecord{String scope,id;java.util.List<LabCue> cues=new java.util.ArrayList<>(),sentenceCues=new java.util.ArrayList<>();boolean hasSubtitles(){return !cues.isEmpty();}}',
            "mi/tiktokmi/LabSubtitleReading.java": 'package mi.tiktokmi;class LabSubtitleReading{static boolean sentence;static boolean preferred(android.content.Context c){return sentence;}static java.util.List<LabCue> display(LabRecord r,boolean mode){return mode?r.sentenceCues:r.cues;}}',
            "mi/tiktokmi/LabCue.java": 'package mi.tiktokmi;class LabCue{long startMs,endMs;String text,translation;LabCue(long start,long end,String text,String translation){startMs=start;endMs=end;this.text=text;this.translation=translation;}}',
            "mi/tiktokmi/LabPlayback.java": 'package mi.tiktokmi;class LabPlayback{static String owner="one";static String scope(){return owner;}}',
            "mi/tiktokmi/LabStore.java": 'package mi.tiktokmi;class LabStore{static LabRecord record;static LabRecord get(android.content.Context c,String scope,String id){if(!record.scope.equals(scope)||!record.id.equals(id))throw new AssertionError("wrong record loaded");return record;}}',
            "mi/tiktokmi/Lab.java": 'package mi.tiktokmi;class Lab{static boolean defer;static Runnable pending;static void io(Runnable action){if(defer)pending=action;else action.run();}static final Main MAIN=new Main();static class Main{void post(Runnable action){action.run();}}}',
            "mi/tiktokmi/LabUi.java": 'package mi.tiktokmi;class LabUi{static void notice(android.content.Context c,String message){}}',
        }
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.LabActivity"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
