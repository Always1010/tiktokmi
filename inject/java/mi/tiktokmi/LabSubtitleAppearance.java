package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/** One appearance editor for the floating window and the subtitle settings page. */
final class LabSubtitleAppearance {
    int font, opacity, weight, minHeight, maxHeight, background, foreground;
    String theme;
    private LabSubtitleAppearance() { }
    static LabSubtitleAppearance read(SharedPreferences prefs) {
        LabSubtitleAppearance style = new LabSubtitleAppearance();
        style.font = limit(integer(prefs, "subtitle_font", 20), 12, 32);
        style.opacity = limit(integer(prefs, "subtitle_opacity", 78), 0, 100);
        style.weight = integer(prefs, "subtitle_weight", 500); if (style.weight != 400 && style.weight != 500 && style.weight != 600 && style.weight != 700) style.weight = 500;
        style.minHeight = limit(integer(prefs, "subtitle_min_height", 104), 80, 220);
        style.maxHeight = limit(integer(prefs, "subtitle_max_height", 320), 220, 480);
        style.theme = LabSubtitleTheme.normalize(string(prefs, "subtitle_theme", "cinema"));
        style.background = LabSubtitleTheme.color(string(prefs, "subtitle_background", "#17191E"), 0xFF17191E);
        style.foreground = LabSubtitleTheme.color(string(prefs, "subtitle_text_color", "#FFFFFF"), 0xFFFFFFFF);
        return style;
    }
    int background(boolean night) { return LabSubtitleTheme.alpha(LabSubtitleTheme.background(theme, night, background), opacity); }
    int foreground(boolean night) { return LabSubtitleTheme.foreground(theme, night, foreground); }
    void save(SharedPreferences prefs) {
        prefs.edit().putInt("subtitle_font", font).putInt("subtitle_opacity", opacity).putInt("subtitle_weight", weight)
            .putInt("subtitle_min_height", minHeight).putInt("subtitle_max_height", maxHeight).putString("subtitle_theme", theme)
            .putString("subtitle_background", LabSubtitleTheme.hex(background)).putString("subtitle_text_color", LabSubtitleTheme.hex(foreground)).apply();
    }
    static void type(TextView view, int size, int weight) {
        view.setTextSize(size); view.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE); view.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE); view.setIncludeFontPadding(false); view.setLineSpacing(0, 1.5f);
        Typeface base = Typeface.create(weight >= 600 ? "sans-serif" : weight == 500 ? "sans-serif-medium" : "sans-serif", weight >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        if (android.os.Build.VERSION.SDK_INT >= 28) base = Typeface.create(base, weight, false);
        view.setTypeface(base);
    }
    static void showSettings(Activity activity, Runnable changed) {
        SharedPreferences prefs = LabConfig.prefs(activity);
        String[] choices = {"原始分段 · 保留转写分段和时间", "完整句子 · 按标点合并，长停顿处分开"};
        LabUi.dialog(activity, "字幕设置 · 分句方式")
            .setSingleChoiceItems(choices, LabSubtitleReading.preferred(activity) ? 1 : 0, (dialog, which) -> {
                prefs.edit().putString("subtitle_segmentation", which == 1 ? "sentence" : "original").apply();
                changed.run();
            })
            .setNeutralButton("外观设置", (dialog, which) -> show(activity, changed))
            .setNegativeButton("关闭", null).show();
    }

    static void show(Activity activity, Runnable saved) {
        SharedPreferences prefs = LabConfig.prefs(activity); LabSubtitleAppearance draft = read(prefs);
        LinearLayout shell = LabUi.column(activity); shell.setPadding(LabUi.dp(activity, 18), LabUi.dp(activity, 12), LabUi.dp(activity, 18), 0);
        LinearLayout preview = LabUi.column(activity); preview.setPadding(LabUi.dp(activity, 14), LabUi.dp(activity, 12), LabUi.dp(activity, 14), LabUi.dp(activity, 12));
        TextView chinese = LabUi.textExact(activity, "慢下来，看见更多。", 20, -1), source = LabUi.textExact(activity, "Slow down. See a little more.", 18, -1);
        preview.addView(chinese); preview.addView(source); shell.addView(preview);
        ScrollView scroll = new ScrollView(activity); LinearLayout body = LabUi.column(activity); scroll.addView(body); shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Runnable update = () -> { int ink = draft.foreground(LabUi.night(activity)); preview.setBackground(LabUi.background(activity, draft.background(LabUi.night(activity)), 12)); chinese.setTextColor(ink); source.setTextColor(LabSubtitleTheme.alpha(ink, 72)); type(chinese, draft.font, draft.weight); type(source, Math.max(12, draft.font - 2), draft.weight); };
        body.addView(LabUi.text(activity, "主题配色", 14, LabUi.INK));
        LinearLayout themes = LabUi.column(activity); body.addView(themes);
        final Runnable[] drawThemes = new Runnable[1];
        drawThemes[0] = () -> {
            themes.removeAllViews();
            for (int row = 0; row < 3; row++) {
                LinearLayout line = LabUi.row(activity); themes.addView(line);
                for (int col = 0; col < 3; col++) {
                    int index = row * 3 + col; String id = LabSubtitleTheme.IDS[index];
                    TextView button = LabUi.textExact(activity, LabSubtitleTheme.NAMES[index] + (id.equals(draft.theme) ? " ✓" : ""), 12, LabSubtitleTheme.foreground(id, LabUi.night(activity), draft.foreground));
                    button.setGravity(Gravity.CENTER); button.setPadding(0, LabUi.dp(activity, 12), 0, LabUi.dp(activity, 12));
                    button.setBackground(LabUi.touch(activity, LabSubtitleTheme.background(id, LabUi.night(activity), draft.background), 9));
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1); params.setMargins(LabUi.dp(activity, 3), LabUi.dp(activity, 4), LabUi.dp(activity, 3), LabUi.dp(activity, 4)); line.addView(button, params);
                    button.setSelected(id.equals(draft.theme)); button.setFocusable(true); button.setContentDescription(LabSubtitleTheme.NAMES[index] + (id.equals(draft.theme) ? "，已选中" : ""));
                    button.setOnClickListener(v -> { draft.theme = id; drawThemes[0].run(); update.run(); });
                }
            }
        };
        drawThemes[0].run();
        body.addView(LabUi.text(activity, "自定义颜色（#RRGGBB）", 12, LabUi.MUTED));
        EditText background = LabUi.field(activity, "背景颜色", false), foreground = LabUi.field(activity, "文字颜色", false);
        background.setText(LabSubtitleTheme.hex(draft.background)); foreground.setText(LabSubtitleTheme.hex(draft.foreground));
        background.setSingleLine(true); foreground.setSingleLine(true); body.addView(background); body.addView(foreground);
        TextWatcher colors = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (background.getText().toString().matches("#[0-9a-fA-F]{6}") && foreground.getText().toString().matches("#[0-9a-fA-F]{6}")) {
                    draft.background = LabSubtitleTheme.color(background.getText().toString(), draft.background); draft.foreground = LabSubtitleTheme.color(foreground.getText().toString(), draft.foreground);
                    draft.theme = "custom"; drawThemes[0].run(); update.run();
                }
            }
            public void afterTextChanged(Editable s) { }
        };
        background.addTextChangedListener(colors); foreground.addTextChangedListener(colors);
        range(activity, body, "字号", " sp", 12, 32, draft.font, value -> { draft.font = value; update.run(); });
        LinearLayout weights = LabUi.row(activity); body.addView(LabUi.text(activity, "字重", 12, LabUi.INK)); body.addView(weights);
        final TextView[] weightButtons = new TextView[4]; int[] values = {400, 500, 600, 700}; String[] labels = {"常规", "适中", "半粗", "加粗"};
        Runnable updateWeights = () -> { for (int i = 0; i < values.length; i++) { boolean selected = draft.weight == values[i]; weightButtons[i].setSelected(selected); weightButtons[i].setText(labels[i] + (selected ? " ✓" : "")); } };
        for (int i = 0; i < values.length; i++) {
            final int value = values[i]; TextView b = LabUi.text(activity, labels[i], 12, LabUi.INK); weightButtons[i] = b; b.setGravity(Gravity.CENTER); b.setPadding(0, LabUi.dp(activity, 12), 0, LabUi.dp(activity, 12)); b.setBackground(LabUi.touch(activity, LabUi.surface(activity), 8)); b.setFocusable(true);
            weights.addView(b, new LinearLayout.LayoutParams(0, -2, 1)); b.setOnClickListener(v -> { draft.weight = value; updateWeights.run(); update.run(); });
        }
        updateWeights.run();
        range(activity, body, "背景不透明度", "%", 0, 100, draft.opacity, value -> { draft.opacity = value; update.run(); });
        range(activity, body, "最小高度", " dp", 80, 220, draft.minHeight, value -> draft.minHeight = value);
        range(activity, body, "最大高度", " dp", 220, 480, draft.maxHeight, value -> draft.maxHeight = value);
        body.addView(LabUi.text(activity, "顶部和文字起点固定，字多向下展开；超过最大高度或下方可用区域时按播放进度分屏，也可手动翻页。", 12, LabUi.MUTED));
        update.run();
        AlertDialog dialog = LabUi.dialog(activity, "字幕显示").setView(shell).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, Math.round(activity.getResources().getDisplayMetrics().heightPixels * .85f));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (draft.theme.equals("custom") && (!background.getText().toString().matches("#[0-9a-fA-F]{6}") || !foreground.getText().toString().matches("#[0-9a-fA-F]{6}"))) {
                    LabUi.notice(activity, "颜色请填写 # 加六位十六进制数字"); return;
                }
                draft.save(prefs); saved.run(); dialog.dismiss();
            });
        });
        dialog.show();
    }
    private interface Change { void set(int value); }
    private static void range(Activity activity, LinearLayout body, String name, String unit, int min, int max, int initial, Change change) {
        TextView label = LabUi.text(activity, name + "  " + initial + unit, 12, LabUi.INK); label.setPadding(0, LabUi.dp(activity, 14), 0, LabUi.dp(activity, 4)); body.addView(label);
        SeekBar bar = new SeekBar(activity); bar.setMax(max - min); bar.setProgress(initial - min); bar.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity))); bar.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity)));
        body.addView(bar, new LinearLayout.LayoutParams(-1, LabUi.dp(activity, 40)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int progress, boolean user) { label.setText(name + "  " + (progress + min) + unit); change.set(progress + min); }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
    }
    private static int integer(SharedPreferences prefs, String key, int fallback) { try { return prefs.getInt(key, fallback); } catch (ClassCastException e) { return fallback; } }
    private static String string(SharedPreferences prefs, String key, String fallback) { try { return prefs.getString(key, fallback); } catch (ClassCastException e) { return fallback; } }
    private static int limit(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
}
