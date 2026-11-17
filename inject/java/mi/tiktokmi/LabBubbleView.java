package mi.tiktokmi;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;

/** A stable sparkle with an independently animated task ring. */
final class LabBubbleView extends ImageButton {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path sparkle = new Path();
    private int diameter = 36, opacity = 75;
    private boolean working, attached;
    private int taskCount;
    private float angle;
    private ValueAnimator animator;

    LabBubbleView(Context context, Runnable action) {
        super(context);
        setBackgroundColor(0); setPadding(0,0,0,0);
        setContentDescription("打开 Mi 实验室"); setFocusable(true);
        setOnClickListener(v -> action.run());
        if (android.os.Build.VERSION.SDK_INT >= 26) setTooltipText("打开 Mi 实验室");
        if (android.os.Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false);
    }

    void appearance(int size, int alpha) { diameter=size; opacity=alpha; invalidate(); }
    void working(boolean value) { working=value; animateIfNeeded(); }
    void tasks(int count) { if(taskCount!=count){taskCount=count;invalidate();} }
    void stop() { working=false; stopAnimator(); }

    private void animateIfNeeded() {
        if (!working || !attached || !isShown() || getWindowVisibility()!=View.VISIBLE) { stopAnimator(); return; }
        if (animator!=null) return;
        animator=ValueAnimator.ofFloat(0,360); animator.setDuration(1500);
        animator.setRepeatCount(ValueAnimator.INFINITE); animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(value->{ angle=(float)value.getAnimatedValue(); invalidate(); });
        animator.start();
    }
    private void stopAnimator() {
        if (animator!=null) { animator.removeAllUpdateListeners(); animator.cancel(); animator=null; }
        angle=0; invalidate();
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); attached=true; animateIfNeeded(); }
    @Override protected void onDetachedFromWindow() { attached=false; stopAnimator(); super.onDetachedFromWindow(); }
    @Override protected void onVisibilityChanged(View changed,int visibility) { super.onVisibilityChanged(changed,visibility); if(paint!=null)animateIfNeeded(); }
    @Override protected void onWindowVisibilityChanged(int visibility) { super.onWindowVisibilityChanged(visibility); if(paint!=null)animateIfNeeded(); }

    @Override protected void onDraw(Canvas canvas) {
        float cx=getWidth()/2f,cy=getHeight()/2f,r=LabUi.dp(getContext(),diameter)/2f;
        paint.setStyle(Paint.Style.FILL); paint.setColor(0xFFE3A6B3); paint.setAlpha(opacity*255/100);
        canvas.drawCircle(cx,cy,r,paint);
        int saved=canvas.save();
        // The launcher artwork uses the same 24-unit sparkle and small cross.
        float scale=r*1.14f/24f; canvas.translate(cx-12*scale,cy-12*scale); canvas.scale(scale,scale);
        paint.setColor(0xFFFFFFFF); paint.setAlpha(opacity*255/100); paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1.7f); paint.setStrokeJoin(Paint.Join.ROUND); paint.setStrokeCap(Paint.Cap.ROUND);
        sparkle.reset(); sparkle.moveTo(12,3); sparkle.lineTo(14.5f,9.5f); sparkle.lineTo(21,12);
        sparkle.lineTo(14.5f,14.5f); sparkle.lineTo(12,21); sparkle.lineTo(9.5f,14.5f);
        sparkle.lineTo(3,12); sparkle.lineTo(9.5f,9.5f); sparkle.close(); canvas.drawPath(sparkle,paint);
        canvas.drawLine(21,2,21,6,paint); canvas.drawLine(19,4,23,4,paint); canvas.restoreToCount(saved);
        if (working) {
            float ring=r+LabUi.dp(getContext(),2);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(LabUi.dp(getContext(),2));
            paint.setColor(0xFFE3A6B3); paint.setAlpha(255);
            canvas.drawArc(new RectF(cx-ring,cy-ring,cx+ring,cy+ring),angle,265,false,paint);
        }
        if(taskCount>0){
            float x=cx+r*.65f,y=cy-r*.65f,badge=LabUi.dp(getContext(),7);
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xFF232326);paint.setAlpha(255);canvas.drawCircle(x,y,badge,paint);
            paint.setColor(0xFFFFFFFF);paint.setTextSize(LabUi.dp(getContext(),9));paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Integer.toString(taskCount),x,y-(paint.ascent()+paint.descent())/2,paint);
        }
    }
}
