# Troubleshooting

[← README](../README.md)

## Check these first

1. Tap the mark beside the model name on the overview to see whether your firmware and app versions [were checked](compatibility.md).
2. Check root access and Vector on the overview. If you lost root, get it back first.
3. If the overview shows a button beside the root state, do what it says. It also turns Spectrum on in Vector.
4. Turn the feature that does not work off and on again. If a Vector target is missing, Spectrum asks whether to add it.
5. Tap **Soft reboot (소프트 재부팅)**.
6. If the same feature is on in Ember, turn one of them off.

## By symptom

### A feature is on but does not work

If the card says "Works after a soft reboot (소프트 재부팅하면 동작합니다)", it is not hooked yet. If nothing changes after the steps above, check the [Vector log](#reading-the-vector-log).

The app the feature hooks into may also have been updated. Tap the mark beside the model name on the overview to see apps with a different version.

### None of the hooked features work

With temporary root (KernelSU loaded late), Zygisk Next and Vector do not start by themselves at boot. The overview then says "A soft reboot is needed (소프트 재부팅이 필요합니다)". Tap **Soft reboot (소프트 재부팅)**; it starts both.

### No sound from the earphones

1. If L2HC is set to 96 kHz in the developer options, change it to 48 kHz.
2. On the **Audio (오디오)** tab, turn off SSC and L2HC and tap **Restart Bluetooth (Bluetooth 다시 켜기)**.
3. If the sound is back, turn them on one at a time to find the cause.

### Bluetooth does not come back on

Turn it on yourself in the quick settings. If that does not help, turn off SSC and L2HC and soft reboot.

### Discover does not appear

Check that the Google app is installed and that the left page is on in ColorOS's home screen settings. If the launcher is not version 17.5.5, the stock behavior is kept. Choose the **Widget page (위젯 모아서 보기)** to go back to stock.

### Netflix shows no HDR or does not play

Check that you cleared Netflix's data and signed in again. If it still does not work, try another device, or turn the feature off and clear the data.

### Quick Share is not in the share sheet

Check that you turned on **Tell apps this is a global device (앱에 글로벌판으로 알리기)**, soft rebooted, and unlocked the screen afterwards. If the other device cannot see the pad, turn on Bluetooth and Wi-Fi and change who can share with you in Quick Share.

### No response to "Hey Google"

**While the screen is on:** set up Voice Match again in the Google app.

**While the screen is off:** check that either **Power button assistant (전원 버튼 어시스턴트)** or **Bottom corner swipe (하단 모서리 스와이프)** is on. OPPO's voice engine is the one listening. Say "헤이 구글" clearly, and if it still does not respond, register your voice again in a quiet place. Finish the registration once you start it: stopping halfway also deletes the voice you registered before.

### Some text is still Chinese with the Korean text fixes on

The notification shade and quick settings change after a soft reboot. Most text that comes from a server or sits inside pictures does not change.

### No app results or popular searches in search

These are read from public web pages, so they can be empty without internet or when a page changes its structure. To get App Market results back, turn off **Play Store (Play 스토어)** under the search scope in the search settings.

### Pen latency stopped working

It is lost when ColorOS downloads new touch settings. Save your choice again under **App selection (앱 선택)** on the **Input (버튼 및 입력)** tab.

### The Play Store update is gone after a soft reboot

ColorOS counts the restart as a system crash. Opening Spectrum once saves a script that clears this record, and it also applies when you soft reboot from KernelSU directly.

### The device freezes while installing an app

If another tool restarted Android, Vector's old compiler mount is left behind. Installing an app in this state can use up all memory and freeze the device. Spectrum's **Soft reboot (소프트 재부팅)** removes this mount first. If it says it could not, do not install any apps and fully reboot.

## Error messages

| Message | What to do |
|---|---|
| Could not get root access (루트 권한을 확인하지 못했습니다) | Tap **Open KernelSU (KernelSU 열기)** on the overview, allow Spectrum there and come back |
| Allow Spectrum under Superuser in KernelSU… (KernelSU의 ‘슈퍼유저’에서 Spectrum을 허용하세요…) | The same. KernelSU does not ask by itself |
| This can't be turned on because Vector is not running… (Vector가 실행되고 있지 않아 켤 수 없습니다…) | Do what the button beside the root state on the overview says |
| Only works on Android 17 (Android 17에서만 쓸 수 있습니다) | Other Android versions are not supported. See [Compatibility](compatibility.md) |
| The boot session or GPU settings changed (부팅 세션 또는 GPU 설정이 변경되었습니다) | Read the values again and retry. Turn off any other GPU tool |
| Another tool changed the audio policy (다른 도구에서 오디오 정책을 바꿨습니다) | Undo it in that tool first. Spectrum does not overwrite it |
| Audio recovery failed (오디오 복구 실패) | Do not clear the app's data; keep the backup |
| Not applied because the original file or mount conditions do not match (원본 파일 또는 장착 조건이 맞지 않아 적용하지 않았습니다) | Check whether another module changed the same file |
| A setting is already applied (이미 적용된 설정이 있습니다) | Turn it off in the tool that applied it |
| Could not add the Vector target (Vector 대상을 추가하지 못했습니다) | Check that Vector is running |
| KernelSU cannot run a soft reboot (KernelSU에서 소프트 재부팅을 실행할 수 없습니다) | Update to a KernelSU version with soft reboot support |
| Bluetooth did not restart completely (Bluetooth가 완전히 다시 시작되지 않았습니다) | It applies after a soft reboot |
| Could not remove Vector's old compiler mount… (Vector의 이전 컴파일러 연결을 풀지 못해…) | Do not install any apps, and fully reboot |

## Reading the Vector log

```sh
adb shell "su -c 'grep -h dev.opd.spectrum /data/adb/lspd/log/modules_*.log | tail -n 50'"
```

- `Google: ready in system: cts guard`: the Google features that are on in the system.
- `Bluetooth: ready:`: the codecs that were requested to be registered, not the one your earphones are using.
- `hooks failed`, `missing`: the place to hook was not found because the app has a different version.

The log still has lines from earlier processes, so check the time.

## Reporting a problem

Use **Report on GitHub (GitHub에 제보하기)**: tap the mark beside the firmware on the overview. It opens an issue with the versions, the features that are on and Spectrum's errors [filled in](compatibility.md#reporting). Add what goes wrong and how to repeat it.

If the app does not open, [write an issue](https://github.com/JngVedere/Spectrum/issues/new) with the ColorOS build, the Spectrum, KernelSU, Zygisk Next and Vector versions, the steps to repeat it and the log above.

Remove personal information such as accounts and device addresses from the log before you send it.
