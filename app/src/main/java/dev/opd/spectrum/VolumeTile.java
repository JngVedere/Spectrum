package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.SharedPreferences;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class VolumeTile extends TileService {
    @Override public void onStartListening() { update(false); }
    @Override public void onClick() {
        if (isLocked()) unlockAndRun(() -> update(true)); else update(true);
    }

    private void update(boolean toggle) {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean enabled = VolumeKeys.enabled(this);
        SharedPreferences prefs = getSharedPreferences(VolumeKeys.PREFS, MODE_PRIVATE);
        boolean blocked = prefs.getBoolean("block", false);
        if (enabled && toggle) {
            blocked = !blocked;
            prefs.edit().putBoolean("block", blocked).apply();
        }
        tile.setState(!enabled ? Tile.STATE_UNAVAILABLE : blocked ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(enabled ? tr("미디어 재생 중") : tr("접근성 설정 필요"));
        tile.updateTile();
    }
}
