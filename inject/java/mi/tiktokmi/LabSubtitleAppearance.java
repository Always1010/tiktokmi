package mi.tiktokmi;

import android.app.Activity;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared display preferences for the window, transcript and appearance preview. */
final class LabSubtitleAppearance {
    int opacity, minHeight, maxHeight, background, foreground, gap;
    String theme, order;
    LabSubtitleTextStyle chinese, original;
    private LabSubtitleAppearance() { }
    static LabSubtitleAppearance read(SharedPreferences prefs) {
        LabSubtitleAppearance style = new LabSubtitleAppearance();
        style.opacity = limit(integer(prefs, "subtitle_opacity", 78), 0, 100);
        style.minHeight = limit(integer(prefs, "subtitle_min_height", 104), 80, 220);
        style.maxHeight = limit(integer(prefs, "subtitle_max_height", 320), 220, 480);
        style.theme = LabSubtitleTheme.normalize(string(prefs, "subtitle_theme", "cinema"));
        style.background = LabSubtitleTheme.color(string(prefs, "subtitle_background", "#17191E"), 0xFF17191E);
        style.foreground = LabSubtitleTheme.color(string(prefs, "subtitle_text_color", "#FFFFFF"), 0xFFFFFFFF);
        style.recommend();
        // Read old preferences without writing: cancelling the editor must be side-effect free.
        if (prefs.contains("subtitle_font") || prefs.contains("subtitle_weight") || prefs.contains("subtitle_text_color")) {
            int font = limit(integer(prefs, "subtitle_font", 20), 12, 32);
            int weight = LabSubtitleTextStyle.validWeight(integer(prefs, "subtitle_weight", 500));
            style.chinese = new LabSubtitleTextStyle(font, weight, 100);
            style.original = new LabSubtitleTextStyle(Math.max(12, font - 2), weight, 72);
            if (style.theme.equals("custom")) style.chinese.color = style.original.color = LabSubtitleTheme.hex(style.foreground);
        }
        style.chinese = LabSubtitleTextStyle.read(prefs, "subtitle_chinese_", style.chinese);
        style.original = LabSubtitleTextStyle.read(prefs, "subtitle_source_", style.original);
        style.order = "chinese_first".equals(string(prefs, "subtitle_order", "source_first")) ? "chinese_first" : "source_first";
        style.gap = limit(integer(prefs, "subtitle_language_gap", 9), 0, 32);
        return style;
    }
    void recommend() {
        chinese = new LabSubtitleTextStyle(18, 400, 100); original = new LabSubtitleTextStyle(20, 500, 100);
        order = "source_first"; gap = 9;
    }
    int background(boolean night) { return LabSubtitleTheme.alpha(LabSubtitleTheme.background(theme, night, background), opacity); }
    int foreground(boolean night) { return LabSubtitleTheme.foreground(theme, night, foreground); }
    void save(SharedPreferences prefs) {
        SharedPreferences.Editor editor = prefs.edit().putInt("subtitle_opacity", opacity)
            .putInt("subtitle_min_height", minHeight).putInt("subtitle_max_height", maxHeight).putString("subtitle_theme", theme)
            .putString("subtitle_background", LabSubtitleTheme.hex(background)).putString("subtitle_text_color", LabSubtitleTheme.hex(foreground))
            .putString("subtitle_order", order).putInt("subtitle_language_gap", gap);
        chinese.save(editor, "subtitle_chinese_"); original.save(editor, "subtitle_source_"); editor.apply();
    }
    String textKey() { return order + ":" + gap + ":" + chinese.key() + ":" + original.key(); }
    String orderName() { return sourceFirst() ? "原文在上 · 中文在下" : "中文在上 · 原文在下"; }
    boolean sourceFirst() { return "source_first".equals(order); }
    void apply(TextView zh, TextView source, int themeInk) { chinese.apply(zh, themeInk); original.apply(source, themeInk); }
    void arrange(LinearLayout container, TextView zh, TextView source) {
        TextView first = sourceFirst() ? source : zh, second = sourceFirst() ? zh : source;
        if (container.indexOfChild(first) < container.indexOfChild(second)) return;
        container.removeView(zh); container.removeView(source); container.addView(first); container.addView(second);
    }
    void spacing(TextView zh, TextView source) {
        boolean both = zh.getVisibility() == View.VISIBLE && source.getVisibility() == View.VISIBLE;
        zh.setPadding(0, both && sourceFirst() ? LabUi.dp(zh.getContext(), gap) : 0, 0, 0);
        source.setPadding(0, both && !sourceFirst() ? LabUi.dp(source.getContext(), gap) : 0, 0, 0);
    }
    static void showSettings(Activity activity, Runnable changed) { show(activity, changed); }
    static void show(Activity activity, Runnable saved) { LabSubtitleEditor.show(activity, saved); }
    static void showSegmentation(Activity activity, Runnable changed) {
        String[] choices = {"原始分段 · 保留转写分段和时间", "完整句子 · 按标点合并，长停顿处分开"};
        LabUi.dialog(activity, "分句方式").setSingleChoiceItems(choices, LabSubtitleReading.preferred(activity) ? 1 : 0, (dialog, which) -> {
            LabConfig.prefs(activity).edit().putString("subtitle_segmentation", which == 1 ? "sentence" : "original").apply(); changed.run();
        }).setNegativeButton("关闭", null).show();
    }
    private static int integer(SharedPreferences prefs, String key, int fallback) { return LabSubtitleTextStyle.integer(prefs, key, fallback); }
    private static String string(SharedPreferences prefs, String key, String fallback) { return LabSubtitleTextStyle.string(prefs, key, fallback); }
    private static int limit(int value, int min, int max) { return LabSubtitleTextStyle.limit(value, min, max); }
}
