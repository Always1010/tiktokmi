package mi.tiktokmi;

import android.app.Activity;
import android.app.Fragment;
import android.app.FragmentManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import java.lang.ref.WeakReference;
import java.util.WeakHashMap;

/** Tool navigation shares the native video's Activity and never commands its player. */
public final class LabPanels {
    private static final String TAG = "mi.lab.pages";
    private static final WeakHashMap<Activity, Object> callbacks = new WeakHashMap<>();
    private static final WeakHashMap<Activity, Long> backKeys = new WeakHashMap<>();
    private LabPanels() {}

    private static LabPage page(Activity activity) {
        if (activity == null || activity.isDestroyed()) return null;
        Fragment fragment = activity.getFragmentManager().findFragmentByTag(TAG);
        return fragment instanceof LabPage && !fragment.isRemoving() ? (LabPage) fragment : null;
    }
    static boolean shown(Activity activity) { return page(activity) != null; }
    static String location(Activity activity) { LabPage current = page(activity); return current == null ? "" : current.location(); }
    static Intent intent(Bundle arguments) { return arguments == null ? null : new Intent().putExtras(arguments); }

    static boolean open(Activity activity, Intent intent) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        if (!(activity instanceof LabActivity) && Watch.here() != activity) return false;
        FragmentManager manager = activity.getFragmentManager();
        if (Build.VERSION.SDK_INT >= 26 && manager.isStateSaved()) return false;
        if (!(activity.findViewById(android.R.id.content) instanceof android.view.ViewGroup)) return false;
        LabPage existing = page(activity);
        LabSummaryWindow.rememberForReturn(activity);
        LabSummaryWindow.dismiss(activity);
        if (existing != null) existing.open(intent);
        else {
            LabPage opened = new LabPage();
            if (intent != null) opened.setArguments(intent.getExtras());
            manager.beginTransaction().add(android.R.id.content, opened, TAG).commit();
            manager.executePendingTransactions();
        }
        changed(activity);
        return true;
    }
    static void close(Activity activity) {
        LabPage current = page(activity);
        if (current == null) return;
        current.closing();
        activity.getFragmentManager().beginTransaction().remove(current).commit();
        activity.getFragmentManager().executePendingTransactions();
        if (activity instanceof LabActivity) activity.finish();
        else {
            changed(activity);
            LabSummaryWindow.restoreAfterReturn(activity);
        }
    }
    public static boolean back(Activity activity) {
        if (LabInlineDialog.back(activity) || LabOverlay.back(activity) || LabSummaryWindow.back(activity)) return true;
        LabPage current = page(activity);
        if (current == null) return false;
        current.onBackPressed();
        return true;
    }
    /** The host's key delegate runs before Activity.onBackPressed on older back paths. */
    public static boolean key(Activity activity, int code, android.view.KeyEvent event) {
        if (code != android.view.KeyEvent.KEYCODE_BACK || event == null) return false;
        if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
            if (!backKeys.containsKey(activity) && !shown(activity) && !LabInlineDialog.shown(activity)
                    && !LabOverlay.menuShown(activity) && !LabSummaryWindow.shown(activity)) return false;
            backKeys.put(activity, event.getDownTime());
            return true;
        }
        if (event.getAction() != android.view.KeyEvent.ACTION_UP) return false;
        Long down = backKeys.remove(activity);
        boolean captured = down != null && down == event.getDownTime();
        if (event.isCanceled()) return captured;
        return back(activity) || captured;
    }
    static boolean seekSummary(Activity activity, String scope, String id, long position) {
        LabPage current = page(activity);
        if (current == null) return false;
        current.seekSummary(scope, id, position);
        return true;
    }
    static void accountChanged(Activity activity) {
        LabInlineDialog.dismissAll(activity);
        LabPage current = page(activity);
        if (current != null) current.accountChanged();
    }
    static void changed(Activity activity) {
        LabOverlay.panelsChanged(activity);
        if (Build.VERSION.SDK_INT >= 33) Api33.changed(activity);
    }
    static void destroyed(Activity activity) {
        backKeys.remove(activity);
        LabInlineDialog.dismissAll(activity);
        if (Build.VERSION.SDK_INT >= 33) Api33.remove(activity);
    }
    private static final class Api33 {
        static void changed(Activity activity) {
            boolean active = shown(activity) || LabInlineDialog.shown(activity)
                    || LabOverlay.menuShown(activity) || LabSummaryWindow.shown(activity);
            if (!active) { remove(activity); return; }
            if (callbacks.containsKey(activity)) return;
            WeakReference<Activity> owner = new WeakReference<>(activity);
            android.window.OnBackInvokedCallback callback = () -> {
                Activity current = owner.get();
                if (current != null) back(current);
            };
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
            callbacks.put(activity, callback);
        }
        static void remove(Activity activity) {
            Object callback = callbacks.remove(activity);
            if (callback != null) activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                    (android.window.OnBackInvokedCallback) callback);
        }
    }
}
