package mi.tiktokmi;

import android.text.Layout;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextPaint;
import android.text.method.ArrowKeyMovementMethod;
import android.text.style.ClickableSpan;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.TextView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Adds navigation to supported subtitle times without changing the saved answer. */
final class LabSummaryText {
    interface Seek { void seek(long positionMs); }
    private static final Pattern TIME = Pattern.compile(
        "(?<![0-9A-Za-z_:.+\\-])(?:[0-9]{1,9}:)?[0-9]{1,9}:[0-9]{2}(?![0-9A-Za-z_:.])");

    static void bind(TextView view, LabRecord record, String value, Seek seek) {
        String text = value == null ? "" : value;
        SpannableString result = new SpannableString(text);
        if (record != null && seek != null) {
            Map<Long, Long> starts = new HashMap<>();
            addStarts(starts, record.cues, record.durationMs);
            addStarts(starts, LabSubtitleReading.display(record, true), record.durationMs);
            Matcher match = TIME.matcher(text);
            while (match.find()) {
                long second = seconds(match.group());
                Long target = starts.get(second);
                if (second < 0 || target == null || record.durationMs > 0 && second * 1000 >= record.durationMs) continue;
                final long position = target;
                result.setSpan(new ClickableSpan() {
                    @Override public void onClick(View widget) { seek.seek(position); }
                    @Override public void updateDrawState(TextPaint paint) {
                        paint.setColor(view.getCurrentTextColor()); paint.setUnderlineText(true);
                    }
                }, match.start(), match.end(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        view.setText(result);
        view.setTextIsSelectable(true);
        view.setMovementMethod(new TimeMovement());
    }

    private static void addStarts(Map<Long, Long> starts, List<LabCue> cues, long duration) {
        if (cues == null) return;
        for (LabCue cue : cues) {
            if (cue == null || cue.startMs < 0 || cue.endMs <= cue.startMs
                || duration > 0 && cue.startMs >= duration || cue.text == null || cue.text.trim().isEmpty()) continue;
            long second = cue.startMs / 1000;
            Long previous = starts.get(second);
            if (previous == null || cue.startMs < previous) starts.put(second, cue.startMs);
        }
    }

    private static long seconds(String value) {
        String[] parts = value.split(":");
        try {
            long first = Long.parseLong(parts[0]), middle = Long.parseLong(parts[1]);
            if (parts.length == 2) return middle < 60 ? first * 60 + middle : -1;
            long last = Long.parseLong(parts[2]);
            return middle < 60 && last < 60 ? first * 3600 + middle * 60 + last : -1;
        } catch (NumberFormatException invalid) { return -1; }
    }

    /** Arrow movement keeps native selection; only a short, stationary link tap seeks. */
    private static final class TimeMovement extends ArrowKeyMovementMethod {
        private ClickableSpan pressed;
        private float downX, downY;
        private long downAt;
        private boolean moved;

        @Override public boolean onTouchEvent(TextView view, Spannable text, MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pressed = at(view, text, event); downX = event.getX(); downY = event.getY();
                downAt = event.getEventTime(); moved = false;
            } else if (action == MotionEvent.ACTION_MOVE) {
                if (Math.hypot(event.getX() - downX, event.getY() - downY)
                    > ViewConfiguration.get(view.getContext()).getScaledTouchSlop()) moved = true;
            } else if (action == MotionEvent.ACTION_UP) {
                ClickableSpan target = pressed; pressed = null;
                if (target != null && !moved && event.getEventTime() - downAt < ViewConfiguration.getLongPressTimeout()
                    && Math.hypot(event.getX() - downX, event.getY() - downY)
                    <= ViewConfiguration.get(view.getContext()).getScaledTouchSlop() && at(view, text, event) == target) {
                    super.onTouchEvent(view, text, event);
                    target.onClick(view); return true;
                }
            } else if (action == MotionEvent.ACTION_CANCEL) pressed = null;
            return super.onTouchEvent(view, text, event);
        }

        private ClickableSpan at(TextView view, Spannable text, MotionEvent event) {
            Layout layout = view.getLayout(); if (layout == null) return null;
            if (event.getX() < view.getTotalPaddingLeft() || event.getX() >= view.getWidth() - view.getTotalPaddingRight()
                || event.getY() < view.getTotalPaddingTop() || event.getY() >= view.getHeight() - view.getTotalPaddingBottom()) return null;
            float x = event.getX() - view.getTotalPaddingLeft() + view.getScrollX();
            int y = (int) event.getY() - view.getTotalPaddingTop() + view.getScrollY();
            if (y < 0 || y >= layout.getHeight()) return null;
            int line = layout.getLineForVertical(y);
            if (x < layout.getLineLeft(line) || x >= layout.getLineRight(line)) return null;
            int offset = layout.getOffsetForHorizontal(line, x);
            for (ClickableSpan span : text.getSpans(offset, offset, ClickableSpan.class))
                if (text.getSpanStart(span) <= offset && offset < text.getSpanEnd(span)) return span;
            return null;
        }
    }
}
