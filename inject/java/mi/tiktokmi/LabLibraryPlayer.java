package mi.tiktokmi;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.VideoView;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** A single active player browses a frozen library result set. */
final class LabLibraryPlayer extends FrameLayout {
    interface Actions {
        void selected(String id);
        void detail(LabRecord record);
        void original(LabRecord record);
        void favorite(LabRecord record);
    }
    private final Activity host;
    private final LabVideoQueue queue;
    private final Actions actions;
    private final FrameLayout stage;
    private final ImageView cover;
    private final LinearLayout controls, buttons;
    private final TextView title, status, caption;
    private final SeekBar seek;
    private VideoView video;
    private Runnable prepareTimeout;
    private LabRecord record;
    private List<LabCue> cues = Collections.emptyList();
    private List<String> sources = Collections.emptyList();
    private int sourceIndex, mediaTicket, loadTicket, position, refreshGeneration;
    private boolean refreshing, refreshPending;
    private boolean active, closed, prepared, wantPlay = true, seeking, dragging, animating, touchControls;
    private float downX, downY;
    private long downAt;

    LabLibraryPlayer(Activity activity, String scope, List<String> ids, String selected, int position, Actions actions) {
        super(activity); host = activity; queue = new LabVideoQueue(scope, ids, selected); this.actions = actions;
        this.position = Math.max(0, position); setBackgroundColor(Color.BLACK);
        stage = new FrameLayout(activity); addView(stage, new FrameLayout.LayoutParams(-1, -1));
        cover = new ImageView(activity); cover.setScaleType(ImageView.ScaleType.FIT_CENTER); stage.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        controls = LabUi.column(activity); controls.setPadding(dp(16), dp(16), dp(16), dp(16));
        controls.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00000000, 0xD9000000}));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); addView(controls, bottom);
        title = LabUi.textExact(activity, "", 14, Color.WHITE); title.setMaxLines(2); controls.addView(title);
        status = LabUi.textExact(activity, "正在读取视频…", 12, 0xFFDDDDDD); status.setPadding(0, dp(8), 0, dp(8)); controls.addView(status);
        caption = LabUi.textExact(activity, "", 15, Color.WHITE); caption.setMaxLines(5); caption.setShadowLayer(3, 0, 1, Color.BLACK); controls.addView(caption);
        seek = new SeekBar(activity); seek.setMax(1000); controls.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { seeking = true; }
            public void onProgressChanged(SeekBar bar, int value, boolean user) { }
            public void onStopTrackingTouch(SeekBar bar) {
                if (video != null && prepared) try { video.seekTo((int) ((long) video.getDuration() * bar.getProgress() / 1000)); } catch (RuntimeException ignored) { }
                seeking = false;
            }
        });
        buttons = LabUi.row(activity); controls.addView(buttons); paintButtons(); load();
    }
    private int dp(float value) { return LabUi.dp(host, value); }
    private boolean valid() { return !closed && queue.scope.equals(LabPlayback.scope()) && !host.isFinishing() && !host.isDestroyed(); }
    private void load() {
        refreshGeneration++; refreshing = false; refreshPending = false;
        int ticket = ++loadTicket; final String id = queue.id();
        if (id.isEmpty()) { status.setText("此列表没有视频"); return; }
        if (!Lab.enqueue(() -> {
            LabRecord loaded = null; File local = null;
            try { loaded = LabStore.get(host.getApplicationContext(), queue.scope, id); if (loaded != null && LabStore.offline(host, loaded)) local = LabStore.video(host, loaded); }
            catch (Exception ignored) { }
            final LabRecord result = loaded; final File file = local;
            Lab.MAIN.post(() -> {
                if (!valid() || ticket != loadTicket || !id.equals(queue.id())) return;
                record = result; sources = new ArrayList<>(); sourceIndex = 0;
                if (result == null) { status.setText("这条资料已删除或不可读取，仍可上下滑动"); paintButtons(); return; }
                cues = LabSubtitleReading.display(host, result);
                LabCovers.bind(cover, result); cover.setVisibility(VISIBLE);
                if (file != null) sources.add(file.getPath());
                for (String source : result.sources) try { if (sources.size() >= 9) break; sources.add(LabCovers.safeUrl(source).toString()); } catch (Exception ignored) { }
                title.setText((result.author.isEmpty() ? "" : "@" + result.author + "\n") + result.title);
                paintButtons();
                if (active) playSource();
            });
        })) { status.setText("后台任务较多，点击重试；仍可上下滑动"); paintButtons(); }
    }
    private void playSource() {
        releaseVideo();
        if (!valid() || !active || record == null) return;
        if (sourceIndex >= sources.size()) { status.setText("视频无法播放或地址已过期，可重试或打开原视频"); paintButtons(); return; }
        final int ticket = mediaTicket; final String id = queue.id();
        final VideoView candidate = new VideoView(host); video = candidate;
        stage.addView(candidate, 0, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        cover.setVisibility(VISIBLE);
        candidate.setOnPreparedListener(media -> {
            if (!owns(candidate, ticket, id)) return;
            if (prepareTimeout != null) { Lab.MAIN.removeCallbacks(prepareTimeout); prepareTimeout = null; }
            prepared = true; media.setLooping(true);
            if (position > 0) candidate.seekTo(Math.min(position, Math.max(0, candidate.getDuration() - 1)));
            if (wantPlay) candidate.start(); cover.setVisibility(GONE);
            status.setText((queue.index() + 1) + " / " + queue.ids.size() + " · " + (sourceIndex == 0 && !sources.get(sourceIndex).startsWith("https://") ? "离线播放" : "在线播放") + " · 上滑下一条，下滑上一条");
            paintButtons(); Lab.MAIN.removeCallbacks(ticker); Lab.MAIN.post(ticker);
        });
        candidate.setOnErrorListener((media, what, extra) -> {
            if (!owns(candidate, ticket, id)) return true;
            sourceIndex++; playSource(); return true;
        });
        status.setText("正在加载 · " + (queue.index() + 1) + " / " + queue.ids.size());
        prepareTimeout = () -> { if (owns(candidate, ticket, id) && !prepared) { sourceIndex++; playSource(); } };
        Lab.MAIN.postDelayed(prepareTimeout, 20000);
        try {
            String source = sources.get(sourceIndex);
            if (source.startsWith("https://")) candidate.setVideoURI(Uri.parse(source)); else candidate.setVideoPath(source);
        } catch (RuntimeException ignored) { if (owns(candidate, ticket, id)) { sourceIndex++; playSource(); } }
    }
    private boolean owns(VideoView candidate, int ticket, String id) {
        return valid() && active && candidate == video && ticket == mediaTicket && id.equals(queue.id());
    }
    private final Runnable ticker = new Runnable() {
        public void run() {
            if (!valid() || !active || video == null || !prepared) return;
            try {
                position = video.getCurrentPosition(); int duration = video.getDuration();
                if (!seeking && duration > 0) seek.setProgress((int) ((long) position * 1000 / duration));
                int i = LabSubtitleReading.activeIndex(cues, position, video.isPlaying(), LabConfig.prefs(host).getBoolean("subtitle_hold_gaps", true));
                String value = i < 0 ? "" : cues.get(i).translation.isEmpty() ? cues.get(i).text : cues.get(i).text.isEmpty() ? cues.get(i).translation : cues.get(i).translation + "\n" + cues.get(i).text;
                if (!value.contentEquals(caption.getText())) caption.setText(value);
            } catch (RuntimeException ignored) { }
            Lab.MAIN.postDelayed(this, 250);
        }
    };
    private void addButton(View button) { buttons.addView(button, new LinearLayout.LayoutParams(0, dp(44), 1)); }
    private void paintButtons() {
        buttons.removeAllViews();
        View previous = LabUi.icon(host, "back", "上一个视频", () -> move(-1)); previous.setEnabled(queue.canMove(-1)); addButton(previous);
        addButton(LabUi.icon(host, wantPlay ? "pause" : "play", wantPlay ? "暂停" : "播放", () -> {
            wantPlay = !wantPlay;
            if (video != null && prepared) { if (wantPlay) video.start(); else video.pause(); }
            paintButtons();
        }));
        View next = LabUi.icon(host, "chevron", "下一个视频", () -> move(1)); next.setEnabled(queue.canMove(1)); addButton(next);
        if (record != null) {
            addButton(LabUi.icon(host, "article", "字幕、总结与追问", () -> { if (valid()) actions.detail(record.copy()); }));
            View favorite = LabUi.icon(host, "star", record.favorite ? "取消收藏" : "收藏", () -> { if (valid()) actions.favorite(record.copy()); });
            favorite.setAlpha(record.favorite ? 1 : .4f); addButton(favorite);
            addButton(LabUi.icon(host, "share", "打开原视频", () -> { if (valid()) actions.original(record.copy()); }));
        }
        addButton(LabUi.icon(host, "refresh", "重新加载视频", () -> { if (valid()) { releaseVideo(); record = null; load(); } }));
        buttons.setContentDescription("第 " + (queue.index() + 1) + " 条，共 " + queue.ids.size() + " 条");
    }
    void refresh() {
        if (!valid() || record == null) return;
        if (refreshing) { refreshPending = true; return; }
        refreshing = true;
        final int ticket = loadTicket, refresh = ++refreshGeneration; final String id = queue.id();
        if (!Lab.enqueue(() -> {
            LabRecord loaded = null; boolean read = false;
            try { loaded = LabStore.get(host.getApplicationContext(), queue.scope, id); read = true; }
            catch (Exception ignored) { }
            final LabRecord result = loaded; final boolean success = read;
            Lab.MAIN.post(() -> {
                if (refresh != refreshGeneration) return;
                refreshing = false;
                if (!valid() || ticket != loadTicket || !id.equals(queue.id())) return;
                if (success) {
                    if (result == null) { releaseVideo(); record = null; status.setText("这条资料已删除，仍可上下滑动"); }
                    else { record = result; cues = LabSubtitleReading.display(host, result); }
                    paintButtons();
                }
                boolean again = refreshPending; refreshPending = false;
                if (again && active) refresh();
            });
        })) { refreshing = false; refreshPending = false; }
    }

    int position() { if (video != null && prepared) try { return Math.max(0, video.getCurrentPosition()); } catch (RuntimeException ignored) { } return position; }
    void resume() { if (!valid() || active) return; active = true; if (record != null) playSource(); }
    void pause() { position = position(); active = false; releaseVideo(); }
    void close() { closed = true; active = false; loadTicket++; refreshGeneration++; stage.animate().cancel(); releaseVideo(); }
    private void releaseVideo() {
        mediaTicket++; prepared = false; Lab.MAIN.removeCallbacks(ticker);
        if (prepareTimeout != null) { Lab.MAIN.removeCallbacks(prepareTimeout); prepareTimeout = null; }
        if (video != null) {
            VideoView old = video; video = null; old.setOnPreparedListener(null); old.setOnErrorListener(null);
            try { old.stopPlayback(); } catch (RuntimeException ignored) { } stage.removeView(old);
        }
    }
    void move(int delta) {
        if (!valid() || animating) return;
        if (!queue.canMove(delta)) { LabUi.notice(host, delta > 0 ? "已经是最后一条" : "已经是第一条"); return; }
        pause(); loadTicket++; record = null; cues = Collections.emptyList(); sources = Collections.emptyList();
        queue.move(delta); position = 0; wantPlay = true; caption.setText(""); title.setText(""); seek.setProgress(0); cover.setImageDrawable(null); cover.setVisibility(VISIBLE);
        actions.selected(queue.id()); active = true; status.setText("正在读取 · " + (queue.index() + 1) + " / " + queue.ids.size()); paintButtons(); load();
    }
    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX(); downY = event.getY(); downAt = event.getEventTime(); dragging = false;
            touchControls = event.getY() >= controls.getTop();
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !touchControls && !animating) {
            float dy = event.getY() - downY, dx = event.getX() - downX;
            if (Math.abs(dy) > ViewConfiguration.get(host).getScaledTouchSlop() * 2 && Math.abs(dy) > Math.abs(dx) * 1.4f) {
                dragging = true; return true;
            }
        }
        return false;
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (touchControls || animating) return true;
        float dy = event.getY() - downY;
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            if (!dragging && (Math.abs(dy) <= ViewConfiguration.get(host).getScaledTouchSlop() * 2 || Math.abs(dy) <= Math.abs(event.getX() - downX) * 1.4f)) return true;
            dragging = true; stage.setTranslationY(dy * (queue.canMove(dy < 0 ? 1 : -1) ? .8f : .15f)); return true;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            float speed = Math.abs(dy) * 1000 / Math.max(1, event.getEventTime() - downAt); int delta = dy < 0 ? 1 : -1;
            boolean turn = event.getActionMasked() == MotionEvent.ACTION_UP && dragging && queue.canMove(delta) && (Math.abs(dy) > dp(72) || Math.abs(dy) > dp(24) && speed > dp(500));
            animating = true;
            stage.animate().translationY(turn ? (dy < 0 ? -getHeight() : getHeight()) : 0).setDuration(140).withEndAction(() -> {
                animating = false; stage.setTranslationY(0); if (turn && active && valid()) move(delta);
            }).start(); dragging = false; return true;
        }
        return true;
    }
}
