# Setup

[← README](../README.md)

## What you need

- **Device**: a Chinese OPPO Pad Mini (OPD2515) on build `OPD2515_17.0.1.201(CN01)`. For other firmware, read [Compatibility](compatibility.md) first.
- **Root**: root access through KernelSU. Spectrum does not root the device.
- **Zygisk Next and Vector**: needed for the features marked with their names in the app. Vector has to support module API 102.
- **APK**: from [Releases](https://github.com/JngVedere/Spectrum/releases/latest), or one you [built yourself](building.md)

The versions that were checked are in [Tested environment](hardware.md).

## Steps

1. **Install the APK.** To replace a version you already have, the new APK needs the same signature.
2. **Open Spectrum and allow root access.** If you denied it, tap **Open KernelSU (KernelSU 열기)** on the overview, allow Spectrum there and come back. If KernelSU is not installed, the button opens its GitHub page.
3. **Check the device on the overview.** It shows the model, build, root, Zygisk Next and Vector. "Installed (설치됨)" means the module's files are there, not that it has been loaded.
4. **Turn on the Spectrum module in the Vector manager.** You do not have to pick the target apps yourself.
5. **Turn on the features you want.** Only the system is in scope by default. When a feature needs another app, Spectrum tells you which one and adds it only when you **Accept (수락)**. [Usage](usage.md) describes each feature.
6. **Tap Soft reboot (소프트 재부팅) at the bottom of the menu.** Unsaved work is lost.

> [!WARNING]
> If your root is temporary, do not fully reboot: you may lose root. A soft reboot restarts only Android, so the kernel and root stay.

## When do I have to restart?

| Feature | Turning on | Turning off |
|---|---|---|
| Circle to Search, assistant shortcuts, Google app protection, telling apps this is a global device | Soft reboot | At once |
| File picker, default browser, Google Play links, keeping apps in the background, power button double press, soft reboot in the power menu | Soft reboot the first time, then at once | At once |
| Pen latency | Pen sensitivity at once; display timing and the performance boost need a soft reboot | At once |
| Push notifications for closed apps, relaxed memory clean-up, keeping services on "Close all", root hiding, trusted Wi-Fi unlock | Soft reboot the first time, then at once | At once |
| Screen-off "Hey Google" | Soft reboot if an app was added to Vector's scope, otherwise at once | At once |
| Spectrum in Settings, global system settings | At once; the Settings app may close the first time | At once |
| Google services on the first Settings page | At once | At once |
| Left page of the home screen, layout, app search icon in the taskbar | The home screen restarts by itself | Same |
| App widgets, theme store, Netflix HDR | The app in question is closed by itself | Same |
| Blocking theme store updates | Soft reboot the first time, then at once | At once |
| Korean text fixes | At once, and the home screen restarts by itself; the notification shade and quick settings need a soft reboot | Same |
| SSC and L2HC | **Restart Bluetooth (Bluetooth 다시 켜기)** | Same |
| Calls and texts from your phone | Soft reboot the first time, then **Restart Bluetooth** | **Restart Bluetooth** |
| System font | Soft reboot | Soft reboot |

## Using it together with Ember

Spectrum shares no app data or signature with Ember, so both can be installed. Turn each feature on in only one of them. If the China limits (Ember's Google integration) are lifted in both, Ember handles it. Features that change the same value, such as low-latency audio and the GPU, should also be managed by one app only.

## Next

- [Usage](usage.md)
- [Troubleshooting](troubleshooting.md), if a feature does not work
