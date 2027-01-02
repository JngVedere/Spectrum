package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;

/** Quick settings tile controlling {@link OpdKeepAwakeService}. */
public final class OpdKeepAwakeTile extends TileService {
    private boolean listening, pending;
    private final BroadcastReceiver changed = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            pending = false;
            show();
        }
    };

    @Override public void onStartListening() {
        if (!listening) {
            registerReceiver(changed, new IntentFilter(OpdKeepAwakeService.CHANGED), RECEIVER_NOT_EXPORTED);
            listening = true;
        }
        pending = false;
        show();
    }

    @Override public void onStopListening() {
        if (listening) {
            unregisterReceiver(changed);
            listening = false;
        }
    }

    @Override public void onClick() {
        if (isLocked()) unlockAndRun(this::toggle); else toggle();
    }

    private void toggle() {
        if (pending) return;
        if (OpdKeepAwakeService.active()) {
            OpdKeepAwakeService.stop(this);
            return;
        }
        pending = true;
        show();
        try {
            startForegroundService(new Intent(this, OpdKeepAwakeService.class));
        } catch (RuntimeException refused) {
            pending = false;
            show();
            Toast.makeText(this, tr("‘켜진채 유지’를 켜지 못했습니다."), Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onTileRemoved() {
        OpdKeepAwakeService.stop(this);
    }

    private void show() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean on = OpdKeepAwakeService.active();
        tile.setLabel(tr("켜진채 유지"));
        tile.setState(pending ? Tile.STATE_UNAVAILABLE : on ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setSubtitle(pending ? tr("켜는 중…") : on ? tr("켜짐") : tr("꺼짐"));
        tile.updateTile();
    }
}
