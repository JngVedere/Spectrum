# Building

[← README](../README.md)

## Requirements

- JDK 21 (`JAVA_HOME`)
- Android SDK Platform 37, Build Tools 37.0.0 (`ANDROID_HOME`)
- Android NDK r28c (`ANDROID_NDK_HOME`)
- CMake 3.22.1 and Ninja (`PATH`)

The first build makes CMake download two ZIP files with the codec sources and check their SHA-256. Gradle's `--offline` does not stop this download.

## Commands

On Windows, use `gradlew.bat` instead of `./gradlew`.

```sh
# → app/build/outputs/apk/codecLab/app-codecLab.apk
./gradlew :app:assembleCodecLab
```

`codecLab` is the build type of the full app and the only one that is released. The name is only used in the build and the source folders; users never see it. It inherits the `debug` settings and is signed with the debug key, but it is not debuggable: the app has root access, and a debugger could use it. An APK built on another computer has a different signature, so it cannot be installed over yours.

The plain `debug` build has no hooks or codecs and does not need the NDK, CMake or Ninja. It is only good for a quick look at the app and is never released.

## Checks

```sh
./gradlew :app:lintCodecLab
```

Hooks and root settings have to be checked on a real device.

## Installing and checking

```sh
adb install -r app/build/outputs/apk/codecLab/app-codecLab.apk
```

> [!WARNING]
> If Vector's old compiler mount is still there after a soft reboot, installing an app can freeze the device. Spectrum's own soft reboot removes this mount first. If you restarted Android another way, see [Troubleshooting](troubleshooting.md#the-device-freezes-while-installing-an-app).

The [Vector log](troubleshooting.md#reading-the-vector-log) shows whether the hooks are in place.

## Project layout

```text
app/src/
├── main/
│   ├── java/dev/opd/spectrum/         screens, running root commands, plain logic
│   │   └── google/                    settings and parsing shared by screens and hooks
│   ├── res/raw/                       scripts that run as root, translation list
│   └── resources/spectrum/en.tsv      English for the text written in the code
└── codecLab/
    ├── java/dev/opd/spectrum/         Bluetooth codec hooks (BtCodecs)
    │   └── google/hook/               all other hooks
    ├── cpp/                           SSC and L2HC encoders and the Bluetooth library
    └── resources/META-INF/xposed/     Vector entry points and scope list
```

[Architecture](architecture.md) explains what each part does.

`res/raw/korean.txt` is generated. Do not edit it by hand.

## Releases

The updater in the app looks at the latest release of the GitHub repository named in `Updates.REPO`.

1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. Build the APK with the same key as the previous version. Android refuses the install if the key is different.
3. Tag it like `v0.4.0` and attach exactly one APK. The app shows the release notes as they are.
4. Provide the matching source as well ([LICENSE.md](../LICENSE.md)).

## Branches and pull requests

| Branch | Purpose |
|---|---|
| `main` | Released versions. The app's updater and compatibility lists look here |
| `dev_0.x` | Work on the next version. **All pull requests go here.** The rules are in [Contributing](../CONTRIBUTING.md) |

Once the changes on `dev_0.x` have been checked on a real device, they are merged into `main` and released.
