"""Laboratory glyphs must draw the tint requested by their owning controls."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_theme_runtime import method

ROOT = pathlib.Path(__file__).resolve().parents[1]

SOURCES = {
    'android/content/res/ColorStateList.java': '''package android.content.res;
public class ColorStateList{int normal,selected;public ColorStateList(int n,int s){normal=n;selected=s;}
public boolean isStateful(){return normal!=selected;}public int getDefaultColor(){return normal;}
public int getColorForState(int[] state,int fallback){return state.length>0?selected:normal;}}
''',
    'android/graphics/ColorFilter.java': 'package android.graphics;public class ColorFilter{}',
    'android/graphics/PorterDuff.java': 'package android.graphics;public class PorterDuff{public enum Mode{SRC_IN,MULTIPLY}}',
    'android/graphics/PorterDuffColorFilter.java': '''package android.graphics;
public class PorterDuffColorFilter extends ColorFilter{public final int color;public final PorterDuff.Mode mode;
public PorterDuffColorFilter(int c,PorterDuff.Mode m){color=c;mode=m;}}''',
    'android/graphics/Paint.java': '''package android.graphics;
public class Paint{public static final int ANTI_ALIAS_FLAG=1;public enum Style{FILL,STROKE}public enum Cap{ROUND}public enum Join{ROUND}
public int color;public ColorFilter filter;public Paint(int flags){}public void setColor(int c){color=c;}
public void setColorFilter(ColorFilter f){filter=f;}public void setStyle(Style s){}public void setAlpha(int a){}
public void setStrokeWidth(float f){}public void setStrokeCap(Cap c){}public void setStrokeJoin(Join j){}}''',
    'android/graphics/Rect.java': 'package android.graphics;public class Rect{public int left,top;public int width(){return 24;}public int height(){return 24;}}',
    'android/graphics/RectF.java': 'package android.graphics;public class RectF{public RectF(float a,float b,float c,float d){}}',
    'android/graphics/Path.java': 'package android.graphics;public class Path{public void moveTo(float a,float b){}public void lineTo(float a,float b){}}',
    'android/graphics/Bitmap.java': 'package android.graphics;public class Bitmap{}',
    'android/graphics/BitmapFactory.java': 'package android.graphics;public class BitmapFactory{public static Bitmap decodeByteArray(byte[] b,int i,int n){return new Bitmap();}}',
    'android/graphics/PixelFormat.java': 'package android.graphics;public class PixelFormat{public static final int TRANSLUCENT=-3;}',
    'android/util/Base64.java': 'package android.util;public class Base64{public static final int DEFAULT=0;public static byte[] decode(String s,int f){return new byte[]{1};}}',
    'android/graphics/Canvas.java': '''package android.graphics;
public class Canvas{public int color,draws;public boolean bitmap;public PorterDuff.Mode mode;
void record(Paint p){draws++;color=p.filter==null?p.color:((PorterDuffColorFilter)p.filter).color;mode=p.filter==null?null:((PorterDuffColorFilter)p.filter).mode;}
public int save(){return 1;}public void translate(float a,float b){}public void scale(float a,float b){}public void restoreToCount(int n){}
public void drawBitmap(Bitmap b,Object src,RectF dst,Paint p){bitmap=true;record(p);}public void drawPath(Path a,Paint p){record(p);}
public void drawCircle(float a,float b,float c,Paint p){record(p);}public void drawLine(float a,float b,float c,float d,Paint p){record(p);}
public void drawRect(float a,float b,float c,float d,Paint p){record(p);}public void drawRoundRect(RectF r,float a,float b,Paint p){record(p);}
public void drawArc(RectF r,float a,float b,boolean c,Paint p){record(p);}}''',
    'android/graphics/drawable/Drawable.java': '''package android.graphics.drawable;import android.graphics.*;import android.content.res.ColorStateList;
public abstract class Drawable{int[] state=new int[0];public int[] getState(){return state;}public boolean setState(int[] s){state=s;return onStateChange(s);}
public Rect getBounds(){return new Rect();}public void invalidateSelf(){}public void setTintList(ColorStateList c){}public void setTintMode(PorterDuff.Mode m){}
public boolean isStateful(){return false;}protected boolean onStateChange(int[] s){return false;}public int getIntrinsicWidth(){return 0;}public int getIntrinsicHeight(){return 0;}
public abstract void draw(Canvas c);public abstract void setAlpha(int a);public abstract void setColorFilter(ColorFilter f);public abstract int getOpacity();}''',
}

HARNESS = '''
static class Icons{static final java.util.Map<String,String> PNG=java.util.Map.of("tune","png","article","png");}
static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
static void draw(Glyph glyph,int color,boolean bitmap){Canvas c=new Canvas();glyph.draw(c);check(c.draws>0&&c.color==color&&c.bitmap==bitmap,"drawn glyph color and path");}
public static void main(String[] args){
for(String name:new String[]{"grip","play","pause","close","resize","tune","article"}){
 boolean bitmap=name.equals("tune")||name.equals("article");Glyph g=new Glyph(name);
 draw(g,INK,bitmap);g.setTintList(new ColorStateList(0xffffffff,0xff000000));draw(g,0xffffffff,bitmap);
 check(g.isStateful(),"stateful tint advertised");check(g.setState(new int[]{1}),"selected state repaints");draw(g,0xff000000,bitmap);
 g.setTintList(new ColorStateList(0xffedf7e5,0xffedf7e5));draw(g,0xffedf7e5,bitmap);
 check(!g.isStateful(),"solid tint replaces state list");g.setTintMode(PorterDuff.Mode.MULTIPLY);
 Canvas c=new Canvas();g.draw(c);check(c.mode==PorterDuff.Mode.MULTIPLY,"tint mode updated for same color");
 g.setColorFilter(new PorterDuffColorFilter(0xff123456,PorterDuff.Mode.SRC_IN));draw(g,0xff123456,bitmap);
 g.setColorFilter(null);draw(g,0xffedf7e5,bitmap);g.setTintList(null);draw(g,INK,bitmap);
}
}
'''


class LabGlyphRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
    def test_paths_and_bitmaps_follow_tint_and_state(self):
        sources = dict(SOURCES)
        ui = (ROOT / 'inject/java/mi/tiktokmi/LabUi.java').read_text()
        sources['mi/tiktokmi/LabUi.java'] = ('package mi.tiktokmi;import android.graphics.*;import android.graphics.drawable.Drawable;'
            'import android.content.res.ColorStateList;import android.util.Base64;class LabUi{static final int INK=0xff111111;'
            + method(ui, 'private static final class Glyph') + HARNESS + '}')
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source)
            built = subprocess.run(['javac', '-d', directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(built.returncode, 0, built.stderr)
            run = subprocess.run(['java', '-cp', directory, 'mi.tiktokmi.LabUi'], capture_output=True, text=True, timeout=10)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


if __name__ == '__main__':
    unittest.main()
