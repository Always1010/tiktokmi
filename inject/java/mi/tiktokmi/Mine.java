package mi.tiktokmi;

import android.os.Handler;
import android.os.Looper;
import java.util.ArrayList;
import java.util.List;

/** Compatibility for local screens after account badge services were removed. */
public final class Mine {
    private Mine() {}
    public static final String PROVE = "prove";
    public static final class Held {
        public final String id;
        public boolean shown;
        Held(String id, boolean shown) { this.id = id; this.shown = shown; }
    }
    public interface Said { void said(boolean ok, String trouble); }
    public static boolean tookFresh() { return false; }
    public static List<Held> held() { return new ArrayList<>(); }
    public static boolean holds(String id) { return false; }
    public static boolean anything() { return false; }
    static String token() { return ""; }
    static void gotKey(String uid, String token) {}
    public static void ask(Runnable then) {
        if (then != null) new Handler(Looper.getMainLooper()).post(then);
    }
    public static boolean everAsked() { return true; }
    public static void save(List<Held> order, Said then) { unavailable(then); }
    static boolean asksForProof(Net.Said said) { return false; }
    public static void takeFree(Said then) { unavailable(then); }
    public static boolean hasFree() { return false; }
    private static void unavailable(Said then) {
        if (then != null) new Handler(Looper.getMainLooper()).post(() -> then.said(false, Text.ADMIN_FAILED));
    }
}
