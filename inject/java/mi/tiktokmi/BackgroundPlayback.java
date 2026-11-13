package mi.tiktokmi;

import com.bytedance.keva.Keva;
import com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl;
import android.os.Handler;
import android.os.Looper;

/** Opt into TikTok's native background player without changing its saved preference. */
public final class BackgroundPlayback {

    private BackgroundPlayback() {}

    /** Read after TikTok's lazy experiment cache, so toggles never pollute that cache. */
    public static int mode(int original) {
        return Flags.isOn(Flags.KEY_BACKGROUND) ? 2 : original;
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
