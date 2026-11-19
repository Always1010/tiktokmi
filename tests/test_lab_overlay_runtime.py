"""Run the real overlay against focused Android layout and touch doubles."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

DOUBLES = {
    "android/content/Context.java": """package android.content;
public class Context{
 public static final String WINDOW_SERVICE="window";
 public Context getApplicationContext(){return this;}
 public Object getSystemService(String name){return new android.view.WindowManager();}
 public <T>T getSystemService(Class<T> type){return type.cast(new android.view.WindowManager());}
 public java.util.concurrent.Executor getMainExecutor(){return Runnable::run;}
}
""",
    "android/app/Activity.java": """package android.app;
public class Activity extends android.content.Context{
 private final android.view.Window window=new android.view.Window(this);
 public android.view.Window getWindow(){return window;}
 public boolean isFinishing(){return false;}public boolean isDestroyed(){return false;}
}
""",
    "host/VideoActivity.java": "package host;public class VideoActivity extends android.app.Activity{}",
    "host/FavoritesActivity.java": "package host;public class FavoritesActivity extends android.app.Activity{}",
    "android/R.java": "package android;public class R{public static class style{public static final int Theme_Material_Light_Dialog_NoActionBar=1;}}",
    "android/os/Build.java": "package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}",
    "android/graphics/Rect.java": """package android.graphics;
public class Rect{public int left,top,right,bottom;public Rect(){}public Rect(int l,int t,int r,int b){set(l,t,r,b);}
 public void set(int l,int t,int r,int b){left=l;top=t;right=r;bottom=b;}
 public int width(){return right-left;}public int height(){return bottom-top;}public int centerX(){return (left+right)/2;}}
""",
    "android/graphics/RectF.java": """package android.graphics;
public class RectF{public float left,top,right,bottom;public RectF(float l,float t,float r,float b){left=l;top=t;right=r;bottom=b;}
 public float width(){return right-left;}public float height(){return bottom-top;}}
""",
    "android/graphics/drawable/GradientDrawable.java": "package android.graphics.drawable;public class GradientDrawable{public void setStroke(int width,int color){}}",
    "android/graphics/drawable/ColorDrawable.java": "package android.graphics.drawable;public class ColorDrawable{public ColorDrawable(int color){}}",
    "android/view/Gravity.java": "package android.view;public class Gravity{public static final int TOP=48,LEFT=3,RIGHT=5;}",
    "android/view/MotionEvent.java": """package android.view;
public class MotionEvent{public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3;
 final int action;final float x,y;public MotionEvent(int a,float x,float y){action=a;this.x=x;this.y=y;}
 public int getActionMasked(){return action;}public float getRawX(){return x;}public float getRawY(){return y;}}
""",
    "android/view/ViewConfiguration.java": "package android.view;public class ViewConfiguration{public static ViewConfiguration get(android.content.Context c){return new ViewConfiguration();}public int getScaledTouchSlop(){return 8;}}",
    "android/view/ViewTreeObserver.java": """package android.view;
public class ViewTreeObserver{
 public interface OnGlobalLayoutListener{void onGlobalLayout();}
 final java.util.List<OnGlobalLayoutListener> listeners=new java.util.ArrayList<>();
 public void addOnGlobalLayoutListener(OnGlobalLayoutListener listener){listeners.add(listener);}
 public boolean isAlive(){return true;}
 public void removeOnGlobalLayoutListener(OnGlobalLayoutListener listener){listeners.remove(listener);}
 public void dispatch(){for(OnGlobalLayoutListener listener:new java.util.ArrayList<>(listeners))listener.onGlobalLayout();}
}
""",
    "android/view/View.java": """package android.view;
import android.content.Context;import android.graphics.Rect;
public class View{
 public static final int VISIBLE=0,GONE=8,IMPORTANT_FOR_ACCESSIBILITY_NO=2,LAYOUT_DIRECTION_RTL=1;
 public ViewGroup parent;public int visibility=VISIBLE,left,top,width,height,direction;
 public float translationX,translationY;public int clicks;public ViewGroup.LayoutParams params;
 public Rect visibleFrame=new Rect(0,0,400,800);
 final ViewTreeObserver observer=new ViewTreeObserver();
 static final java.util.Queue<Runnable> posts=new java.util.ArrayDeque<>();
 final java.util.List<OnLayoutChangeListener> layouts=new java.util.ArrayList<>();
 OnTouchListener touch;OnClickListener click;
 public interface OnTouchListener{boolean onTouch(View v,MotionEvent event);}
 public interface OnClickListener{void onClick(View v);}
 public interface OnLayoutChangeListener{void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob);}
 public View(Context context){}public void setOnTouchListener(OnTouchListener listener){touch=listener;}
 public boolean dispatchTouchEvent(MotionEvent event){return touch!=null&&touch.onTouch(this,event);}
 public void setOnClickListener(OnClickListener listener){click=listener;}public void setClickable(boolean value){}
 public boolean performClick(){clicks++;if(click!=null)click.onClick(this);return true;}
 public void setVisibility(int value){visibility=value;}public int getVisibility(){return visibility;}
 public boolean isShown(){return visibility==VISIBLE&&(parent==null||parent.isShown());}
 public int getWidth(){return width;}public int getHeight(){return height;}
 public float getX(){return left+translationX;}public float getY(){return top+translationY;}
 public void setX(float x){translationX=x-left;}public void setY(float y){translationY=y-top;}
 public Object getParent(){return parent;}
 public void getLocationOnScreen(int[] out){out[0]=Math.round(getX());out[1]=Math.round(getY());if(parent!=null){int[] p=new int[2];parent.getLocationOnScreen(p);out[0]+=p[0];out[1]+=p[1];}}
 public void getWindowVisibleDisplayFrame(Rect out){Rect r=root().visibleFrame;out.set(r.left,r.top,r.right,r.bottom);}
 public View root(){return parent==null?this:parent.root();}
 public int getLayoutDirection(){return parent==null?direction:parent.getLayoutDirection();}
 public ViewTreeObserver getViewTreeObserver(){return observer;}
 public void addOnLayoutChangeListener(OnLayoutChangeListener listener){layouts.add(listener);}
 public boolean post(Runnable runnable){posts.add(runnable);return true;}
 public static void drainPosts(){for(Runnable runnable;(runnable=posts.poll())!=null;)runnable.run();}
 public void layout(int l,int t,int r,int b){int ol=left,ot=top,ow=width,oh=height;left=l;top=t;width=r-l;height=b-t;
  onLayout();if(ol!=l||ot!=t||ow!=width||oh!=height)for(OnLayoutChangeListener listener:layouts)listener.onLayoutChange(this,l,t,r,b,ol,ot,ol+ow,ot+oh);}
 protected void onLayout(){}public void globalLayout(){observer.dispatch();}
 public void setImportantForAccessibility(int value){}public void setBackground(Object value){}
 public void setElevation(float value){}public void setContentDescription(CharSequence value){}public void setTooltipText(CharSequence value){}
 public void setForceDarkAllowed(boolean value){}public void setPadding(int a,int b,int c,int d){}
 public void measure(int w,int h){}public int getMeasuredHeight(){return height;}
 public static class MeasureSpec{public static final int EXACTLY=1,UNSPECIFIED=0;public static int makeMeasureSpec(int size,int mode){return size;}}
}
""",
    "android/view/ViewGroup.java": """package android.view;
public class ViewGroup extends View{
 public final java.util.List<View> children=new java.util.ArrayList<>();
 public ViewGroup(android.content.Context c){super(c);}
 public void addView(View child,LayoutParams p){children.add(child);child.parent=this;child.params=p;}
 public void addView(View child){addView(child,new LayoutParams(-1,-1));}
 public void removeView(View child){children.remove(child);child.parent=null;}
 public void setClipChildren(boolean value){}public void setClipToOutline(boolean value){}
 public static class LayoutParams{public int width,height;public LayoutParams(int w,int h){width=w;height=h;}}
 @Override public void globalLayout(){super.globalLayout();for(View child:children)child.globalLayout();}
}
""",
    "android/widget/FrameLayout.java": """package android.widget;
import android.view.*;
public class FrameLayout extends ViewGroup{
 public FrameLayout(android.content.Context c){super(c);}
 public static class LayoutParams extends ViewGroup.LayoutParams{
  public int gravity=-1;public LayoutParams(int w,int h){super(w,h);}public LayoutParams(int w,int h,int g){super(w,h);gravity=g;}}
 @Override protected void onLayout(){for(View child:children){if(child.getVisibility()==GONE)continue;
  int w=child.params.width<0?width:child.params.width,h=child.params.height<0?height:child.params.height;
  int gravity=child.params instanceof LayoutParams?((LayoutParams)child.params).gravity:-1;
  // Android's default FrameLayout START gravity resolves to RIGHT in RTL.
  int x=gravity<0&&getLayoutDirection()==LAYOUT_DIRECTION_RTL?width-w:0;
  child.layout(x,0,x+w,h);}}
}
""",
    "android/widget/CheckBox.java": "package android.widget;public class CheckBox extends android.view.View{public CheckBox(android.content.Context c){super(c);}public interface Change{void changed(CheckBox b,boolean value);}public void setText(String s){}public void setChecked(boolean b){}public void setEnabled(boolean b){}public void setOnCheckedChangeListener(Change c){}}",
    "android/widget/ImageButton.java": "package android.widget;public class ImageButton extends android.view.View{public ImageButton(android.content.Context c){super(c);}}",
    "android/widget/ScrollView.java": "package android.widget;public class ScrollView extends FrameLayout{public ScrollView(android.content.Context c){super(c);}public void setFillViewport(boolean v){}public void setVerticalScrollBarEnabled(boolean v){}}",
    "android/view/WindowManager.java": """package android.view;
public class WindowManager{
 public static class LayoutParams{public static final int FLAG_NOT_FOCUSABLE=8,FLAG_DIM_BEHIND=2,FLAG_BLUR_BEHIND=4;public int flags,gravity,x,y;public void setBlurBehindRadius(int radius){}}
 public boolean isCrossWindowBlurEnabled(){return false;}
 public void addCrossWindowBlurEnabledListener(java.util.concurrent.Executor e,java.util.function.Consumer<Boolean> c){}
 public void removeCrossWindowBlurEnabledListener(java.util.function.Consumer<Boolean> c){}
}
""",
    "android/view/Window.java": """package android.view;
public class Window{public static final int FEATURE_NO_TITLE=1;
 final android.widget.FrameLayout decor;final WindowManager.LayoutParams params=new WindowManager.LayoutParams();
 public Window(android.content.Context c){decor=new android.widget.FrameLayout(c);}
 public View getDecorView(){return decor;}public WindowManager.LayoutParams getAttributes(){return params;}
 public void setAttributes(WindowManager.LayoutParams p){}public void setBackgroundDrawable(Object d){}
 public void addFlags(int flags){params.flags|=flags;}public void clearFlags(int flags){}public void setLayout(int w,int h){}public void setDimAmount(float value){}}
""",
    "android/app/Dialog.java": """package android.app;
public class Dialog{
 public interface OnDismissListener{void onDismiss(Dialog dialog);}final android.view.Window window;
 public Dialog(Activity a,int style){window=new android.view.Window(a);}public void requestWindowFeature(int feature){}
 public void setCanceledOnTouchOutside(boolean value){}public void setOnDismissListener(OnDismissListener listener){}
 public void setContentView(android.view.View view){}public android.view.Window getWindow(){return window;}
 public boolean showing;public boolean isShowing(){return showing;}public void show(){showing=true;}public void hide(){showing=false;}public void dismiss(){showing=false;}}
""",
    "mi/tiktokmi/LabConfig.java": """package mi.tiktokmi;
class LabConfig{
 static final Prefs values=new Prefs();static Prefs prefs(android.content.Context c){return values;}
 static boolean autoCaptions(android.content.Context c){return values.getBoolean("auto_captions",true);}
 static class Prefs{final java.util.Map<String,Object> data=new java.util.HashMap<>();
  boolean getBoolean(String key,boolean fallback){Object v=data.get(key);return v instanceof Boolean?(Boolean)v:fallback;}
  float getFloat(String key,float fallback){Object v=data.get(key);return v instanceof Float?(Float)v:fallback;}
  String getString(String key,String fallback){Object v=data.get(key);return v==null?fallback:(String)v;}
  Prefs putString(String key,String value){data.put(key,value);return this;}
  Prefs edit(){return this;}Prefs putFloat(String key,float value){data.put(key,value);return this;}
  Prefs putBoolean(String key,boolean value){data.put(key,value);return this;}void apply(){}}
}
""",
    "mi/tiktokmi/Lab.java": """package mi.tiktokmi;
class Lab{
 static boolean enabled(){return true;}static final Main MAIN=new Main();
 static class Main{boolean delayed;final java.util.Queue<Runnable> pending=new java.util.ArrayDeque<>();void post(Runnable r){if(delayed)pending.add(r);else r.run();}}
 static boolean accepting=true,delayed;static final java.util.Queue<Runnable> tasks=new java.util.ArrayDeque<>();
 static void io(Runnable r){enqueue(r);}static boolean enqueue(Runnable r){if(!accepting)return false;if(delayed)tasks.add(r);else r.run();return true;}
 static boolean failCurrent,delayCurrent;static final java.util.Queue<Runnable> reads=new java.util.ArrayDeque<>();
 static void current(android.app.Activity a,java.util.function.Consumer<LabRecord> action){current(a,action,()->{});}
 static void current(android.app.Activity a,java.util.function.Consumer<LabRecord> action,Runnable failed){LabRecord snapshot=new LabRecord();Runnable done=()->{if(failCurrent)failed.run();else action.accept(snapshot);};if(delayCurrent)reads.add(done);else done.run();}
 static String opened="";static boolean canOpen=true;static boolean tryOpen(android.app.Activity a,String screen,LabRecord record){if(canOpen)opened=screen;return canOpen;}
 static void open(android.app.Activity a,String screen,LabRecord record){tryOpen(a,screen,record);}
 static Runnable consent,finish;interface Guard{boolean active();}static Guard active;
 static void confirmAi(android.app.Activity a,LabRecord r,Runnable action,Guard guard,Runnable before,Runnable done){active=guard;consent=action;finish=done;before.run();}
 static void resolve(boolean yes){if(yes&&active.active())consent.run();finish.run();}
}
""",
    "mi/tiktokmi/LabPanels.java": "package mi.tiktokmi;class LabPanels{static boolean showing;static boolean shown(android.app.Activity a){return showing;}static void changed(android.app.Activity a){}}",
    "mi/tiktokmi/LabActivity.java": "package mi.tiktokmi;class LabActivity extends android.app.Activity{}",
    "mi/tiktokmi/LabUi.java": """package mi.tiktokmi;
class LabUi{static final int DARK=0,INK=0xFF111111;static int dp(android.content.Context c,float n){return Math.round(n);}
 static android.widget.ImageButton icon(android.content.Context c,String glyph,String label,Runnable action){android.widget.ImageButton b=new android.widget.ImageButton(c);b.setOnClickListener(v->action.run());return b;}
 static android.graphics.drawable.GradientDrawable background(android.content.Context c,int color,float radius){return new android.graphics.drawable.GradientDrawable();}
 static int notices;static String message="";static void notice(android.app.Activity a,String text){notices++;message=text;}}
""",
    "mi/tiktokmi/LabPlayback.java": """package mi.tiktokmi;
class LabPlayback{static boolean showing;static boolean visible(android.app.Activity a){return showing;}
 static String owner="account",selected="video";static boolean hasMetadata;
 static String id(){return selected;}static String scope(){return owner;}static LabRecord snapshot(){return hasMetadata?new LabRecord():null;}
 static long position(){return 0;}static long duration(){return 0;}static boolean playing(){return false;}}
""",
    "mi/tiktokmi/LabSubtitleWindow.java": '''package mi.tiktokmi;class LabSubtitleWindow{
 static boolean failRender;boolean visible;final Runnable close;
 LabSubtitleWindow(android.app.Activity a,android.widget.FrameLayout host,Runnable close){this.close=close;}
 void hide(){visible=false;}void restore(){}boolean isVisible(){return visible;}
 void render(LabRecord r,long p,long d,boolean playing){visible=true;if(failRender)throw new IllegalStateException("injected view failure");}
 void displayFailed(RuntimeException failure){hide();}
}''',
    "mi/tiktokmi/LabRecord.java": 'package mi.tiktokmi;class LabRecord{static boolean captions;String scope=LabPlayback.owner,id=LabPlayback.id(),summary="",visualSummary="";boolean favorite;long durationMs;String key(){return scope+":"+id;}boolean hasSubtitles(){return captions;}boolean bilingualComplete(){return captions;}}',
    "mi/tiktokmi/LabJobs.java": 'package mi.tiktokmi;class LabJobs{static class Task{boolean busy;}static java.util.List<Task> tasks(String scope){return java.util.Collections.emptyList();}static String activity(String scope){return "处理中 0 · 等待中 0";}static boolean canSummarize(LabRecord r){return !working||generations>0;}static void addListener(Runnable r){}static void removeListener(Runnable r){}static boolean anyBusy(String scope){return false;}static boolean working;static int downloads,generations;static boolean busy(LabRecord r){return working;}static String kind(LabRecord r){return generations>0?"subtitles":"download";}static String status(LabRecord r){return working?"等待处理":"任务队列已满，请稍后重试";}static void download(android.app.Activity a,LabRecord r){downloads++;working=true;}static void cancel(LabRecord r){}static void generate(android.app.Activity a,LabRecord r){generations++;working=true;}}',
    "mi/tiktokmi/LabStore.java": '''package mi.tiktokmi;class LabStore{
 static long coverRevision(){return 0;}static boolean saved;static boolean offline(android.content.Context c,LabRecord r){return saved;}
 static int reads,updates,refreshes;static boolean favorite,failWrite;
 static LabRecord get(android.content.Context c,String scope,String id){reads++;LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.favorite=favorite;return r;}
 static LabRecord remember(android.content.Context c,LabRecord r,long revision){refreshes++;r.favorite=favorite;return r;}
 static LabRecord updateIfPresent(android.content.Context c,String scope,String id,java.util.function.Consumer<LabRecord> action){if(failWrite)throw new RuntimeException();updates++;LabRecord record=new LabRecord();record.favorite=favorite;action.accept(record);favorite=record.favorite;return record;}
}''',
    "mi/tiktokmi/LabBubbleView.java": "package mi.tiktokmi;class LabBubbleView extends android.widget.ImageButton{LabBubbleView(android.content.Context c,Runnable action){super(c);setOnClickListener(v->action.run());}void appearance(int size,int opacity){}void tasks(int count){}void working(boolean working){}void stop(){}}",
    "mi/tiktokmi/LabBubbleAppearance.java": "package mi.tiktokmi;class LabBubbleAppearance{static int size(android.content.Context c){return 36;}static int opacity(android.content.Context c){return 75;}static int touchSize(android.content.Context c){return 48;}}",
    "mi/tiktokmi/LabSummaryWindow.java": 'package mi.tiktokmi;class LabSummaryWindow{static final String SCREENSHOTS="summary_include_screenshots";static void dismiss(android.app.Activity a){}static void accountChanged(){}static void playbackChanged(){}static boolean canOpen=true;static boolean tryShowForPlayback(android.app.Activity a,LabRecord r,boolean visual){return canOpen;}}',
    "mi/tiktokmi/LabMenuAppearance.java": "package mi.tiktokmi;class LabMenuAppearance{int inkColor(){return LabUi.INK;}int cornerRadiusDp=24,blurStrength;float scale(){return 1;}int blurRadiusDp(){return 0;}int effectiveDimPercent(boolean blur){return 0;}static LabMenuAppearance read(android.content.Context c){return new LabMenuAppearance();}}",
    "mi/tiktokmi/LabMenuView.java": "package mi.tiktokmi;class LabMenuView{static String[] shown;static Runnable[] taps;static int[] tint;static boolean[] enabled;static int creations;static android.view.View create(android.content.Context c,LabMenuAppearance a,String[] icons,String[] labels,Runnable[] actions,android.widget.CheckBox footer,int[] colors){creations++;shown=labels;taps=actions;tint=colors;return new android.view.View(c);}static void update(android.view.View grid,String[] icons,String[] labels,int[] colors,boolean[] available){shown=labels;tint=colors;enabled=available;}static int preferredWidth(android.content.Context c,LabMenuAppearance a){return 252;}}",
}

HARNESS = r'''package mi.tiktokmi;
import android.app.Activity;import android.view.*;import android.widget.*;
public class Test{
 static Activity activity;static FrameLayout decor,host;static ImageButton ball;
 static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
 static void near(float actual,float expected,String message){check(Float.isFinite(actual)&&Math.abs(actual-expected)<.01f,message+": "+actual+" != "+expected);}
 static Object field(Object object,String name)throws Exception{java.lang.reflect.Field f=(object instanceof Class?(Class<?>)object:object.getClass()).getDeclaredField(name);f.setAccessible(true);return f.get(object instanceof Class?null:object);}
 static void create(boolean favorites,boolean hidden,boolean rtl)throws Exception{
  activity=favorites?new host.FavoritesActivity():new host.VideoActivity();decor=(FrameLayout)activity.getWindow().getDecorView();
  decor.direction=rtl?View.LAYOUT_DIRECTION_RTL:0;decor.visibleFrame.set(30,50,390,790);
  // Favorites has a shorter host below its toolbar; normal video fills the window.
  decor.layout(favorites?15:0,favorites?80:0,favorites?395:400,favorites?780:800);
  LabPlayback.showing=!hidden;LabOverlay.attach(activity);
  Object overlay=field(LabOverlay.class,"current");host=(FrameLayout)field(overlay,"host");ball=(ImageButton)field(overlay,"bubble");
  pass();
 }
 static void pass(){decor.layout(decor.left,decor.top,decor.left+decor.width,decor.top+decor.height);decor.globalLayout();View.drainPosts();}
 static void show(){LabPlayback.showing=true;LabOverlay.playbackChanged();pass();}
 static float[] bounds(){int[] origin=new int[2];host.getLocationOnScreen(origin);android.graphics.Rect r=decor.visibleFrame;
  float l=Math.max(0,r.left-origin[0]),t=Math.max(0,r.top-origin[1]);
  return new float[]{l,t,Math.max(l,Math.min(host.width,r.right-origin[0])-ball.width),Math.max(t,Math.min(host.height,r.bottom-origin[1])-ball.height)};}
 static void inside(String message){float[] b=bounds();check(ball.width==48&&ball.height==48,"visible ball must be measured");check(Float.isFinite(ball.getX())&&Float.isFinite(ball.getY())&&ball.getX()>=b[0]-.01&&ball.getY()>=b[1]-.01&&ball.getX()<=b[2]+.01&&ball.getY()<=b[3]+.01,message+": "+ball.getX()+","+ball.getY());}
 static void event(int action,float x,float y){check(ball.dispatchTouchEvent(new MotionEvent(action,x,y)),"touch consumed");}
 static void drag(float x,float y,int terminal){float ox=ball.getX(),oy=ball.getY();event(MotionEvent.ACTION_DOWN,100,200);event(MotionEvent.ACTION_MOVE,100+x-ox,200+y-oy);
  float movedX=ball.getX(),movedY=ball.getY();pass();near(ball.getX(),movedX,"layout during drag keeps x");near(ball.getY(),movedY,"layout during drag keeps y");
  event(terminal,100+x-ox,200+y-oy);}
 static void recreate(boolean favorites,boolean rtl)throws Exception{LabOverlay.detach(null);create(favorites,false,rtl);}
 static void seed(float x,float y,boolean normalized){LabConfig.values.putFloat("bubble_x",x).putFloat("bubble_y",y).putBoolean("bubble_position_v2",normalized);}
 public static void main(String[] args)throws Exception{
  String scenario=args[0];
  if(scenario.equals("offline")){
   create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   java.lang.reflect.Method toggle=LabOverlay.class.getDeclaredMethod("toggleMenu");toggle.setAccessible(true);
   LabMenuItems.save(activity,java.util.Arrays.asList(LabMenuItems.Tool.DOWNLOAD));
   toggle.invoke(overlay);Object original=field(overlay,"menu");
   check(LabMenuView.shown[0].equals("离线保存"),"unsaved video offers a download");
   LabMenuView.taps[0].run();check(LabJobs.downloads==1&&LabJobs.working,"unsaved video queues once");
   check(field(overlay,"menu")==original&&LabMenuView.shown[0].equals("离线保存中")&&!LabMenuView.enabled[0],"background save keeps the same menu and shows busy state");
   LabMenuView.taps[0].run();
   check(LabJobs.downloads==1&&LabUi.message.equals("此视频正在处理，请稍后重试"),"repeated tap does not claim to queue another download");
   LabStore.saved=true;LabJobs.working=false;Lab.opened="";
   LabMenuView.taps[0].run();
   check(LabJobs.downloads==1&&Lab.opened.equals("offline")&&field(overlay,"menu")==null,"completed file opens offline library without another job");
   toggle.invoke(overlay);check(LabMenuView.shown[0].equals("查看离线视频"),"completed file has an explicit navigation label");
   Lab.canOpen=false;original=field(overlay,"menu");LabMenuView.taps[0].run();
   check(field(overlay,"menu")==original,"failed offline navigation retains menu");Lab.canOpen=true;
   LabStore.saved=false;LabMenuView.taps[0].run();
   check(LabJobs.downloads==2&&field(overlay,"menu")==original,"removed file starts saving in place despite a stale saved label");
   LabJobs.working=false;Lab.accepting=false;LabMenuView.taps[0].run();
   check(field(overlay,"menu")==original&&field(overlay,"downloadRequest")==null,"queue rejection leaves menu retryable");Lab.accepting=true;
  }else if(scenario.equals("menuActions")){
   LabRecord.captions=true;create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   java.lang.reflect.Method toggle=LabOverlay.class.getDeclaredMethod("toggleMenu");toggle.setAccessible(true);
   LabMenuItems.save(activity,java.util.Arrays.asList(LabMenuItems.Tool.FAVORITE,LabMenuItems.Tool.CAPTIONS,LabMenuItems.Tool.LIBRARY,LabMenuItems.Tool.SUMMARY));
   toggle.invoke(overlay);Object original=field(overlay,"menu"),grid=field(overlay,"menuGrid"),option=field(overlay,"screenshotOption");int creates=LabMenuView.creations;
   Lab.delayed=true;LabMenuView.taps[0].run();LabMenuView.taps[0].run();
   check(Lab.tasks.size()==1&&!LabMenuView.enabled[0]&&LabMenuView.enabled[2],"pending favorite blocks duplicate writes only");
   Lab.tasks.remove().run();Lab.delayed=false;
   check(LabStore.updates==1&&LabMenuView.shown[0].equals("取消收藏")&&LabMenuView.tint[0]!=LabUi.INK,"favorite updates label and color");
   check(field(overlay,"menu")==original&&field(overlay,"menuGrid")==grid&&field(overlay,"screenshotOption")==option&&LabMenuView.creations==creates,"state updates preserve dialog, views and options");
   LabMenuView.taps[0].run();check(!LabStore.favorite&&LabMenuView.shown[0].equals("加入收藏")&&LabMenuView.tint[0]==LabUi.INK,"unfavorite updates in place");
   LabStore.failWrite=true;LabMenuView.taps[0].run();check(!LabStore.favorite&&field(overlay,"menu")==original&&LabMenuView.enabled[0],"failed write retains state and allows retry");LabStore.failWrite=false;
   LabSubtitleWindow window=(LabSubtitleWindow)field(overlay,"subtitles");boolean before=window.isVisible();
   LabMenuView.taps[1].run();check(window.isVisible()!=before&&field(overlay,"menu")==original,"caption toggle keeps menu open");
   LabMenuView.taps[1].run();check(window.isVisible()==before&&field(overlay,"menu")==original,"caption toggle works both ways");
   Lab.canOpen=false;LabMenuView.taps[2].run();check(field(overlay,"menu")==original,"failed page navigation retains menu");
   LabSummaryWindow.canOpen=false;LabMenuView.taps[3].run();check(field(overlay,"menu")==original,"failed summary handoff retains menu");
   Lab.failCurrent=true;LabMenuView.taps[0].run();check(field(overlay,"favoriteRequest")==null&&LabMenuView.enabled[0],"failed metadata read releases pending state");Lab.failCurrent=false;
   Lab.delayCurrent=true;LabSummaryWindow.canOpen=true;LabMenuView.taps[3].run();LabOverlay.back(activity);toggle.invoke(overlay);Object reopened=field(overlay,"menu");Lab.reads.remove().run();
   check(field(overlay,"menu")==reopened&&field(overlay,"summaryRequest")==null,"late summary read cannot close a new menu session");
   Lab.delayCurrent=false;Lab.canOpen=true;LabMenuView.taps[2].run();check(field(overlay,"menu")==null&&Lab.opened.equals("library"),"successful navigation closes menu");
  }else if(scenario.equals("consentMenu")){
   create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   java.lang.reflect.Method toggle=LabOverlay.class.getDeclaredMethod("toggleMenu");toggle.setAccessible(true);
   LabMenuItems.save(activity,java.util.Arrays.asList(LabMenuItems.Tool.CAPTIONS));toggle.invoke(overlay);
   android.app.Dialog original=(android.app.Dialog)field(overlay,"menu");Object grid=field(overlay,"menuGrid");
   LabMenuView.taps[0].run();check(!original.isShowing()&&(Boolean)field(overlay,"menuSuspended"),"confirmation temporarily hides menu window");
   Lab.resolve(false);check(original.isShowing()&&field(overlay,"menu")==original&&field(overlay,"menuGrid")==grid&&LabJobs.generations==0,"cancel restores original menu without generation");
   LabMenuView.taps[0].run();Lab.resolve(true);check(original.isShowing()&&LabJobs.generations==1&&LabMenuView.shown[0].equals("字幕生成中")&&!LabMenuView.enabled[0],"accept restores menu with running state");
   LabJobs.working=false;LabMenuView.taps[0].run();LabOverlay.back(activity);Lab.resolve(true);
   check(field(overlay,"menu")==null&&LabJobs.generations==1,"closed menu cannot be restored or start a late generation");
   toggle.invoke(overlay);LabMenuView.taps[0].run();LabPlayback.selected="next";show();Lab.resolve(true);
   check(field(overlay,"menu")==null&&LabJobs.generations==1,"video change invalidates pending consent");
  }else if(scenario.equals("tools")){
   create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   java.lang.reflect.Method toggle=LabOverlay.class.getDeclaredMethod("toggleMenu");toggle.setAccessible(true);
   LabMenuItems.save(activity,java.util.Arrays.asList(LabMenuItems.Tool.API,LabMenuItems.Tool.LIBRARY,LabMenuItems.Tool.SUMMARY));
   toggle.invoke(overlay);
   check(java.util.Arrays.equals(LabMenuView.shown,new String[]{"API 管理","我的资料库","AI 总结","任务 · 处理中 0 · 等待中 0","编辑菜单"}),"configured menu order retains task and edit entries");
   check(LabMenuView.tint.length==LabMenuView.shown.length,"dynamic colors match the reordered tools");
   LabMenuView.taps[1].run();check(Lab.opened.equals("library"),"single library tool opens the unified library");
   toggle.invoke(overlay);LabMenuView.taps[0].run();check(Lab.opened.equals("api"),"reordered API tool retains its action");
   LabMenuItems.save(activity,new java.util.ArrayList<>());toggle.invoke(overlay);
   check(LabMenuView.shown.length==2&&LabMenuView.shown[0].startsWith("任务 · ")&&LabMenuView.shown[1].equals("编辑菜单"),"empty tool list still offers tasks and editing");
   LabMenuView.taps[0].run();check(Lab.opened.equals("tasks"),"task list remains reachable with an empty custom menu");
   toggle.invoke(overlay);LabMenuView.taps[1].run();check(Lab.opened.equals("menu_tools"),"empty menu can be edited");
  }else if(scenario.equals("panels")){
   LabRecord.captions=true;create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   LabSubtitleWindow window=(LabSubtitleWindow)field(overlay,"subtitles");
   java.lang.reflect.Method toggle=LabOverlay.class.getDeclaredMethod("toggleMenu");toggle.setAccessible(true);toggle.invoke(overlay);
   android.app.Dialog menu=(android.app.Dialog)field(overlay,"menu");
   check((menu.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)!=0,"menu leaves native video window focused");
   View shield=(View)field(overlay,"menuShield");check(shield!=null&&shield.getParent()==host,"outside menu taps are owned by a shield rather than the video");
   shield.performClick();check(field(overlay,"menu")==null&&field(overlay,"menuShield")==null&&shield.getParent()==null,"outside tap closes menu and removes shield");
   LabPanels.showing=true;LabOverlay.panelsChanged(activity);check(ball.getVisibility()==View.GONE&&!window.isVisible(),"tool page hides bubble and floating captions");
   check(LabConfig.values.getBoolean("auto_captions",true),"tool page does not change saved caption preference");
   LabPanels.showing=false;LabOverlay.panelsChanged(activity);check(ball.getVisibility()==View.VISIBLE&&window.isVisible(),"closing tool restores original floating views");
  }else if(scenario.equals("captions")){
   LabRecord.captions=true;create(false,false,false);
   Object overlay=field(LabOverlay.class,"current");
   LabSubtitleWindow window=(LabSubtitleWindow)field(overlay,"subtitles");
   check(window.isVisible(),"saved captions initially use the existing enabled default");
   window.hide();window.close.run();
   check(!LabConfig.values.getBoolean("auto_captions",true),"window close saves the display preference");
   LabPlayback.selected="next";show();
   check(!window.isVisible(),"next video's saved captions stay hidden");
   LabPlayback.selected="video";show();check(!window.isVisible(),"swiping back keeps captions hidden");
   recreate(false,false);overlay=field(LabOverlay.class,"current");window=(LabSubtitleWindow)field(overlay,"subtitles");
   check(!window.isVisible(),"activity recreation keeps captions hidden");
   java.lang.reflect.Method captions=LabOverlay.class.getDeclaredMethod("captions");captions.setAccessible(true);captions.invoke(overlay);
   check(window.isVisible()&&LabConfig.values.getBoolean("auto_captions",false),"menu show displays captions and saves enabled preference");
   LabPlayback.selected="next";show();check(window.isVisible(),"next video's captions stay shown");
   LabPlayback.selected="video";show();check(window.isVisible(),"swiping back keeps captions shown");
   recreate(false,false);overlay=field(LabOverlay.class,"current");window=(LabSubtitleWindow)field(overlay,"subtitles");
   check(window.isVisible(),"activity recreation keeps captions shown");
   captions.invoke(overlay);check(!window.isVisible()&&!LabConfig.values.getBoolean("auto_captions",true),"menu hide persists the disabled preference");
   LabPlayback.selected="next";show();check(!window.isVisible(),"menu hide also survives a video change");
   LabConfig.values.putBoolean("auto_captions",true);show();check(window.isVisible(),"settings immediately controls caption visibility");
   LabPlayback.showing=false;LabOverlay.playbackChanged();check(!window.isVisible(),"leaving playback temporarily hides captions");
   show();check(window.isVisible(),"temporary playback hide does not change the saved preference");
  }else if(scenario.equals("accountActions")){
   create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   java.lang.reflect.Method favorite=LabOverlay.class.getDeclaredMethod("favorite");favorite.setAccessible(true);
   Lab.delayed=true;favorite.invoke(overlay);check(Lab.tasks.size()==1,"favorite write waits in the I/O queue");
   LabPlayback.owner="other";Lab.tasks.remove().run();
   check(LabStore.updates==0&&LabUi.notices==0,"account switch invalidates a queued favorite write and its feedback");
   LabPlayback.owner="account";Lab.delayed=false;favorite.invoke(overlay);
   check(LabStore.updates==1&&LabUi.notices==1,"current account can update favorites");
   Lab.accepting=false;favorite.invoke(overlay);
   check(LabStore.updates==1&&LabUi.notices==2,"rejected favorite reports a retry without writing");
  }else if(scenario.equals("queue")){
   Lab.accepting=false;create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   check(!(Boolean)field(overlay,"loading"),"rejected reads release the in-flight flag");
   check(field(overlay,"record")==null&&LabStore.reads==0,"full queue does not run a read");
   Lab.accepting=true;LabOverlay.playbackChanged();
   check(field(overlay,"record")!=null&&LabStore.reads==1,"next playback observation retries the rejected read");
   LabOverlay.playbackChanged();check(LabStore.reads==1,"successful read clears the pending retry");
  }else if(scenario.equals("savedVideo")){
   LabPlayback.hasMetadata=true;LabStore.favorite=true;Lab.MAIN.delayed=true;
   create(true,false,false);Object overlay=field(LabOverlay.class,"current");
   LabSubtitleWindow window=(LabSubtitleWindow)field(overlay,"subtitles");
   Lab.MAIN.pending.remove().run();
   check(((LabRecord)field(overlay,"record")).favorite&&!window.isVisible(),"a saved favorite without captions keeps playback visible");
   check(LabStore.reads==1&&LabStore.refreshes==0,"passive playback reads the saved record without rewriting it");
   LabRecord.captions=true;LabPlayback.selected="next";show();
   LabPlayback.selected="newer";show();
   Lab.MAIN.pending.remove().run();
   check(field(overlay,"record")==null&&!window.isVisible(),"a late result cannot bind captions to a different video");
   Lab.MAIN.pending.remove().run();
   check(window.isVisible()&&((LabRecord)field(overlay,"record")).id.equals("newer"),"the newest saved video's captions load after a fast swipe");
  }else if(scenario.equals("failedCaptionRestore")){
   LabRecord.captions=true;Lab.MAIN.delayed=true;LabSubtitleWindow.failRender=true;
   create(false,false,false);Object overlay=field(LabOverlay.class,"current");
   LabSubtitleWindow window=(LabSubtitleWindow)field(overlay,"subtitles");
   Lab.MAIN.pending.remove().run();
   check(field(LabOverlay.class,"current")==overlay&&!window.isVisible(),"a saved caption view error leaves the player and bubble attached");
   LabSubtitleWindow.failRender=false;LabPlayback.selected="next";show();Lab.MAIN.pending.remove().run();
   check(window.isVisible()&&LabConfig.autoCaptions(activity),"a failure on one video preserves automatic captions for the next video");
  }else if(scenario.equals("hidden")){
   // Placement while GONE must not use a zero-sized child and remain offscreen
   // after the host has already completed its only size-changing layout.
   for(boolean favorites:new boolean[]{false,true}){seed(1,1,false);create(favorites,true,false);check(ball.width==0,"GONE child starts unmeasured");show();inside("first visible layout keeps the complete bubble onscreen");LabOverlay.detach(null);}
  }else if(scenario.equals("edges")){
   for(boolean favorites:new boolean[]{false,true}){create(favorites,false,false);inside("initial placement");
    float[][] positions={{-10000,200},{10000,200},{150,-10000},{150,10000},{170,320}};
    for(int i=0;i<positions.length;i++){float[] b=bounds();drag(positions[i][0],positions[i][1],MotionEvent.ACTION_UP);
     float x=Math.max(b[0],Math.min(b[2],positions[i][0])),y=Math.max(b[1],Math.min(b[3],positions[i][1]));
     near(ball.getX(),x,"drag reaches requested horizontal position");near(ball.getY(),y,"drag reaches requested vertical position");
     pass();near(ball.getX(),x,"release preserves x");near(ball.getY(),y,"release preserves y");
     check(LabConfig.values.getBoolean("bubble_position_v2",false),"drag writes normalized position version");
     recreate(favorites,false);near(ball.getX(),x,"recreate preserves x");near(ball.getY(),y,"recreate preserves y");inside("restored bubble");}
    LabOverlay.detach(null);LabConfig.values.data.clear();}
  }else if(scenario.equals("resize")){
   create(true,false,false);float[] b=bounds();float fx=.37f,fy=.63f;drag(b[0]+fx*(b[2]-b[0]),b[1]+fy*(b[3]-b[1]),MotionEvent.ACTION_UP);
   decor.visibleFrame.set(65,120,355,690);pass();b=bounds();near(ball.getX(),b[0]+fx*(b[2]-b[0]),"insets alone update x");near(ball.getY(),b[1]+fy*(b[3]-b[1]),"insets alone update y");
   decor.width=300;decor.height=500;decor.visibleFrame.set(25,100,310,570);pass();b=bounds();inside("resized host");near(ball.getX(),b[0]+fx*(b[2]-b[0]),"resize retains horizontal fraction");near(ball.getY(),b[1]+fy*(b[3]-b[1]),"resize retains vertical fraction");
  }else if(scenario.equals("rtl")){
   seed(.5f,.5f,true);create(false,true,true);show();float[] b=bounds();near(ball.getX(),b[0]+.5f*(b[2]-b[0]),"RTL hidden-first anchor");
   check((((FrameLayout.LayoutParams)ball.params).gravity&7)==Gravity.LEFT,"bubble uses physical left gravity in RTL");
   drag(160,240,MotionEvent.ACTION_UP);recreate(false,true);near(ball.getX(),160,"RTL recreation");inside("RTL geometry");
  }else if(scenario.equals("malformed")){
   for(boolean normalized:new boolean[]{false,true})for(float bad:new float[]{Float.NaN,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY}){
    seed(bad,bad,normalized);create(false,false,false);inside("malformed preferences fall back safely");LabOverlay.detach(null);}
   seed(-20,20,true);create(true,false,false);inside("finite out-of-range preferences clamp");
  }else if(scenario.equals("cancel")){
   create(true,false,false);drag(-10000,10000,MotionEvent.ACTION_CANCEL);float[] b=bounds();near(ball.getX(),b[0],"cancel retains clamped left");near(ball.getY(),b[3],"cancel retains clamped bottom");check(ball.clicks==0,"cancel never clicks");
   pass();near(ball.getX(),b[0],"global layout after cancel keeps x");near(ball.getY(),b[3],"global layout after cancel keeps y");recreate(true,false);near(ball.getX(),b[0],"cancel persists x");near(ball.getY(),b[3],"cancel persists y");inside("cancel geometry");
   event(MotionEvent.ACTION_DOWN,10,20);event(MotionEvent.ACTION_CANCEL,10,20);check(ball.clicks==0,"stationary cancel never clicks");
   event(MotionEvent.ACTION_DOWN,10,20);event(MotionEvent.ACTION_UP,10,20);check(ball.clicks==1,"stationary release still clicks");
  }else if(scenario.equals("legacy")){
   seed(.6f,.7f,false);create(true,false,false);float[] b=bounds();near(ball.getX(),Math.max(b[0],b[2]*.6f),"legacy x remains compatible");near(ball.getY(),Math.max(b[1],b[3]*.7f),"legacy y remains compatible");
  }else throw new AssertionError("unknown scenario");
 }
}'''


class LabOverlayRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_visible_layout_drag_and_position_restore(self):
        sources = dict(DOUBLES)
        sources["mi/tiktokmi/LabMenuItems.java"] = (ROOT / "inject/java/mi/tiktokmi/LabMenuItems.java").read_text()
        sources["mi/tiktokmi/LabCaptionState.java"] = (ROOT / "inject/java/mi/tiktokmi/LabCaptionState.java").read_text()
        sources["mi/tiktokmi/LabOverlay.java"] = (ROOT / "inject/java/mi/tiktokmi/LabOverlay.java").read_text()
        sources["mi/tiktokmi/Test.java"] = HARNESS
        # Build artifacts and diagnostic paths stay in the repository's local area.
        local = ROOT / ".local"
        local.mkdir(exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="overlay-runtime-", dir=local) as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            compiled = subprocess.run(
                ["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources],
                capture_output=True, text=True, timeout=30,
            )
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            for scenario in ("hidden", "edges", "resize", "rtl", "malformed", "cancel", "legacy", "queue", "accountActions", "captions", "panels", "tools", "offline", "menuActions", "consentMenu", "savedVideo", "failedCaptionRestore"):
                with self.subTest(scenario=scenario):
                    result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", scenario], capture_output=True, text=True, timeout=10)
                    self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
