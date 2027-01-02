# Usage

> On the global ROM, options that are only for the China edition are missing: the whole Globalization and Default apps tabs, “Opening the assistant”, Netflix HDR, the theme store and “Swipe to clear notifications”. A few texts differ.

[← README](../README.md)

- Pick a tab in the navigation bar. Long-press an icon to see its name.
- On wide windows, drag the three dots at the top of the navigation bar to the left or right edge (the screen previews the other side past the middle); tapping them moves it too. Inside OpdCTS they also move it up and down.
- Tap the **i** beside a title for details. Yellow text is something to watch out for.
- On the tabs, features marked **Zygisk Next** and **Vector** beside their title need both modules turned on. If one is missing or off, Spectrum tells you once when you open the app.
- Features that hook into apps also show **OK (정상)** or **Needs checking (검사 필요)**. Tap it to see the apps and their versions. [Compatibility](compatibility.md#app-compatibility-of-each-feature) explains the marks.
- When you come back to Spectrum from another app, it reads the open tab again.
- Press **Back** twice within two seconds to close Spectrum.
- Most switches are saved as soon as you tap them. Features that need a restart are listed in [Setup](setup.md#when-do-i-have-to-restart).
- If an app the feature needs is not in Vector's scope yet, Spectrum first asks which apps to add. **Accept (수락)** adds them and turns the feature on; **Cancel (취소)** changes nothing. It does not ask if they are all in scope. Netflix HDR, widget page integration on the China ROM (unless Korean text fixes still need it) and device pictures remove their app from scope when turned off. On the global ROM, turning off app widgets leaves Shelf's scope and widget binding permission alone.
- **Soft reboot (소프트 재부팅)** is always at the bottom of the menu. While an option you changed is waiting for a soft reboot, the button gets a warning outline and its name and tooltip say **Needs a soft reboot (소프트 재부팅 필요)**; tapping it then adds a line above the question saying some changed options need a soft reboot.
- Most switches can also be changed under **Spectrum** at the top of ColorOS **Settings → System & updates (시스템 및 업데이트)**, if [Spectrum in Settings](#spectrum-in-settings-설정-앱에-spectrum-표시) is on. Features that need their own screen, such as app lists, open the Spectrum app.

[Overview](#overview-개요) · [Globalization](#globalization-글로벌화) · [Google](#google) · [Apps](#apps-앱별-설정) · [Default apps](#default-apps-기본-앱) · [Home screen](#home-screen-홈-화면) · [Display](#display-화면-및-테마) · [Status bar](#status-bar-상태-표시줄) · [Audio](#audio-오디오) · [Input](#input-버튼-및-입력) · [Performance](#performance-성능) · [System](#system-시스템) · [Settings](#settings-설정)

## Overview (개요)

Shows the device, build, root and module state together with the switches you use most. If you denied root access, the button beside the root state opens KernelSU, or its GitHub page if it is not installed.

- **Update available (업데이트가 있습니다)**: shows when GitHub has a newer release. Spectrum looks each time you open it or come back to it, and shows nothing without internet. **Update (업데이트)** opens the release notes, where you can install it. **Ignore (무시)** hides it until the version after that.
- **Verified · Tested · Not tested**: whether this device and firmware were ever checked. Tap it to see apps with a different version and to send a report. [Compatibility](compatibility.md) explains the marks.
- **Active (활성) · Off (꺼짐) · Unknown (미확인)**: counts every Spectrum feature, not only the cards below, which show just the common ones. Per-app settings count once per kind. Tap a number to list its features by menu, outlined in the color of the number, and tap a feature to go to its setting.
- **Pause all (모두 일시 정지)**: returns everything to stock and remembers what you had changed. **Resume (다시 켜기)** brings it back. Anything you changed by hand in between is left alone. If you turned on something new while paused, tap once more to pause it as well. While paused, the number of paused features is shown beside **Off (꺼짐)**.
- **Automatic pause for system updates**: when an update has been installed, everything is paused without asking, whether you installed it yourself or it happened overnight. See [Updating](upgrading.md#before-a-system-update).
- **Turn off all (모두 끄기)**: returns everything to stock without remembering it. It also forgets what a pause had remembered.
- **Recommended options (추천 옵션)**: shows while root is granted, nothing is paused and one of the 26 recommended options is not in use. You see the list first and can untick any of them; what was on already stays on. **Hide (숨기기)** removes it from the overview, and the Settings tab still has it. Options that need a choice or a registration first are not among them.

[OpdCTS](#opdcts) changes Android settings directly. It has its own restore list and is separate from the overview counts, pauses, and **Turn off all**.

Both buttons cover Spectrum features even when the overview does not show them: Bluetooth codecs, LHDC v3, Wi-Fi, font, GPU, and refresh rate, background, pen and low-latency audio per app. You see the list first, and whatever you untick stays as it is. Soft reboot to apply all of it.

- **Tablet home screen layout** puts the home screen back to 6x4 and turns off. Turning it on again brings back the size and the icon positions.
- **Block system updates** is turned off too, so the system may update. Untick it to keep updates blocked.
- Registered Wi-Fi networks and phones, the LHDC list, the font file and your voice are kept even after **Turn off all**, so you can turn them on again with their switches.
- The Vector module and the apps you installed are not touched.

**Search all options (모든 옵션 검색)**, above the cards, finds an option on any tab by its name and opens it there. The tab's name works too.

The Widevine level is what the device reports. It does not guarantee the playback quality in streaming apps.

## Globalization (글로벌화)

### Korean text fixes (한국어 보완)

Shows 10,747 Chinese and English texts left in ColorOS and OPPO apps, including Game Assistant, in Korean. They only appear when the device language is Korean. English app names are left alone, and most text that comes from the internet or sits inside pictures does not change.

Turning it on also changes the following.

| Where | What changes |
|---|---|
| OPPO search | Chinese suggestions are off, and Google and Naver are added as search engines |
| App results | Google Play instead of the App Market. App results and game charts use the Play web page if the store app cannot open the listing |
| Popular searches | Google Trends, a Naver tab (Signal's live ranking), Play game charts, trending on YouTube |
| Calendar search | If Google Calendar is installed, finds events within a year and opens them there |
| Result tabs | Turn Google, rednote, Baidu and bilibili on or off one by one, under **Search results (검색 결과)** in the search settings |
| AI search | Can be turned on in Korean, and is asked to answer in Korean |
| Scan button | With the Google app enabled and able to open Lens, OPPO search and the widget page can show Lens even without OPPO's scanner. Otherwise the original scan behavior stays in place |
| Widget page | Korean card and tab names, no Chinese service cards in the list or suggestions, no Breeno button, the profile button opens the panel settings, and your most used apps are at the top |
| Help & feedback | The global edition. Questions and answers are in English |

Good to know:

- App results and popular searches are read from public web pages. Your search text is sent to Google when you look for apps, and if a page changes its structure, results may be empty or the tab may disappear.
- According to its own notice, AI search sends some app data and text found in photos to OPPO's cloud. If you agreed to the terms before and never turned AI search off, it may come on right away. Turn it off in the search settings if you do not want it.
- Feedback sent from the help app goes to OPPO's global servers.
- While this is on, the OPPO search and AI search apps are not updated.
- **App selection (앱 선택)**, left of the switch, picks which apps are translated. Taking out OPPO search or the widget page also turns off what the table lists for it; AI search and Help & feedback go with OPPO search.
- Turning it on or off restarts the home screen.

> [!WARNING]
> This turns off by itself when a system update has been installed. If you update from a computer or recovery, turn it off first. See [Updating and uninstalling](upgrading.md).

### Lifting China limits (내수용 제한 해제)

- **Protect Google apps (Google 앱 보호)**: stops the store from disabling or hiding core Google apps.
- **Tell apps this is a global device (앱에 글로벌판으로 알리기)**: hides the mark for Chinese Google devices from all apps except OPPO's. The model and build information stay the same. It also adds Breeno Memory to Vector's scope for [Send to Gemini](#send-to-gemini-from-breeno-memory). With it on, you also get [Quick Share](#quick-share), the **Google Lens** button in the Photos app and **screen translation (화면 번역)** in the smart sidebar. Both Lens and screen translation need an enabled Google app that can open Lens. Screen translation also needs Circle to Search turned on. It is under **All (전체)** > **More (더 보기)** in the sidebar and opens Circle to Search; tap the translate button there.
- **Google services on the first Settings page (설정 첫 화면에 Google 서비스 표시)**: appears on the first page of Settings as soon as you turn it on.

If a feature says "Not working yet (아직 동작하지 않음)", turn it off and on again. This adds the missing app to Vector's scope.

### Global system settings (글로벌 시스템 설정)

Shows menus that are in ColorOS but hidden in the China edition.

- **App languages (앱 언어)**: choose a language for each app, in **System & updates (시스템 및 업데이트)** or in App info. Only apps that support this are listed.
- **Installed from**: under **Other info (기타 정보)** at the bottom of App info, the store an app came from. Tap it to open the app there. Apps without a record, such as those installed with adb, do not have it.
- **Hide silent notifications from status bar (상태 표시줄에서 무음 알림 숨기기)**: in **Notifications & Quick Settings > More settings (알림 및 빠른 설정 > 기타 설정)**. The China edition keeps this on. Switch it off and silent notifications get an icon in the status bar too, such as chats of KakaoTalk, which come as a silent group.
- **Bubbles (풍선)**: also in **More settings**. Chats float over the screen as a small circle, for apps that support Android's bubbles.
- **Snooze notifications (알림 다시 알림)**: switch it on in **More settings**, then touch and hold a notification and choose when to get it again. The item is missing for notifications you cannot dismiss and for the header of a group. If you don't see it at all, soft reboot once.

Turning it off only hides the menus again. The languages and notification settings you chose stay.

If you used this option before the notification settings were added, turn it on once more: it may need more apps in Vector's scope.

### Quick Share

Turn on **Tell apps this is a global device** and soft reboot, and Google Play services enables Quick Share by itself. OPPO Share stays available.

- **Sending**: choose **Quick Share** in the share sheet. The share screen of the Photos app has its own button for it.
- **Receiving**: open Quick Share under Google services in Settings and choose who can share with you. By default you may be visible to no one.
- **Tile**: add Quick Share while editing the quick settings.

### Send to Gemini from Breeno Memory

The share sheet of a memory shows **Send to Gemini (Gemini로 보내기)** only while the global device option is on and Gemini can receive shares. It fills in the text and the first picture in Gemini; you send it yourself. It has no switch of its own: turning on **Tell apps this is a global device** also adds Breeno Memory to Vector's scope.

## Google

### Circle to Search

Circle to Search and screen-on “Hey Google” need the Google app installed and enabled. If you remove it later, you can still turn the switches off.

Long-press the gesture bar to search the screen. Three sliders adjust it, and changes apply at once.

- **Hold time (길게 누르는 시간)**: 150–1000 ms, 800 ms by default
- **Delay before searching (검색 실행 지연)**: 0–500 ms
- **Larger touch area (터치 영역 넓히기)**: 0–16 dp above the bar and five times that to its sides. A large area may overlap buttons at the bottom of apps or the keyboard.

### Opening the assistant (어시스턴트 호출)

- **Bottom corner swipe (하단 모서리 스와이프)**: swipe inwards from a bottom corner of the screen.
- **Hey Google**: keeps the permissions the Google app needs. This is for when the screen is on, and Voice Match has to be set up in the Google app first.
- **Screen-off "Hey Google" and its registration (화면 꺼짐 “Hey Google” 호출 · 등록)**: opens the assistant when you say "헤이 구글" even with the screen off.
  - Tap **화면 꺼짐 “Hey Google” 등록** first and say "헤이 구글" four times as instructed. When it is done, the button changes to **Set up your voice again (목소리 다시 등록)** and the switch turns on.
  - From then on, the **화면 꺼짐 “Hey Google” 호출** switch turns it on and off at once without deleting your voice.
  - Registering again replaces the old voice. If you stop after registration has started, the old voice may be deleted as well.
  - To remove it completely, tap **Clear registered voice (등록한 목소리 지우기)** and confirm.
  - Either **Power button assistant** or **Bottom corner swipe** has to be on.
- **Power button assistant (전원 버튼 어시스턴트)**: holding the power button opens the default assistant instead of Breeno.
- **Gemini from the page indicator (페이지 표시기로 Gemini 열기)**: tapping "Ask anything" at the bottom of the home screen opens Gemini instead of Breeno.
  - Breeno and its button in the home screen's page indicator settings have to stay on. With Breeno disabled, ColorOS turns the button into its search, which this switch leaves alone.

Without a default assistant, for example after removing the Google app, holding the power button opens Breeno again. So does the page indicator when the Google app is missing too.
  - With neither **Power button assistant** nor **Bottom corner swipe** on, it opens the Gemini app instead of the overlay.

### Google · Gemini

Opens the screens for the assistant, Gemini, Lens, autofill, passwords and backup directly. It does not change any values. Shortcuts without an available destination are disabled. Reopen the tab after installing or enabling an app.

## Apps (앱별 설정)

Four settings for each app. The **root hiding (루팅 숨기기)** column only shows while root hiding is on in the **System** tab. You can search, or show **Changed apps only (설정한 앱만)**.

| Setting | What it does |
|---|---|
| Refresh rate (주사율) | Asks for Auto, 60, 90, 120 or 144 Hz, as far as the device supports it |
| Low latency (저지연) | Lets the app request the low-latency AAudio and ULL paths |
| Keep alive (백그라운드) | Stops ColorOS from freezing or closing the app by itself |
| Root hiding (루팅 숨기기) | Hides or shows root tools and USB debugging for this app, against the default rule |

- **Refresh rate**: keeping it after a reboot needs Vector. The requested rate and a game's real frame rate can differ.
- **Low latency**: sound cuts out briefly on every change. Some paths (MMAP) only follow after a reboot. Apps with a policy of their own from the manufacturer cannot be changed.
- **Background**: swiping the card away in recent apps still closes the app. The kernel may still close it when memory runs out.
- **Root hiding**: starts with the default rule. You get a warning before hiding root from the home screen, system apps, OPPO apps, root tools or Shizuku apps. System UIDs (`uid < 10000`) and apps that share a UID show **N/A (불가)**.

> [!WARNING]
> Do not uninstall Spectrum or clear its data while low latency is on. The backup needed to restore the original policy would be lost.

## Default apps (기본 앱)

Everything on this tab is off by default.

| Feature | What it does | What stays the same |
|---|---|---|
| Android file picker (Android 파일 선택기) | Opens Android's own picker instead of OPPO's My Files when an app asks for a file or folder | |
| Open web links in the default browser (웹 링크를 기본 브라우저로 열기) | Web links and searches for selected text that were forced into the OPPO browser open in your default browser, with its own search engine | The OPPO browser's own screens and text searches the default browser cannot handle |
| Open app links in Google Play (앱 링크를 Google Play로 열기) | Links to app pages and searches open in Google Play | Links meant for one specific app, the APK installer |

## Home screen (홈 화면)

### Left page of the home screen (홈 화면 왼쪽 페이지)

| Choice | What it does |
|---|---|
| Widget page (위젯 모아서 보기) | The stock ColorOS page |
| Google Discover (experimental) | The Google app's feed. The Google app has to be installed and enabled |
| None (사용 안 함) | Removes the left page |

This is the same setting as **Left panel (홈 화면 왼쪽 패널)** in ColorOS's **home screen settings (홈 화면 설정)**, so a change in one place shows in the other. Turning the page on or off applies at once. Switching between the widget page and Google Discover restarts the home screen; if you switch in the home screen settings, it restarts when you leave that screen.

Choosing another page does not delete the widgets you added to the widget page.

On the global ROM the widget page is called **Shelf**. ColorOS's settings there only offer Google Discover or no page; Spectrum adds Shelf. A choice applies at once, without Vector.

### Global search app (전역 검색 앱)

Changes Android's global search provider (`Settings.Secure.search_global_search_activity`) so ColorOS's home-screen swipe-down search gesture opens the search app you choose, without a hook or reboot.

- **Choose search app (검색 앱 선택)**: lists installed apps that declare Android's `android.search.action.GLOBAL_SEARCH` activity (such as Pixel Search, Google, OPPO Global Search, and ColorOS Search). Applies immediately via root.
- **Open search (검색 열어보기)**: launches the active global search provider directly to verify it.
- **Restoring**: choose **System default (시스템 기본)** to clear the override and return to ColorOS's built-in selection.

### App widgets in the widget page (위젯 모아보기에 앱 위젯)

**Global ROM (experimental):** Select **Shelf** as the left page, then turn on **Home screen → App widgets in Shelf (Shelf에 앱 위젯)**. This is not a recommended preset. After Shelf restarts, open its **+** list. Spectrum adds eligible widgets for apps not already represented there. It does not change the home screen picker or add suggestions. Hold a widget you added to change its size (2×2, 4×2, 4×4; low ones also 2×1 and 4×1). The same widget added twice changes together. Changing the size makes the widget again, so settings kept inside that widget can be lost. ColorOS's own cards cannot be resized. Shelf needs its own widget binding permission. Before switching off, remove any widgets you added through this option; they may not load without it.

**China ROM:**

- **Adding**: pick one from the panel's **+** list. They also appear in the home screen's widget list.
- **Size**: long-press an added widget and choose 2×1, 4×1, 2×2, 4×2 or 4×4. Stock OPPO cards only offer the sizes OPPO made. Suggested widgets change at once, too.
- **Suggestions**: with **Suggested services (권장 서비스)** on in the panel settings, it shows widgets of the three apps you used most in the last 7 days.
- **App info**: a long press opens Android's app info screen instead of the Chinese **widget details (위젯 세부 정보)**.
- **Hidden**: cards of disabled apps are left out of the list and suggestions. Translated cards and hiding Chinese service cards belong to [Korean text fixes](#korean-text-fixes-한국어-보완).

Widgets that need a setup screen when added are not listed. Newly installed apps appear once the panel has restarted.

### Tablet home screen layout (태블릿 홈 화면 레이아웃)

Turn it on, long-press the home screen and choose a size under **Layout (레이아웃)**: `6x4`, `6x5`, `7x5`, `8x4`, `8x5`, `8x6` or `10x6`. `8x6` and `10x6` use smaller icons so that names still fit.

> [!WARNING]
> Changing the size moves your icons, and choosing 6x4 there does not restore the old arrangement.

Larger layouts need Spectrum's hook, so Spectrum keeps two home screens: the 6x4 one from before you turned this on, and your larger one.

- **Turning this off** brings back the 6x4 one. Turning it on again brings back the larger one.
- **A normal restart or turning the device off** puts the 6x4 one in place first, which holds the restart for up to 8 seconds. Once you have root again and soft rebooted, your larger one comes back by itself within a minute after unlocking. What you changed on the 6x4 one meanwhile is kept for the next time.
- **Without notice**, as with a forced power-off or `adb reboot`, ColorOS rearranges the icons for 6x4 until then. What comes back is the larger home screen as it was after the last soft reboot.
- If you upgraded from a version without this, there is no 6x4 copy yet, so ColorOS rearranges the icons the first time. The larger one still comes back.

The Google Quick Share tile that ColorOS drops from quick settings after a normal restart comes back in the same way while [the global edition](#globalization-글로벌화) is on.

### App search icon in the taskbar (작업 표시줄 앱 검색 아이콘)

Shows or hides the icon at the far left of the taskbar. ColorOS forces it on while Circle to Search is on; Spectrum keeps the state you chose.

## Display (화면 및 테마)

The refresh rate per app is under [Apps](#apps-앱별-설정).

### Hide display cutout (디스플레이 컷아웃 숨기기)

Extends ColorOS's tablet landscape camera cutout removal to apps ColorOS skips by default, such as preinstalled system apps like Chrome and YouTube. Runs in `system_server` only without adding individual apps to Vector. Requires one soft reboot after installing Spectrum; afterwards, choosing or clearing apps applies when you rotate or reopen the app. Split-screen and floating windows keep ColorOS's normal layout.

### System font (시스템 글꼴)

Temporarily replaces the default font (Roboto) with a file you choose. You see a preview first.

- One TTF or OTF file up to 24 MB. It has to contain Latin letters and digits.
- Korean glyphs are in a separate font file, so Korean text may look the same as before. Apps with their own font do not change either.
- To switch to another font you do not have to turn it off first. Just pick the new file.
- Turning it on or off shows after a soft reboot. The chosen file is kept when you turn it off.
- A full reboot turns it off. Turn it on again with the switch.

### Screen timeout (화면 자동 꺼짐)

Only on the global ROM. Keeps the screen on until you press the power button. ColorOS knows this value but hides it in its settings. Turning it off brings back the time you used before. The battery drains faster, and a picture shown for a long time may leave a trace.

### Netflix HDR

Changes the device name to one with HDR support, inside Netflix only. Widevine and other apps are not changed.

1. Choose a device under **Choose device (기기 선택)**. On this pad, HDR was confirmed with OnePlus 12.
2. Turn on the switch.
3. Tap **Clear Netflix's data (Netflix 데이터 지우기)**, confirm with **Clear (지우기)**, then open Netflix and sign in again.

Netflix's servers decide whether you get HDR. Clearing the data also deletes downloads, and changing the device name may be against the terms of use.

### Theme store (테마 스토어)

| Switch | What it does |
|---|---|
| Use the overseas store (해외 스토어로 바꾸기) | Opens the global store (Korea region) with menus and content in English. Its content is made for phones, so there are no tablet themes. Turning it off returns to the Chinese store |
| Lift the China region limit (중국 지역 제한 풀기) | Shows the list to accounts from outside China. The server's own region check does not change |
| Allow unsigned themes (서명 없는 테마 적용 허용) | Applies `.theme` files you made yourself. Only use files you trust |
| Keep 5-minute trials (5분 체험 만료 막기) | Items on trial are not removed by themselves. Using this on paid items may be against the store's terms |
| Block theme store updates (테마 스토어 업데이트 막기) | Keeps a store update from undoing the features above |

All are off by default, and changing one closes the theme store.

## Status bar (상태 표시줄)

Everything here is stock until you change it. The first change needs a soft reboot; after that, changes show at once. Only the order of the icons needs a soft reboot every time.

### Clock and battery number (시계, 배터리 숫자)

Changes their size, weight and side. **Show the date (날짜 표시)** puts the date to the right of the clock, in the form the notification shade uses and one weight lighter than the clock, but never below regular. It hides while a capsule or icons leave no room for it. **Always show seconds (초 항상 표시)** keeps the seconds on, also in the clock of the notification shade; the ones ColorOS shows after a long press on the clock go off after 5 minutes. The clock can go to the left or the right, not to the middle, where the capsules and the split screen button are. The size, weight and side do not change the clock and battery number in the notification shade.

### Network speed (네트워크 속도)

Shows the speed on one line, as KB/s and MB/s with or without decimals, or as Kbps and Mbps. The live network speed has to be on in the ColorOS settings.

### Status bar icons (상태 표시줄 아이콘)

| Setting | What it does |
|---|---|
| Show Bluetooth battery as a number (Bluetooth 배터리를 숫자로 표시) | Replaces the small bar with a percentage, for devices that report their battery |
| Show the number of hidden notifications (가려진 알림 개수 표시) | Shows `+3` instead of the dot when not all notification icons fit |
| Space (간격) | Puts more space between the icons |
| Order (순서) | Moves the chosen icon to the far left. To move several, choose the leftmost one last |
| Icons to hide (숨길 아이콘) | Hides icons until you pull down the shade. The marks for microphone, camera and location use cannot be hidden |

### App notification pop-ups (앱 알림 팝업)

ColorOS has a pop-up switch for each app, and it is often off for newly installed apps, even when the app asks for pop-ups. Their notifications then only reach the shade. **Choose apps (앱 선택)** switches it for many apps at once.

Only the notifications an app sends as important pop up. This is a setting of ColorOS, so it stays when you turn everything off in Spectrum or uninstall it, and it is not in the settings backup.

### Swipe to clear notifications (알림 밀어서 지우기)

In the China edition one direction clears a notification and the other shows buttons for its settings and for deleting it. **Clear with a swipe either way (어느 쪽으로 밀어도 지우기)** clears it in both directions, like the global edition, and the buttons no longer show.

### Notification capsules (알림 캡슐)

Shows the notifications of the apps you choose as a capsule (Fluid Cloud) in the middle of the status bar, also for apps ColorOS does not support. Choose for each app whether every notification gets one or only those with progress, like downloads. **Time (표시 시간)** takes the capsule away after 5, 10 or 30 seconds without a change; the notification stays in the shade, and its next change brings the capsule back. Capsules ColorOS shows by itself have no time limit.

The text shows in the status bar, so do not choose apps others should not see. Silent notifications only get one while they have progress, and those you turned off in ColorOS never do.

### Capsule look and media (캡슐 모양과 미디어)

Changes the corners, border and width of every capsule, including the ones ColorOS shows itself. **Keep the media capsule while paused (일시정지해도 미디어 캡슐 유지)** stops it from leaving 5 seconds after a pause.

## Audio (오디오)

### Low-latency audio per app (앱별 저지연 오디오)

Applies to the apps you chose on the [Apps](#apps-앱별-설정) tab. Turning the switch off restores the original policy and keeps your choice of apps. When you turn it on again, apps with a policy of their own from the manufacturer are skipped and tried again next time.

### Media volume keys (미디어 볼륨 키)

Splits the media volume range into 20, 50, 100 or 160 steps whenever volume keys control media (including with the screen off while playing), or blocks the volume up key. Uses a `system_server` hook through Vector, so no accessibility permission is needed. The first time needs a soft reboot; changing the step count or block switch applies right away. You can add the **Block volume up (볼륨 올림 차단)** tile while editing the quick settings.

### SSC · L2HC

Turns on codecs the system does not have and decides which place they take in the Bluetooth codec list.

| Codec | For | Supports |
|---|---|---|
| SSC | Galaxy Buds | 48 kHz, UHQ 96 kHz |
| L2HC | Huawei earphones | 48 kHz |

Both switches only work while Bluetooth is in Vector's scope. On a new install they are off, and Spectrum asks whether to add it when you first turn one on. After a change, tap **Restart Bluetooth (Bluetooth 다시 켜기)**. Earphones, keyboard and pen disconnect briefly. **Developer options (개발자 옵션)** opens their Bluetooth page.

**SSC place (SSC 위치)** and **L2HC place (L2HC 위치)** show the stock codec in each place from 0 to 19, whether it is offloaded, and the defaults (15 for SSC, 14 for L2HC). Only the empty places 8–15 can be chosen. The system decides about offloading by the place number, so a codec put in the place of an offloaded one makes no sound. Choosing a place the other codec uses swaps the two.

> [!NOTE]
> If you set L2HC to 96 kHz in the developer options, there is no sound. Set it back to 48 kHz.

### LHDC v3 allowlist (LHDC v3 허용 목록)

LHDC is a high-quality Bluetooth codec. Adds earphones that support LHDC v3 but connect with another codec, from the paired devices or by address. The list of paired devices shows only earphones and headphones at first; tap **Show other devices (다른 기기 보기)** below it for the rest. Devices are told apart by the first three bytes of the address, so an entry applies to every device that starts with the same bytes. Turn Bluetooth off and on after a change. The list is kept when you turn the switch off. A full reboot turns it off, so turn it on again with the switch.

### Bluetooth device pictures and icons (블루투스 기기 이미지 및 아이콘)

OPPO shows earphones of other brands as headphones. With this on, you can choose for each device.

- **Device picture**: long-press the card in My Devices, or change it in the Bluetooth device settings.
- **Device icon**: used in the Bluetooth list and in the widget's device list. Change it in the Bluetooth device settings.

## Input (버튼 및 입력)

### Power button (전원 버튼)

- **Double press the power button (전원 버튼 두 번 누르기)**: opens the app you chose. While it is available, a single press turns the screen off 0.2 seconds later. If you remove or disable the app, the stock action returns without losing your selection.
- **Soft reboot in the power menu (전원 메뉴에서 소프트 재부팅)**: the screen you get by holding the power button opens with **Soft reboot (소프트 재부팅)** selected, so you can slide right away. Off by default; the first time you turn it on, it needs a soft reboot.
  - Tap the circle in the middle to switch to a normal **Restart (재시작)**, and tap again to switch back. The menu always opens with **Soft reboot**.
  - If the soft reboot fails, the menu closes and tells you. It never falls back to a full restart, so that temporary root is not lost.
  - Soft reboot does not work until you have unlocked the device once after booting.

### Hold for the power menu (길게 눌러 전원 메뉴 열기)

Only on the global ROM, where holding the power button opens the assistant and nothing more. Turn this on and holding on for 2.5 seconds opens the menu to restart or power off as well. Power + volume up keeps working. The first time you turn it on, it needs a soft reboot.

### Split View gesture in portrait (세로 화면 분할 보기 제스처)

ColorOS allows the two-finger gesture for Split View in landscape only. Turn this on to use it while you hold the tablet upright as well: swipe down with two fingers from the top center of the screen, then open another app. The first app goes to the top and the second to the bottom. It does nothing on the home screen, in recent apps, or while the screen is already split. The first time you turn it on, it needs a soft reboot.

### Pen latency (펜 저지연)

**Reduce writing delay in the chosen apps (선택한 앱에서 필기 중 지연 감소)** gives the apps you choose the pen sensitivity and display timing of OPPO Notes. Choosing apps turns it on, and your choice stays while it is off. Apps with an automatic refresh rate are set to 120 Hz and restored when you turn it off or take them off the list. The stroke prediction of OPPO Notes cannot be carried over. Keep the OPPO gesture app (`com.oplus.gesture`) enabled so ColorOS can reload the touch settings.

**CPU/GPU boost during pen input (UAH) (펜 입력 중 CPU/GPU 부스트 (UAH))** asks ColorOS's own boost service, UAH, for the same CPU and GPU boost that its notes app gets, while the pen touches the screen in an app you chose. It ends when you lift the pen and uses a little more battery.

### Controller rumble (컨트롤러 진동)

Briefly runs the rumble motors of a gamepad connected over USB as a test. The Kishi V3 Pro in USB HID mode is supported, too. It does not pass on rumble from games.

## Performance (성능)

### GPU

- **Minimum clock (최소 클럭)**: automatic, 1025, 1150 or 1225 MHz, as far as the driver supports it. Try a higher one when the frame rate of a game is uneven.
- **Power saving between frames, IFPC (프레임 간 절전)**: when off, the GPU does not rest between frames. The OS default is on, so the overview counts it as active when you turn it off.
- **Restore the original value (원래 값으로 복원)**: goes back to the clock from before the first change since this boot.

This can increase heat and battery use. Both settings stay after a soft reboot. A full reboot undoes them, and they are not applied again.

### Memory and background (메모리 및 백그라운드)

Three switches for the whole device, off by default. To decide app by app, use **Keep alive** under [Apps](#apps-앱별-설정).

- **Push notifications for closed apps (닫은 앱도 푸시 알림 받기)**: wakes apps for Google push messages even if their auto start is off, and swiping a card away in recent apps no longer force-stops the app. The auto start setting itself does not change. An app you force-stopped in Settings has to be opened again before it gets notifications.
- **Relax memory clean-up (메모리 정리 완화)**: skips the automatic clean-up while at least 1.5 GB of memory and 2 GB of swap are free.
- **Keep services on "Close all" (모두 닫기에서 서비스 유지)**: "Close all" in recent apps closes the apps but keeps services such as messengers, VPN and music.

**App list (앱 목록)** next to a switch shows the apps it changes, whether the switch is on or off:

- For push notifications: installed apps that use Google's notification server and have no auto start. Apps with auto start and system apps get them anyway, so they are not listed.
- For services: apps with an icon that are running a service right now. The list changes with what is running.

### Low-latency Wi-Fi (Wi-Fi 저지연 모드)

**Use low-latency mode (저지연 모드 사용)** requests the mode for the whole device. It may use more battery. When off, the system decides. It comes back on after a soft reboot from Spectrum, and is lost after any other kind of restart. The driver, country code and temperature limits are not changed.

## System (시스템)

### Battery health (배터리 상태)

Only on the global ROM. Shows the maximum capacity, what the battery holds when fully charged and the charge cycles, as the charging hardware reports them. It changes nothing.

### Locale region (언어 지역)

Only on the global ROM. ColorOS's region list omits some countries such as South Korea, causing apps and games to see a foreign region (`ko-US`) and default to English. Choose any Android-supported ISO country (searchable by name or code such as `KR`, `JP`, `US`) to update both the primary locale's region and ColorOS's user region property (`persist.sys.oplus.region`) right away without a hook or reboot, keeping your primary and secondary languages intact and preventing ColorOS Settings from reverting the locale when opened. Tap **Restore (원래대로)** to return to your saved original locale and ColorOS region.

### Root hiding (루팅 숨기기)

Some apps refuse to run on a rooted device. This hides installed root tools and the state of USB debugging and developer options from all apps, except root tools (KernelSU, Shark EN, Shizuku, Canta, Spectrum and others), OPPO and system apps, and apps that request the Shizuku permission.

- While it is on, you can turn it on or off for single apps on the [Apps](#apps-앱별-설정) tab. Those choices are kept when you turn the main switch off, but nothing is hidden from any app while it is off.
- The first time, it needs a soft reboot. After that it switches at once, but apps that are already open have to be closed completely and opened again.
- It cannot stop checks that work in other ways, such as through the kernel, file paths or integrity checks.

### Block system updates (시스템 업데이트 막기)

Disables the update app, because Spectrum features or root may stop working after an update. This survives a reboot, and turning it off brings the app back at once. **You will not get security updates either.** It cannot stop app updates, or an update that is installed and only waiting for a reboot.

### Skip ColorOS install scan (ColorOS 앱 설치 검사 건너뛰기)

Only on the global ROM. Disables ColorOS's `com.oplus.stdsp` package verifier receiver (`PackageVerifyReceiver`) so external APK installs no longer pop up ColorOS's scan screen (which appears when the device region is outside `StdSP`'s skip list, such as `KR`). Google Play Protect stays untouched. **Soft-reboot after changing this** so `PackageManagerService` updates its required verifier list; otherwise each install may pause for the ~17 s verifier timeout. Turning it off and soft-rebooting restores the stock scan.

### Spectrum in Settings (설정 앱에 Spectrum 표시)

Adds Spectrum at the top of **System & updates (시스템 및 업데이트)** in the Settings app, where you can change most switches directly. Turning it off removes the entry.

### Trusted Wi-Fi unlock (신뢰 Wi-Fi 잠금 해제)

Skips the lock screen while connected to a registered Wi-Fi network. After a reboot you have to unlock once yourself, and when the connection drops, the device locks again at once, even with the screen off. You can register up to 6 networks; open and WEP networks are not allowed. The list is kept when you turn the switch off. **Manage list (목록 관리)** shows the label, Wi-Fi name and ID, and choosing one asks before removing it. The Wi-Fi name is only shown while you are connected or the network is nearby, and it is never saved.

> [!WARNING]
> Within that Wi-Fi network, anyone who picks up the device can open it, and banking apps see it as unlocked, too.

### Settings backup (설정 백업 · 복원)

Saves Spectrum's settings to a JSON file and loads them again. When loading, it first shows what would change, and changes it only when you tap **Apply (적용)**.

- Per-app settings (refresh rate, pen latency, background, root hiding exceptions, notification capsules) become exactly what the file says. Apps that are not in the file are turned off or go back to the default rule, and apps that are not installed are skipped.
- A single unknown entry or invalid value makes Spectrum reject the whole file.
- **Undo (되돌리기)** goes back to the settings from just before the last import.
- Not saved: trusted Wi-Fi, linked source devices, the registered voice, Korean text fixes, the app search icon in the taskbar, blocking system updates, font, LHDC list, low-latency audio, GPU, low-latency Wi-Fi, game frame interpolation.
- The file contains the package names of the apps you set.

## OpdCTS

Open **OpdCTS** just below **System**. Its own menu replaces Spectrum's until you tap the back arrow marked **Spectrum**. Back leaves OpdCTS for the Spectrum page you came from, from any of its pages. No separate OpdCTS installation or Shizuku setup is needed. Inside the menu, pages and dialogs keep OpdCTS's own look (following system light and dark mode), and the **Compact / Detail** toggle in the header hides or shows extra descriptions.

- **Home (홈)**: root permission, restoring changed settings, the license and source of the original OpdCTS app, and what OpdCTS is.
- **Tools (도구)**: reading mode, maximum refresh rate, animation scales, rotation suggestions while rotation is locked, device name, per-app render resolution, and the quick settings tile and home widget guide. Changing the device name also changes the Bluetooth and hotspot names.
- **Protection (보호)**: shortcuts to privacy, permission and app management screens.
- **Advanced (고급 설정)**: option search and ColorOS 17 settings in five groups: layout and windows, launcher and taskbar, display, gestures and notifications, battery and sound. Not every ColorOS build honors every setting. Forcing an app to resize can break its layout.

Shortcuts to hidden settings pages appear only when the firmware has them. Changes made there are not tracked.

**Maximum refresh rate (최대 주사율)** in Tools shows the rates the display supports. Choosing one writes the same ColorOS setting and screen-mode request as the quick settings widget; choosing Auto releases the forced request.

**Reading mode (독서 모드)** is the grayscale of Android's color correction. If you already use a color correction, it is saved and comes back when you turn reading mode off. A kind of correction Spectrum doesn't know is left alone, and the switch stays disabled.

**Tools → Experimental features → Per-app render resolution (앱별 렌더링 해상도)** uses Android compatibility flags, not display density or game mode. Choose a user-installed app with a launcher icon (excluding home apps and Spectrum), then select 30–90% in 5% steps. Lower resolutions can reduce graphics load but blur text. Save your work first: applying or resetting can close the app. Some builds reject these changes. Existing external overrides prevent new adjustments.

To reset, open **Changed apps (변경한 앱)** and confirm the app, even after an interrupted change. This clears only the flags recorded by Spectrum, not other tools’ settings. Reset here before clearing Spectrum data or uninstalling; the general restore list below does not include app resolution.

The switches and animation scales use root. **Restore (원복)** under **Permissions & restore (권한 및 원복)** lets you pick changed settings and see each original value. The original is the value before the first change, including the absence of a setting. Settings changed together are restored together: reading mode and its color correction, and all four device names. Reading mode is not offered while an unrecognized color correction is set, and the device name change stays disabled while any of its four values is unknown. These records are local, not part of a Spectrum backup. Restore what you need before clearing app data or uninstalling.

Controls respond at once; if a value could not be saved, the control goes back and a message says so.

### OpdCTS quick settings tiles & home widgets (빠른 설정 타일 · 홈 위젯)

Spectrum also provides six quick settings tiles and two home screen widgets for OpdCTS without installing the standalone OpdCTS app or Shizuku.

- **Adding tiles**: pull down Quick Settings, tap **Edit (편집)**, and drag any of the tiles under Spectrum into the panel. The guide under **OpdCTS → Tools** adds each tile with one tap.
  - **Switch (스위치)**: toggles Spectrum’s gesture-bar Circle to Search (`Hold gesture bar`). On the global ROM this syncs directly with ColorOS Settings; on the China ROM it toggles `persist.spectrum.google.cts` (shows **Soft reboot needed** if hooks are not loaded yet, or asks you to add Vector targets in Spectrum first).
  - **Search (검색)** / **Assistant (어시스턴트)**: collapse the shade first, then launch Circle to Search or Gemini Assistant over the original screen via root. Neither runs while the screen is locked; tapping while locked asks you to unlock first.
  - **Deep Dark Mode (딥 다크 모드)**: toggles Extra Dim on or off while keeping your saved **Extra dim strength** untouched; the strength is set in ColorOS's own Extra dim screen, linked on Tools.
  - **Reading mode (독서 모드 (흑백))**: toggles grayscale using the same original-value record as the OpdCTS page, so turning it on in Spectrum and off from the tile restores your previous color correction. Unrecognized color correction modes are left untouched and the tile shows unavailable.
  - **Keep Awake (켜진채 유지)**: holds a temporary screen wake lock via a foreground service without changing `screen_off_timeout` or waking a sleeping screen. Turning the screen off releases the lock, and you can turn it off from the tile, widget, or ongoing notification.
- **Adding home widgets**: long-press the home screen, open **Widgets**, and choose **Quick controls (빠른 제어, 3×1)** or **Quick controls (4×2)** (for ColorOS widget stacks). Both contain **Deep Dark**, **Keep Awake**, and **Refresh rate** buttons, adapt to horizontal, vertical, and compact sizes, and stay synchronized across instances.
  - **Refresh rate (최대 주사율)**: cycles **Auto → 60 → 90 → 120 → 144 → Auto** within the display’s supported modes (a value Spectrum does not know is left alone). Writes ColorOS’s refresh rate setting and requests the global screen mode when supported; returning to Auto or changing the rate in ColorOS Settings releases the global vote.
- **Permissions, constraints & restore**: tiles and widgets use Spectrum’s root access (no ADB/Shizuku setup needed). **Keep Awake** uses `WAKE_LOCK` and a `specialUse` foreground service; allowing notifications for Spectrum lets the ongoing notification’s **Turn off (끄기)** button appear in the shade. Changes to **Deep Dark**, **Reading mode** and the **Refresh rate** from tiles or widgets share the local **Restore (원복)** list in OpdCTS, while the separate **Volume Up block** tile remains unchanged.

## Developer (개발자 설정)

Experimental features that may not work well. The page is hidden: tap the version under **About > App update (앱 업데이트)** seven times and it appears below **System (시스템)**. Turning off **Use developer settings (개발자 설정 사용)** turns off every feature on this page, disables their switches and selection buttons, and removes them from the overview counts. Open another tab to hide the page.

Each feature has its own switch. Turning it off keeps the selected games, back tap action or source devices for next time. Opening the page again does not turn anything on by itself.

### Game frame interpolation (게임 프레임 보간)

Asks ColorOS to offer its own frame interpolation in games that are not on its official list. It is off until you choose a game, which also turns on **Use game frame interpolation (게임 프레임 보간 사용)**. On firmware other than the verified one it only runs if ColorOS has every part it needs.

1. Tap **Choose games (게임 선택)**, select games and apply. Games that the ColorOS interpolation engine recognizes are marked. Your other installed apps are listed too, but only those that draw with OpenGL ES can work. If Spectrum says that only games ColorOS recognizes can be newly selected, extra apps cannot be added then, but saved apps can still be deselected.
2. Close the game completely and open it again.
3. Turn on **Hyper frame rate** in Game Assistant. If the app is not in Game Assistant, add it there first with the **+** button. While it is on, the game itself stays at 60 fps or less. It does not work with the screen refresh rate set to 60 or 90 Hz.

Video apps such as YouTube and Netflix gain nothing: their video goes straight to the screen without passing through this engine. Extra apps on the verified EX stock ColorX build also need the system hook from the currently installed Spectrum APK. If the old hook is still running after an update, extra apps remain unavailable until the hook is reloaded. If Spectrum says the copy is stale, reapply your choice once the hook is ready.

> [!WARNING]
> The game may crash or show glitches, and anti-cheat software may suspend your account. In-between frames have only been confirmed in one game, Free Fire, and in a test app. In fast scenes, edges and text can tear or frames can repeat.

### Double tap on the back (뒷면 두 번 두드리기)

Hold the tablet still and tap its back twice, quickly, to take a screenshot, play or pause, or open an app. Turn on **Use back tap (뒷면 두드리기 사용)**; **Choose action (동작 선택)** changes the action, at first a screenshot. Off by default; the first time needs a soft reboot.

- It does nothing while the screen is off or locked, while the tablet is moving, or when you touched the screen just before.
- A thick case can make taps harder to recognize, and now and then another bump can count as a tap.
- While it is on, the motion sensor is read as long as the screen is on, which uses a little more battery.

### AI battery summary (AI 배터리 요약)

Only on the global ROM. Shows the card with the daily summary that the battery page of the China edition has. ColorOS picks the sentence from records on the tablet. The detailed analysis behind the card needs OPPO's server in China, so tapping the card does nothing.

### Calls and texts from your phone (전화 문자 연동)

This moved from **Audio** to **Developer**. If you already used it, it stays on and the page appears by itself after the update.

Keep Bluetooth, System UI and the stock in-call, Contacts and Messages apps installed and enabled. You can turn the link off even when one is missing.

Connects calls, call history and texts of an Android phone you choose to the stock apps over Bluetooth. You can make and take calls, and send and receive texts. The phone's contacts are not copied; names come from the tablet's contacts. Sending pictures is not supported. The Phone and Messages screen integration runs only on the Chinese ROM.

1. Pair the phone over Bluetooth.
2. Choose the phone under **Choose source devices (원본 기기 선택)**. Only phones, tablets and laptops are shown at first; tap **Show other devices (다른 기기 보기)** below the list for the rest. Up to four devices; a device you did not choose is not connected.
3. Tap **Restart Bluetooth (Bluetooth 다시 켜기)** and connect the phone.

To stop, turn off the link or developer settings, then restart Bluetooth. The chosen devices are kept. If the page is locked, you can restart Bluetooth under **Audio**.

## Settings (설정)

Below the soft reboot button.

- **Language (언어)**: follows the device, or is always Korean or English. Any device language other than Korean gives English. What Spectrum adds to other apps and the system, such as the entry in the power menu, follows the device instead. The same choice is under the app languages of the Settings app.
- **Recommended options (추천 옵션)**: the same as on the overview, also after you hid it there.
- **Uninstall Spectrum (Spectrum 삭제)**: turns off Spectrum features, then uninstalls the app. Restore OpdCTS settings separately first. See [Uninstalling](upgrading.md#uninstalling).

## About (정보)

Below the settings.

- **App update (앱 업데이트)**: shows the version and the build number (the first eight digits of the installed APK's SHA-256), and checks the GitHub releases when you tap **Check for updates (업데이트 확인)**, also for a version you ignored on the overview. If there is a new version, it downloads and installs it with root and opens the app again. It does not install an APK with a different signature or a lower version.
- **Feedback (제보하기)**: opens the GitHub issue form with device, firmware, app versions and diagnostic details filled in.
- **Open source licenses (오픈소스 라이선스)**: lists the projects whose code is used or that served as a reference, with their licenses.
