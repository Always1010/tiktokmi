"""Exercise summary cache, request, and foreground ownership boundaries on the JVM."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_overlay_runtime import DOUBLES, ROOT
from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT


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
public class TextView extends android.view.View{public CharSequence text="";public boolean selectable;public int textColor=0xff111111;public int getCurrentTextColor(){return textColor;}public int paddingL,paddingR,paddingT,paddingB,scrollX,scrollY;public android.text.method.ArrowKeyMovementMethod movement;final android.content.Context context;
 public TextView(android.content.Context c){super(c);context=c;}public android.content.Context getContext(){return context;}
 public void setText(CharSequence s){text=s;}public CharSequence getText(){return text;}public void setTextSize(float v){}public void setTextIsSelectable(boolean b){selectable=b;}
 public void setMovementMethod(android.text.method.ArrowKeyMovementMethod m){movement=m;}public android.text.Layout getLayout(){return new android.text.Layout(text.toString());}
 public int getTotalPaddingLeft(){return paddingL;}public int getTotalPaddingRight(){return paddingR;}public int getTotalPaddingTop(){return paddingT;}public int getTotalPaddingBottom(){return paddingB;}public int getScrollX(){return scrollX;}public int getScrollY(){return scrollY;}}'''
SUMMARY_DOUBLES["android/text/Spannable.java"] = '''package android.text;
public interface Spannable extends CharSequence{int SPAN_EXCLUSIVE_EXCLUSIVE=33;void setSpan(Object span,int start,int end,int flags);<T>T[] getSpans(int start,int end,Class<T> type);int getSpanStart(Object span);int getSpanEnd(Object span);}'''
SUMMARY_DOUBLES["android/text/SpannableString.java"] = '''package android.text;
public class SpannableString implements Spannable{final String text;final java.util.List<Object> spans=new java.util.ArrayList<>();final java.util.List<Integer> starts=new java.util.ArrayList<>(),ends=new java.util.ArrayList<>();
 public SpannableString(String s){text=s;}public int length(){return text.length();}public char charAt(int i){return text.charAt(i);}public CharSequence subSequence(int a,int b){return text.substring(a,b);}public String toString(){return text;}
 public void setSpan(Object s,int a,int b,int flags){spans.add(s);starts.add(a);ends.add(b);}public int getSpanStart(Object s){return starts.get(spans.indexOf(s));}public int getSpanEnd(Object s){return ends.get(spans.indexOf(s));}
 public <T>T[] getSpans(int a,int b,Class<T> type){java.util.List<T> found=new java.util.ArrayList<>();for(int i=0;i<spans.size();i++)if(type.isInstance(spans.get(i))&&starts.get(i)<=b&&ends.get(i)>=a)found.add(type.cast(spans.get(i)));return found.toArray((T[])java.lang.reflect.Array.newInstance(type,found.size()));}}'''
SUMMARY_DOUBLES["android/text/style/ClickableSpan.java"] = 'package android.text.style;public abstract class ClickableSpan{public abstract void onClick(android.view.View view);public void updateDrawState(android.text.TextPaint paint){}}'
SUMMARY_DOUBLES["android/text/TextPaint.java"] = 'package android.text;public class TextPaint{public int color;public boolean underline=true;public void setColor(int c){color=c;}public void setUnderlineText(boolean v){underline=v;}}'
SUMMARY_DOUBLES["android/text/Layout.java"] = '''package android.text;public class Layout{final String text;public Layout(String t){text=t;}public int getHeight(){return 1;}public int getLineForVertical(int y){return 0;}public float getLineLeft(int line){return 0;}public float getLineRight(int line){return text.length();}public int getOffsetForHorizontal(int line,float x){return (int)x;}}'''
SUMMARY_DOUBLES["android/text/method/ArrowKeyMovementMethod.java"] = '''package android.text.method;public class ArrowKeyMovementMethod{public static int fallbacks;public boolean onTouchEvent(android.widget.TextView view,android.text.Spannable text,android.view.MotionEvent e){fallbacks++;return false;}}'''
SUMMARY_DOUBLES["android/view/MotionEvent.java"] = SUMMARY_DOUBLES["android/view/MotionEvent.java"].replace(
    'final int action;', 'public long time;final int action;').replace(
    'public int getActionMasked()', 'public float getX(){return x;}public float getY(){return y;}public long getEventTime(){return time;}public int getActionMasked()')
SUMMARY_DOUBLES["android/view/ViewConfiguration.java"] = SUMMARY_DOUBLES["android/view/ViewConfiguration.java"].replace(
    'public int getScaledTouchSlop()', 'public static int getLongPressTimeout(){return 500;}public int getScaledTouchSlop()')
SUMMARY_DOUBLES["android/widget/LinearLayout.java"] = '''package android.widget;
public class LinearLayout extends FrameLayout{public LinearLayout(android.content.Context c){super(c);}public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public LayoutParams(int w,int h){super(w,h);}public LayoutParams(int w,int h,float weight){super(w,h);}}}'''
SUMMARY_DOUBLES["android/app/AlertDialog.java"] = '''package android.app;
public class AlertDialog{public static AlertDialog last;public interface Click{void clicked(AlertDialog d,int which);}Click action;
 public void show(){last=this;}public void dismiss(){}public void confirm(){if(action!=null)action.clicked(this,1);}
 public static class Builder{Click action;public Builder setMessage(String s){return this;}public Builder setNegativeButton(String s,Click c){return this;}public Builder setPositiveButton(String s,Click c){action=c;return this;}public AlertDialog create(){AlertDialog d=new AlertDialog();d.action=action;return d;}}}'''
SUMMARY_DOUBLES["mi/tiktokmi/LabRecord.java"] = '''package mi.tiktokmi;
class LabRecord{String scope="account",id="video",summary="",visualSummary="",error="",sentenceSourceHash="";long durationMs;java.util.List<LabCue> cues=new java.util.ArrayList<>(),sentenceCues=new java.util.ArrayList<>();
 String key(){return scope+":"+id;}LabRecord copy(){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.summary=summary;r.visualSummary=visualSummary;r.error=error;r.durationMs=durationMs;r.sentenceSourceHash=sentenceSourceHash;for(LabCue c:cues)r.cues.add(c==null?null:c.copy());for(LabCue c:sentenceCues)r.sentenceCues.add(c.copy());return r;}}'''
if "String getString(" not in SUMMARY_DOUBLES["mi/tiktokmi/LabConfig.java"]:
    SUMMARY_DOUBLES["mi/tiktokmi/LabConfig.java"] = SUMMARY_DOUBLES["mi/tiktokmi/LabConfig.java"].replace(
        'boolean getBoolean(', 'String getString(String key,String fallback){Object v=data.get(key);return v instanceof String?(String)v:fallback;}boolean getBoolean(')
SUMMARY_DOUBLES["mi/tiktokmi/LabPanels.java"] = "package mi.tiktokmi;class LabPanels{static String place=\"\";static String location(android.app.Activity a){return place;}static boolean shown(android.app.Activity a){return false;}static void changed(android.app.Activity a){}static boolean seekSummary(android.app.Activity a,String scope,String id,long p){if(!(a instanceof LabActivity))return false;((LabActivity)a).seekSummary(scope,id,p);return true;}}"
SUMMARY_DOUBLES["mi/tiktokmi/LabActivity.java"] = '''package mi.tiktokmi;class LabActivity extends android.app.Activity{int seeks;String scope,id;long position;void seekSummary(String s,String i,long p){seeks++;scope=s;id=i;position=p;}}'''
SUMMARY_DOUBLES["mi/tiktokmi/LabUi.java"] = '''package mi.tiktokmi;
class LabUi{static int INK=0,MUTED=1,PINK=2;static int dp(android.content.Context c,float n){return Math.round(n);}static int paper(android.content.Context c){return 0;}
 static android.widget.LinearLayout column(android.content.Context c){return new android.widget.LinearLayout(c);}static android.widget.LinearLayout row(android.content.Context c){return column(c);}
 static android.widget.TextView text(android.content.Context c,String value,float size,int ink){android.widget.TextView t=new android.widget.TextView(c);t.setText(value);return t;}
 static android.widget.ImageButton icon(android.content.Context c,String glyph,String label,Runnable action){android.widget.ImageButton b=new android.widget.ImageButton(c);b.setOnClickListener(v->action.run());return b;}
 static Object background(android.content.Context c,int color,float r){return null;}static android.view.View line(android.content.Context c){return new android.view.View(c);}
 static String lastNotice="";static android.app.AlertDialog.Builder dialog(android.app.Activity a,String title){return new android.app.AlertDialog.Builder();}static void notice(android.content.Context c,String text){lastNotice=text;}}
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
SUMMARY_DOUBLES["mi/tiktokmi/LabPlayback.java"] = 'package mi.tiktokmi;class LabPlayback{static String owner="account",video="video";static int seeks;static long position;static boolean seekable=true;static String scope(){return owner;}static String id(){return video;}static boolean showing=true;static boolean visible(android.app.Activity a){return showing;}static boolean seek(String id,long ms){seeks++;position=ms;return seekable;}}'
SUMMARY_DOUBLES["org/json/JSONArray.java"] = JSON_ARRAY
SUMMARY_DOUBLES["org/json/JSONObject.java"] = JSON_OBJECT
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
 static android.text.style.ClickableSpan[] links(TextView v){android.text.Spannable s=(android.text.Spannable)v.getText();return s.getSpans(0,s.length(),android.text.style.ClickableSpan.class);}
 static LabRecord timed(){LabRecord r=new LabRecord();r.durationMs=10000;r.summary="[00:01] 原样文字\n\n00:05 另一段";r.cues.add(new LabCue(1,1100,2000,"First.","一。"));r.cues.add(new LabCue(2,5700,6900,"Next.","二。"));return r;}
 static void touch(TextView v,int action,float x,long time){touch(v,action,x,0,time);}
 static void touch(TextView v,int action,float x,float y,long time){MotionEvent event=new MotionEvent(action,x,y);event.time=time;v.movement.onTouchEvent(v,(android.text.Spannable)v.getText(),event);}
 public static void main(String[] args)throws Exception{setup();String scenario=args[0];
 if(scenario.equals("cache")){
  for(boolean visual:new boolean[]{false,true}){LabRecord r=new LabRecord();if(visual)r.visualSummary="saved visual";else r.summary="saved words";LabStore.saved=r;
   LabSummaryWindow.showForPlayback(a,r,!visual);check(LabJobs.starts==0,"saved other-mode summary never starts API job");
   check(text("answer").getText().toString().equals(visual?r.visualSummary:r.summary),"saved result immediately visible");
   button("copy").performClick();check(android.content.ClipboardManager.copied.equals(text("answer").getText().toString()),"clipboard only gets actual saved summary");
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
 }else if(scenario.equals("panelReturn")){
  LabStore.saved.summary="saved";LabPanels.place="library";LabSummaryWindow.showForRecord(a,LabStore.saved);
  LabSummaryWindow.rememberForReturn(a);LabSummaryWindow.dismiss(a);LabPanels.place="api";
  LabSummaryWindow.restoreAfterReturn(a);check(window()==null,"record summary waits until its library page returns");
  LabPanels.place="library";LabSummaryWindow.restoreAfterReturn(a);check(window()!=null,"returning from inline API editor restores the library summary");
  LabSummaryWindow.rememberForReturn(a);LabSummaryWindow.dismiss(a);LabPanels.place="";LabSummaryWindow.restoreAfterReturn(a);check(window()==null,"leaving the library cannot restore its record summary over an unrelated video");
 }else if(scenario.equals("timeLinks")){
  LabRecord r=timed();r.durationMs=3670000;r.cues.add(new LabCue(3,3665500,3666000,"Hour.","时。"));
  r.cues.add(new LabCue(4,r.durationMs,r.durationMs+1000,"Past end.","结束。"));r.cues.add(null);r.cues.add(new LabCue(5,-1,2000,"Invalid.",""));
  String value="  [00:01] 原样\n\n00:05 原样 **保留** 61:05 / 01:01:05\n00:60 01:60:00 -00:01 00:01.5 1:00:01:02 x00:01 00:01x 00:02 61:10";
  TextView v=new TextView(a);java.util.List<Long> jumped=new java.util.ArrayList<>();LabSummaryText.bind(v,r,value,jumped::add);
  check(v.getText().toString().equals(value)&&v.selectable,"binding retains every character and native selection");
  android.text.style.ClickableSpan[] spans=links(v);check(spans.length==4,"only valid, evidenced, in-range timestamps link: "+spans.length);
  android.text.TextPaint paint=new android.text.TextPaint();for(int color:new int[]{0xff111111,0xfff5f6f7}){v.textColor=color;spans[0].updateDrawState(paint);check(paint.color==color&&paint.underline,"time links inherit readable text and remain recognizable by underlines");}
  for(android.text.style.ClickableSpan span:spans)span.onClick(v);
  check(jumped.equals(java.util.Arrays.asList(1100L,5700L,3665500L,3665500L)),"timestamps calibrate to subtitle starts rather than rounded seconds");
  r=new LabRecord();r.cues.add(new LabCue(1,100,10100,"One. Two.","一。二。"));LabCue estimated=LabSubtitleReading.display(r,true).get(1);
  String stamp=String.format(java.util.Locale.ROOT,"%02d:%02d",estimated.startMs/60000,estimated.startMs/1000%60);jumped.clear();
  LabSummaryText.bind(v,r,stamp,jumped::add);check(links(v).length==1,"sentence estimated starts are evidence even when video duration is unknown");links(v)[0].onClick(v);
  check(jumped.equals(java.util.Arrays.asList(estimated.startMs)),"estimated sentence time keeps its calibrated millisecond boundary");
  r.cues.clear();LabSummaryText.bind(v,r,stamp,jumped::add);check(links(v).length==0,"no subtitle evidence means no invented link");
  r=timed();r.durationMs=5700;LabSummaryText.bind(v,r,"00:05",jumped::add);check(links(v).length==0,"a cue at the exact video end cannot seek");
  LabSummaryText.bind(v,null,value,null);check(v.getText().toString().equals(value)&&links(v).length==0,"plain content remains selectable without seek host");
 }else if(scenario.equals("timeTouch")){
  LabRecord r=timed();TextView v=new TextView(a);v.layout(0,0,40,20);int[] jumped={0};LabSummaryText.bind(v,r,"[00:01] words",ms->jumped[0]++);
  touch(v,MotionEvent.ACTION_DOWN,2,0);touch(v,MotionEvent.ACTION_UP,2,100);check(jumped[0]==1,"short stationary time tap seeks");
  touch(v,MotionEvent.ACTION_DOWN,2,1000);touch(v,MotionEvent.ACTION_UP,2,1700);check(jumped[0]==1,"long press selects without seeking");
  touch(v,MotionEvent.ACTION_DOWN,2,2000);touch(v,MotionEvent.ACTION_MOVE,20,2050);touch(v,MotionEvent.ACTION_UP,2,2100);check(jumped[0]==1,"selection drag does not seek even after returning to link");
  touch(v,MotionEvent.ACTION_DOWN,2,3000);touch(v,MotionEvent.ACTION_CANCEL,2,3010);touch(v,MotionEvent.ACTION_UP,2,3020);check(jumped[0]==1,"cancelled touch never seeks");
  int delegated=android.text.method.ArrowKeyMovementMethod.fallbacks;touch(v,MotionEvent.ACTION_DOWN,10,4000);touch(v,MotionEvent.ACTION_UP,10,4100);
  check(jumped[0]==1&&android.text.method.ArrowKeyMovementMethod.fallbacks==delegated+2,"body touches retain native text movement");
  v.paddingL=4;v.paddingR=4;v.paddingT=2;v.paddingB=2;v.scrollX=3;
  touch(v,MotionEvent.ACTION_DOWN,3,2,5000);touch(v,MotionEvent.ACTION_UP,3,2,5100);check(jumped[0]==1,"left padding cannot hit horizontally scrolled link text");
  v.scrollY=1;touch(v,MotionEvent.ACTION_DOWN,5,1,6000);touch(v,MotionEvent.ACTION_UP,5,1,6100);check(jumped[0]==1,"top padding cannot hit vertically scrolled link text");
  v.scrollY=0;touch(v,MotionEvent.ACTION_DOWN,5,2,7000);touch(v,MotionEvent.ACTION_UP,5,2,7100);check(jumped[0]==2,"visible content still seeks after padding and scroll offsets");
  v.layout(0,0,8,5);v.paddingR=2;v.scrollX=-1;touch(v,MotionEvent.ACTION_DOWN,6,2,8000);touch(v,MotionEvent.ACTION_UP,6,2,8100);check(jumped[0]==2,"right padding does not activate clipped link content");
  v.scrollX=3;v.scrollY=-1;touch(v,MotionEvent.ACTION_DOWN,5,3,9000);touch(v,MotionEvent.ACTION_UP,5,3,9100);check(jumped[0]==2,"bottom padding does not activate clipped link content");
 }else if(scenario.equals("timeOwner")){
  LabRecord r=timed();LabStore.saved=r;LabSummaryWindow.showForPlayback(a,r,false);TextView answer=text("answer");
  android.text.style.ClickableSpan link=links(answer)[0];link.onClick(answer);check(LabPlayback.seeks==1&&LabPlayback.position==1100,"foreground same video seeks directly");
  CharSequence shown=answer.getText();LabJobs.changed();check(answer.getText()==shown,"status refresh preserves selection and existing time spans");
  LabPlayback.seekable=false;link.onClick(answer);check(LabUi.lastNotice.contains("无法跳转"),"unavailable native player explains failure");
  LabPlayback.video="other";link.onClick(answer);check(LabPlayback.seeks==2&&LabUi.lastNotice.contains("切换"),"late link cannot seek another selected video");
  LabSummaryWindow.dismiss(a);LabSummaryWindow.showForRecord(a,r);link=links(text("answer"))[0];LabUi.lastNotice="";link.onClick(text("answer"));
  check(LabPlayback.seeks==2&&LabUi.lastNotice.contains("这条视频"),"saved summary for another video gives a concrete next action");
  LabPlayback.owner="other";link.onClick(text("answer"));check(LabPlayback.seeks==2&&LabUi.lastNotice.contains("切换"),"account mismatch blocks stale links");
 }else if(scenario.equals("recordLinks")){
  LabActivity detail=new LabActivity();a=detail;Watch.owner=a;((FrameLayout)a.getWindow().getDecorView()).layout(0,0,400,800);LabPlayback.video="other";
  LabRecord r=timed();LabStore.saved=r;LabSummaryWindow.showForRecord(a,r);links(text("answer"))[1].onClick(text("answer"));
  check(detail.seeks==1&&detail.scope.equals("account")&&detail.id.equals("video")&&detail.position==5700,"detail host receives bound account, video and time for offline validation");
  check(LabPlayback.seeks==0,"detail host owns playback dispatch even when online selection is another video");
  TextView savedAnswer=text("answer");android.text.style.ClickableSpan stale=links(savedAnswer)[0];LabSummaryWindow.dismiss(a);stale.onClick(savedAnswer);
  check(detail.seeks==1,"closed record window invalidates retained links");
 }else throw new AssertionError("unknown scenario");
 }
}'''


class LabSummaryWindowRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_cached_summary_requests_and_foreground_lifecycle(self):
        sources = dict(SUMMARY_DOUBLES)
        for name in ("LabSummaryWindow", "LabSummaryText", "LabSubtitleReading", "LabCue"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        sources["mi/tiktokmi/SummaryTest.java"] = HARNESS
        with tempfile.TemporaryDirectory(prefix="summary-runtime-") as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            for scenario in ("cache", "generation", "rejection", "stale", "accountConfirm", "readRetry", "return", "panelReturn", "timeLinks", "timeTouch", "timeOwner", "recordLinks"):
                with self.subTest(scenario=scenario):
                    result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.SummaryTest", scenario], capture_output=True, text=True, timeout=10)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
