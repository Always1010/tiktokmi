"""Exercise summary cache, request, and foreground ownership boundaries on the JVM."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_overlay_runtime import DOUBLES, ROOT


SUMMARY_DOUBLES = dict(DOUBLES)
SUMMARY_DOUBLES["android/content/Context.java"] = SUMMARY_DOUBLES["android/content/Context.java"].replace(
    'public static final String WINDOW_SERVICE="window";',
    'public static final String WINDOW_SERVICE="window",CLIPBOARD_SERVICE="clipboard";'
).replace('return new android.view.WindowManager();}', 'return name.equals(CLIPBOARD_SERVICE)?new ClipboardManager():new android.view.WindowManager();}')
SUMMARY_DOUBLES["android/content/ClipboardManager.java"] = '''package android.content;
public class ClipboardManager{public static String copied;public void setPrimaryClip(ClipData data){copied=data.text;}}'''
SUMMARY_DOUBLES["android/content/ClipData.java"] = '''package android.content;
public class ClipData{String text;public static ClipData newPlainText(String label,String text){ClipData d=new ClipData();d.text=text;return d;}}'''
SUMMARY_DOUBLES["android/graphics/Rect.java"] = SUMMARY_DOUBLES["android/graphics/Rect.java"].replace(
    'public int width()', 'public void offset(int x,int y){left+=x;right+=x;top+=y;bottom+=y;}public boolean intersect(int l,int t,int r,int b){left=Math.max(left,l);top=Math.max(top,t);right=Math.min(right,r);bottom=Math.min(bottom,b);return width()>0&&height()>0;} public int width()')
SUMMARY_DOUBLES["android/view/View.java"] = SUMMARY_DOUBLES["android/view/View.java"].replace(
    'public ViewGroup parent;', 'public boolean enabled=true;public ViewGroup parent;').replace(
    'public void setElevation(float value){}', '''public void setElevation(float value){}
 public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}public ViewGroup.LayoutParams getLayoutParams(){return params;}
 public void setEnabled(boolean b){enabled=b;}public void setAlpha(float a){}public void setTooltipText(CharSequence text){}
 public interface OnAttachStateChangeListener{void onViewAttachedToWindow(View v);void onViewDetachedFromWindow(View v);}
 public void addOnAttachStateChangeListener(OnAttachStateChangeListener l){}''')
SUMMARY_DOUBLES["android/view/ViewGroup.java"] = SUMMARY_DOUBLES["android/view/ViewGroup.java"].replace(
    'public void setClipChildren(boolean value){}', 'public void requestDisallowInterceptTouchEvent(boolean v){}public void setClipChildren(boolean value){}')
SUMMARY_DOUBLES["android/widget/FrameLayout.java"] = SUMMARY_DOUBLES["android/widget/FrameLayout.java"].replace(
    'public int gravity=-1;', 'public int gravity=-1,leftMargin,topMargin;')
SUMMARY_DOUBLES["android/widget/TextView.java"] = '''package android.widget;
public class TextView extends android.view.View{public CharSequence text="";public TextView(android.content.Context c){super(c);}public void setText(CharSequence s){text=s;}public CharSequence getText(){return text;}public void setTextSize(float v){}public void setTextIsSelectable(boolean b){}}'''
SUMMARY_DOUBLES["android/widget/LinearLayout.java"] = '''package android.widget;
public class LinearLayout extends FrameLayout{public LinearLayout(android.content.Context c){super(c);}public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public LayoutParams(int w,int h){super(w,h);}public LayoutParams(int w,int h,float weight){super(w,h);}}}'''
SUMMARY_DOUBLES["android/app/AlertDialog.java"] = '''package android.app;
public class AlertDialog{public static AlertDialog last;public interface Click{void clicked(AlertDialog d,int which);}Click action;
 public void show(){last=this;}public void dismiss(){}public void confirm(){if(action!=null)action.clicked(this,1);}
 public static class Builder{Click action;public Builder setMessage(String s){return this;}public Builder setNegativeButton(String s,Click c){return this;}public Builder setPositiveButton(String s,Click c){action=c;return this;}public AlertDialog create(){AlertDialog d=new AlertDialog();d.action=action;return d;}}}'''
SUMMARY_DOUBLES["mi/tiktokmi/LabRecord.java"] = '''package mi.tiktokmi;
class LabRecord{String scope="account",id="video",summary="",visualSummary="",error="";String key(){return scope+":"+id;}LabRecord copy(){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.summary=summary;r.visualSummary=visualSummary;r.error=error;return r;}}'''
SUMMARY_DOUBLES["mi/tiktokmi/LabUi.java"] = '''package mi.tiktokmi;
class LabUi{static int INK=0,MUTED=1;static int dp(android.content.Context c,float n){return Math.round(n);}static int paper(android.content.Context c){return 0;}
 static android.widget.LinearLayout column(android.content.Context c){return new android.widget.LinearLayout(c);}static android.widget.LinearLayout row(android.content.Context c){return column(c);}
 static android.widget.TextView text(android.content.Context c,String value,float size,int ink){android.widget.TextView t=new android.widget.TextView(c);t.setText(value);return t;}
 static android.widget.ImageButton icon(android.content.Context c,String glyph,String label,Runnable action){android.widget.ImageButton b=new android.widget.ImageButton(c);b.setOnClickListener(v->action.run());return b;}
 static Object background(android.content.Context c,int color,float r){return null;}static android.view.View line(android.content.Context c){return new android.view.View(c);}
 static android.app.AlertDialog.Builder dialog(android.app.Activity a,String title){return new android.app.AlertDialog.Builder();}static void notice(android.content.Context c,String text){}}
'''
SUMMARY_DOUBLES["mi/tiktokmi/LabBubbleAppearance.java"] = 'package mi.tiktokmi;class LabBubbleAppearance{static int summaryFont(android.content.Context c){return 13;}}'
SUMMARY_DOUBLES["mi/tiktokmi/Lab.java"] = '''package mi.tiktokmi;
class Lab{static final Main MAIN=new Main();static class Main{void post(Runnable r){r.run();}}static boolean delayed,accepting=true;static Runnable consent;
 static java.util.ArrayDeque<Runnable> tasks=new java.util.ArrayDeque<>();static boolean enqueue(Runnable r){if(!accepting)return false;if(delayed)tasks.add(r);else r.run();return true;}
 static void confirmAi(android.app.Activity a,LabRecord r,Runnable action){if(delayed)consent=action;else action.run();}}
'''
SUMMARY_DOUBLES["mi/tiktokmi/LabJobs.java"] = '''package mi.tiktokmi;
class LabJobs{static java.util.Set<Runnable> listeners=new java.util.HashSet<>();static boolean running,reject,visual,regenerate;static int starts,cancels;static String state="",type="";
 static void addListener(Runnable r){listeners.add(r);}static void removeListener(Runnable r){listeners.remove(r);}static boolean busy(LabRecord r){return running;}
 static String status(LabRecord r){return state;}static int progress(LabRecord r){return 20;}static String kind(LabRecord r){return type;}
 static void changed(){for(Runnable r:new java.util.ArrayList<>(listeners))r.run();}
 static void summarize(android.content.Context c,LabRecord r,boolean v,boolean fresh){starts++;visual=v;regenerate=fresh;type=v?"visual":"summary";running=!reject;state=reject?"任务队列已满，请稍后重试":"正在生成解读";changed();}
 static void cancel(LabRecord r){cancels++;running=false;state="已取消";changed();}}
'''
SUMMARY_DOUBLES["mi/tiktokmi/LabStore.java"] = 'package mi.tiktokmi;class LabStore{static LabRecord saved=new LabRecord();static LabRecord get(android.content.Context c,String scope,String id){return saved==null?null:saved.copy();}}'
SUMMARY_DOUBLES["mi/tiktokmi/Watch.java"] = 'package mi.tiktokmi;class Watch{static android.app.Activity owner;static android.app.Activity here(){return owner;}}'
SUMMARY_DOUBLES["mi/tiktokmi/LabPlayback.java"] = 'package mi.tiktokmi;class LabPlayback{static String owner="account",video="video";static String scope(){return owner;}static String id(){return video;}static boolean showing=true;static boolean visible(android.app.Activity a){return showing;}}'
for name in ("LabMenuView", "LabOverlay", "LabCaptionState", "LabSubtitleWindow", "LabBubbleView"):
    SUMMARY_DOUBLES.pop("mi/tiktokmi/" + name + ".java", None)

HARNESS = r'''package mi.tiktokmi;
import android.app.*;import android.widget.*;import android.view.*;
public class SummaryTest{
 static Activity a;static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
 static Object field(Object target,String name)throws Exception{java.lang.reflect.Field f=(target instanceof Class?(Class<?>)target:target.getClass()).getDeclaredField(name);f.setAccessible(true);return f.get(target instanceof Class?null:target);}
 static Object window()throws Exception{return field(LabSummaryWindow.class,"current");}
 static void call(Object target,String name)throws Exception{java.lang.reflect.Method m=target.getClass().getDeclaredMethod(name);m.setAccessible(true);m.invoke(target);}
 static TextView text(String name)throws Exception{return (TextView)field(window(),name);}static ImageButton button(String name)throws Exception{return (ImageButton)field(window(),name);}
 static void setup(){a=new host.VideoActivity();Watch.owner=a;((FrameLayout)a.getWindow().getDecorView()).layout(0,0,400,800);}
 public static void main(String[] args)throws Exception{setup();String scenario=args[0];
 if(scenario.equals("cache")){
  for(boolean visual:new boolean[]{false,true}){LabRecord r=new LabRecord();if(visual)r.visualSummary="saved visual";else r.summary="saved words";LabStore.saved=r;
   LabSummaryWindow.showForPlayback(a,r,!visual);check(LabJobs.starts==0,"saved other-mode summary never starts API job");
   check(text("answer").getText().toString().equals(visual?r.visualSummary:r.summary),"saved result immediately visible");
   button("copy").performClick();check(android.content.ClipboardManager.copied.equals(text("answer").getText()),"clipboard only gets actual saved summary");
   call(window(),"closeManually");check(LabJobs.listeners.isEmpty()&&LabJobs.cancels==0,"manual close releases UI listener without cancelling jobs");}
  LabSummaryWindow.showForRecord(a,new LabRecord());check(LabJobs.starts==0,"saved record with no answer needs explicit generation");
 }else if(scenario.equals("generation")){
  LabSummaryWindow.showForPlayback(a,new LabRecord(),false);check(LabJobs.starts==1&&!LabJobs.visual,"new summary starts requested mode once");
  LabConfig.values.putBoolean(LabSummaryWindow.SCREENSHOTS,true);LabJobs.changed();check(LabJobs.starts==1&&!LabJobs.visual,"next mode preference does not mutate running job");
  LabStore.saved.summary="done";LabJobs.running=false;LabJobs.state="已完成";LabJobs.changed();check(text("answer").getText().toString().equals("done"),"completion updates same reader");
  call(window(),"confirmRegenerate");check(LabJobs.starts==1,"regenerate requires confirmation");AlertDialog.last.confirm();
  check(LabJobs.starts==2&&LabJobs.visual&&LabJobs.regenerate,"confirmed regenerate captures current checkbox once");
  call(window(),"closeManually");check(LabJobs.running&&LabJobs.cancels==0&&LabJobs.listeners.isEmpty(),"close keeps active task and releases callbacks");
 }else if(scenario.equals("rejection")){
  LabStore.saved.summary="keep me";LabSummaryWindow.showForPlayback(a,LabStore.saved,false);LabJobs.reject=true;
  call(window(),"confirmRegenerate");AlertDialog.last.confirm();
  check(text("answer").getText().toString().equals("keep me"),"rejected regenerate preserves saved answer");
  check(text("status").getText().toString().contains("队列已满")&&button("retry").getVisibility()==View.VISIBLE,"in-memory queue failure is actionable even with no record.error");
  LabJobs.reject=false;button("retry").performClick();check(LabJobs.starts==2&&LabJobs.running&&LabJobs.regenerate,"retry submits explicit replacement request");
 }else if(scenario.equals("stale")){
  Lab.delayed=true;LabSummaryWindow.showForPlayback(a,new LabRecord(),true);check(Lab.consent!=null,"request waits for consent");
  LabPlayback.video="other";LabSummaryWindow.playbackChanged();Lab.consent.run();
  while(!Lab.tasks.isEmpty())Lab.tasks.remove().run();check(window()==null&&LabJobs.starts==0&&LabJobs.listeners.isEmpty(),"video change prevents consent and stale read from restoring window");
 }else if(scenario.equals("accountConfirm")){
  LabStore.saved.summary="saved";LabSummaryWindow.showForPlayback(a,LabStore.saved,false);call(window(),"confirmRegenerate");
  LabPlayback.owner="other";LabSummaryWindow.accountChanged();AlertDialog.last.confirm();
  check(LabJobs.starts==0&&window()==null,"account change invalidates open regenerate confirmation");
 }else if(scenario.equals("readRetry")){
  LabStore.saved.summary="cached";LabSummaryWindow.showForPlayback(a,LabStore.saved,false);Lab.accepting=false;LabJobs.changed();
  check(text("answer").getText().toString().equals("cached")&&button("retry").getVisibility()==View.VISIBLE,"read queue failure keeps answer with retry");
  Lab.accepting=true;button("retry").performClick();check(LabJobs.starts==0&&button("retry").getVisibility()==View.GONE,"read retry never submits a paid job");
  LabStore.saved=null;LabJobs.changed();check(window()==null&&LabJobs.listeners.isEmpty(),"deleted current record closes summary reader");
 }else if(scenario.equals("return")){
  LabSummaryWindow.showForPlayback(a,new LabRecord(),false);check(LabJobs.starts==1,"initial requested generation");
  LabSummaryWindow.rememberForReturn(a);LabSummaryWindow.dismiss(a);check(window()==null,"leaving activity removes reader");
  Watch.owner=new LabActivity();LabSummaryWindow.restoreAfterReturn(Watch.owner);check(window()==null,"settings activity does not restore owner window");
  Watch.owner=a;LabPlayback.showing=false;LabSummaryWindow.restoreAfterReturn(a);View.drainPosts();check(window()==null,"temporarily hidden decor defers restoration");
  LabPlayback.showing=true;Lab.accepting=false;LabSummaryWindow.playbackChanged();check(window()==null,"queue rejection defers restoration");
  Lab.accepting=true;LabSummaryWindow.playbackChanged();check(window()!=null&&LabJobs.starts==1,"visible callback retries restore without issuing another request");
  LabSummaryWindow.rememberForReturn(a);LabSummaryWindow.dismiss(a);LabPlayback.video="different";LabSummaryWindow.restoreAfterReturn(a);
  check(window()==null,"return after video change discards reader");
  LabPlayback.video="video";LabJobs.running=false;LabSummaryWindow.showForRecord(a,LabStore.saved);LabSummaryWindow.rememberForReturn(a);LabSummaryWindow.dismiss(a);
  LabStore.saved=null;LabSummaryWindow.restoreAfterReturn(a);check(window()==null&&field(LabSummaryWindow.class,"returning")==null,"deleted record is never restored from pending snapshot");check(LabJobs.starts==1,"all restore paths avoid automatic API requests");
 }else throw new AssertionError("unknown scenario");
 }
}'''


class LabSummaryWindowRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_cached_summary_requests_and_foreground_lifecycle(self):
        sources = dict(SUMMARY_DOUBLES)
        sources["mi/tiktokmi/LabSummaryWindow.java"] = (ROOT / "inject/java/mi/tiktokmi/LabSummaryWindow.java").read_text()
        sources["mi/tiktokmi/SummaryTest.java"] = HARNESS
        with tempfile.TemporaryDirectory(prefix="summary-runtime-", dir=ROOT / ".local") as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            for scenario in ("cache", "generation", "rejection", "stale", "accountConfirm", "readRetry", "return"):
                with self.subTest(scenario=scenario):
                    result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.SummaryTest", scenario], capture_output=True, text=True, timeout=10)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
