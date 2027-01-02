package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import java.util.concurrent.atomic.AtomicBoolean;

/** Quick settings tile for grayscale reading mode; shares {@link OpdSetting#reading} and {@link OpdStore#ORIGINALS}. */
public final class OpdReadingTile extends OpdToggleTile {
    private static final AtomicBoolean BUSY = new AtomicBoolean();

    public OpdReadingTile() { super(BUSY); }

    @Override String label() { return tr("독서 모드 (흑백)"); }

    @Override OpdStore.ToggleResult read(OpdStore.Backend backend) { return OpdStore.readReading(backend); }

    @Override OpdStore.ToggleResult toggle(OpdStore.Store originals, OpdStore.Backend backend) {
        return OpdStore.toggleReading(originals, backend);
    }

    @Override String unavailableSubtitle(OpdStore.ToggleResult result) {
        return result.unsupported() ? tr("미지원 색 보정") : super.unavailableSubtitle(result);
    }
}
