# Updating and uninstalling

[← README](../README.md)

## Updating Spectrum

Tap **Check for updates (업데이트 확인)** on the **Settings (설정)** tab, or install a new APK with the same signature over the old one. Your settings are kept. Versions with changed hooks apply after a soft reboot.

An APK with a different signature cannot be installed over the old one. If you have to uninstall and install again, see [Uninstalling](#uninstalling) first.

## Before a system update

> [!WARNING]
> Spectrum is not locked after an update, so the features you turned on [apply to the new firmware as they are](compatibility.md). Undoing them may not work on the new firmware, so turn them off **before you update**.

**Automatic pause:** within 30 seconds after an update has been installed, Spectrum returns every feature to stock and remembers what was on. If the update app wants to restart right away, it is held for up to 2 minutes. If a feature could not be turned off, you are told, so check before you restart. After restarting into the new version, **Resume (다시 켜기)** on the overview brings everything back. If you resume before that, Spectrum does not pause again by itself for the same update, except when you tap the restart button in the update app. The home screen goes back to 6x4 until you resume.

It does not work by itself in these cases, so do it by hand: Vector or root is off, you have not unlocked the device since it booted, you restarted from the power menu within 30 seconds after the install finished, or you install from a computer or recovery.

To do it by hand, tap **Pause all (모두 일시 정지)** on the overview or follow these steps.

1. On the **Audio (오디오)** tab, turn off **Low-latency audio per app (앱별 저지연 오디오)**. The only backup of the original policy is inside Spectrum.
2. On the **Globalization (글로벌화)** tab, turn off **Korean text fixes (한국어 보완)**.
3. On the **Home screen (홈 화면)** tab, turn off **Lift layout limits (레이아웃 제한 풀기)**. The home screen goes back to 6x4.
4. On the **Input (버튼 및 입력)** tab, turn off **Reduce writing delay in the chosen apps (선택한 앱에서 필기 중 지연 감소)**.
5. Turn off the system font and the LHDC v3 allowlist.
6. On the **System (시스템)** tab, turn off **Block system updates (시스템 업데이트 막기)**. The update entry comes back in Settings.

## Uninstalling

**Before either uninstall method**, restore any [OpdCTS](usage.md#opdcts) settings you want to undo. Reset per-app resolution separately under **OpdCTS → Advanced → Changed apps**. Android can keep these settings, but uninstalling erases Spectrum’s restore records.

Tap **Turn off and uninstall (모두 끄고 삭제)** on the **Settings (설정)** tab. Spectrum turns off its features and then uninstalls itself. If something cannot be turned off, it stays installed and tells you what is left. Soft reboot afterwards to remove it from running apps too.

**From the home screen or Settings:** the uninstall waits while Spectrum turns everything off, for up to 1 minute, and then goes on either way. A notification tells you if something is left. Installing a new version over the old one does not turn anything off.

This does not work if root or Vector is off, or if you have not soft rebooted since you installed the version that added it. The button does not need Vector. Zygisk Next and Vector themselves are left alone.

To do it by hand:

1. Do steps 1–6 under [Before a system update](#before-a-system-update).
2. Turn off every other feature that is on. Set the left page to the **Widget page (위젯 모아서 보기)** and refresh rates to **Auto (자동)**.
3. Use **Restore the original value (원래 값으로 복원)** for the GPU.
4. Uninstall Spectrum and soft reboot.

A font file you chose and the LHDC v3 list stay unused in `/data/adb/spectrum-overlays`. You can delete that folder after a full reboot. The copies of your home screens stay in `/data/adb/spectrum-home`, which you can delete too.

The preparation script for soft reboots, `/data/adb/emulated-soft-reboot.d/spectrum.sh`, stays. It also helps when other tools soft reboot, but you can delete it if you do not need it.

## If you updated or uninstalled without turning things off

| What is left | How to undo it |
|---|---|
| System updates are blocked | `adb shell pm enable com.oplus.ota` (no root needed) |
| Broken text or apps acting up | Turn off the Korean text fixes with the commands below |
| Font, LHDC list | A full reboot removes them. You may also lose temporary root |
| Minimum GPU clock, power saving | A full reboot undoes them |
| Low-latency audio policy | If Spectrum and the build are still the same, turn it off in the app. If you removed Spectrum or its data, the original is gone; if you updated the system, the app cannot restore it |

The Korean text fixes are registered as one overlay per package. List them and turn off the ones you need to.

```sh
adb shell cmd overlay list | grep spectrum.ko
adb shell cmd overlay disable --user 0 android:spectrum.ko.com.android.settings
```
