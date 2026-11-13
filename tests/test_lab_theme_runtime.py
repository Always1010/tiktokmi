"""Activity resume must preserve the laboratory's complete independent palette."""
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


DOUBLES = {
    "android/R.java": "package android;public class R{public static class id{public static int content=1;}}",
    "android/content/Context.java": """package android.content;
public class Context{public final android.content.res.Resources resources=new android.content.res.Resources();
 public android.content.res.Resources getResources(){return resources;}}
""",
    "android/content/res/Resources.java": "package android.content.res;public class Resources{public final Configuration config=new Configuration();public Configuration getConfiguration(){return config;}}",
    "android/content/res/Configuration.java": "package android.content.res;public class Configuration{public static final int UI_MODE_NIGHT_MASK=48,UI_MODE_NIGHT_YES=32;public int uiMode=16;}",
    "android/graphics/drawable/ColorDrawable.java": "package android.graphics.drawable;public class ColorDrawable{public final int color;public ColorDrawable(int c){color=c;}}",
    "android/view/View.java": """package android.view;
public class View{public Object background;public void setBackground(Object b){background=b;}
 public void post(Runnable r){r.run();}public Object getTag(int key){return null;}public void setTag(int key,Object value){}
 public Tree getViewTreeObserver(){return new Tree();}public static class Tree{public void addOnGlobalLayoutListener(Object listener){}}}
""",
    "android/view/ViewGroup.java": "package android.view;public class ViewGroup extends View{public final View child=new View();public int getChildCount(){return 1;}public View getChildAt(int i){return child;}}",
    "android/view/Window.java": "package android.view;public class Window{public final View decor=new View();public View getDecorView(){return decor;}}",
    "android/app/Activity.java": """package android.app;
public class Activity extends android.content.Context{public final android.view.ViewGroup content=new android.view.ViewGroup();
 public final android.view.Window window=new android.view.Window();public android.view.Window getWindow(){return window;}
 public android.view.View findViewById(int id){return content;}}
""",
    "mi/tiktokmi/Support.java": """package mi.tiktokmi;
import android.app.Activity;import android.content.Context;
class LabActivity extends Activity{} class SettingsActivity extends Activity{}
class Probe{static final int SHOWN=1;static long start(){return 0;}static void stop(int kind,long start){}}
class Plugins{static void onActivityResumed(Activity a){}static void screen(Activity a){}}
class FlagGuard{static void shown(){}} class Rubble{static void resumed(Activity a){}}
class TilcayoRun{static void resumed(Activity a){}}class SimpleFeed{static void attach(Activity a){}}
class WavySeek{static void attach(Activity a){}}class Avariyka{static void resumed(Activity a){}}
class Screen{static void at(Activity a){}}class PinkButtons{static void watch(Activity a){}}
class Version{static boolean LITE=false;}class SocialLibrary{static void refresh(Object value){}}
class Updater{static void resumed(Activity a){}}class Tutorial{static void maybeShow(Activity a){}}
class Diary{static void note(String value){}}class SettingsCell{static void newScreen(){}}
class Themes{static boolean dark;static int relooks;static void relook(){relooks++;}static void watch(Activity a){}
 static boolean isEnabled(){return true;}static int backgroundInUse(){return dark?0xff1a1b20:0xfffafafa;}}
class AppearanceColors{static final int BACKGROUND=1;static int get(int role){return 0;}}
class Skin{int page=0xfffafafa;static Skin remembered(Context c){return new Skin();}}
class NavBar{static float bright(int color){return (color&255)/255f;}}
class GlassBackdrop{static Object page(int color){return new android.graphics.drawable.ColorDrawable(color);}}
""",
    "mi/tiktokmi/Test.java": """package mi.tiktokmi;
import android.app.Activity;import android.graphics.drawable.ColorDrawable;
public class Test{
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 static int background(Activity a){return ((ColorDrawable)a.content.child.background).color;}
 static void laboratory(SettingsRow row,boolean night){
  LabActivity lab=new LabActivity();lab.resources.config.uiMode=night?32:16;Themes.dark=!night;
  int paper=LabUi.paper(lab),ink=LabUi.ink(lab),muted=LabUi.muted(lab),surface=LabUi.surface(lab),line=LabUi.lineColor(lab);
  check(paper==(night?0xff151719:0xffffffff)&&ink==(night?0xfff5f6f7:0xff111111),"system palette selected");
  check(surface==(night?0xff24272b:0xfff2f4f5),"input surface matches system palette");
  lab.content.child.setBackground(new ColorDrawable(paper));int paints=Design.paints;
  for(int i=0;i<3;i++){
   row.onActivityResumed(lab);
   check(background(lab)==paper,"laboratory background survives resume: system night="+night);
   check(Design.paints==paints,"laboratory must not register shared design decoration");
   check(LabUi.ink(lab)==ink&&LabUi.muted(lab)==muted&&LabUi.surface(lab)==surface&&LabUi.lineColor(lab)==line,"whole laboratory palette stays coherent");
  }
 }
 public static void main(String[] args){
  SettingsRow row=new SettingsRow();laboratory(row,false);laboratory(row,true);
  for(boolean hostDark:new boolean[]{false,true}){
   Themes.dark=hostDark;SettingsActivity settings=new SettingsActivity();int before=Design.paints;
   row.onActivityResumed(settings);check(Design.paints==before+1,"ordinary Mi settings retain shared design");
   check(background(settings)==Themes.backgroundInUse(),"ordinary settings receive host palette");
   Activity host=new Activity();Object original=new Object();host.content.child.background=original;before=Design.paints;int looks=Themes.relooks;
   row.onActivityResumed(host);check(Design.paints==before&&host.content.child.background==original,"host screen is not an owned page");
   check(Themes.relooks==looks+1,"host theme detection remains active");
  }
 }
}
""",
}


class LabThemeRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_resuming_preserves_laboratory_palette_and_shared_settings_design(self):
        sources = dict(DOUBLES)
        java = ROOT / "inject/java/mi/tiktokmi"
        row = (java / "SettingsRow.java").read_text()
        sources["mi/tiktokmi/SettingsRow.java"] = """package mi.tiktokmi;
import android.app.Activity;import android.view.*;import java.util.Locale;
class SettingsRow{
 static final int TAG=1;static final String SETTINGS_ACTIVITY="host.Settings";
 static final String[] AVATAR_SCREENS={};static void addSaveAvatar(Activity a){}class Injector{Injector(Activity a){}}
""" + method(row, "public void onActivityResumed(") + "}"
        ui = (java / "LabUi.java").read_text()
        palette = ui[ui.index("    static boolean night("):ui.index("    static int dp(")]
        sources["mi/tiktokmi/LabUi.java"] = "package mi.tiktokmi;import android.content.Context;import android.content.res.Configuration;class LabUi{static final int INK=0xff111111;" + palette + "}"
        design = (java / "Design.java").read_text()
        sources["mi/tiktokmi/Design.java"] = """package mi.tiktokmi;
import android.app.Activity;import android.content.Context;import android.view.*;import android.graphics.drawable.ColorDrawable;
class Design{static int paints;static class Style{boolean neutral;}static Style style(){return new Style();}
 static boolean frosted(){return false;}static void own(View root){paints++;}static void window(Window window,int color){}
""" + method(design, "static int pageColour(") + method(design, "static void page(") + "}"
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            built = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            run = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=10)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


if __name__ == "__main__":
    unittest.main()
