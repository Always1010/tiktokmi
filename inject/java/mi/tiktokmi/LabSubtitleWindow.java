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
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.ArrayList;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Activity-owned caption controls; playback observations are supplied by the caller. */
final class LabSubtitleWindow {
    private final Activity activity;
    private final FrameLayout host;
    private final SharedPreferences preferences;
    private final Runnable dismissed;
    private final ViewTreeObserver.OnPreDrawListener preDraw = this::verifyLayout;
    private final Rect bounds = new Rect();
    private FrameLayout card;
    private LinearLayout panel, header, body, pager;
    private ScrollView readingArea;
    private TextView pageLabel;
    private ImageButton previous, nextPage;
    private final List<ImageButton> buttons = new ArrayList<>();
    private LabSubtitleAppearance appearance;
    private String fullChinese = "", fullOriginal = "", pageKey = "", cueKey = "";
    private List<String[]> pages = Collections.emptyList();
    private int page, timelinePage = -1;
    private long cueStart, cueEnd;
    private TextView chinese, original, hint, clock, chineseToggle, originalToggle;
    private TextView measureChinese, measureOriginal;
    private final Map<String, Integer> measuredHeights = new HashMap<>();
    private String measurementKey = "", visiblePageKey = "";
    private int layoutExtra, layoutRepairs;
    private ImageButton playback, resize;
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
    private int languageMode = -1;
    private String styleKey = "";
    private int left, top, width, height;

    LabSubtitleWindow(Activity activity, FrameLayout host, Runnable dismissed) {
        this.activity = activity;
        this.host = host;
        this.dismissed = dismissed;
        preferences = LabConfig.prefs(activity);
        host.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (isVisible()) relayout();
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
        }
        style();
        showCue();
        layout();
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

    void displayFailed(RuntimeException failure) {
        dismissedKey = sourceKey;
        hide();
        card = null;
        buttons.clear();
        styleKey = "";
        hasPlaybackState = false;
        Diary.note("lab subtitle display: " + failure.getClass().getSimpleName());
    }

    boolean isVisible() { return card != null && card.getParent() == host && card.getVisibility() == View.VISIBLE; }

    private void create() {
        card = new FrameLayout(activity); card.setElevation(dp(10)); card.setClipToOutline(true); card.setOnClickListener(v -> { });
        if (Build.VERSION.SDK_INT >= 29) card.setForceDarkAllowed(false);
        panel = LabUi.column(activity); card.addView(panel, new FrameLayout.LayoutParams(-1, -1));
        header = LabUi.row(activity); header.setPadding(dp(5), 0, dp(5), 0);
        View.OnTouchListener drag = gesture(false); header.setOnTouchListener(drag);
        ImageButton grip = icon("grip", "拖动字幕窗", () -> { }); grip.setPadding(dp(5), dp(8), dp(5), dp(8));
        header.addView(grip, new LinearLayout.LayoutParams(dp(24), dp(32))); grip.setOnTouchListener(drag);
        chineseToggle = language("中", "显示或隐藏中文字幕", 1); originalToggle = language("原", "显示或隐藏原文字幕", 2);
        header.addView(chineseToggle); header.addView(originalToggle);
        View space = new View(activity); space.setOnTouchListener(drag); space.setContentDescription("拖动字幕窗");
        header.addView(space, new LinearLayout.LayoutParams(0, -1, 1));
        playback = icon("play", "播放视频", () -> { if (record == null || !LabPlayback.toggle(record.id)) LabUi.notice(activity, "当前播放器暂不支持播放控制，请使用视频原有控件"); });
        playImage = playback.getDrawable(); pauseImage = icon("pause", "暂停视频", () -> { }).getDrawable();
        header.addView(playback); header.addView(icon("tune", "字幕设置", this::settings));
        header.addView(icon("article", "完整字幕资料", () -> { if (record != null) Lab.open(activity, "detail", record); }));
        header.addView(icon("close", "关闭当前视频的字幕窗", () -> { dismissedKey = sourceKey; hide(); dismissed.run(); }));
        panel.addView(header, new LinearLayout.LayoutParams(-1, dp(36)));
        body = LabUi.column(activity); body.setGravity(Gravity.TOP); body.setPadding(dp(16), dp(3), dp(16), dp(25));
        chinese = LabUi.textExact(activity, "", 18, -1); original = LabUi.textExact(activity, "", 20, -1);
        chinese.setTextIsSelectable(true); original.setTextIsSelectable(true); body.addView(chinese); body.addView(original);
        measureChinese = LabUi.textExact(activity, "", 18, -1); measureOriginal = LabUi.textExact(activity, "", 20, -1);
        measureChinese.setTextIsSelectable(true); measureOriginal.setTextIsSelectable(true);
        measureChinese.setPadding(0, 0, 0, 0); measureOriginal.setPadding(0, 0, 0, 0);
        readingArea = new ScrollView(activity); readingArea.setFillViewport(false);
        readingArea.addView(body, new ScrollView.LayoutParams(-1, -2));
        panel.addView(readingArea, new LinearLayout.LayoutParams(-1, 0, 1));
        card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) {
                view.getViewTreeObserver().addOnPreDrawListener(preDraw);
            }
            @Override public void onViewDetachedFromWindow(View view) {
                ViewTreeObserver observer = view.getViewTreeObserver();
                if (observer.isAlive()) observer.removeOnPreDrawListener(preDraw);
            }
        });
        pager = LabUi.row(activity); pager.setGravity(Gravity.CENTER);
        previous = icon("back", "上一屏字幕", () -> manualPage(-1)); nextPage = icon("back", "下一屏字幕", () -> manualPage(1)); nextPage.setRotation(180);
        pageLabel = LabUi.textExact(activity, "", 10, -1); pager.addView(previous); pager.addView(pageLabel); pager.addView(nextPage);
        panel.addView(pager, new LinearLayout.LayoutParams(-1, dp(32))); pager.setVisibility(View.GONE);
        resize = icon("resize", "拖动调整字幕宽度，高度自动适应", () -> { }); resize.setPadding(dp(4), dp(4), dp(4), dp(4)); resize.setOnTouchListener(gesture(true));
        card.addView(resize, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM | Gravity.RIGHT));
        hint = LabUi.textExact(activity, "", 11, -1); clock = LabUi.textExact(activity, "", 11, -1);
    }

    private void manualPage(int delta) { page = clamp(page + delta, 0, Math.max(0, pages.size() - 1)); layout(); }

    private ImageButton icon(String name, String label, Runnable action) {
        ImageButton button = LabUi.icon(activity, name, label, action); button.setMinimumWidth(0); button.setMinimumHeight(0);
        button.setPadding(dp(7), dp(7), dp(7), dp(7)); button.setLayoutParams(new LinearLayout.LayoutParams(dp(32), dp(32))); buttons.add(button); return button;
    }

    private TextView language(String label, String description, int bit) {
        TextView button = LabUi.text(activity, label, 12, 0xFFFFFFFF);
        button.setGravity(Gravity.CENTER);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        button.setContentDescription(description);
        button.setFocusable(true);
        if (Build.VERSION.SDK_INT >= 26) button.setTooltipText(description);
        button.setOnClickListener(v -> {
            int mode = mode() ^ bit;
            if (mode == 0) { LabUi.notice(activity, "请至少保留一种字幕语言"); return; }
            preferences.edit().putInt("subtitle_mode", mode).apply();
            style(); showCue(); layout();
        });
        return button;
    }

    private int mode() {
        int value = LabSubtitleTextStyle.integer(preferences, "subtitle_mode", 3) & 3;
        return value == 0 ? 3 : value;
    }

    private void style() {
        appearance = LabSubtitleAppearance.read(preferences); int nextMode = mode();
        String key = nextMode + ":" + appearance.textKey() + ":" + appearance.minHeight + ":" + appearance.maxHeight + ":" + appearance.background(LabUi.night(activity)) + ":" + appearance.foreground(LabUi.night(activity)) + ":" + activity.getResources().getConfiguration().fontScale;
        if (styleKey.equals(key)) return; styleKey = key; languageMode = nextMode;
        chinese.setVisibility((languageMode & 1) != 0 ? View.VISIBLE : View.GONE); original.setVisibility((languageMode & 2) != 0 ? View.VISIBLE : View.GONE);
        appearance.apply(chinese, original, appearance.foreground(LabUi.night(activity)));
        appearance.apply(measureChinese, measureOriginal, appearance.foreground(LabUi.night(activity)));
        for (TextView view : new TextView[]{chinese, original, measureChinese, measureOriginal}) {
            // Keep the first and last glyphs inside the same metrics used for pagination.
            view.setIncludeFontPadding(true);
            if (Build.VERSION.SDK_INT >= 28) view.setFallbackLineSpacing(true);
        }
        measuredHeights.clear();
        appearance.arrange(body, chinese, original);
        int background = appearance.background(LabUi.night(activity));
        int controlBackground = background | 0xFF000000, controlInk = LabSubtitleTheme.controlInk(controlBackground);
        card.setBackground(LabUi.background(activity, background, 16));
        header.setBackgroundColor(controlBackground); pager.setBackgroundColor(controlBackground);
        pageLabel.setTextColor(controlInk); resize.setBackground(LabUi.touch(activity, controlBackground, 7));
        languageStyle(chineseToggle, (languageMode & 1) != 0, controlInk, controlBackground);
        languageStyle(originalToggle, (languageMode & 2) != 0, controlInk, controlBackground);
        for (ImageButton button : buttons) button.setImageTintList(ColorStateList.valueOf(controlInk));
        pageKey = "";
    }

    private void languageStyle(TextView button, boolean selected, int ink, int background) {
        button.setTextColor(selected ? background : ink);
        button.setBackground(LabUi.touch(activity, selected ? ink : 0, 7)); button.setSelected(selected);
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
            LabCue cue = displayed.get(index); cueStart = cue.startMs; cueEnd = cue.endMs;
            translated = cue.translation == null ? "" : cue.translation;
            source = cue.text == null ? "" : cue.text;
            if (translated.trim().isEmpty()) translated = "本段中文翻译待生成";
            state = playing ? "播放中" : "已暂停";
        } else if (displayed == null || displayed.isEmpty()) {
            translated = "生成双语字幕后将在这里显示";
            source = "";
            state = record.error == null || record.error.isEmpty() ? "打开字幕资料以生成或重试" : "字幕尚未完成，请打开资料查看";
        } else {
            translated = "";
            source = "";
            state = record.transcriptionComplete ? "片段之间的停顿" : "字幕尚未完成";
        }
        if ((languageMode & 1) == 0 && source.isEmpty()) source = translated;
        String nextKey = sourceKey + ":" + index + ":" + translated + ":" + source;
        if (!nextKey.equals(cueKey)) { cueKey = nextKey; page = 0; timelinePage = -1; pageKey = ""; measuredHeights.clear(); }
        fullChinese = translated; fullOriginal = source; text(hint, state);
    }

    private void settings() { LabSubtitleAppearance.showSettings(activity, () -> { style(); showCue(); layout(); Lab.refresh(activity); }); }

    private int textHeight(TextView view, String value, int available) {
        if (value.isEmpty()) return 0;
        String key = (view == chinese ? "zh:" : "source:") + available + ":"
            + view.getLayoutDirection() + ":" + view.getTextDirection() + ":" + value;
        Integer cached = measuredHeights.get(key);
        if (cached != null) return cached;
        // A matching TextView also accounts for system fallback fonts and selectable-text layout.
        TextView measure = view == chinese ? measureChinese : measureOriginal;
        measure.setLayoutDirection(view.getLayoutDirection()); measure.setTextDirection(view.getTextDirection());
        text(measure, value);
        measure.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1, available), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        int result = measure.getMeasuredHeight();
        if (measuredHeights.size() >= 128) measuredHeights.clear();
        measuredHeights.put(key, result);
        return result;
    }

    private int pairHeight(String first, String second, int available) { return textHeight(chinese, first, available) + textHeight(original, second, available) + (!first.isEmpty() && !second.isEmpty() ? dp(appearance.gap) : 0); }

    private int chromeHeight(boolean paged) {
        return header.getLayoutParams().height + body.getPaddingTop() + body.getPaddingBottom()
            + readingArea.getPaddingTop() + readingArea.getPaddingBottom()
            + (paged ? pager.getLayoutParams().height : 0) + dp(2);
    }

    private boolean verifyLayout() {
        if (!isVisible() || card.isLayoutRequested() || readingArea.getHeight() <= 0
            || card.getWidth() != width || card.getHeight() != height) return true;
        int overflow = body.getMeasuredHeight() - (readingArea.getHeight()
            - readingArea.getPaddingTop() - readingArea.getPaddingBottom());
        if (overflow <= 0 || layoutRepairs >= 2) return true;
        // Repartition from the actual laid-out content; scrolling remains available if even
        // one bilingual line cannot fit in the usable screen area.
        layoutRepairs++;
        layoutExtra += overflow;
        if (!relayout()) return true;
        card.requestLayout();
        return false;
    }

    private boolean relayout() {
        try {
            layout();
            return true;
        } catch (RuntimeException failure) {
            displayFailed(failure);
            return false;
        }
    }

    private View.OnTouchListener gesture(boolean resize) {
        return new View.OnTouchListener() {
            float downX, downY;
            int oldLeft, oldTop, oldWidth;
            boolean moved;
            final int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = event.getRawX(); downY = event.getRawY();
                    oldLeft = left; oldTop = top; oldWidth = width; moved = false;
                    host.requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int dx = Math.round(event.getRawX() - downX), dy = Math.round(event.getRawY() - downY);
                    if (!moved && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                    moved = true;
                    if (resize) { width = oldWidth + dx; }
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
        boolean loadingGeometry = !geometryLoaded;
        if (loadingGeometry) {
            width = Math.round(normal("subtitle_w", Math.min(.92f, dp(420) / (float) hostWidth)) * hostWidth);
            left = Math.round(normal("subtitle_x", .04f) * hostWidth);
            top = Math.round(normal("subtitle_top", normal("subtitle_y", .42f)) * hostHeight);
            geometryLoaded = true;
        }
        int availableWidth = Math.max(1, bounds.width()), availableHeight = Math.max(1, bounds.height());
        width = clamp(width, Math.min(dp(264), availableWidth), availableWidth);
        if (appearance == null) appearance = LabSubtitleAppearance.read(preferences);
        int maxHeight = Math.min(dp(appearance.maxHeight), availableHeight);
        int textWidth = Math.max(1, width - body.getPaddingLeft() - body.getPaddingRight()
            - readingArea.getPaddingLeft() - readingArea.getPaddingRight());
        int singleChrome = chromeHeight(false), pagedChrome = chromeHeight(true);
        int minimumLine = pairHeight((languageMode & 1) == 0 ? "" : "字", (languageMode & 2) == 0 ? "" : "M", textWidth);
        maxHeight = Math.min(availableHeight, Math.max(maxHeight, minimumLine + pagedChrome));
        if (loadingGeometry && !preferences.contains("subtitle_top") && !preferences.contains("subtitle_y") && preferences.contains("subtitle_bottom")) {
            int naturalHeight = clamp(pairHeight((languageMode & 1) == 0 ? "" : fullChinese,
                (languageMode & 2) == 0 ? "" : fullOriginal, textWidth) + singleChrome, Math.min(dp(appearance.minHeight), maxHeight), maxHeight);
            top = hostHeight - Math.round(normal("subtitle_bottom", .28f) * hostHeight) - naturalHeight;
        }
        // Reserve readable controls and one bilingual line, independent of the current cue's length.
        top = clamp(top, bounds.top, bounds.bottom - Math.min(availableHeight, minimumLine + pagedChrome));
        maxHeight = Math.min(maxHeight, bounds.bottom - top);
        String nextMeasurementKey = cueKey + ":" + textWidth + ":" + maxHeight + ":" + styleKey;
        if (!nextMeasurementKey.equals(measurementKey)) {
            measurementKey = nextMeasurementKey; layoutExtra = 0; layoutRepairs = 0;
        }
        final int capacity = Math.max(1, maxHeight - pagedChrome - layoutExtra);
        String key = nextMeasurementKey + ":" + layoutExtra;
        if (!key.equals(pageKey)) {
            String zh = (languageMode & 1) != 0 ? fullChinese : "", en = (languageMode & 2) != 0 ? fullOriginal : "";
            if (pairHeight(zh, en, textWidth) + singleChrome + layoutExtra <= maxHeight
                || minimumLine > capacity) pages = Collections.singletonList(new String[]{zh, en});
            else pages = LabSubtitlePages.split(zh, en, (first, second) -> pairHeight(first, second, textWidth) <= capacity);
            pageKey = key; page = clamp(page, 0, pages.size() - 1);
        }
        int currentTimelinePage = pages.size() <= 1 || cueEnd <= cueStart ? 0 : clamp((int)((Math.max(0, position - cueStart) * pages.size()) / (cueEnd - cueStart)), 0, pages.size() - 1);
        if (currentTimelinePage != timelinePage) { page = currentTimelinePage; timelinePage = currentTimelinePage; }
        String[] pair = pages.get(page); text(chinese, pair[0]); text(original, pair[1]);
        String nextVisiblePageKey = key + ":" + page;
        if (!nextVisiblePageKey.equals(visiblePageKey)) { visiblePageKey = nextVisiblePageKey; readingArea.scrollTo(0, 0); }
        chinese.setVisibility(pair[0].isEmpty() ? View.GONE : View.VISIBLE); original.setVisibility(pair[1].isEmpty() ? View.GONE : View.VISIBLE);
        appearance.spacing(chinese, original);
        pager.setVisibility(pages.size() > 1 ? View.VISIBLE : View.GONE); previous.setEnabled(page > 0); nextPage.setEnabled(page + 1 < pages.size()); text(pageLabel, (page + 1) + " / " + pages.size());
        height = clamp(pairHeight(pair[0], pair[1], textWidth) + chromeHeight(pages.size() > 1) + layoutExtra, Math.min(dp(appearance.minHeight), maxHeight), maxHeight);
        left = clamp(left, bounds.left, bounds.right - width);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        if (params.width != width || params.height != height || params.leftMargin != left || params.topMargin != top) {
            params.width = width; params.height = height; params.leftMargin = left; params.topMargin = top;
            params.gravity = Gravity.TOP | Gravity.LEFT;
            card.setLayoutParams(params);
        }
        if (loadingGeometry) saveGeometry();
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
        try {
            float value = preferences.getFloat(key, fallback);
            return Float.isNaN(value) || Float.isInfinite(value) ? fallback : Math.max(0, Math.min(1, value));
        } catch (ClassCastException invalid) {
            return fallback;
        }
    }

    private void saveGeometry() {
        if (host.getWidth() <= 0 || host.getHeight() <= 0) return;
        preferences.edit().putFloat("subtitle_x", left / (float) host.getWidth())
            .putFloat("subtitle_y", top / (float) host.getHeight())
            .putFloat("subtitle_w", width / (float) host.getWidth())
            .putFloat("subtitle_top", top / (float) host.getHeight()).apply();
    }

    private static void text(TextView view, String value) {
        if (!value.contentEquals(view.getText())) view.setText(value);
    }

    private static boolean same(String first, String second) { return first == null ? second == null : first.equals(second); }

    private int dp(float value) { return LabUi.dp(activity, value); }
    private static int clamp(int value, int minimum, int maximum) { return Math.max(minimum, Math.min(maximum, value)); }
}
