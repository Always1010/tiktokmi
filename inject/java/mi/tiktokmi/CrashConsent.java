package mi.tiktokmi;

import android.app.Activity;
import android.content.Context;

/** The retired crash uploader has no consent dialog or opt-in path. */
final class CrashConsent {
    private CrashConsent() {}
    static boolean asked(Context context) { return true; }
    static void show(Activity activity, Runnable then) { if (then != null) then.run(); }
    static void paused(Activity activity) {}
}
