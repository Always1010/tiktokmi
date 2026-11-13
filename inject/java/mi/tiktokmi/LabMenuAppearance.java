package mi.tiktokmi;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/** Appearance belongs to the laboratory menu, independently of account and subtitle settings. */
final class LabMenuAppearance {
    static final int DEFAULT_BACKGROUND = 0xFFF3F4F6;
    private static final String PREFIX = "menu_appearance_";
    private static final String[] KEYS = {"background", "transparency", "size", "blur", "dim", "radius"};
    final int backgroundColor, transparency, sizePercent, blurStrength, dimPercent, cornerRadiusDp;

    LabMenuAppearance() { this(DEFAULT_BACKGROUND, 0, 100, 25, -1, 24); }

    LabMenuAppearance(int backgroundColor, int transparency, int sizePercent, int blurStrength,
                      int dimPercent, int cornerRadiusDp) {
        this.backgroundColor = backgroundColor | 0xFF000000;
        this.transparency = clamp(transparency, 0, 100);
        this.sizePercent = clamp(sizePercent, 30, 150);
        this.blurStrength = clamp(blurStrength, 0, 100);
        this.dimPercent = clamp(dimPercent, -1, 100);
        this.cornerRadiusDp = clamp(cornerRadiusDp, 0, 100);
    }

    static LabMenuAppearance read(Context context) {
        SharedPreferences p = LabConfig.prefs(context);
        return new LabMenuAppearance(integer(p, 0, DEFAULT_BACKGROUND), integer(p, 1, 0),
            integer(p, 2, 100), integer(p, 3, 25), integer(p, 4, -1), integer(p, 5, 24));
    }

    void save(Context context) {
        int[] values = {backgroundColor, transparency, sizePercent, blurStrength, dimPercent, cornerRadiusDp};
        SharedPreferences.Editor editor = LabConfig.prefs(context).edit();
        for (int i = 0; i < KEYS.length; i++) editor.putInt(PREFIX + KEYS[i], values[i]);
        editor.apply();
    }

    static void reset(Context context) {
        SharedPreferences.Editor editor = LabConfig.prefs(context).edit();
        for (String key : KEYS) editor.remove(PREFIX + key);
        editor.apply();
    }

    float scale() { return sizePercent / 100f; }
    int panelColor() { return (backgroundColor & 0xFFFFFF) | ((int) ((100 - transparency) * 255 / 100f) << 24); }
    float blurRadiusDp() { return blurStrength * .64f; }
    int effectiveDimPercent(boolean blurSupported) {
        return dimPercent < 0 ? (blurSupported && blurStrength > 0 ? 18 : 32) : dimPercent;
    }
    int inkColor() { return lightBackground() ? 0xFF111111 : 0xFFFAFAFA; }
    int mutedColor() { return lightBackground() ? 0xFF616161 : 0xFFBFBFBF; }
    String colorText() { return String.format(Locale.ROOT, "#%06X", backgroundColor & 0xFFFFFF); }

    LabMenuAppearance withBackgroundColor(int value) { return new LabMenuAppearance(value, transparency, sizePercent, blurStrength, dimPercent, cornerRadiusDp); }
    LabMenuAppearance withTransparency(int value) { return new LabMenuAppearance(backgroundColor, value, sizePercent, blurStrength, dimPercent, cornerRadiusDp); }
    LabMenuAppearance withSizePercent(int value) { return new LabMenuAppearance(backgroundColor, transparency, value, blurStrength, dimPercent, cornerRadiusDp); }
    LabMenuAppearance withBlurStrength(int value) { return new LabMenuAppearance(backgroundColor, transparency, sizePercent, value, dimPercent, cornerRadiusDp); }
    LabMenuAppearance withDimPercent(int value) { return new LabMenuAppearance(backgroundColor, transparency, sizePercent, blurStrength, value, cornerRadiusDp); }
    LabMenuAppearance withCornerRadiusDp(int value) { return new LabMenuAppearance(backgroundColor, transparency, sizePercent, blurStrength, dimPercent, value); }

    static int parseColor(String value) {
        String clean = value == null ? "" : value.trim();
        if (!clean.matches("#[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Use #RRGGBB");
        return 0xFF000000 | Integer.parseInt(clean.substring(1), 16);
    }

    private boolean lightBackground() {
        double r = channel(backgroundColor >> 16), g = channel(backgroundColor >> 8), b = channel(backgroundColor);
        return .2126 * r + .7152 * g + .0722 * b > .179;
    }
    private static double channel(int color) {
        double value = (color & 255) / 255d;
        return value <= .04045 ? value / 12.92 : Math.pow((value + .055) / 1.055, 2.4);
    }
    private static int integer(SharedPreferences p, int index, int fallback) {
        try { return p.getInt(PREFIX + KEYS[index], fallback); }
        catch (ClassCastException invalidPreference) { return fallback; }
    }
    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
}
