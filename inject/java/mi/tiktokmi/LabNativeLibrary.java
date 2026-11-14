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
import java.util.concurrent.atomic.AtomicLong;

/** A library supplies data to TikTok's own detail feed and media engine. */
public final class LabNativeLibrary {
    private static final String TOKEN = "mi_library_session";
    private static final AtomicLong requests = new AtomicLong();
    private static volatile Session session;

    private static final class LocalSource {
        final File file;
        final Object address;
        LocalSource(File file, Object address) { this.file = file; this.address = address; }
    }
    private static final class Session {
        final String token = UUID.randomUUID().toString(), scope, selected;
        final Object model;
        final Map<Object, LocalSource> sources;
        volatile WeakReference<Activity> host = new WeakReference<>(null);
        String seekId;
        long seekPosition;
        boolean sought;
        volatile boolean entered;
        Session(String scope, String selected, long position, Object model, Map<Object, LocalSource> sources) {
            this.scope = scope; this.selected = selected; this.seekId = selected; this.seekPosition = position;
            this.sought = position <= 0; this.model = model; this.sources = sources;
        }
    }
    private LabNativeLibrary() {}

    static void capture(Context context, LabRecord record, Object post, long revision) {
        if (post == null || !record.scope.equals(LabPlayback.scope()) || !record.id.equals(NativeRead.aid(post))) return;
        try { LabStore.saveNativePost(context, record.scope, record.id, NativeJson.encode(post), revision, Version.TIKTOK); }
        catch (Exception | StackOverflowError ignored) { }
    }

    static void open(Activity activity, List<LabRecord> records, String selected, long position) {
        if (Version.LITE || !"47.2.41".equals(Version.TIKTOK)) {
            LabUi.notice(activity, "当前 TikTok 版本尚不支持资料库原生播放"); return;
        }
        final String scope = LabPlayback.scope();
        final LinkedHashMap<String, LabRecord> queue = new LinkedHashMap<>();
        for (LabRecord record : records) if (scope.equals(record.scope) && record.id.matches("[0-9]{1,24}")) queue.put(record.id, record.copy());
        if (!queue.containsKey(selected)) { LabUi.notice(activity, "视频不在当前资料列表中"); return; }
        final long ticket = requests.incrementAndGet(), revision = LabStore.coverRevision();
        final WeakReference<Activity> weak = new WeakReference<>(activity);
        final Context app = activity.getApplicationContext();
        AlertDialog loading = LabUi.dialog(activity, "打开视频").setMessage("正在准备原生播放…")
                .setNegativeButton("取消", (d, w) -> requests.compareAndSet(ticket, ticket + 1)).create();
        loading.setOnCancelListener(d -> requests.compareAndSet(ticket, ticket + 1)); loading.show();
        if (!Lab.enqueue(() -> {
            Session prepared = null; String message = "无法准备视频，请联网后重试"; int missing = 0;
            try {
                // Use the host's authenticated detail API; comments and reactions stay on their normal APIs.
                Map<String, Object> fresh = new LinkedHashMap<>();
                if (connected(app)) {
                    List<String> ids = new ArrayList<>(queue.keySet());
                    for (int start = 0; start < ids.size(); start += 20) {
                        if (!pending(weak, scope, ticket, revision)) return;
                        List<String> batch = ids.subList(start, Math.min(ids.size(), start + 20));
                        try {
                            Object service = Class.forName("com.ss.android.ugc.aweme.DetailFeedServiceImpl").getConstructor().newInstance();
                            Object response = service.getClass().getMethod("LIZJ", String.class, String.class)
                                    .invoke(service, batch.toString(), "mi_library");
                            Object rows = NativeRead.field(response, "items");
                            if (rows instanceof List) for (Object post : (List<?>) rows) {
                                String id = NativeRead.aid(post);
                                if (batch.contains(id) && NativeRead.get(post, "getVideo") != null) fresh.put(id, post);
                            }
                        } catch (Exception failedRequest) {
                            Diary.note("library native batch: " + failedRequest.getClass().getSimpleName());
                        }
                        final int done = Math.min(ids.size(), start + 20);
                        Lab.MAIN.post(() -> { if (pending(weak, scope, ticket, revision)) loading.setMessage("正在准备原生播放 · " + done + " / " + queue.size()); });
                    }
                }
                List<Object> posts = new ArrayList<>();
                Map<Object, LocalSource> local = new IdentityHashMap<>();
                for (LabRecord item : queue.values()) {
                    if (!pending(weak, scope, ticket, revision)) return;
                    LabRecord stored = LabStore.get(app, scope, item.id);
                    if (stored == null) { missing++; continue; }
                    Object post = fresh.remove(item.id);
                    if (post == null && selected.equals(item.id) && connected(app)) try {
                        Object service = Class.forName("com.ss.android.ugc.aweme.DetailFeedServiceImpl").getConstructor().newInstance();
                        post = service.getClass().getMethod("LJIIJJI", String.class, String.class).invoke(service, item.id, "mi_library");
                    } catch (Exception unavailable) { }
                    if (post != null) try {
                        String json = NativeJson.encode(post);
                        Object copy = decode(json);
                        if (item.id.equals(NativeRead.aid(copy)) && NativeRead.get(copy, "getVideo") != null
                                && scope.equals(LabPlayback.scope()))
                            LabStore.saveNativePost(app, scope, item.id, json, revision, Version.TIKTOK);
                    } catch (Exception | StackOverflowError invalidSnapshot) { }
                    // Fresh responses already belong to this queue; persistence must not gate playback.
                    if (post == null || !item.id.equals(NativeRead.aid(post)) || NativeRead.get(post, "getVideo") == null) {
                        post = null;
                        String json = LabStore.nativePost(app, scope, item.id, Version.TIKTOK);
                        if (!json.isEmpty()) try { post = decode(json); } catch (Exception | StackOverflowError malformed) { }
                    }
                    File file = LabStore.existingVideo(app, stored);
                    boolean offline = file != null && file.isFile() && file.length() > 0;
                    if (post == null && offline && selected.equals(item.id))
                        message = "离线视频仍然保留，请联网补齐一次原生播放资料后再回看";
                    if (post == null || !item.id.equals(NativeRead.aid(post)) || NativeRead.get(post, "getVideo") == null) { missing++; continue; }
                    if (offline) {
                        Object video = NativeRead.get(post, "getVideo");
                        Object address = address(video, stored.id, file);
                        local.put(video, new LocalSource(file, address));
                    }
                    posts.add(post);
                }
                boolean found = false; for (Object post : posts) if (selected.equals(NativeRead.aid(post))) found = true;
                if (found) {
                    Class<?> model = Class.forName("X.0lk4");
                    prepared = new Session(scope, selected, Math.max(0, position), model.getConstructor(List.class).newInstance(posts), local);
                }
            } catch (Exception failed) { Diary.note("library native preparation: " + failed.getClass().getSimpleName()); }
            finally {
                final Session ready = prepared; final String error = message; final int skipped = missing;
                Lab.MAIN.post(() -> {
                    boolean valid = pending(weak, scope, ticket, revision);
                    Activity host = weak.get();
                    try { loading.dismiss(); } catch (RuntimeException ignored) { }
                    if (!valid || host == null) return;
                    if (ready == null) { LabUi.notice(host, error); return; }
                    try {
                        Bundle params = new Bundle(); params.putString("id", ready.selected);
                        params.putString("video_from", "from_no_request"); params.putString("refer", "mi_library");
                        params.putString("enter_from", "mi_library"); params.putString(TOKEN, ready.token);
                        Object route = Class.forName("com.bytedance.router.SmartRouter").getMethod("buildRoute", Context.class, String.class)
                                .invoke(null, host, "//aweme/detail");
                        route.getClass().getMethod("withParam", Bundle.class).invoke(route, params);
                        Session previous = session; session = ready;
                        if (previous != null) {
                            Activity old = previous.host.get();
                            if (old != null && old != host) old.finish();
                        }
                        route.getClass().getMethod("open").invoke(route);
                        if (skipped > 0) LabUi.notice(host, "有 " + skipped + " 条视频资料暂不可用，已跳过");
                    } catch (Exception unavailable) { if (session == ready) session = null; LabUi.notice(host, "无法打开原生播放页，请稍后重试"); }
                });
            }
        })) { loading.dismiss(); LabUi.notice(activity, "后台任务较多，请稍后重试"); }
    }

    private static boolean pending(WeakReference<Activity> weak, String scope, long ticket, long revision) {
        Activity host = weak.get();
        return requests.get() == ticket && scope.equals(LabPlayback.scope()) && revision == LabStore.coverRevision()
                && host != null && Watch.here() == host && !host.isFinishing() && !host.isDestroyed();
    }
    private static boolean connected(Context context) {
        try {
            ConnectivityManager service = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo network = service == null ? null : service.getActiveNetworkInfo();
            return network != null && network.isConnected();
        } catch (RuntimeException unknown) { return true; }
    }
    private static Object decode(String json) throws Exception {
        return NativeJson.decode(json, Class.forName("com.ss.android.ugc.aweme.feed.model.Aweme"));
    }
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

    /** The page's initial items and its operator must share the same session model. */
    public static Object model(Object component, Object original) {
        Session current = session;
        Object owner = NativeRead.field(component, "LLJZ");
        if (current == null || !(owner instanceof Activity) || !current.scope.equals(LabPlayback.scope())) return original;
        Intent intent = ((Activity) owner).getIntent();
        return intent != null && current.token.equals(intent.getStringExtra(TOKEN)) ? current.model : original;
    }

    /** Called at the native operator factory; other detail feeds keep their existing operator. */
    public static Object operator(Object component) {
        Object owner = NativeRead.field(component, "LLJZ");
        if (!(owner instanceof Activity)) return null;
        Activity activity = (Activity) owner;
        Intent intent = activity.getIntent(); String token = intent == null ? null : intent.getStringExtra(TOKEN);
        if (token == null) return null;
        Session current = session;
        if (current == null || !current.token.equals(token) || !current.scope.equals(LabPlayback.scope())) {
            Lab.MAIN.post(() -> { LabUi.notice(activity, "播放已中断，请重新从资料库打开"); activity.finish(); });
            try { return nativeOperator(Collections.emptyList()); } catch (Exception ignored) { return null; }
        }
        try {
            current.host = new WeakReference<>(activity);
            return Class.forName("X.0QMo").getConstructor(Class.forName("X.0sN6")).newInstance(current.model);
        } catch (Exception unavailable) { Lab.MAIN.post(activity::finish); return null; }
    }
    /** Only the session's cloned video models resolve to private local media. */
    public static Object source(Object video) {
        Session current = session;
        if (current == null || !current.scope.equals(LabPlayback.scope())) return null;
        Activity activity = current.host.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        Activity foreground = Watch.here();
        if (foreground != null && foreground != activity && (current.entered || !(foreground instanceof LabActivity))) return null;
        LocalSource source = current.sources.get(video);
        return source != null && source.file.isFile() && source.file.length() > 0 ? source.address : null;
    }
    static boolean owns(Activity activity) {
        Session current = session;
        return current != null && current.scope.equals(LabPlayback.scope()) && current.host.get() == activity;
    }
    private static Object nativeOperator(List<Object> posts) throws Exception {
        Object model = Class.forName("X.0lk4").getConstructor(List.class).newInstance(posts);
        return Class.forName("X.0QMo").getConstructor(Class.forName("X.0sN6")).newInstance(model);
    }
    static void resumed(Activity activity) {
        Session current = session;
        if (current != null && owns(activity)) current.entered = true;
    }
    static boolean returnTo(Activity activity, String id, long position) {
        Session current = session;
        Activity target = current == null ? null : current.host.get();
        if (target == null || target.isFinishing() || target.isDestroyed() || !current.scope.equals(LabPlayback.scope())
                || !LabPlayback.visible(target) || !LabPlayback.seek(id, position)) return false;
        try {
            current.seekId = id; current.seekPosition = Math.max(0, position); current.sought = false;
            Intent intent = new Intent(target.getIntent()).setClass(activity, target.getClass()).putExtra("id", id);
            activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            return true;
        } catch (RuntimeException ignored) { return false; }
    }
    static void progress(Object controller, String id) {
        Session current = session;
        if (current == null || current.sought || !current.seekId.equals(id) || !owns(Watch.here())) return;
        if (LabPlayback.seek(id, current.seekPosition)) current.sought = true;
    }
    static void destroyed(Activity activity) {
        Session current = session;
        if (current != null && current.host.get() == activity && !activity.isChangingConfigurations()) session = null;
    }
    static void accountChanged() {
        requests.incrementAndGet(); Session previous = session; session = null;
        Activity host = previous == null ? null : previous.host.get();
        if (host != null) Lab.MAIN.post(host::finish);
    }
}
