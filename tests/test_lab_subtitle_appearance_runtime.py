"""Subtitle palettes survive saving and bounded display pages retain both full texts."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_menu_appearance_runtime import SOURCES

ROOT = pathlib.Path(__file__).resolve().parents[1]


def typography_sources():
    source = (ROOT / "inject/java/mi/tiktokmi/LabSubtitleAppearance.java").read_text()
    model = source[:source.index("    static void showSettings(")] + "}"
    model = model.replace("integer(prefs,", "LabSubtitleTextStyle.integer(prefs,").replace("string(prefs,", "LabSubtitleTextStyle.string(prefs,").replace("limit(", "LabSubtitleTextStyle.limit(")
    return {
        "mi/tiktokmi/LabSubtitleAppearance.java": model,
        **{f"mi/tiktokmi/{name}.java": (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text() for name in ("LabSubtitleTextStyle", "LabSubtitleTheme", "LabSubtitlePages")},
        "android/graphics/Typeface.java": "package android.graphics;public class Typeface{public static final int NORMAL=0,BOLD=1;public String family;public int weight;public static Typeface create(String n,int s){Typeface t=new Typeface();t.family=n;t.weight=s==BOLD?700:400;return t;}public static Typeface create(Typeface t,int w,boolean i){Typeface r=create(t.family,NORMAL);r.weight=w;return r;}}",
        "android/os/Build.java": "package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}",
        "android/text/Layout.java": "package android.text;public class Layout{public static final int BREAK_STRATEGY_SIMPLE=0,HYPHENATION_FREQUENCY_NONE=0;}",
    }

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
  check(a.original.size==20&&a.chinese.size==18&&a.original.weight==500&&a.chinese.weight==400&&a.original.opacity==100&&a.chinese.opacity==100&&a.sourceFirst(),"readable source-first defaults");
  check(a.opacity==78&&a.minHeight==104&&a.maxHeight==320&&a.theme.equals("cinema")&&!prefs.contains("subtitle_order"),"reading defaults does not write preferences");
  prefs.edit().putInt("subtitle_font",18).putInt("subtitle_opacity",85).putString("subtitle_segmentation","original").putBoolean("subtitle_hold_gaps",false).apply();
  a=LabSubtitleAppearance.read(prefs);check(a.chinese.size==18&&a.original.size==16&&a.original.opacity==72&&a.opacity==85,"legacy typography and background retained");
  for(String id:LabSubtitleTheme.IDS){a.theme=id;a.chinese.size=27;a.opacity=0;a.chinese.weight=600;a.minHeight=180;a.maxHeight=380;a.background=0xFF203844;a.foreground=0xFFF8DFB0;a.save(prefs);a=LabSubtitleAppearance.read(prefs);
   check(a.theme.equals(id)&&a.opacity==0&&a.chinese.size==27&&a.chinese.weight==600&&a.minHeight==180&&a.maxHeight==380&&a.background==0xFF203844&&a.foreground==0xFFF8DFB0,"each palette and custom RGB survives saving");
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
  prefs=new SharedPreferences();prefs.edit().putString("subtitle_theme","invalid").putInt("subtitle_font",999).putInt("subtitle_opacity",-1).putInt("subtitle_weight",912).putInt("subtitle_min_height",999).putInt("subtitle_max_height",1).putString("subtitle_background","#bad").apply();
  a=LabSubtitleAppearance.read(prefs);check(a.theme.equals("cinema")&&a.chinese.size==32&&a.opacity==0&&a.chinese.weight==500&&a.minHeight==220&&a.maxHeight==220&&a.background==0xFF17191E,"invalid values bounded without corrupting saved text");
  prefs.edit().putString("subtitle_font","wrong type").putBoolean("subtitle_theme",true).apply();a=LabSubtitleAppearance.read(prefs);check(a.chinese.size==20&&a.theme.equals("cinema"),"bad preference types recover");
  prefs=new SharedPreferences();a=LabSubtitleAppearance.read(prefs);
  a.original.size=30;a.original.family="serif";a.original.weight=700;a.original.opacity=93;a.original.lineHeight=175;a.original.color="#A0B1C2";
  a.chinese.size=16;a.chinese.family="monospace";a.chinese.lineHeight=120;a.order="chinese_first";a.gap=22;a.save(prefs);
  String saved=LabSubtitleAppearance.read(prefs).textKey();a.recommend();
  check(LabSubtitleAppearance.read(prefs).textKey().equals(saved),"draft changes and restoring recommendations do not write saved style");
  a=LabSubtitleAppearance.read(prefs);
  check(!a.sourceFirst()&&a.original.size==30&&a.chinese.size==16&&a.original.family.equals("serif")&&a.chinese.family.equals("monospace")&&a.original.weight==700&&a.original.opacity==93&&a.original.lineHeight==175&&a.chinese.lineHeight==120&&a.gap==22,"each language survives saving independently");
  check(a.original.ink(0xff000000)==0xeda0b1c2&&a.chinese.ink(0xff123456)==0xff123456,"per-language custom color and theme inheritance are independent");
  a.theme="paper";a.save(prefs);check(LabSubtitleAppearance.read(prefs).original.color.equals("#A0B1C2"),"changing palette retains explicit language color");
  android.content.Context context=new android.content.Context();android.widget.LinearLayout pair=new android.widget.LinearLayout(context);
  android.widget.TextView zh=new android.widget.TextView(context),en=new android.widget.TextView(context);pair.addView(zh);pair.addView(en);
  a.apply(zh,en,0xff123456);a.arrange(pair,zh,en);a.spacing(zh,en);
  check(zh.size==16&&en.size==30&&en.face.family.equals("serif")&&en.face.weight==700&&en.multiplier==1.75f&&zh.multiplier==1.2f,"actual views receive independent font metrics");
  check(pair.getChildAt(0)==zh&&en.topPadding==22&&zh.topPadding==0,"Chinese-first layout spaces only the second language");
  a.order="source_first";a.arrange(pair,zh,en);a.spacing(zh,en);
  check(pair.getChildAt(0)==en&&en.size==30&&zh.size==16&&zh.topPadding==22&&en.topPadding==0,"changing order never swaps language styles");
  zh.setVisibility(android.view.View.GONE);a.spacing(zh,en);check(en.topPadding==0&&zh.topPadding==0,"single-language layout has no phantom gap");
  prefs.edit().putInt("subtitle_source_size",999).putInt("subtitle_chinese_size",-1).putInt("subtitle_source_line_height",900).putInt("subtitle_chinese_line_height",0).putString("subtitle_source_family","missing").putInt("subtitle_source_opacity",-10).putString("subtitle_order","bad").putInt("subtitle_language_gap",999).putString("subtitle_source_weight","bad type").putString("subtitle_source_color","#bad").apply();
  a=LabSubtitleAppearance.read(prefs);check(a.original.size==32&&a.chinese.size==12&&a.original.lineHeight==200&&a.chinese.lineHeight==100&&a.original.opacity==0&&a.original.family.equals("sans-serif")&&a.sourceFirst()&&a.gap==32&&a.original.color.isEmpty(),"invalid new values are safely recovered");
  pages("慢一点🙂，也很好。".repeat(120),"  Slow down.\n\nSee a little more.  ".repeat(120),55);
  pages("", "https://example.test/"+"x".repeat(4000),42);pages("只看中文。".repeat(100),"",23);pages("","",10);pages("一句话。","One sentence.",100);
 }
}'''


class LabSubtitleAppearanceRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_palette_migration_persistence_and_complete_pages(self):
        sources = {k: v for k, v in SOURCES.items() if k.startswith("android/")}
        sources.update(typography_sources())
        sources.update({
            "android/app/Activity.java": "package android.app;public class Activity{}",
            "android/view/View.java": "package android.view;public class View{public static final int VISIBLE=0,GONE=8;int visible;android.content.Context context;public int topPadding;public View(android.content.Context c){context=c;}public android.content.Context getContext(){return context;}public int getVisibility(){return visible;}public void setVisibility(int v){visible=v;}public void setPadding(int l,int t,int r,int b){topPadding=t;}}",
            "android/widget/LinearLayout.java": "package android.widget;public class LinearLayout extends android.view.View{java.util.List<android.view.View> children=new java.util.ArrayList<>();public LinearLayout(android.content.Context c){super(c);}public void addView(android.view.View v){children.add(v);}public void removeView(android.view.View v){children.remove(v);}public int indexOfChild(android.view.View v){return children.indexOf(v);}public android.view.View getChildAt(int n){return children.get(n);}}",
            "android/widget/TextView.java": "package android.widget;public class TextView extends android.view.View{public int color;public float size,multiplier;public android.graphics.Typeface face;public TextView(android.content.Context c){super(c);}public void setTextSize(float n){size=n;}public void setBreakStrategy(int n){}public void setHyphenationFrequency(int n){}public void setIncludeFontPadding(boolean b){}public void setLineSpacing(float extra,float n){multiplier=n;}public void setTypeface(android.graphics.Typeface f){face=f;}public void setTextColor(int n){color=n;}}",
            "mi/tiktokmi/LabUi.java": "package mi.tiktokmi;class LabUi{static int dp(android.content.Context c,float n){return Math.round(n);}}",
        })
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
