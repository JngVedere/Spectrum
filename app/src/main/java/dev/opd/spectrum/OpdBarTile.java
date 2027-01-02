package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quick settings "스위치" tile: toggles Spectrum's gesture-bar Circle to Search ({@code GoogleSettings.CTS}).
 * On global ROM this syncs directly with ColorOS Settings ({@code circle_to_search_enable_navi}); on China ROM
 * it toggles {@code persist.spectrum.google.cts} and reflects whether hooks are active or need a soft reboot.
 */
public final class OpdBarTile extends TileService {
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override public void onStartListening() { refresh(); }

    @Override public void onClick() {
        if (isLocked()) unlockAndRun(this::toggle); else toggle();
    }

    private void refresh() {
        RootControl.WORK.execute(() -> {
            OpdStore.CtsResult result = OpdStore.readCts(OpdStore.backend(new RootControl(this)));
            main.post(() -> show(result));
        });
    }

    private void toggle() {
        if (!BUSY.compareAndSet(false, true)) return;
        RootControl.WORK.execute(() -> {
            try {
                RootControl root = new RootControl(this);
                OpdStore.CtsResult result = OpdStore.toggleCts(OpdStore.backend(root));
                if (result.ok()) {
                    main.post(() -> show(result));
                } else {
                    OpdStore.CtsResult actual = OpdStore.readCts(OpdStore.backend(root));
                    String notice = result.missingTargets()
                            ? tr("Spectrum에서 ‘제스처 바 길게 누르기’를 켜 Vector 대상을 먼저 추가하세요.")
                            : result.error();
                    main.post(() -> {
                        show(actual);
                        Toast.makeText(this, notice, Toast.LENGTH_LONG).show();
                    });
                }
            } finally {
                BUSY.set(false);
            }
        });
    }

    private void show(OpdStore.CtsResult result) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel(tr("스위치"));
        if (!result.ok()) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.setSubtitle(result.subtitle());
        } else {
            tile.setState(result.on() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.setSubtitle(result.subtitle());
        }
        tile.updateTile();
    }
}
