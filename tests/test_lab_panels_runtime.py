"""Tool windows keep their native player and only consume their own back actions."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_overlay_runtime import DOUBLES

ROOT = pathlib.Path(__file__).resolve().parents[1]


class LabPanelsRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_tools_share_the_player_activity_and_dialogs_keep_focus_in_its_window(self):
        sources = dict(DOUBLES)
        sources.update({
            "mi/tiktokmi/LabPanels.java": (ROOT / "inject/java/mi/tiktokmi/LabPanels.java").read_text(),
            "mi/tiktokmi/LabInlineDialog.java": (ROOT / "inject/java/mi/tiktokmi/LabInlineDialog.java").read_text(),
            "android/os/Bundle.java": 'package android.os;public class Bundle{}',
            "android/content/Intent.java": 'package android.content;public class Intent{android.os.Bundle data;public Intent putExtras(android.os.Bundle b){data=b;return this;}public android.os.Bundle getExtras(){return data;}}',
            "android/content/DialogInterface.java": '''package android.content;public interface DialogInterface{void dismiss();interface OnClickListener{void onClick(DialogInterface d,int which);}interface OnMultiChoiceClickListener{void onClick(DialogInterface d,int which,boolean checked);}interface OnShowListener{void onShow(DialogInterface d);}interface OnCancelListener{void onCancel(DialogInterface d);}interface OnDismissListener{void onDismiss(DialogInterface d);}}''',
            "android/app/Activity.java": '''package android.app;public class Activity extends android.content.Context{
 public final android.view.Window window=new android.view.Window(this);public final FragmentManager fragments=new FragmentManager();public final android.window.OnBackInvokedDispatcher back=new android.window.OnBackInvokedDispatcher();
 public boolean finishing,destroyed,playing=true;public int starts,position=1500;public android.view.Window getWindow(){return window;}public boolean isFinishing(){return finishing;}public boolean isDestroyed(){return destroyed;}public FragmentManager getFragmentManager(){return fragments;}public android.view.View findViewById(int id){return window.getDecorView();}public void finish(){finishing=true;}public android.view.View getCurrentFocus(){return window.getDecorView();}public android.window.OnBackInvokedDispatcher getOnBackInvokedDispatcher(){return back;}}
''',
            "android/app/Fragment.java": 'package android.app;public class Fragment{public boolean removing;public android.os.Bundle args;public boolean isRemoving(){return removing;}public void setArguments(android.os.Bundle b){args=b;}}',
            "android/app/FragmentManager.java": '''package android.app;public class FragmentManager{public Fragment current;public boolean saved;public boolean isStateSaved(){return saved;}public Fragment findFragmentByTag(String tag){return current;}public Transaction beginTransaction(){return new Transaction();}public void executePendingTransactions(){}public class Transaction{public Transaction add(int id,Fragment f,String tag){current=f;return this;}public Transaction remove(Fragment f){f.removing=true;current=null;return this;}public int commit(){return 1;}}}''',
            "android/window/OnBackInvokedCallback.java": 'package android.window;public interface OnBackInvokedCallback{void onBackInvoked();}',
            "android/window/OnBackInvokedDispatcher.java": 'package android.window;public class OnBackInvokedDispatcher{public static final int PRIORITY_DEFAULT=0,PRIORITY_OVERLAY=1000000;public int priority;public OnBackInvokedCallback callback;public void registerOnBackInvokedCallback(int p,OnBackInvokedCallback c){priority=p;callback=c;}public void unregisterOnBackInvokedCallback(OnBackInvokedCallback c){if(callback==c)callback=null;}}',
            "android/view/ContextThemeWrapper.java": 'package android.view;public class ContextThemeWrapper extends android.content.Context{public ContextThemeWrapper(android.content.Context c,int t){}}',
            "android/view/inputmethod/InputMethodManager.java": 'package android.view.inputmethod;public class InputMethodManager{public boolean hideSoftInputFromWindow(Object token,int flags){return true;}}',
            "android/widget/Button.java": 'package android.widget;public class Button extends android.view.View{public Button(android.content.Context c){super(c);}public void setTextColor(int color){}}',
            "android/widget/ArrayAdapter.java": 'package android.widget;public class ArrayAdapter<T>{public ArrayAdapter(android.content.Context c,int r,T[] values){}}',
            "android/widget/ListView.java": '''package android.widget;public class ListView extends android.widget.FrameLayout{public static final int CHOICE_MODE_NONE=0,CHOICE_MODE_SINGLE=1,CHOICE_MODE_MULTIPLE=2;final java.util.Map<Integer,Boolean> checks=new java.util.HashMap<>();Click click;public interface Click{void run(Object p,android.view.View row,int pos,long id);}public ListView(android.content.Context c){super(c);}public void setAdapter(Object a){}public void setChoiceMode(int i){}public void setItemChecked(int i,boolean c){checks.put(i,c);}public boolean isItemChecked(int i){return checks.getOrDefault(i,false);}public void setOnItemClickListener(Click c){click=c;}public void choose(int i){click.run(this,this,i,i);}}''',
            "android/widget/LinearLayout.java": 'package android.widget;public class LinearLayout extends FrameLayout{public LinearLayout(android.content.Context c){super(c);}public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public LayoutParams(int w,int h){super(w,h);}}}',
            "android/app/AlertDialog.java": '''package android.app;import android.content.*;import android.view.*;import android.widget.*;
public class AlertDialog implements DialogInterface{public static final int BUTTON_POSITIVE=-1,BUTTON_NEGATIVE=-2,BUTTON_NEUTRAL=-3;final Window window;View custom;final java.util.Map<Integer,Button> buttons=new java.util.HashMap<>();boolean created;public AlertDialog(Context c){window=new Window(c);}public void create(){if(!created){created=true;if(custom!=null)((ViewGroup)window.getDecorView()).addView(custom);}}protected void onStart(){}protected void onStop(){}public void setTitle(CharSequence s){}public void setMessage(CharSequence s){}public void setView(View v){custom=v;}public void setButton(int id,CharSequence t,OnClickListener action){Button b=new Button(new Context());b.setOnClickListener(v->{if(action!=null)action.onClick(this,id);dismiss();});buttons.put(id,b);}public Button getButton(int id){return buttons.get(id);}public Window getWindow(){return window;}public void show(){throw new AssertionError("separate dialog window took focus");}public void dismiss(){}public void hide(){}public void cancel(){}public boolean isShowing(){return false;}public void setCancelable(boolean b){}public void setCanceledOnTouchOutside(boolean b){}public void setOnShowListener(OnShowListener l){}public void setOnCancelListener(OnCancelListener l){}public void setOnDismissListener(OnDismissListener l){}public ListView getListView(){return null;}
public static class Builder{Context c;public Builder(Context c){this.c=c;}public Context getContext(){return c;}public Builder setTitle(CharSequence s){return this;}public Builder setMessage(CharSequence s){return this;}public Builder setView(View v){return this;}public Builder setPositiveButton(CharSequence t,OnClickListener l){return this;}public Builder setNegativeButton(CharSequence t,OnClickListener l){return this;}public Builder setNeutralButton(CharSequence t,OnClickListener l){return this;}public Builder setCancelable(boolean b){return this;}public Builder setOnCancelListener(OnCancelListener l){return this;}public Builder setOnDismissListener(OnDismissListener l){return this;}public Builder setItems(CharSequence[] a,OnClickListener l){return this;}public Builder setSingleChoiceItems(CharSequence[] a,int i,OnClickListener l){return this;}public Builder setMultiChoiceItems(CharSequence[] a,boolean[] b,OnMultiChoiceClickListener l){return this;}public AlertDialog create(){return new AlertDialog(c);}public AlertDialog show(){AlertDialog d=create();d.show();return d;}}}
''',
            "mi/tiktokmi/LabPage.java": '''package mi.tiktokmi;public class LabPage extends android.app.Fragment{int opens,backs,seeks,accounts;boolean closed;void open(android.content.Intent i){opens++;}void closing(){closed=true;}String location(){return "library";}void onBackPressed(){backs++;}void seekSummary(String s,String id,long p){seeks++;}void accountChanged(){accounts++;}}''',
            "mi/tiktokmi/Watch.java": 'package mi.tiktokmi;class Watch{static android.app.Activity current;static android.app.Activity here(){return current;}}',
            "mi/tiktokmi/LabOverlay.java": 'package mi.tiktokmi;class LabOverlay{static boolean menu;static void panelsChanged(android.app.Activity a){}static boolean menuShown(android.app.Activity a){return menu;}static boolean back(android.app.Activity a){boolean had=menu;menu=false;return had;}}',
            "mi/tiktokmi/LabSummaryWindow.java": 'package mi.tiktokmi;class LabSummaryWindow{static boolean summary;static int restores;static void rememberForReturn(android.app.Activity a){}static void dismiss(android.app.Activity a){}static void restoreAfterReturn(android.app.Activity a){restores++;}static boolean shown(android.app.Activity a){return summary;}static boolean back(android.app.Activity a){boolean had=summary;summary=false;return had;}}',
            "mi/tiktokmi/LabUi.java": '''package mi.tiktokmi;class LabUi{static final int INK=0;static boolean night(android.content.Context c){return false;}static int dp(android.content.Context c,float n){return Math.round(n);}static int paper(android.content.Context c){return -1;}static int ink(android.content.Context c){return 0;}static Object background(android.content.Context c,int ink,int r){return null;}static android.widget.LinearLayout column(android.content.Context c){return new android.widget.LinearLayout(c);}}''',
        })
        sources["android/view/KeyEvent.java"] = 'package android.view;public class KeyEvent{public static final int KEYCODE_BACK=4,ACTION_DOWN=0,ACTION_UP=1;final int action;final long time;public boolean canceled;public KeyEvent(long t,int a){time=t;action=a;}public int getAction(){return action;}public long getDownTime(){return time;}public boolean isCanceled(){return canceled;}}'
        sources["android/R.java"] = '''package android;public class R{public static class id{public static final int content=1;}public static class style{public static final int Theme_Material_Dialog_Alert=1,Theme_Material_Light_Dialog_Alert=2;}public static class layout{public static final int simple_list_item_multiple_choice=1,simple_list_item_single_choice=2,simple_list_item_1=3;}}'''
        sources["android/content/Context.java"] = sources["android/content/Context.java"].replace('WINDOW_SERVICE="window"', 'WINDOW_SERVICE="window",INPUT_METHOD_SERVICE="input"').replace('return new android.view.WindowManager();', 'return name.equals("input")?new android.view.inputmethod.InputMethodManager():new android.view.WindowManager();')
        sources["android/view/View.java"] = sources["android/view/View.java"].replace('public View(Context context)', 'public void setBackgroundColor(int color){}public View findFocus(){return null;}public Object getWindowToken(){return this;}public void setFocusableInTouchMode(boolean b){}public boolean requestFocus(){return true;}public boolean isAttachedToWindow(){return true;}public View(Context context)').replace('EXACTLY=1,UNSPECIFIED=0', 'EXACTLY=1,UNSPECIFIED=0,AT_MOST=2').replace('public int getMeasuredHeight()', 'public ViewGroup.LayoutParams getLayoutParams(){return params;}public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}public int getMeasuredHeight()')
        sources["android/graphics/Rect.java"] = sources["android/graphics/Rect.java"].replace('public int width()', 'public void offset(int x,int y){left+=x;right+=x;top+=y;bottom+=y;}public boolean intersect(int l,int t,int r,int b){left=Math.max(l,left);top=Math.max(t,top);right=Math.min(r,right);bottom=Math.min(b,bottom);return right>left&&bottom>top;}public int width()')
        sources["android/widget/FrameLayout.java"] = sources["android/widget/FrameLayout.java"].replace('public int gravity=-1;', 'public int gravity=-1,leftMargin,topMargin;')
        sources["android/view/Window.java"] = sources["android/view/Window.java"].replace('public View getDecorView()', 'public View findViewById(int id){return decor;}public View getDecorView()')
        sources["android/view/WindowManager.java"] = sources["android/view/WindowManager.java"].replace('public int flags,gravity,x,y;', 'public int flags,gravity,x,y,height=-2;')
        sources["mi/tiktokmi/Test.java"] = r'''package mi.tiktokmi;import android.app.*;import android.view.*;import android.content.*;
public class Test{static int shows,dismisses,cancels,actions;static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
public static void main(String[] args){
 Activity host=new Activity();Watch.current=host;View original=host.getWindow().getDecorView();
 for(boolean playing:new boolean[]{true,false}){host.playing=playing;int position=host.position;check(LabPanels.open(host,new Intent()),"inline page opens");LabPage page=(LabPage)host.fragments.current;
 check(LabPanels.open(host,new Intent())&&host.fragments.current==page&&page.opens==1,"nested navigation reuses page and player owner");
 check(host.starts==0&&host.playing==playing&&host.position==position&&host.getWindow().getDecorView()==original,"opening tools preserves playback, pause and native root");
 check(LabPanels.seekSummary(host,"a","v",1500)&&page.seeks==1,"record summary routes to its page");
 LabPanels.back(host);check(page.backs==1&&!host.finishing,"back belongs to tool stack");LabPanels.close(host);check(page.closed&&!LabPanels.shown(host)&&!host.finishing&&host.starts==0&&host.playing==playing,"closing tools releases page without restarting or finishing native player");}
 check(!LabPanels.back(host),"native back is untouched without tools");
 LabPanels.open(host,new Intent());LabPage keyPage=(LabPage)host.fragments.current;
 check(!LabPanels.key(host,3,new KeyEvent(1,0)),"other keys stay native");
 check(LabPanels.key(host,4,new KeyEvent(1,0))&&keyPage.backs==0,"back down blocks root delegate without closing early");
 check(LabPanels.key(host,4,new KeyEvent(1,0))&&keyPage.backs==0,"repeated down does not pop twice");
 check(LabPanels.key(host,4,new KeyEvent(1,1))&&keyPage.backs==1,"key up pops exactly one tool page");
 LabPanels.key(host,4,new KeyEvent(2,0));KeyEvent canceled=new KeyEvent(2,1);canceled.canceled=true;check(LabPanels.key(host,4,canceled)&&keyPage.backs==1,"canceled back leaves page intact");
 LabPanels.key(host,4,new KeyEvent(3,0));LabPanels.close(host);check(LabPanels.key(host,4,new KeyEvent(3,1)),"closing page between down and up cannot leak the gesture to native feed");
 check(!LabPanels.key(host,4,new KeyEvent(4,0))&&!LabPanels.key(host,4,new KeyEvent(4,1)),"next separate back goes to native video");
 host.fragments.saved=true;check(!LabPanels.open(host,new Intent())&&!LabPanels.shown(host),"saved host rejects late navigation");host.fragments.saved=false;Watch.current=new Activity();check(!LabPanels.open(host,new Intent()),"background host cannot open a tool page");Watch.current=host;
 AlertDialog dialog=new LabInlineDialog.Builder(host).setTitle("Generate").setPositiveButton("yes",(d,w)->actions++).create();dialog.setOnShowListener(d->shows++);dialog.setOnDismissListener(d->dismisses++);dialog.setOnCancelListener(d->cancels++);dialog.show();
 check(dialog.isShowing()&&shows==1&&LabInlineDialog.shown(host)&&host.starts==0,"confirmation is attached inline without another focused window");
 check(LabPanels.back(host)&&cancels==1&&dismisses==1&&!dialog.isShowing(),"back cancels the top confirmation only");dialog.dismiss();check(dismisses==1,"duplicate dismiss has no stale callbacks");
 dialog.show();dialog.getButton(-1).performClick();check(actions==1&&shows==2&&dismisses==2,"standard button callbacks close inline alert once");
 AlertDialog single=new LabInlineDialog.Builder(host).setSingleChoiceItems(new String[]{"raw","sentences"},0,(d,w)->actions++).show();single.getListView().choose(1);check(single.isShowing()&&actions==2,"single choice stays open for explicit save");
 boolean[] checked={false};AlertDialog multi=new LabInlineDialog.Builder(host).setMultiChoiceItems(new String[]{"Chinese"},checked,(d,w,b)->checked[w]=b).show();multi.getListView().setItemChecked(0,true);multi.getListView().choose(0);check(checked[0]&&multi.isShowing(),"multi choice preserves selections");
 check(LabPanels.back(host)&&!multi.isShowing()&&single.isShowing(),"nested dialog unwinds in order");LabPanels.accountChanged(host);check(!LabInlineDialog.shown(host),"account switch dismisses every old confirmation");
 LabPanels.open(host,new Intent());check(host.back.callback!=null&&host.back.priority==1000000,"tool callback takes priority over native back callbacks");host.back.callback.onBackInvoked();LabPage page=(LabPage)host.fragments.current;check(page.backs==1,"modern back dispatches tools");LabPanels.close(host);check(host.back.callback==null,"closing last tool releases modern back callback");
 LabActivity standalone=new LabActivity();check(LabPanels.open(standalone,new Intent()),"standalone entry reuses same page");LabPanels.close(standalone);check(standalone.finishing,"standalone back finishes its own Activity");
 for(int api:new int[]{23,32,33,36}){android.os.Build.VERSION.SDK_INT=api;LabPanels.open(host,new Intent());LabPanels.close(host);check(!LabPanels.shown(host)&&host.starts==0,"supported APIs keep native owner");}
 }
}'''
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stderr)
            result = subprocess.run(["java", "-cp", directory, "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=15)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
