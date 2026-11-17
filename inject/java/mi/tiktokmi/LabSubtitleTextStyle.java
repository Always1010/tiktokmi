package mi.tiktokmi;

import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.widget.TextView;

/** Typography belongs to a language, independently of its position in a pair. */
final class LabSubtitleTextStyle {
    static final String[] FAMILIES = {"sans-serif", "serif", "monospace"};
    static final String[] FAMILY_NAMES = {"无衬线", "衬线", "等宽"};
    int size, weight, opacity, lineHeight;
    String family = "sans-serif", color = "";

    LabSubtitleTextStyle(int size, int weight, int opacity) {
        this.size = size; this.weight = weight; this.opacity = opacity; lineHeight = 150;
    }
    static LabSubtitleTextStyle read(SharedPreferences prefs, String prefix, LabSubtitleTextStyle fallback) {
        LabSubtitleTextStyle style = new LabSubtitleTextStyle(
            limit(integer(prefs, prefix + "size", fallback.size), 12, 32),
            validWeight(integer(prefs, prefix + "weight", fallback.weight)),
            limit(integer(prefs, prefix + "opacity", fallback.opacity), 0, 100));
        style.lineHeight = limit(integer(prefs, prefix + "line_height", fallback.lineHeight), 100, 200);
        String family = string(prefs, prefix + "family", fallback.family);
        for (String value : FAMILIES) if (value.equals(family)) style.family = value;
        String color = string(prefs, prefix + "color", fallback.color);
        style.color = validColor(color) ? color : fallback.color;
        return style;
    }
    void save(SharedPreferences.Editor editor, String prefix) {
        editor.putInt(prefix + "size", size).putInt(prefix + "weight", weight).putInt(prefix + "opacity", opacity)
            .putInt(prefix + "line_height", lineHeight).putString(prefix + "family", family).putString(prefix + "color", color);
    }
    void apply(TextView view, int themeInk) {
        view.setTextSize(size);
        view.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        view.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        view.setIncludeFontPadding(false); view.setLineSpacing(0, lineHeight / 100f);
        String name = weight == 500 && family.equals("sans-serif") ? "sans-serif-medium" : family;
        Typeface face = Typeface.create(name, weight >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        if (android.os.Build.VERSION.SDK_INT >= 28) face = Typeface.create(face, weight, false);
        view.setTypeface(face); view.setTextColor(ink(themeInk));
    }
    int ink(int themeInk) { return LabSubtitleTheme.alpha(LabSubtitleTheme.color(color, themeInk), opacity); }
    String key() { return size + ":" + weight + ":" + opacity + ":" + lineHeight + ":" + family + ":" + color; }
    static boolean validColor(String value) { return value != null && (value.isEmpty() || value.matches("#[0-9a-fA-F]{6}")); }
    static int validWeight(int value) { return value == 400 || value == 600 || value == 700 ? value : 500; }
    static int integer(SharedPreferences prefs, String key, int fallback) { try { return prefs.getInt(key, fallback); } catch (ClassCastException e) { return fallback; } }
    static String string(SharedPreferences prefs, String key, String fallback) { try { String value = prefs.getString(key, fallback); return value == null ? fallback : value; } catch (ClassCastException e) { return fallback; } }
    static int limit(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
}
