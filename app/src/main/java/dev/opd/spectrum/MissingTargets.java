package dev.opd.spectrum;

import static dev.opd.spectrum.Lang.tr;

import dev.opd.spectrum.google.HookTargets;
import java.io.IOException;
import java.util.List;

/** tools.sh refused an action, before changing anything, because apps it needs are no Vector targets yet. */
final class MissingTargets extends IOException {
    final String action;
    final List<String> targets;

    MissingTargets(String action, List<String> targets) {
        super(tr("필요한 앱이 Vector 대상에 없습니다. 껐다가 다시 켜서 추가하세요."));
        this.action = action;
        this.targets = targets;
    }

    /** Only these load their hooks at the next soft reboot; other apps when they start. */
    boolean reboot() {
        return targets.contains(HookTargets.SYSTEM) || targets.contains("com.android.systemui");
    }
}
