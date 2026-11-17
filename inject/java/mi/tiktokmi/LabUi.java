package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The laboratory owns its palette independently of the host's theme. */
final class LabUi {
    static final int INK = 0xFF111111, MUTED = 0xFF777777;
    static final int PAPER = 0xFFFAFAFA, LINE = 0xFFE6E6E6, DARK = 0xFF171717;
    private LabUi() {}

    static boolean night(Context c) { return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES; }
    static int ink(Context c) { return night(c) ? 0xFFF5F6F7 : INK; }
    static int muted(Context c) { return night(c) ? 0xFFBEC3C9 : 0xFF535B64; }
    static int paper(Context c) { return night(c) ? 0xFF151719 : 0xFFFFFFFF; }
    static int surface(Context c) { return night(c) ? 0xFF24272B : 0xFFF2F4F5; }
    static int lineColor(Context c) { return night(c) ? 0xFF41464E : 0xFFDCE0E5; }
    static int dp(Context c, float value) { return Math.round(value * c.getResources().getDisplayMetrics().density); }
    static TextView text(Context c, String value, float size, int color) {
        return textExact(c,value,size,color==INK?ink(c):color==MUTED?muted(c):color);
    }
    static TextView textExact(Context c, String value, float size, int color) {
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
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL);
        if (Build.VERSION.SDK_INT >= 29) l.setForceDarkAllowed(false); return l;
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
        b.setImageDrawable(new Glyph(name)); b.setImageTintList(ColorStateList.valueOf(ink(c))); b.setContentDescription(label);
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (Build.VERSION.SDK_INT >= 26) b.setTooltipText(label);
        b.setBackground(touch(c, 0, 12)); b.setPadding(dp(c, 11), dp(c, 11), dp(c, 11), dp(c, 11));
        b.setMinimumHeight(dp(c, 44)); b.setMinimumWidth(dp(c, 44));
        b.setOnClickListener(v -> action.run());
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 44), dp(c, 44)));
        if (Build.VERSION.SDK_INT >= 29) b.setForceDarkAllowed(false);
        return b;
    }
    static View line(Context c) {
        View v = new View(c); v.setBackgroundColor(lineColor(c)); v.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(c, 1))); return v;
    }
    static TextView button(Context c, String value, Runnable action) {
        TextView b = textExact(c, value, 14, paper(c)); b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.create("sans-serif-medium", 0)); b.setBackground(touch(c, ink(c), 12));
        b.setPadding(dp(c, 16), dp(c, 13), dp(c, 16), dp(c, 13)); b.setOnClickListener(v -> action.run());
        b.setFocusable(true); return b;
    }
    static LinearLayout item(Context c, String name, String label, String detail, boolean dark, Runnable action) {
        LinearLayout row = row(c);
        row.setPadding(dp(c, 3), dp(c, 5), dp(c, 7), dp(c, 5));
        row.setMinimumHeight(dp(c, 54)); row.setBackground(touch(c, 0, 9));
        ImageButton image = icon(c, name, label, action); if (dark) image.setImageTintList(ColorStateList.valueOf(-1)); image.setClickable(false); image.setFocusable(false);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (Build.VERSION.SDK_INT >= 26) { image.setTooltipText(null); row.setTooltipText(label); }
        row.addView(image);
        LinearLayout content = column(c); TextView main = text(c, label, 14, dark ? -1 : INK); content.addView(main);
        if (detail != null && !detail.isEmpty()) content.addView(text(c, detail, 11, dark ? 0xFFAAAAAA : MUTED));
        row.addView(content, new LinearLayout.LayoutParams(0, -2, 1));
        TextView arrow = text(c, "›", 22, dark ? 0xFF888888 : MUTED); row.addView(arrow);
        row.setContentDescription(label + (detail == null ? "" : "，" + detail));
        row.setOnClickListener(v -> action.run()); row.setFocusable(true); return row;
    }
    static EditText field(Context c, String hint, boolean multiline) {
        EditText e = new EditText(c); e.setTextSize(14); e.setTextColor(ink(c)); e.setHintTextColor(muted(c));
        e.setHint(hint); e.setSingleLine(!multiline); e.setPadding(dp(c, 13), dp(c, 13), dp(c, 13), dp(c, 13));
        e.setBackground(background(c, surface(c), 10)); e.setSelectAllOnFocus(false);
        if (Build.VERSION.SDK_INT >= 29) e.setForceDarkAllowed(false);
        e.setHighlightColor((ink(c) & 0x00FFFFFF) | 0x33000000);
        if(Build.VERSION.SDK_INT>=29){
            GradientDrawable cursor=background(c,ink(c),0);cursor.setSize(dp(c,2),dp(c,24));e.setTextCursorDrawable(cursor);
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

    private static final class DialogBuilder extends LabInlineDialog.Builder {
        DialogBuilder(Activity activity){super(activity);}
        @Override public AlertDialog create(){
            AlertDialog dialog=super.create();
            dialog.setOnShowListener(ignored->{
                if (Build.VERSION.SDK_INT >= 29 && dialog.getWindow() != null)
                    dialog.getWindow().getDecorView().setForceDarkAllowed(false);
                for(int which:new int[]{AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_NEUTRAL}){
                    android.widget.Button button=dialog.getButton(which);if(button!=null)button.setTextColor(ink(getContext()));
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
            ColorStateList colors=new ColorStateList(new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},new int[]{ink(view.getContext()),muted(view.getContext())});
            if(view instanceof android.widget.CheckedTextView)((android.widget.CheckedTextView)view).setCheckMarkTintList(colors);
            if(view instanceof android.widget.CompoundButton)((android.widget.CompoundButton)view).setButtonTintList(colors);
            if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)tintChoice(group.getChildAt(i));}
        }
    }

    static final class Glyph extends Drawable {
        private final String kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Bitmap bitmap;
        private ColorFilter colorFilter;
        private ColorStateList tint;
        private android.graphics.PorterDuff.Mode tintMode = android.graphics.PorterDuff.Mode.SRC_IN;
        private ColorFilter tintFilter;
        private int tintColor;
        Glyph(String name) {
            kind = name; String encoded = Icons.PNG.get(name); Bitmap loaded = null;
            if (encoded != null) try {
                byte[] bytes = Base64.decode(encoded, Base64.DEFAULT);
                loaded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            } catch (RuntimeException ignored) { }
            bitmap = loaded;
            p.setColor(INK); p.setStrokeWidth(1.7f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        }
        @Override public void draw(Canvas c) {
            int count = c.save(); c.translate(getBounds().left, getBounds().top);
            c.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            p.setColorFilter(colorFilter != null ? colorFilter : tintFilter);
            if (bitmap != null) {
                if (colorFilter == null && tintFilter == null) p.setColorFilter(new android.graphics.PorterDuffColorFilter(INK, android.graphics.PorterDuff.Mode.SRC_IN));
                c.drawBitmap(bitmap, null, new RectF(0, 0, 24, 24), p);
            } else {
                p.setStyle(Paint.Style.STROKE);
                if (kind.equals("close")) { c.drawLine(6,6,18,18,p); c.drawLine(18,6,6,18,p); }
                else if (kind.equals("back")) { path(c, new float[]{14,5,7,12,14,19}); }
                else if (kind.equals("history")) { c.drawArc(new RectF(4,4,21,21), -155, 300, false, p); path(c,new float[]{3,3,3,9,9,9}); path(c,new float[]{12,7,12,13,16,15}); }
                else if (kind.equals("up")) { path(c,new float[]{6,14,12,8,18,14}); }
                else if (kind.equals("down")) { path(c,new float[]{6,10,12,16,18,10}); }
                else if (kind.equals("pause")) { c.drawLine(9,5,9,19,p); c.drawLine(15,5,15,19,p); }
                else if (kind.equals("play")) { path(c,new float[]{8,4,19,12,8,20,8,4}); }
                else if (kind.equals("check")) { path(c,new float[]{5,12,10,17,20,6}); }
                else if (kind.equals("captions")) {
                    c.drawRoundRect(new RectF(3,5,21,19), 2, 2, p);
                    c.drawLine(6,10,10,10,p); c.drawLine(14,10,18,10,p); c.drawLine(6,14,13,14,p); c.drawLine(16,14,18,14,p);
                } else if (kind.equals("star_outline")) { path(c,new float[]{12,3,14.8f,8.7f,21,9.6f,16.5f,14,17.5f,20.2f,12,17.3f,6.5f,20.2f,7.5f,14,3,9.6f,9.2f,8.7f,12,3}); }
                else if (kind.equals("folder")) { path(c,new float[]{3,6,10,6,12,9,21,9,21,20,3,20,3,6}); }
                else if (kind.equals("search")) { c.drawCircle(10,10,6,p); c.drawLine(15,15,21,21,p); }
                else if (kind.equals("more")) { p.setStyle(Paint.Style.FILL); for(int x=5;x<=19;x+=7)c.drawCircle(x,12,1.4f,p); }
                else if (kind.equals("grip")) { p.setStyle(Paint.Style.FILL); for(int x=9;x<=15;x+=6)for(int y=7;y<=17;y+=5)c.drawCircle(x,y,.9f,p); }
                else if (kind.equals("pin") || kind.equals("pin_filled")) {
                    int turn=c.save();c.rotate(35,12,12);
                    if(kind.equals("pin_filled"))p.setStyle(Paint.Style.FILL);
                    path(c,new float[]{8,3,16,3,16,5,15,5,15,11,18,14,18,16,6,16,6,14,9,11,9,5,8,5,8,3});
                    p.setStyle(Paint.Style.STROKE);c.drawLine(12,16,12,22,p);c.restoreToCount(turn);
                }
                else if (kind.equals("resize")) { c.drawLine(8,20,20,8,p); c.drawLine(14,20,20,14,p); }
                else if (kind.equals("refresh")) { c.drawArc(new RectF(4,4,20,20),35,285,false,p);path(c,new float[]{20,3,20,8,15,8}); }
                else if (kind.equals("copy")) { c.drawRoundRect(new RectF(8,8,21,21),2,2,p);path(c,new float[]{16,8,16,3,3,3,3,16,8,16}); }
                else if (kind.equals("add")) { c.drawLine(12,4,12,20,p);c.drawLine(4,12,20,12,p); }
                else if (kind.equals("key")) { c.drawCircle(8,8,5,p);path(c,new float[]{12,12,21,21});path(c,new float[]{16,16,19,13});path(c,new float[]{19,19,22,16}); }
                else if (kind.equals("edit")) { path(c,new float[]{4,15,16,3,21,8,9,20,3,21,4,15,9,20});path(c,new float[]{13,6,18,11}); }
                else if (kind.equals("delete")) { path(c,new float[]{3,6,21,6});path(c,new float[]{9,6,9,3,15,3,15,6});path(c,new float[]{5,6,6,21,18,21,19,6});c.drawLine(10,10,10,17,p);c.drawLine(14,10,14,17,p); }
                else if (kind.equals("chat")) { path(c,new float[]{3,4,21,4,21,17,10,17,4,21,4,17,3,17,3,4});c.drawLine(7,9,17,9,p);c.drawLine(7,13,14,13,p); }
                else if (kind.equals("send")) { path(c,new float[]{3,3,21,12,3,21,7,12,3,3}); c.drawLine(7,12,21,12,p); }
                else if (kind.equals("grid")) { c.drawRect(3,3,10,10,p); c.drawRect(14,3,21,10,p); c.drawRect(3,14,10,21,p); c.drawRect(14,14,21,21,p); }
                else if (kind.equals("list")) { c.drawLine(4,6,6,6,p); c.drawLine(10,6,21,6,p); c.drawLine(4,12,6,12,p); c.drawLine(10,12,21,12,p); c.drawLine(4,18,6,18,p); c.drawLine(10,18,21,18,p); }
                else if (kind.equals("downloaded")) { c.drawLine(12,3,12,15,p); path(c,new float[]{7,11,12,16,17,11}); path(c,new float[]{4,17,4,21,20,21,20,17}); }
                else if (kind.equals("storage")) { c.drawRoundRect(new RectF(3,5,21,20),2,2,p);c.drawLine(3,14,21,14,p);c.drawCircle(7,17,0.6f,p); }
            }
            c.restoreToCount(count);
        }
        private void path(Canvas c, float[] points) { Path line = new Path(); line.moveTo(points[0],points[1]); for(int i=2;i<points.length;i+=2)line.lineTo(points[i],points[i+1]); c.drawPath(line,p); }
        @Override public void setAlpha(int alpha) { p.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter filter) { colorFilter = filter; p.setColorFilter(filter); invalidateSelf(); }
        @Override public void setTintList(ColorStateList colors) { tint = colors; updateTint(); }
        @Override public void setTintMode(android.graphics.PorterDuff.Mode mode) { tintMode = mode; tintFilter = null; updateTint(); }
        @Override public boolean isStateful() { return tint != null && tint.isStateful(); }
        @Override protected boolean onStateChange(int[] state) { return updateTint(); }
        private boolean updateTint() {
            if (tint == null || tintMode == null) {
                boolean changed = tintFilter != null; tintFilter = null; invalidateSelf(); return changed;
            }
            int color = tint.getColorForState(getState(), tint.getDefaultColor());
            if (tintFilter != null && tintColor == color) return false;
            tintColor = color; tintFilter = new android.graphics.PorterDuffColorFilter(color, tintMode);
            invalidateSelf(); return true;
        }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 24; }
    }
}
