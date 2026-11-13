package mi.tiktokmi;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.io.File;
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

    private static byte[] readSecret(File file) throws Exception {
        if (!file.isFile() || file.length() < 30 || file.length() > MAX_SECRET_BYTES + 64)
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
