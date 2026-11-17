package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Foreground summary reader. Closing it leaves record jobs running. */
final class LabSummaryWindow {
    static final String SCREENSHOTS = "summary_include_screenshots";
    private static LabSummaryWindow current;
    private static ReturnState returning;
    private static final class ReturnState {
        final java.lang.ref.WeakReference<Activity> owner;
        final LabRecord record;
        final boolean playback,visual,pinned;
        final String location;
        boolean loading,posted;
        ReturnState(LabSummaryWindow window) {
            owner=new java.lang.ref.WeakReference<>(window.activity);record=window.record.copy();
            playback=window.playbackBound;visual=window.lastVisual;pinned=window.pinned;
            location=LabPanels.location(window.activity);
        }
    }
    private final Activity activity;
    private final FrameLayout host;
    private final boolean playbackBound;
    private final String scope,id;
    private final Runnable listener=this::load;
    private final Rect bounds=new Rect();
    private LinearLayout card;
    private TextView status,answer;
    private ImageButton regenerate,retry,cancel,copy,pin;
    private LabRecord record;
    private boolean closed,loading,reload,lastVisual,readError,pinned;
    private int left,top,width,height;
    private long revision;
    private String answerTiming="";
    private android.app.AlertDialog confirmation;

    private LabSummaryWindow(Activity a,LabRecord r,boolean playback,boolean visual,boolean keepOpen) {
        activity=a;record=r.copy();scope=r.scope;id=r.id;playbackBound=playback;lastVisual=visual;
        pinned=keepOpen;
        host=new FrameLayout(a){
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if(closed)return false;
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN&&card!=null
                        &&(event.getX()<card.getLeft()||event.getX()>=card.getRight()
                        ||event.getY()<card.getTop()||event.getY()>=card.getBottom())){
                    if(!pinned&&!LabInlineDialog.shown(activity))closeManually();
                    return false;
                }
                return super.dispatchTouchEvent(event);
            }
        };host.setClipChildren(false);
        View decor=a.getWindow().getDecorView();
        ((ViewGroup)decor).addView(host,new ViewGroup.LayoutParams(-1,-1));
        host.addOnLayoutChangeListener((v,l,t,rr,b,ol,ot,orr,ob)->layout());
        host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
            public void onViewAttachedToWindow(View v){}
            public void onViewDetachedFromWindow(View v){close();}
        });
        create();render();host.post(this::layout);LabJobs.addListener(listener);
    }

    static void showForPlayback(Activity a,LabRecord r,boolean visual) { show(a,r,true,visual,true,false); }
    static boolean tryShowForPlayback(Activity a,LabRecord r,boolean visual) { return show(a,r,true,visual,true,false); }
    static void showForRecord(Activity a,LabRecord r) {
        show(a,r,false,LabConfig.prefs(a).getBoolean(SCREENSHOTS,false),false,false);
    }
    private static boolean show(Activity a,LabRecord r,boolean playback,boolean visual,boolean generate,boolean pinned) {
        if(a==null||r==null||a.isFinishing()||a.isDestroyed()||Watch.here()!=a||!r.scope.equals(LabPlayback.scope()))return false;
        if(playback&&(!LabPlayback.visible(a)||!r.id.equals(LabPlayback.id())))return false;
        if(!(a.getWindow().getDecorView() instanceof ViewGroup))return false;
        returning=null;dismiss(null);LabSummaryWindow opened=new LabSummaryWindow(a,r,playback,visual,pinned);current=opened;LabPanels.changed(a);
        // A saved result from either mode is immediately readable without API setup.
        if(generate&&!hasSummary(r)&&LabJobs.canSummarize(r))opened.start(visual,false);
        opened.load();
        return true;
    }
    static boolean shown(Activity a) { return current != null && current.activity == a; }
    static boolean back(Activity a) { if (!shown(a)) return false; current.closeManually(); return true; }
    static void dismiss(Activity owner) { if(current!=null&&(owner==null||current.activity==owner))current.close(); }
    static void accountChanged() { returning=null;dismiss(null); }
    static void playbackChanged() {
        if(current!=null&&current.playbackBound&&!current.valid())current.close();
        if(returning!=null&&(!returning.record.scope.equals(LabPlayback.scope())||(returning.playback&&!returning.record.id.equals(LabPlayback.id()))))returning=null;
        if(returning!=null){Activity owner=returning.owner.get();if(owner!=null&&Watch.here()==owner)restoreAfterReturn(owner);}
    }
    static void rememberForReturn(Activity owner) {
        if(current!=null&&current.activity==owner&&current.valid())returning=new ReturnState(current);
    }
    static void restoreAfterReturn(Activity owner) {
        ReturnState saved=returning;if(saved==null)return;
        Activity original=saved.owner.get();
        if(original!=owner){if(original==null||!(owner instanceof LabActivity))returning=null;return;}
        String location=LabPanels.location(owner);
        if(!saved.location.equals(location)){if(!saved.location.isEmpty()&&location.isEmpty())returning=null;return;}
        if(!saved.record.scope.equals(LabPlayback.scope())||owner.isFinishing()||owner.isDestroyed()
                ||(saved.playback&&!saved.record.id.equals(LabPlayback.id()))){returning=null;return;}
        if(Watch.here()!=owner)return;
        if(saved.playback&&!LabPlayback.visible(owner)){
            if(!saved.posted){saved.posted=true;owner.getWindow().getDecorView().post(()->{
                if(returning==saved)restoreAfterReturn(owner);
            });}
            return;
        }
        if(saved.loading)return;saved.loading=true;Context app=owner.getApplicationContext();
        if(!Lab.enqueue(()->{
            LabRecord loaded=null;boolean failed=false;
            try{loaded=LabStore.get(app,saved.record.scope,saved.record.id);}catch(Exception unavailable){failed=true;}
            LabRecord result=loaded;boolean readFailed=failed;
            Lab.MAIN.post(()->{
                saved.loading=false;if(returning!=saved)return;
                if(readFailed)return;
                if(result==null){returning=null;return;}
                Activity restored=saved.owner.get();
                if(restored==null||restored.isFinishing()||restored.isDestroyed()||!result.scope.equals(LabPlayback.scope())
                        ||(saved.playback&&!result.id.equals(LabPlayback.id()))){returning=null;return;}
                if(Watch.here()!=restored||!saved.location.equals(LabPanels.location(restored))||(saved.playback&&!LabPlayback.visible(restored)))return;
                show(restored,result,saved.playback,saved.visual,false,saved.pinned);
            });
        }))saved.loading=false;
    }

    private boolean valid() {
        return !closed&&!activity.isFinishing()&&!activity.isDestroyed()&&Watch.here()==activity
                &&scope.equals(LabPlayback.scope())&&(!playbackBound||(id.equals(LabPlayback.id())&&LabPlayback.visible(activity)));
    }
    private static boolean hasSummary(LabRecord r) { return !r.summary.isEmpty()||!r.visualSummary.isEmpty(); }
    private void close() {
        if(closed)return;closed=true;revision++;LabJobs.removeListener(listener);
        if(confirmation!=null){confirmation.dismiss();confirmation=null;}
        if(current==this)current=null;LabPanels.changed(activity);
        if(host.getParent() instanceof ViewGroup)((ViewGroup)host.getParent()).removeView(host);
    }
    private void closeManually() { returning=null;close(); }
    private void create() {
        card=LabUi.column(activity);card.setBackground(LabUi.background(activity,LabUi.paper(activity),16));
        card.setElevation(dp(12));card.setClipToOutline(true);card.setOnClickListener(v->{});
        LinearLayout header=LabUi.row(activity);
        header.setBaselineAligned(false);header.setMinimumHeight(dp(48));header.setPadding(dp(14),dp(2),dp(2),dp(2));
        TextView title=LabUi.text(activity,"视频总结",15,LabUi.INK);
        title.setGravity(Gravity.CENTER_VERTICAL);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));title.setLineSpacing(0,1);
        title.setPadding(0,dp(4),dp(8),dp(4));header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        View.OnTouchListener drag=gesture(false);header.setOnTouchListener(drag);title.setOnTouchListener(drag);
        header.setContentDescription("拖动视频总结窗口");
        regenerate=icon("refresh","重新生成解读",this::confirmRegenerate);header.addView(regenerate);
        pin=icon("pin","固定窗口",()->{if(valid()){pinned=!pinned;renderPin();}});header.addView(pin);renderPin();
        header.addView(icon("close","关闭解读窗，后台任务继续",this::closeManually));card.addView(header,new LinearLayout.LayoutParams(-1,-2));
        card.addView(LabUi.line(activity));
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(true);
        scroll.setPadding(dp(16),dp(12),dp(16),dp(12));
        answer=LabUi.text(activity,"",LabBubbleAppearance.summaryFont(activity),LabUi.INK);answer.setTextIsSelectable(true);scroll.addView(answer,new ScrollView.LayoutParams(-1,-2));
        card.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout footer=LabUi.row(activity);footer.setPadding(dp(12),0,0,0);
        status=LabUi.text(activity,"",11,LabUi.MUTED);footer.addView(status,new LinearLayout.LayoutParams(0,-2,1));
        copy=icon("copy","复制总结",()->{
            if(!valid())return;String value=displayedSummary();if(value.isEmpty())return;
            android.content.ClipboardManager clipboard=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard!=null){clipboard.setPrimaryClip(android.content.ClipData.newPlainText("视频总结",value));LabUi.notice(activity,"已复制总结");}
        });footer.addView(copy);
        retry=icon("refresh","重试解读",()->{if(readError)load();else start(lastVisual,hasSummary(record));});footer.addView(retry);
        cancel=icon("close","取消当前任务",this::confirmCancel);footer.addView(cancel);
        ImageButton resize=icon("resize","拖动调整解读窗大小",()->{});resize.setOnTouchListener(gesture(true));footer.addView(resize);
        card.addView(footer,new LinearLayout.LayoutParams(-1,dp(48)));
        host.addView(card,new FrameLayout.LayoutParams(1,1,Gravity.TOP|Gravity.LEFT));
    }
    private ImageButton icon(String name,String label,Runnable action) {
        ImageButton b=LabUi.icon(activity,name,label,action);b.setLayoutParams(new LinearLayout.LayoutParams(dp(44),dp(44)));return b;
    }
    private void renderPin() {
        String label=pinned?"取消固定":"固定窗口";
        pin.setSelected(pinned);pin.setImageDrawable(new LabUi.Glyph(pinned?"pin_filled":"pin"));
        pin.setBackground(LabUi.touch(activity,pinned?LabUi.surface(activity):0,12));
        pin.setContentDescription(label);
        if(Build.VERSION.SDK_INT>=26)pin.setTooltipText(label);
        if(Build.VERSION.SDK_INT>=30)pin.setStateDescription(pinned?"已固定":"未固定");
    }
    private void render() {
        String kind=LabJobs.kind(record);
        if(LabJobs.busy(record)&&("visual".equals(kind)||"summary".equals(kind)))lastVisual="visual".equals(kind);
        boolean busy=LabJobs.busy(record),selectedVisual=lastVisual?!record.visualSummary.isEmpty():record.summary.isEmpty()&&!record.visualSummary.isEmpty();
        String text=selectedVisual?record.visualSummary:record.summary;
        if(text.isEmpty())text=busy?"正在处理视频，解读完成后会显示在这里。":"尚无已保存的解读。点击右上角生成。";
        String timing=LabSubtitleReading.fingerprint(record.cues)+":"+record.durationMs;
        if(!text.contentEquals(answer.getText())||!timing.equals(answerTiming)){
            LabSummaryText.bind(answer,record,text,this::seek);answerTiming=timing;
        }
        answer.setTextSize(LabBubbleAppearance.summaryFont(activity));copy.setVisibility(hasSummary(record)?View.VISIBLE:View.GONE);
        String job=LabJobs.status(record);
        boolean failed=!busy&&(readError||!record.error.isEmpty()||(!job.isEmpty()&&!"已完成".equals(job)));
        String error=!job.isEmpty()&&!"已完成".equals(job)?job:record.error;
        status.setText(busy?job+"  "+LabJobs.progress(record)+"%":readError?"暂时无法读取资料，请重试":failed?error:hasSummary(record)?(selectedVisual?"已保存 · 含画面解读":"已保存 · 字幕解读"):job);
        boolean canGenerate=LabJobs.canSummarize(record);
        regenerate.setEnabled(canGenerate);regenerate.setAlpha(canGenerate?1f:.35f);
        String description=busy&&canGenerate?"字幕完成后自动总结":hasSummary(record)?"重新生成解读":"生成解读";regenerate.setContentDescription(description);
        if(Build.VERSION.SDK_INT>=26)regenerate.setTooltipText(description);
        cancel.setVisibility(busy?View.VISIBLE:View.GONE);retry.setVisibility(failed?View.VISIBLE:View.GONE);
    }
    private String displayedSummary() {
        boolean visual=lastVisual?!record.visualSummary.isEmpty():record.summary.isEmpty()&&!record.visualSummary.isEmpty();
        return visual?record.visualSummary:record.summary;
    }
    private void seek(long positionMs) {
        if(!valid()){LabUi.notice(activity,"视频或账号已切换，请重新打开总结");return;}
        if(!playbackBound&&LabPanels.seekSummary(activity,scope,id,positionMs))return;
        if(!id.equals(LabPlayback.id())||!LabPlayback.visible(activity)){
            LabUi.notice(activity,"请先打开这条视频或在资料页使用离线播放");return;
        }
        if(!LabPlayback.seek(id,positionMs))LabUi.notice(activity,"当前视频暂时无法跳转，请稍后重试");
    }
    private void load() {
        if(!valid()){close();return;}
        render();if(loading){reload=true;return;}
        loading=true;reload=false;long token=revision;Context app=activity.getApplicationContext();
        if(!Lab.enqueue(()->{
            LabRecord saved=null;boolean failed=false;try{saved=LabStore.get(app,scope,id);}catch(Exception unavailable){failed=true;}
            LabRecord result=saved;boolean readFailed=failed;
            Lab.MAIN.post(()->{
                loading=false;if(closed)return;if(!valid()){close();return;}
                if(token==revision){
                    readError=readFailed;
                    if(!readFailed){if(result==null){close();return;}record=result;}
                    render();
                }
                if(reload){reload=false;load();}
            });
        })){loading=false;readError=true;render();}
    }
    private void start(boolean visual,boolean regenerateSaved) {
        if(!valid()||!LabJobs.canSummarize(record))return;
        final LabRecord selected=record.copy();final long token=revision;
        Lab.confirmAi(activity,selected,()->{
            if(!valid()||token!=revision||!LabJobs.canSummarize(selected))return;
            lastVisual=visual;
            if(!LabJobs.summarize(activity,selected,visual,regenerateSaved))LabUi.notice(activity,"任务正在处理或队列已满，请稍后重试");
            render();load();
        });
    }
    private void confirmRegenerate() {
        if(!valid()||!LabJobs.canSummarize(record))return;
        boolean visual=LabConfig.prefs(activity).getBoolean(SCREENSHOTS,false);
        if(!hasSummary(record)){start(visual,false);return;}
        long token=revision;
        confirmation=LabUi.dialog(activity,"重新生成解读？")
                .setMessage((visual?"将附带视频截图，":"将使用已保存字幕，")+"再次调用 OpenAI 并产生 API 费用。成功后替换对应解读，失败会保留已有内容。")
                .setNegativeButton("取消",null).setPositiveButton("重新生成",(d,w)->{
                    if(valid()&&token==revision)start(visual,true);
                }).create();confirmation.show();
    }
    private void confirmCancel() {
        if(!valid()||!LabJobs.busy(record))return;long token=revision;
        confirmation=LabUi.dialog(activity,"取消当前任务？").setMessage("已完成的字幕与解读会保留。关闭解读窗不会取消任务。")
                .setNegativeButton("继续任务",null).setPositiveButton("取消任务",(d,w)->{
                    if(valid()&&token==revision){LabJobs.cancel(record);render();}
                }).create();confirmation.show();
    }
    private int dp(float value) { return LabUi.dp(activity,value); }
    private void layout() {
        if(closed||host.getWidth()==0||host.getHeight()==0)return;
        host.getWindowVisibleDisplayFrame(bounds);int[] origin=new int[2];host.getLocationOnScreen(origin);
        bounds.offset(-origin[0],-origin[1]);bounds.intersect(0,0,host.getWidth(),host.getHeight());
        if(bounds.width()<=0||bounds.height()<=0)bounds.set(0,0,host.getWidth(),host.getHeight());
        if(width==0){width=Math.min(dp(340),bounds.width());height=Math.min(dp(340),bounds.height());
            left=bounds.left+(bounds.width()-width)/2;top=bounds.top+Math.max(0,(bounds.height()-height)/3);}
        width=clamp(width,Math.min(dp(260),bounds.width()),bounds.width());
        height=clamp(height,Math.min(dp(220),bounds.height()),bounds.height());
        left=clamp(left,bounds.left,bounds.right-width);top=clamp(top,bounds.top,bounds.bottom-height);
        FrameLayout.LayoutParams params=(FrameLayout.LayoutParams)card.getLayoutParams();
        if(params.width!=width||params.height!=height||params.leftMargin!=left||params.topMargin!=top){
            params.width=width;params.height=height;params.leftMargin=left;params.topMargin=top;card.setLayoutParams(params);
        }
    }
    private static int clamp(int n,int min,int max) { return Math.max(min,Math.min(max,n)); }
    private View.OnTouchListener gesture(boolean resize) {
        return new View.OnTouchListener(){float downX,downY;int x,y,w,h;boolean moved;
            public boolean onTouch(View v,MotionEvent e){
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getRawX();downY=e.getRawY();x=left;y=top;w=width;h=height;moved=false;host.requestDisallowInterceptTouchEvent(true);return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_MOVE){int dx=Math.round(e.getRawX()-downX),dy=Math.round(e.getRawY()-downY);
                    if(!moved&&Math.hypot(dx,dy)<ViewConfiguration.get(activity).getScaledTouchSlop())return true;moved=true;
                    if(resize){width=w+dx;height=h+dy;}else{left=x+dx;top=y+dy;}layout();return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_UP||e.getActionMasked()==MotionEvent.ACTION_CANCEL){host.requestDisallowInterceptTouchEvent(false);if(!moved&&e.getActionMasked()==MotionEvent.ACTION_UP)v.performClick();return true;}
                return false;
            }
        };
    }
}
