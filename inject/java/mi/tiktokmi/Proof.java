package mi.tiktokmi;

import android.os.Handler;
import android.os.Looper;

/** Account verification is unavailable without the removed badge service. */
public final class Proof {
    private Proof() {}
    public interface Then { void then(boolean ok, String trouble); }
    public static boolean wantsName() { return false; }
    public static boolean proved() { return false; }
    static void heard(boolean proved) {}
    static void lost() {}
    public static String waiting() { return ""; }
    public static void want(Then then) { unavailable(then); }
    public static void check(String name, Then then) { unavailable(then); }
    public static void fresh(Then then) { unavailable(then); }
    private static void unavailable(Then then) {
        if (then != null) new Handler(Looper.getMainLooper()).post(() -> then.then(false, Text.PROVE_FAILED));
    }
    static String clean(String name) {
        if (name == null) return "";
        String out = name.trim();
        int slash = out.lastIndexOf('/');
        if (slash >= 0) out = out.substring(slash + 1);
        while (out.startsWith("@")) out = out.substring(1);
        int query = out.indexOf('?');
        if (query >= 0) out = out.substring(0, query);
        return out.trim();
    }
}
