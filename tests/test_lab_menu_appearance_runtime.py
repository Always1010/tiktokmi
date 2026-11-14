"""Protect menu preference recovery and the boundary of an appearance-only reset."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

SOURCES = {
    "android/content/Context.java": """package android.content;
public class Context { final SharedPreferences prefs=new SharedPreferences(); public SharedPreferences getSharedPreferences(String name,int mode){return prefs;} }
""",
    "android/content/SharedPreferences.java": """package android.content;
import java.util.*;
public class SharedPreferences {
 final Map<String,Object> values=new HashMap<>();
 public int getInt(String k,int d){return values.containsKey(k)?(Integer)values.get(k):d;}
 public boolean getBoolean(String k,boolean d){return values.containsKey(k)?(Boolean)values.get(k):d;}
 public String getString(String k,String d){return values.containsKey(k)?(String)values.get(k):d;}
 public boolean contains(String k){return values.containsKey(k);}
 public Editor edit(){return new Editor();}
 public class Editor {
  final Map<String,Object> edits=new HashMap<>();
  public Editor putInt(String k,int v){edits.put(k,v);return this;}
  public Editor putString(String k,String v){edits.put(k,v);return this;}
  public Editor putBoolean(String k,boolean v){edits.put(k,v);return this;}
  public Editor remove(String k){edits.put(k,null);return this;}
  public void apply(){for(Map.Entry<String,Object> e:edits.entrySet())if(e.getValue()==null)values.remove(e.getKey());else values.put(e.getKey(),e.getValue());}
 }
}
""",
    "mi/tiktokmi/LabConfig.java": """package mi.tiktokmi;
class LabConfig { static android.content.SharedPreferences prefs(android.content.Context c){return c.getSharedPreferences("mi_lab",0);} }
""",
    "mi/tiktokmi/MenuAppearanceHarness.java": """package mi.tiktokmi;
import android.content.*;
public class MenuAppearanceHarness {
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 static void defaults(LabMenuAppearance a){
  check(a.backgroundColor==0xFFF3F4F6&&a.transparency==0&&a.sizePercent==100&&a.blurStrength==25&&a.dimPercent==-1&&a.cornerRadiusDp==24,"complete defaults");
 }
 public static void main(String[] args){
  Context c=new Context();SharedPreferences p=LabConfig.prefs(c);LabMenuAppearance a=LabMenuAppearance.read(c);defaults(a);
  check(a.panelColor()==0xFFF3F4F6&&a.inkColor()==0xFF111111&&a.scale()==1f,"light panel and text defaults");
  check(a.effectiveDimPercent(true)==18&&a.effectiveDimPercent(false)==32&&a.blurRadiusDp()==16f,"auto dim follows actual blur support");
  check(a.withBlurStrength(0).effectiveDimPercent(true)==32,"turning blur off uses the fallback shade");
  p.edit().putString("menu_appearance_background","broken").putBoolean("menu_appearance_transparency",true)
   .putString("menu_appearance_size","large").putString("menu_appearance_blur","blur")
   .putBoolean("menu_appearance_dim",true).putString("menu_appearance_radius","round").apply();
  defaults(LabMenuAppearance.read(c));
  p.edit().putInt("menu_appearance_background",0x00112233).putInt("menu_appearance_transparency",Integer.MAX_VALUE)
   .putInt("menu_appearance_size",Integer.MIN_VALUE).putInt("menu_appearance_blur",Integer.MAX_VALUE)
   .putInt("menu_appearance_dim",Integer.MIN_VALUE).putInt("menu_appearance_radius",Integer.MAX_VALUE).apply();
  a=LabMenuAppearance.read(c);
  check(a.backgroundColor==0xFF112233&&a.transparency==100&&a.sizePercent==30&&a.blurStrength==100&&a.dimPercent==-1&&a.cornerRadiusDp==100,"corrupt numeric values are bounded and color alpha is independent");
  check(a.panelColor()==0x00112233&&a.scale()==.3f&&a.inkColor()==0xFFFAFAFA,"fully transparent dark panel keeps bounded size and contrasting text");
  LabMenuAppearance chosen=new LabMenuAppearance(0xFF040506,43,142,73,0,67);chosen.save(c);
  a=LabMenuAppearance.read(c);
  check(a.backgroundColor==chosen.backgroundColor&&a.transparency==43&&a.sizePercent==142&&a.blurStrength==73&&a.dimPercent==0&&a.cornerRadiusDp==67,"every control survives saving and rereading");
  check((a.panelColor()>>>24)==145&&a.effectiveDimPercent(true)==0&&a.effectiveDimPercent(false)==0,"explicit zero dim survives blur availability changes");
  check(a.withBackgroundColor(0xFFFFFFFF).inkColor()==0xFF111111&&a.withBackgroundColor(0xFF000000).inkColor()==0xFFFAFAFA,"preset extremes retain legible text");
  check(LabMenuAppearance.parseColor(" #aB03fF ")==0xFFAB03FF,"custom RGB accepts trimmed mixed case");
  for(String invalid:new String[]{"#FFF","#FFFFFFFF","0x112233","#GG1122","112233","",null}){
   try{LabMenuAppearance.parseColor(invalid);throw new AssertionError("invalid custom color accepted");}catch(IllegalArgumentException expected){}
  }
  p.edit().putBoolean("enabled",true).putString("model","selected-model").putString("api_key","keep-existing-secret")
   .putInt("subtitle_size",21).putInt("menu_appearance_future",42).apply();
  java.util.List<LabMenuItems.Tool> defaults=LabMenuItems.read(c);
  check(defaults.contains(LabMenuItems.Tool.LIBRARY)&&defaults.size()==6,"one library entry in default menu");
  java.util.List<LabMenuItems.Tool> tools=LabMenuItems.decode("SUMMARY,UNKNOWN,HISTORY,LIBRARY,SUMMARY,SETTINGS");
  check(tools.size()==3&&tools.get(0)==LabMenuItems.Tool.SUMMARY&&tools.get(1)==LabMenuItems.Tool.LIBRARY,"legacy history merges with library without duplicate tools");
  tools=LabMenuItems.move(tools,LabMenuItems.Tool.SETTINGS,LabMenuItems.Tool.SUMMARY);
  LabMenuItems.save(c,tools);
  check(LabMenuItems.read(c).equals(tools)&&tools.get(0)==LabMenuItems.Tool.SETTINGS,"reordered tools survive reopening");
  LabMenuAppearance.reset(c);check(LabMenuItems.read(c).equals(tools),"appearance reset preserves menu tools");defaults(LabMenuAppearance.read(c));
  check(p.getBoolean("enabled",false)&&p.getString("model","").equals("selected-model")&&p.getString("api_key","").equals("keep-existing-secret")&&p.getInt("subtitle_size",0)==21&&p.getInt("menu_appearance_future",0)==42,"reset only removes the six menu appearance preferences");
  LabMenuItems.save(c,new java.util.ArrayList<>());check(LabMenuItems.read(c).isEmpty(),"all optional tools may be removed");
  p.edit().putInt("menu_tools",23).apply();check(LabMenuItems.read(c).equals(defaults),"wrong preference type recovers defaults");
  LabMenuItems.save(c,LabMenuItems.defaults());check(LabMenuItems.read(c).equals(defaults),"tools can be reset independently");
  check(!p.contains("menu_appearance_background")&&!p.contains("menu_appearance_radius"),"reset removes saved overrides");
 }
}
""",
}


class LabMenuAppearanceRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_recovery_persistence_and_appearance_only_reset(self):
        sources = dict(SOURCES)
        sources["mi/tiktokmi/LabMenuAppearance.java"] = (
            ROOT / "inject/java/mi/tiktokmi/LabMenuAppearance.java"
        ).read_text(encoding="utf-8")
        sources["mi/tiktokmi/LabMenuItems.java"] = (ROOT / "inject/java/mi/tiktokmi/LabMenuItems.java").read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                target = work / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(source, encoding="utf-8")
            compiled = subprocess.run(
                ["javac", "-encoding", "UTF-8", "-d", str(work)]
                + [str(work / name) for name in sources],
                capture_output=True, text=True, timeout=30,
            )
            self.assertEqual(0, compiled.returncode, compiled.stderr)
            run = subprocess.run(
                ["java", "-cp", str(work), "mi.tiktokmi.MenuAppearanceHarness"],
                capture_output=True, text=True, timeout=30,
            )
            self.assertEqual(0, run.returncode, run.stderr)
