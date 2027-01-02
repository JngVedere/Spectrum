# Tested environment

[← README](../README.md)

As of 2027-01-02. The full list of app versions is in [`apps.json`](../app/src/main/assets/apps.json), and the apps each feature needs are in [`features.json`](../app/src/main/assets/features.json).

## Device

| Item | Value |
|---|---|
| Model | Chinese OPPO Pad Mini, OPD2515 |
| Chip | SM8845P |
| Build | `OPD2515_17.0.1.201(CN01)`, Android 17 (API 37) |
| Language | Korean (`ko-KR`) |

Global model:

| Item | Value |
|---|---|
| Model | Global OPPO Pad Mini, OPD2516 |
| Build | `OPD2516_17.0.1.200(EX01)`, Android 17 (API 37) |
| Security patch | 2026-11-01 |

Other builds work if they run Android 17, but some features may not. Other ColorOS devices were not tested. See [Compatibility](compatibility.md) for details.

## Root environment

| Component | Version |
|---|---|
| KernelSU (`ksud`) | 3.3.2 |
| Zygisk Next | 1.5.3 |
| Vector | 2.2 (3120) |

## App versions

These features hook into the code of an app, so they may stop working when the app is updated. If the place to hook is not found, most of them keep the original behavior.

| App | Version | Features |
|---|---|---|
| Launcher `com.android.launcher` | 17.5.5 | Left page, layout, taskbar icon, Circle to Search, opening the assistant |
| Widget page `com.coloros.assistantscreen` | 17.0.54 | App widgets, suggestions, Lens button |
| OPPO search `com.heytap.quicksearchbox` | 11.67.4.20 | Search part of the Korean text fixes |
| AI search `com.oplus.dmp` | 17.21.21 | AI search in Korean |
| My Devices `com.heytap.mydevices` | 17.25.20 | Device pictures |
| Bluetooth `com.android.bluetooth` | 16.0.0 | SSC and L2HC, calls and texts from your phone |
| Settings `com.android.settings` | 17.0.0 | Google services entry, codec list, Spectrum in Settings, hidden menus |
| Bluetooth settings `com.oplus.wirelesssettings` | 17.6.6 | Device icons, codec list |
| Theme store `com.heytap.themestore` | 17.11.21 | Theme store switches |
| Breeno Memory `com.oplus.aimemory` | 17.7.2 | Send to Gemini |
| Help `com.coloros.operationManual` | 17.20.27 | Global edition screens |
| SystemUI `com.android.systemui` | 17.99.02 | Gestures and power menu, trusted Wi-Fi, calls and texts from your phone |
| Phone `com.android.contacts` | 17.31.6 | Calls and texts from your phone |
| Messages `com.android.mms` | 17.80.0 | Calls and texts from your phone |
| Call screen `com.android.incallui` | 17.7.15 | Calls and texts from your phone |
| OPPO wake word `com.oplus.ovoicemanager.wakeup` | 17.1.260 | Screen-off "Hey Google" |
| Netflix `com.netflix.mediaclient` | 9.96.1 | Netflix HDR |
| Google Play services | 26.49.34 | Quick Share |
| Photos `com.coloros.gallery3d` | 17.24.84 | Quick Share button on the share screen, Google Lens button |
| Smart sidebar `com.coloros.smartsidebar` | 17.11.2 | Screen translation |
| Game manager `com.oplus.cosa` | 17.0.49 | Game frame interpolation |
| Google app `com.google.android.googlequicksearchbox` | 17.84.16 | Circle to Search, Lens, Discover |

On the global ROM (`OPD2516_17.0.1.200(EX01)`), as of 2027-01-02:

| App | Version |
|---|---|
| Launcher `com.android.launcher` | 17.5.5 |
| My Devices `com.heytap.mydevices` | 17.25.20 |
| Widget page `com.coloros.assistantscreen` | 17.0.55 |
| Bluetooth settings `com.oplus.wirelesssettings` | 17.7.0 |

## Checked on a real device

- **Circle to Search**: opening it by long-pressing the gesture bar
- **Discover**: switching to full screen in landscape, cancelling with a short swipe, going back with a swipe and the home key, returning to the widget page
- **Links**: opening links meant for the OPPO browser in the default browser, redirecting to Play pages and searches, and undoing both
- **Telling apps this is a global device**: Quick Share becomes available and transfers files. Widevine L1 and Play Integrity STRONG are kept while it is on
- **L2HC**: connected to supported earphones at 48 kHz, 24 bit
- **Overseas theme store**: home, categories, search and detail pages in English, downloading a free theme, going back to the Chinese store after turning it off
- **Layout**: all seven sizes
- **App widgets**: adding, resizing (including 4×1), suggestions
- **Korean text fixes**: search engines, Play results, popular searches, result tabs, Lens, Korean answers in AI search
- **Netflix HDR**: when reporting a OnePlus 12
- **Screen-off "Hey Google"**: opening Gemini with the screen off
- **Calls and texts from your phone**: connecting a phone, making and taking calls on the pad, the call microphone, sending and receiving texts without duplicates after reconnecting, clean-up after disconnecting
- **Soft reboot in the power menu**, **Pause all and Resume**, and the automatic pause with a simulated update signal
- **Settings backup**, and the Google services entry in the Settings search
- **Switches inside the Settings app**: the page and scroll position stay the same after a change
- **App update**: from 0.4.1 to 0.5.0 inside the app

## Not checked yet

| Feature | What is left to check |
|---|---|
| Discover | Portrait, split screen, recovery after a failed connection |
| SSC | A connection to real Galaxy Buds, and the sound quality |
| L2HC | Comparing the sound quality |
| Pen latency | Whether you can feel a difference while writing |
| Theme store | Applying unsigned themes, applying themes from the overseas store and paying there |
| Google services entry in Settings | Portrait |
| Calls and texts from your phone | Use together with earphones, staying connected for a long time |
| Automatic pause | A real system update |
| App compatibility marks | **Needs checking (검사 필요)** on a real device |
| Telling apps this is a global device | What else changes in other apps besides Quick Share, and whether Quick Share goes off again after turning it off |
| Global ROM (`OPD2516_17.0.1.200(EX01)`) | Game frame interpolation in a real game, sound over SSC/L2HC, widgets in Shelf after a full restart |

## What is never changed

Spectrum does not modify the model, the build fingerprint, system properties that could affect Play Integrity or Widevine, or files on read-only partitions. The font and the LHDC list are mounted over the originals temporarily instead of editing them. Even so, the effects of root and Vector themselves cannot be ruled out.
