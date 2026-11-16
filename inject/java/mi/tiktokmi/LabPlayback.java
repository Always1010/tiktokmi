package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;

/** Selected-video playback observation independent of visual effects and prefetch. */
public final class LabPlayback {
    private static WeakReference<Object> controller = new WeakReference<>(null);
    private static WeakReference<Object> selected = new WeakReference<>(null);
    private static WeakReference<View> cell = new WeakReference<>(null);
    private static String id = "";
    private static boolean playing;
    private static long lastEvent;
    private LabPlayback() {}
    private static boolean observing() { return Lab.enabled() || LabNativeLibrary.owns(Watch.here()); }

    static String scope() {
        String value = Account.identityKnown()?Account.liveId():Account.id();
        return value != null && value.matches("[0-9]{1,24}") ? value : "guest";
    }
    static void clear() {
        id=""; playing=false; lastEvent=0; controller=new WeakReference<>(null);
        selected=new WeakReference<>(null); cell=new WeakReference<>(null);
    }
    static void seed(Activity activity){
        if(!observing())return;
        Object post=VideoActions.downloadPost(activity);String next=NativeRead.aid(post);
        if(next.isEmpty()||next.equals(id)&&selected.get()!=null)return;
        id=next;selected=new WeakReference<>(post);controller=new WeakReference<>(null);
        cell=new WeakReference<>(null);playing=false;lastEvent=0;
    }
    static void selected(Object holder, Object post) {
        if (!observing()) return;
        if (Looper.myLooper()!=Looper.getMainLooper()) { Lab.MAIN.post(()->selected(holder,post)); return; }
        Object content=holder instanceof View?holder:NativeRead.get(holder,"getContentView");
        if (!(content instanceof View)) return;
        String next=NativeRead.aid(post);
        if(next.isEmpty())return;
        boolean replaced=!next.equals(id)||cell.get()!=content;
        selected=new WeakReference<>(post); cell=new WeakReference<>((View)content);
        if(replaced) { id=next; playing=false; lastEvent=0; controller=new WeakReference<>(null); }
        LabOverlay.playbackChanged();
    }
    public static void event(Object owner, String eventId, boolean resumed) {
        if (!observing() || eventId==null || eventId.isEmpty()) return;
        if (Looper.myLooper()!=Looper.getMainLooper()) { Lab.MAIN.post(()->event(owner,eventId,resumed)); return; }
        long now=SystemClock.uptimeMillis();
        if(!resumed && controller.get()==owner && eventId.equals(id) && now-lastEvent<120)return;
        Object post=NativeRead.get(owner,"LLJJJIL");
        if(!eventId.equals(NativeRead.aid(post)))return;
        View rendered=playerView(owner);Activity foreground=Watch.here();
        if(rendered!=null&&foreground!=null&&(rendered.getRootView()!=foreground.getWindow().getDecorView()||!onScreen(rendered)))return;
        // Some feed cards have no VideoDescAssem selection callback. Recover from
        // the native panel's current holder, never from a prefetched player alone.
        if(!eventId.equals(id)||!onScreen(cell.get()))recoverSelection(owner,post,eventId);
        Object visible=VideoActions.downloadPost();
        if(visible!=null && !eventId.equals(NativeRead.aid(visible)))return;
        View selectedCell=cell.get();
        if(selected.get()!=null&&(selectedCell==null||selectedCell.isShown()&&selectedCell.isAttachedToWindow())
                &&!eventId.equals(NativeRead.aid(selected.get())))return;
        id=eventId; selected=new WeakReference<>(post); controller=new WeakReference<>(owner); playing=true;lastEvent=now;
        LabNativeLibrary.progress(owner, eventId);
        LabOverlay.playbackChanged();
    }
    private static void recoverSelection(Object owner,Object post,String eventId) {
        if(!"47.2.41".equals(Version.TIKTOK))return;
        Object holder=NativeRead.get(owner,"LLLILZ");
        if(!eventId.equals(NativeRead.aid(NativeRead.get(holder,"getAweme"))))return;
        Object manager=NativeRead.get(owner,"getPlayerManager");
        if(!eventId.equals(NativeRead.string(NativeRead.get(manager,"LJLIIIL"))))return;
        View view=playerView(owner);Activity activity=Watch.here();
        if(view==null||activity==null||view.getRootView()!=activity.getWindow().getDecorView()||!onScreen(view))return;
        android.graphics.Rect frame=new android.graphics.Rect(),bounds=new android.graphics.Rect();
        view.getWindowVisibleDisplayFrame(frame);
        if(!view.getGlobalVisibleRect(bounds))return;
        int[] rootOnScreen=new int[2]; view.getRootView().getLocationOnScreen(rootOnScreen);
        if(!bounds.contains(frame.centerX()-rootOnScreen[0],frame.centerY()-rootOnScreen[1]))return;
        VideoActions.selected(view,post);
    }
    private static View playerView(Object owner) {
        if(!"47.2.41".equals(Version.TIKTOK))return null;
        Object holder=NativeRead.get(owner,"LLLILZ"),player=NativeRead.get(holder,"V");
        Object content=NativeRead.get(NativeRead.get(player,"getSurfaceHolder"),"getView");
        if(!(content instanceof View))content=NativeRead.get(player,"getVideoView");
        if(!(content instanceof View))content=NativeRead.get(NativeRead.get(holder,"Q3"),"getVideoView");
        return content instanceof View?(View)content:null;
    }
    private static boolean onScreen(View view) {
        if(view==null||!view.isShown()||!view.isAttachedToWindow())return false;
        android.graphics.Rect bounds=new android.graphics.Rect();
        return view.getGlobalVisibleRect(bounds)&&bounds.width()>0&&bounds.height()>0;
    }
    public static void paused(Object owner,String eventId) {
        if(!observing())return;
        if(Looper.myLooper()!=Looper.getMainLooper()){Lab.MAIN.post(()->paused(owner,eventId));return;}
        if(controller.get()==owner && id.equals(eventId)){playing=false;LabOverlay.playbackChanged();}
    }
    static String id() { return id; }
    static boolean visible(Activity a) {
        Object post=VideoActions.downloadPost(a);
        if(post!=null)return NativeRead.aid(post).equals(id);
        View v=cell.get();
        return !id.isEmpty() && v!=null && v.isShown() && v.isAttachedToWindow() && v.getRootView()==a.getWindow().getDecorView();
    }
    private static Object manager() {
        Object owner=controller.get();
        if(owner!=null)return NativeRead.get(owner,"getPlayerManager");
        return id.equals(PlayerTools.aid())?PlayerTools.manager():null;
    }
    static long position() { return Math.max(0,NativeRead.number(NativeRead.get(manager(),"getCurrentPosition"))); }
    static long duration() { return Math.max(0,NativeRead.number(NativeRead.get(manager(),"getDuration"))); }
    static boolean playing() {
        Object actual=NativeRead.get(manager(),"isPlaying");
        return actual instanceof Boolean ? (Boolean)actual : playing;
    }
    static boolean matches(Activity activity, String expectedId) {
        return expectedId != null && expectedId.equals(id) && visible(activity) && ownedManager(expectedId) != null;
    }
    static boolean seek(String expectedId, long position) {
        Object m=ownedManager(expectedId);long length=duration();
        if(m==null||length<=0)return false;
        try { NativeRead.floating(m,"seek",PlayerTools.percent(Math.max(0,Math.min(length-1,position)),length)); return true; }
        catch(Exception ignored){return false;}
    }
    static boolean toggle(String expectedId) {
        Object m=ownedManager(expectedId);if(m==null)return false;
        if(!"47.2.41".equals(Version.TIKTOK))return false;
        // Verified native manager pause/resume operations for this host version.
        String method=playing()?"LIZ":"LJIILLIIL";
        try { Method found=m.getClass().getMethod(method); found.setAccessible(true); found.invoke(m); return true; }
        catch(Exception ignored){return false;}
    }
    private static Object ownedManager(String expectedId) {
        if(expectedId==null||!expectedId.equals(id))return null;
        Object owner=controller.get();
        if(owner!=null&&!expectedId.equals(NativeRead.aid(NativeRead.get(owner,"LLJJJIL"))))return null;
        if(owner==null&&!expectedId.equals(NativeRead.aid(selected.get())))return null;
        Object m=manager();
        if("47.2.41".equals(Version.TIKTOK)&&!expectedId.equals(NativeRead.string(NativeRead.get(m,"LJLIIIL"))))return null;
        return m;
    }
    static LabRecord snapshot() {
        Context c=Margy.context();if(c==null)return null;
        Object post=VideoActions.downloadPost();
        if(post==null)post=selected.get();
        String aid=NativeRead.aid(post);
        if(aid.isEmpty() || (!id.isEmpty()&&!aid.equals(id)) || SponsorBlock.photos(post))return null;
        Object video=NativeRead.get(post,"getVideo");if(video==null)return null;
        LabRecord r=new LabRecord();r.scope=scope();r.id=aid;
        r.title=NativeRead.string(NativeRead.get(post,"getDesc"));
        if(r.title.isEmpty())r.title="视频 "+aid;
        if(r.title.length()>2000)r.title=r.title.substring(0,2000);
        Object author=NativeRead.get(post,"getAuthor");r.author=NativeRead.string(NativeRead.get(author,"getUniqueId"));
        if(r.author.isEmpty())r.author=NativeRead.string(NativeRead.get(author,"getNickname"));
        r.shareUrl="https://www.tiktok.com/@"+android.net.Uri.encode(r.author)+"/video/"+aid;
        r.durationMs=NativeRead.number(NativeRead.get(video,"getDuration"));
        LinkedHashSet<String> addresses=new LinkedHashSet<>();
        for(String name:new String[]{"getPlayAddr","getDownloadNoWatermarkAddr","getDownloadAddr"})
            for(String address:DownloadQuality.all(NativeRead.get(video,name)))if(address.startsWith("https://"))addresses.add(address);
        r.sources.addAll(addresses);
        String cover=DownloadQuality.first(NativeRead.get(video,"getCover"));
        r.coverUrl=cover==null?"":cover;return r;
    }
}
