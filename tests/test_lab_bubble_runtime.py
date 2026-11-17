"""The task ring stays legible and releases its animator with foreground views."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]
SOURCES = {
    "android/content/Context.java": "package android.content;public class Context{}",
    "android/os/Build.java": "package android.os;public class Build{public static class VERSION{public static int SDK_INT=36;}}",
    "android/view/View.java": '''package android.view;
public class View{public static int VISIBLE=0,GONE=8;public int visibility=VISIBLE,window=VISIBLE;final android.content.Context c;
 public View(android.content.Context c){this.c=c;}public interface Click{void run(View v);}public void setOnClickListener(Click action){}
 public void setBackgroundColor(int color){}public void setPadding(int a,int b,int c,int d){}public void setContentDescription(String text){}
 public void setFocusable(boolean v){}public void setTooltipText(String s){}public void setForceDarkAllowed(boolean v){}public void invalidate(){}
 public android.content.Context getContext(){return c;}public int getWidth(){return 48;}public int getHeight(){return 48;}
 public boolean isShown(){return visibility==VISIBLE;}public int getWindowVisibility(){return window;}
 protected void onAttachedToWindow(){}protected void onDetachedFromWindow(){}protected void onVisibilityChanged(View changed,int v){}protected void onWindowVisibilityChanged(int v){}
 protected void onDraw(android.graphics.Canvas c){}}
''',
    "android/widget/ImageButton.java": "package android.widget;public class ImageButton extends android.view.View{public ImageButton(android.content.Context c){super(c);}}",
    "android/view/animation/LinearInterpolator.java": "package android.view.animation;public class LinearInterpolator{}",
    "android/animation/ValueAnimator.java": '''package android.animation;
public class ValueAnimator{public static final int INFINITE=-1;public static ValueAnimator last;public static int active,created;public int listeners;public float value;
 public interface Listener{void update(ValueAnimator v);}Listener listener;public static ValueAnimator ofFloat(float a,float b){last=new ValueAnimator();created++;return last;}
 public void setDuration(int d){}public void setRepeatCount(int count){}public void setInterpolator(Object i){}public void addUpdateListener(Listener l){listener=l;listeners++;}
 public void start(){active++;}public void cancel(){active--;}public void removeAllUpdateListeners(){listener=null;listeners=0;}public Object getAnimatedValue(){return value;}
 public void tick(float v){value=v;if(listener!=null)listener.update(this);}}
''',
    "android/graphics/Paint.java": '''package android.graphics;
public class Paint{public static int ANTI_ALIAS_FLAG=1;public int color,alpha;public Paint(int flags){}public enum Align{CENTER}public void setTextAlign(Align a){}public void setTextSize(float n){}public float ascent(){return -7;}public float descent(){return 2;}public enum Style{FILL,STROKE}public enum Join{ROUND}public enum Cap{ROUND}
 public void setColor(int c){color=c;alpha=(c>>>24);}public void setAlpha(int a){alpha=a;}public void setStyle(Style v){}public void setStrokeWidth(float w){}public void setStrokeJoin(Join j){}public void setStrokeCap(Cap c){}}
''',
    "android/graphics/Path.java": "package android.graphics;public class Path{public void reset(){}public void moveTo(float x,float y){}public void lineTo(float x,float y){}public void close(){}}",
    "android/graphics/RectF.java": "package android.graphics;public class RectF{public RectF(float l,float t,float r,float b){}}",
    "android/graphics/Canvas.java": '''package android.graphics;
public class Canvas{public String text="";public void drawText(String value,float x,float y,Paint p){text=value;}public int ballColor,ballAlpha,ringAlpha,starColor;public float angle,radius;public int arcs;
 public void drawCircle(float x,float y,float r,Paint p){ballColor=p.color;ballAlpha=p.alpha;radius=r;}
 public void drawArc(RectF b,float start,float sweep,boolean center,Paint p){angle=start;ringAlpha=p.alpha;arcs++;}
 public void drawPath(Path path,Paint p){starColor=p.color;}public void drawLine(float a,float b,float c,float d,Paint p){}
 public int save(){return 1;}public void restoreToCount(int c){}public void translate(float x,float y){}public void scale(float x,float y){}}
''',
    "mi/tiktokmi/LabUi.java": "package mi.tiktokmi;class LabUi{static int dp(android.content.Context c,float n){return Math.round(n);}}",
    "mi/tiktokmi/BubbleTest.java": '''package mi.tiktokmi;
import android.animation.ValueAnimator;import android.graphics.Canvas;import android.view.View;
public class BubbleTest{
 static void check(boolean b,String why){if(!b)throw new AssertionError(why);}
 public static void main(String[] args){LabBubbleView b=new LabBubbleView(new android.content.Context(),()->{});
 b.appearance(18,15);b.working(true);check(ValueAnimator.active==0,"detached view does not animate");
 b.onAttachedToWindow();check(ValueAnimator.active==1,"foreground active task starts ring");ValueAnimator old=ValueAnimator.last;
 b.working(true);check(ValueAnimator.created==1,"repeated progress updates share continuous animator");
 old.tick(105);Canvas canvas=new Canvas();b.onDraw(canvas);
 check(canvas.ballColor==0xFFE3A6B3&&canvas.starColor==0xFFFFFFFF&&canvas.radius==9,"pink circle and white launcher sparkle use configured visual size");
 check(canvas.ballAlpha==38&&canvas.ringAlpha==255&&canvas.angle==105,"task ring remains fully visible at minimum body opacity and rotates independently");
 b.working(false);check(ValueAnimator.active==0&&old.listeners==0,"terminal job releases animator listeners");
 canvas=new Canvas();b.onDraw(canvas);check(canvas.arcs==0,"terminal job leaves no ring");
 b.working(true);b.visibility=View.GONE;b.onVisibilityChanged(b,View.GONE);check(ValueAnimator.active==0,"hidden playback stops animation");
 b.visibility=View.VISIBLE;b.onVisibilityChanged(b,View.VISIBLE);check(ValueAnimator.active==1,"visible active work resumes ring");
 b.window=View.GONE;b.onWindowVisibilityChanged(View.GONE);check(ValueAnimator.active==0,"background window stops animation");
 b.window=View.VISIBLE;b.onWindowVisibilityChanged(View.VISIBLE);check(ValueAnimator.active==1,"foreground work resumes");
 old=ValueAnimator.last;b.onDetachedFromWindow();check(ValueAnimator.active==0&&old.listeners==0,"activity detach releases animator and listener");
 b.tasks(3);canvas=new Canvas();b.onDraw(canvas);check(canvas.text.equals("3"),"badge displays total running and waiting work");b.tasks(0);canvas=new Canvas();b.onDraw(canvas);check(canvas.text.isEmpty(),"completed work removes the badge");b.stop();b.onAttachedToWindow();check(ValueAnimator.active==0,"disposed overlay never restarts animation");
 }}''',
}


class LabBubbleRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_ring_drawing_and_animation_lifecycle(self):
        sources = dict(SOURCES)
        sources["mi/tiktokmi/LabBubbleView.java"] = (ROOT / "inject/java/mi/tiktokmi/LabBubbleView.java").read_text()
        with tempfile.TemporaryDirectory(prefix="bubble-runtime-", dir=ROOT / ".local") as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            compile_result = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compile_result.returncode, 0, compile_result.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.BubbleTest"], capture_output=True, text=True, timeout=10)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
