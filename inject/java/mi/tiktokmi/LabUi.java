package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.util.Base64;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The laboratory owns its palette independently of the host's theme. */
final class LabUi {
    static final int PINK = 0xFFFE2C55, INK = 0xFF111111, MUTED = 0xFF777777;
    static final int PAPER = 0xFFFAFAFA, LINE = 0xFFE6E6E6, DARK = 0xFF171717;
    private LabUi() {}

    static int dp(Context c, float value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }
    static TextView text(Context c, String value, float size, int color) {
        TextView t = new TextView(c);
        t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setFontFeatureSettings("kern"); t.setLineSpacing(dp(c, 2), 1.08f);
        return t;
    }
    static TextView title(Context c, String value) {
        TextView t = text(c, value, 21, INK);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }
    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); return l;
    }
    static GradientDrawable background(Context c, int color, float radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(c, radius)); return d;
    }
    static Drawable touch(Context c, int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x18777777), background(c, color, radius), background(c, -1, radius));
    }
    static ImageButton icon(Context c, String name, String label, Runnable action) {
        ImageButton b = new ImageButton(c);
        b.setImageDrawable(new Glyph(name)); b.setContentDescription(label);
        if (Build.VERSION.SDK_INT >= 26) b.setTooltipText(label);
        b.setBackground(touch(c, 0, 12)); b.setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11));
        b.setMinimumHeight(dp(c, 44)); b.setMinimumWidth(dp(c, 44));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        return b;
    }
    static View line(Context c) {
        View v = new View(c); v.setBackgroundColor(LINE); v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c, 1))); return v;
    }
    static TextView button(Context c, String value, Runnable action) {
        TextView b = text(c, value, 14, -1); b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium", 0)); b.setBackground(touch(c, INK, 12));
        b.setPadding(dp(c, 16), dp(c, 13), dp(c, 16), dp(c, 13)); b.setOnClickListener(v -> action.run());
        b.setFocusable(true); return b;
    }
    static LinearLayout item(Context c, String name, String label, String detail, boolean dark, Runnable action) {
        LinearLayout row = row(c);
        row.setPadding(dp(c, 3), dp(c, 5), dp(c, 7), dp(c, 5));
        row.setMinimumHeight(dp(c, 54)); row.setBackground(touch(c, 0, 9));
        ImageButton image = icon(c, name, label, action); image.setClickable(false); image.setFocusable(false);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(image);
        LinearLayout content = column(c); TextView main = text(c, label, 14, dark ? -1 : INK); content.addView(main);
        if (detail != null && !detail.isEmpty()) content.addView(text(c, detail, 11, dark ? 0xFFAAAAAA : MUTED));
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = text(c, "›", 22, dark ? 0xFF888888 : MUTED); row.addView(arrow);
        row.setContentDescription(label + (detail == null ? "" : "，" + detail));
        row.setOnClickListener(v -> action.run()); row.setFocusable(true); return row;
    }
    static EditText field(Context c, String hint, boolean multiline) {
        EditText e = new EditText(c); e.setTextSize(14); e.setTextColor(INK); e.setHintTextColor(MUTED);
        e.setHint(hint); e.setSingleLine(!multiline); e.setPadding(dp(c, 13), dp(c, 13), dp(c, 13), dp(c, 13));
        e.setBackground(background(c, 0xFFF0F0F0, 10)); e.setSelectAllOnFocus(false);
        e.setHighlightColor(0x33FE2C55);
        if(Build.VERSION.SDK_INT>=29){
            GradientDrawable cursor=background(c,PINK,0);cursor.setSize(dp(c,2),dp(c,24));e.setTextCursorDrawable(cursor);
        }
        e.setLayoutParams(new LinearLayout.LayoutParams(-1, -2)); return e;
    }
    static AlertDialog.Builder dialog(Activity a, String title) {
        return new DialogBuilder(a).setTitle(title);
    }
    static void notice(Context c, String message) { Toast.makeText(c, message, Toast.LENGTH_SHORT).show(); }
    static String time(long ms) {
        long seconds = Math.max(0, ms / 1000);
        return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private static final class DialogBuilder extends AlertDialog.Builder {
        DialogBuilder(Activity activity){super(new ContextThemeWrapper(activity,android.R.style.Theme_Material_Light_Dialog_Alert));}
        @Override public AlertDialog create(){
            AlertDialog dialog=super.create();
            dialog.setOnShowListener(ignored->{
                for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                    android.widget.Button button=dialog.getButton(which);if(button!=null)button.setTextColor(INK);
                }
                android.widget.ListView list=dialog.getListView();
                if(list!=null){
                    for(int i=0;i<list.getChildCount();i++)tintChoice(list.getChildAt(i));
                    list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
                        @Override public void onChildViewAdded(View parent,View child){tintChoice(child);}
                        @Override public void onChildViewRemoved(View parent,View child){}
                    });
                }
            });
            return dialog;
        }
        @Override public AlertDialog show(){AlertDialog dialog=create();dialog.show();return dialog;}
        private static void tintChoice(View view){
            ColorStateList colors=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{PINK,MUTED});
            if(view instanceof android.widget.CheckedTextView)((android.widget.CheckedTextView)view).setCheckMarkTintList(colors);
            if(view instanceof android.widget.CompoundButton)((android.widget.CompoundButton)view).setButtonTintList(colors);
            if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)tintChoice(group.getChildAt(i));}
        }
    }

    private static final class Glyph extends Drawable {
        private final String kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Bitmap bitmap;
        Glyph(String name) {
            kind = name; String encoded = Icons.PNG.get(name); Bitmap loaded = null;
            if (encoded != null) try {
                byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
                loaded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (RuntimeException ignored) { }
            bitmap = loaded;
            p.setColor(PINK); p.setStrokeWidth(1.7f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public void draw(Canvas c) {
            int count = c.save(); c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            if (bitmap != null) {
                p.setColorFilter(new android.graphics.PorterDuffColorFilter(PINK, android.graphics.PorterDuff.Mode.SRC_IN));
                c.drawBitmap(bitmap, null, new RectF(0, 0, 24, 24), p); p.setColorFilter(null);
            } else {
                p.setStyle(Paint.Style.STROKE);
                if (kind.equals("close")) { c.drawLine(6,6,18,18,p); c.drawLine(18,6,6,18,p); }
                else if (kind.equals("back")) { path(c, new float[]{14,5,7,12,14,19}); }
                else if (kind.equals("pause")) { c.drawLine(9,5,9,19,p); c.drawLine(15,5,15,19,p); }
                else if (kind.equals("play")) { path(c,new float[]{8,4,19,12,8,20,8,4}); }
                else if (kind.equals("check")) { path(c,new float[]{5,12,10,17,20,6}); }
                else if (kind.equals("captions")) {
                    c.drawRoundRect(new RectF(3,5,21,19), 2, 2, p);
                    c.drawLine(6,10,10,10,p); c.drawLine(14,10,18,10,p); c.drawLine(6,14,13,14,p); c.drawLine(16,14,18,14,p);
                } else if (kind.equals("folder")) { path(c,new float[]{3,6,10,6,12,9,21,9,21,20,3,20,3,6}); }
                else if (kind.equals("search")) { c.drawCircle(10,10,6,p); c.drawLine(15,15,21,21,p); }
                else if (kind.equals("more")) { p.setStyle(Paint.Style.FILL); for(int x=5;x<=19;x+=7)c.drawCircle(x,12,1.4f,p); }
                else if (kind.equals("grip")) { p.setStyle(Paint.Style.FILL); for(int x=9;x<=15;x+=6)for(int y=7;y<=17;y+=5)c.drawCircle(x,y,.9f,p); }
                else if (kind.equals("resize")) { c.drawLine(8,20,20,8,p); c.drawLine(14,20,20,14,p); }
                else if (kind.equals("send")) { path(c,new float[]{3,3,21,12,3,21,7,12,3,3}); c.drawLine(7,12,21,12,p); }
                else if (kind.equals("downloaded")) { c.drawLine(12,3,12,15,p); path(c,new float[]{7,11,12,16,17,11}); path(c,new float[]{4,17,4,21,20,21,20,17}); }
                else if (kind.equals("storage")) { c.drawRoundRect(new RectF(3,5,21,20),2,2,p);c.drawLine(3,14,21,14,p);c.drawCircle(7,17,0.6f,p); }
            }
            c.restoreToCount(count);
        }
        private void path(Canvas c, float[] points) { Path line = new Path(); line.moveTo(points[0],points[1]); for(int i=2;i<points.length;i+=2)line.lineTo(points[i],points[i+1]); c.drawPath(line,p); }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { p.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 24; }
    }
}
