package mi.tiktokmi;

import android.app.Activity;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;

/** Activity-owned caption controls; playback observations are supplied by the caller. */
final class LabSubtitleWindow {
    private final Activity activity;
    private final FrameLayout host;
    private final SharedPreferences preferences;
    private final Runnable dismissed;
    private final Rect bounds = new Rect();
    private LinearLayout card;
    private ScrollView scroll;
    private TextView chinese, original, hint, clock, chineseToggle, originalToggle;
    private ImageButton playback;
    private Drawable playImage, pauseImage;
    private LabRecord record;
    private LabRecord projectedRecord;
    private List<LabCue> projectedSource, projectedSaved, displayed = Collections.emptyList();
    private String projectedHash;
    private boolean projectedSentence;
    private long projectedRevision;
    private String sourceKey = "", dismissedKey = "";
    private long position, duration;
    private boolean playing, drawnPlaying, hasPlaybackState, geometryLoaded;
    private int languageMode = -1, font = -1, opacity = -1;
    private int left, top, width, height;

    LabSubtitleWindow(Activity activity, FrameLayout host, Runnable dismissed) {
        this.activity = activity;
        this.host = host;
        this.dismissed = dismissed;
        preferences = LabConfig.prefs(activity);
        host.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (card != null && card.getParent() == host) layout();
        });
    }

    void render(LabRecord next, long position, long duration, boolean playing) {
        if (next == null || activity.isFinishing() || activity.isDestroyed()) { hide(); return; }
        String key = next.key();
        if (!key.equals(sourceKey)) {
            sourceKey = key;
            dismissedKey = "";
        }
        this.record = next;
        this.position = Math.max(0, position);
        this.duration = Math.max(0, duration > 0 ? duration : next.durationMs);
        this.playing = playing;
        if (key.equals(dismissedKey)) return;
        if (card == null) create();
        if (card.getParent() == null) {
            host.addView(card, new FrameLayout.LayoutParams(1, 1, Gravity.TOP | Gravity.LEFT));
            layout();
        }
        style();
        showCue();
        String time = LabUi.time(this.position) + " / " + LabUi.time(this.duration);
        text(clock, time);
        if (!hasPlaybackState || drawnPlaying != playing) {
            hasPlaybackState = true; drawnPlaying = playing;
            playback.setImageDrawable(playing ? pauseImage : playImage);
            String label = playing ? "暂停视频" : "播放视频";
            playback.setContentDescription(label);
            if (Build.VERSION.SDK_INT >= 26) playback.setTooltipText(label);
        }
    }

    void hide() {
        if (card != null && card.getParent() == host) host.removeView(card);
    }

    void restore() {
        dismissedKey = "";
    }

    boolean isVisible() { return card != null && card.getParent() == host && card.getVisibility() == View.VISIBLE; }

    private void create() {
        card = LabUi.column(activity);
        card.setElevation(dp(10));
        card.setClipToOutline(true);
        card.setPadding(dp(6), dp(2), dp(6), 0);
        card.setOnClickListener(v -> { });

        LinearLayout header = LabUi.row(activity);
        header.addView(icon("captions", "打开当前字幕资料", () -> {
            if (record != null) Lab.open(activity, "detail", record);
        }));
        chineseToggle = language("中", "显示或隐藏中文字幕", 1);
        originalToggle = language("原", "显示或隐藏原文字幕", 2);
        header.addView(chineseToggle); header.addView(originalToggle);
        ImageButton grip = icon("grip", "拖动字幕窗", () -> { });
        header.addView(grip, new LinearLayout.LayoutParams(0, dp(40), 1));
        grip.setOnTouchListener(gesture(false));
        header.addView(icon("tune", "字幕显示设置", this::settings));
        header.addView(icon("close", "关闭当前视频的字幕窗", () -> {
            dismissedKey = sourceKey; hide(); dismissed.run();
        }));
        card.addView(header, new LinearLayout.LayoutParams(-1, dp(44)));

        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setPadding(dp(12), dp(2), dp(12), dp(2));
        LinearLayout body = LabUi.column(activity);
        body.setGravity(Gravity.CENTER_VERTICAL);
        chinese = LabUi.text(activity, "", 18, 0xFFFFFFFF);
        original = LabUi.text(activity, "", 16, 0xFFBBBBBB);
        original.setPadding(0, dp(6), 0, 0);
        chinese.setTextIsSelectable(true); original.setTextIsSelectable(true);
        hint = LabUi.text(activity, "", 11, 0xFF999999);
        hint.setPadding(0, dp(8), 0, 0);
        body.addView(chinese); body.addView(original); body.addView(hint);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -1));
        card.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = LabUi.row(activity);
        playback = icon("play", "播放视频", () -> {
            if (record == null || !LabPlayback.toggle(record.id))
                LabUi.notice(activity, "当前播放器暂不支持播放控制，请使用视频原有控件");
        });
        playImage = playback.getDrawable();
        pauseImage = icon("pause", "暂停视频", () -> { }).getDrawable();
        footer.addView(playback);
        clock = LabUi.text(activity, "", 11, 0xFFBBBBBB);
        footer.addView(clock, new LinearLayout.LayoutParams(0, -2, 1));
        ImageButton resize = icon("resize", "拖动调整字幕窗大小", () -> { });
        resize.setOnTouchListener(gesture(true));
        footer.addView(resize);
        card.addView(footer, new LinearLayout.LayoutParams(-1, dp(42)));
    }

    private ImageButton icon(String name, String label, Runnable action) {
        ImageButton button = LabUi.icon(activity, name, label, action);
        button.setPadding(dp(10), dp(10), dp(10), dp(10));
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return button;
    }

    private TextView language(String label, String description, int bit) {
        TextView button = LabUi.text(activity, label, 13, 0xFFFFFFFF);
        button.setGravity(Gravity.CENTER);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        button.setContentDescription(description);
        button.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(description);
        button.setOnClickListener(v -> {
            int mode = mode() ^ bit;
            if (mode == 0) { LabUi.notice(activity, "请至少保留一种字幕语言"); return; }
            preferences.edit().putInt("subtitle_mode", mode).apply();
            style(); showCue();
        });
        return button;
    }

    private int mode() {
        int value = preferences.getInt("subtitle_mode", 3) & 3;
        return value == 0 ? 3 : value;
    }

    private void style() {
        int nextMode = mode();
        if (languageMode != nextMode) {
            languageMode = nextMode;
            chinese.setVisibility((languageMode & 1) != 0 ? View.VISIBLE : View.GONE);
            original.setVisibility((languageMode & 2) != 0 ? View.VISIBLE : View.GONE);
            languageStyle(chineseToggle, (languageMode & 1) != 0);
            languageStyle(originalToggle, (languageMode & 2) != 0);
        }
        int nextFont = clamp(preferences.getInt("subtitle_font", 18), 12, 30);
        if (font != nextFont) {
            font = nextFont; chinese.setTextSize(font); original.setTextSize(Math.max(12, font - 2));
        }
        int nextOpacity = clamp(preferences.getInt("subtitle_opacity", 85), 35, 100);
        if (opacity != nextOpacity) {
            opacity = nextOpacity;
            card.setBackground(LabUi.background(activity, ((opacity * 255 / 100) << 24) | 0x00111111, 16));
        }
    }

    private void languageStyle(TextView button, boolean selected) {
        button.setTextColor(selected ? 0xFFFFFFFF : 0xFF888888);
        button.setBackground(LabUi.touch(activity, selected ? 0xFF414141 : 0, 8));
        button.setSelected(selected);
        button.setContentDescription((button == chineseToggle ? "中文字幕" : "原文字幕") + (selected ? "，已显示" : "，已隐藏"));
    }

    private void showCue() {
        if (record == null) return;
        boolean sentence = LabSubtitleReading.preferred(activity);
        if (projectedRecord != record || projectedSource != record.cues || projectedSaved != record.sentenceCues
            || projectedRevision != record.updatedAt || projectedSentence != sentence
            || !same(projectedHash, record.sentenceSourceHash)) {
            displayed = LabSubtitleReading.display(record, sentence);
            projectedRecord = record; projectedSource = record.cues; projectedSaved = record.sentenceCues;
            projectedRevision = record.updatedAt; projectedSentence = sentence; projectedHash = record.sentenceSourceHash;
        }
        int index = LabSubtitleReading.activeIndex(displayed, position, playing,
            preferences.getBoolean("subtitle_hold_gaps", true));
        String translated = "", source = "", state;
        if (index >= 0) {
            LabCue cue = displayed.get(index);
            translated = cue.translation == null ? "" : cue.translation;
            source = cue.text == null ? "" : cue.text;
            if (translated.trim().isEmpty()) translated = "本段中文翻译待生成";
            state = playing ? "播放中" : "已暂停";
        } else if (displayed == null || displayed.isEmpty()) {
            translated = "生成双语字幕后将在这里显示";
            source = "";
            state = record.error == null || record.error.isEmpty() ? "打开字幕资料以生成或重试" : "字幕尚未完成，请打开资料查看";
        } else {
            translated = "此时段暂无字幕";
            source = "";
            state = record.transcriptionComplete ? "片段之间的停顿" : "字幕尚未完成";
        }
        if ((languageMode & 1) == 0 && source.isEmpty()) source = translated;
        boolean changed = !translated.contentEquals(chinese.getText()) || !source.contentEquals(original.getText());
        text(chinese, translated); text(original, source); text(hint, state);
        if (changed) scroll.scrollTo(0, 0);
    }

    private void settings() {
        LinearLayout body = LabUi.column(activity);
        body.setPadding(dp(22), dp(12), dp(22), dp(8));
        RadioGroup segmentation = new RadioGroup(activity);
        RadioButton sentence = new RadioButton(activity), original = new RadioButton(activity);
        sentence.setId(View.generateViewId()); original.setId(View.generateViewId());
        sentence.setText("优先完整句"); original.setText("原始分段");
        sentence.setTextColor(LabUi.ink(activity)); original.setTextColor(LabUi.ink(activity));
        segmentation.addView(sentence); segmentation.addView(original);
        segmentation.check(LabSubtitleReading.preferred(activity) ? sentence.getId() : original.getId());
        body.addView(segmentation);
        TextView timing = LabUi.text(activity, "句内切分时间为估算，原始分段时间保留", 12, LabUi.ink(activity));
        body.addView(timing);
        CheckBox holdGaps = new CheckBox(activity);
        holdGaps.setText("间隔保留上一句"); holdGaps.setTextColor(LabUi.ink(activity));
        holdGaps.setChecked(preferences.getBoolean("subtitle_hold_gaps", true));
        body.addView(holdGaps);
        body.addView(LabUi.text(activity, "保留到下一句出现；关闭后仍会保留短间隔和暂停时的字幕", 12, LabUi.ink(activity)));
        int initialFont = clamp(preferences.getInt("subtitle_font", 18), 12, 30);
        int initialOpacity = clamp(preferences.getInt("subtitle_opacity", 85), 35, 100);
        TextView fontLabel = LabUi.text(activity, "字号  " + initialFont, 14, LabUi.INK);
        body.addView(fontLabel);
        SeekBar fontBar = slider(18, initialFont - 12);
        body.addView(fontBar, new LinearLayout.LayoutParams(-1, dp(44)));
        TextView opacityLabel = LabUi.text(activity, "背景不透明度  " + initialOpacity + "%", 14, LabUi.INK);
        body.addView(opacityLabel);
        SeekBar opacityBar = slider(65, initialOpacity - 35);
        body.addView(opacityBar, new LinearLayout.LayoutParams(-1, dp(44)));
        fontBar.setOnSeekBarChangeListener(change(value -> text(fontLabel, "字号  " + (value + 12))));
        opacityBar.setOnSeekBarChangeListener(change(value -> text(opacityLabel, "背景不透明度  " + (value + 35) + "%")));
        android.app.AlertDialog dialog = LabUi.dialog(activity, "字幕显示")
            .setView(body).setNegativeButton("取消", null).setPositiveButton("保存", (d, which) -> {
                preferences.edit().putInt("subtitle_font", fontBar.getProgress() + 12)
                    .putInt("subtitle_opacity", opacityBar.getProgress() + 35)
                    .putBoolean("subtitle_hold_gaps", holdGaps.isChecked())
                    .putString("subtitle_segmentation", segmentation.getCheckedRadioButtonId() == original.getId() ? "original" : "sentence").apply();
                style(); showCue();
            }).create();
        dialog.show();
    }

    private SeekBar slider(int maximum, int progress) {
        SeekBar bar = new SeekBar(activity);
        bar.setMax(maximum); bar.setProgress(progress);
        bar.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity)));
        bar.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity)));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(LabUi.lineColor(activity)));
        return bar;
    }

    private interface Progress { void changed(int progress); }
    private SeekBar.OnSeekBarChangeListener change(Progress action) {
        return new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean user) { action.changed(progress); }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        };
    }

    private View.OnTouchListener gesture(boolean resize) {
        return new View.OnTouchListener() {
            float downX, downY;
            int oldLeft, oldTop, oldWidth, oldHeight;
            boolean moved;
            final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX(); downY = event.getRawY();
                    oldLeft = left; oldTop = top; oldWidth = width; oldHeight = height; moved = false;
                    host.requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = Math.round(event.getRawX() - downX), dy = Math.round(event.getRawY() - downY);
                    if (!moved && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                    moved = true;
                    if (resize) { width = oldWidth + dx; height = oldHeight + dy; }
                    else { left = oldLeft + dx; top = oldTop + dy; }
                    layout();
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    host.requestDisallowInterceptTouchEvent(false);
                    if (moved) saveGeometry();
                    else if (event.getActionMasked() == MotionEvent.ACTION_UP) view.performClick();
                    return true;
                }
                return true;
            }
        };
    }

    private void layout() {
        int hostWidth = host.getWidth(), hostHeight = host.getHeight();
        if (hostWidth <= 0 || hostHeight <= 0 || card == null) return;
        safeBounds(hostWidth, hostHeight);
        if (!geometryLoaded) {
            width = Math.round(normal("subtitle_w", Math.min(.92f, dp(420) / (float) hostWidth)) * hostWidth);
            height = Math.round(normal("subtitle_h", Math.min(.4f, dp(238) / (float) hostHeight)) * hostHeight);
            left = Math.round(normal("subtitle_x", .04f) * hostWidth);
            top = Math.round(normal("subtitle_y", .55f) * hostHeight);
            geometryLoaded = true;
        }
        int availableWidth = Math.max(1, bounds.width()), availableHeight = Math.max(1, bounds.height());
        width = clamp(width, Math.min(dp(264), availableWidth), availableWidth);
        height = clamp(height, Math.min(dp(180), availableHeight), availableHeight);
        left = clamp(left, bounds.left, bounds.right - width);
        top = clamp(top, bounds.top, bounds.bottom - height);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        if (params.width != width || params.height != height || params.leftMargin != left || params.topMargin != top) {
            params.width = width; params.height = height; params.leftMargin = left; params.topMargin = top;
            params.gravity = Gravity.TOP | Gravity.LEFT;
            card.setLayoutParams(params);
        }
    }

    private void safeBounds(int width, int height) {
        int gap = dp(6);
        bounds.set(gap, gap, Math.max(gap + 1, width - gap), Math.max(gap + 1, height - gap));
        Rect visible = new Rect(); int[] location = new int[2];
        host.getWindowVisibleDisplayFrame(visible); host.getLocationOnScreen(location);
        if (visible.width() > 0 && visible.height() > 0) {
            int l = Math.max(bounds.left, visible.left - location[0] + gap);
            int t = Math.max(bounds.top, visible.top - location[1] + gap);
            int r = Math.min(bounds.right, visible.right - location[0] - gap);
            int b = Math.min(bounds.bottom, visible.bottom - location[1] - gap);
            if (r > l && b > t) bounds.set(l, t, r, b);
        }
        if (Build.VERSION.SDK_INT >= 23) {
            WindowInsets insets = host.getRootWindowInsets();
            if (insets != null) {
                View root = host.getRootView(); int[] rootLocation = new int[2]; root.getLocationOnScreen(rootLocation);
                int l = insets.getSystemWindowInsetLeft(), t = insets.getSystemWindowInsetTop();
                int r = insets.getSystemWindowInsetRight(), b = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 30) {
                    android.graphics.Insets all = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    l = Math.max(l, all.left); t = Math.max(t, all.top); r = Math.max(r, all.right); b = Math.max(b, all.bottom);
                }
                int safeLeft = Math.max(bounds.left, rootLocation[0] + l - location[0] + gap);
                int safeTop = Math.max(bounds.top, rootLocation[1] + t - location[1] + gap);
                int safeRight = Math.min(bounds.right, rootLocation[0] + root.getWidth() - r - location[0] - gap);
                int safeBottom = Math.min(bounds.bottom, rootLocation[1] + root.getHeight() - b - location[1] - gap);
                if (safeRight > safeLeft && safeBottom > safeTop) bounds.set(safeLeft, safeTop, safeRight, safeBottom);
            }
        }
    }

    private float normal(String key, float fallback) {
        float value = preferences.getFloat(key, fallback);
        return Float.isNaN(value) || Float.isInfinite(value) ? fallback : Math.max(0, Math.min(1, value));
    }

    private void saveGeometry() {
        if (host.getWidth() <= 0 || host.getHeight() <= 0) return;
        preferences.edit().putFloat("subtitle_x", left / (float) host.getWidth())
            .putFloat("subtitle_y", top / (float) host.getHeight())
            .putFloat("subtitle_w", width / (float) host.getWidth())
            .putFloat("subtitle_h", height / (float) host.getHeight()).apply();
    }

    private static void text(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private static boolean same(String first, String second) { return first == null ? second == null : first.equals(second); }

    private int dp(float value) { return LabUi.dp(activity, value); }
    private static int clamp(int value, int minimum, int maximum) { return Math.max(minimum, Math.min(maximum, value)); }
}
