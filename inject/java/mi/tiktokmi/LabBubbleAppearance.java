package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

final class LabBubbleAppearance {
    private LabBubbleAppearance() {}
    static int size(Context c) { return clamp(LabConfig.prefs(c).getInt("bubble_size_dp",36),18,64); }
    static int opacity(Context c) { return clamp(LabConfig.prefs(c).getInt("bubble_opacity_percent",75),15,100); }
    static int summaryFont(Context c) { return clamp(LabConfig.prefs(c).getInt("summary_font",13),12,18); }
    static int touchSize(Context c) { return Math.max(48,size(c)+8); }
    private static int clamp(int n,int lo,int hi) { return Math.max(lo,Math.min(hi,n)); }

    static View settings(Activity a) {
        SharedPreferences prefs=LabConfig.prefs(a);
        LinearLayout body=LabUi.column(a); int inset=LabUi.dp(a,16); body.setPadding(inset,inset,inset,inset);
        FrameLayout preview=new FrameLayout(a) {
            final Paint p=new Paint();
            @Override protected void dispatchDraw(Canvas c) {
                int cell=LabUi.dp(a,12);
                for(int y=0;y<getHeight();y+=cell)for(int x=0;x<getWidth();x+=cell){
                    p.setColor(((x/cell+y/cell)&1)==0?0xFFE5E7EB:0xFFFFFFFF); c.drawRect(x,y,x+cell,y+cell,p);
                }
                super.dispatchDraw(c);
            }
        };
        LabBubbleView sample=new LabBubbleView(a,()->{}); sample.appearance(size(a),opacity(a));
        preview.addView(sample,new FrameLayout.LayoutParams(LabUi.dp(a,76),LabUi.dp(a,76),Gravity.CENTER));
        body.addView(preview,new LinearLayout.LayoutParams(-1,LabUi.dp(a,104)));
        CheckBox visible=new CheckBox(a); visible.setText("显示浮球"); visible.setTextColor(LabUi.ink(a));
        visible.setChecked(prefs.getBoolean("bubble_visible",true));
        visible.setButtonTintList(ColorStateList.valueOf(LabUi.ink(a)));body.addView(visible);
        visible.setOnCheckedChangeListener((button,value)->prefs.edit().putBoolean("bubble_visible",value).apply());
        TextView sizeLabel=LabUi.text(a,"浮球大小  "+size(a)+" dp",14,LabUi.INK);body.addView(sizeLabel);
        SeekBar sizeBar=slider(a,46,size(a)-18);body.addView(sizeBar,new LinearLayout.LayoutParams(-1,LabUi.dp(a,48)));
        TextView alphaLabel=LabUi.text(a,"不透明度  "+opacity(a)+"%",14,LabUi.INK);body.addView(alphaLabel);
        SeekBar alphaBar=slider(a,85,opacity(a)-15);body.addView(alphaBar,new LinearLayout.LayoutParams(-1,LabUi.dp(a,48)));
        sizeBar.setOnSeekBarChangeListener(change(value->{
            prefs.edit().putInt("bubble_size_dp",value+18).apply();sizeLabel.setText("浮球大小  "+(value+18)+" dp");
            sample.appearance(value+18,alphaBar.getProgress()+15);
        }));
        alphaBar.setOnSeekBarChangeListener(change(value->{
            prefs.edit().putInt("bubble_opacity_percent",value+15).apply();alphaLabel.setText("不透明度  "+(value+15)+"%");
            sample.appearance(sizeBar.getProgress()+18,value+15);
        }));
        TextView fontLabel=LabUi.text(a,"总结字号  "+summaryFont(a),14,LabUi.INK);body.addView(fontLabel);
        SeekBar fontBar=slider(a,6,summaryFont(a)-12);body.addView(fontBar,new LinearLayout.LayoutParams(-1,LabUi.dp(a,48)));
        fontBar.setOnSeekBarChangeListener(change(value->{
            prefs.edit().putInt("summary_font",value+12).apply();fontLabel.setText("总结字号  "+(value+12));
        }));
        body.addView(LabUi.text(a,"浮球颜色  #E3A6B3",12,LabUi.MUTED));
        body.addView(LabUi.text(a,"拖动后自动记住位置，可自由移到屏幕边缘。",12,LabUi.MUTED));
        return body;
    }
    static void show(Activity a) { LabUi.dialog(a,"浮球外观").setView(settings(a)).setPositiveButton("完成",null).show(); }
    private static SeekBar slider(Context c,int maximum,int progress) {
        SeekBar bar=new SeekBar(c);bar.setMax(maximum);bar.setProgress(progress);
        bar.setProgressTintList(ColorStateList.valueOf(LabUi.ink(c)));bar.setThumbTintList(ColorStateList.valueOf(LabUi.ink(c)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LabUi.lineColor(c)));return bar;
    }
    private interface ValueChanged { void accept(int value); }
    private static SeekBar.OnSeekBarChangeListener change(ValueChanged action) {
        return new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean user){action.accept(progress);}
            public void onStartTrackingTouch(SeekBar bar){}public void onStopTrackingTouch(SeekBar bar){}
        };
    }
}
