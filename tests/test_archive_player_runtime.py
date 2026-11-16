"""Drive the actual native player bridge with a deterministic clock and recycled controllers."""
import pathlib,shutil,subprocess,tempfile,unittest
import test_account_appearance_runtime as base
ROOT=pathlib.Path(__file__).resolve().parents[1]
class ArchivePlayerTest(unittest.TestCase):
 @unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
 def test_account_resume_seek_and_cancellation(self):
  sources={k:base.STUBS[k] for k in ['android/content/Context.java','android/content/SharedPreferences.java']}
  sources['android/content/SharedPreferences.java']=sources['android/content/SharedPreferences.java'].replace('boolean contains(String k);','float getFloat(String k,float d);boolean contains(String k);')
  sources['android/content/Context.java']=sources['android/content/Context.java'].replace('public boolean contains(String k){','public float getFloat(String k,float d){return values.containsKey(k)?((Number)values.get(k)).floatValue():d;}public boolean contains(String k){')
  sources.update({
 'android/os/Looper.java':'package android.os;public class Looper{static final Looper MAIN=new Looper();public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return MAIN;}}',
 'mi/tiktokmi/SponsorBlock.java':'package mi.tiktokmi;class SponsorBlock{static void playing(String aid){}}',
 'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now;public static long uptimeMillis(){return now;}}',
 'android/os/Handler.java':'package android.os;public class Handler{public static java.util.List<Runnable> queue=new java.util.ArrayList<>();public Handler(Looper l){}public void post(Runnable r){r.run();}public void postDelayed(Runnable r,long d){queue.add(r);}public void removeCallbacks(Runnable r){queue.remove(r);}public static void tick(long now){SystemClock.now=now;java.util.List<Runnable> old=new java.util.ArrayList<>(queue);queue.clear();for(Runnable r:old)r.run();}}',
 'android/text/InputType.java':'package android.text;public class InputType{public static int TYPE_CLASS_NUMBER=2,TYPE_NUMBER_FLAG_DECIMAL=8192;}',
 'android/widget/EditText.java':'package android.widget;public class EditText{String text="";public void setText(String s){text=s;}public CharSequence getText(){return text;}public void setInputType(int i){}}',
 'mi/tiktokmi/Margy.java':'package mi.tiktokmi;class Margy{static android.content.Context c=new android.content.Context();static android.content.Context context(){return c;}}',
 'mi/tiktokmi/AccountAppearance.java':'package mi.tiktokmi;class AccountAppearance{static String account="111";static android.content.SharedPreferences prefs(android.content.Context c){return c.getSharedPreferences(account,0);}}',
 'mi/tiktokmi/Diary.java':'package mi.tiktokmi;class Diary{static void note(String s){}}',
 'mi/tiktokmi/Screen.java':'package mi.tiktokmi;class Screen{static int errors;static void say(String s){errors++;}}',
 'mi/tiktokmi/Text.java':'package mi.tiktokmi;class Text{static String SPEED_RANGE="",PLAYER_NOT_READY="",CUSTOM_SPEED="",PLAYER_SPEED="",APPLY="",CLOSE="",SEEK_SECONDS_UNIT=" s";}',
 'mi/tiktokmi/Skin.java':'package mi.tiktokmi;class Skin{static Skin remembered(android.content.Context c){return new Skin();}}',
 'mi/tiktokmi/ModDialog.java':'package mi.tiktokmi;class ModDialog{interface Choice{void on(Object d,int i);}static class Builder{Builder(android.content.Context c){}Builder setItems(String[] s,Choice ch){return this;}void show(){}}}',
 'mi/tiktokmi/Panel.java':'package mi.tiktokmi;class Panel{static Panel with(android.content.Context c,Skin s,String t){return new Panel();}android.widget.EditText field(String s){return new android.widget.EditText();}Panel primaryKeepOpen(String s,Runnable r){return this;}Panel quiet(String s,Runnable r){return this;}void show(){}void close(){}}'
  })
  sources.update(SEEK_DOUBLES)
  for name in ['NativeRead','PlayerTools','DoubleTapSeek']:sources['mi/tiktokmi/'+name+'.java']=(ROOT/'inject/java/mi/tiktokmi'/(name+'.java')).read_text(encoding='utf-8')
  hook=(ROOT/'inject/java/mi/tiktokmi/ChatFolders.java').read_text(encoding='utf-8')
  start=hook.index('    private static void watchTouches(');end=hook.index('    private static boolean inside(',start)
  sources['mi/tiktokmi/TouchHook.java']='package mi.tiktokmi;import android.app.Activity;import android.view.Window;import android.view.MotionEvent;import java.lang.reflect.*;class TouchHook{'+hook[start:end].replace('private static void watchTouches','static void watchTouches')+'static void touched(Activity a,MotionEvent e){} }'
  sources['mi/tiktokmi/Test.java']=HARNESS
  with tempfile.TemporaryDirectory() as folder:
   root=pathlib.Path(folder)
   __import__("android_doubles").with_mod(sources)
   for name,source in sources.items():p=root/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(source,encoding='utf-8')
   result=subprocess.run(['javac','-encoding','UTF-8','-source','8','-target','8','-d',str(root)]+[str(p) for p in root.rglob('*.java')],capture_output=True,text=True);self.assertEqual(0,result.returncode,result.stderr)
   result=subprocess.run(['java','-cp',str(root),'mi.tiktokmi.Test'],capture_output=True,text=True);self.assertEqual(0,result.returncode,result.stderr)
 def test_double_tap_hook_is_scoped_and_idempotent(self):
  from tiktokmi import dexpatch
  with tempfile.TemporaryDirectory() as folder:
   root=pathlib.Path(folder)
   path=root/(dexpatch.DOUBLE_TAP_CLASS[1:-1]+'.smali');path.parent.mkdir(parents=True)
   original='.class public final '+dexpatch.DOUBLE_TAP_CLASS+'\n.super Ljava/lang/Object;\n.method public final handleDoubleClick(Landroid/view/MotionEvent;)V\n    .registers 20\n    const/4 v0, 0x0\n    return-void\n.end method\n'
   path.write_text(original)
   other=root/'Other.smali';other.write_text(original.replace(dexpatch.DOUBLE_TAP_CLASS,'Lexample/Other;'))
   expected={dexpatch.DOUBLE_TAP_LABEL:1}
   self.assertEqual(expected,dexpatch.rewrite_double_tap_seek(str(root)))
   patched=path.read_text()
   self.assertIn('invoke-static/range {p0 .. p1}, '+dexpatch.DOUBLE_TAP_TARGET,patched)
   self.assertLess(patched.index(dexpatch.DOUBLE_TAP_TARGET),patched.index('const/4 v0, 0x0'))
   self.assertEqual(expected,dexpatch.rewrite_double_tap_seek(str(root)))
   self.assertEqual(patched,path.read_text());self.assertNotIn(dexpatch.DOUBLE_TAP_TARGET,other.read_text())
   self.assertIn(dexpatch.DOUBLE_TAP_TARGET,dexpatch.rewrite_targets())
   path.write_text(original.replace('handleDoubleClick','unknown'))
   with self.assertRaises(RuntimeError):dexpatch.rewrite_double_tap_seek(str(root))

HARNESS=r'''package mi.tiktokmi;import java.util.*;
public class Test{static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
public static class Post{String aid;Post(String s){aid=s;}public String getAid(){return aid;}}
public static class Manager{boolean failSeek;String source="";float speed=1;int speedWrites;public String LJLIIIL(){return source;}long position=45000,duration=60000;List<Float> seeks=new ArrayList<>();public void LJJIJL(float v){speed=v;speedWrites++;}public long getDuration(){return duration;}public long getCurrentPosition(){return position;}public void seek(float progress){if(failSeek)throw new IllegalStateException("unavailable");seeks.add(progress);}}
public static class Controller{Post post;Manager manager=new Manager();Controller(String s){post=new Post(s);manager.source=s;}public Post LLJJJIL(){return post;}public Manager getPlayerManager(){return manager;}}
public static void main(String[] args){Controller a=new Controller("111");PlayerTools.resumed(a,"different");check(a.manager.speedWrites==0,"recycled stale resume ignored");PlayerTools.resumed(a,"111");check(a.manager.speed==1,"default native speed");PlayerTools.setSpeed(1.5f);check(a.manager.speed==1&&PlayerTools.speed()==1.5f,"hold setting leaves normal playback intact");PlayerTools.applyHoldRate();check(a.manager.speed==1.5f,"hold uses configured speed");a.manager.speed=2;PlayerTools.resumed(a,"111");check(a.manager.speed==2,"same-video resume preserves edge lock");Controller b=new Controller("222");PlayerTools.resumed(b,"222");check(b.manager.speed==1,"new video stays at native speed");
PlayerTools.seek(false,false);check(Math.abs(b.manager.seeks.get(0)-58.33333)<.001,"back ten seconds");PlayerTools.seek(true,false);check(Math.abs(b.manager.seeks.get(1)-91.66667)<.001,"forward ten seconds");b.manager.seeks.clear();PlayerTools.seek(false,true);check(b.manager.seeks.get(0)==75,"reverse starts at current time without jump");for(int i=1;i<=72;i++)android.os.Handler.tick(i*140);float previous=75;for(float value:b.manager.seeks){check(value<=previous&&previous-value<.25f,"monotonic bounded reverse steps");previous=value;}check(Math.abs(previous-58.33333)<.001&&android.os.Handler.queue.isEmpty(),"reverse stops exactly at target");
PlayerTools.seek(false,true);int count=b.manager.seeks.size();PlayerTools.cancelSmooth();android.os.Handler.tick(12000);check(b.manager.seeks.size()==count,"screen pause cancels seeks");PlayerTools.seek(false,true);Controller c=new Controller("333");PlayerTools.resumed(c,"333");count=b.manager.seeks.size();android.os.Handler.tick(14000);check(b.manager.seeks.size()==count,"new post cancels old player task");
AccountAppearance.account="second";PlayerTools.accountChanged();check(PlayerTools.speed()==2,"second account hold default");int errors=Screen.errors;PlayerTools.seek(true,false);check(Screen.errors==errors+1,"account switch cannot seek previous owner player");PlayerTools.resumed(c,"333");check(c.manager.speed==1,"second account new player reset");AccountAppearance.account="111";PlayerTools.accountChanged();check(PlayerTools.speed()==1.5f,"first account retains speed");doubleTap();
}
static boolean tap(Component c,float x,float y){return DoubleTapSeek.onDoubleTap(c,new android.view.MotionEvent(x,y));}
static void doubleTap(){
 int dialogs=Screen.errors;
 Controller owner=new Controller("seek");PlayerTools.resumed(owner,"seek");
 android.view.View root=new android.view.View(),surface=new android.view.View();surface.root=root;
 Watch.owner=new android.app.Activity(root);Component c=new Component(owner.post,surface);
 check(!DoubleTapSeek.enabled()&&DoubleTapSeek.seconds()==5,"gesture defaults off with a five second step");
 check(!tap(c,50,300)&&owner.manager.seeks.isEmpty(),"off keeps native double tap");DoubleTapSeek.setEnabled(true);
 check(!tap(c,210,300)&&owner.manager.seeks.isEmpty(),"middle keeps native like");
 check(tap(c,50,300)&&Math.abs(owner.manager.seeks.get(0)-66.66667)<.001,"left seeks back five seconds");
 check(tap(c,350,300)&&Math.abs(owner.manager.seeks.get(1)-83.33333)<.001,"right seeks forward five seconds");
 DoubleTapSeek.setSeconds(17);check(DoubleTapSeek.seconds()==17,"custom step persists");
 owner.manager.position=1000;check(tap(c,50,300)&&owner.manager.seeks.get(2)==0,"rewind clamps at start");
 owner.manager.position=59000;check(tap(c,350,300)&&owner.manager.seeks.get(3)<100&&owner.manager.seeks.get(3)>99,"forward clamps before end");
 int count=owner.manager.seeks.size();
 check(!tap(c,5,300)&&!tap(c,390,300)&&!tap(c,50,70)&&!tap(c,50,800),"outside rendered video ignored with screen offsets");
 surface.shown=false;check(!tap(c,50,300),"hidden video ignored");surface.shown=true;
 surface.attached=false;check(!tap(c,50,300),"detached video ignored");surface.attached=true;
 surface.visible=false;check(!tap(c,50,300),"clipped video ignored");surface.visible=true;
 Watch.owner=new android.app.Activity(new android.view.View());check(!tap(c,50,300),"other activity cannot seek underlying player");Watch.owner=new android.app.Activity(root);
 owner.manager.source="other";check(!tap(c,50,300),"native manager source must match");owner.manager.source="seek";
 c.holder.post=new Post("other");check(!tap(c,50,300),"stale holder cannot seek another post");c.holder.post=owner.post;
 SponsorBlock.photo=true;check(!tap(c,50,300),"photo double tap unchanged");SponsorBlock.photo=false;
 owner.manager.duration=0;check(!tap(c,50,300),"unknown duration cannot seek");owner.manager.duration=60000;
 owner.manager.position=-1;check(!tap(c,50,300),"unknown position cannot seek");owner.manager.position=45000;
 check(owner.manager.seeks.size()==count,"all rejected taps leave the player untouched");
 for(int value:new int[]{0,61,-1}){try{DoubleTapSeek.setSeconds(value);throw new AssertionError("bad step accepted");}catch(IllegalArgumentException expected){}}
 AccountAppearance.prefs(Margy.context()).edit().putInt("player_double_tap_seconds",1000).apply();check(DoubleTapSeek.seconds()==5,"invalid stored step falls back to five");
 PlayerTools.seek(false,true);check(!android.os.Handler.queue.isEmpty(),"smooth seek active");check(tap(c,50,300)&&android.os.Handler.queue.isEmpty(),"double tap cancels old smooth seek");
 count=owner.manager.seeks.size();owner.manager.failSeek=true;check(tap(c,50,300)&&owner.manager.seeks.size()==count,"failed seek is consumed instead of becoming a like");owner.manager.failSeek=false;
 DoubleTapSeek.setEnabled(false);check(!tap(c,50,300),"disable applies immediately");DoubleTapSeek.setEnabled(true);
 check(Screen.errors==dialogs,"seeking and seek failure never open a confirmation dialog");
 continuous(owner,c,surface,root);
 PlayerTools.accountChanged();check(!tap(c,50,300),"cleared player cannot receive late double tap");
}
static long clock=20000;
static android.view.MotionEvent motion(int action,float x,float y,long elapsed){clock+=elapsed;android.os.SystemClock.now=clock;return new android.view.MotionEvent(action,x,y,clock);}
static boolean touch(android.view.Window.Callback callback,int action,float x,float y,long elapsed){return callback.dispatchTouchEvent(motion(action,x,y,elapsed));}
static void click(android.view.Window.Callback callback,float x){touch(callback,0,x,300,80);touch(callback,1,x,300,40);}
static void continuous(Controller owner,Component c,android.view.View surface,android.view.View root){
 NativeTouches nativeTouch=new NativeTouches();android.view.Window window=Watch.owner.getWindow();window.setCallback(nativeTouch);TouchHook.watchTouches(Watch.owner);android.view.Window.Callback callback=window.getCallback();
 DoubleTapSeek.setSeconds(5);owner.manager.position=10000;owner.manager.seeks.clear();android.os.SystemClock.now=clock;
 check(tap(c,350,300),"double tap starts continuation");
 click(callback,350);click(callback,350);click(callback,350);
 float[] expected={25,33.33333f,41.66667f,50};check(owner.manager.seeks.size()==4,"double tap plus three individual taps seeks four times");
 for(int i=0;i<4;i++)check(Math.abs(owner.manager.seeks.get(i)-expected[i])<.001,"rapid taps accumulate despite stale native position");
 check(nativeTouch.ups==0&&nativeTouch.downs==3&&nativeTouch.cancels==6,"continued taps cancel native click without losing down stream");
 int dialogs=Screen.errors,count=owner.manager.seeks.size(),ups=nativeTouch.ups;
 touch(callback,0,350,300,1001);touch(callback,1,350,300,30);check(owner.manager.seeks.size()==count&&nativeTouch.ups==ups+1,"timeout restores ordinary single tap");
 // A tap that starts before expiry still completes even if its up crosses the deadline.
 tap(c,350,300);count=owner.manager.seeks.size();touch(callback,0,350,300,900);touch(callback,1,350,300,200);
 check(owner.manager.seeks.size()==count+1,"a continuation started before expiry is accepted on release");
 tap(c,350,300);count=owner.manager.seeks.size();ups=nativeTouch.ups;owner.manager.failSeek=true;click(callback,350);owner.manager.failSeek=false;
 check(owner.manager.seeks.size()==count&&nativeTouch.ups==ups,"failed continued seek cannot become a native click");
 // Start again from the actual position, then rewind on individual taps.
 owner.manager.position=20000;check(tap(c,50,300),"rewind starts");click(callback,50);click(callback,50);click(callback,50);click(callback,50);
 check(owner.manager.seeks.get(owner.manager.seeks.size()-1)==0,"continuous rewind clamps at start");
 owner.manager.position=55000;check(tap(c,350,300),"forward near end starts");click(callback,350);click(callback,350);
 check(owner.manager.seeks.get(owner.manager.seeks.size()-1)<100,"continuous forward clamps before end");
 // Centre and opposite-side taps end the continuation instead of becoming seeks.
 owner.manager.position=20000;tap(c,350,300);count=owner.manager.seeks.size();ups=nativeTouch.ups;click(callback,210);
 check(owner.manager.seeks.size()==count&&nativeTouch.ups==ups+1,"centre restores original single tap");
 tap(c,350,300);count=owner.manager.seeks.size();click(callback,50);check(owner.manager.seeks.size()==count,"opposite side requires its own double tap");
 tap(c,350,300);count=owner.manager.seeks.size();ups=nativeTouch.ups;
 touch(callback,0,350,300,80);touch(callback,2,350,350,20);touch(callback,1,350,400,20);
 check(owner.manager.seeks.size()==count&&nativeTouch.ups==ups+1,"swipe keeps its original stream");
 tap(c,350,300);count=owner.manager.seeks.size();ups=nativeTouch.ups;
 touch(callback,0,350,300,80);touch(callback,1,350,300,600);
 check(owner.manager.seeks.size()==count&&nativeTouch.ups==ups+1,"hold keeps its original up");
 tap(c,350,300);count=owner.manager.seeks.size();click(callback,350);count=owner.manager.seeks.size();callback.onWindowFocusChanged(false);click(callback,350);
 check(owner.manager.seeks.size()==count,"losing window focus cancels continuation");
 tap(c,350,300);count=owner.manager.seeks.size();DoubleTapSeek.setEnabled(false);click(callback,350);check(owner.manager.seeks.size()==count,"disabling clears active sequence");DoubleTapSeek.setEnabled(true);
 tap(c,350,300);count=owner.manager.seeks.size();DoubleTapSeek.setSeconds(7);click(callback,350);check(owner.manager.seeks.size()==count,"changing step ends the previous sequence");DoubleTapSeek.setSeconds(5);
 tap(c,350,300);count=owner.manager.seeks.size();touch(callback,0,350,300,80);owner.manager.source="replaced";touch(callback,1,350,300,30);
 check(owner.manager.seeks.size()==count,"video switch between down and up cannot seek");owner.manager.source="seek";
 tap(c,350,300);count=owner.manager.seeks.size();LabPanels.open=true;click(callback,350);check(owner.manager.seeks.size()==count,"inline panels block continuation");LabPanels.open=false;
 tap(c,350,300);count=owner.manager.seeks.size();touch(callback,0,350,300,80);touch(callback,5,350,300,20);touch(callback,1,350,300,20);
 check(owner.manager.seeks.size()==count,"multitouch cancels continuation");
 // An overlapping small control must receive its own tap.
 android.view.ViewGroup group=new android.view.ViewGroup();surface.root=group;Watch.owner=new android.app.Activity(group);NativeTouches controlTouch=new NativeTouches();Watch.owner.getWindow().setCallback(controlTouch);TouchHook.watchTouches(Watch.owner);callback=Watch.owner.getWindow().getCallback();
 android.view.View button=new android.view.View();button.clickable=true;button.x=320;button.y=240;button.width=60;button.height=100;group.children.add(button);
 tap(c,350,300);count=owner.manager.seeks.size();click(callback,350);check(owner.manager.seeks.size()==count&&controlTouch.ups==1,"native buttons remain usable during a seek sequence");
 check(Screen.errors==dialogs,"no confirmation dialogs anywhere in continuous seeking");
 surface.root=root;Watch.owner=new android.app.Activity(root);DoubleTapSeek.cancel();
}
public static class NativeTouches implements android.view.Window.Callback{int downs,ups,cancels;public boolean dispatchTouchEvent(android.view.MotionEvent e){int action=e.getActionMasked();if(action==0)downs++;if(action==1)ups++;if(action==3)cancels++;return true;}public void onWindowFocusChanged(boolean focus){} }
public static class Component{Holder holder;Component(Post p,android.view.View v){holder=new Holder(p,v);}public Component Bc(){return this;}public Holder RU(){return holder;}}
public static class Holder{Post post;Player player;Holder(Post p,android.view.View v){post=p;player=new Player(v);}public Post getAweme(){return post;}public Player V(){return player;}}
public static class Player{android.view.View view;Player(android.view.View v){view=v;}public Player getSurfaceHolder(){return this;}public android.view.View getView(){return view;}}
}
'''

SEEK_DOUBLES = {
 'android/graphics/Rect.java': 'package android.graphics;public class Rect{public int left=20,top=40,right=380,bottom=680;public int width(){return right-left;}public int height(){return bottom-top;}}',
 'android/view/MotionEvent.java': 'package android.view;public class MotionEvent{public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3;float x,y;int action;long time;public MotionEvent(float a,float b){this(0,a,b,android.os.SystemClock.now);}public MotionEvent(int act,float a,float b,long t){action=act;x=a;y=b;time=t;}public float getRawX(){return x;}public float getRawY(){return y;}public int getActionMasked(){return action;}public long getEventTime(){return time;}public int getPointerCount(){return action==5?2:1;}public static MotionEvent obtain(MotionEvent e){return new MotionEvent(e.action,e.x,e.y,e.time);}public void setAction(int a){action=a;}public void recycle(){}}',
 'android/view/View.java': 'package android.view;public class View{public View root=this;public boolean shown=true,attached=true,visible=true,clickable;public int x=10,y=40,width=400,height=800;public View getRootView(){return root;}public boolean isShown(){return shown;}public boolean isAttachedToWindow(){return attached;}public boolean getGlobalVisibleRect(android.graphics.Rect b){return visible;}public void getLocationOnScreen(int[] p){p[0]=x;p[1]=y;}public int getWidth(){return width;}public int getHeight(){return height;}public boolean isEnabled(){return true;}public boolean isClickable(){return clickable;}public boolean isLongClickable(){return false;}}',
 'android/view/ViewGroup.java': 'package android.view;public class ViewGroup extends View{public java.util.List<View> children=new java.util.ArrayList<>();public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}}',
 'android/view/ViewConfiguration.java': 'package android.view;public class ViewConfiguration{public static ViewConfiguration get(android.app.Activity a){return new ViewConfiguration();}public int getScaledTouchSlop(){return 10;}public static int getLongPressTimeout(){return 500;}}',
 'android/view/Window.java': 'package android.view;public class Window{public interface Callback{boolean dispatchTouchEvent(MotionEvent e);void onWindowFocusChanged(boolean focus);}View root;Callback callback;public Window(View v){root=v;}public View getDecorView(){return root;}public Callback getCallback(){return callback;}public void setCallback(Callback c){callback=c;}}',
 'android/app/Activity.java': 'package android.app;public class Activity{android.view.Window window;public Activity(android.view.View v){window=new android.view.Window(v);}public android.view.Window getWindow(){return window;}}',
 'mi/tiktokmi/LabPanels.java': 'package mi.tiktokmi;class LabPanels{static boolean open;static boolean shown(android.app.Activity a){return open;}}',
 'mi/tiktokmi/VideoActions.java': 'package mi.tiktokmi;class VideoActions{static void touched(android.app.Activity a,android.view.MotionEvent e){}}',
 'mi/tiktokmi/Watch.java': 'package mi.tiktokmi;class Watch{static android.app.Activity owner;static android.app.Activity here(){return owner;}}',
 'mi/tiktokmi/Version.java': 'package mi.tiktokmi;class Version{static final String TIKTOK="47.2.41";}',
 'mi/tiktokmi/SponsorBlock.java': 'package mi.tiktokmi;class SponsorBlock{static boolean photo;static boolean photos(Object p){return photo;}static void playing(String id){}}',
}
