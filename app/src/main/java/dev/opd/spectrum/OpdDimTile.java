package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.concurrent.atomic.AtomicBoolean;

/** Quick settings tile for Extra Dim (active state only; preserves {@link OpdSetting#LEVEL}). */
public final class OpdDimTile extends OpdToggleTile {
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    public OpdDimTile() { super(BUSY); }

    @Override String label() { return tr("딥 다크 모드"); }

    @Override OpdStore.ToggleResult read(OpdStore.Backend backend) { return OpdStore.readDim(backend); }

    @Override OpdStore.ToggleResult toggle(OpdStore.Store originals, OpdStore.Backend backend) {
        return OpdStore.toggleDim(originals, backend);
    }

    @Override void onToggled() { OpdWidget.refresh(this); }
}
