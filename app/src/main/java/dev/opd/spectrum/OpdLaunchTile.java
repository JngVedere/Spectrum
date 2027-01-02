package dev.opd.spectrum;

import android.app.PendingIntent;
import android.content.Intent;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/**
 * Stateless quick settings launch tiles: {@link Search} opens Circle to Search, {@link Assistant} opens Gemini.
 * Both collapse the shade via {@link OpdLaunchActivity} and require unlock when locked.
 */
public abstract class OpdLaunchTile extends TileService {
    abstract int source();

    @Override public void onStartListening() {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setState(Tile.STATE_INACTIVE);
        tile.updateTile();
    }

    @Override public void onClick() {
        // startActivityAndCollapse asks for unlock when locked and collapses the shade before starting OpdLaunchActivity.
        Intent intent = new Intent(this, OpdLaunchActivity.class)
                .putExtra(OpdLaunchActivity.SOURCE, source())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        startActivityAndCollapse(PendingIntent.getActivity(
                this, source(), intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    public static final class Search extends OpdLaunchTile {
        @Override int source() { return OpdLaunchActivity.TILE_SEARCH; }
    }

    public static final class Assistant extends OpdLaunchTile {
        @Override int source() { return OpdLaunchActivity.TILE_ASSISTANT; }
    }
}
