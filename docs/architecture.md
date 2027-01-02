# Architecture

[← README](../README.md)

## Overview

```text
Spectrum app ──su──> res/raw/*.sh ──> system services · sysfs · persist.spectrum.*
                                                                   │
                                          read by the hooks in each process
Vector ──> system_server · SystemUI · launcher · Bluetooth · OPPO apps · Google app · Netflix
```

- The **app** draws the screens and runs only fixed scripts as root. Nothing runs a command typed in by the user.
- The **scripts** first check root and the build through `device.sh`, and read a value back after changing it.
- The **hooks** are in `app/src/codecLab` and run through Vector. They do not talk to the app directly but read system properties.

## App

| Class | Role |
|---|---|
| `MainActivity`, `NavigationRail` | Tabs and switching between pages |
| `HostActivity` | What pages and cards may ask of the activity, so that they don't depend on `MainActivity` |
| `Features` | One row per feature: ROM, card, settings file, values per app, recommendation |
| `FeatureMeta` | The cards: title, tab, help, warning and badge |
| `Dashboard` | Overview |
| `AppsPanel` | Refresh rate, low latency, background and root hiding per app |
| `ToolsPanel`, `…Controls` | Cards on the other tabs. `ToolsPanel` builds them, and each registers what to read when its tab opens (`onOpen`). Cards with more than a switch have a class of their own |
| `ToolRunner` | Runs the root work of a card and locks the card, or the whole page, meanwhile |
| `RootControl` | Runs `su` |
| `RootActions`, `RootErrors` | The commands `tools.sh` may be asked for and the form of its reports, and the messages for its exit codes |
| `MissingTargets`, `TargetsDialog` | The Vector targets a refused root command needs, and the question about adding them |
| `Packages` | Whether an app is installed and usable, and its name |
| `AudioPolicy`, `AudioStore` | Edits the low-latency policy, keeps the original and checks hashes |
| `SettingsBackup` | Validation and comparison for the settings file. Values are applied through each switch's `tools.sh` command, not `setprop` |
| `OpdScale`, `OpdScalePicker` | Per-app render resolution. Check Android compatibility overrides before editing and after each operation, journaling individual flags locally for recovery |
| `OpdPanel`, `OpdPages`, `OpdSetting` | OpdCTS pages, created on first entry. Fixed Settings keys, validated values and device-local originals, independent of Spectrum presets |
| `OpdLink` | Hidden ColorOS 17 settings pages, shown only when the package manager resolves the activity |
| `Recommended` | The options offered together on the overview and the Settings tab |
| `StockSettings` | Finds what differs from the stock system, for pausing, resuming and turning everything off |
| `Support`, `SupportCard`, `AppCheck` | Reads `devices.json`, `apps.json` and `features.json`, and shows the firmware and app compatibility marks |
| `AppBuild` | Tells builds of an app apart by their code |
| `SettingsPanel`, `Updates`, `OpenSource` | Settings and Licenses tabs: language, app update and licenses |
| `OptionSearch` | Lists the options of every tab by reading their cards, and opens the one picked |
| `Lang` | Text written in the code, in the language in use |
| `Popup`, `Controls` | The shared popup, switches, buttons and capsules |
| `PopupList` | The rows of every popup: two columns, headings, search |
| `Gpu` | Works out the supported clocks |
| `NotificationCheck` | Reads and shows the notification settings of one app. Values the app cannot read are read with `app_process` |
| `KoreanApps` | The apps left out of the translation, and the hooks that stay off with them |
| `KoreanOverlay` | Runs through `app_process` and registers the translation overlays |
| `VolumeTile` | Quick settings tile for blocking Volume Up during playback |
| `google/*` | Setting names, link detection, and search and chart parsing shared by screens and hooks |
| `google/NameFinder` | Finds the obfuscated names the hooks need in another build of an app (see [compatibility](compatibility.md#obfuscated-names-on-other-firmware)). Build-time `--extend` replacement targets are in `app/src/codecLab/names/extra.tsv`; they are not read at runtime |

### Adding a feature

1. Add a row to `Features`. It decides the ROM, the settings file and the recommendation, and a feature in the settings file is also paused and resumed. One that isn't needs an entry in `StockSettings` for that.
2. Add the card to `FeatureMeta`, unless the feature goes on an existing one.
3. Add the command to `tools.sh` and to `RootActions`: `PLAIN` for a switch that answers on or off, `HOOKED` for one that waits for a hook, `PATTERNS` for anything else. Say in `google/HookTargets` which Vector targets it needs.
4. Add the switch in `ToolsPanel`: `plain` or `hooked` for a single one, or a `…Controls` class.
5. For the page inside the Settings app, add it to `SettingsRows`.

### Languages

- Text in `strings.xml` is English in `res/values` and Korean in `res/values-ko`. Everything but Korean falls back to English.
- Text written in the code is Korean inside `tr("…")`. Its English is a line in `app/src/main/resources/spectrum/en.tsv`: the Korean text, a tab, the English one. `%s` takes a value, and both sides need the same number of them. Tables such as `HookTargets` keep plain Korean, and the code that shows them calls `tr`.
- `tr` follows the locale of the process. In the app that is the language chosen for Spectrum, in a hook the one of the app it runs in.
- Long texts in popups are written in lines: `# ` starts a heading and `- ` a bullet. `Paragraphs` lays them out, and turns them into plain text for the page inside the Settings app.
- What the Korean text fixes put into OPPO apps is Korean only.
- `features.json` names the cards by their Korean title.

## Scripts

In `app/src/main/res/raw/`.

| File | Role |
|---|---|
| `device.sh` | Checks root and the SDK. Runs before the other scripts |
| `tools.sh` | Most reads and settings |
| `opd.sh` | Reads selected Android settings for user 0. Checks the expected value before a write or delete and verifies it afterwards |
| `control.sh` | Minimum GPU clock and IFPC |
| `audio.sh` | Low-latency audio policy |
| `overlay.sh` | Temporary bind mounts for the font and the LHDC list |
| `update.sh` | Installs a new version of Spectrum after checking that Vector's compiler mount is safe |
| `reboot.sh` | Soft reboot and its preparation script. If low-latency Wi-Fi (`debug.spectrum.wifi`) is on, requests it again once Android is back up |

## Hooks

`Firmware.china()` separates the Chinese ROM from the others. Options that do nothing elsewhere are marked `china` in `Features` and are taken off the pages there, and `FeatureMeta.wording` has the texts that differ. EX/global firmware keeps this CN-only policy; unresolved CN-only hooks are not EX stock failures.

The entry points are `BtCodecs` (Bluetooth) and `GoogleModuleEntry` (everything else). Nothing is hooked on anything other than Android 17. The targets are fixed in `META-INF/xposed/scope.list`.

### Vector targets

- Only `system` is in scope by default and is added without asking. Every other target is added only when the user accepts it while turning on a feature that needs it.
- The table in `google/HookTargets` says which command needs which target. If you hook another app or add a command to `RootActions`, update that table and, for an app, [`features.json`](compatibility.md#editing-the-lists).
- `RootControl` passes the required targets as `need`. Before changing anything, `require` in `tools.sh` compares them with Vector's list, and refuses with `missing …` and exit code 38 if one is not there. The app then asks, adds the targets with `scopeadd` if the user accepts, and runs the same command again. The page inside the Settings app asks through the `consent` that `SettingsProvider` returns.
- **Do not shorten `scope.list`.** With `staticScope=true`, Vector removes existing targets that are not in the list when the module is updated. The list is only the widest scope that can be added; it is not applied by itself when the module is turned on.

### system_server

| Class | Role |
|---|---|
| `RefreshHooks` | Applies the saved refresh rate per app to the display policy |
| `GameFrameHooks` | Experimental ColorX profiles. Another firmware needs every method they use, or gets none of them. `GameFrames` maps stable letters in `persist.spectrum.ofrc` to exact packages and graphics APIs. A–U have MEMC keys; V–X are regional variants without their own keys. Adds OFRC 1.5 (2048) only where no OFRC mode exists. The stock capability check still decides whether to load ColorX. No game is added to Vector. In `com.oplus.cosa`, which has settings for four games only, it adds an entry in the stock format for chosen games and selected extra apps; it hooks `loadGameConfig(String)` only when a single hookable method has that shape. The entry always asks for 60 to 120: the setting for 30 to 60 would hold the game at 30 real frames. For apps outside ColorX's list (`persist.spectrum.ofrc.app.<package>`), `tools.sh` makes a changed copy of the engine in `lib/arm64-v8a` beside the updated ColorX app in `/data/app`, and the `getColorxLayerPath` hook returns that folder for those apps only. OpenGL ES only. For the verified EX 17.0.35 product APK, the copy instead lives beside the installed Spectrum APK under `lib/spectrum-colorx/arm64-v8a`. The shell checks the original APK hash and that the running system hook reports the same Spectrum install path. On load, the hook checks the stock path, firmware fingerprint and complete library set before using the copy. The product APK is never written. With an unsupported stock engine, adding a new extra app is refused (exit 85), but removing saved extra apps is still allowed. |
| `BackgroundHooks` | Keeps chosen apps from being frozen or closed, including by Athena, which runs in the same process |
| `BackTapHooks` | Double tap on the back. Reads the accelerometer (400 Hz, in bundles of 0.1 s) while an action is chosen and the screen is on; `Knocks` finds two knocks in it. The stock sensor `qti.sensor.top_tap_detect` missed the second of two quick knocks. `tools.sh` sends `dev.opd.spectrum.BACK_TAP` after a change so that the choice is read again |
| `AssistantHooks` | "Hey Google" permissions, holding and double-pressing the power button. If Google has just heard the phrase, drops an OPPO wake word request that arrives within 2 seconds so that two windows do not open (`installOneAnswer`) |
| `ContextualSearchHooks` | Starts the Circle to Search service and allows calls to it |
| `PenHooks` | VSync offset for chosen apps, UAH boost during pen input |
| `BrowserHooks` | Changes the target of web links, web searches and store links. User 0 only |
| `FilePickerHooks` | Stops file requests from being forced into OPPO's My Files |
| `PowerHoldHooks` | Not on the Chinese ROM. Opens the power menu on the very long press of the power button (`StrategyShutdown`), which the global ROM leaves unused while a hold opens the assistant |
| `SplitGestureHooks` | In portrait on a tablet, passes the two-finger Split View gesture (mode 1 of `toggleFlexibleWindowMode`) on as the menu above an app (mode 5), which ColorOS allows there |
| `CutoutHooks` | Extends `OplusFullScreenDisplayManager`'s tablet landscape cutout removal (`needAdjustCutoutForTablet`, `needRemoveCutout`, and `adjustWindowParamsLw` `LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS`) to apps chosen in `persist.spectrum.cutout.<package>`, including preinstalled system apps such as Chrome and YouTube |
| `VolumeKeyHooks` | Intercepts `AudioService.adjustStreamVolume` for `STREAM_MUSIC` hardware key events (`FLAG_FROM_KEY`) to step media volume in 20/50/100/160 steps (`persist.spectrum.volume.steps`) or block Volume Up (`persist.spectrum.volume.block`) without an accessibility service |
| `WifiUnlockHooks` | Skips the lock screen while on a trusted Wi-Fi network. Also runs in SystemUI. `WifiUnlockPolicy` makes the decision |
| `GlobalHooks` | Hides the `cn.google.services` feature. OPPO apps still get the real answer. Turns off ColorOS's shared feature list (`OplusFeaturesCache`) so that apps ask the system |
| `UpdateHooks` | When a system update has been installed (`ota.other.vbmeta_digest` is filled in), pauses everything through `pause` in `SettingsProvider`. Remembers the value of an update it has finished with and does not pause for it again. Holds a restart requested by `com.oplus.ota` for up to 2 minutes until it is done. The kernel's timer runs once shutdown has started, so this happens earlier, in `PowerManagerService.reboot` |
| `RemovalHooks` | Holds the last step of uninstalling Spectrum (`DeletePackageHelper`) for up to 1 minute while `pause` in `SettingsProvider` returns everything to stock |
| `RestartHooks` | Holds a normal restart or power-off (`ShutdownThread.beginShutdownSequence`) for up to 8 seconds while `away` in `tools.sh` keeps the larger home screen in `/data/adb/spectrum-home/big` and puts the 6x4 one (`stock`) in place, because the stock launcher would convert the larger one for good and delete what has no room. After each start `back` puts the larger one back once the launcher has the layout hook, or refreshes the copy. The boot ID stored with a copy tells a restart from the user choosing 6x4. Also restores the Quick Share tile, which quick settings drop when Google switches it off without `GlobalHooks` |
| `AppGuardHooks` | Stops the HeyTap store from disabling Google apps |
| `RootHideHooks` | The global root hiding switch (`persist.spectrum.hideroot`) and exceptions per app (`persist.spectrum.hide.<package>`: `1` hidden, `0` visible, empty for the default rule in `RootTraces.shouldHideFrom`). By default, root tool packages (`AppsFilterBase`) and the USB debugging settings (`SettingsProvider`) are hidden from every app except system apps and system UIDs, root tools (`RootTraces.tool`), OPPO apps (by package prefix) and apps that request the Shizuku permission. An app can always see itself, and callers through `SharedUserApi` with one or several members are judged by all their members |
| `ThemeStoreHooks.installGuard` | Refuses updates of the theme store, OPPO search and AI search. Installs through root and adb are allowed |

### App processes

| Process | Class | Role |
|---|---|---|
| SystemUI | `SystemUiHooks`, `VisibleCircleBridge` | Gesture bar and corner gestures |
| SystemUI | `PowerMenuHooks` | Makes soft reboot the default when the power menu opens, and switches to a normal restart when the circle is tapped (`CircleTap`). Sliding, authentication and animations stay stock; only the final `GlobalActionsComponent.reboot` is replaced with `reboot` in `SettingsProvider`, and only when it comes from a power menu with soft reboot selected. Also lifts the block in `system_server` that keeps SystemUI from starting `SettingsProvider` |
| SystemUI | `StatusBarHooks` | Status bar clock and date, battery number, network speed, icons and the number of hidden notifications. Installed only if an option was set when SystemUI started. Later changes arrive with the `dev.opd.spectrum.BAR` broadcast (senders need `STATUS_BAR_SERVICE`). The order of the icons is read once, in the constructor of `StatusBarIconList` |
| SystemUI | `CapsuleHooks` | `OplusLiveAlertFilterByPlugin.filterEntry` decides which notifications get a capsule. The capsule's look is in ColorOS's plugin, which SystemUI loads more than once, so its class comes from the view that is in the bar |
| Launcher | `LauncherHooks`, `LauncherDexScanner` | Circle to Search, layouts, hold time and area, the dock, and keeping the top line and search button of every layout where the stock 6x4 has them. Finds renamed code by its DEX structure |
| Launcher | `DiscoverHooks` | Connects the left page to Google Discover (Chinese ROM only) |
| Battery `com.oplus.battery:ui` | `BatteryHooks` | Not on the Chinese ROM. Shows the AI battery assistant's summary card by answering for its feature, takes the tap off the card, because its analysis needs OPPO's server in China, and hides the switch for the whole assistant. The process that watches the battery is left alone, so its reports never start |
| Launcher | `LeftPageSettingsHooks` | Brings back the hidden left page list in the stock home screen settings and removes the switch AssistantScreen adds. Restarts the launcher after you leave that screen if the page changed hands |
| Google app | `GoogleAppSpoof`, `ScrollTranslateHooks`, `LensHooks` | Reports a Pixel inside the app only, scrolling translation, Lens links |
| Photos | `GlobalHooks.installPhotos`, `LensHooks.installPhotos` | The hidden Quick Share button on the share screen and the hidden Google Lens button on the photo screen |
| OPPO wake word app | `WakeWordHooks` | Opens the assistant on "헤이 구글" while the screen is off (`1`: registered and on; `0`: registered and off, opening neither Google nor Breeno; empty: stock). Covers registration, skipping Breeno's wait, correcting the number of recordings, a second-check sensitivity of 0.95, and ending recordings left after a call. The optional parts check their own target signatures and are skipped individually when they do not match. On .300 the old 17.0.146 recording-stop API is unsupported (`OVSHotwordRecord` is absent), so that part is skipped |
| Smart sidebar | `LensHooks.installSidebar` | The screen translation tool that opens Circle to Search. `ContextualSearchHooks` allows the call. On .300 the `GoogleLensTool(Context)` constructor is absent, so this hook is skipped |
| Netflix | `GoogleAppSpoof` | Reports the chosen device inside the app only |
| Widget page | `PanelWidgetHooks`, `LensHooks` | App widgets, suggestions, quick services, Lens button |
| OPPO search | `SearchHooks`, `PlaySearchHooks`, `RankHooks`, `CalendarSearchHooks`, `ResultTabHooks`, `LensHooks` | The search part of the Korean text fixes. Each entry point is checked before hooking, so an unmatched part is skipped alone |
| AI search | `AiSearchHooks` | Lifts the language limit and asks for answers in Korean |
| Bluetooth and others | `PhoneLinkHooks`, `PhoneLinkUiHooks`, `PhoneLinkPolicy` | Calls and texts from your phone. `PhoneLinkUiHooks` (Phone and Messages) is Chinese ROM only. See [Phone link](#phone-link) |
| My Devices, Bluetooth settings | `DevicePictureHooks` | Device pictures and icons. Targets come from bundled clues and are shape-checked; the device window, card menu and list icon parts are skipped individually when they do not match |
| Settings | `GlobalHooks.installSettings`, `installSettingsSearch` | The Google services entry and its search result |
| Settings | `SettingsMenuHooks` | Answers "global edition" to the checks that hide the app languages and installer menus, and only while they ask |
| Settings | `SettingsPageHooks` | The Spectrum card at the top of System & updates and the page behind it. Entries and states come from `SettingsProvider` (callable by the system UID only; `reboot` is also open to SystemUI), and the list is in `SettingsRows`. On non-CN builds, also syncs `pref_software_update` and `key_ota_update` visibility on resume because `OtaUpdateController.onResume` returns before hiding them |
| Theme store | `ThemeStoreHooks` | Overseas store, region, signature and trial checks |
| Breeno Memory | `MindSpaceHooks` | Send to Gemini |
| Help | `HelpHooks` | Screens and servers of the global edition |
| Bluetooth, Settings, Bluetooth settings | `BtCodecs`, `libspectrum_bt.so` | Registers SSC and L2HC and lists them in the developer options |

### Phone link

`PhoneLinkUiHooks` (the Phone and Messages screens) runs only on the Chinese ROM.

**Connection**

- HFP, PBAP and MAP Client are allowed only for the phones the user chose.
- PBAP syncs the call history only. Inserting contacts (`insertContacts`) is skipped because it would create duplicates.

**Texts**

- The stock `clearMessages` would also delete existing texts, so it is replaced to delete only rows of the remote subscription. Texts that failed to send are kept, because the phone does not have them.
- For a MAP request sent from the tablet (`folder == null`, `mBbodyLength`, which the parser fills in, is 0, and `seen == true`), only the extra save in `storeMessage` is skipped. This does not depend on looking up texts that are still being classified as one-time codes, or on the send result callback. The sent folder fetched from the phone and the delivery of send results stay as they are.
- Unlike ordinary apps, the stock Messages app can see subscriptions that no longer exist, so only the Bluetooth copies of those subscriptions are left out when it syncs.
- When the virtual SIM changes, the whole list is compared again. A sending line that no longer exists is replaced with the current phone only if there is no other SIM and exactly one phone is chosen.
- The virtual SIM for texts (slot -2) crashes SystemUI, so it is removed from SystemUI's SIM list. This stays on even if repeated crashes have stopped the other hooks.
- The Messages app sends texts through the Bluetooth MAP Client.

**Calls**

- The "Hey Google" recording blocks the call microphone, so it rests in `system_server` while the phone rings or a call is active, and starts again afterwards. The first recording after booting can be noisy, so it is closed and opened once after 3 seconds, before the OPPO wake word engine starts.
- The ringtone arrives before the call mode does, so the call sound is opened only after the recording has stopped.
- In Telecom, two things are blocked: the line picker that appears on redial because the call is mistaken for "iPhone call history", and the toast about a missing carrier while a source device is connected.
- In `com.android.incallui`, four "iPhone" texts are changed to "휴대전화" (mobile phone) during a call through the source device.

**Banners and list**

- When there is no real OPPO communication sharing, the banners in the Phone app and in both tabs of the Messages app are refreshed to suit each tab.
- In the conversation list, the transparency of the preview text color is lifted for emoji only.

### When something fails

- If hook code throws an exception, `HookEnv.hook` falls back to the original behavior. `HookEnv.hookBlocking` is used only where stopping the call is the purpose.
- If one feature fails to install, the others are still installed.
- If SystemUI crashes three times within 2 minutes, it is not hooked from the next start on (`CrashGuard`). Only crashes, native crashes, ANRs and failed starts in Android's exit records (`ApplicationExitInfo`) count; force stops, `kill -9` and soft reboots do not. Turning it back on from the overview or reinstalling Spectrum clears this. If the check itself fails, SystemUI is hooked as usual.
- The launcher is not covered by this guard, because without the layout hook the icons would be rearranged. `system_server` is not covered either, except on firmware that was not checked, where it is not hooked once it has restarted more than 3 times. The exit records cannot be read at that point of startup, a soft reboot cannot be told apart from a crash with certainty, and without the hooks the restart and update protection would be gone as well.
- Methods whose names change, as in the theme store, are hooked only if exactly one method matches.

## Settings and files

System properties survive a reboot. An empty value means off; only `bt.ssc` and `bt.l2hc` are on when empty (while Bluetooth is in Vector's scope).

| Property `persist.spectrum.` | Feature |
|---|---|
| `rr.<package>` | Refresh rate per app (1–4) |
| `keep.<package>`, `bg.push`, `bg.relax`, `bg.services` | Background |
| `hideroot`, `hide.<package>` | Root hiding. `hide.*` is saved only for apps that differ from the default rule (`1` hidden, `0` visible) |
| `pen.<package>`, `penboost` | Pen. `2` means Spectrum also changed the refresh rate, `0` that the app stays chosen while the switch is off |
| `google.cts`, `google.hold`, `google.delay`, `google.area` | Circle to Search |
| `google.cornerassist`, `google.hotword`, `google.powerkey`, `google.indicator` | Opening the assistant |
| `google.guard`, `google.global`, `google.homepage` | Lifting China limits |
| `google.wakeup` | The original value of the power button setting |
| `wakeword` | Screen-off "Hey Google" (`1` registered and on, `0` registered and off, empty not registered). Not in the settings file |
| `bt.ssc`, `bt.l2hc`, `bt.slots` | Codecs and their places |
| `bt.phone` | Address hashes of the phones allowed to link. Not in the settings file |
| `netflix` | Device to report |
| `widgets`, `grid` | Home screen |
| `theme.english`, `theme.region`, `theme.local`, `theme.trial`, `theme.update` | Theme store |
| `exmenu` | Global system settings: the hidden Settings menus |
| `filepicker`, `browser`, `market` | Default apps |
| `bar.*` | Status bar. The names and values are in `BarOptions`; empty or `0` is stock |
| `capsule.<package>`, `capsules` | Notification capsules (`1` every notification, `2` only those with progress), and whether any app is chosen |
| `cutout.<package>` | Hide landscape display cutout per app (`1`) |
| `earbuds` | Bluetooth device pictures and icons |
| `power.double`, `power.app` | Double press of the power button |
| `power.menu` | Soft reboot in the power menu |
| `power.hold` | Power menu by holding the power button (global ROM) |
| `battery.ai` | AI battery summary (global ROM) |
| `shelf`, `timeout` | What the left page and the screen timeout had before (global ROM). Not in the settings file |
| `split` | Split View gesture in portrait |
| `backtap` | Double tap on the back: `shot`, `media` or a package |
| `searchbox` | The hook part of the Korean text fixes |
| `entry` | Spectrum in Settings |
| `wifi.unlock` | Hashes of trusted Wi-Fi networks. Not in the settings file |

Only the left page is in `Settings.Secure` (`LeftPage`). The stock switch `disable_assistant_screen` turns it on and off, and `spectrum_left_page` (`google`, `stock`) says which one. The older property `leftpage` is read only if there is no new value. The format of the settings file has not changed.

The global launcher keeps the choice itself, in `Settings.Secure` `assistant_screen_type` (0 none, 1 Shelf, 2 Discover), and shows Shelf only while `assistant_screen_type_left_enable` is 1. There `shelfset` in `tools.sh` writes those two, the property `shelf` keeps the second one's old value, and no hook is installed.

The screen timeout is ColorOS's own `screen_off_timeout`: 86400000 is its value for "never", which its settings hide. The property `timeout` keeps the time from before.

| Place | Contents |
|---|---|
| The app's no-backup folder | The original low-latency audio policy, the state before settings were imported |
| `/data/adb/spectrum-overlays` | The font and LHDC list in use |
| `/data/format_unclear/.overlay` | Hard links to the files above. Every app can read where a mount came from in `mountinfo`, so they are mounted from this path instead of `/data/adb` |
| `/data/user_de/0/com.android.systemui/spectrum_guard` | State of the crash guard, written by that process |
| `/data/user_de/0/<app>/spectrum_names` | Names resolved by the app when its DEX fingerprint differs from the reference. The cache key includes the fingerprint and the CRC of the bundled clues. |
| `/data/adb/emulated-soft-reboot.d/spectrum.sh` | Preparation script for KernelSU's soft reboot |
| `android:spectrum.ko.<package>` | Overlays of the Korean text fixes |
| `/data/oplus/os/effecttouch/sys_touch_scene_config.xml` | List of pen apps. Only the part between the `SPECTRUM_PEN` marks is used |
| ColorOS setting `enable_launcher_tools_allapps_entry` | App search icon in the taskbar |

## Important constraints

- **Read-only partitions are never modified.** The font and LHDC list are bind-mounted after checking the hash of the original, and files mounted by other tools are left alone.
- **The identity of the whole device is never changed.** The device name is changed only inside the Google app and Netflix processes.
- **The owner of the Korean overlays has to be `android`.** Android deletes overlays created by the shell when it starts.
- **Crash records are cleared before a soft reboot.** Otherwise ColorOS's `boot_monitor` counts the restart as a crash, removes the Play Store update and, if it happens repeatedly, fully reboots the device.
- **Vector's `dex2oat` mount is removed first, too.** If it is left behind, the next app install uses up all memory and the kernel stops.
- **A saved value is not the same as a working feature.** The screens read the Vector log of the current process to tell the two apart.
