"""Menu icons must let their parent handle taps, including when tooltips exist."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

# Only model the touch ownership rule used by Android View.onTouchEvent:
# a tooltip can consume the gesture even when CLICKABLE has been cleared.
DOUBLES = {
    "android/content/Context.java": """package android.content;
public class Context { public android.content.res.Resources getResources(){return new android.content.res.Resources();} }
""",
    "android/content/res/Resources.java": """package android.content.res;
public class Resources { public static class Configuration{public float fontScale=1;} public Configuration getConfiguration(){return new Configuration();} }
""",
    "android/os/Build.java": "package android.os;public class Build{public static class VERSION{public static int SDK_INT;}}",
    "android/view/Gravity.java": "package android.view;public class Gravity{public static final int TOP=1,CENTER_HORIZONTAL=2,CENTER=3;}",
    "android/view/View.java": """package android.view;
import android.content.Context;
public class View {
 public static final int IMPORTANT_FOR_ACCESSIBILITY_NO=2;
 public ViewGroup parent;public boolean clickable,enabled=true;public float alpha=1;public CharSequence tooltip;private OnClickListener listener;
 public interface OnClickListener{void onClick(View v);} public View(Context c){}
 public void setOnClickListener(OnClickListener value){listener=value;clickable=true;}
 public boolean touch(boolean up){
  if(!enabled)return true;if(!clickable&&(tooltip==null||tooltip.length()==0))return false;
  if(up&&clickable&&listener!=null)listener.onClick(this);return true;
 }
 public void setEnabled(boolean value){enabled=value;}public void setAlpha(float value){alpha=value;}public void setClickable(boolean value){clickable=value;} public void setTooltipText(CharSequence value){tooltip=value;}
 public void setFocusable(boolean value){} public void setContentDescription(CharSequence value){}
 public void setImportantForAccessibility(int value){} public void setForceDarkAllowed(boolean value){}
 public void setBackground(Object value){} public void setPadding(int a,int b,int c,int d){}
 public void setMinimumHeight(int v){} public void setMinimumWidth(int v){} public void setLayoutParams(ViewGroup.LayoutParams p){}
 public void setPivotX(float v){} public void setPivotY(float v){} public void setScaleX(float v){} public void setScaleY(float v){}
 public void measure(int w,int h){} public int getMeasuredWidth(){return 252;} public int getMeasuredHeight(){return 300;}
 public void layout(int l,int t,int r,int b){} protected void setMeasuredDimension(int w,int h){}
 public static int resolveSize(int size,int spec){return size;}
 public static class MeasureSpec{public static final int EXACTLY=1,UNSPECIFIED=0;public static int getSize(int v){return v;}public static int makeMeasureSpec(int size,int mode){return size;}}
}
""",
    "android/view/ViewGroup.java": """package android.view;
public class ViewGroup extends View{
 private final java.util.List<View> children=new java.util.ArrayList<>();
 public ViewGroup(android.content.Context c){super(c);} public void setClipToOutline(boolean v){}
 public void addView(View v){children.add(v);v.parent=this;}
 public void addView(View v,LayoutParams p){addView(v);} public View getChildAt(int i){return children.get(i);}
 public static class LayoutParams{public LayoutParams(int w,int h){}}
 protected void onMeasure(int w,int h){} protected void onLayout(boolean changed,int l,int t,int r,int b){}
}
""",
    "android/widget/LinearLayout.java": """package android.widget;
public class LinearLayout extends android.view.ViewGroup{
 public LinearLayout(android.content.Context c){super(c);} public void setGravity(int v){}
 public static class LayoutParams extends android.view.ViewGroup.LayoutParams{public LayoutParams(int w,int h){super(w,h);}public LayoutParams(int w,int h,float weight){super(w,h);}}
}
""",
    "android/widget/FrameLayout.java": """package android.widget;
public class FrameLayout extends android.view.ViewGroup{public FrameLayout(android.content.Context c){super(c);}}
""",
    "android/widget/ImageView.java": """package android.widget;
public class ImageView extends android.view.View{public ImageView(android.content.Context c){super(c);}public int tint;public void setColorFilter(int color){tint=color;}public enum ScaleType{FIT_CENTER}public void setScaleType(ScaleType v){}public void setImageDrawable(Object v){}public void setImageTintList(android.content.res.ColorStateList colors){}}
""",
    "android/content/res/ColorStateList.java": "package android.content.res;public class ColorStateList{public static ColorStateList valueOf(int color){return new ColorStateList();}}",
    "android/widget/CheckBox.java": "package android.widget;public class CheckBox extends TextView{public CheckBox(android.content.Context c){super(c);}public void setTextColor(int c){}public void setButtonTintList(android.content.res.ColorStateList c){}public void setTextSize(float v){}}",
    "android/widget/ImageButton.java": "package android.widget;public class ImageButton extends ImageView{public ImageButton(android.content.Context c){super(c);setClickable(true);}}",
    "android/widget/TextView.java": "package android.widget;public class TextView extends android.view.View{public TextView(android.content.Context c){super(c);}public CharSequence text=\"\";public void setText(CharSequence value){text=value;}public CharSequence getText(){return text;}public void setGravity(int v){}}",
    "mi/tiktokmi/LabMenuAppearance.java": """package mi.tiktokmi;
class LabMenuAppearance{int cornerRadiusDp=24;int panelColor(){return 0;}int inkColor(){return LabUi.INK;}float scale(){return 1;}}
""",
    "mi/tiktokmi/Test.java": """package mi.tiktokmi;
import android.view.*;import android.widget.*;import android.content.Context;
public class Test{
 static int calls;
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 static void tap(View target){
  // Follow the hit child's ancestors until one owns ACTION_DOWN; it receives ACTION_UP.
  for(View owner=target;owner!=null;owner=owner.parent)if(owner.touch(false)){owner.touch(true);return;}
  throw new AssertionError("tap had no owner");
 }
 static void routes(LinearLayout tile,String label){
  int before=calls;tap(tile.getChildAt(0));check(calls==before+1,label+": icon tap must invoke action once");
  tap(tile.getChildAt(1));check(calls==before+2,label+": label tap must invoke action once");
  tap(tile);check(calls==before+3,label+": tile padding must invoke action once");
 }
 public static void main(String[] args){
  for(int api:new int[]{23,26,36}){
   android.os.Build.VERSION.SDK_INT=api;Context c=new Context();
   String[] labels={"Captions","AI","Favorite","Download","Library","Settings","Appearance","Hide","Cancel"};
   String[] icons=new String[labels.length];Runnable[] actions=new Runnable[labels.length];
   for(int i=0;i<labels.length;i++){final int index=i;icons[i]="icon";actions[i]=()->{check(calls/3%labels.length==index,"correct menu action");calls++;};}
   calls=0;ViewGroup root=(ViewGroup)LabMenuView.create(c,new LabMenuAppearance(),icons,labels,actions);
   ViewGroup grid=(ViewGroup)root.getChildAt(0);
   for(int i=0;i<labels.length;i++)routes((LinearLayout)((ViewGroup)grid.getChildAt(i/3)).getChildAt(i%3),labels[i]+" API "+api);
   if(api>=26)check(((ViewGroup)grid.getChildAt(0)).getChildAt(0).tooltip!=null,"menu tile retains its tooltip");
   View first=((ViewGroup)grid.getChildAt(0)).getChildAt(0);boolean[] enabled=new boolean[labels.length];java.util.Arrays.fill(enabled,true);enabled[0]=false;
   String[] changed=labels.clone();changed[0]="Saving favorite";int[] colors=new int[labels.length];colors[0]=123;
   LabMenuView.update(root,icons,changed,colors,enabled);
   check(first==((ViewGroup)grid.getChildAt(0)).getChildAt(0)&&!first.enabled&&first.alpha==.5f,"updates retain tiles and disable pending action");
   check(((TextView)((ViewGroup)first).getChildAt(1)).getText().equals("Saving favorite")&&((ImageView)((ViewGroup)first).getChildAt(0)).tint==123,"status text and color update in place");
   int locked=calls;tap(((ViewGroup)first).getChildAt(0));check(calls==locked,"disabled tile never runs action");
   enabled[0]=true;LabMenuView.update(root,icons,labels,colors,enabled);
   LinearLayout item=LabUi.item(c,"icon","Settings",null,false,()->calls++);
   routes(item,"shared settings row API "+api);
   if(api>=26)check(item.tooltip!=null,"settings row retains its tooltip");
   CheckBox screenshots=new CheckBox(c);int beforeToggle=calls;screenshots.setOnClickListener(v->calls++);
   ViewGroup withOption=(ViewGroup)LabMenuView.create(c,new LabMenuAppearance(),icons,labels,actions,screenshots);
   tap(screenshots);check(calls==beforeToggle+1,"screenshot option handles its own tap");
   check(screenshots.parent==withOption.getChildAt(0),"screenshot option sits below grid rows");
   ImageButton standalone=LabUi.icon(c,"icon","Standalone",()->calls++);
   int before=calls;tap(standalone);check(calls==before+1,"standalone icon remains clickable");
   if(api>=26)check(standalone.tooltip!=null,"standalone icon retains its tooltip");
  }
 }
}
""",
}


class LabMenuTouchRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_icon_label_and_padding_reach_the_action(self):
        sources = dict(DOUBLES)
        # Compile the production grid and the real icon/item helpers; stub only
        # unrelated rendering so this stays a focused touch ownership test.
        ui = (ROOT / "inject/java/mi/tiktokmi/LabUi.java").read_text()
        icon = ui[ui.index("    static ImageButton icon("):ui.index("    static View line(")]
        item = ui[ui.index("    static LinearLayout item("):ui.index("    static EditText field(")]
        sources["mi/tiktokmi/LabUi.java"] = """package mi.tiktokmi;
import android.content.Context;import android.content.res.ColorStateList;import android.os.Build;import android.view.*;import android.widget.*;
class LabUi{
 static final int INK=0xFF111111,MUTED=0xFF777777;
 static int ink(Context c){return INK;}static int dp(Context c,float v){return Math.round(v);} static Object background(Context c,int color,float radius){return null;}
 static Object touch(Context c,int color,float radius){return null;}static class Glyph{Glyph(String name){}}
 static LinearLayout column(Context c){return new LinearLayout(c);}static LinearLayout row(Context c){return new LinearLayout(c);}
 static TextView textExact(Context c,String v,float size,int color){return new TextView(c);}
 static TextView text(Context c,String v,float size,int color){return new TextView(c);}
""" + icon + item + "}"
        sources["mi/tiktokmi/LabMenuView.java"] = (ROOT / "inject/java/mi/tiktokmi/LabMenuView.java").read_text()
        with tempfile.TemporaryDirectory(prefix="menu-touch-", dir=ROOT / ".local") as directory:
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
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=10)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
