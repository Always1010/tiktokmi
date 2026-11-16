package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Bundle;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** A library supplies data to TikTok's own detail feed and media engine. */
public final class LabNativeLibrary {
    private static final String TOKEN = "mi_library_session";
    private static final long PREPARE_MS = 12000, START_MS = 10000;
    private static final AtomicLong requests = new AtomicLong();
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(1), r -> { Thread t = new Thread(r, "mi-library-play"); t.setDaemon(true); return t; });
    private static final ThreadPoolExecutor CANCEL = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(4), r -> { Thread t = new Thread(r, "mi-library-cancel"); t.setDaemon(true); return t; },
            new ThreadPoolExecutor.DiscardOldestPolicy());
    private static volatile Preparation preparation;
    private static volatile Session session;
    private static final java.util.LinkedHashSet<String> refresh = new java.util.LinkedHashSet<>();

    private static final class LocalSource {
        final File file;
        final Object address;
        LocalSource(File file, Object address) { this.file = file; this.address = address; }
    }
    private static final class Session {
        final String token = UUID.randomUUID().toString(), scope, selected;
        final Object model;
        final Map<Object, LocalSource> sources;
        final WeakReference<Activity> origin;
        volatile WeakReference<Activity> host = new WeakReference<>(null);
        volatile WeakReference<Object> component = new WeakReference<>(null);
        String seekId;
        long seekPosition;
        boolean sought;
        volatile boolean started, modelBound, operatorBound;
        volatile boolean entered;
        Runnable watchdog;
        Session(String scope, String selected, long position, Object model, Map<Object, LocalSource> sources, Activity origin) {
            this.scope = scope; this.selected = selected; this.seekId = selected; this.seekPosition = position;
            this.sought = position <= 0; this.model = model; this.sources = sources; this.origin = new WeakReference<>(origin);
        }
    }
    private static final class Preparation {
        final long ticket = requests.incrementAndGet(), revision = LabStore.coverRevision();
        final String scope;
        final WeakReference<Activity> origin;
        final Context app;
        final LinkedHashMap<String, LabRecord> queue;
        final String selected;
        final long position;
        AlertDialog loading;
        FutureTask<Void> task;
        Runnable timeout;
        volatile boolean cancelled;
        private Object call;
        Preparation(Activity activity, String scope, LinkedHashMap<String, LabRecord> queue, String selected, long position) {
            this.origin = new WeakReference<>(activity); this.app = activity.getApplicationContext(); this.scope = scope;
            this.queue = queue; this.selected = selected; this.position = Math.max(0, position);
        }
        boolean valid() { return !cancelled && requests.get() == ticket && scope.equals(LabPlayback.scope()) && revision == LabStore.coverRevision(); }
        synchronized boolean attach(Object value) {
            if (!valid()) { cancelCall(value); return false; }
            call = value; return true;
        }
        synchronized void detach(Object value) { if (call == value) call = null; }
        void cancel() {
            cancelled = true;
            requests.compareAndSet(ticket, ticket + 1);
            Object active; synchronized (this) { active = call; call = null; }
            if (active != null) cancelCall(active);
            if (task != null) { task.cancel(true); WORK.remove(task); }
            if (timeout != null) { Lab.MAIN.removeCallbacks(timeout); timeout = null; }
            if (preparation == this) preparation = null;
            AlertDialog dialog = loading; loading = null;
            if (dialog != null) try { dialog.dismiss(); } catch (RuntimeException ignored) { }
        }
    }
    private LabNativeLibrary() {}

    static void capture(Context context, LabRecord record, Object post, long revision) {
        if (post == null || !record.scope.equals(LabPlayback.scope()) || !record.id.equals(NativeRead.aid(post))) return;
        try { WORK.execute(() -> {
            if (revision != LabStore.coverRevision() || !record.scope.equals(LabPlayback.scope())) return;
            try { LabStore.saveNativePost(context, record.scope, record.id, NativeJson.encode(post), revision, Version.TIKTOK); }
            catch (Exception | StackOverflowError ignored) { }
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) { }
    }

    static void open(Activity activity, List<LabRecord> records, String selected, long position) {
        if (Version.LITE || !"47.2.41".equals(Version.TIKTOK)) {
            LabUi.notice(activity, "当前 TikTok 版本尚不支持资料库原生播放"); return;
        }
        String scope = LabPlayback.scope();
        LinkedHashMap<String, LabRecord> queue = new LinkedHashMap<>();
        for (LabRecord r : records) if (scope.equals(r.scope) && r.id.matches("[0-9]{1,24}")) {
            LabRecord identity = new LabRecord(); identity.id = r.id; identity.scope = r.scope; queue.put(r.id, identity);
        }
        if (!queue.containsKey(selected)) { LabUi.notice(activity, "视频不在当前资料列表中"); return; }
        Preparation old = preparation; if (old != null) old.cancel();
        Preparation next = new Preparation(activity, scope, queue, selected, position); preparation = next;
        next.loading = LabUi.dialog(activity, "打开视频").setMessage("正在准备所选视频…")
                .setNegativeButton("取消", (d, w) -> next.cancel()).create();
        next.loading.setOnCancelListener(d -> next.cancel()); next.loading.show();
        next.timeout = () -> {
            if (preparation != next) return;
            boolean visible = foreground(next); next.cancel();
            if (visible) LabUi.notice(activity, "视频准备超时，请检查网络后重试");
            Diary.note("library playback: preparation timed out");
        };
        Lab.MAIN.postDelayed(next.timeout, PREPARE_MS);
        next.task = new FutureTask<>(() -> { prepare(next); return null; });
        try { WORK.execute(next.task); }
        catch (java.util.concurrent.RejectedExecutionException busy) { next.cancel(); LabUi.notice(activity, "播放请求较多，请稍后重试"); }
    }
    private static boolean foreground(Preparation p) {
        Activity a = p.origin.get();
        return p.valid() && a != null && Watch.here() == a && !a.isFinishing() && !a.isDestroyed();
    }
    private static boolean playable(Object post, String id) { return id.equals(NativeRead.aid(post)) && NativeRead.get(post, "getVideo") != null; }
    private static Object cached(Context app, String scope, String id) {
        String json = LabStore.nativePost(app, scope, id, Version.TIKTOK);
        if (!json.isEmpty()) try { Object post = decode(json); if (playable(post, id)) return post; } catch (Exception | StackOverflowError ignored) { }
        return null;
    }
    private static void prepare(Preparation p) {
        Session ready = null; String error = "视频资料暂不可用，请联网后重试"; int skipped = 0;
        try {
            if (!p.valid()) return;
            LabRecord selected = LabStore.get(p.app, p.scope, p.selected);
            if (selected == null) { error = "资料已删除，请重新选择视频"; return; }
            Object chosen = cached(p.app, p.scope, p.selected);
            boolean expired; synchronized (refresh) { expired = refresh.contains(p.scope + ":" + p.selected); }
            if ((chosen == null || expired && !LabStore.offline(p.app, selected)) && connected(p.app)) {
                chosen = request(p);
                if (!p.valid()) return;
                if (playable(chosen, p.selected)) {
                    synchronized (refresh) { refresh.remove(p.scope + ":" + p.selected); }
                    capture(p.app, selected, chosen, p.revision);
                }
            }
            if (!playable(chosen, p.selected)) {
                if (LabStore.offline(p.app, selected)) error = "离线视频仍然保留，请联网补齐一次播放资料后重试";
                return;
            }
            List<Object> posts = new ArrayList<>(); Map<Object, LocalSource> local = new IdentityHashMap<>();
            // Other entries never add network requests to the selected video's critical path.
            for (LabRecord item : p.queue.values()) {
                if (!p.valid()) return;
                LabRecord stored = item.id.equals(p.selected) ? selected : LabStore.get(p.app, p.scope, item.id);
                Object post = item.id.equals(p.selected) ? chosen : cached(p.app, p.scope, item.id);
                if (stored == null || !playable(post, item.id)) { skipped++; continue; }
                File file = LabStore.existingVideo(p.app, stored);
                if (file != null && file.isFile() && file.length() > 0) {
                    Object video = NativeRead.get(post, "getVideo"); local.put(video, new LocalSource(file, address(video, item.id, file)));
                }
                posts.add(post);
            }
            if (!p.valid()) return;
            ready = new Session(p.scope, p.selected, p.position,
                    Class.forName("X.0lk4").getConstructor(List.class).newInstance(posts), local, p.origin.get());
        } catch (Exception | StackOverflowError failed) { Diary.note("library playback: preparation failed"); }
        finally {
            final Session result = ready; final String message = error; final int missing = skipped;
            Lab.MAIN.post(() -> {
                if (preparation != p) return;
                boolean valid = foreground(p); preparation = null; Lab.MAIN.removeCallbacks(p.timeout);
                try { p.loading.dismiss(); } catch (RuntimeException ignored) { }
                if (!valid) { p.cancel(); return; }
                Activity host = p.origin.get();
                if (result == null) { LabUi.notice(host, message); return; }
                route(host, result, missing);
            });
        }
    }
    /** Use the host's authenticated, cancellable call instead of its synchronous wrapper. */
    private static Object request(Preparation p) throws Exception {
        Class<?> api = Class.forName("com.ss.android.ugc.aweme.detail.api.DetailApi");
        Object service = api.getField("LIZIZ").get(null);
        Class<?> contract = Class.forName("com.ss.android.ugc.aweme.detail.api.DetailApi$IDetailApi");
        Object call = contract.getMethod("queryAweme", String.class, String.class, int.class, int.class, String.class,
                int.class, int.class, int.class, int.class).invoke(service, p.selected, "mi_library", 0, 0, null, 0, 0, 0, 0);
        if (!p.attach(call)) return null;
        try {
            Object response = Class.forName("X.0VW4").getMethod("execute").invoke(call);
            if (!p.valid()) return null;
            Object body = NativeRead.field(response, "LIZIZ");
            if (!(body instanceof String)) return null;
            org.json.JSONObject json = new org.json.JSONObject((String) body);
            if (json.optInt("status_code", 0) != 0) return null;
            org.json.JSONObject post = json.optJSONObject("aweme_detail");
            String detail = post == null ? json.optString("aweme_detail", "") : post.toString();
            if (detail.isEmpty()) return null;
            try {
                Object provider = Class.forName("X.03B3").getMethod("LIZ").invoke(null);
                Object gson = Class.forName("com.ss.android.ugc.aweme.utils.GsonProvider").getMethod("getGson").invoke(provider);
                return Class.forName("com.bytedance.mt.protector.impl.GsonProtectorUtils")
                        .getMethod("fromJson", Class.forName("com.google.gson.Gson"), String.class, Class.class)
                        .invoke(null, gson, detail, Class.forName("com.ss.android.ugc.aweme.feed.model.Aweme"));
            } catch (ReflectiveOperationException unavailable) { return decode(detail); }
        } finally { p.detach(call); }
    }
    private static void cancelCall(Object call) {
        CANCEL.execute(() -> { try { Class.forName("X.0VW4").getMethod("cancel").invoke(call); } catch (Exception ignored) { } });
    }
    private static void route(Activity origin, Session next, int skipped) {
        try {
            Bundle params = new Bundle(); params.putString("id", next.selected); params.putString("video_from", "from_no_request");
            params.putString("refer", "mi_library"); params.putString("enter_from", "mi_library"); params.putString(TOKEN, next.token);
            Object route = Class.forName("com.bytedance.router.SmartRouter").getMethod("buildRoute", Context.class, String.class)
                    .invoke(null, origin, "//aweme/detail");
            route.getClass().getMethod("withParam", Bundle.class).invoke(route, params);
            Session previous = session; session = next;
            if (previous != null && previous.watchdog != null) Lab.MAIN.removeCallbacks(previous.watchdog);
            next.watchdog = () -> {
                if (session == next && !next.started) fail(next, "视频页面未能加载，已返回资料库，请重试");
            };
            Lab.MAIN.postDelayed(next.watchdog, START_MS);
            route.getClass().getMethod("open").invoke(route);
            Diary.note("library playback: route opened");
            if (skipped > 0) LabUi.notice(origin, "已打开所选视频；另有 " + skipped + " 条资料需联网单独打开");
        } catch (Exception failed) { fail(next, "无法打开视频，请从资料库重试"); }
    }
    private static boolean connected(Context context) {
        try {
            ConnectivityManager service = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo network = service == null ? null : service.getActiveNetworkInfo();
            return network != null && network.isConnected();
        } catch (RuntimeException unknown) { return true; }
    }
    private static Object decode(String json) throws Exception { return NativeJson.decode(json, Class.forName("com.ss.android.ugc.aweme.feed.model.Aweme")); }
    private static Object address(Object video, String id, File file) throws Exception {
        Class<?> type = Class.forName("com.ss.android.ugc.aweme.feed.model.VideoUrlModel");
        Object address = type.getConstructor().newInstance();
        type.getMethod("setUrlList", List.class).invoke(address, Collections.singletonList(android.net.Uri.fromFile(file).toString()));
        type.getMethod("setUri", String.class).invoke(address, "mi-library-" + UUID.randomUUID());
        type.getMethod("setSourceId", String.class).invoke(address, id);
        type.getMethod("setDuration", double.class).invoke(address, (double) NativeRead.number(NativeRead.get(video, "getDuration")));
        for (String dimension : new String[]{"Width", "Height"})
            type.getMethod("set" + dimension, int.class).invoke(address, (int) NativeRead.number(NativeRead.get(video, "get" + dimension)));
        return address;
    }


    /** The host resolves SAF page arguments before falling back to Activity extras. */
    private static Intent navigation(Object component) {
        Object fragment = NativeRead.get(component, "getFragment");
        if (fragment != null) {
            try {
                Object intent = Class.forName("X.0WJt").getMethod("LJFF", Class.forName("androidx.fragment.app.Fragment")).invoke(null, fragment);
                if (intent instanceof Intent) return (Intent) intent;
            } catch (Exception ignored) { }
            Object args = NativeRead.get(fragment, "getArguments");
            if (args instanceof Bundle && (((Bundle) args).containsKey(TOKEN) || ((Bundle) args).containsKey("id")))
                return new Intent().putExtras((Bundle) args);
        }
        Object owner = NativeRead.field(component, "LLJZ");
        if (!(owner instanceof Activity)) owner = NativeRead.get(component, "getActivity");
        return owner instanceof Activity ? ((Activity) owner).getIntent() : null;
    }
    private static Activity owner(Object component) {
        Object owner = NativeRead.field(component, "LLJZ");
        if (!(owner instanceof Activity)) owner = NativeRead.get(component, "getActivity");
        return owner instanceof Activity ? (Activity) owner : null;
    }
    private static Session bind(Object component) {
        Intent intent = navigation(component); Session current = session; Activity host = owner(component);
        if (host == null || intent == null || current == null || !current.scope.equals(LabPlayback.scope())
                || !current.token.equals(intent.getStringExtra(TOKEN)) || !current.selected.equals(intent.getStringExtra("id"))) return null;
        current.host = new WeakReference<>(host); current.component = new WeakReference<>(component);
        return current;
    }
    public static Object model(Object component, Object original) {
        Session current = bind(component);
        if (current == null) return original;
        current.modelBound = true; Diary.note("library playback: page model bound"); return current.model;
    }
    /** The panel reads the global handoff again after the page creates its operator. */
    public static Object panelModel(Object panel, Object original) {
        Session current = session;
        if (current == null || !current.modelBound || !current.operatorBound) return original;
        Object component = current.component.get();
        if (component == null || NativeRead.field(component, "LLLILZ") != panel
                || !active(current, current.host.get())) return original;
        Diary.note("library playback: panel model bound");
        return current.model;
    }
    public static Object operator(Object component) {
        Session current = bind(component);
        if (current == null) {
            Intent intent = navigation(component); Activity activity = owner(component);
            if (activity != null && intent != null && intent.getStringExtra(TOKEN) != null) Lab.MAIN.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed() || Watch.here() != activity) return;
                Lab.open(activity, "library", null); LabUi.notice(activity, "播放会话已失效，请重新选择视频");
            });
            return null;
        }
        try {
            Object operator = Class.forName("X.0QMo").getConstructor(Class.forName("X.0sN6")).newInstance(current.model);
            current.operatorBound = true; Diary.note("library playback: operator bound"); return operator;
        } catch (Exception unavailable) { Lab.MAIN.post(() -> fail(current, "视频页面初始化失败，请重试")); return null; }
    }
    private static boolean active(Session current, Activity activity) {
        if (current == null || session != current || activity == null || current.host.get() != activity || !current.scope.equals(LabPlayback.scope())
                || activity.isFinishing() || activity.isDestroyed()) return false;
        Object component = current.component.get(); if (component == null) return false;
        Intent intent = navigation(component);
        Object fragment = NativeRead.get(component, "getFragment");
        if (fragment != null && (Boolean.TRUE.equals(NativeRead.get(fragment, "isRemoving"))
                || Boolean.TRUE.equals(NativeRead.get(fragment, "isDetached")))) return false;
        if (current.started && fragment != null && Boolean.FALSE.equals(NativeRead.get(fragment, "isVisible"))) return false;
        return intent != null && current.token.equals(intent.getStringExtra(TOKEN));
    }
    /** Only this page's cloned video models resolve to its private local media. */
    public static Object source(Object video) {
        Session current = session; Activity host = current == null ? null : current.host.get();
        if (!active(current, host)) return null;
        Activity foreground = Watch.here();
        if (foreground != null && foreground != host && (current.entered || foreground != current.origin.get())) return null;
        LocalSource source = current.sources.get(video);
        return source != null && source.file.isFile() && source.file.length() > 0 ? source.address : null;
    }
    static boolean owns(Activity activity) { return active(session, activity); }
    static void resumed(Activity activity) { Session current = session; if (active(current, activity)) current.entered = true; }
    static boolean returnTo(Activity activity, String id, long position) {
        Session current = session; Activity target = current == null ? null : current.host.get();
        if (!active(current, target) || !LabPlayback.visible(target) || !LabPlayback.seek(id, position)) return false;
        current.seekId = id; current.seekPosition = Math.max(0, position); current.sought = false;
        if (activity == target) { if (LabPanels.shown(target)) LabPanels.close(target); return true; }
        try {
            Intent intent = new Intent(target.getIntent()).setClass(activity, target.getClass());
            activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); return true;
        } catch (RuntimeException ignored) { return false; }
    }
    static void progress(Object controller, String id) {
        Session current = session;
        if (!active(current, Watch.here())) return;
        if (!current.started && current.selected.equals(id) && current.modelBound && current.operatorBound) {
            current.started = true; Lab.MAIN.removeCallbacks(current.watchdog); Diary.note("library playback: selected video playing");
        }
        if (!current.sought && current.seekId.equals(id) && LabPlayback.seek(id, current.seekPosition)) current.sought = true;
    }
    private static void fail(Session current, String message) {
        if (session != current) return;
        session = null; if (current.watchdog != null) Lab.MAIN.removeCallbacks(current.watchdog);
        Diary.note("library playback: page failed before playback");
        if (!current.started && current.modelBound && current.operatorBound) synchronized (refresh) {
            refresh.add(current.scope + ":" + current.selected);
            while (refresh.size() > 64) refresh.remove(refresh.iterator().next());
        }
        if (!current.scope.equals(LabPlayback.scope())) return;
        Activity host = current.host.get(), origin = current.origin.get(), foreground = Watch.here();
        if (host == null && foreground != null && foreground.getIntent() != null
                && current.token.equals(foreground.getIntent().getStringExtra(TOKEN))) host = foreground;
        if (foreground != origin && foreground != host) return;
        Object component = current.component.get(), fragment = component == null ? null : NativeRead.get(component, "getFragment");
        if (fragment != null && Boolean.FALSE.equals(NativeRead.get(fragment, "isVisible"))) return;
        boolean closed = false;
        if (fragment != null) try {
            Object root = Class.forName("X.0Obb").getMethod("LIZJ", Class.forName("androidx.fragment.app.Fragment")).invoke(null, fragment);
            if (root != null && root.getClass().getName().contains("DetailSafRootFragment")) { root.getClass().getMethod("finish").invoke(root); closed = true; }
        } catch (Exception ignored) { }
        if (!closed && host != null && host != origin) host.finish();
        Activity target = origin != null && !origin.isDestroyed() && !origin.isFinishing() ? origin : foreground;
        if (target != null && !target.isDestroyed() && !target.isFinishing()) {
            Lab.open(target, "library", null); LabUi.notice(target, message);
        }
    }
    public static void pageDestroyed(Object component) {
        Session current = session;
        if (current != null && current.component.get() == component) {
            current.component = new WeakReference<>(null);
            Activity host = current.host.get();
            if (host == null || !host.isChangingConfigurations()) {
                session = null; if (current.watchdog != null) Lab.MAIN.removeCallbacks(current.watchdog);
            }
        }
    }
    static void destroyed(Activity activity) {
        Session current = session;
        if (current != null && current.host.get() == activity && !activity.isChangingConfigurations()) {
            session = null; if (current.watchdog != null) Lab.MAIN.removeCallbacks(current.watchdog);
        }
    }
    static void recordsRemoved(String scope, Set<String> ids) {
        Session current = session;
        if (current == null || !current.scope.equals(scope) || ids.isEmpty()) return;
        Object items = NativeRead.get(current.model, "getItems");
        if (!(items instanceof List)) return;
        for (Object post : (List<?>) items) if (ids.contains(NativeRead.aid(post))) {
            fail(current, "播放资料已移除，请重新选择视频"); return;
        }
    }
    static void accountChanged() {
        Preparation pending = preparation; if (pending != null) Lab.MAIN.post(pending::cancel);
        requests.incrementAndGet(); Session previous = session; session = null;
        if (previous != null && previous.watchdog != null) Lab.MAIN.removeCallbacks(previous.watchdog);
        Activity host = previous == null ? null : previous.host.get();
        if (host != null) Lab.MAIN.post(() -> {
            Object component = previous.component.get(), fragment = component == null ? null : NativeRead.get(component, "getFragment");
            if (fragment != null) try {
                Object root = Class.forName("X.0Obb").getMethod("LIZJ", Class.forName("androidx.fragment.app.Fragment")).invoke(null, fragment);
                if (root != null && root.getClass().getName().contains("DetailSafRootFragment")) { root.getClass().getMethod("finish").invoke(root); return; }
            } catch (Exception ignored) { }
            if (host != previous.origin.get()) host.finish();
        });
    }
}
