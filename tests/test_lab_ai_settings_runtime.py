"""AI settings retain edits on failed saves and reject stale account writes."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_export_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class LabAiSettingsRuntimeTest(unittest.TestCase):
    def test_drafts_inheritance_save_retry_and_account_boundary(self):
        source = (ROOT / "inject/java/mi/tiktokmi/LabAiSettings.java").read_text()
        outer = "\n".join(method(source, name) for name in (
            "private boolean current(", "private boolean editable(",
            "private static String clean(", "private static String part(",
            "private LabAiConfig.Prompts readPrompts(", "private String signature(",
            "private LabAiConfig.Snapshot draft(", "private void save(",
            "private void busy(", "private static void enable(",
            "private void show(", "boolean confirmLeave(", "void dismiss(",
        ))
        inner_source = source[source.index("private final class OptionsEditor"):]
        inner = "\n".join(method(inner_source, name) for name in (
            "boolean enabled(", "LabAiConfig.Options read(", "String signature(",
        ))
        harness = r'''package mi.tiktokmi;import java.util.*;
class View {boolean enabled=true;void setEnabled(boolean b){enabled=b;}}
class ViewGroup extends View {List<View> children=new ArrayList<>();int getChildCount(){return children.size();}View getChildAt(int i){return children.get(i);}}
class TextView extends View {String text="";void setText(String s){text=s;}String getText(){return text;}}
class EditText extends TextView {EditText(String s){text=s;}}
class Switch extends View {boolean checked;boolean isChecked(){return checked;}}
class Activity {boolean finishing;boolean isFinishing(){return finishing;}Activity getApplicationContext(){return this;}}
class AlertDialog {static final int BUTTON_POSITIVE=-1;boolean shown;Click positive,neutral,negative;
 interface Click {void accept(AlertDialog d,int w);}void show(){shown=true;}void dismiss(){shown=false;}}
class LabUi {static void notice(Activity a,String message){}static Builder dialog(Activity a,String title){return new Builder();}
 static class Builder {AlertDialog dialog=new AlertDialog();Builder setMessage(String s){return this;}
 Builder setPositiveButton(String s,AlertDialog.Click c){dialog.positive=c;return this;}
 Builder setNeutralButton(String s,AlertDialog.Click c){dialog.neutral=c;return this;}
 Builder setNegativeButton(String s,AlertDialog.Click c){dialog.negative=c;return this;}AlertDialog create(){return dialog;}}
}
class LabPlayback {static String owner="one";static String scope(){return owner;}}
class Lab {static boolean accept=true;static List<Runnable> queue=new ArrayList<>();
 static boolean enqueue(Runnable r){if(!accept)return false;queue.add(r);return true;}static void flush(){while(!queue.isEmpty())queue.remove(0).run();}
 static final Main MAIN=new Main();static class Main {void post(Runnable r){r.run();}}}
class LabAiConfig {
 static boolean success;static Snapshot persisted;static int writes;
 static class Options {String model="original",reasoning="",verbosity="";int maxOutputTokens=6000;Double temperature,topP;
 Options copy(){Options o=new Options();o.model=model;o.reasoning=reasoning;o.verbosity=verbosity;o.maxOutputTokens=maxOutputTokens;o.temperature=temperature;o.topP=topP;return o;}}
 static class Prompts {String instructions="i",summary="s",visual="v",question="q",translation="t";
 Prompts copy(){Prompts p=new Prompts();p.instructions=instructions;p.summary=summary;p.visual=visual;p.question=question;p.translation=translation;return p;}}
 static class Snapshot {Prompts prompts=new Prompts();Options general=new Options(),translation,summary,question;
 Snapshot copy(){Snapshot s=new Snapshot();s.prompts=prompts.copy();s.general=general.copy();s.translation=translation==null?null:translation.copy();s.summary=summary==null?null:summary.copy();s.question=question==null?null:question.copy();return s;}}
 static void validate(Snapshot s){if(s.general.model.isEmpty())throw new IllegalArgumentException("invalid model");}
 static boolean save(Activity a,Snapshot s){writes++;if(success)persisted=s.copy();return success;}
}
public class LabAiSettings {
 interface Active {boolean get();}boolean valid=true,saving,loaded=true,promptsPage;
 Active active=()->valid;Activity activity=new Activity();String owner="one",baseline="";
 ViewGroup content=new ViewGroup();TextView status=new TextView();AlertDialog dialog;
 LabAiConfig.Snapshot original=new LabAiConfig.Snapshot();EditText[] promptFields={new EditText("i"),new EditText("s"),new EditText("v"),new EditText("q"),new EditText("t")};
 OptionsEditor general=new OptionsEditor(true),translation=new OptionsEditor(false),summary=new OptionsEditor(false),question=new OptionsEditor(false);
 class OptionsEditor {String title="test",reasoning="",verbosity="";int samplingMode;
 Switch override=new Switch();EditText model=new EditText("original"),budget=new EditText("6000"),sampling=new EditText("");
 OptionsEditor(boolean enabled){override.checked=enabled;}
''' + inner + r'''
 }
 LabAiSettings(){content.children.add(status);baseline=signature();}
''' + outer + r'''
 static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
 static void invalid(Runnable action,String reason){try{action.run();throw new AssertionError(reason);}catch(IllegalArgumentException expected){}}
 public static void main(String[] args){
  LabAiSettings a=new LabAiSettings();a.general.model.setText("draft");int[] left={0};
  check(a.confirmLeave(()->left[0]++),"changed draft asks before leaving");a.dialog.dismiss();
  check(left[0]==0&&a.general.model.getText().equals("draft"),"continue editing retains draft");
  a.dialog.positive.accept(a.dialog,0);
  check(a.saving&&!a.content.enabled&&a.general.model.getText().equals("draft"),"save freezes form and retains visible draft");
  a.save(null);check(Lab.queue.size()==1,"duplicate save cannot enqueue twice");
  check(a.confirmLeave(()->left[0]++),"back during save is blocked");
  Lab.flush();check(!a.saving&&a.content.enabled&&left[0]==0&&a.general.model.getText().equals("draft"),"failed save retains draft and stays on page");
  check(a.confirmLeave(()->left[0]++),"failed save remains dirty");
  LabAiConfig.success=true;a.dialog.positive.accept(a.dialog,0);Lab.flush();
  check(left[0]==1&&LabAiConfig.persisted.general.model.equals("draft")&&!a.confirmLeave(()->{}),"successful retry updates baseline then leaves");
  check(LabAiConfig.persisted.translation==null&&LabAiConfig.persisted.summary==null&&LabAiConfig.persisted.question==null,"disabled overrides remain inherited");
  a.summary.override.checked=true;a.summary.model.setText("summary-draft");a.translation.model.setText("ignored");
  a.question.override.checked=true;a.question.model.setText("question-draft");
  LabAiConfig.Snapshot effective=a.draft();
  check(effective.summary.model.equals("summary-draft")&&effective.question.model.equals("question-draft")&&effective.translation==null,"only explicit groups are saved as overrides");
  a.general.budget.setText("");check(a.general.read().maxOutputTokens==0,"empty output budget means service default");
  a.general.sampling.setText("junk");a.general.samplingMode=0;
  check(a.general.read().temperature==null&&a.general.read().topP==null,"service default omits sampling regardless of hidden input");
  a.general.samplingMode=2;a.general.sampling.setText("0");check(a.general.read().topP==0,"zero top_p is accepted");
  a.general.sampling.setText("NaN");invalid(()->a.general.read(),"NaN sampling is rejected");
  a.general.sampling.setText("1.1");invalid(()->a.general.read(),"out of range top_p is rejected");
  a.general.samplingMode=0;a.general.budget.setText("999999999999");int writes=LabAiConfig.writes;
  a.save(null);check(!a.saving&&Lab.queue.isEmpty()&&LabAiConfig.writes==writes&&a.confirmLeave(()->{}),"invalid raw input stays dirty and performs no write");
  a.general.budget.setText("500");Lab.accept=false;a.save(null);
  check(!a.saving&&a.content.enabled&&a.general.budget.getText().equals("500"),"queue rejection keeps editable draft");Lab.accept=true;
  writes=LabAiConfig.writes;a.save(null);LabPlayback.owner="two";Lab.flush();
  check(LabAiConfig.writes==writes,"account change rejects queued save before persistence");
  LabPlayback.owner="one";LabAiSettings stale=new LabAiSettings();stale.general.model.setText("old-page");stale.save(null);stale.valid=false;
  String oldBaseline=stale.baseline;Lab.flush();check(stale.baseline.equals(oldBaseline),"stale completion does not modify page baseline");
  LabAiSettings prompts=new LabAiSettings();prompts.promptsPage=true;prompts.baseline=prompts.signature();
  prompts.promptFields[2].setText("visual edit");LabAiConfig.Snapshot p=prompts.draft();
  check(p.prompts.visual.equals("visual edit")&&p.general.model.equals("original"),"prompt editing preserves model settings");
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / "LabAiSettings.java"
            path.write_text(harness)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory, str(path)], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.LabAiSettings"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
