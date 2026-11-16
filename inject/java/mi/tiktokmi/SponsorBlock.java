package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;

/** Native playback hooks remain compatible after the remote ad service was removed. */
final class SponsorBlock {
    private SponsorBlock() {}
    static final String KEY_SKIP = "sb_skip", KEY_MARKS = "sb_marks", KEY_ON = "sb_on", KEY_MOBILE = "sb_mobile", KEY_SOUND = "sb_sound";
    static boolean enabled() { return false; }
    static boolean mobileOn() { return false; }
    static boolean soundOn() { return false; }
    static boolean skipOn() { return false; }
    static boolean marksOn() { return false; }
    static void set(String key, boolean on) {}
    static void playing(String aid) {}
    static void attach(Activity activity) {}
    static void mark(Context context, Object post) {}
    static boolean photos(Object post) {
        if (post == null) return false;
        if (NativeRead.get(post, "getPhotoModeImageInfo") != null) return true;
        Object images = NativeRead.get(post, "getImageInfos");
        return images instanceof java.util.List && !((java.util.List<?>) images).isEmpty();
    }
}
