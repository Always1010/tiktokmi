package mi.tiktokmi;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Build;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Persistent thumbnails share the video's account-scoped lifetime. */
final class LabCovers {
    private static final ThreadPoolExecutor WORK = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS,
            new ArrayBlockingQueue<Runnable>(96), r -> { Thread t = new Thread(r, "mi-covers"); t.setDaemon(true); return t; });
    private static final class Cached {
        final Bitmap bitmap;
        final long revision;
        Cached(Bitmap bitmap, long revision) { this.bitmap = bitmap; this.revision = revision; }
    }
    private static final LruCache<String, Cached> MEMORY = new LruCache<String, Cached>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Cached cached) { return cached.bitmap.getByteCount(); }
    };
    private static final Map<String, Flight> FLIGHTS = new LinkedHashMap<>();
    private static final Map<String, Long> FAILED = new LinkedHashMap<>();
    private static long failedRevision = -1;
    private static String warming = "";
    private static final class Flight {
        final long revision;
        final List<WeakReference<ImageView>> targets = new ArrayList<>();
        Flight(long revision) { this.revision = revision; }
    }
    private LabCovers() {}

    static void bind(ImageView view, LabRecord record) {
        String key = record.key(); view.setTag(key); view.setImageDrawable(null);
        Cached cached = MEMORY.get(key);
        if (cached != null && cached.revision == LabStore.coverRevision()) { view.setImageBitmap(cached.bitmap); return; }
        request(view.getContext().getApplicationContext(), metadata(record), view);
    }

    static void prefetch(Context context, LabRecord record) {
        request(context.getApplicationContext(), metadata(record), null);
    }

    static void warm(Context context, List<LabRecord> records, String scope) {
        final String batch = scope + ":" + records.size() + ":" + (records.isEmpty() ? "" : records.get(0).id);
        synchronized (FLIGHTS) {
            if (batch.equals(warming)) return;
            warming = batch;
        }
        Context app = context.getApplicationContext();
        List<LabRecord> snapshots = new ArrayList<>();
        for (LabRecord record : records) snapshots.add(metadata(record));
        try { WORK.execute(() -> {
            try {
                for (LabRecord record : snapshots) {
                    if (!scope.equals(LabPlayback.scope())) break;
                    if (LabStore.hasCover(app, record)) continue;
                    Flight flight = claim(record, null);
                    if (flight != null) load(app, record, flight);
                }
            } finally { synchronized (FLIGHTS) { if (batch.equals(warming)) warming = ""; } }
        }); } catch (java.util.concurrent.RejectedExecutionException ignored) {
            synchronized (FLIGHTS) { if (batch.equals(warming)) warming = ""; }
        }
    }

    private static LabRecord metadata(LabRecord source) {
        LabRecord r = new LabRecord(); r.scope = source.scope; r.id = source.id; r.coverUrl = source.coverUrl;
        return r;
    }
    private static Flight claim(LabRecord record, ImageView target) {
        synchronized (FLIGHTS) {
            long revision = LabStore.coverRevision();
            if (failedRevision != revision) { FAILED.clear(); failedRevision = revision; }
            Flight existing = FLIGHTS.get(record.key());
            if (existing != null && existing.revision == revision) { if (target != null) existing.targets.add(new WeakReference<>(target)); return null; }
            if (existing != null) FAILED.remove(record.key());
            Long failed = FAILED.get(record.key());
            if (failed != null && android.os.SystemClock.elapsedRealtime() - failed < 60000) return null;
            Flight flight = new Flight(revision);
            if (target != null) flight.targets.add(new WeakReference<>(target));
            FLIGHTS.put(record.key(), flight); return flight;
        }
    }
    private static void request(Context app, LabRecord record, ImageView target) {
        Flight flight = claim(record, target); if (flight == null) return;
        try { WORK.execute(() -> load(app, record, flight)); }
        catch (java.util.concurrent.RejectedExecutionException ignored) { synchronized (FLIGHTS) { if (FLIGHTS.get(record.key()) == flight) FLIGHTS.remove(record.key()); } }
    }
    private static void load(Context app, LabRecord record, Flight flight) {
        Bitmap bitmap = null;
        try {
            if (!record.scope.equals(LabPlayback.scope()) || flight.revision != LabStore.coverRevision()) return;
            bitmap = decode(LabStore.coverFile(app, record));
            if (bitmap == null) {
                File video = LabStore.existingVideo(app, record);
                if (video != null && video.isFile() && video.length() > 0) bitmap = frame(video);
                if (bitmap == null && !record.coverUrl.isEmpty() && flight.revision == LabStore.coverRevision()) bitmap = fetch(app, record, flight.revision);
                if (bitmap != null) {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)
                            || !record.scope.equals(LabPlayback.scope()) || !LabStore.saveCover(app, record, output.toByteArray(), flight.revision)) bitmap = null;
                }
            }
            if (bitmap != null && record.scope.equals(LabPlayback.scope()) && flight.revision == LabStore.coverRevision()) MEMORY.put(record.key(), new Cached(bitmap, flight.revision));
        } catch (Exception | OutOfMemoryError ignored) { bitmap = null; }
        finally {
            final Bitmap result = bitmap;
            final List<WeakReference<ImageView>> targets;
            synchronized (FLIGHTS) {
                targets = new ArrayList<>(flight.targets);
                if (FLIGHTS.get(record.key()) == flight) FLIGHTS.remove(record.key());
                if (flight.revision == LabStore.coverRevision()) {
                    if (result == null) {
                        FAILED.put(record.key(), android.os.SystemClock.elapsedRealtime());
                        while (FAILED.size() > 256) FAILED.remove(FAILED.keySet().iterator().next());
                    } else FAILED.remove(record.key());
                }
            }
            if (!targets.isEmpty()) Lab.MAIN.post(() -> {
                if (!record.scope.equals(LabPlayback.scope()) || flight.revision != LabStore.coverRevision()) return;
                for (WeakReference<ImageView> weak : targets) {
                    ImageView view = weak.get();
                    if (view != null && record.key().equals(view.getTag()) && result != null) view.setImageBitmap(result);
                }
            });
        }
    }
    private static Bitmap decode(File file) {
        if (file == null || !file.isFile() || file.length() == 0) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options(); bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        BitmapFactory.Options options = new BitmapFactory.Options(); options.inSampleSize = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 720) options.inSampleSize *= 2;
        return shrink(BitmapFactory.decodeFile(file.getPath(), options));
    }
    private static Bitmap shrink(Bitmap bitmap) {
        if (bitmap == null) return null;
        int edge = Math.max(bitmap.getWidth(), bitmap.getHeight());
        if (edge <= 480) return bitmap;
        Bitmap small = Bitmap.createScaledBitmap(bitmap, Math.max(1, (int) ((long) bitmap.getWidth() * 480 / edge)), Math.max(1, (int) ((long) bitmap.getHeight() * 480 / edge)), true);
        if (small != bitmap) bitmap.recycle(); return small;
    }
    private static Bitmap frame(File video) {
        MediaMetadataRetriever reader = new MediaMetadataRetriever();
        try {
            reader.setDataSource(video.getPath());
            Bitmap bitmap = Build.VERSION.SDK_INT >= 27
                    ? reader.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 480)
                    : reader.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            return shrink(bitmap);
        }
        catch (Exception | OutOfMemoryError ignored) { return null; }
        finally { try { reader.release(); } catch (Exception ignored) { } }
    }
    static URL safeUrl(String value) throws Exception {
        if (!Net.allowed(value)) throw new java.io.IOException();
        URL url = new URL(value);
        if (!"https".equalsIgnoreCase(url.getProtocol()) || url.getHost().isEmpty() || url.getUserInfo() != null
                || (url.getPort() != -1 && url.getPort() != 443)) throw new java.io.IOException();
        return url;
    }
    private static Bitmap fetch(Context app, LabRecord record, long revision) throws Exception {
        URL url = safeUrl(record.coverUrl);
        File temporary = File.createTempFile("mi-cover-", ".tmp", app.getCacheDir());
        try {
        for (int i = 0; i <= 5; i++) {
            if (!record.scope.equals(LabPlayback.scope()) || revision != LabStore.coverRevision()) return null;
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            try {
                connection.setInstanceFollowRedirects(false); connection.setConnectTimeout(10000); connection.setReadTimeout(10000);
                int status = connection.getResponseCode();
                if (status == 301 || status == 302 || status == 303 || status == 307 || status == 308) {
                    String location = connection.getHeaderField("Location"); if (location == null) return null;
                    url = safeUrl(new URL(url, location).toString()); continue;
                }
                if (status != 200) return null;
                try (InputStream input = connection.getInputStream(); FileOutputStream output = new FileOutputStream(temporary)) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = input.read(buffer)) != -1;) {
                        if (!record.scope.equals(LabPlayback.scope()) || revision != LabStore.coverRevision() || Thread.currentThread().isInterrupted()) return null;
                        output.write(buffer, 0, n);
                    }
                }
                return decode(temporary);
            } finally { connection.disconnect(); }
        }
        return null;
        } finally { temporary.delete(); }
    }
}
