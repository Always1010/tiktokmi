"""Subtitle palettes survive saving and bounded display pages retain both full texts."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_export_runtime import method
from test_lab_menu_appearance_runtime import SOURCES

ROOT = pathlib.Path(__file__).resolve().parents[1]

HARNESS = r'''package mi.tiktokmi;
import java.util.*;
import android.content.*;
public class SubtitleAppearanceTest {
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 static double linear(int v){double x=v/255.;return x<=.04045?x/12.92:Math.pow((x+.055)/1.055,2.4);}
 static double luminance(int c){return .2126*linear(c>>16&255)+.7152*linear(c>>8&255)+.0722*linear(c&255);}
 static void pages(String cn,String en,int cap){
  List<String[]> pages=LabSubtitlePages.split(cn,en,(a,b)->a.codePointCount(0,a.length())+b.codePointCount(0,b.length())<=cap);
  StringBuilder a=new StringBuilder(),b=new StringBuilder();
  for(String[] pair:pages){a.append(pair[0]);b.append(pair[1]);check(pair[0].codePointCount(0,pair[0].length())+pair[1].codePointCount(0,pair[1].length())<=cap,"each page fits");
   for(String text:pair)for(int i=0;i<text.length();i++){char c=text.charAt(i);if(Character.isHighSurrogate(c)){check(i+1<text.length()&&Character.isLowSurrogate(text.charAt(++i)),"emoji pair stays intact");}else check(!Character.isLowSurrogate(c),"no isolated low surrogate");}
  }
  check(a.toString().equals(cn)&&b.toString().equals(en),"all source whitespace, punctuation and translation retained exactly");
 }
 public static void main(String[] args){
  SharedPreferences prefs=new SharedPreferences();LabSubtitleAppearance a=LabSubtitleAppearance.read(prefs);
  check(a.font==20&&a.opacity==78&&a.weight==500&&a.minHeight==104&&a.maxHeight==320&&a.theme.equals("cinema"),"new settings have complete defaults");
  prefs.edit().putInt("subtitle_font",18).putInt("subtitle_opacity",85).putString("subtitle_segmentation","original").putBoolean("subtitle_hold_gaps",false).apply();
  a=LabSubtitleAppearance.read(prefs);check(a.font==18&&a.opacity==85,"existing appearance values retained");
  for(String id:LabSubtitleTheme.IDS){a.theme=id;a.font=27;a.opacity=0;a.weight=600;a.minHeight=180;a.maxHeight=380;a.background=0xFF203844;a.foreground=0xFFF8DFB0;a.save(prefs);a=LabSubtitleAppearance.read(prefs);
   check(a.theme.equals(id)&&a.opacity==0&&a.font==27&&a.weight==600&&a.minHeight==180&&a.maxHeight==380&&a.background==0xFF203844&&a.foreground==0xFFF8DFB0,"each palette and custom RGB survives saving");
   check(a.background(false)>>>24==0,"background alpha does not fade text");
   if(!id.equals("custom"))for(boolean night:new boolean[]{false,true}){double x=luminance(LabSubtitleTheme.background(id,night,0)),y=luminance(LabSubtitleTheme.foreground(id,night,0));check((Math.max(x,y)+.05)/(Math.min(x,y)+.05)>=7,"preset has high contrast at opaque background: "+id);}
  }
  check(prefs.getString("subtitle_segmentation","").equals("original")&&!prefs.getBoolean("subtitle_hold_gaps",true),"appearance saving preserves reading preferences");
  a.theme="auto";a.opacity=100;check(a.background(false)!=a.background(true)&&a.foreground(false)!=a.foreground(true),"auto responds to both system themes");
  for(int bg:new int[]{0xff17191e,0xfff5f3ef,0xff183e34,0xff172f4a,0xff352b46,0xff472d3b,0xffefe2ca,0xff747474,0xff757575,0xff767676,0xff203844}){
   double x=luminance(bg),y=luminance(LabSubtitleTheme.controlInk(bg));
   check((Math.max(x,y)+.05)/(Math.min(x,y)+.05)>=4.5,"toolbar contrast survives presets, custom colors and threshold");
   check(LabSubtitleTheme.controlInk(bg)==LabSubtitleTheme.controlInk(bg&0x00ffffff),"body opacity does not fade controls");
  }
  prefs.edit().putString("subtitle_theme","invalid").putInt("subtitle_font",999).putInt("subtitle_opacity",-1).putInt("subtitle_weight",912).putInt("subtitle_min_height",999).putInt("subtitle_max_height",1).putString("subtitle_background","#bad").apply();
  a=LabSubtitleAppearance.read(prefs);check(a.theme.equals("cinema")&&a.font==32&&a.opacity==0&&a.weight==500&&a.minHeight==220&&a.maxHeight==220&&a.background==0xFF17191E,"invalid values bounded without corrupting saved text");
  prefs.edit().putString("subtitle_font","wrong type").putBoolean("subtitle_theme",true).apply();a=LabSubtitleAppearance.read(prefs);check(a.font==20&&a.theme.equals("cinema"),"bad preference types recover");
  pages("慢一点🙂，也很好。".repeat(120),"  Slow down.\n\nSee a little more.  ".repeat(120),55);
  pages("", "https://example.test/"+"x".repeat(4000),42);pages("只看中文。".repeat(100),"",23);pages("","",10);pages("一句话。","One sentence.",100);
 }
}'''


class LabSubtitleAppearanceRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_palette_migration_persistence_and_complete_pages(self):
        sources = {k: v for k, v in SOURCES.items() if k.startswith("android/")}
        source = (ROOT / "inject/java/mi/tiktokmi/LabSubtitleAppearance.java").read_text()
        signatures = ("static LabSubtitleAppearance read(", "int background(", "int foreground(", "void save(", "private static int integer(", "private static String string(", "private static int limit(")
        sources["mi/tiktokmi/LabSubtitleAppearance.java"] = "package mi.tiktokmi;import android.content.SharedPreferences;class LabSubtitleAppearance{int font,opacity,weight,minHeight,maxHeight,background,foreground;String theme;" + "\n".join(method(source, signature) for signature in signatures) + "}"
        for name in ("LabSubtitleTheme", "LabSubtitlePages"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        sources["mi/tiktokmi/SubtitleAppearanceTest.java"] = HARNESS
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.SubtitleAppearanceTest"], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
