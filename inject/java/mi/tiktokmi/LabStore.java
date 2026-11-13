package mi.tiktokmi;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

final class LabStore {
    private static final Object LOCK = new Object();
    private static final int MAX_RECORD_BYTES = 16 * 1024 * 1024;

    interface Editor { void edit(LabRecord record); }

    static LabRecord get(Context context, String scope, String id) {
        synchronized (LOCK) {
            try { return read(recordDirectory(context, scope, id, false), scope, id); }
            catch (Exception e) { throw failure(); }
        }
    }

    static LabRecord remember(Context context, LabRecord snapshot) {
        if (snapshot == null) throw new IllegalArgumentException("Missing library record");
        final LabRecord metadata = snapshot.copy();
        return update(context, metadata.scope, metadata.id, record -> {
            if (!metadata.title.isEmpty()) record.title = metadata.title;
            if (!metadata.author.isEmpty()) record.author = metadata.author;
            if (!metadata.shareUrl.isEmpty()) record.shareUrl = metadata.shareUrl;
            if (!metadata.coverUrl.isEmpty()) record.coverUrl = metadata.coverUrl;
            if (metadata.durationMs > 0) record.durationMs = metadata.durationMs;
            if (!metadata.sources.isEmpty()) record.sources = new ArrayList<>(metadata.sources);
        });
    }

    static LabRecord update(Context context, String scope, String id, Editor editor) {
        synchronized (LOCK) {
            try {
                File directory = recordDirectory(context, scope, id, true);
                LabRecord record = read(directory, scope, id);
                long now = System.currentTimeMillis();
                if (record == null) {
                    record = new LabRecord(); record.scope = scope; record.id = id; record.createdAt = now;
                }
                long createdAt = record.createdAt;
                editor.edit(record);
                record = record.copy();
                record.scope = scope; record.id = id;
                record.createdAt = createdAt > 0 ? createdAt : now;
                record.updatedAt = Math.max(now, record.createdAt);
                byte[] bytes = record.json().toString().getBytes(StandardCharsets.UTF_8);
                if (bytes.length > MAX_RECORD_BYTES) throw new IOException();
                atomicWrite(child(directory, "record.json"), bytes);
                return record.copy();
            } catch (Exception e) { throw failure(); }
        }
    }

    static List<LabRecord> list(Context context, String scope) {
        synchronized (LOCK) {
            try {
                List<LabRecord> records = new ArrayList<>();
                File account = accountDirectory(context, scope, false);
                if (!account.exists()) return records;
                File[] directories = account.listFiles();
                if (directories == null) throw new IOException();
                for (File directory : directories) {
                    if (!directory.getName().matches("[a-f0-9]{64}")) continue;
                    try {
                        directory = child(account, directory.getName());
                        if (!directory.isDirectory()) continue;
                        LabRecord record = decode(child(directory, "record.json"));
                        if (record != null && scope.equals(record.scope) && hash(record.id).equals(directory.getName()))
                            records.add(record);
                    } catch (Exception ignored) { /* One damaged record does not hide the library. */ }
                }
                Collections.sort(records,(a,b)->{int order=Long.compare(b.updatedAt,a.updatedAt);return order!=0?order:a.id.compareTo(b.id);});
                return records;
            } catch (Exception e) { throw failure(); }
        }
    }

    static File directory(Context context, String scope, String id) {
        synchronized (LOCK) {
            try { return recordDirectory(context, scope, id, true); }
            catch (Exception e) { throw failure(); }
        }
    }

    static File video(Context context, LabRecord record) {
        synchronized (LOCK) {
            try { return child(recordDirectory(context, record.scope, record.id, true), "video.mp4"); }
            catch (Exception e) { throw failure(); }
        }
    }

    static boolean hasCover(Context context, LabRecord record) {
        synchronized (LOCK) {
            try {
                File file = child(recordDirectory(context, record.scope, record.id, false), "cover.jpg");
                return file.isFile() && file.length() > 0 && file.length() <= 2 * 1024 * 1024;
            } catch (Exception ignored) { return false; }
        }
    }

    static byte[] cover(Context context, LabRecord record) {
        synchronized (LOCK) {
            try {
                File file = child(recordDirectory(context, record.scope, record.id, false), "cover.jpg");
                if (!file.isFile() || file.length() == 0 || file.length() > 2 * 1024 * 1024) return null;
                try (FileInputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                    byte[] buffer = new byte[8192];
                    for (int n; (n = input.read(buffer)) != -1;) {
                        if (output.size() + n > 2 * 1024 * 1024) return null;
                        output.write(buffer, 0, n);
                    }
                    return output.toByteArray();
                }
            } catch (Exception ignored) { return null; }
        }
    }

    static boolean saveCover(Context context, LabRecord record, byte[] bytes) {
        if (bytes == null || bytes.length == 0 || bytes.length > 2 * 1024 * 1024) return false;
        synchronized (LOCK) {
            try {
                File directory = recordDirectory(context, record.scope, record.id, false);
                if (read(directory, record.scope, record.id) == null) return false;
                atomicWrite(child(directory, "cover.jpg"), bytes);
                return true;
            } catch (Exception ignored) { return false; }
        }
    }

    static File existingVideo(Context context, LabRecord record) {
        synchronized (LOCK) {
            try { return child(recordDirectory(context, record.scope, record.id, false), "video.mp4"); }
            catch (Exception e) { return null; }
        }
    }

    static boolean offline(Context context, LabRecord record) {
        synchronized (LOCK) {
            try {
                File video = child(recordDirectory(context, record.scope, record.id, false), "video.mp4");
                return video.isFile() && video.length() > 0;
            } catch (Exception e) { throw failure(); }
        }
    }

    static File work(Context context, LabRecord record) {
        synchronized (LOCK) {
            try {
                File root = root(context.getCacheDir(), "mi_lab_work", true);
                File account = ensure(child(root, hash(record.scope)), true);
                return ensure(child(account, hash(record.id)), true);
            } catch (Exception e) { throw failure(); }
        }
    }

    static long bytes(Context context, String scope) {
        synchronized (LOCK) {
            try { return size(accountDirectory(context, scope, false)); }
            catch (Exception e) { throw failure(); }
        }
    }

    static void delete(Context context, String scope, String id) {
        synchronized (LOCK) {
            try {
                erase(recordDirectory(context, scope, id, false));
                File cache = root(context.getCacheDir(), "mi_lab_work", false);
                erase(child(child(cache, hash(scope)), hash(id)));
            } catch (Exception e) { throw failure(); }
        }
    }

    static void removeVideo(Context context, LabRecord record) {
        synchronized (LOCK) {
            try {
                File directory = recordDirectory(context, record.scope, record.id, false);
                erase(child(directory, "video.mp4"));
                erase(child(directory, "video.mp4.part"));
                erase(child(directory, "video.part"));
            } catch (Exception e) { throw failure(); }
        }
    }

    static void clearWork(Context context) {
        synchronized (LOCK) {
            try { erase(root(context.getCacheDir(), "mi_lab_work", false)); }
            catch (Exception e) { throw failure(); }
        }
    }

    private static File accountDirectory(Context context, String scope, boolean create) throws Exception {
        return ensure(child(root(context.getFilesDir(), "mi_lab", create), hash(scope)), create);
    }

    private static File recordDirectory(Context context, String scope, String id, boolean create) throws Exception {
        return ensure(child(accountDirectory(context, scope, create), hash(id)), create);
    }

    private static File root(File base, String name, boolean create) throws IOException {
        if (base == null) throw new IOException();
        return ensure(child(base.getCanonicalFile(), name), create);
    }

    private static File ensure(File directory, boolean create) throws IOException {
        if (directory.exists()) {
            if (!directory.isDirectory()) throw new IOException();
        } else if (create && !directory.mkdirs() && !directory.isDirectory()) throw new IOException();
        return directory;
    }

    private static File child(File parent, String name) throws IOException {
        File file = new File(parent, name).getAbsoluteFile();
        if (!file.getCanonicalFile().equals(file)) throw new IOException();
        return file;
    }

    private static String hash(String value) throws Exception {
        if (value == null || value.trim().isEmpty() || value.length() > 4096)
            throw new IllegalArgumentException("Missing library identity");
        byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        StringBuilder result = new StringBuilder(64);
        for (byte b : bytes) result.append(Character.forDigit((b & 255) >>> 4, 16))
            .append(Character.forDigit(b & 15, 16));
        return result.toString();
    }

    private static LabRecord read(File directory, String scope, String id) throws Exception {
        LabRecord record = decode(child(directory, "record.json"));
        return record != null && scope.equals(record.scope) && id.equals(record.id) ? record : null;
    }

    private static LabRecord decode(File file) throws IOException {
        if (!file.exists()) return null;
        if (!file.isFile()) throw new IOException();
        try (FileInputStream input = new FileInputStream(file)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (output.size() + count > MAX_RECORD_BYTES) return null;
                output.write(buffer, 0, count);
            }
            try { return LabRecord.from(new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8))); }
            catch (Exception malformed) { return null; }
        }
    }

    private static void atomicWrite(File destination, byte[] bytes) throws IOException {
        File temporary = child(destination.getParentFile(), destination.getName() + ".tmp");
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(bytes); output.getFD().sync();
            }
            if (!temporary.renameTo(destination)) throw new IOException();
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static long size(File file) throws IOException {
        if (!file.exists()) return 0;
        if (file.isFile()) return file.length();
        File[] files = file.listFiles();
        if (files == null) throw new IOException();
        long result = 0;
        for (File entry : files) {
            File safe;
            try { safe = child(file, entry.getName()); }
            catch (IOException symlink) { continue; }
            result += size(safe);
        }
        return result;
    }

    private static void erase(File file) throws IOException {
        if (!file.exists()) return;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files == null) throw new IOException();
            for (File entry : files) {
                File safe;
                try { safe = child(file, entry.getName()); }
                catch (IOException symlink) {
                    if (!entry.delete()) throw new IOException();
                    continue;
                }
                erase(safe);
            }
        }
        if (!file.delete()) throw new IOException();
    }

    private static IllegalStateException failure() {
        return new IllegalStateException("Could not read or save the personal library");
    }
}
