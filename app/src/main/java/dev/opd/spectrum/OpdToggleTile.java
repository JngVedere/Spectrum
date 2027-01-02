package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.widget.Toast;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/** Shared lock/debounce/async read-toggle-reread lifecycle for binary OpdCTS quick-settings tiles. */
abstract class OpdToggleTile extends TileService {
    record Outcome(OpdStore.ToggleResult shown, String error) {}

    private final AtomicBoolean busy;
    private final Handler main = new Handler(Looper.getMainLooper());

    OpdToggleTile(AtomicBoolean busy) {
        this.busy = busy;
    }

    abstract String label();

    abstract OpdStore.ToggleResult read(OpdStore.Backend backend);

    abstract OpdStore.ToggleResult toggle(OpdStore.Store originals, OpdStore.Backend backend);

    void onToggled() {}

    String unavailableSubtitle(OpdStore.ToggleResult result) {
        return tr("루트 권한 필요");
    }

    @Override public void onStartListening() { refresh(); }

    @Override public void onClick() {
        if (isLocked()) unlockAndRun(this::toggle); else toggle();
    }

    private void refresh() {
        RootControl.WORK.execute(() -> {
            OpdStore.ToggleResult result = read(OpdStore.backend(new RootControl(this)));
            main.post(() -> show(result));
        });
    }

    private void toggle() {
        if (!busy.compareAndSet(false, true)) return;
        RootControl.WORK.execute(() -> {
            Outcome outcome = runToggle(busy, () -> {
                OpdStore.Backend backend = OpdStore.backend(new RootControl(this));
                return performToggle(
                        () -> toggle(OpdStore.originalsStore(this), backend),
                        () -> read(backend),
                        this::onToggled);
            });
            main.post(() -> {
                show(outcome.shown());
                if (outcome.error() != null) Toast.makeText(this, outcome.error(), Toast.LENGTH_SHORT).show();
            });
        });
    }

    static Outcome runToggle(AtomicBoolean busy, Supplier<Outcome> work) {
        try {
            return work.get();
        } finally {
            busy.set(false);
        }
    }

    static Outcome performToggle(
            Supplier<OpdStore.ToggleResult> toggle,
            Supplier<OpdStore.ToggleResult> reread,
            Runnable onToggled) {
        OpdStore.ToggleResult result = toggle.get();
        if (result.ok()) {
            onToggled.run();
            return new Outcome(result, null);
        }
        return new Outcome(reread.get(), result.error());
    }

    private void show(OpdStore.ToggleResult result) {
        Tile tile = getQsTile();
        if (tile == null) return;
        tile.setLabel(label());
        if (!result.ok()) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            tile.setSubtitle(unavailableSubtitle(result));
        } else {
            tile.setState(result.on() ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
            tile.setSubtitle(result.on() ? tr("켜짐") : tr("꺼짐"));
        }
        tile.updateTile();
    }
}
