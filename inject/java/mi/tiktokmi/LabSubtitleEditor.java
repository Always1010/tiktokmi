package mi.tiktokmi;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/** A draft editor shared by the caption toolbar and the settings page. */
final class LabSubtitleEditor {
    private final Activity activity;
    private final SharedPreferences prefs;
    private final LabSubtitleAppearance draft;
    private final LinearLayout shell, preview, body, languagePanel, orderPanel, gapPanel;
    private final TextView chinese, original;
    private int language;
    private String segmentation;
    private EditText background, foreground;
    private Runnable drawThemes;

    private LabSubtitleEditor(Activity activity) {
        this.activity = activity; prefs = LabConfig.prefs(activity); draft = LabSubtitleAppearance.read(prefs);
        segmentation = LabSubtitleReading.preferred(activity) ? "sentence" : "original";
        shell = LabUi.column(activity); shell.setPadding(dp(18), dp(12), dp(18), 0);
        shell.addView(LabUi.text(activity, "双语预览 · 可滚动查看", 12, LabUi.MUTED));
        preview = LabUi.column(activity); preview.setPadding(dp(14), dp(12), dp(14), dp(12));
        chinese = LabUi.textExact(activity, "慢下来，你会看见更多。", 18, -1);
        original = LabUi.textExact(activity, "Slow down. There is more to see.", 20, -1);
        preview.addView(chinese); preview.addView(original);
        ScrollView sample = new ScrollView(activity); sample.setFillViewport(true); sample.addView(preview);
        shell.addView(sample, new LinearLayout.LayoutParams(-1, dp(138)));
        ScrollView scroll = new ScrollView(activity); body = LabUi.column(activity); scroll.addView(body);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        orderPanel = LabUi.column(activity); body.addView(orderPanel); drawOrder();
        choices(body, "分别设置文字", new String[]{"原文样式", "中文样式"}, 0, value -> { language = value; drawLanguage(); });
        languagePanel = LabUi.column(activity); body.addView(languagePanel); drawLanguage();
        body.addView(LabUi.item(activity, "refresh", "恢复推荐排版", "原文在上，原文 20 sp / 中文 18 sp", false, () -> {
            draft.recommend(); drawOrder(); drawLanguage(); drawGap(); update();
        }));
        gapPanel = LabUi.column(activity); body.addView(gapPanel); drawGap();
        themes();
        range(body, "浮窗背景不透明度", "%", 0, 100, draft.opacity, value -> { draft.opacity = value; update(); });
        range(body, "浮窗最小高度", " dp", 80, 220, draft.minHeight, value -> draft.minHeight = value);
        range(body, "浮窗最大高度", " dp", 220, 480, draft.maxHeight, value -> draft.maxHeight = value);
        body.addView(LabUi.text(activity, "文字样式与双语顺序也用于完整字幕页。浮窗顶部固定，长字幕向下展开，超出可用高度时分页。", 12, LabUi.MUTED));
        choices(body, "分句方式", new String[]{"原始分段", "完整句子"}, segmentation.equals("sentence") ? 1 : 0, value -> segmentation = value == 1 ? "sentence" : "original");
        update();
    }
    static void show(Activity activity, Runnable saved) {
        LabSubtitleEditor editor = new LabSubtitleEditor(activity);
        AlertDialog dialog = LabUi.dialog(activity, "字幕设置").setView(editor.shell)
            .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(d -> {
            if (dialog.getWindow() != null) dialog.getWindow().setLayout(-1, Math.round(activity.getResources().getDisplayMetrics().heightPixels * .85f));
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                if (!editor.valid()) { LabUi.notice(activity, "颜色请填写 # 加六位十六进制数字；语言文字颜色留空可跟随主题"); return; }
                editor.draft.save(editor.prefs);
                editor.prefs.edit().putString("subtitle_segmentation", editor.segmentation).apply();
                saved.run(); dialog.dismiss();
            });
        });
        dialog.show();
    }
    private void drawOrder() {
        orderPanel.removeAllViews();
        choices(orderPanel, "双语顺序", new String[]{"原文在上", "中文在上"}, draft.sourceFirst() ? 0 : 1, value -> {
            draft.order = value == 0 ? "source_first" : "chinese_first"; update();
        });
    }
    private void drawGap() {
        gapPanel.removeAllViews();
        range(gapPanel, "两种语言之间的间距", " dp", 0, 32, draft.gap, value -> { draft.gap = value; update(); });
    }
    private void drawLanguage() {
        languagePanel.removeAllViews(); LabSubtitleTextStyle style = language == 0 ? draft.original : draft.chinese;
        int family = 0; for (int i = 0; i < LabSubtitleTextStyle.FAMILIES.length; i++) if (LabSubtitleTextStyle.FAMILIES[i].equals(style.family)) family = i;
        choices(languagePanel, "字体", LabSubtitleTextStyle.FAMILY_NAMES, family, value -> { style.family = LabSubtitleTextStyle.FAMILIES[value]; update(); });
        languagePanel.addView(LabUi.text(activity, "使用手机系统字体，缺少的中英文字形由系统补齐。", 12, LabUi.MUTED));
        range(languagePanel, "字号", " sp", 12, 32, style.size, value -> { style.size = value; update(); });
        int[] weights = {400, 500, 600, 700}; int selected = 0;
        for (int i = 0; i < weights.length; i++) if (style.weight == weights[i]) selected = i;
        choices(languagePanel, "字重", new String[]{"常规", "适中", "半粗", "加粗"}, selected, value -> { style.weight = weights[value]; update(); });
        range(languagePanel, "行距", "%", 100, 200, style.lineHeight, value -> { style.lineHeight = value; update(); });
        range(languagePanel, "文字不透明度", "%", 0, 100, style.opacity, value -> { style.opacity = value; update(); });
        languagePanel.addView(LabUi.text(activity, "文字颜色 · 留空跟随所在界面的主题", 12, LabUi.INK));
        EditText color = LabUi.field(activity, "#RRGGBB", false); color.setSingleLine(true); color.setText(style.color); languagePanel.addView(color);
        watch(color, () -> { style.color = color.getText().toString().trim(); update(); });
    }
    private void update() {
        draft.apply(chinese, original, draft.foreground(LabUi.night(activity)));
        draft.arrange(preview, chinese, original); draft.spacing(chinese, original);
        preview.setBackground(LabUi.background(activity, draft.background(LabUi.night(activity)), 12));
    }
    private void themes() {
        body.addView(LabUi.text(activity, "浮窗主题配色", 14, LabUi.INK));
        LinearLayout themes = LabUi.column(activity); body.addView(themes);
        drawThemes = () -> {
            themes.removeAllViews();
            for (int row = 0; row < 3; row++) {
                LinearLayout line = LabUi.row(activity); themes.addView(line);
                for (int col = 0; col < 3; col++) {
                    int index = row * 3 + col; String id = LabSubtitleTheme.IDS[index];
                    TextView button = LabUi.textExact(activity, LabSubtitleTheme.NAMES[index] + (id.equals(draft.theme) ? " ✓" : ""), 12, LabSubtitleTheme.foreground(id, LabUi.night(activity), draft.foreground));
                    button.setGravity(Gravity.CENTER); button.setPadding(0, dp(12), 0, dp(12));
                    button.setBackground(LabUi.touch(activity, LabSubtitleTheme.background(id, LabUi.night(activity), draft.background), 9));
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1); params.setMargins(dp(3), dp(4), dp(3), dp(4)); line.addView(button, params);
                    button.setSelected(id.equals(draft.theme)); button.setFocusable(true); button.setContentDescription(LabSubtitleTheme.NAMES[index] + (id.equals(draft.theme) ? "，已选中" : ""));
                    button.setOnClickListener(v -> { draft.theme = id; drawThemes.run(); update(); });
                }
            }
        };
        drawThemes.run();
        body.addView(LabUi.text(activity, "浮窗自定义颜色（#RRGGBB）", 12, LabUi.MUTED));
        background = LabUi.field(activity, "背景颜色", false); foreground = LabUi.field(activity, "主题文字颜色", false);
        background.setText(LabSubtitleTheme.hex(draft.background)); foreground.setText(LabSubtitleTheme.hex(draft.foreground));
        background.setSingleLine(true); foreground.setSingleLine(true); body.addView(background); body.addView(foreground);
        Runnable colors = () -> {
            draft.theme = "custom";
            draft.background = LabSubtitleTheme.color(background.getText().toString().trim(), draft.background);
            draft.foreground = LabSubtitleTheme.color(foreground.getText().toString().trim(), draft.foreground);
            drawThemes.run(); update();
        };
        watch(background, colors); watch(foreground, colors);
    }
    private boolean valid() {
        return LabSubtitleTextStyle.validColor(draft.chinese.color) && LabSubtitleTextStyle.validColor(draft.original.color)
            && (!draft.theme.equals("custom") || background.getText().toString().trim().matches("#[0-9a-fA-F]{6}") && foreground.getText().toString().trim().matches("#[0-9a-fA-F]{6}"));
    }
    private interface Change { void set(int value); }
    private void choices(LinearLayout parent, String title, String[] labels, int selected, Change change) {
        parent.addView(LabUi.text(activity, title, 12, LabUi.INK)); LinearLayout row = LabUi.row(activity); parent.addView(row);
        TextView[] buttons = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int index = i; TextView button = LabUi.text(activity, labels[i], 12, LabUi.INK); buttons[i] = button;
            button.setGravity(Gravity.CENTER); button.setPadding(0, dp(12), 0, dp(12)); button.setFocusable(true);
            row.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
            button.setOnClickListener(v -> { select(buttons, labels, index); change.set(index); });
        }
        select(buttons, labels, selected);
    }
    private void select(TextView[] buttons, String[] labels, int selected) {
        for (int i = 0; i < buttons.length; i++) {
            boolean chosen = i == selected; buttons[i].setSelected(chosen); buttons[i].setText(labels[i] + (chosen ? " ✓" : ""));
            buttons[i].setBackground(LabUi.touch(activity, chosen ? LabUi.lineColor(activity) : LabUi.surface(activity), 8));
            buttons[i].setContentDescription(labels[i] + (chosen ? "，已选中" : ""));
        }
    }
    private void range(LinearLayout parent, String name, String unit, int min, int max, int initial, Change change) {
        TextView label = LabUi.text(activity, name + "  " + initial + unit, 12, LabUi.INK); label.setPadding(0, dp(14), 0, dp(4)); parent.addView(label);
        SeekBar bar = new SeekBar(activity); bar.setContentDescription(name); bar.setMax(max - min); bar.setProgress(initial - min);
        bar.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity))); bar.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity)));
        parent.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int progress, boolean user) { label.setText(name + "  " + (progress + min) + unit); change.set(progress + min); }
            public void onStartTrackingTouch(SeekBar b) { }
            public void onStopTrackingTouch(SeekBar b) { }
        });
    }
    private static void watch(EditText field, Runnable changed) {
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { changed.run(); }
            public void afterTextChanged(Editable s) { }
        });
    }
    private int dp(float value) { return LabUi.dp(activity, value); }
}
