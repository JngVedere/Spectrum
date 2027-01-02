package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Quick settings toggle for blocking Volume Up during media playback via the system_server hook. */
public final class VolumeTile extends TileService {
    @Override public void onStartListening() { update(false); }

    @Override public void onClick() {
        if (isLocked()) unlockAndRun(() -> update(true)); else update(true);
    }

    private void update(boolean toggle) {
        RootControl.WORK.execute(() -> {
            RootControl root = new RootControl(this);
            try {
                String report = root.tool("volume");
                boolean blocked = DeviceOptions.volumeBlock(report);
                if (toggle) {
                    root.tool("volumeset block " + (blocked ? 0 : 1));
                    report = root.tool("volume");
                    blocked = DeviceOptions.volumeBlock(report);
                }
                boolean ready = DeviceOptions.volumeReady(report);
                show(blocked ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE,
                        blocked && !ready ? tr("소프트 재부팅 필요") : tr("미디어 재생 중"));
            } catch (Exception failed) {
                show(Tile.STATE_UNAVAILABLE, tr("루트 권한 필요"));
            }
        });
    }

    private void show(int state, String subtitle) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(state);
        tile.setSubtitle(subtitle);
        tile.updateTile();
    }
}
