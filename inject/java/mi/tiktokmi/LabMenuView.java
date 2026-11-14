package mi.tiktokmi;

import android.content.Context;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.CheckBox;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The same grid is used by the video menu and its appearance preview. */
final class LabMenuView {
    private LabMenuView() {}

    static int preferredWidth(Context c, LabMenuAppearance appearance) {
        return LabUi.dp(c, 252 * Math.max(1f, c.getResources().getConfiguration().fontScale) * appearance.scale());
    }

    static View create(Context c, LabMenuAppearance appearance, String[] icons, String[] labels, Runnable[] actions) {
        return create(c,appearance,icons,labels,actions,null);
    }

    static View create(Context c, LabMenuAppearance appearance, String[] icons, String[] labels, Runnable[] actions, CheckBox footer) {
        return create(c,appearance,icons,labels,actions,footer,null);
    }

    static View create(Context c, LabMenuAppearance appearance, String[] icons, String[] labels, Runnable[] actions, CheckBox footer, int[] colors) {
        ScaleLayout scaled=new ScaleLayout(c,appearance.scale());
        LinearLayout grid = LabUi.column(c);
        grid.setPadding(LabUi.dp(c,10),LabUi.dp(c,10),LabUi.dp(c,10),LabUi.dp(c,10));
        grid.setBackground(LabUi.background(c,appearance.panelColor(),appearance.cornerRadiusDp));
        grid.setClipToOutline(true);grid.setClickable(true);
        if(Build.VERSION.SDK_INT>=29)grid.setForceDarkAllowed(false);
        int circle = appearance.inkColor()==LabUi.INK ? 0xFFE0E0E0 : 0xFF3B3B3B;
        for(int start=0;start<labels.length;start+=3) {
            LinearLayout row = new LinearLayout(c);
            for(int j=0;j<3;j++) {
                int index=start+j;
                if(index>=labels.length){row.addView(new View(c),new LinearLayout.LayoutParams(0,0,1));continue;}
                Runnable action=actions[index];
                LinearLayout tile=LabUi.column(c);tile.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
                tile.setPadding(LabUi.dp(c,3),LabUi.dp(c,8),LabUi.dp(c,3),LabUi.dp(c,8));
                tile.setMinimumHeight(LabUi.dp(c,88));tile.setBackground(LabUi.touch(c,0,12));
                tile.setFocusable(true);tile.setContentDescription(labels[index]);
                if(Build.VERSION.SDK_INT>=26)tile.setTooltipText(labels[index]);
                ImageButton image=LabUi.icon(c,icons[index],labels[index],action);
                image.setColorFilter(colors==null?appearance.inkColor():colors[index]);
                image.setPadding(LabUi.dp(c,12),LabUi.dp(c,12),LabUi.dp(c,12),LabUi.dp(c,12));
                image.setBackground(LabUi.background(c,circle,24));
                image.setClickable(false);image.setFocusable(false);image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                // A tooltip consumes touches even when its child view is not clickable.
                if(Build.VERSION.SDK_INT>=26)image.setTooltipText(null);
                tile.addView(image,new LinearLayout.LayoutParams(LabUi.dp(c,48),LabUi.dp(c,48)));
                TextView title=LabUi.textExact(c,labels[index],12,appearance.inkColor());title.setGravity(Gravity.CENTER);
                title.setPadding(0,LabUi.dp(c,5),0,0);title.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                tile.addView(title,new LinearLayout.LayoutParams(-1,-2));
                tile.setOnClickListener(v->action.run());
                scaled.tiles.add(new Tile(tile,image,title,icons[index]));
                row.addView(tile,new LinearLayout.LayoutParams(0,-2,1));
            }
            grid.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        if(footer!=null){
            footer.setTextColor(appearance.inkColor());
            footer.setButtonTintList(android.content.res.ColorStateList.valueOf(appearance.inkColor()));
            footer.setTextSize(12);footer.setMinimumHeight(LabUi.dp(c,44));
            grid.addView(footer,new LinearLayout.LayoutParams(-1,-2));
        }
        scaled.addView(grid,new FrameLayout.LayoutParams(-1,-2));return scaled;
    }

    static void update(View content,String[] icons,String[] labels,int[] colors,boolean[] enabled) {
        ScaleLayout grid=(ScaleLayout)content;
        for(int i=0;i<grid.tiles.size();i++){
            Tile item=grid.tiles.get(i);
            if(!item.icon.equals(icons[i])){
                item.icon=icons[i];item.image.setImageDrawable(new LabUi.Glyph(icons[i]));
            }
            if(!labels[i].contentEquals(item.title.getText())){
                item.title.setText(labels[i]);item.view.setContentDescription(labels[i]);
                if(Build.VERSION.SDK_INT>=26)item.view.setTooltipText(labels[i]);
            }
            item.image.setColorFilter(colors[i]);
            item.view.setEnabled(enabled[i]);item.view.setAlpha(enabled[i]?1f:.5f);
        }
    }
    private static final class Tile {
        final View view;final ImageButton image;final TextView title;String icon;
        Tile(View view,ImageButton image,TextView title,String icon){this.view=view;this.image=image;this.title=title;this.icon=icon;}
    }

    /** Native child transforms keep hit testing aligned with the scaled drawing. */
    private static final class ScaleLayout extends FrameLayout {
        private final float scale;
        private final java.util.ArrayList<Tile> tiles=new java.util.ArrayList<>();
        ScaleLayout(Context c,float scale){super(c);this.scale=scale;}
        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            int width=View.MeasureSpec.getSize(widthSpec);
            View child=getChildAt(0);
            child.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,Math.round(width/scale)),View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
            setMeasuredDimension(resolveSize(width,widthSpec),resolveSize((int)Math.ceil(child.getMeasuredHeight()*scale),heightSpec));
        }
        @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom) {
            View child=getChildAt(0);child.setPivotX(0);child.setPivotY(0);child.setScaleX(scale);child.setScaleY(scale);
            child.layout(0,0,child.getMeasuredWidth(),child.getMeasuredHeight());
        }
    }
}
