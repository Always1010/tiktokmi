package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Foreground-only application views; the host retains gestures outside their bounds. */
final class LabOverlay {
    private static LabOverlay current;
    private static final LabCaptionState CAPTIONS = new LabCaptionState();
    private final Activity activity;
    private final FrameLayout host;
    private final ImageButton bubble;
    private final LabSubtitleWindow subtitles;
    private final Runnable listener = this::load;
    private View menu;
    private String selectedKey = "";
    private LabRecord record;
    private long revision;
    private boolean loading, reload;

    private LabOverlay(Activity a, ViewGroup decor) {
        activity=a; host=new FrameLayout(a); host.setClipChildren(false);
        host.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        decor.addView(host,new ViewGroup.LayoutParams(-1,-1));
        bubble=LabUi.icon(a,"language","打开 Mi 实验室",this::toggleMenu);
        GradientDrawable background=LabUi.background(a,LabUi.DARK,18);
        background.setStroke(LabUi.dp(a,1),0xFF454545); bubble.setBackground(background);
        bubble.setElevation(LabUi.dp(a,5));
        FrameLayout.LayoutParams size=new FrameLayout.LayoutParams(LabUi.dp(a,46),LabUi.dp(a,46));
        host.addView(bubble,size); installDrag();
        subtitles=new LabSubtitleWindow(a,host,()->CAPTIONS.set(selectedKey,false));
        host.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{ if(r-l!=or-ol||b-t!=ob-ot){placeBubble();placeMenu();} });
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
        LabJobs.removeListener(old.listener);old.subtitles.hide();
        if(old.host.getParent() instanceof ViewGroup)((ViewGroup)old.host.getParent()).removeView(old.host);
    }
    static void accountChanged() {
        CAPTIONS.clear();
        if(current==null)return;
        current.revision++;current.selectedKey="";current.record=null;
        current.closeMenu();current.subtitles.hide();current.update();
    }
    static void playbackChanged() {
        CAPTIONS.select(LabPlayback.id().isEmpty()?"":LabPlayback.scope()+":"+LabPlayback.id());
        try{if(current!=null)current.update();}
        catch(RuntimeException unavailable){detach(null);}
    }

    private void update() {
        if(current!=this||activity.isFinishing())return;
        boolean visible=Lab.enabled()&&LabPlayback.visible(activity);
        bubble.setVisibility(visible?View.VISIBLE:View.GONE);
        if(!visible){closeMenu();subtitles.hide();return;}
        String key=LabPlayback.scope()+":"+LabPlayback.id();
        CAPTIONS.select(key);
        if(!key.equals(selectedKey)){
            revision++;selectedKey=key;record=null;closeMenu();subtitles.hide();subtitles.restore();load();
        }
        renderSubtitles();
    }
    private void renderSubtitles() {
        boolean wanted=CAPTIONS.wanted(selectedKey,LabConfig.autoCaptions(activity));
        if(record==null||!record.scope.equals(LabPlayback.scope())||!record.key().equals(selectedKey)||!record.hasSubtitles()||!wanted||!LabPlayback.visible(activity)){subtitles.hide();return;}
        subtitles.render(record,LabPlayback.position(),record.durationMs>0?record.durationMs:LabPlayback.duration(),LabPlayback.playing());
    }
    private void load() {
        if(current!=this||selectedKey.isEmpty())return;
        if(loading){reload=true;return;}
        loading=true;long token=revision;String scope=LabPlayback.scope(),id=LabPlayback.id();Context app=activity.getApplicationContext();
        LabRecord fresh=LabPlayback.snapshot();
        Lab.io(()->{
            LabRecord loaded=null;
            try{loaded=LabStore.get(app,scope,id);if(loaded!=null&&fresh!=null&&fresh.key().equals(loaded.key()))loaded=LabStore.remember(app,fresh);}catch(Exception ignored){}
            LabRecord result=loaded;
            Lab.MAIN.post(()->{
                loading=false;
                if(current!=this)return;
                if(token==revision&&scope.equals(LabPlayback.scope())&&id.equals(LabPlayback.id())){record=result;renderSubtitles();if(menu!=null)rebuildMenu();}
                if(reload||token!=revision){reload=false;load();}
            });
        });
    }
    private void toggleMenu() { if(menu==null)rebuildMenu();else closeMenu(); }
    private void closeMenu() { if(menu!=null){host.removeView(menu);menu=null;}bubble.setContentDescription("打开 Mi 实验室"); }
    private void rebuildMenu() {
        closeMenu();
        LinearLayout card=LabUi.column(activity);
        card.setPadding(LabUi.dp(activity,14),LabUi.dp(activity,10),LabUi.dp(activity,14),LabUi.dp(activity,7));
        GradientDrawable back=LabUi.background(activity,0xF51A1A1A,18);back.setStroke(LabUi.dp(activity,1),0xFF3D3D3D);
        card.setBackground(back);card.setElevation(LabUi.dp(activity,9));
        LinearLayout heading=LabUi.row(activity);
        TextView title=LabUi.text(activity,"Mi 实验室",16,-1);
        heading.addView(title,new LinearLayout.LayoutParams(0,-2,1));heading.addView(LabUi.icon(activity,"close","收起菜单",this::closeMenu));card.addView(heading);
        LabRecord metadata=record!=null?record:LabPlayback.snapshot();
        if(metadata!=null){
            TextView source=LabUi.text(activity,metadata.title,12,0xFFAAAAAA);source.setMaxLines(2);
            source.setPadding(LabUi.dp(activity,4),0,LabUi.dp(activity,4),LabUi.dp(activity,11));card.addView(source);
        }
        card.addView(darkLine());
        boolean busy=record!=null&&LabJobs.busy(record);
        card.addView(LabUi.item(activity,"captions",record!=null&&record.hasSubtitles()?"查看字幕":"生成字幕",busy?LabJobs.status(record):null,true,()->{
            closeMenu();Lab.current(activity,r->{
                boolean same=current==this&&r.key().equals(selectedKey);
                if(same)record=r;
                if(r.bilingualComplete()){if(same){CAPTIONS.set(selectedKey,true);subtitles.restore();renderSubtitles();}}
                else Lab.confirmAi(activity,r,()->{
                    if(current==this&&r.key().equals(selectedKey)){CAPTIONS.set(selectedKey,true);subtitles.restore();}
                    LabJobs.generate(activity,r);load();
                });
            });
        }));
        card.addView(LabUi.item(activity,"article","AI 解读",null,true,()->{closeMenu();Lab.current(activity,r->Lab.open(activity,"ai",r));}));
        card.addView(LabUi.item(activity,"star",record!=null&&record.favorite?"已收藏":"加入收藏",null,true,this::favorite));
        card.addView(LabUi.item(activity,"download","离线保存",null,true,()->{closeMenu();Lab.current(activity,r->{LabJobs.download(activity,r);LabUi.notice(activity,"已加入下载任务");load();});}));
        if(record!=null&&record.hasSubtitles()){
            card.addView(LabUi.item(activity,"captions",subtitles.isVisible()?"隐藏字幕":"显示字幕",null,true,()->{
                boolean show=!subtitles.isVisible();CAPTIONS.set(selectedKey,show);if(show)subtitles.restore();renderSubtitles();closeMenu();
            }));
        }
        if(busy)card.addView(LabUi.item(activity,"close","取消当前任务",null,true,()->{LabJobs.cancel(record);closeMenu();}));
        card.addView(darkLine());
        LinearLayout footer=LabUi.row(activity);
        LinearLayout library=LabUi.item(activity,"folder","我的资料库",null,true,()->{closeMenu();Lab.open(activity,"library",null);});
        footer.addView(library,new LinearLayout.LayoutParams(0,-2,1));
        footer.addView(LabUi.icon(activity,"tune","实验设置",()->{closeMenu();Lab.open(activity,"settings",null);}));card.addView(footer);
        menu=card;host.addView(menu,new FrameLayout.LayoutParams(Math.min(LabUi.dp(activity,292),host.getWidth()-LabUi.dp(activity,24)),-2));
        bubble.setContentDescription("收起 Mi 实验室");bubble.bringToFront();menu.post(this::placeMenu);
    }
    private View darkLine() {
        View line=LabUi.line(activity);line.setBackgroundColor(0xFF333333);return line;
    }
    private void favorite() {
        closeMenu();Lab.current(activity,r->{
            Context app=activity.getApplicationContext();
            Lab.io(()->{
                try{LabRecord saved=LabStore.update(app,r.scope,r.id,v->v.favorite=!v.favorite);
                    Lab.MAIN.post(()->{if(current==this&&saved.scope.equals(LabPlayback.scope())){LabUi.notice(activity,saved.favorite?"已加入实验室收藏":"已取消实验室收藏");load();}});
                }catch(Exception e){Lab.MAIN.post(()->LabUi.notice(activity,"无法更新收藏，请重试"));}
            });
        });
    }
    private void placeBubble() {
        if(host.getWidth()<=0||host.getHeight()<=0)return;
        float maxX=Math.max(0,host.getWidth()-bubble.getWidth()-LabUi.dp(activity,8));
        float maxY=Math.max(0,host.getHeight()-bubble.getHeight()-LabUi.dp(activity,32));
        float x=LabConfig.prefs(activity).getFloat("bubble_x",.96f),y=LabConfig.prefs(activity).getFloat("bubble_y",.4f);
        if(Float.isNaN(x)||Float.isInfinite(x))x=.96f;if(Float.isNaN(y)||Float.isInfinite(y))y=.4f;
        bubble.setX(Math.max(LabUi.dp(activity,4),Math.min(maxX,maxX*x)));
        bubble.setY(Math.max(LabUi.dp(activity,32),Math.min(maxY,maxY*y)));
    }
    private void placeMenu() {
        if(menu==null)return;
        int inset=LabUi.dp(activity,12),top=LabUi.dp(activity,32);
        float x=bubble.getX()>host.getWidth()/2f?bubble.getX()-menu.getWidth()-LabUi.dp(activity,7):bubble.getX()+bubble.getWidth()+LabUi.dp(activity,7);
        menu.setX(Math.max(inset,Math.min(host.getWidth()-menu.getWidth()-inset,x)));
        menu.setY(Math.max(top,Math.min(host.getHeight()-menu.getHeight()-LabUi.dp(activity,26),bubble.getY()-LabUi.dp(activity,150))));
    }
    private void installDrag() {
        final int slop=ViewConfiguration.get(activity).getScaledTouchSlop();
        bubble.setOnTouchListener(new View.OnTouchListener(){float dx,dy,x,y;boolean moved;
            @Override public boolean onTouch(View v,MotionEvent event){
                if(event.getActionMasked()==MotionEvent.ACTION_DOWN){dx=event.getRawX();dy=event.getRawY();x=v.getX();y=v.getY();moved=false;return true;}
                if(event.getActionMasked()==MotionEvent.ACTION_MOVE){
                    float mx=event.getRawX()-dx,my=event.getRawY()-dy;if(!moved&&Math.hypot(mx,my)<slop)return true;moved=true;
                    v.setX(Math.max(LabUi.dp(activity,4),Math.min(host.getWidth()-v.getWidth()-LabUi.dp(activity,4),x+mx)));
                    v.setY(Math.max(LabUi.dp(activity,32),Math.min(host.getHeight()-v.getHeight()-LabUi.dp(activity,26),y+my)));placeMenu();return true;
                }
                if(event.getActionMasked()==MotionEvent.ACTION_UP){
                    if(!moved)v.performClick();
                    else LabConfig.prefs(activity).edit().putFloat("bubble_x",v.getX()/Math.max(1,host.getWidth()-v.getWidth()-LabUi.dp(activity,8)))
                            .putFloat("bubble_y",v.getY()/Math.max(1,host.getHeight()-v.getHeight()-LabUi.dp(activity,32))).apply();
                    return true;
                }
                return event.getActionMasked()==MotionEvent.ACTION_CANCEL;
            }
        });
    }
}
