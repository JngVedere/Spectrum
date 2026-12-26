# 구조

[← README](../README.md)

## 개요

```text
Spectrum 앱 ──su──> res/raw/*.sh ──> 시스템 서비스 · sysfs · persist.spectrum.*
                                                              │
                                      각 프로세스의 후킹이 읽음 ┘
Vector ──> system_server · SystemUI · 런처 · Bluetooth · OPPO 앱 · Google 앱 · Netflix
```

- **앱**은 화면을 그리고 정해진 스크립트만 루트로 실행합니다. 입력한 명령을 그대로 실행하는 기능은 없습니다.
- **스크립트**는 먼저 `device.sh`로 루트와 빌드를 확인하고, 바꾼 뒤 다시 읽어 확인합니다.
- **후킹**은 `codecLab`에만 있습니다. 앱과 직접 통신하지 않고 시스템 속성을 읽습니다.

## 앱

| 클래스 | 역할 |
|---|---|
| `MainActivity`, `NavigationRail` | 탭과 화면 전환 |
| `Dashboard` | 개요 |
| `AppsPanel` | 앱별 주사율, 저지연, 백그라운드, 루팅 숨기기 |
| `ToolsPanel`, `GoogleControls` | 나머지 탭의 카드 |
| `RootControl` | `su` 실행, 종료 코드를 오류 메시지로 변환 |
| `MissingTargets` | 루트 명령이 거부됐을 때 추가할 Vector 대상을 묻는 창 |
| `AudioPolicy`, `AudioStore` | 저지연 정책 편집, 원본 백업과 해시 확인 |
| `SettingsBackup` | 설정 파일의 허용 목록, 검사, 비교. 값은 `setprop`이 아니라 각 스위치의 `tools.sh` 명령으로 적용 |
| `Gpu` | 지원 클럭 계산 |
| `NotificationCheck` | 앱 하나의 알림 관련 설정을 읽어 표시. 앱이 못 읽는 값은 `app_process`로 읽음 |
| `KoreanOverlay` | `app_process`로 실행되어 번역 overlay 등록 |
| `VolumeKeys`, `VolumeTile` | 접근성 서비스와 빠른 설정 타일 |
| `google/*` | 화면과 후킹이 함께 쓰는 설정 이름, 링크 판별, 검색·순위 해석 |

## 스크립트

`app/src/main/res/raw/`에 있습니다.

| 파일 | 역할 |
|---|---|
| `device.sh` | 루트와 SDK 확인. 다른 스크립트보다 먼저 실행 |
| `tools.sh` | 대부분의 조회와 설정 |
| `control.sh` | GPU 최소 클럭과 IFPC |
| `audio.sh` | 저지연 오디오 정책 |
| `overlay.sh` | 글꼴과 LHDC 목록의 임시 bind mount |
| `reboot.sh` | 소프트 재부팅과 준비 스크립트. 켜 둔 Wi-Fi 저지연 모드(`debug.spectrum.wifi`)는 Android가 다시 뜬 뒤 다시 요청 |

## 후킹

진입점은 `BtCodecs`(Bluetooth)와 `GoogleModuleEntry`(나머지)입니다. Android 17이 아니면 아무것도 후킹하지 않습니다. 대상은 `META-INF/xposed/scope.list`에 고정돼 있습니다.

### Vector 대상

- 기본 대상은 `system`뿐이고 묻지 않고 추가합니다. 나머지는 필요한 기능을 켤 때 사용자가 수락해야 추가합니다.
- 어떤 명령에 어떤 대상이 필요한지는 `google/HookTargets`의 표에 있습니다. 후킹할 앱이나 `RootControl.known`의 명령을 늘리면 이 표도 고치세요.
- `RootControl`이 필요한 대상을 `need`로 넘기면 `tools.sh`의 `require`가 아무것도 바꾸기 전에 Vector 목록과 비교하고, 없으면 `missing …`과 종료 코드 38로 거부합니다. 앱은 이때 묻고, 수락하면 `scopeadd`로 추가한 뒤 같은 명령을 다시 실행합니다. 설정 앱의 화면은 `SettingsProvider`가 돌려주는 `consent`로 묻습니다.
- **`scope.list`를 줄이지 마세요.** `staticScope=true`이면 Vector가 목록에 없는 기존 대상을 업데이트 때 지웁니다. 목록은 추가할 수 있는 최대 범위일 뿐, 켤 때 자동으로 적용되지 않습니다.

### system_server

| 클래스 | 역할 |
|---|---|
| `RefreshHooks` | 저장한 앱별 주사율을 화면 정책에 반영 |
| `BackgroundHooks` | 고른 앱의 동결과 자동 종료 방지. 같은 프로세스에서 도는 Athena 포함 |
| `AssistantHooks` | "Hey Google" 권한, 전원 버튼 길게 누르기와 두 번 누르기. Google이 방금 감지했으면 2초 안에 온 OPPO 호출어 요청을 버려 창이 두 번 열리지 않게 함(`installOneAnswer`) |
| `ContextualSearchHooks` | Circle to Search 서비스 시작과 호출 권한 |
| `PenHooks` | 고른 앱의 VSync 오프셋, 필기 중 성능 |
| `BrowserHooks` | 웹 링크와 스토어 링크의 대상 변경. 사용자 0만 |
| `FilePickerHooks` | OPPO 내 파일로 강제 연결 방지 |
| `WifiUnlockHooks` | 신뢰 Wi-Fi에 연결된 동안 잠금화면 건너뛰기. SystemUI에서도 동작. 판단은 `WifiUnlockPolicy` |
| `GlobalHooks` | `cn.google.services` 기능을 숨김. OPPO 앱에는 그대로 답함. 앱이 시스템에 묻도록 ColorOS의 공유 기능 목록(`OplusFeaturesCache`)을 끔 |
| `UpdateHooks` | 시스템 업데이트 설치가 끝나면(`ota.other.vbmeta_digest`가 채워지면) `SettingsProvider`의 `pause`로 모두 일시 정지. 다 끈 업데이트의 값은 기억해 두고 다시 멈추지 않음. `com.oplus.ota`의 재시작 요청은 끝날 때까지 최대 2분 붙잡음. 종료가 시작된 뒤에는 커널이 시간을 재므로 그 전인 `PowerManagerService.reboot`에서 처리 |
| `AppGuardHooks` | HeyTap 스토어가 Google 앱을 끄지 못하게 함 |
| `RootHideHooks` | 전역 `루팅 숨기기`(`persist.spectrum.hideroot`)와 앱별 예외(`persist.spectrum.hide.<패키지>`, `1` 숨김 · `0` 보임 · 비어 있으면 `RootTraces.shouldHideFrom` 기본 규칙). 기본은 시스템 앱·시스템 UID, 루팅 도구(`RootTraces.tool`), OPPO 앱(패키지 접두사), Shizuku 권한을 요청하는 앱을 제외한 모든 앱에 루팅 도구 패키지(`AppsFilterBase`)와 USB 디버깅 설정(`SettingsProvider`)을 숨김. 자기 자신 조회는 항상 허용하며, 단일·다중 `SharedUserApi` 호출자도 구성원 전체 기준으로 처리 |
| `ThemeStoreHooks.installGuard` | 테마 스토어, OPPO 검색, AI 검색의 업데이트 거부. 루트와 adb 설치는 허용 |

### 앱 프로세스

| 프로세스 | 클래스 | 역할 |
|---|---|---|
| SystemUI | `SystemUiHooks`, `VisibleCircleBridge` | 제스처 바와 모서리 호출 |
| SystemUI | `PowerMenuHooks` | 전원 메뉴가 열릴 때 재시작을 소프트 재부팅으로 기본 설정하고, 원을 누르면(`CircleTap`) 일반 재시작과 전환. 밀기, 인증, 애니메이션은 순정이고 마지막 `GlobalActionsComponent.reboot`만(소프트 재부팅을 고른 전원 메뉴에서 온 호출일 때만) `SettingsProvider`의 `reboot`로 바꿈. `system_server`에서 SystemUI의 `SettingsProvider` 시작 차단도 풀어 줌 |
| 런처 | `LauncherHooks`, `LauncherDexScanner` | Circle to Search, 레이아웃, 길게 누르는 시간과 영역, 모든 배치의 위쪽 시작선과 검색 버튼을 순정 6x4 자리에 고정, 독. 이름이 바뀐 코드를 DEX 구조로 찾음 |
| 런처 | `DiscoverHooks` | 왼쪽 페이지를 Google Discover로 연결 |
| 런처 | `LeftPageSettingsHooks` | 순정 홈 화면 설정에 숨은 왼쪽 페이지 목록을 되살리고, AssistantScreen이 넣는 스위치를 뺌. 주인이 바뀌면 그 화면을 나간 뒤 런처를 다시 시작 |
| Google 앱 | `GoogleAppSpoof`, `ScrollTranslateHooks`, `LensHooks` | 앱 안에서만 Pixel로 표시, 스크롤 번역, Lens 링크 |
| 사진 | `GlobalHooks.installPhotos`, `LensHooks.installPhotos` | 공유 화면의 숨은 Quick Share 버튼, 사진 화면의 숨은 Google Lens 버튼 |
| OPPO 호출어 앱 | `WakeWordHooks` | 화면이 꺼졌을 때 "헤이 구글"로 어시스턴트 열기(`1`: 등록·켬, `0`: 등록·끔으로 Google과 Breeno 모두 열지 않음, 빈 값: 순정). 등록, Breeno 대기 건너뛰기, 녹음 수 바로잡기, 2차 확인 감도 0.95, 호출 뒤 남은 녹음 끝내기. 등록과 열기를 뺀 나머지는 17.1.260 버전에서만 동작 |
| 스마트 사이드바 | `LensHooks.installSidebar` | Circle to Search를 여는 화면 번역 도구. 호출은 `ContextualSearchHooks`가 허용 |
| Netflix | `GoogleAppSpoof` | 앱 안에서만 고른 기기로 표시 |
| 위젯 모아보기 | `PanelWidgetHooks`, `LensHooks` | 앱 위젯, 추천, 빠른 서비스, Lens 버튼 |
| OPPO 검색 | `SearchHooks`, `PlaySearchHooks`, `RankHooks`, `CalendarSearchHooks`, `ResultTabHooks`, `LensHooks` | 한국어 보완의 검색 기능 |
| AI 검색 | `AiSearchHooks` | 언어 제한 해제, 한국어 답변 요청 |
| Bluetooth | `PhoneLinkHooks`, `PhoneLinkUiHooks`, `PhoneLinkPolicy` | 고른 폰만 HFP·PBAP·MAP Client 허용. PBAP는 통화 기록만 동기화하고 연락처 중복 삽입(`insertContacts`)은 건너뜀. 순정 `clearMessages`는 기존 문자까지 지우므로 원격 구독의 행만 지우게(전송에 실패한 문자는 폰에 없으므로 남김) 교체하고, 태블릿에서 직접 보낸 MAP 요청(`folder == null`, 파서가 채우는 `mBbodyLength`는 0, `seen == true`)은 `storeMessage`의 추가 저장만 건너뜀. OTP 분류 중인 SMS 조회나 발송 결과 콜백에 의존하지 않으며, 폰에서 가져오는 보낸 편지함과 발송 결과 전달은 그대로 유지. 순정 메시지 앱은 일반 앱과 달리 사라진 구독도 조회할 수 있어, 동기화할 때 해당 구독의 Bluetooth 사본만 제외. 가상 SIM이 바뀌면 전체 목록을 다시 비교하고, 다른 SIM 없이 폰 하나만 지정한 경우에만 사라진 발신 회선을 현재 폰으로 교체. 문자용 가상 SIM(슬롯 -2)은 SystemUI를 중단시키므로 SystemUI의 SIM 목록에서 뺌(반복 충돌로 다른 후킹이 멈춰도 유지). "Hey Google" 녹음이 통화 마이크를 막으므로 전화가 울리거나 통화하는 동안 `system_server`에서 쉬게 하고 끝나면 되살림. 부팅 뒤 첫 녹음은 잡음이 낄 수 있어 OPPO 호출어 엔진이 켜지기 전인 3초 뒤 한 번 닫았다 엶. 벨소리가 통화 모드보다 먼저 오므로 통화 소리는 녹음이 멈춘 뒤에 엶. 통화 기록에서 다시 걸 때 "iPhone 통화 기록"으로 오인해 뜨는 회선 선택 창과 원본 기기 연결 중 뜨는 통신사 미연결 토스트를 Telecom에서 막고, `com.android.incallui`의 "iPhone" 통화 문구 4종을 원본 기기 통화 시 "휴대전화"로 바꿈. 진짜 OPPO 통신 공유가 없을 때 전화 앱과 메시지·통보 두 탭의 배너를 각 탭에 맞게 갱신. 대화 목록은 미리보기 글자색의 반투명 효과를 이모지에만 해제. 메시지 앱의 문자 발신은 블루투스 MAP Client로 연결 |
| 내 기기, Bluetooth 설정 | `DevicePictureHooks` | 기기 이미지와 아이콘 |
| 설정 | `GlobalHooks.installSettings`, `installSettingsSearch` | Google 서비스 항목과 설정 검색 결과 |
| 설정 | `SettingsPageHooks` | 시스템 및 업데이트 맨 위의 Spectrum 카드와 그 안의 화면. 항목과 상태는 `SettingsProvider`(시스템 UID만 호출 가능, `reboot`만 SystemUI에도 허용)에서 받고, 목록은 `SettingsRows`에 있음 |
| 테마 스토어 | `ThemeStoreHooks` | 해외 스토어, 지역, 서명, 체험 확인 |
| Breeno Memory | `MindSpaceHooks` | Gemini로 보내기 |
| 도움말 | `HelpHooks` | 글로벌판 화면과 서버 |
| Bluetooth, 설정, Bluetooth 설정 | `BtCodecs`, `libspectrum_bt.so` | SSC·L2HC 등록과 개발자 옵션 목록. |

### 실패할 때의 동작

- `HookEnv.hook`은 후킹 코드에서 예외가 나면 원래 동작으로 돌아갑니다. 호출을 막는 것이 목적인 곳만 `HookEnv.hookBlocking`을 씁니다.
- 한 기능의 설치가 실패해도 다른 기능은 계속 설치합니다.
- SystemUI가 2분 안에 세 번 비정상 종료되면 다음 시작부터 SystemUI에는 후킹하지 않습니다(`CrashGuard`). 횟수는 Android의 종료 기록(`ApplicationExitInfo`)에서 충돌, 네이티브 충돌, 응답 없음, 시작 실패만 셉니다. 강제 종료, `kill -9`, 소프트 재부팅은 세지 않습니다. 개요에서 다시 켜거나 Spectrum을 새로 설치하면 풀립니다. 확인 자체가 실패하면 평소처럼 후킹합니다.
- 런처는 레이아웃 후킹이 빠지면 아이콘이 재배치되므로 이 보호에서 뺐습니다. `system_server`에도 이 보호가 없습니다(확인되지 않은 펌웨어는 예외: 재시작 횟수가 3을 넘으면 후킹하지 않음). 시작할 때 종료 기록을 읽을 수 없고, 소프트 재부팅과 충돌을 확실히 구분할 수 없으며, 후킹을 빼면 재시작·업데이트 보호도 함께 빠지기 때문입니다.
- 테마 스토어처럼 이름이 바뀌는 메서드는 조건에 맞는 것이 정확히 하나일 때만 후킹합니다.

## 설정과 파일

시스템 속성은 재부팅해도 남습니다. 값이 비어 있으면 꺼짐이고, `bt.ssc`와 `bt.l2hc`만 비어 있을 때 켜짐입니다(Bluetooth가 Vector 대상일 때).

| 속성 `persist.spectrum.` | 기능 |
|---|---|
| `rr.<패키지>` | 앱별 주사율 (1~4) |
| `keep.<패키지>`, `bg.push`, `bg.relax`, `bg.services` | 백그라운드 |
| `hideroot`, `hide.<패키지>` | 루팅 숨기기. `hide.*`는 기본 규칙과 다르게 정한 앱만 저장 (`1` 숨김, `0` 보임) |
| `pen.<패키지>`, `penboost` | 펜. `2`는 주사율도 Spectrum이 바꿨다는 뜻 |
| `google.cts`, `google.hold`, `google.delay`, `google.area` | Circle to Search |
| `google.cornerassist`, `google.hotword`, `google.powerkey` | 어시스턴트 호출 |
| `google.guard`, `google.global`, `google.homepage` | 내수용 제한 해제 |
| `google.wakeup` | 전원 버튼 설정의 원래 값 |
| `wakeword` | 화면 꺼짐 "Hey Google" (`1` 등록·켬, `0` 등록·끔, 빈 값 미등록). 설정 파일에 넣지 않음 |
| `bt.ssc`, `bt.l2hc`, `bt.slots` | 코덱과 위치 |
| `bt.phone` | 연동을 허용한 폰의 주소 해시. 설정 파일에 넣지 않음 |
| `netflix` | 표시할 기기 |
| `widgets`, `grid` | 홈 화면 |
| `theme.english`, `theme.region`, `theme.local`, `theme.trial`, `theme.update` | 테마 스토어 |
| `filepicker`, `browser`, `market` | 기본 앱 |
| `earbuds` | 블루투스 기기 이미지 및 아이콘 |
| `power.double`, `power.app` | 전원 버튼 두 번 누르기 |
| `power.menu` | 전원 메뉴에서 소프트 재부팅 |
| `searchbox` | 한국어 보완의 후킹 부분 |
| `entry` | 설정 앱에 Spectrum 표시 |
| `wifi.unlock` | 신뢰 Wi-Fi의 해시. 설정 파일에 넣지 않음 |

왼쪽 페이지만 `Settings.Secure`에 있습니다(`LeftPage`). 순정 스위치 `disable_assistant_screen`이 켜고 끄기, `spectrum_left_page`(`google`, `stock`)가 종류입니다. 예전 속성 `leftpage`는 새 값이 없을 때만 읽습니다. 설정 파일의 형식은 그대로입니다.

| 위치 | 내용 |
|---|---|
| 앱 내부 no-backup 폴더 | 저지연 오디오 정책의 원본, 설정을 가져오기 전 상태 |
| `/data/adb/spectrum-overlays` | 적용 중인 글꼴과 LHDC 목록 |
| `/data/format_unclear/.overlay` | 위 파일의 하드 링크. mount 원본 경로는 모든 앱이 `mountinfo`에서 볼 수 있어 `/data/adb` 대신 이 경로로 mount |
| `/data/user_de/0/com.android.systemui/spectrum_guard` | 반복 종료 보호 상태. 해당 프로세스가 기록 |
| `/data/adb/emulated-soft-reboot.d/spectrum.sh` | KernelSU 소프트 재부팅 준비 스크립트 |
| `android:spectrum.ko.<패키지>` | 한국어 보완 overlay |
| `/data/oplus/os/effecttouch/sys_touch_scene_config.xml` | 펜 앱 목록. `SPECTRUM_PEN` 표시 사이만 사용 |
| ColorOS 설정 `enable_launcher_tools_allapps_entry` | 작업 표시줄 앱 검색 아이콘 |

## 중요 고려 사항

- **읽기 전용 파티션을 고치지 않습니다.** 글꼴과 LHDC는 원본 해시를 확인한 뒤 bind mount하며, 다른 도구가 연결한 파일은 건드리지 않습니다.
- **기기 전체의 신원을 바꾸지 않습니다.** 기기 이름은 Google 앱과 Netflix 프로세스 안에서만 바꿉니다.
- **한국어 overlay의 소유자는 `android`여야 합니다.** 셸이 만든 overlay는 Android가 시작할 때 지웁니다.
- **소프트 재부팅 전에 충돌 기록을 지웁니다.** ColorOS의 `boot_monitor`가 재시작을 충돌로 세어 Play 스토어 업데이트를 지우고, 반복되면 완전 재부팅하기 때문입니다.
- **Vector의 `dex2oat` 연결도 먼저 풉니다.** 남아 있으면 다음 앱 설치가 메모리를 모두 쓰고 커널이 멈춥니다.
- **저장된 값과 동작 중인 상태는 다릅니다.** 화면은 현재 프로세스의 Vector 로그를 읽어 둘을 구분합니다.
