"""The transcript follows only its native player and releases all scheduled work."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_menu_appearance_runtime import SOURCES
from test_lab_subtitle_appearance_runtime import typography_sources
from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT
from test_lab_summary_window_runtime import SUMMARY_DOUBLES

ROOT = pathlib.Path(__file__).resolve().parents[1]


def sources():
    doubles = {k: v for k, v in SUMMARY_DOUBLES.items() if k.startswith("android/")}
    doubles["android/view/View.java"] = doubles["android/view/View.java"].replace(
        "public boolean enabled=true;", "public boolean selected;public Object background;public CharSequence description;public boolean enabled=true;"
    ).replace("public void setBackground(Object value){}", "public void setBackground(Object value){background=value;}").replace(
        "public int getWidth()", "public int getTop(){return top;}public void setSelected(boolean b){selected=b;}public void setFocusable(boolean b){}public void setBackgroundColor(int c){}public void setTranslationY(float y){translationY=y;}public boolean removeCallbacks(Runnable r){return posts.removeIf(p->p==r);}public int getWidth()"
    ).replace("public void setContentDescription(CharSequence value){}", "public void setContentDescription(CharSequence value){description=value;}").replace("VISIBLE=0,GONE=8", "VISIBLE=0,INVISIBLE=4,GONE=8")
    doubles["android/view/ViewGroup.java"] = doubles["android/view/ViewGroup.java"].replace(
        "public void removeView(View child)", "public void removeAllViews(){for(View v:children)v.parent=null;children.clear();}public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public void removeView(View child)"
    )
    doubles["android/widget/FrameLayout.java"] = doubles["android/widget/FrameLayout.java"].replace("public int gravity=-1,leftMargin,topMargin;", "public int gravity=-1,leftMargin,topMargin,rightMargin,bottomMargin;")
    doubles["android/widget/TextView.java"] = doubles["android/widget/TextView.java"].replace(
        "public void setTextSize(float v){}", "public void setTextSize(float v){}public void setTextColor(int c){textColor=c;}public void setGravity(int g){}"
    )
    doubles["android/widget/TextView.java"] = doubles["android/widget/TextView.java"].replace(
        "public void setTextSize(float v){}", "public float size,multiplier;public android.graphics.Typeface face;public void setTextSize(float v){size=v;}public void setBreakStrategy(int n){}public void setHyphenationFrequency(int n){}public void setIncludeFontPadding(boolean b){}public void setLineSpacing(float e,float m){multiplier=m;}public void setTypeface(android.graphics.Typeface f){face=f;}"
    )
    doubles["android/view/View.java"] = doubles["android/view/View.java"].replace("public int getTop()", "public int topPadding;public int getTop()").replace("public void setPadding(int a,int b,int c,int d){}", "public void setPadding(int a,int b,int c,int d){topPadding=b;}")
    doubles["android/view/ViewGroup.java"] = doubles["android/view/ViewGroup.java"].replace("public int getChildCount()", "public int indexOfChild(View v){return children.indexOf(v);}public int getChildCount()")
    doubles.update({k:v for k,v in typography_sources().items() if k != "android/text/Layout.java"})
    doubles["android/text/Layout.java"] = doubles["android/text/Layout.java"].replace("public class Layout{", "public class Layout{public static final int BREAK_STRATEGY_SIMPLE=0,HYPHENATION_FREQUENCY_NONE=0;")
    doubles["android/content/Context.java"] = doubles["android/content/Context.java"].replace("public class Context{", "public class Context{public android.content.res.Resources getResources(){return new android.content.res.Resources();}")
    doubles["android/content/res/Resources.java"] = "package android.content.res;public class Resources{public Configuration getConfiguration(){return new Configuration();}}"
    doubles["android/content/res/Configuration.java"] = "package android.content.res;public class Configuration{public float fontScale=1f;}"
    doubles["android/graphics/drawable/Drawable.java"] = "package android.graphics.drawable;public class Drawable{}"
    doubles["android/widget/ImageButton.java"] = """package android.widget;public class ImageButton extends android.view.View{
public android.graphics.drawable.Drawable drawable=new android.graphics.drawable.Drawable();public ImageButton(android.content.Context c){super(c);}
public android.graphics.drawable.Drawable getDrawable(){return drawable;}public void setImageDrawable(android.graphics.drawable.Drawable d){drawable=d;}}"""
    doubles["android/content/res/ColorStateList.java"] = "package android.content.res;public class ColorStateList{public static ColorStateList valueOf(int c){return new ColorStateList();}}"
    doubles["android/widget/SeekBar.java"] = """package android.widget;public class SeekBar extends android.view.View{
public int progress;public OnSeekBarChangeListener listener;public SeekBar(android.content.Context c){super(c);}public interface OnSeekBarChangeListener{void onStartTrackingTouch(SeekBar s);void onStopTrackingTouch(SeekBar s);void onProgressChanged(SeekBar s,int p,boolean user);}
public void setMax(int n){}public void setProgress(int n){progress=n;if(listener!=null)listener.onProgressChanged(this,n,false);}public int getProgress(){return progress;}
public void setOnSeekBarChangeListener(OnSeekBarChangeListener l){listener=l;}public void setProgressTintList(Object o){}public void setThumbTintList(Object o){}public void setProgressBackgroundTintList(Object o){}}"""
    doubles["android/view/Gravity.java"] = "package android.view;public class Gravity{public static int CENTER=17,BOTTOM=80,RIGHT=5;}"
    doubles["android/view/MotionEvent.java"] = doubles["android/view/MotionEvent.java"].replace("ACTION_CANCEL=3", "ACTION_CANCEL=3,ACTION_SCROLL=8")
    doubles["android/view/KeyEvent.java"] = """package android.view;public class KeyEvent{public static final int ACTION_DOWN=0,KEYCODE_DPAD_UP=19,KEYCODE_DPAD_DOWN=20,KEYCODE_PAGE_UP=92,KEYCODE_PAGE_DOWN=93,KEYCODE_MOVE_HOME=122,KEYCODE_MOVE_END=123,KEYCODE_SPACE=62;int key;public KeyEvent(int key){this.key=key;}public int getAction(){return 0;}public int getKeyCode(){return key;}}"""
    doubles["android/widget/ScrollView.java"] = """package android.widget;import android.view.*;public class ScrollView extends FrameLayout{
public int y,smooth,flings;public ScrollView(android.content.Context c){super(c);}public void setFillViewport(boolean b){}public void setClipToPadding(boolean b){}public int getScrollY(){return y;}public void scrollTo(int x,int n){int old=y;y=n;onScrollChanged(x,n,x,old);}public void smoothScrollTo(int x,int n){smooth++;scrollTo(x,n);}public void fling(int n){flings++;}
public boolean onInterceptTouchEvent(MotionEvent e){return false;}public boolean onTouchEvent(MotionEvent e){return false;}public boolean onGenericMotionEvent(MotionEvent e){return false;}public boolean executeKeyEvent(KeyEvent e){return false;}protected void onScrollChanged(int x,int y,int oldX,int oldY){}protected void onSizeChanged(int w,int h,int oldW,int oldH){} }"""
    doubles["android/animation/ValueAnimator.java"] = "package android.animation;public class ValueAnimator{public static boolean enabled=true;public static boolean areAnimatorsEnabled(){return enabled;}}"
    doubles["android/content/SharedPreferences.java"] = SOURCES["android/content/SharedPreferences.java"]
    doubles["android/os/Bundle.java"] = """package android.os;public class Bundle{java.util.Map<String,Object> v=new java.util.HashMap<>();public void putString(String k,String s){v.put(k,s);}public String getString(String k,String d){return (String)v.getOrDefault(k,d);}public void putBoolean(String k,boolean b){v.put(k,b);}public boolean getBoolean(String k,boolean d){return (boolean)v.getOrDefault(k,d);}public void putInt(String k,int n){v.put(k,n);}public int getInt(String k,int d){return (int)v.getOrDefault(k,d);}}"""
    doubles["mi/tiktokmi/LabConfig.java"] = "package mi.tiktokmi;class LabConfig{static android.content.SharedPreferences prefs=new android.content.SharedPreferences();static android.content.SharedPreferences prefs(android.content.Context c){return prefs;}}"
    doubles["mi/tiktokmi/LabRecord.java"] = "package mi.tiktokmi;class LabRecord{String scope=\"one\",id=\"v\",sentenceSourceHash=\"\";java.util.List<LabCue> cues=new java.util.ArrayList<>(),sentenceCues=new java.util.ArrayList<>();}"
    doubles["mi/tiktokmi/LabPlayback.java"] = """package mi.tiktokmi;class LabPlayback{static String owner="one",id="v";static boolean visible=true,playing=true;static long position=1000,duration=10000;static int seeks,toggles;
static String scope(){return owner;}static boolean matches(android.app.Activity a,String v){return visible&&id.equals(v);}static long position(){return position;}static long duration(){return duration;}static boolean playing(){return playing;}
static boolean seek(String v,long p){if(!id.equals(v))throw new AssertionError("wrong player");seeks++;position=Math.min(duration-1,Math.max(0,p));return true;}static boolean toggle(String v){toggles++;playing=!playing;return true;}}"""
    doubles["mi/tiktokmi/Lab.java"] = """package mi.tiktokmi;class Lab{static Main MAIN=new Main();static class Main{java.util.List<Runnable> queued=new java.util.ArrayList<>();void postDelayed(Runnable r,int n){queued.add(r);}void removeCallbacks(Runnable r){queued.removeIf(p->p==r);}void tick(){java.util.List<Runnable> copy=new java.util.ArrayList<>(queued);queued.clear();for(Runnable r:copy)r.run();}}}"""
    doubles["mi/tiktokmi/LabUi.java"] = """package mi.tiktokmi;import android.content.*;import android.view.*;import android.widget.*;class LabUi{static final int INK=1,MUTED=2;static int dp(Context c,float n){return Math.round(n);}static int ink(Context c){return 1;}static int muted(Context c){return 2;}static int paper(Context c){return 3;}static int surface(Context c){return 4;}static int lineColor(Context c){return 5;}
static LinearLayout row(Context c){return new LinearLayout(c);}static LinearLayout column(Context c){return row(c);}static TextView text(Context c,String s,int size,int color){TextView t=new TextView(c);t.setText(s);return t;}static ImageButton icon(Context c,String kind,String label,Runnable action){ImageButton b=new ImageButton(c);b.setOnClickListener(v->action.run());return b;}static Object background(Context c,int color,int radius){return color;}static Object touch(Context c,int color,int radius){return color;}static View line(Context c){return new View(c);}static String time(long n){return ""+n;}static void notice(Context c,String s){} }"""
    doubles["org/json/JSONObject.java"] = JSON_OBJECT
    doubles["org/json/JSONArray.java"] = JSON_ARRAY
    for name in ("LabTranscript", "LabCue", "LabSubtitleReading"):
        doubles[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
    return doubles


HARNESS = r'''package mi.tiktokmi;import android.app.*;import android.os.*;import android.view.*;import android.widget.*;import java.lang.reflect.*;
public class Test {
 static boolean alive=true;static int opens,closes;static long openedAt;static Activity activity=new Activity();
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 static Object get(Object o,String name)throws Exception{Field f=o.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(o);}
 static void call(Object o,String name)throws Exception{Method m=o.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(o);}
 static LabTranscript reader(){return new LabTranscript(activity,new LinearLayout(activity),"one",()->alive,p->{opens++;openedAt=p;},()->closes++);}
 static LabRecord record(){LabRecord r=new LabRecord();r.cues.add(new LabCue(1,0,2500,"One.","一句。"));r.cues.add(new LabCue(2,4000,10000,"Two.","二句。"));return r;}
 static void layout(LabTranscript t)throws Exception{ScrollView s=(ScrollView)get(t,"scroll");s.width=340;s.height=450;t.rows.top=240;t.rows.height=t.rows.getChildCount()*70;((View)get(t,"controls")).top=160;((View)get(t,"controls")).height=50;for(int i=0;i<t.rows.getChildCount();i++)t.rows.getChildAt(i).top=i*70;}
 static void drain(){View.drainPosts();}
 static void scrollReset(LabTranscript t)throws Exception{((ScrollView)get(t,"scroll")).smooth=0;}
 public static void main(String[] args)throws Exception{
  LabConfig.prefs.edit().putString("subtitle_segmentation","original").apply();
  LabTranscript t=reader();t.addControls();t.content.addView(t.rows);LabRecord r=record();t.bind(r,r.cues,true);t.start();drain();
  check(((ScrollView)get(t,"scroll")).getScrollY()==0,"unmeasured content is not positioned prematurely");
  t.content.layout(0,0,340,1200);layout(t);drain();
  check(((ScrollView)get(t,"scroll")).getScrollY()==166,"first completed layout positions the current sentence below sticky controls");
  ScrollView scroll=(ScrollView)get(t,"scroll");View first=t.rows.getChildAt(0),second=t.rows.getChildAt(2);
  check(first.selected&&!second.selected&&LabPlayback.toggles==0&&opens==0,"opening highlights native time without touching playback");
  TextView zh=(TextView)((java.util.List<?>)get(t,"chinese")).get(0),en=(TextView)((java.util.List<?>)get(t,"original")).get(0);
  check(((LinearLayout)first).getChildAt(1)==en&&en.size==20&&zh.size==18,"reader uses source-first shared typography");
  LabSubtitleAppearance appearance=LabSubtitleAppearance.read(LabConfig.prefs);appearance.order="chinese_first";appearance.original.size=28;appearance.original.family="serif";appearance.original.lineHeight=180;appearance.chinese.size=15;appearance.gap=19;appearance.save(LabConfig.prefs);
  Lab.MAIN.tick();drain();
  check(t.rows.getChildAt(0)==first&&((LinearLayout)first).getChildAt(1)==zh&&en.size==28&&zh.size==15&&en.face.family.equals("serif")&&en.multiplier==1.8f&&en.topPadding==19,"style refresh updates unchanged cues in place and uses language metrics");
  scrollReset(t);int rows=t.rows.getChildCount();LabPlayback.position=4500;Lab.MAIN.tick();drain();
  check(!first.selected&&second.selected&&scroll.smooth==1,"new sentence highlights and smoothly follows");
  check(t.rows.getChildAt(0)==first&&t.rows.getChildCount()==rows,"time updates keep original row nodes");
  scroll.onGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_SCROLL,20,20));scroll.scrollTo(0,37);LabPlayback.position=1000;Lab.MAIN.tick();drain();
  check(first.selected&&scroll.getScrollY()==37&&((View)get(t,"returnToCue")).visibility==View.VISIBLE,"manual reading keeps position while highlighting continues");
  appearance.original.size=24;appearance.order="source_first";appearance.save(LabConfig.prefs);Lab.MAIN.tick();drain();
  check(scroll.getScrollY()==37&&(boolean)get(t,"detached")&&LabPlayback.toggles==0,"changing style preserves manual reading and playback state");
  ((View)get(t,"returnToCue")).performClick();drain();check(scroll.getScrollY()!=37&&((View)get(t,"returnToCue")).visibility==View.GONE,"return finds the playing cue and resumes following");
  ((View)get(t,"play")).performClick();check(!LabPlayback.playing&&LabPlayback.toggles==1,"pause controls only existing player");
  second.performClick();drain();check(LabPlayback.position==4000&&!LabPlayback.playing&&closes==0&&opens==0,"sentence seek keeps panel and pause state");
  SeekBar progress=(SeekBar)get(t,"progress");progress.listener.onStartTrackingTouch(progress);progress.setProgress(6000);Lab.MAIN.tick();check(progress.progress==6000,"clock does not fight a scrub in progress");progress.listener.onStopTrackingTouch(progress);
  check(LabPlayback.position==6000&&!LabPlayback.playing&&opens==0,"scrubbing seeks existing player without starting another");
  LabPlayback.position=3000;Lab.MAIN.tick();drain();check(!first.selected&&!second.selected,"long speech gap has no false current sentence");
  t.bind(r,r.cues,true);check(t.rows.getChildAt(0)==first,"unrelated record refresh retains row identity");
  LabRecord translated=record();translated.cues.get(0).translation="新翻译。";t.bind(translated,translated.cues,true);check(t.rows.getChildAt(0)!=first,"actual subtitle edit refreshes rows");
  ((TextView)((java.util.List<?>)get(t,"languages")).get(1)).performClick();
  check(LabConfig.prefs.getInt("transcript_mode",0)==1&&((View)((java.util.List<?>)get(t,"original")).get(0)).visibility==View.GONE,"reader language is saved separately");
  translated.cues.get(0).translation="";t.bind(translated,translated.cues,true);check(((View)((java.util.List<?>)get(t,"original")).get(0)).visibility==View.VISIBLE,"missing translation keeps source readable");
  scroll.executeKeyEvent(new KeyEvent(KeyEvent.KEYCODE_PAGE_DOWN));check((boolean)get(t,"detached"),"keyboard reading suspends follow");
  Bundle saved=new Bundle();t.save(saved);t.stop();int seeks=LabPlayback.seeks;drain();check(Lab.MAIN.queued.isEmpty(),"stop removes tick and queued alignment");
  LabTranscript restored=reader();restored.restore(saved,"v");restored.bind(r,r.cues,true);layout(restored);restored.start();drain();
  check((boolean)get(restored,"detached"),"recreation keeps manual reading mode");
  restored.stop();LabTranscript other=reader();other.restore(saved,"other");check(!(boolean)get(other,"detached"),"another record cannot inherit reading state");
  other.bind(r,r.cues,true);layout(other);other.start();drain();LabPlayback.id="different";Lab.MAIN.tick();drain();
  check(!((View)get(other,"follow")).enabled&&!((View)get(other,"progress")).enabled&&!(boolean)get(other,"matched"),"another playing video cannot highlight or control this record");
  ((View)get(other,"play")).performClick();check(opens==1&&openedAt==0&&LabPlayback.seeks==seeks,"only explicit play requests the other record");
  LabPlayback.id="v";Lab.MAIN.tick();drain();((View)get(other,"video")).performClick();check(closes==1&&opens==1,"return to picture closes tools without restarting playback");
  LabPlayback.owner="two";Lab.MAIN.tick();drain();check(Lab.MAIN.queued.isEmpty(),"account switch cancels scheduled observation");((View)get(other,"play")).performClick();check(opens==1,"old account cannot start playback");
  LabPlayback.owner="one";alive=true;other.start();LabPlayback.position=4500;Lab.MAIN.tick();other.stop();int y=((ScrollView)get(other,"scroll")).getScrollY();drain();check(((ScrollView)get(other,"scroll")).getScrollY()==y,"stopped page rejects queued scroll");
  other.start();alive=false;Lab.MAIN.tick();check(Lab.MAIN.queued.isEmpty(),"hidden or destroyed page cannot schedule more work");
  System.out.println("PASS transcript follow, manual reading, pause/seek, identity and lifecycle");
 }
}'''


@unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
class LabTranscriptRuntimeTest(unittest.TestCase):
    def test_native_follow_reading_controls_and_lifecycle(self):
        files = sources()
        files["mi/tiktokmi/Test.java"] = HARNESS
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in files.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / name) for name in files], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
