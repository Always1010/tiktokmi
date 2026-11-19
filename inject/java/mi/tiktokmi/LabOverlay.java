package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.app.Dialog;
import android.view.Window;
import android.view.WindowManager;
import android.os.Build;
import android.graphics.drawable.ColorDrawable;
import java.util.ArrayList;
import android.widget.ScrollView;

/** Foreground-only application views; the host retains gestures outside their bounds. */
final class LabOverlay {
    private static volatile LabOverlay current;
    private static final LabCaptionState CAPTIONS = new LabCaptionState();
    private final Activity activity;
    private final FrameLayout host;
    private final LabBubbleView bubble;
    private final LabSubtitleWindow subtitles;
    private final Runnable listener = this::jobsChanged;
    private final ViewTreeObserver.OnGlobalLayoutListener geometryListener = this::placeBubble;
    private Dialog menu;
    private View menuShield;
    private android.widget.CheckBox screenshotOption;
    private java.util.function.Consumer<Boolean> blurListener;
    private String selectedKey = "";
    private LabRecord record;
    private long revision;
    private boolean loading, reload, dragging, offline;
    private String menuState = "";
    private View menuGrid;
    private java.util.List<LabMenuItems.Tool> menuTools;
    private boolean menuSuspended;
    private long menuSession;
    private Selection favoriteRequest, captionRequest, downloadRequest, summaryRequest;
    private String captionJob = "";

    private final class Selection {
        final String key=selectedKey;
        final long video=revision, session=menuSession;
        boolean sameVideo() {
            return current==LabOverlay.this && video==revision && key.equals(selectedKey)
                    && key.equals(LabPlayback.scope()+":"+LabPlayback.id());
        }
        boolean valid() {
            return sameVideo() && !activity.isFinishing() && !activity.isDestroyed() && LabPlayback.visible(activity)
                    && !LabPanels.shown(activity);
        }
        boolean active() { return valid() && session==menuSession; }
        boolean matches(LabRecord value) { return valid() && value!=null && key.equals(value.key()); }
    }
    private void clearRequests() { favoriteRequest=null;captionRequest=null;downloadRequest=null;summaryRequest=null; }


    private LabOverlay(Activity a, ViewGroup decor) {
        activity=a; host=new FrameLayout(a); host.setClipChildren(false);
        host.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        decor.addView(host,new ViewGroup.LayoutParams(-1,-1));
        bubble=new LabBubbleView(a,this::toggleMenu);
        bubble.appearance(LabBubbleAppearance.size(a),LabBubbleAppearance.opacity(a));
        int touch=LabUi.dp(a,LabBubbleAppearance.touchSize(a));
        FrameLayout.LayoutParams size=new FrameLayout.LayoutParams(touch,touch,Gravity.TOP|Gravity.LEFT);
        host.addView(bubble,size); installDrag();
        subtitles=new LabSubtitleWindow(a,host,()->CAPTIONS.set(activity,selectedKey,false));
        host.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{ if(r-l!=or-ol||b-t!=ob-ot)closeMenu(); });
        // A GONE bubble is measured only when playback becomes visible. The
        // host itself need not resize then, or when the window insets change.
        host.getViewTreeObserver().addOnGlobalLayoutListener(geometryListener);
        host.post(this::placeBubble);
        LabJobs.addListener(listener);
    }
    static void attach(Activity a) {
        if(a==null||a instanceof LabActivity||a.isFinishing()||!LabConfig.prefs(a).getBoolean("bubble_visible",true))return;
        String name=a.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        if(name.startsWith("mi.tiktokmi.")||name.contains("login")||name.contains("camera")||name.contains("record")||name.contains("payment"))return;
        if(current!=null&&current.activity==a){current.update();return;}
        detach(null);
        View decor=a.getWindow().getDecorView();
        if(!(decor instanceof ViewGroup))return;
        current=new LabOverlay(a,(ViewGroup)decor); current.update();
    }
    static void detach(Activity a) {
        if(current==null||(a!=null&&current.activity!=a))return;
        LabOverlay old=current;current=null;old.revision++;
        if(old.host.getViewTreeObserver().isAlive())old.host.getViewTreeObserver().removeOnGlobalLayoutListener(old.geometryListener);
        LabJobs.removeListener(old.listener);old.bubble.stop();old.closeMenu();old.subtitles.hide();LabSummaryWindow.dismiss(old.activity);
        if(old.host.getParent() instanceof ViewGroup)((ViewGroup)old.host.getParent()).removeView(old.host);
    }
    static boolean menuShown(Activity a) { return current != null && current.activity == a && current.menu != null; }
    static boolean back(Activity a) { if (!menuShown(a)) return false; current.closeMenu(); return true; }
    static void panelsChanged(Activity a) { if (current != null && current.activity == a) current.update(); }
    static void accountChanged() {
        CAPTIONS.clear();
        LabSummaryWindow.accountChanged();
        if(current==null)return;
        current.revision++;current.selectedKey="";current.record=null;current.offline=false;
        current.clearRequests();current.closeMenu();current.subtitles.hide();current.update();
    }
    static void playbackChanged() {
        LabSummaryWindow.playbackChanged();
        CAPTIONS.select(LabPlayback.id().isEmpty()?"":LabPlayback.scope()+":"+LabPlayback.id());
        try{if(current!=null)current.update();}
        catch(RuntimeException unavailable){detach(null);}
    }

    private void update() {
        if(current!=this||activity.isFinishing())return;
        boolean visible=Lab.enabled()&&!LabPanels.shown(activity)&&LabPlayback.visible(activity);
        bubble.setVisibility(visible?View.VISIBLE:View.GONE);
        updateTasks();
        if(!visible){closeMenu();subtitles.hide();return;}
        String key=LabPlayback.scope()+":"+LabPlayback.id();
        CAPTIONS.select(key);
        if(!key.equals(selectedKey)){
            revision++;selectedKey=key;record=null;offline=false;clearRequests();closeMenu();LabSummaryWindow.dismiss(activity);subtitles.hide();subtitles.restore();load();
        }
        else if(reload&&!loading)load();
        renderSubtitles();
    }
    private void jobsChanged() {
        if(current!=this)return;
        if(record!=null&&record.key().equals(captionJob)&&!LabJobs.busy(record)){
            String outcome=LabJobs.status(record);captionJob="";
            if(!outcome.isEmpty()&&record.key().equals(selectedKey))LabUi.notice(activity,outcome);
        }
        updateTasks();
        refreshMenuState();
        load();
    }
    private void updateTasks(){
        String scope=LabPlayback.scope();int count=0;
        for(LabJobs.Task task:LabJobs.tasks(scope))if(task.busy)count++;
        bubble.working(bubble.getVisibility()==View.VISIBLE&&count>0);bubble.tasks(count);
        String label=(menu==null?"打开":"收起")+" Mi 实验室 · "+LabJobs.activity(scope);
        bubble.setContentDescription(label);if(Build.VERSION.SDK_INT>=26)bubble.setTooltipText(label);
    }
    private void renderSubtitles() {
        try {
            if (record == null || !record.scope.equals(LabPlayback.scope()) || !record.key().equals(selectedKey)
                || !record.hasSubtitles() || !CAPTIONS.wanted(activity, selectedKey)
                || !LabPlayback.visible(activity) || LabPanels.shown(activity)) {
                subtitles.hide();
                return;
            }
            long duration = record.durationMs > 0 ? record.durationMs : LabPlayback.duration();
            subtitles.render(record, LabPlayback.position(), duration, LabPlayback.playing());
        } catch (RuntimeException failure) {
            subtitles.displayFailed(failure);
        }
    }
    private void load() {
        if (current != this || selectedKey.isEmpty()) return;
        String scope = LabPlayback.scope(), id = LabPlayback.id();
        if (!selectedKey.equals(scope + ":" + id)) return;
        if (loading) { reload = true; return; }
        loading = true;
        reload = false;
        long token = revision;
        Context app = activity.getApplicationContext();
        // Swiping only reads the library. Lab.current refreshes metadata for explicit video actions.
        if (!Lab.enqueue(() -> {
            LabRecord loaded = null;
            boolean savedVideo = false;
            try {
                loaded = LabStore.get(app, scope, id);
                if (loaded != null) savedVideo = LabStore.offline(app, loaded);
            } catch (RuntimeException ignored) { }
            LabRecord result = loaded;
            boolean resultOffline = savedVideo;
            Lab.MAIN.post(() -> {
                loading = false;
                if (current != this || activity.isFinishing() || activity.isDestroyed()) return;
                if (token == revision && scope.equals(LabPlayback.scope()) && id.equals(LabPlayback.id())) {
                    record = result;
                    offline = resultOffline;
                    renderSubtitles();
                    refreshMenuState();
                }
                if (reload || token != revision) load();
            });
        })) { loading = false; reload = true; }
    }
    private void download() {
        if(downloadRequest!=null)return;
        Selection target=new Selection();downloadRequest=target;refreshMenuState();
        Runnable finished=()->{if(downloadRequest==target){downloadRequest=null;refreshMenuState();}};
        Lab.current(activity, selected -> {
            if(!target.matches(selected)||!target.active()){finished.run();return;}
            if(!Lab.enqueue(()->{
                try {
                    boolean saved=LabStore.offline(activity.getApplicationContext(),selected);
                    Lab.MAIN.post(()->{
                        if(!target.matches(selected)||!target.active()){finished.run();return;}
                        offline=saved;
                        if(saved)openPage("offline");
                        else if(LabJobs.busy(selected))LabUi.notice(activity,"此视频正在处理，请稍后重试");
                        else { LabJobs.download(activity,selected);LabUi.notice(activity,LabJobs.status(selected));load(); }
                        finished.run();
                    });
                } catch(Exception error) {
                    Lab.MAIN.post(()->{if(target.active())LabUi.notice(activity,"无法读取离线状态，请重试");finished.run();});
                }
            })) { if(target.active())LabUi.notice(activity,"后台任务较多，请稍后重试");finished.run(); }
        },finished);
    }
    private void openPage(String page) {
        if(Lab.tryOpen(activity,page,null))closeMenu();
    }
    private void summary() {
        if(summaryRequest!=null)return;
        Selection target=new Selection();summaryRequest=target;refreshMenuState();
        final boolean visual=LabConfig.prefs(activity).getBoolean(LabSummaryWindow.SCREENSHOTS,false);
        Runnable finished=()->{if(summaryRequest==target){summaryRequest=null;refreshMenuState();}};
        Lab.current(activity,r->{
            if(target.matches(r)&&target.active()){
                if(LabSummaryWindow.tryShowForPlayback(activity,r,visual))closeMenu();
                else LabUi.notice(activity,"暂时无法打开总结，请重试");
            }
            finished.run();
        },finished);
    }
    private void toggleMenu() { if(menu==null)rebuildMenu();else closeMenu(); }
    private void removeMenuShield() { if(menuShield!=null){host.removeView(menuShield);menuShield=null;} }
    private void closeMenu() {
        menuSession++;menuSuspended=false;
        Dialog open=menu;menu=null;menuGrid=null;menuTools=null;screenshotOption=null;
        removeBlurListener();removeMenuShield();
        if(open!=null){open.dismiss();LabPanels.changed(activity);}
        updateTasks();
    }
    private void suspendMenu(Selection target) {
        if(!target.active()||menu==null)return;
        menuSuspended=true;menu.hide();
        if(menuShield!=null)menuShield.setVisibility(View.GONE);
    }
    private void restoreMenu(Selection target) {
        if(!menuSuspended||menu==null||!target.active())return;
        menuSuspended=false;
        if(menuShield!=null)menuShield.setVisibility(View.VISIBLE);
        refreshMenuState();menu.show();
    }
    private void refreshMenuState() {
        if(menu==null||menuSuspended||screenshotOption==null)return;
        if(!menuState.equals(menuState())){rebuildMenu();return;}
        boolean locked=record!=null&&!LabJobs.canSummarize(record);
        screenshotOption.setEnabled(!locked);
        screenshotOption.setText(locked?"附带视频截图（当前任务选项已固定）":"附带视频截图");
    }
    private boolean hasSummary() {
        return record!=null&&(!record.summary.trim().isEmpty()||!record.visualSummary.trim().isEmpty());
    }
    private String menuState() {
        return (record!=null&&record.favorite)+":"+offline+":"+hasSummary()+":"
                +LabMenuItems.read(activity).toString()+":"+(record!=null&&record.bilingualComplete())+":"+(record!=null&&record.hasSubtitles())+":"+subtitles.isVisible()+":"
                +(record!=null&&LabJobs.busy(record))+":"+(record==null?"":LabJobs.kind(record))+":"
                +(favoriteRequest!=null)+":"+(captionRequest!=null)+":"+(downloadRequest!=null)+":"+(summaryRequest!=null)+":"+LabJobs.activity(LabPlayback.scope());
    }
    private void rebuildMenu() {
        if(menuSuspended||activity.isFinishing()||activity.isDestroyed()||host.getWidth()==0)return;
        ArrayList<String> icons=new ArrayList<>(),labels=new ArrayList<>();ArrayList<Runnable> actions=new ArrayList<>();
        boolean busy=record!=null&&LabJobs.busy(record);
        boolean locked=record!=null&&!LabJobs.canSummarize(record);
        String captions=record!=null&&record.bilingualComplete()?(subtitles.isVisible()?"隐藏字幕":"显示字幕"):
                record!=null&&record.hasSubtitles()?"继续生成字幕":"生成双语字幕";
        boolean complete=record!=null&&record.bilingualComplete();
        boolean captionBusy=busy&&!complete;
        if(captionBusy)captions="subtitles".equals(LabJobs.kind(record))?"字幕生成中":"视频处理中";
        else if(captionRequest!=null)captions="正在读取字幕";
        tile(icons,labels,actions,"captions",captions,this::captions);
        tile(icons,labels,actions,"article",summaryRequest!=null?"正在读取总结":hasSummary()?"已有 AI 总结":"AI 总结",this::summary);
        tile(icons,labels,actions,record!=null&&record.favorite?"star":"star_outline",favoriteRequest!=null?"正在保存收藏":record!=null&&record.favorite?"取消收藏":"加入收藏",this::favorite);
        tile(icons,labels,actions,"download",downloadRequest!=null?"正在检查文件":offline?"查看离线视频":busy&&"download".equals(LabJobs.kind(record))?"离线保存中":"离线保存",this::download);
        tile(icons,labels,actions,"folder","我的资料库",()->openPage("library"));
        tile(icons,labels,actions,"tune","实验设置",()->openPage("settings"));
        tile(icons,labels,actions,"key","API 管理",()->openPage("api"));
        tile(icons,labels,actions,"captions","字幕设置",()->openPage("subtitles"));
        tile(icons,labels,actions,"palette","浮球与小窗",()->openPage("appearance"));
        LabMenuAppearance appearance=LabMenuAppearance.read(activity);
        int ink=appearance.inkColor();
        boolean light=ink==LabUi.INK;
        int[] colors={ink,hasSummary()?(light?0xFF7151B8:0xFFBCA4EF):ink,
                record!=null&&record.favorite?(light?0xFFA66B00:0xFFFFCE63):ink,
                offline?(light?0xFF2468B4:0xFF82BAFF):ink,ink,ink,ink,ink,ink};
        ArrayList<String> selectedIcons=new ArrayList<>(),selectedLabels=new ArrayList<>();
        ArrayList<Runnable> selectedActions=new ArrayList<>();
        java.util.List<LabMenuItems.Tool> selected=LabMenuItems.read(activity);
        int[] selectedColors=new int[selected.size()+2];
        boolean[] available={captionRequest==null&&!captionBusy,summaryRequest==null,favoriteRequest==null,
                downloadRequest==null&&(offline||!busy),true,true,true,true,true};
        boolean[] selectedEnabled=new boolean[selected.size()+2];
        for(int i=0;i<selected.size();i++){
            int index=selected.get(i).ordinal();
            selectedIcons.add(icons.get(index));selectedLabels.add(labels.get(index));selectedActions.add(actions.get(index));
            selectedColors[i]=colors[index];selectedEnabled[i]=available[index];
        }
        tile(selectedIcons,selectedLabels,selectedActions,"list","任务 · "+LabJobs.activity(LabPlayback.scope()),()->openPage("tasks"));
        selectedColors[selected.size()]=ink;
        selectedEnabled[selected.size()]=true;
        tile(selectedIcons,selectedLabels,selectedActions,"edit","编辑菜单",()->openPage("menu_tools"));
        selectedColors[selected.size()+1]=ink;
        selectedEnabled[selected.size()+1]=true;
        menuState=menuState();
        if(menuGrid!=null&&selected.equals(menuTools)){
            LabMenuView.update(menuGrid,selectedIcons.toArray(new String[0]),selectedLabels.toArray(new String[0]),selectedColors,selectedEnabled);
            screenshotOption.setEnabled(!locked);
            screenshotOption.setText(locked?"附带视频截图（当前任务选项已固定）":"附带视频截图");
            return;
        }
        android.widget.CheckBox screenshots=new android.widget.CheckBox(activity);
        screenshotOption=screenshots;
        screenshots.setText(locked?"附带视频截图（当前任务选项已固定）":"附带视频截图");
        screenshots.setChecked(LabConfig.prefs(activity).getBoolean(LabSummaryWindow.SCREENSHOTS,false));
        screenshots.setEnabled(!locked);
        screenshots.setOnCheckedChangeListener((button,checked)->LabConfig.prefs(activity).edit().putBoolean(LabSummaryWindow.SCREENSHOTS,checked).apply());
        View grid=LabMenuView.create(activity,appearance,selectedIcons.toArray(new String[0]),selectedLabels.toArray(new String[0]),selectedActions.toArray(new Runnable[0]),screenshots,selectedColors);
        menuGrid=grid;menuTools=new ArrayList<>(selected);
        LabMenuView.update(grid,selectedIcons.toArray(new String[0]),selectedLabels.toArray(new String[0]),selectedColors,selectedEnabled);
        android.graphics.Rect visible=new android.graphics.Rect();host.getWindowVisibleDisplayFrame(visible);
        int inset=LabUi.dp(activity,8),width=Math.max(1,Math.min(LabMenuView.preferredWidth(activity,appearance),visible.width()-2*inset));
        grid.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        int height=Math.max(1,Math.min(grid.getMeasuredHeight(),visible.height()-2*inset));
        ScrollView scroll=new ScrollView(activity);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(false);
        scroll.setBackground(LabUi.background(activity,0,appearance.cornerRadiusDp*appearance.scale()));scroll.setClipToOutline(true);scroll.addView(grid);
        Dialog dialog=menu;
        if(dialog==null){
            menuShield=new View(activity);menuShield.setClickable(true);menuShield.setOnClickListener(v->closeMenu());
            host.addView(menuShield,new FrameLayout.LayoutParams(-1,-1));
            dialog=new Dialog(activity,android.R.style.Theme_Material_Light_Dialog_NoActionBar);
            dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setCanceledOnTouchOutside(true);
            Dialog opened=dialog;
            dialog.setOnDismissListener(ignored->{if(menu==opened)closeMenu();});
            menu=dialog;
        }
        dialog.setContentView(scroll);Window window=dialog.getWindow();
        if(window==null){closeMenu();return;}
        window.setBackgroundDrawable(new ColorDrawable(0));window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        if(Build.VERSION.SDK_INT>=29)window.getDecorView().setForceDarkAllowed(false);
        applyBackdrop(window,appearance);
        if(!dialog.isShowing())dialog.show();
        if(Build.VERSION.SDK_INT>=31&&blurListener==null){
            Dialog opened=dialog;
            blurListener=enabled->{if(menu==opened)applyBackdrop(window,LabMenuAppearance.read(activity));};
            try{activity.getSystemService(WindowManager.class).addCrossWindowBlurEnabledListener(activity.getMainExecutor(),blurListener);}
            catch(RuntimeException unavailable){blurListener=null;}
        }
        window.getDecorView().setPadding(0,0,0,0);window.setLayout(width,height);
        int[] location=new int[2];bubble.getLocationOnScreen(location);
        WindowManager.LayoutParams params=window.getAttributes();params.gravity=Gravity.TOP|Gravity.LEFT;
        params.x=Math.max(inset,Math.min(visible.width()-width-inset,location[0]-visible.left+(location[0]<visible.centerX()?bubble.getWidth()+inset:-width-inset)));
        params.y=Math.max(inset,Math.min(visible.height()-height-inset,location[1]-visible.top-LabUi.dp(activity,50)));
        window.setAttributes(params);updateTasks();LabPanels.changed(activity);
    }
    private static void tile(ArrayList<String> icons,ArrayList<String> labels,ArrayList<Runnable> actions,String icon,String label,Runnable action){
        icons.add(icon);labels.add(label);actions.add(action);
    }
    private void captions(){
        if(captionRequest!=null)return;
        Selection target=new Selection();captionRequest=target;refreshMenuState();
        Runnable finished=()->{
            if(captionRequest==target){captionRequest=null;refreshMenuState();}
            restoreMenu(target);
        };
        Lab.current(activity,r->{
            if(!target.matches(r)||!target.active()){finished.run();return;}
            record=r;
            if(r.bilingualComplete()){
                boolean show=!subtitles.isVisible();CAPTIONS.set(activity,selectedKey,show);
                if(show)subtitles.restore();renderSubtitles();finished.run();
            } else if(LabJobs.busy(r)) {
                LabUi.notice(activity,"此视频正在处理，请稍后重试");finished.run();
            } else Lab.confirmAi(activity,r,()->{
                if(!target.matches(r)||!target.active())return;
                if(LabJobs.busy(r)){LabUi.notice(activity,"此视频正在处理，请稍后重试");return;}
                CAPTIONS.set(activity,selectedKey,true);subtitles.restore();
                captionJob=r.key();LabJobs.generate(activity,r);LabUi.notice(activity,LabJobs.status(r));load();
            },target::active,()->suspendMenu(target),finished);
        },finished);
    }
    private void applyBackdrop(Window window,LabMenuAppearance appearance){
        boolean blur=false;
        if(Build.VERSION.SDK_INT>=31){
            try{
                WindowManager manager=(WindowManager)activity.getSystemService(Context.WINDOW_SERVICE);
                blur=manager!=null&&manager.isCrossWindowBlurEnabled();
                WindowManager.LayoutParams params=window.getAttributes();
                boolean active=blur&&appearance.blurStrength>0;
                if(active)params.flags|=WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                else params.flags&=~WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
                params.setBlurBehindRadius(active?Math.max(1,LabUi.dp(activity,appearance.blurRadiusDp())):0);
                window.setAttributes(params);
            }catch(RuntimeException unavailable){blur=false;window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);}
        }
        window.setDimAmount(appearance.effectiveDimPercent(blur)/100f);
    }
    private void removeBlurListener(){
        if(Build.VERSION.SDK_INT>=31&&blurListener!=null){
            try{activity.getSystemService(WindowManager.class).removeCrossWindowBlurEnabledListener(blurListener);}
            catch(RuntimeException ignored){}
        }
        blurListener=null;
    }
    private void favorite() {
        if(favoriteRequest!=null)return;
        Selection target=new Selection();favoriteRequest=target;refreshMenuState();
        Runnable finished=()->{if(favoriteRequest==target){favoriteRequest=null;refreshMenuState();}};
        Lab.current(activity,r->{
            if(!target.matches(r)){finished.run();return;}
            Context app=activity.getApplicationContext();
            if(!Lab.enqueue(()->{
                if(!target.sameVideo()){Lab.MAIN.post(finished);return;}
                try{LabRecord saved=LabStore.updateIfPresent(app,r.scope,r.id,v->v.favorite=!v.favorite);
                    Lab.MAIN.post(()->{
                        if(target.matches(saved)){
                            record=saved;LabUi.notice(activity,saved.favorite?"已加入实验室收藏":"已取消实验室收藏");
                        }
                        finished.run();
                    });
                }catch(Exception e){Lab.MAIN.post(()->{if(target.valid())LabUi.notice(activity,"无法更新收藏，请重试");finished.run();});}
            })){if(target.valid())LabUi.notice(activity,"操作较多，请稍后重试");finished.run();}
        },finished);
    }
    private void placeBubble() {
        if(dragging||bubble.getVisibility()!=View.VISIBLE||bubble.getWidth()<=0||bubble.getHeight()<=0||host.getWidth()<=0||host.getHeight()<=0)return;
        android.graphics.RectF bounds=bubbleBounds();
        float x=LabConfig.prefs(activity).getFloat("bubble_x",.78f),y=LabConfig.prefs(activity).getFloat("bubble_y",.4f);
        if(Float.isNaN(x)||Float.isInfinite(x))x=.78f;if(Float.isNaN(y)||Float.isInfinite(y))y=.4f;
        boolean relative=LabConfig.prefs(activity).getBoolean("bubble_position_v2",false);
        bubble.setX(clamp(relative?bounds.left+(bounds.right-bounds.left)*x:bounds.right*x,bounds.left,bounds.right));
        bubble.setY(clamp(relative?bounds.top+(bounds.bottom-bounds.top)*y:bounds.bottom*y,bounds.top,bounds.bottom));
    }
    private android.graphics.RectF bubbleBounds(){
        android.graphics.Rect visible=new android.graphics.Rect();host.getWindowVisibleDisplayFrame(visible);
        int[] location=new int[2];host.getLocationOnScreen(location);
        float maxX=Math.max(0,host.getWidth()-bubble.getWidth()),maxY=Math.max(0,host.getHeight()-bubble.getHeight());
        if(visible.width()<=0||visible.height()<=0)return new android.graphics.RectF(0,0,maxX,maxY);
        float left=clamp(visible.left-location[0],0,maxX),top=clamp(visible.top-location[1],0,maxY);
        float right=clamp(visible.right-location[0]-bubble.getWidth(),0,maxX);
        float bottom=clamp(visible.bottom-location[1]-bubble.getHeight(),0,maxY);
        return new android.graphics.RectF(left,top,Math.max(left,right),Math.max(top,bottom));
    }
    private static float clamp(float value,float min,float max){return Math.max(min,Math.min(max,value));}
    private void saveBubble(){
        android.graphics.RectF bounds=bubbleBounds();
        bubble.setX(clamp(bubble.getX(),bounds.left,bounds.right));
        bubble.setY(clamp(bubble.getY(),bounds.top,bounds.bottom));
        LabConfig.prefs(activity).edit().putFloat("bubble_x",(bubble.getX()-bounds.left)/Math.max(1,bounds.right-bounds.left))
                .putFloat("bubble_y",(bubble.getY()-bounds.top)/Math.max(1,bounds.bottom-bounds.top))
                .putBoolean("bubble_position_v2",true).apply();
    }
    private void installDrag() {
        final int slop=ViewConfiguration.get(activity).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener(){float dx,dy,x,y;boolean moved;
            @Override public boolean onTouch(View v,MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN){dx=event.getRawX();dy=event.getRawY();x=v.getX();y=v.getY();moved=false;dragging=true;return true;}
                if(event.getActionMasked()==MotionEvent.ACTION_MOVE){
                    float mx=event.getRawX()-dx,my=event.getRawY()-dy;if(!moved&&Math.hypot(mx,my)<slop)return true;moved=true;
                    android.graphics.RectF bounds=bubbleBounds();
                    v.setX(Math.max(bounds.left,Math.min(bounds.right,x+mx)));
                    v.setY(Math.max(bounds.top,Math.min(bounds.bottom,y+my)));return true;
                }
                if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL){
                    dragging=false;
                    if(moved)saveBubble();
                    else if(event.getActionMasked()==MotionEvent.ACTION_UP)v.performClick();
                    return true;
                }
                return false;
            }
        });
    }
}
