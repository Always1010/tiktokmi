package mi.tiktokmi;

import android.content.Context;
import java.io.File;

/** Removes pending legacy reports without collecting or transmitting new ones. */
final class CrashReports {
    static final String KEY = "crash_reports", ASKED = "crash_consent_v1";
    private CrashReports() {}
    static boolean enabled(Context context) { return false; }
    static void start(Context context) {
        context.getSharedPreferences(Margy.PREFS, 0).edit()
                .putBoolean(KEY, false).putBoolean(ASKED, true).apply();
        File[] pending = new File(context.getFilesDir(), "tiktokmi-crashes").listFiles();
        if (pending != null) for (File file : pending) if (file.isFile()) file.delete();
    }
    static void save(Throwable error) {}
    static void flush() {}
    static void set(Context context, boolean on) { start(context); }
}
