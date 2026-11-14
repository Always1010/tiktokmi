package mi.tiktokmi;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

/** Standalone entry; video tools use the same pages inside their playing Activity. */
public final class LabActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        setTheme(LabUi.night(this) ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.setStatusBarColor(LabUi.paper(this));
        window.setNavigationBarColor(Build.VERSION.SDK_INT >= 26 ? LabUi.paper(this) : LabUi.INK);
        int visibility = LabUi.night(this) ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26 && !LabUi.night(this)) visibility |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(visibility);
        if (Build.VERSION.SDK_INT >= 29) {
            window.setStatusBarContrastEnforced(false); window.setNavigationBarContrastEnforced(false);
            window.getDecorView().setForceDarkAllowed(false);
        }
        if (state == null) LabPanels.open(this, getIntent());
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); LabPanels.open(this, intent);
    }
    @Override public void onBackPressed() { if (!LabPanels.back(this)) super.onBackPressed(); }
    void accountChanged() { LabPanels.accountChanged(this); }
    void seekSummary(String scope, String id, long position) { LabPanels.seekSummary(this, scope, id, position); }
}
