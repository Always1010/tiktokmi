package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Lifecycle and action boundary for the optional laboratory. */
final class Lab {
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor IO = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(64), task -> { Thread t = new Thread(task, "mi-lab-library"); t.setDaemon(true); return t; });
    private static volatile boolean enabled;
    private static final String NAVIGATION_TOKEN=java.util.UUID.randomUUID().toString();
    private Lab() {}
    static boolean enabled() { return enabled; }
    static void resumed(Activity a) {
        try {
            LabNativeLibrary.resumed(a);
            enabled = !Version.LITE && LabConfig.enabled(a);
            if (enabled && !(a instanceof LabActivity)) { LabPlayback.seed(a); LabOverlay.attach(a); }
            else LabOverlay.detach(null);
            if (enabled) LabSummaryWindow.restoreAfterReturn(a);
        } catch (RuntimeException ignored) { }
    }
    static void paused(Activity a) { LabInlineDialog.dismissAll(a); LabOverlay.detach(a); }
    static void accountChanged() {
        LabNativeLibrary.accountChanged();
        MAIN.post(() -> {
            LabPlayback.clear();Activity a=Watch.here();
            if(a!=null&&!(a instanceof LabActivity))LabPlayback.seed(a);
            LabOverlay.accountChanged();
            if(a!=null)LabPanels.accountChanged(a);
        });
    }
    static void refresh(Activity a) {
        enabled = !Version.LITE && LabConfig.enabled(a);
        if (!enabled) LabOverlay.detach(null);
        else if (!(a instanceof LabActivity)) { LabPlayback.seed(a); LabOverlay.attach(a); }
    }
    static void io(Runnable task) {
        enqueue(task);
    }
    static boolean enqueue(Runnable task) {
        try { IO.execute(() -> { try { task.run(); } catch (Exception ignored) { } }); return true; }
        catch (java.util.concurrent.RejectedExecutionException ignored) { return false; }
    }
    interface Loaded { void accept(LabRecord record); }
    static void current(Activity a, Loaded ready) {
        current(a, ready, () -> {});
    }
    static void current(Activity a, Loaded ready, Runnable failed) {
        LabRecord snapshot = LabPlayback.snapshot();
        if (snapshot == null) { LabUi.notice(a, "当前没有可处理的视频"); failed.run(); return; }
        WeakReference<Activity> weak = new WeakReference<>(a);
        Context app=a.getApplicationContext();
        final Object nativePost = VideoActions.downloadPost(a);
        final long nativeRevision = LabStore.coverRevision();
        if (!enqueue(() -> {
            try {
                if (!snapshot.scope.equals(LabPlayback.scope())) { MAIN.post(failed); return; }
                LabRecord record = LabStore.remember(app, snapshot, nativeRevision);
                if (record == null) { MAIN.post(failed); return; }
                LabNativeLibrary.capture(app, record, nativePost, nativeRevision);
                LabCovers.prefetch(app, record);
                MAIN.post(() -> { Activity owner=weak.get(); if(owner!=null&&!owner.isFinishing()&&!owner.isDestroyed()&&Watch.here()==owner&&record.scope.equals(LabPlayback.scope())&&nativeRevision==LabStore.coverRevision())ready.accept(record); else failed.run(); });
            } catch (Exception error) {
                MAIN.post(() -> { Activity owner=weak.get(); if(owner!=null&&!owner.isFinishing()&&!owner.isDestroyed()&&Watch.here()==owner&&snapshot.scope.equals(LabPlayback.scope()))LabUi.notice(owner,"无法保存资料，请检查存储空间"); failed.run(); });
            }
        })) { LabUi.notice(a, "后台任务较多，请稍后重试"); failed.run(); }
    }
    static void open(Activity a, String page, LabRecord record) { tryOpen(a,page,record); }
    static boolean tryOpen(Activity a, String page, LabRecord record) {
        if(a==null||a.isFinishing()||a.isDestroyed())return false;
        try {
            Intent intent = new Intent(a, LabActivity.class).putExtra("page", page).putExtra("mi_lab_navigation",NAVIGATION_TOKEN);
            if (record != null) intent.putExtra("scope", record.scope).putExtra("video_id", record.id);
            if (LabPlayback.visible(a) || LabPanels.shown(a)) {
                boolean opened = LabPanels.open(a, intent);
                if (!opened) LabUi.notice(a, "暂时无法打开，请返回视频后重试");
                return opened;
            }
            LabSummaryWindow.rememberForReturn(a);
            a.startActivity(intent);
            return true;
        } catch(RuntimeException unavailable) {
            LabUi.notice(a,"暂时无法打开，请返回视频后重试");
            return false;
        }
    }
    static boolean internalNavigation(Intent intent){return intent!=null&&NAVIGATION_TOKEN.equals(intent.getStringExtra("mi_lab_navigation"));}
    interface Guard { boolean active(); }
    static void confirmAi(Activity a, LabRecord record, Runnable action) {
        confirmAi(a, record, action, () -> true, () -> {}, () -> {});
    }
    static void confirmAi(Activity a, LabRecord record, Runnable action,
            Guard active, Runnable beforePrompt, Runnable finished) {
        if (record == null || !record.scope.equals(LabPlayback.scope()) || a.isFinishing() || a.isDestroyed() || !active.active()) { finished.run(); return; }
        boolean configured;
        try { configured=!LabConfig.key(a).isEmpty()&&!LabConfig.model(a).isEmpty(); }
        catch(RuntimeException unavailable){ configured=false; }
        if (configured && LabConfig.prefs(a).getBoolean("api_consent",false)) {
            try { action.run(); } finally { finished.run(); }
            return;
        }
        android.app.AlertDialog prompt;
        if (!configured) {
            prompt = LabUi.dialog(a,"配置 API").setMessage("请先在 API 管理中添加并选用一个配置，字幕和总结可以共用。")
                    .setPositiveButton("管理 API",(d,w)->{
                        if(record.scope.equals(LabPlayback.scope())&&!a.isFinishing()&&!a.isDestroyed()&&active.active())open(a,"api",null);
                    }).setNegativeButton("取消",null).create();
        } else prompt = LabUi.dialog(a,"使用 OpenAI 处理视频")
                .setMessage("会先生成或复用双语字幕。所需音频、字幕文字，以及你选择分析的画面会发送到 OpenAI，并产生 API 费用。")
                .setPositiveButton("继续",(d,w)->{
                    if (!record.scope.equals(LabPlayback.scope()) || a.isFinishing() || a.isDestroyed() || !active.active()) return;
                    LabConfig.prefs(a).edit().putBoolean("api_consent",true).apply(); action.run();
                })
                .setNegativeButton("取消",null).create();
        prompt.setOnDismissListener(d -> finished.run());
        beforePrompt.run();
        try { prompt.show(); }
        catch (RuntimeException unavailable) { finished.run(); LabUi.notice(a,"暂时无法打开确认，请重试"); }
    }
    static boolean anyBusy() { return LabJobs.anyBusy(); }
    static void openTikTok(Activity a) {
        if (!(a instanceof LabActivity) && LabPanels.shown(a)) { LabPanels.close(a); return; }
        try {
            Intent intent=new Intent().setClassName(a.getPackageName(),"com.ss.android.ugc.aweme.main.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            a.startActivity(intent);
            if (a instanceof LabActivity) a.finish();
        } catch(RuntimeException unavailable){LabUi.notice(a,"请从 TikTok Mi 图标打开视频");}
    }
}
