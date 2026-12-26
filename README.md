<div align="center">

<img src="docs/images/icon.svg" width="96" height="96" alt="">

# Spectrum

Make the Chinese OPPO Pad Mini feel like the global model, or better.<br>For ColorOS 17 with root.

[Download APK](https://github.com/JngVedere/Spectrum/releases/latest) · [Setup](docs/setup.md) · [Usage](docs/usage.md) · [Troubleshooting](docs/troubleshooting.md) · [Compatibility](docs/compatibility.md) · [Issues](https://github.com/JngVedere/Spectrum/issues)

**English** · [한국어](README.ko.md)

</div>

---

- **Google features**: Circle to Search, the assistant from the corners or the power button, Google Discover, Google Lens
- **ColorOS in Korean**: translates the Chinese and English text that is left, and adds Google, Naver and Google Play to OPPO search
- **Device tuning**: refresh rate per app, low-latency audio, SSC and L2HC codecs, minimum GPU clock, pen latency

> [!IMPORTANT]
> Only checked on **OPD2515 / Android 17 / `OPD2515_17.0.1.201(CN01)`**. It also runs on [other firmware](docs/compatibility.md), but some features may not work there and the system may become unstable.

> [!NOTE]
> The app's interface is in Korean. These guides give the label you see on screen in parentheses.

## Features

| Tab | What it does |
|---|---|
| [Globalization (글로벌화)](docs/usage.md#globalization-글로벌화) | Korean text fixes, telling apps this is a global device, protecting Google apps |
| [Google](docs/usage.md#google) | Circle to Search, assistant shortcuts, Google and Gemini shortcuts |
| [Per-app settings (앱별 설정)](docs/usage.md#per-app-settings-앱별-설정) | Refresh rate, low-latency audio, background and root hiding for each app |
| [Default apps (기본 앱)](docs/usage.md#default-apps-기본-앱) | Android's file picker, your default browser, opening links in Google Play |
| [Home screen (홈 화면)](docs/usage.md#home-screen-홈-화면) | Choice of left page, ordinary app widgets, layouts up to 10x6, app search icon |
| [Display and themes (화면 및 테마)](docs/usage.md#display-and-themes-화면-및-테마) | System font, Netflix HDR, theme store |
| [Audio (오디오)](docs/usage.md#audio-오디오) | Volume keys, SSC and L2HC codecs, LHDC v3 allowlist, calls and texts from your phone, device pictures and icons |
| [Buttons and input (버튼 및 입력)](docs/usage.md#buttons-and-input-버튼-및-입력) | Power button, pen latency, controller rumble test |
| [Performance (성능)](docs/usage.md#performance-성능) | Minimum GPU clock, keeping apps in the background, low-latency Wi-Fi |
| [System (시스템)](docs/usage.md#system-시스템) | Root hiding, blocking system updates, Spectrum in Settings, trusted Wi-Fi unlock, settings backup |
| [Settings (설정)](docs/usage.md#settings-설정) | App updates, open source licenses |

## Requirements

- A Chinese OPPO Pad Mini (OPD2515), preferably on the build above
- Root access you already have. Spectrum does not root the device.
- KernelSU with soft reboot support
- Vector (LSPosed) and Zygisk Next, for the features marked with their names in the app

Without Vector and Zygisk Next, these still work: system font, low-latency audio, media volume keys, LHDC v3 allowlist, GPU settings, low-latency Wi-Fi, blocking system updates, settings backup, the rumble test and the Google shortcuts. Refresh rates per app work until the next reboot.

## Getting started

1. Install the APK from [Releases](https://github.com/JngVedere/Spectrum/releases/latest) and open Spectrum.
2. Allow the root request.
3. Turn on the Spectrum module in the Vector manager.
4. Turn on the features you want. If an app has to be added to Vector's scope, Spectrum asks first and adds it when you **Accept (수락)**.
5. Tap **Soft reboot (소프트 재부팅)**.

[Setup](docs/setup.md) has the detailed steps.

> [!WARNING]
> Spectrum pauses its features by itself when a system update has been installed, but this does not work in every case. Before you uninstall Spectrum, some features have to be turned off by hand. See [Updating and uninstalling](docs/upgrading.md).

## Building

```sh
./gradlew :app:assembleCodecLab
```

[Building](docs/building.md) lists the tools and checks.

## Documents

| Document | Contents |
|---|---|
| [Setup](docs/setup.md) | Installing and turning it on for the first time |
| [Usage](docs/usage.md) | Features by tab, and what to watch out for |
| [Troubleshooting](docs/troubleshooting.md) | What to check for each symptom, error messages |
| [Updating and uninstalling](docs/upgrading.md) | What to turn off first, commands to undo things |
| [Tested environment](docs/hardware.md) | App versions that were checked, and what is still unchecked |
| [Architecture](docs/architecture.md) | Processes, scripts, hooks, where data is stored |
| [Building](docs/building.md) | Tools, commands, releases |
| [Contributing](CONTRIBUTING.md) | Pull request rules |

## License

`GPL-3.0-only`. Some features are modified from [Ember](https://github.com/wolfdate25/ember). Third-party notices are in [LICENSE.md](LICENSE.md).
