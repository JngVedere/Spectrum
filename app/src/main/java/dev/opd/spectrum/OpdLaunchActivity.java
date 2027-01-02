package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.IOException;

/**
 * Non-exported transparent trampoline for {@link OpdLaunchTile}. Waits until the quick settings shade finishes
 * collapsing so Circle to Search captures the original screen and Gemini opens over it; never runs while locked.
 */
public final class OpdLaunchActivity extends Activity {
    static final String SOURCE = "opd_launch_source";
    static final int TILE_SEARCH = 1;
    static final int TILE_ASSISTANT = 2;
    private static final long SHADE_TIMEOUT_MS = 1000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private Runnable afterShade;
    private boolean fired;

    static boolean screenAllows(Context context) {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return power != null && keyguard != null && power.isInteractive() && !keyguard.isKeyguardLocked();
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int source = getIntent() == null ? 0 : getIntent().getIntExtra(SOURCE, 0);
        if (source != TILE_SEARCH && source != TILE_ASSISTANT) {
            finish();
            return;
        }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        getWindow().setStatusBarContrastEnforced(false);
        getWindow().setNavigationBarContrastEnforced(false);

        afterShade = () -> runTrigger(source);
        main.postDelayed(afterShade, SHADE_TIMEOUT_MS);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus || afterShade == null) return;
        main.removeCallbacks(afterShade);
        Runnable next = afterShade;
        afterShade = null;
        next.run();
    }

    private void runTrigger(int source) {
        if (fired) return;
        fired = true;
        afterShade = null;
        if (isFinishing() || isDestroyed() || !screenAllows(this)) {
            finish();
            return;
        }
        String action = source == TILE_SEARCH ? "search" : "assist";
        Context app = getApplicationContext();
        RootControl.WORK.execute(() -> {
            if (!screenAllows(app)) {
                main.post(this::finish);
                return;
            }
            String error = null;
            try {
                new RootControl(app).opdTrigger(action);
            } catch (IOException | InterruptedException failed) {
                if (failed instanceof InterruptedException) Thread.currentThread().interrupt();
                error = source == TILE_SEARCH
                        ? tr("서클 투 서치를 열지 못했습니다. Google 앱과 기본 어시스턴트를 확인하세요.")
                        : tr("Gemini 어시스턴트를 열지 못했습니다. Google 앱과 기본 어시스턴트를 확인하세요.");
            }
            String notice = error;
            main.post(() -> {
                if (notice != null) Toast.makeText(app, notice, Toast.LENGTH_LONG).show();
                finish();
            });
        });
    }

    @Override protected void onDestroy() {
        if (afterShade != null) main.removeCallbacks(afterShade);
        super.onDestroy();
    }
}
