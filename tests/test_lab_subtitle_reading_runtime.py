"""Keep sentence reading reversible and independent of provider segmentation."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT

ROOT = pathlib.Path(__file__).resolve().parents[1]

HARNESS = r'''package mi.tiktokmi;import java.util.*;import org.json.*;
public class Test {
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static LabCue cue(int id,long start,long end,String text,String translated){return new LabCue(id,start,end,text,translated);}
 static List<LabCue> list(LabCue... cues){return new ArrayList<>(Arrays.asList(cues));}
 static void text(List<LabCue> cues,String... expected){check(cues.size()==expected.length,"sentence count "+cues.size()+" expected "+Arrays.toString(expected));for(int i=0;i<expected.length;i++)check(cues.get(i).text.equals(expected[i]),"sentence "+i+": "+cues.get(i).text);}
 public static void main(String[] args)throws Exception {
  android.content.Context context=new android.content.Context();
  check(LabSubtitleReading.preferred(context),"complete sentences are the default");
  LabRecord r=new LabRecord();
  r.cues=list(cue(20,100,4100,"We have good news. Just this week","好消息。就在本周"),cue(21,4300,6900,"a team rescued the animals.","一支队伍救出了这些动物。"));
  String archived=r.json().toString();
  List<LabCue> reading=LabSubtitleReading.display(context,r);
  text(reading,"We have good news.","Just this week a team rescued the animals.");
  check(reading.get(0).sourceIds.equals(Arrays.asList(20))&&reading.get(1).sourceIds.equals(Arrays.asList(20,21)),"a split and joined sentence retains its complete source mapping");
  check(reading.get(0).startMs==100&&reading.get(0).endMs<4100&&reading.get(1).startMs<4100&&reading.get(1).endMs==6900,"estimated internal boundaries retain outer segment edges and gaps");
  check(LabCue.index(reading,4500)==1,"playback uses the complete joined sentence");
  check(r.json().toString().equals(archived),"reading does not mutate provider captions or translations");
  LabConfig.prefs(context).edit().putString("subtitle_segmentation","original").apply();
  check(LabSubtitleReading.display(context,r)==r.cues,"original mode returns archived segments unchanged");
  LabConfig.prefs(context).edit().putString("subtitle_segmentation","sentence").apply();
  text(LabSubtitleReading.project(list(cue(1,0,1000,"They are known for","他们因"),cue(2,1200,2000,"Rescuing animals.","救助动物闻名。"))),"They are known for Rescuing animals.");
  text(LabSubtitleReading.project(list(cue(1,0,20000,"Dr. A. Lee paid 3.14 in the U.S. for e.g. supplies... and said, “Go!” 第二句。Last?",""))),"Dr. A. Lee paid 3.14 in the U.S. for e.g. supplies... and said, “Go!”","第二句。","Last?");
  List<LabCue> fallback=LabSubtitleReading.project(list(cue(1,0,2000,"One. Two.","一和二。")));
  text(fallback,"One.","Two.");
  check(fallback.get(0).translation.equals("一和二。")&&fallback.get(1).translation.equals("一和二。"),"a combined translation is retained whole rather than cut at arbitrary characters");
  List<LabCue> continuation=LabSubtitleReading.project(list(cue(1,0,1000,"First.","第一，"),cue(2,1200,2200,"Second.","然后第二。")));
  text(continuation,"First.","Second.");
  check(continuation.get(0).translation.equals("第一，然后第二。")&&continuation.get(1).translation.equals("第一，然后第二。"),"Chinese continuation stays whole across source-ended segments");
  List<LabCue> crossing=list(cue(1,0,2000,"First. Second.","一。二。"),cue(2,500,1600,"Third.","三。"));
  List<LabCue> crossingProjection=LabSubtitleReading.project(crossing);
  check(crossingProjection.get(1).startMs<crossingProjection.get(2).startMs,"an overlapping next group limits internal estimated starts");
  check(LabSubtitleReading.fingerprint(crossingProjection).equals(LabSubtitleReading.fingerprint(LabSubtitleReading.translationUnits(crossing))),"global overlap limits match source-only translation units");
  List<LabCue> independent=LabSubtitleReading.translationUnits(r.cues);
  String sourceFingerprint=LabSubtitleReading.fingerprint(r.cues);
  for(LabCue c:r.cues)c.translation="翻译句号不一致。又一句。";
  check(sourceFingerprint.equals(LabSubtitleReading.fingerprint(r.cues)),"translation changes cannot invalidate a source fingerprint");
  check(LabSubtitleReading.fingerprint(independent).equals(LabSubtitleReading.fingerprint(LabSubtitleReading.project(r.cues))),"Chinese punctuation cannot move source sentence boundaries");
  for(LabCue c:independent)check(c.translation.isEmpty(),"translation requests contain no stale provider translation");
  r.sentenceCues=independent;r.sentenceSourceHash=sourceFingerprint;
  for(LabCue c:r.sentenceCues)c.translation="按整句翻译";
  check(LabSubtitleReading.display(r,true)==r.sentenceCues,"matching saved sentence translations are reused");
  LabRecord loaded=LabRecord.from(new JSONObject(r.json().toString()));
  check(LabSubtitleReading.display(loaded,true)==loaded.sentenceCues&&loaded.sentenceCues.get(1).sourceIds.equals(Arrays.asList(20,21)),"sentence translation and source mappings survive persistence");
  LabCue copied=loaded.sentenceCues.get(1).copy();copied.sourceIds.clear();
  check(loaded.sentenceCues.get(1).sourceIds.size()==2,"copied source mappings are detached");
  loaded.cues.get(0).text="Changed source.";
  check(LabSubtitleReading.display(loaded,true)!=loaded.sentenceCues,"edited source text rejects stale saved sentences");
  loaded=r.copy();loaded.cues.get(0).startMs++;
  check(!LabSubtitleReading.fingerprint(loaded.cues).equals(sourceFingerprint),"changed timing invalidates saved sentences");
  loaded=r.copy();loaded.cues.get(0).id++;
  check(!LabSubtitleReading.fingerprint(loaded.cues).equals(sourceFingerprint),"changed source identity invalidates saved sentences");
  loaded=r.copy();loaded.sentenceCues.get(0).translation="";
  check(!LabSubtitleReading.savedValid(loaded)&&LabSubtitleReading.display(loaded,true)!=loaded.sentenceCues,"partial sentence translation cannot hide local fallback");
  loaded=r.copy();loaded.sentenceCues.get(1).sourceIds=Arrays.asList(21,20);
  check(!LabSubtitleReading.savedValid(loaded)&&!LabSubtitleReading.sameUnits(LabSubtitleReading.translationUnits(loaded.cues),loaded.sentenceCues),"corrupt saved source mapping and drafts fail strict validation");
  loaded=r.copy();loaded.sentenceCues.get(1).id=loaded.sentenceCues.get(0).id;
  check(!LabSubtitleReading.savedValid(loaded),"duplicate saved projection IDs cannot replace valid source units");
  loaded=r.copy();loaded.sentenceCues.remove(1);
  check(!LabSubtitleReading.savedValid(loaded),"a truncated persisted sentence track is rejected");
  List<LabCue> duplicated=LabSubtitleReading.project(list(cue(7,0,1000,"One. Two","一。二"),cue(7,800,1600,"continues.","继续。")));
  text(duplicated,"One.","Two continues.");
  check(duplicated.get(0).id!=duplicated.get(1).id&&duplicated.get(0).endMs<=800&&duplicated.get(1).startMs<800,"duplicate source IDs do not override positional timing");
  check(duplicated.get(1).sourceIds.equals(Arrays.asList(7,7)),"mapping retains each contributing source occurrence");
  check(LabCue.from(new JSONObject("{\"id\":4,\"text\":\"legacy\"}")).sourceIds.isEmpty(),"legacy raw cues require no source mapping");
  List<LabCue> pause=list(cue(1,0,1000,"Unfinished","未结束"),cue(2,2500,3500,"last fragment","最后一段"));
  text(LabSubtitleReading.project(pause),"Unfinished","last fragment");
  text(LabSubtitleReading.translationUnits(pause),"Unfinished","last fragment");
  check(LabSubtitleReading.project(pause).get(0).endMs==1000&&LabSubtitleReading.project(pause).get(1).startMs==2500,"long silence retains provider edges instead of stretching across the pause");
  text(LabSubtitleReading.project(list(cue(1,0,1000,"Unfinished",""),cue(2,2499,3500,"last fragment",""))),"Unfinished last fragment");
  text(LabSubtitleReading.project(list(cue(1,0,1000,"Unfinished",""),cue(2,9000,10000,"last fragment",""))),"Unfinished","last fragment");
  LabRecord paused=new LabRecord();paused.cues=pause;paused.sentenceCues=list(cue(1,0,3500,"Unfinished last fragment","旧译文"));paused.sentenceSourceHash=LabSubtitleReading.fingerprint(pause);
  String beforePause=paused.json().toString();
  text(LabSubtitleReading.display(paused,true),"Unfinished","last fragment");
  check(paused.json().toString().equals(beforePause)&&LabSubtitleReading.display(paused,false)==pause,"changed reading boundaries preserve original and previously saved translation tracks");
  check(LabSubtitleReading.project(Collections.<LabCue>emptyList()).isEmpty(),"empty captions stay empty");
  List<LabCue> gaps=list(cue(1,1000,2000,"First.","第一句。"),cue(2,2500,3000,"Second.","第二句。"),cue(3,10000,11000,"Third.","第三句。"));
  check(LabSubtitleReading.activeIndex(gaps,999,true,true)==-1&&LabSubtitleReading.activeIndex(gaps,-1,false,true)==-1,"holding never borrows a future cue before the first subtitle");
  check(LabSubtitleReading.activeIndex(gaps,1000,true,true)==0&&LabSubtitleReading.activeIndex(gaps,2000,true,true)==0,"half-open cue end immediately retains the previous sentence");
  check(LabSubtitleReading.activeIndex(gaps,2499,true,false)==0&&LabSubtitleReading.activeIndex(gaps,2500,true,true)==1,"short actual gaps retain a sentence until the next cue starts");
  check(LabSubtitleReading.activeIndex(gaps,3799,true,false)==1&&LabSubtitleReading.activeIndex(gaps,3800,true,false)==-1,"disabled full-gap retention still grants an 800ms grace period");
  check(LabSubtitleReading.activeIndex(gaps,9000,true,true)==1&&LabSubtitleReading.activeIndex(gaps,9000,false,false)==1,"long gaps retain the previous sentence when enabled or paused");
  check(LabSubtitleReading.activeIndex(gaps,10000,true,true)==2&&LabSubtitleReading.activeIndex(gaps,2200,true,true)==0&&LabSubtitleReading.activeIndex(gaps,0,true,true)==-1,"backward seeks and loops derive selection from the current timeline");
  check(LabSubtitleReading.activeIndex(gaps,12000,true,true)==2&&LabSubtitleReading.activeIndex(Collections.<LabCue>emptyList(),12000,true,true)==-1,"end retention belongs only to the supplied record");
  List<LabCue> unordered=list(cue(3,10000,11000,"Later.",""),cue(1,1000,2000,"Early.",""),cue(2,2500,3000,"Middle.",""));
  check(LabSubtitleReading.activeIndex(unordered,12000,true,true)==0,"the latest preceding end is selected by timeline rather than list order");
 }
}'''


class LabSubtitleReadingRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_sentence_projection_keeps_archived_segments_and_validates_saved_translation(self):
        sources = {
            "org/json/JSONObject.java": JSON_OBJECT,
            "org/json/JSONArray.java": JSON_ARRAY,
            "android/content/Context.java": "package android.content;public class Context {public final SharedPreferences preferences=new SharedPreferences();}",
            "android/content/SharedPreferences.java": "package android.content;import java.util.*;public class SharedPreferences {final Map<String,String> data=new HashMap<>();public String getString(String k,String d){return data.containsKey(k)?data.get(k):d;}public Editor edit(){return new Editor();}public class Editor {public Editor putString(String k,String v){data.put(k,v);return this;}public void apply(){}}}",
            "mi/tiktokmi/LabConfig.java": "package mi.tiktokmi;final class LabConfig {static android.content.SharedPreferences prefs(android.content.Context context){return context.preferences;}}",
            "mi/tiktokmi/Test.java": HARNESS,
        }
        for name in ("LabCue", "LabRecord", "LabSubtitleReading"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, content in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding="utf-8")
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
