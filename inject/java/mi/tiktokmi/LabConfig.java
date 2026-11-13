package mi.tiktokmi;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.File;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class LabConfig {
    private static final Object KEY_LOCK = new Object();
    private static final String KEY_ALIAS = "mi_tiktokmi_lab_openai_v1";
    private static final int MAX_SECRET_BYTES = 16384;

    static final class KeyStorageException extends IllegalStateException {
        KeyStorageException(String message) { super(message); }
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("mi_lab", Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) { return prefs(context).getBoolean("enabled", true); }

    static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean("enabled", enabled).apply();
    }

    static String model(Context context) {
        try { return LabModels.configured(prefs(context).getString("model", LabModels.DEFAULT_MODEL)); }
        catch (ClassCastException invalidPreference) { return LabModels.DEFAULT_MODEL; }
    }

    static void setModel(Context context, String model) {
        prefs(context).edit().putString("model", model == null ? "" : model.trim()).apply();
    }

    static String transcriber(Context context) {
        try {
            String value = prefs(context).getString("transcriber", "whisper-1");
            return "gpt-transcribe".equals(value) ? value : "whisper-1";
        } catch (ClassCastException invalidPreference) {
            return "whisper-1";
        }
    }

    static void setTranscriber(Context context, String value) {
        if (!"gpt-transcribe".equals(value) && !"whisper-1".equals(value))
            throw new IllegalArgumentException("Choose a supported transcription model");
        prefs(context).edit().putString("transcriber", value).apply();
    }

    static boolean autoCaptions(Context context) {
        return enabled(context) && prefs(context).getBoolean("auto_captions", true);
    }

    static String key(Context context) {
        synchronized (KEY_LOCK) {
            byte[] plaintext = null;
            try {
                File vault = profileFile(context);
                if (vault.exists()) {
                    Profiles state = readProfiles(vault);
                    for (Profile profile : state.entries) if (profile.id.equals(state.active)) return profile.secret;
                    return "";
                }
                File file = secretFile(context);
                if (!file.exists()) return "";
                plaintext = readSecret(file);
                return new String(plaintext, StandardCharsets.UTF_8);
            } catch (Exception e) {
                throw new KeyStorageException("已保存密钥不可用，请重新填写并保存，或删除旧密钥");
            } finally {
                if (plaintext != null) Arrays.fill(plaintext, (byte) 0);
            }
        }
    }

    private static byte[] readSecret(File file) throws Exception { return readSecret(file, MAX_SECRET_BYTES); }

    private static byte[] readSecret(File file, int limit) throws Exception {
        if (!file.isFile() || file.length() < 30 || file.length() > limit + 64)
            throw new IllegalStateException();
        byte[] blob = new byte[(int) file.length()];
        try (FileInputStream input = new FileInputStream(file)) {
            int offset = 0;
            while (offset < blob.length) {
                int count = input.read(blob, offset, blob.length - offset);
                if (count < 0) throw new IllegalStateException();
                offset += count;
            }
            if (input.read() != -1) throw new IllegalStateException();
        }
        ByteBuffer envelope = ByteBuffer.wrap(blob);
        if (envelope.get() != 1) throw new IllegalStateException();
        int ivSize = envelope.get() & 255;
        if (ivSize != 12 || envelope.remaining() < ivSize + 16) throw new IllegalStateException();
        byte[] iv = new byte[ivSize]; envelope.get(iv);
        byte[] ciphertext = new byte[envelope.remaining()]; envelope.get(ciphertext);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey(false), new GCMParameterSpec(128, iv));
        return cipher.doFinal(ciphertext);
    }

    static void saveKey(Context context, String value) throws Exception {
        synchronized (KEY_LOCK) {
            byte[] plaintext = null;
            String failure = "无法写入密钥文件，请检查应用存储空间后重试";
            try {
                File vault = profileFile(context);
                if (vault.exists()) {
                    Profiles state = readProfiles(vault);
                    if (value == null || value.trim().isEmpty()) {
                        for (int i = state.entries.size() - 1; i >= 0; i--)
                            if (state.entries.get(i).id.equals(state.active)) state.entries.remove(i);
                        state.active = "";
                        writeProfiles(context, state);
                    } else saveProfile(context, state.active, "", value);
                    return;
                }
                File destination = secretFile(context);
                String clean = value == null ? "" : value.trim();
                if (clean.isEmpty()) {
                    if (destination.exists() && !destination.delete()) throw new IllegalStateException();
                    File temporary = safeChild(destination.getParentFile(), "key.enc.tmp");
                    if (temporary.exists() && !temporary.delete()) throw new IllegalStateException();
                    return;
                }
                plaintext = clean.getBytes(StandardCharsets.UTF_8);
                if (plaintext.length > MAX_SECRET_BYTES)
                    throw new KeyStorageException("密钥过长，请重新复制完整 API Key");
                failure = "系统密钥服务暂不可用，请解锁设备后重试；密钥未保存";
                SecretKey key = encryptionKey(true);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, key);
                byte[] iv = cipher.getIV(), ciphertext = cipher.doFinal(plaintext);
                if (iv == null || iv.length != 12) throw new IllegalStateException();
                byte[] blob = ByteBuffer.allocate(2 + iv.length + ciphertext.length)
                    .put((byte) 1).put((byte) iv.length).put(iv).put(ciphertext).array();
                failure = "无法写入密钥文件，请检查应用存储空间后重试";
                File parent = destination.getParentFile();
                if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory())
                    throw new IllegalStateException();
                File temporary = safeChild(parent, "key.enc.tmp");
                try {
                    try (FileOutputStream output = new FileOutputStream(temporary)) {
                        output.write(blob); output.getFD().sync();
                    }
                    failure = "密钥加密校验失败，原有密钥已保留，请重试";
                    byte[] restored = readSecret(temporary);
                    try {
                        if (!java.security.MessageDigest.isEqual(plaintext, restored)) throw new IllegalStateException();
                    } finally { Arrays.fill(restored, (byte) 0); }
                    failure = "无法替换密钥文件，原有密钥已保留，请检查应用存储空间后重试";
                    if (!temporary.renameTo(destination)) throw new IllegalStateException();
                } finally {
                    if (temporary.exists()) temporary.delete();
                }
            } catch (KeyStorageException e) {
                throw e;
            } catch (Exception e) {
                throw new KeyStorageException(failure);
            } finally {
                if (plaintext != null) Arrays.fill(plaintext, (byte) 0);
            }
        }
    }


    static final class Profile {
        final String id, name, mask;
        private final String secret;
        Profile(String id, String name, String secret) {
            this.id = id; this.name = name; this.secret = secret;
            this.mask = "••••••••";
        }
    }
    static final class Profiles {
        String active = "";
        final List<Profile> entries = new ArrayList<>();
        String selectedName() {
            for (Profile profile : entries) if (profile.id.equals(active)) return profile.name;
            return "未选择";
        }
    }
    static Profiles profiles(Context context) {
        synchronized (KEY_LOCK) {
            try {
                File vault = profileFile(context);
                if (vault.exists()) return readProfiles(vault);
                Profiles state = new Profiles();
                File legacy = secretFile(context);
                if (legacy.exists()) {
                    byte[] bytes = readSecret(legacy);
                    try {
                        state.active = UUID.randomUUID().toString();
                        state.entries.add(new Profile(state.active, "默认 API", new String(bytes, StandardCharsets.UTF_8)));
                        writeProfiles(context, state);
                    } finally { Arrays.fill(bytes, (byte) 0); }
                }
                return state;
            } catch (Exception e) { throw new KeyStorageException("无法读取 API 配置，请解锁设备后重试；原有密钥已保留"); }
        }
    }
    static String saveProfile(Context context, String id, String name, String value) {
        synchronized (KEY_LOCK) {
            Profiles state = profiles(context);
            Profile existing = null;
            for (Profile entry : state.entries) if (entry.id.equals(id)) existing = entry;
            if (id != null && !id.isEmpty() && existing == null) throw new KeyStorageException("此 API 已删除，请返回列表重试");
            String title = name == null ? "" : name.trim();
            if (title.isEmpty()) title = existing == null ? "默认 API" : existing.name;
            if (title.length() > 80) throw new KeyStorageException("名称最多 80 个字符");
            for (Profile entry : state.entries)
                if (!entry.id.equals(id) && entry.name.equals(title))
                    throw new KeyStorageException("已有同名配置，请换一个名称");
            String secret = value == null ? "" : value.trim();
            if (secret.isEmpty() && existing != null) secret = existing.secret;
            if (secret.isEmpty()) throw new KeyStorageException("请填写 API Key");
            if (secret.getBytes(StandardCharsets.UTF_8).length > MAX_SECRET_BYTES) throw new KeyStorageException("密钥过长，请重新复制 API Key");
            String savedId = existing == null ? UUID.randomUUID().toString() : existing.id;
            Profile replacement = new Profile(savedId, title, secret);
            if (existing == null) {
                if (state.entries.size() >= 64) throw new KeyStorageException("最多保存 64 个 API 配置");
                state.entries.add(replacement);
                if (state.entries.size() == 1) state.active = savedId;
            } else state.entries.set(state.entries.indexOf(existing), replacement);
            writeProfiles(context, state);
            return savedId;
        }
    }
    static void selectProfile(Context context, String id) {
        synchronized (KEY_LOCK) {
            Profiles state = profiles(context);
            boolean found = false;
            for (Profile profile : state.entries) if (profile.id.equals(id)) found = true;
            if (!found) throw new KeyStorageException("此 API 已删除，请返回列表重试");
            state.active = id; writeProfiles(context, state);
        }
    }
    static void deleteProfile(Context context, String id) {
        synchronized (KEY_LOCK) {
            Profiles state = profiles(context);
            for (int i = state.entries.size() - 1; i >= 0; i--)
                if (state.entries.get(i).id.equals(id)) state.entries.remove(i);
            if (state.active.equals(id)) state.active = "";
            writeProfiles(context, state);
        }
    }
    static void resetProfiles(Context context) {
        synchronized (KEY_LOCK) {
            try {
                File parent = secretFile(context).getParentFile();
                for (String name : new String[]{"profiles.enc", "profiles.enc.tmp", "key.enc", "key.enc.tmp"}) {
                    File file = safeChild(parent, name);
                    if (file.exists() && !file.delete()) throw new IllegalStateException();
                }
                KeyStore keys = KeyStore.getInstance("AndroidKeyStore"); keys.load(null); keys.deleteEntry(KEY_ALIAS);
                writeProfiles(context, new Profiles());
            } catch (Exception e) { throw new KeyStorageException("未能清除全部 API 配置，请解锁设备并检查存储空间后重试"); }
        }
    }
    private static Profiles readProfiles(File file) throws Exception {
        byte[] bytes = readSecret(file, 2 * 1024 * 1024);
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != 1) throw new IllegalStateException();
            Profiles state = new Profiles(); state.active = in.readUTF();
            int count = in.readInt(); if (count < 0 || count > 64) throw new IllegalStateException();
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (int i = 0; i < count; i++) {
                String id = in.readUTF(), name = in.readUTF(), secret = in.readUTF();
                if (id.isEmpty() || !ids.add(id) || name.length() > 80 || secret.isEmpty() || secret.getBytes(StandardCharsets.UTF_8).length > MAX_SECRET_BYTES) throw new IllegalStateException();
                state.entries.add(new Profile(id, name, secret));
            }
            if (in.read() != -1 || (!state.active.isEmpty() && !ids.contains(state.active))) throw new IllegalStateException();
            return state;
        } finally { Arrays.fill(bytes, (byte) 0); }
    }
    private static void writeProfiles(Context context, Profiles state) {
        byte[] plain = null;
        File temporary = null;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(1); out.writeUTF(state.active); out.writeInt(state.entries.size());
                for (Profile profile : state.entries) { out.writeUTF(profile.id); out.writeUTF(profile.name); out.writeUTF(profile.secret); }
            }
            plain = bytes.toByteArray();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, encryptionKey(true));
            byte[] iv = cipher.getIV(), encrypted = cipher.doFinal(plain);
            if (iv == null || iv.length != 12) throw new IllegalStateException();
            File destination = profileFile(context), parent = destination.getParentFile();
            if (!parent.isDirectory() && !parent.mkdirs() && !parent.isDirectory()) throw new IllegalStateException();
            temporary = safeChild(parent, "profiles.enc.tmp");
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                output.write(ByteBuffer.allocate(2 + iv.length + encrypted.length).put((byte) 1).put((byte) iv.length).put(iv).put(encrypted).array());
                output.getFD().sync();
            }
            byte[] restored = readSecret(temporary, 2 * 1024 * 1024);
            try { if (!java.security.MessageDigest.isEqual(plain, restored)) throw new IllegalStateException(); }
            finally { Arrays.fill(restored, (byte) 0); }
            if (!temporary.renameTo(destination)) throw new IllegalStateException();
            File legacy = secretFile(context);
            if (legacy.exists()) legacy.delete();
        } catch (Exception e) { throw new KeyStorageException("API 配置未保存，请解锁设备并检查存储空间后重试；原有配置已保留"); }
        finally { if (plain != null) Arrays.fill(plain, (byte) 0); if (temporary != null && temporary.exists()) temporary.delete(); }
    }
    private static File profileFile(Context context) throws Exception {
        return safeChild(secretFile(context).getParentFile(), "profiles.enc");
    }

    private static SecretKey encryptionKey(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(KEY_ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        if (!create) throw new IllegalStateException();
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    private static File secretFile(Context context) throws Exception {
        File base = context.getNoBackupFilesDir();
        if (base == null) throw new IllegalStateException();
        return safeChild(safeChild(base.getCanonicalFile(), "mi_lab"), "key.enc");
    }

    private static File safeChild(File parent, String name) throws Exception {
        File file = new File(parent, name).getAbsoluteFile();
        if (!file.getCanonicalFile().equals(file)) throw new IllegalStateException();
        return file;
    }
}
