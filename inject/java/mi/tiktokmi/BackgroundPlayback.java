package mi.tiktokmi;

import com.bytedance.keva.Keva;
import com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl;
import android.os.Handler;
import android.os.Looper;
import java.lang.ref.WeakReference;

/** Opt into TikTok's native background player without changing its saved preference. */
public final class BackgroundPlayback {
    private static volatile WeakReference<Object> repeatingFeed;

    private BackgroundPlayback() {}

    /** Read after TikTok's lazy experiment cache, so toggles never pollute that cache. */
    public static int mode(int original) {
        return Flags.isOn(Flags.KEY_BACKGROUND) ? 2 : original;
    }

    /** Called when the native single-video session actually takes over the player. */
    public static boolean repeatOnHandoff(Object session) {
        boolean repeat = session != null && !Version.LITE && Flags.isOn(Flags.KEY_BACKGROUND);
        repeatingFeed = repeat ? new WeakReference<>(session) : null;
        return repeat;
    }

    /** The native context is unique to a handoff. A later toggle cannot arm an old session. */
    public static boolean isRepeatingFeed(Object session) {
        WeakReference<Object> current = repeatingFeed;
        return session != null && current != null && current.get() == session;
    }

    /** Stop an existing native session on disable; enabling never starts a paused video. */
    static void changed(boolean wasOn) {
        if (!wasOn || Flags.isOn(Flags.KEY_BACKGROUND) || Version.LITE) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            new Handler(Looper.getMainLooper()).post(() -> changed(true));
            return;
        }
        try {
            BackgroundPlayServiceImpl.margytStopBackground();
        } catch (Throwable error) {
            Diary.note("background playback stop: " + error);
        }
    }

    /** Only reads in the native background-play settings class are redirected here. */
    public static boolean getBoolean(Keva preferences, String key, boolean fallback) {
        if (preferences != null && "long_term_bg_play_enable".equals(key)
                && Flags.isOn(Flags.KEY_BACKGROUND)) return true;
        return preferences.getBoolean(key, fallback);
    }
}
