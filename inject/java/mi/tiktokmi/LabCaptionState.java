package mi.tiktokmi;

import android.content.Context;

/** The selected video guards writes to the persistent caption display preference. */
final class LabCaptionState {
    private String key = "";

    void select(String next) {
        key = next;
    }

    void clear() {
        key = "";
    }

    void set(Context context, String expectedKey, boolean visible) {
        if (!expectedKey.isEmpty() && expectedKey.equals(key))
            LabConfig.prefs(context).edit().putBoolean("auto_captions", visible).apply();
    }

    boolean wanted(Context context, String expectedKey) {
        return !expectedKey.isEmpty() && expectedKey.equals(key) && LabConfig.autoCaptions(context);
    }
}
