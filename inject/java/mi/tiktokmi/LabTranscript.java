package mi.tiktokmi;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** A transcript reader attached to the existing video's playback session. */
final class LabTranscript {
    interface Active { boolean get(); }
    interface Seek { void accept(long position); }
    private final Activity activity;
    private final String scope;
    private final Active alive;
    private final Seek playOther;
    private final Runnable close;
    final LinearLayout content, rows;
    private final ReaderScroll scroll;
    private final LinearLayout controls;
    private final TextView follow, returnToCue, status, clock;
    private final ImageButton play, video;
    private final Drawable playImage, pauseImage;
    private final SeekBar progress;
    private final List<TextView> languages = new ArrayList<>();
    private final List<LinearLayout> items = new ArrayList<>();
    private final List<TextView> times = new ArrayList<>(), markers = new ArrayList<>(), chinese = new ArrayList<>(), original = new ArrayList<>();
    private List<LabCue> cues = new ArrayList<>();
    private LabRecord record;
    private LabSubtitleAppearance appearance;
    private String appearanceKey = "";
    private boolean running, subtitles = true, following = true, detached, scrubbing, pendingAlign, aligned;
    private boolean matched, wasMatched, showingPause;
    private int language = 3, current = -1, restoreY = -1;
    private final Runnable pulse = this::tick;
    private final Runnable alignment = this::applyAlignment;
    private void applyAlignment() {
        pendingAlign = false;
        if (!running || !alive.get()) return;
        if (!cues.isEmpty() && rows.getHeight() == 0) return;
        if (restoreY >= 0) { scroll.scrollTo(0, restoreY); restoreY = -1; }
        else align(aligned);
        aligned = true;
    }

    LabTranscript(Activity activity, LinearLayout parent, String scope, Active alive, Seek playOther, Runnable close) {
        this.activity = activity; this.scope = scope; this.alive = alive; this.playOther = playOther; this.close = close;
        appearance = LabSubtitleAppearance.read(LabConfig.prefs(activity));
        try { language = LabConfig.prefs(activity).getInt("transcript_mode", 3); } catch (ClassCastException ignored) { }
        if (language < 1 || language > 3) language = 3;
        FrameLayout viewport = new FrameLayout(activity);
        scroll = new ReaderScroll(activity); scroll.setFillViewport(false); scroll.setClipToPadding(false);
        content = LabUi.column(activity); content.setClipChildren(false); content.setPadding(dp(20), dp(14), dp(20), dp(24));
        rows = LabUi.column(activity);
        scroll.addView(content); viewport.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        returnToCue = LabUi.text(activity, "回到当前句", 12, LabUi.INK); returnToCue.setGravity(Gravity.CENTER);
        returnToCue.setPadding(dp(16), dp(10), dp(16), dp(10)); returnToCue.setBackground(LabUi.touch(activity, LabUi.surface(activity), 20));
        returnToCue.setFocusable(true); returnToCue.setContentDescription("回到当前句并恢复跟随播放");
        returnToCue.setOnClickListener(v -> resumeFollowing()); returnToCue.setVisibility(View.GONE);
        FrameLayout.LayoutParams floating = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT);
        floating.rightMargin = dp(16); floating.bottomMargin = dp(14); viewport.addView(returnToCue, floating);
        parent.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));

        controls = LabUi.row(activity); controls.setBackgroundColor(LabUi.paper(activity)); controls.setElevation(dp(4));
        controls.setPadding(0, dp(7), 0, dp(7));
        LinearLayout choices = LabUi.row(activity); choices.setBackground(LabUi.background(activity, LabUi.surface(activity), 8));
        String[] names = {"双语", "中文", "原文"}; int[] modes = {3, 1, 2};
        for (int i = 0; i < modes.length; i++) {
            final int mode = modes[i]; TextView choice = LabUi.text(activity, names[i], 12, LabUi.INK);
            choice.setPadding(dp(9), dp(10), dp(9), dp(10)); choice.setGravity(Gravity.CENTER); choice.setFocusable(true);
            choice.setOnClickListener(v -> setLanguage(mode)); choices.addView(choice); languages.add(choice);
        }
        controls.addView(choices); controls.addView(new View(activity), new LinearLayout.LayoutParams(0, 1, 1));
        follow = LabUi.text(activity, "跟随播放", 12, LabUi.INK); follow.setPadding(dp(8), dp(12), 0, dp(12)); follow.setFocusable(true);
        follow.setOnClickListener(v -> { if (!matches()) return; if (detached || !following) resumeFollowing(); else { following = false; update(); } });
        controls.addView(follow);

        LinearLayout footer = LabUi.column(activity); footer.setBackgroundColor(LabUi.paper(activity)); footer.addView(LabUi.line(activity));
        LinearLayout playback = LabUi.row(activity); playback.setPadding(dp(9), 0, dp(9), 0);
        play = LabUi.icon(activity, "play", "播放此视频", this::toggle); playImage = play.getDrawable();
        pauseImage = LabUi.icon(activity, "pause", "暂停视频", () -> { }).getDrawable(); playback.addView(play);
        status = LabUi.text(activity, "正在读取资料…", 12, LabUi.INK); playback.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        clock = LabUi.text(activity, "", 11, LabUi.MUTED); playback.addView(clock);
        video = LabUi.icon(activity, "play_circle", "返回视频画面", this::returnToVideo); playback.addView(video); footer.addView(playback);
        progress = new SeekBar(activity); progress.setMax(10000); progress.setContentDescription("视频播放进度");
        progress.setProgressTintList(ColorStateList.valueOf(LabUi.ink(activity))); progress.setThumbTintList(ColorStateList.valueOf(LabUi.ink(activity)));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(LabUi.lineColor(activity)));
        progress.setPadding(dp(20), 0, dp(20), dp(8));
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar bar) { scrubbing = true; }
            @Override public void onStopTrackingTouch(SeekBar bar) { scrubbing = false; seekProgress(bar.getProgress()); }
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) { if (user && !scrubbing) seekProgress(value); }
        });
        footer.addView(progress, new LinearLayout.LayoutParams(-1, dp(27))); parent.addView(footer);
        content.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            sticky();
            if (r - l != oldR - oldL || b - t != oldB - oldT) queueAlignment();
        });
        updateLanguages();
    }

    void addControls() { content.addView(controls); }

    void bind(LabRecord next, List<LabCue> displayed, boolean subtitles) {
        boolean returning = subtitles && !this.subtitles;
        record = next; this.subtitles = subtitles;
        sentenceMode = LabSubtitleReading.preferred(activity);
        if (!sameCues(displayed)) {
            cues = new ArrayList<>(); for (LabCue cue : displayed) cues.add(cue.copy());
            rows.removeAllViews(); items.clear(); times.clear(); markers.clear(); chinese.clear(); original.clear(); current = -1;
            appearanceKey = "";
            if (cues.isEmpty()) rows.addView(LabUi.text(activity, "生成后，双语字幕会保存在这里。", 14, LabUi.MUTED));
            for (LabCue cue : cues) {
                LinearLayout item = LabUi.column(activity); item.setPadding(dp(10), dp(12), dp(10), dp(14));
                item.setBackground(LabUi.touch(activity, 0, 10));
                LinearLayout heading = LabUi.row(activity); heading.setPadding(0, 0, 0, dp(7));
                TextView time = LabUi.text(activity, LabUi.time(cue.startMs) + " – " + LabUi.time(cue.endMs), 11, LabUi.MUTED);
                heading.addView(time, new LinearLayout.LayoutParams(0, -2, 1));
                TextView marker = LabUi.text(activity, "当前句", 10, LabUi.INK); marker.setVisibility(View.INVISIBLE); heading.addView(marker); item.addView(heading);
                TextView zh = LabUi.text(activity, cue.translation, 18, LabUi.INK), en = LabUi.text(activity, cue.text, 20, LabUi.INK);
                item.addView(zh); item.addView(en);
                item.setFocusable(true); item.setOnClickListener(v -> seek(cue.startMs));
                rows.addView(item); rows.addView(LabUi.line(activity));
                items.add(item); times.add(time); markers.add(marker); chinese.add(zh); original.add(en);
            }
            updateLanguages(); queueAlignment();
        }
        refreshTypography();
        controls.setVisibility(subtitles ? View.VISIBLE : View.GONE);
        update(); if (returning) queueAlignment();
    }

    void start() { stop(); running = true; tick(); }
    void stop() {
        running = false; scrubbing = false; pendingAlign = false;
        Lab.MAIN.removeCallbacks(pulse); scroll.removeCallbacks(alignment);
    }
    void save(Bundle out) {
        if (record == null) return;
        out.putString("lab_reader_scope", scope); out.putString("lab_reader_id", record.id);
        out.putBoolean("lab_reader_follow", following); out.putBoolean("lab_reader_detached", detached); out.putInt("lab_reader_y", scroll.getScrollY());
    }
    void restore(Bundle state, String id) {
        if (state == null || !scope.equals(state.getString("lab_reader_scope", "")) || !id.equals(state.getString("lab_reader_id", ""))) return;
        following = state.getBoolean("lab_reader_follow", true); detached = state.getBoolean("lab_reader_detached", false);
        if (!following || detached) restoreY = Math.max(0, state.getInt("lab_reader_y", 0));
    }

    private int dp(float value) { return LabUi.dp(activity, value); }
    private boolean valid() { return running && alive.get() && record != null && scope.equals(record.scope) && scope.equals(LabPlayback.scope()); }
    private boolean matches() { return valid() && LabPlayback.matches(activity, record.id); }
    private boolean sameCues(List<LabCue> next) {
        if (next.size() != cues.size() || rows.getChildCount() == 0) return false;
        for (int i = 0; i < next.size(); i++) {
            LabCue a = cues.get(i), b = next.get(i);
            if (a.startMs != b.startMs || a.endMs != b.endMs || !a.text.equals(b.text) || !a.translation.equals(b.translation)) return false;
        }
        return true;
    }
    private void tick() {
        if (!running) return;
        if (!alive.get() || !scope.equals(LabPlayback.scope())) { stop(); return; }
        if (record != null) {
            if (LabSubtitleReading.preferred(activity) != sentenceMode) bind(record, LabSubtitleReading.display(activity, record), subtitles);
            refreshTypography();
        }
        update(); Lab.MAIN.postDelayed(pulse, 250);
    }
    private boolean sentenceMode;
    private void refreshTypography() {
        LabSubtitleAppearance next = LabSubtitleAppearance.read(LabConfig.prefs(activity));
        String key = next.textKey() + ":" + LabUi.ink(activity) + ":" + activity.getResources().getConfiguration().fontScale;
        if (appearanceKey.equals(key)) return;
        appearanceKey = key; appearance = next;
        if ((!following || detached) && restoreY < 0) restoreY = scroll.getScrollY();
        for (int i = 0; i < items.size(); i++) {
            appearance.apply(chinese.get(i), original.get(i), LabUi.ink(activity));
            appearance.arrange(items.get(i), chinese.get(i), original.get(i));
            appearance.spacing(chinese.get(i), original.get(i));
        }
        queueAlignment();
    }
    private void update() {
        matched = matches();
        long position = matched ? LabPlayback.position() : 0, duration = matched ? LabPlayback.duration() : 0;
        int active = matched ? LabCue.index(cues, position) : -1;
        boolean changed = active != current;
        if (changed) { style(current, false); current = active; style(current, true); }
        if (subtitles && matched && following && !detached && (changed || !wasMatched)) queueAlignment();
        wasMatched = matched;
        boolean playing = matched && LabPlayback.playing();
        if (showingPause != playing) { play.setImageDrawable(playing ? pauseImage : playImage); showingPause = playing; }
        String playLabel = matched ? playing ? "暂停视频" : "继续播放视频" : "播放此视频";
        play.setContentDescription(playLabel); if (Build.VERSION.SDK_INT >= 26) play.setTooltipText(playLabel);
        play.setEnabled(valid()); video.setEnabled(valid());
        status.setText(record == null ? "正在读取资料…" : matched ? playing ? "视频播放中" : "视频已暂停" : "当前资料未播放");
        clock.setText(matched ? LabUi.time(position) + " / " + LabUi.time(duration) : "");
        progress.setEnabled(matched && duration > 0);
        if (!scrubbing) progress.setProgress(matched && duration > 0 ? (int)Math.min(10000, position * 10000L / duration) : 0);
        follow.setEnabled(matched); follow.setSelected(matched && following && !detached);
        follow.setText(detached ? "自由阅读" : following ? "跟随播放" : "跟随已关");
        follow.setContentDescription(matched ? detached ? "自由阅读，点击恢复跟随播放" : following ? "跟随播放已开启，点击关闭" : "跟随播放已关闭，点击开启" : "当前资料未播放，播放此视频后可跟随");
        follow.setTextColor(matched && following && !detached ? LabUi.ink(activity) : LabUi.muted(activity));
        returnToCue.setVisibility(subtitles && matched && (!following || detached) ? View.VISIBLE : View.GONE);
        sticky();
    }
    private void style(int index, boolean active) {
        if (index < 0 || index >= items.size()) return;
        items.get(index).setSelected(active); items.get(index).setBackground(LabUi.touch(activity, active ? LabUi.surface(activity) : 0, 10));
        times.get(index).setTextColor(active ? LabUi.ink(activity) : LabUi.muted(activity));
        markers.get(index).setVisibility(active ? View.VISIBLE : View.INVISIBLE);
    }
    private void setLanguage(int mode) {
        language = mode; LabConfig.prefs(activity).edit().putInt("transcript_mode", mode).apply(); updateLanguages(); queueAlignment();
    }
    private void updateLanguages() {
        int[] modes = {3, 1, 2};
        for (int i = 0; i < languages.size(); i++) {
            TextView view = languages.get(i); boolean selected = language == modes[i]; view.setSelected(selected);
            view.setBackground(LabUi.touch(activity, selected ? LabUi.paper(activity) : 0, 7));
            view.setContentDescription("资料页字幕：" + view.getText() + (selected ? "，已选中" : ""));
        }
        for (int i = 0; i < cues.size(); i++) {
            // Missing translations never hide the only available text.
            chinese.get(i).setVisibility((language & 1) != 0 && !cues.get(i).translation.isEmpty() ? View.VISIBLE : View.GONE);
            original.get(i).setVisibility((language & 2) != 0 || cues.get(i).translation.isEmpty() ? View.VISIBLE : View.GONE);
            appearance.spacing(chinese.get(i), original.get(i));
        }
    }
    private void detach() {
        if (!subtitles || !matches() || !following || detached) return;
        detached = true; scroll.removeCallbacks(alignment); pendingAlign = false; scroll.fling(0); update();
    }
    private void resumeFollowing() { following = true; detached = false; restoreY = -1; update(); queueAlignment(); }
    private void queueAlignment() {
        if (!running || pendingAlign) return;
        pendingAlign = true; scroll.post(alignment);
    }
    private void align(boolean smooth) {
        if (!subtitles || !matches() || !following || detached || current < 0 || scroll.getHeight() <= 0) return;
        int target = Math.max(0, rows.getTop() + items.get(current).getTop() - controls.getHeight() - dp(24));
        if (smooth && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) scroll.smoothScrollTo(0, target);
        else scroll.scrollTo(0, target);
    }
    private void sticky() { controls.setTranslationY(subtitles ? Math.max(0, scroll.getScrollY() - controls.getTop()) : 0); }
    private void seek(long position) {
        if (!valid()) return;
        if (!matches()) { playOther.accept(position); return; }
        if (LabPlayback.seek(record.id, position)) resumeFollowing();
        else LabUi.notice(activity, "暂时无法定位，请使用视频原有控件");
    }
    private void seekProgress(int value) {
        if (!matches()) return;
        seek((long)value * LabPlayback.duration() / 10000L);
    }
    private void toggle() {
        if (!valid()) return;
        if (!matches()) { playOther.accept(0); return; }
        if (!LabPlayback.toggle(record.id)) LabUi.notice(activity, "当前播放器暂不支持播放控制，请使用视频原有控件");
        update();
    }
    private void returnToVideo() { if (matches()) close.run(); else if (valid()) playOther.accept(0); }

    private final class ReaderScroll extends ScrollView {
        private float downX, downY;
        ReaderScroll(Context context) { super(context); }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX(); downY = event.getY();
                if (downX >= getWidth() - dp(16)) detach();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE
                    && Math.abs(event.getY() - downY) > ViewConfiguration.get(activity).getScaledTouchSlop()) detach();
            return super.onInterceptTouchEvent(event);
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) detach();
            return super.onTouchEvent(event);
        }
        @Override public boolean onGenericMotionEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) detach();
            return super.onGenericMotionEvent(event);
        }
        @Override public boolean executeKeyEvent(KeyEvent event) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                int key = event.getKeyCode();
                if (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN || key == KeyEvent.KEYCODE_PAGE_UP
                        || key == KeyEvent.KEYCODE_PAGE_DOWN || key == KeyEvent.KEYCODE_MOVE_HOME || key == KeyEvent.KEYCODE_MOVE_END || key == KeyEvent.KEYCODE_SPACE) detach();
            }
            return super.executeKeyEvent(event);
        }
        @Override protected void onScrollChanged(int x, int y, int oldX, int oldY) { super.onScrollChanged(x, y, oldX, oldY); if (controls != null) sticky(); }
        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            super.onSizeChanged(w, h, oldW, oldH);
            if (rows != null) rows.setPadding(0, 0, 0, Math.max(dp(24), h * 2 / 3));
            queueAlignment();
        }
    }
}
