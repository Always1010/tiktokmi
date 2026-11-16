package mi.tiktokmi;

import android.graphics.Color;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Local colour helpers and compatibility for retired profile gradients. */
public final class Gradient {

    /** How many colours a gradient may have, matching the server. */
    public static final int FEWEST = 2;
    public static final int MOST = 5;

    /** What is offered before anybody has chosen anything. */
    private static final int[] SUGGESTED = {0xFFFF6FA5, 0xFF7B61FF};

    private Gradient() {}

    public interface Said {
        void said(boolean ok, String trouble);
    }

    /** The colours the server currently has for this account. */
    public static int[] mine() {
        String uid = Account.id();
        int[] have = uid == null ? null : Looks.of(uid);
        return have == null ? null : have.clone();
    }

    /** What the picker starts from. */
    public static List<Integer> starting() {
        List<Integer> out = new ArrayList<Integer>();
        int[] have = mine();
        if (have != null) {
            for (int colour : have) out.add(colour);
        } else {
            for (int colour : SUGGESTED) out.add(colour);
        }
        return out;
    }

    public static void save(final List<Integer> colours, final Said then) {
        answer(then, false, Text.GRADIENT_REFUSED);
    }

    /** Stop having one. */
    public static void drop(final Said then) {
        answer(then, false, Text.GRADIENT_REFUSED);
    }

    static String hex(int colour) {
        return String.format("%06X", colour & 0xFFFFFF);
    }

    /** One colour from hue, saturation and value, which is what the picker holds. */
    public static int from(int hue, int saturation, int value) {
        return Color.HSVToColor(new float[]{hue % 360, saturation / 100f, value / 100f});
    }

    public static int[] hsv(int colour) {
        float[] out = new float[3];
        Color.colorToHSV(colour, out);
        return new int[]{(int) out[0], Math.round(out[1] * 100), Math.round(out[2] * 100)};
    }

    private static void answer(final Said then, final boolean ok, final String trouble) {
        if (then == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                then.said(ok, trouble);
            }
        });
    }
}
