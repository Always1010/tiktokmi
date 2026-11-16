package mi.tiktokmi;

import android.content.Context;
import java.io.File;

/** Retained entry points for older screens; updates are installed manually. */
public final class Updater {
    private Updater() {}
    public static final String KEY_REMIND = "update_remind";
    public static void start(Context context) {}
    public static void check(Context context, boolean byHand) {
        if (byHand) Screen.say(Text.UPDATE_UNAVAILABLE);
    }
    public static boolean newer() { return false; }
    public static String latest() { return ""; }
    public static boolean remind(Context context) { return false; }
    public static void setRemind(Context context, boolean on) {}
    public static void offer(Context context) {}
    public static File file(Context context) { return new File(context.getFilesDir(), "tiktokmi/update.apk"); }
    public static void fetch(Context context) {}
    public static void install(Context context) { Screen.say(Text.UPDATE_UNAVAILABLE); }
    public static void resumed(Context context) {}
    public static boolean waiting(Context context) { return false; }
    static void tidy(Context context) {}
    static int compare(String a, String b) {
        if (a == null) return -1;
        if (b == null) return 1;
        String[] left = a.split("\\."), right = b.split("\\.");
        int most = Math.max(left.length, right.length);
        for (int i = 0; i < most; i++) {
            int one = number(left, i), two = number(right, i);
            if (one != two) return one < two ? -1 : 1;
        }
        return 0;
    }
    private static int number(String[] parts, int at) {
        if (at >= parts.length) return 0;
        try {
            return Integer.parseInt(parts[at].trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
