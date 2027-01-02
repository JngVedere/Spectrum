# Device and app compatibility

[← README](../README.md)

The mark beside the model name on the overview tells you whether Spectrum is known to work on your device. Tap it to see when it was checked and the versions of the apps Spectrum hooks into.

| Mark | Meaning |
|---|---|
| **Verified** | The developer or a contributor checked it on a real device |
| **Tested** | Three or more people reported that it works. Not checked directly |
| **Not tested** | Few reports, or not in the list. Some features may not work |

Once a day the app downloads the whole list from this repository and compares it on the device. No device information is sent. Without internet it uses the last list it has, or the one that came with the app.

## App compatibility of each feature

Features that hook into apps show a status after `Vector` beside their title. Tap it to see the installed version of each app and whether it was checked. Features that only hook the system, such as pen latency or root hiding, show the firmware there instead.

| Mark | Meaning |
|---|---|
| **OK (정상)** | Zygisk Next and Vector are on, and all listed apps are enabled, not suspended and have checked versions |
| **Needs checking (검사 필요)** | A module is off or missing, a listed app is missing, disabled, suspended or has an unchecked version, or the firmware of a system feature is not tested |

This checks the apps Spectrum hooks, not every app they can open. **Korean text fixes** also lists the apps whose texts are only translated, such as Game Assistant. Their versions are not checked, because a text that changed is simply left alone, and they need no Vector target. A missing app may affect only part of a feature. The mark never blocks a switch or guarantees that an action will work.

## Using firmware that was not checked

Static checks of the CN 17.0.2.300 and EX 17.0.1.200 APKs compare names, shapes and bundled files only. They are not a real-device test, a support claim or a success rate. On the 17.0.2.300 sidebar the `GoogleLensTool(Context)` constructor is absent, and the wake-word app lacks the old 17.0.146 recording-stop API (`OVSHotwordRecord`), so those optional hooks stay off. On an EX 17.0.1.200 tablet with stock Shelf 17.0.55, the home picker listed Spectrum and Calendar but Shelf's **+** picker did not. LinkedIn was present in Shelf and Shelf already had a widget binding grant. With the experimental EX option enabled on that tablet, Shelf listed both Spectrum widgets. Adding Quick controls bound `OpdWidget` to Shelf host 202109 and displayed its three controls. Removing it released the binding. The controls themselves and other providers were not tested. Two additional LinkedIn bindings were observed during the test, including one after disabling the option. The stock recommendation path can allocate a new ID for a card with no saved one and does not release the ID when it destroys only the view; the older IDs were left untouched. On that tablet the Spectrum Quick controls widget displayed at 2×2, 4×2, 2×1, 4×1 and 4×4. Each resize rebound the widget to a fresh Android AppWidget ID; the prior ID was released. Resizing could therefore lose settings stored by a provider under its old ID. That measured resize path also replaced each card while changing its size. Shelf's long-press menu offers these sizes and reloads the card catalog to apply them; on 2027-01-02 all five sizes worked there with the Quick controls widget, which had also stayed in Shelf across a soft reboot. Saved EX card sizes are read and applied when the panel loads: 2×1 and 4×1 remain limited to low widgets, and 4×1 is ignored when the picker conversion hook is unavailable. If a card's saved size differs from the provider default, the stock panel may still replace it once while updating its catalog, releasing the old AppWidget ID; delete and add behavior otherwise stays stock. On 2027-01-02 the frame interpolation list showed the added apps on that tablet and one could be chosen and removed; interpolation in a real game was not tested. AI language checks are separate and are not force-applied. EX/global firmware keeps the CN-only policy: Chinese-only options and the CN-only Phone/Messages integration are not expected there.

On Android 17, nothing is locked because of a different firmware version. Features you turned on stay on after an update.

> [!WARNING]
> The home screen or SystemUI may keep crashing, your home screen layout may change, or the device may keep rebooting. If your root is temporary, you may lose it. Make a backup first and turn on features one at a time.

- It does not work on anything other than Android 17.
- A feature that cannot find its place in an app is not applied. Spectrum cannot notice a place that kept its name but now behaves differently.
- If the device keeps rebooting, `system_server` is not hooked from the next start on. A soft reboot tries again.
- Features that need the very same system file stay locked when the file is different: SSC and L2HC codecs, refresh rate per app, the system font and the LHDC v3 list. For refresh rates you can still set an earlier choice back to **Auto (자동)**.
- The lists are only used for display. Editing them does not lock or unlock anything.

## Reporting

Tap the mark on the overview and choose **Report on GitHub (GitHub에 제보하기)**. A GitHub issue opens with these filled in:

- model, firmware, Android and Spectrum version
- KernelSU, Zygisk Next and Vector versions
- the features that are on, and for settings per app only how many apps have one
- how many hooked apps have a checked version, and the versions of the others
- the errors Spectrum logged since the last start, and the hooks that are ready

It leaves out accounts, Wi-Fi names, device addresses and the names of apps you picked. Without root access only the device and app versions are filled in. Read it through, answer the questions at the top in English or Korean, then post it.

## Editing the lists

Edit the files and send a [pull request to `dev_0.x`](building.md#branches-and-pull-requests). `devices.json` and `apps.json` take effect once they are merged into `main`, without an app update. `features.json` ships with app updates.

### [`devices.json`](../app/src/main/assets/devices.json)

One line per model (`ro.product.model`) and firmware (`ro.build.display.id`). `status` is `verified`, `tested` or `untested`, and `reports` is the number of reports.

### [`features.json`](../app/src/main/assets/features.json)

The package names of the apps each feature hooks into. A feature that only hooks the system has no line. The name has to match the title of its card. If you add or remove a hooked app in `HookTargets`, change it here too. The two must always match.

### [`apps.json`](../app/src/main/assets/apps.json)

One line per build of each hooked app. The version checked most recently comes first, and builds of other ROMs than the Chinese one come last.

| Field | Meaning |
|---|---|
| `code`, `name` | Version code and name. `code` is what gets compared |
| `print` | The fingerprint of the DEX code in the APK (`AppBuild.print`), required for `pinned` builds on both CN and global ROMs. Builds with the same version code can still map obfuscated names differently |
| `status`, `date` | Whether it was checked, and when |
| `hook` | How the place to hook is found |
| `classes` | The classes that hook this app |
| `pinned` | Obfuscated names of the Chinese build that the hooks use, when `hook` is `pinned`. Only shown as a mark; the hooks do not read this list |

Values of `hook`:

- `name`: class names that rarely change when the app is updated
- `scan`: found by the structure of the code instead of by name
- `pinned`: obfuscated names. For apps with bundled clues, Spectrum checks the installed APK's DEX fingerprint on every firmware, including the verified CN build.

### Obfuscated names on other firmware

An app update can rename classes and methods even when the firmware and version code stay the same. If the DEX fingerprint matches the reference in [`assets/names.txt`](../app/src/codecLab/assets/names.txt), Spectrum uses the original names. Otherwise `NameFinder` compares hashes of the surrounding methods and uses a name only when several clues agree. Unresolved features stay stock. The app caches the result until its code or the clues change.

The Vector log shows the result (`com.android.launcher build 0123456789abcdef: 57 names found in 900 ms, missing: ...`). To add a name, write it in [`names.txt`](../app/src/codecLab/names/names.txt) and run [`names.py`](../app/src/codecLab/names/names.py) with the APKs of the verified firmware. `--find` shows what it finds in another APK. An app without clues keeps those features on the Chinese ROM only. Bundled clues now cover the widget panel, Phone, Messages, OPPO search, Photos and device pictures, but some hooks still run only on the Chinese ROM, such as `PhoneLinkUiHooks` and the widget panel hooks.

[`extra.tsv`](../app/src/codecLab/names/extra.tsv) holds verified replacement targets. Generate the base file from the verified firmware APKs first, then apply them to a separate output file with `python -I names.py --extend BASE KEYS.tsv OUT.txt package=apk ...`. `extra.tsv` is an authoring input only, not hardcoded at runtime; the app reads the generated `assets/names.txt`. Independent clue groups are separated with `|`; each group votes independently, and a name is rejected if groups conflict.

If you fixed a hook for a new app version, keep the old line and add one for the new version above it. If the old version is no longer supported, change its `status` to `untested`.
