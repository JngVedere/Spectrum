# 빌드

[← README](../README.md)

## 요구 사항

| 도구 | 일반 | `codecLab` |
|---|---|---|
| JDK 21 (`JAVA_HOME`) | ✓ | ✓ |
| Android SDK Platform 37, Build Tools 37.0.0 (`ANDROID_HOME`) | ✓ | ✓ |
| Android NDK r28c (`ANDROID_NDK_HOME`) | | ✓ |
| CMake 3.22.1, Ninja (`PATH`) | | ✓ |

`codecLab`을 처음 빌드하면 CMake가 코덱 소스 ZIP 두 개를 내려받아 SHA-256을 확인합니다. Gradle의 `--offline`은 이 다운로드를 막지 않습니다.

## 명령

Windows에서는 `./gradlew` 대신 `gradlew.bat`을 씁니다.

```sh
# 일반 → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleDebug

# Vector 모듈 포함 → app/build/outputs/apk/codecLab/app-codecLab.apk
./gradlew :app:assembleCodecLab
```

`codecLab`은 `debug` 설정을 이어받아 디버그 키로 서명됩니다. 다른 PC에서 빌드하면 서명이 달라 덮어 설치할 수 없습니다.

## 검사

```sh
./gradlew :app:lintDebug :app:lintCodecLab
```

후킹과 루트 설정은 실기기에서 확인해야 합니다.

## 설치와 확인

```sh
adb install -r app/build/outputs/apk/codecLab/app-codecLab.apk
```

> [!WARNING]
> 소프트 재부팅한 뒤 Vector의 이전 컴파일러 연결이 남아 있으면 앱을 설치하다가 기기가 멈출 수 있습니다. Spectrum의 소프트 재부팅은 이 연결을 먼저 풉니다. 다른 방법으로 Android를 다시 시작했다면 [문제 해결](troubleshooting.md#앱-설치-중-기기가-멈춤)을 확인하세요.

후킹이 걸렸는지는 [Vector 로그](troubleshooting.md#vector-로그-보기)로 확인합니다.

## 프로젝트 구조

```text
app/src/
├── main/
│   ├── java/dev/opd/spectrum/         화면, 루트 실행, 순수 로직
│   │   └── google/                    화면과 후킹이 함께 쓰는 설정·해석 코드
│   └── res/raw/                       루트로 실행하는 스크립트, 번역 목록
└── codecLab/
    ├── java/dev/opd/spectrum/         Bluetooth 코덱 후킹(BtCodecs)
    │   └── google/hook/               그 밖의 후킹
    ├── cpp/                           SSC·L2HC 인코더와 Bluetooth 라이브러리
    └── resources/META-INF/xposed/     Vector 진입점과 대상 목록
```

각 부분의 역할은 [구조](architecture.md)에 있습니다.

`res/raw/korean.txt`는 생성된 파일이므로 직접 고치지 마세요.

## 릴리스

앱 안의 업데이트는 `Updates.REPO`에 적은 GitHub 저장소의 최신 릴리스를 봅니다.

1. `app/build.gradle`의 `versionCode`와 `versionName`을 올립니다.
2. 이전 버전과 같은 키로 `codecLab` APK를 빌드합니다. 키가 다르면 Android가 설치를 거부합니다.
3. 태그를 `v0.4.0`처럼 붙이고 APK를 하나만 올립니다. 릴리스 설명은 앱에 그대로 보입니다.
4. 대응 소스도 함께 제공합니다([LICENSE.md](../LICENSE.md)).

## 브랜치와 PR

| 브랜치 | 용도 |
|---|---|
| `main` | 배포한 버전. 앱의 업데이트 확인과 호환성 목록이 여기를 봅니다 |
| `dev_0.x` | 다음 버전 개발. **모든 PR은 여기로** 보냅니다. 규칙은 [기여하기](../CONTRIBUTING.md) |

`dev_0.x`에 모인 변경을 실기기에서 확인한 뒤 `main`에 합치고 릴리스를 만듭니다.
