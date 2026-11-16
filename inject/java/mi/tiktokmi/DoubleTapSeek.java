package mi.tiktokmi;

import android.app.Activity;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewConfiguration;
import android.view.Window;
import android.os.SystemClock;
import java.lang.ref.WeakReference;

/** Optional seeking at the native feed's confirmed double tap. */
public final class DoubleTapSeek {
    private static final String ENABLED = "player_double_tap_seek";
    private static final String SECONDS = "player_double_tap_seconds";

    private static final long CONTINUE_MS = 1000L;
    private static Session session;

    private DoubleTapSeek() {}

    static void cancel() { session = null; }

    private static final class Hit {
        final Activity activity;
        final View surface;
        final Object manager;
        final String id;
        final boolean forward;
        final long position, duration;
        Hit(Activity a, View v, Object m, String video, boolean direction, long at, long length) {
            activity=a; surface=v; manager=m; id=video; forward=direction; position=at; duration=length;
        }
    }

    private static final class Session {
        final WeakReference<Object> component, manager;
        final WeakReference<Activity> activity;
        final WeakReference<View> surface;
        final String id;
        final boolean forward;
        long target, lastSeek, downAt=-1;
        float downX, downY;
        Session(Object owner, Hit hit, long position) {
            component=new WeakReference<>(owner); manager=new WeakReference<>(hit.manager);
            activity=new WeakReference<>(hit.activity); surface=new WeakReference<>(hit.surface);
            id=hit.id; forward=hit.forward; target=position; lastSeek=SystemClock.uptimeMillis();
        }
        boolean matches(Hit hit) {
            return hit!=null && hit.activity==activity.get() && hit.surface==surface.get()
                    && hit.manager==manager.get() && hit.id.equals(id) && hit.forward==forward;
        }
    }

    static boolean enabled() {
        try { return AccountAppearance.prefs(Margy.context()).getBoolean(ENABLED, false); }
        catch (Throwable ignored) { return false; }
    }

    static void setEnabled(boolean on) {
        cancel();
        AccountAppearance.prefs(Margy.context()).edit().putBoolean(ENABLED, on).apply();
    }

    static int seconds() {
        try {
            int value = AccountAppearance.prefs(Margy.context()).getInt(SECONDS, 5);
            return value >= 1 && value <= 60 ? value : 5;
        } catch (Throwable ignored) { return 5; }
    }

    static void setSeconds(int value) {
        if (value < 1 || value > 60) throw new IllegalArgumentException("1–60");
        cancel();
        AccountAppearance.prefs(Margy.context()).edit().putInt(SECONDS, value).apply();
    }

    /** The native detector starts a seek sequence; its single-tap behaviour stays intact otherwise. */
    public static boolean onDoubleTap(Object component, MotionEvent event) {
        cancel();
        if (!enabled() || event == null) return false;
        try {
            Hit hit = hit(component, event);
            if (hit == null) return false;
            seek(component, hit, hit.position);
            return true;
        } catch (Throwable error) {
            Diary.note("double tap seek: " + error);
            return false;
        }
    }

    /** After the initial double tap, each short tap on the same side adds another step. */
    static boolean onTouch(Activity activity, MotionEvent event, Window.Callback nativeCallback) {
        Session active = session;
        if (active == null) return false;
        int action = event.getActionMasked();
        try {
            if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1
                    || activity != active.activity.get() || !enabled()) {
                cancel();
                return false;
            }
            long now = SystemClock.uptimeMillis();
            if (action == MotionEvent.ACTION_DOWN) {
                Hit hit = hit(active.component.get(), event);
                if (now - active.lastSeek > CONTINUE_MS || !active.matches(hit)
                        || overControl(activity.getWindow().getDecorView(), hit.surface, event, 0)) {
                    cancel();
                    return false;
                }
                // Reset the native double-tap detector before forwarding this down. Its up is
                // cancelled only if this remains a short tap; swipes and holds keep their stream.
                cancelNative(nativeCallback, event);
                active.downAt = event.getEventTime();
                active.downX = event.getRawX(); active.downY = event.getRawY();
            } else if (active.downAt >= 0) {
                int slop = ViewConfiguration.get(activity).getScaledTouchSlop();
                boolean moved = Math.hypot(event.getRawX()-active.downX, event.getRawY()-active.downY) > slop;
                boolean held = event.getEventTime()-active.downAt >= ViewConfiguration.getLongPressTimeout();
                if (moved || held) {
                    cancel();
                    return false;
                }
                if (action == MotionEvent.ACTION_UP) {
                    active.downAt = -1;
                    cancelNative(nativeCallback, event);
                    Hit hit = hit(active.component.get(), event);
                    if (active.matches(hit)) {
                        // Native progress can lag behind seek(). Add to the last requested target
                        // so rapid taps never repeatedly seek to the same five-second destination.
                        seek(active.component.get(), hit, active.target);
                    } else cancel();
                    return true;
                }
            }
        } catch (Throwable error) {
            cancel();
            Diary.note("continued seek: " + error);
        }
        return false;
    }

    private static void cancelNative(Window.Callback callback, MotionEvent event) {
        MotionEvent cancelled = MotionEvent.obtain(event);
        cancelled.setAction(MotionEvent.ACTION_CANCEL);
        try { callback.dispatchTouchEvent(cancelled); }
        finally { cancelled.recycle(); }
    }

    private static boolean overControl(View view, View surface, MotionEvent event, int depth) {
        if (depth > 40 || !view.isShown()) return false;
        int[] at = new int[2]; view.getLocationOnScreen(at);
        float x=event.getRawX(), y=event.getRawY();
        if (x<at[0] || x>=at[0]+view.getWidth() || y<at[1] || y>=at[1]+view.getHeight()) return false;
        if (view != surface && view.isEnabled() && (view.isClickable() || view.isLongClickable())
                && (view.getWidth()<surface.getWidth()*.8f || view.getHeight()<surface.getHeight()*.8f)) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)view;
            for (int i=group.getChildCount()-1;i>=0;i--)
                if (overControl(group.getChildAt(i),surface,event,depth+1)) return true;
        }
        return false;
    }

    private static Hit hit(Object component, MotionEvent event) {
        if (component == null || !"47.2.41".equals(Version.TIKTOK)) return null;
        Object holder = NativeRead.get(NativeRead.get(component, "Bc"), "RU");
        Object post = NativeRead.get(holder, "getAweme");
        String id = NativeRead.aid(post);
        if (id.isEmpty() || SponsorBlock.photos(post) || !id.equals(PlayerTools.aid())) return null;
        Object player = NativeRead.get(holder, "V");
        Object surface = NativeRead.get(NativeRead.get(player, "getSurfaceHolder"), "getView");
        if (!(surface instanceof View)) surface = NativeRead.get(player, "getVideoView");
        if (!(surface instanceof View)) surface = NativeRead.get(NativeRead.get(holder, "Q3"), "getVideoView");
        if (!(surface instanceof View)) return null;
        View view = (View) surface;
        Activity activity = Watch.here();
        if (activity == null || LabPanels.shown(activity) || view.getRootView() != activity.getWindow().getDecorView()
                || !view.isShown() || !view.isAttachedToWindow()) return null;
        Rect bounds = new Rect();
        if (!view.getGlobalVisibleRect(bounds) || bounds.width() <= 0 || bounds.height() <= 0) return null;
        int[] origin = new int[2];
        view.getRootView().getLocationOnScreen(origin);
        float x = event.getRawX() - origin[0], y = event.getRawY() - origin[1];
        if (x < bounds.left || x >= bounds.right || y < bounds.top || y >= bounds.bottom) return null;
        float fraction = (x - bounds.left) / bounds.width();
        if (fraction >= 1f / 3f && fraction <= 2f / 3f) return null;
        Object manager = PlayerTools.manager();
        if (!id.equals(NativeRead.string(NativeRead.get(manager, "LJLIIIL")))) return null;
        Object position = NativeRead.get(manager, "getCurrentPosition");
        long duration = PlayerTools.duration(manager);
        if (!(position instanceof Number) || ((Number) position).longValue() < 0 || duration <= 0) return null;
        return new Hit(activity, view, manager, id, fraction > 2f / 3f, ((Number)position).longValue(), duration);
    }

    private static void seek(Object component, Hit hit, long from) {
        long target = Math.max(0, Math.min(hit.duration - 1,
                from + (hit.forward ? 1 : -1) * seconds() * 1000L));
        PlayerTools.cancelSmooth();
        try {
            NativeRead.floating(hit.manager, "seek", PlayerTools.percent(target, hit.duration));
            session = new Session(component, hit, target);
        } catch (Throwable error) {
            cancel();
            Diary.note("double tap seek: " + error);
        }
    }
}
