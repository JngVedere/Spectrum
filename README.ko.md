<div align="center">

<img src="docs/images/icon.svg" width="96" height="96" alt="">

# Spectrum

**Beyond Color, It is Spectrum.**

OPPO Pad Mini 중국판을 글로벌판처럼, 또는 그보다 편하게.<br>루팅한 ColorOS 17용 앱입니다.

[APK 받기](https://github.com/JngVedere/Spectrum/releases/latest) · [설치](docs/setup.md) · [사용법](docs/usage.md) · [문제 해결](docs/troubleshooting.md) · [호환성](docs/compatibility.md) · [이슈](https://github.com/JngVedere/Spectrum/issues)

[English](README.md) · **한국어**

</div>

---

- **Google 기능**: Circle to Search, 모서리·전원 버튼 어시스턴트 호출, Google Discover, Google Lens
- **한국어 ColorOS**: 남아 있는 중국어와 영어 문구를 한국어로 바꾸고, OPPO 검색에 Google·Naver·Google Play를 추가
- **기기 조정**: 앱별 주사율, 저지연 오디오, SSC·L2HC 코덱, GPU 최소 클럭, 펜 저지연

> [!IMPORTANT]
> **OPD2515 / Android 17 / `OPD2515_17.0.1.201(CN01)`** 및 **OPD2516 / Android 17 / `OPD2516_17.0.1.200(EX01)`** 에서만 직접 확인했습니다. [다른 펌웨어](docs/compatibility.md)에서도 쓸 수 있지만, 일부 기능이 동작하지 않거나 시스템이 불안정해질 수 있습니다.

> [!NOTE]
> 앱은 한국어와 영어를 지원합니다. 아래에서 연결되는 문서는 영어이며, 앱에 보이는 한국어 이름을 괄호 안에 적었습니다.

## 기능

| 탭 | 할 수 있는 일 |
|---|---|
| [글로벌화](docs/usage.md#globalization-글로벌화) | 한국어 보완, 앱에 글로벌판으로 알리기, Google 앱 보호, 설정 앱의 숨긴 메뉴 |
| [Google](docs/usage.md#google) | Circle to Search, 어시스턴트 호출, Google·Gemini 바로가기 |
| [앱별 설정](docs/usage.md#apps-앱별-설정) | 앱별 주사율, 저지연 오디오, 백그라운드 유지, 루팅 숨기기 |
| [기본 앱](docs/usage.md#default-apps-기본-앱) | Android 파일 선택기, 기본 브라우저, Google Play로 링크 열기 |
| [홈 화면](docs/usage.md#home-screen-홈-화면) | 왼쪽 페이지 선택, 일반 앱 위젯, 10x6까지 레이아웃, 앱 검색 아이콘 |
| [화면 및 테마](docs/usage.md#display-화면-및-테마) | 시스템 글꼴, Netflix HDR, 테마 스토어 |
| [상태 표시줄](docs/usage.md#status-bar-상태-표시줄) | 시계, 배터리 숫자, 네트워크 속도, 아이콘, 알림 캡슐 (Fluid Cloud) |
| [오디오](docs/usage.md#audio-오디오) | 볼륨 키, SSC·L2HC 코덱, LHDC v3 허용 목록, 기기 이미지와 아이콘 |
| [버튼 및 입력](docs/usage.md#input-버튼-및-입력) | 전원 버튼, 세로 화면 분할 보기 제스처, 펜 저지연, 컨트롤러 진동 시험 |
| [성능](docs/usage.md#performance-성능) | GPU 최소 클럭, 백그라운드 유지, Wi-Fi 저지연 |
| [시스템](docs/usage.md#system-시스템) | 루팅 숨기기, 시스템 업데이트 막기, 설정 앱에 표시, 신뢰 Wi-Fi 잠금 해제, 설정 백업 |
| [OpdCTS](docs/usage.md#opdcts) | 독서 모드(흑백), 최대 주사율, 애니메이션, 기기 이름, 앱별 렌더링 해상도, ColorOS 17 상세 설정, 숨은 설정 화면 바로가기, 타일·위젯 안내, 항목별 복원 |
| [개발자 설정](docs/usage.md#developer-개발자-설정) (숨김) | 게임 프레임 보간, 뒷면 두 번 두드리기, 전화 문자 연동 |
| [설정](docs/usage.md#settings-설정) | 언어, 추천 옵션, 삭제 |
| [정보](docs/usage.md#about-정보) | 앱 업데이트, 제보하기, 오픈소스 라이선스 |

## 요구 사항

- OPPO Pad Mini 중국판(OPD2515) 또는 글로벌판(OPD2516), 위에 적은 빌드를 권장
- [Shark-en](https://github.com/kpgc10kai/Shark-en) 같은 루팅 앱으로 얻은 루트 권한. 임시 루트라 완전히 재부팅하면 풀립니다. Spectrum은 루트를 만들지 않습니다.
- 소프트 재부팅 기능이 있는 [KernelSU](https://github.com/tiann/KernelSU)
- [Vector](https://github.com/JingMatrix/Vector)(LSPosed)와 [Zygisk Next](https://github.com/Dr-TSNG/ZygiskNext). 앱에서 이 이름이 붙은 기능에 필요합니다.

Vector와 Zygisk Next가 없어도 시스템 글꼴, 저지연 오디오, LHDC v3 허용 목록, GPU 설정, Wi-Fi 저지연, 시스템 업데이트 막기, 설정 백업, 진동 시험, Google 바로가기는 쓸 수 있습니다. 앱별 주사율은 다음 재부팅까지만 유지됩니다.

## 시작하기

1. [릴리스](https://github.com/JngVedere/Spectrum/releases/latest)의 APK를 설치하고 Spectrum을 엽니다.
2. KernelSU의 슈퍼유저 탭에서 Spectrum을 허용합니다.
3. 개요의 버튼을 따라 합니다. Zygisk Next와 Vector 설치를 안내하고, Vector에서 Spectrum을 켜 줍니다.
4. 원하는 기능을 켭니다. Vector 대상에 추가할 앱이 있으면 물어보며, **수락**하면 추가합니다.
5. **소프트 재부팅**을 누릅니다.

자세한 순서는 [설치](docs/setup.md)에 있습니다.

> [!WARNING]
> 시스템 업데이트가 설치되면 기능을 자동으로 일시 정지하지만, 되지 않는 경우가 있습니다. Spectrum을 지울 때는 설정 탭의 **모두 끄고 삭제**를 쓰세요. [업데이트와 제거](docs/upgrading.md)를 확인하세요.

## 빌드

```sh
./gradlew :app:assembleCodecLab
```

필요한 도구와 검사 방법은 [빌드](docs/building.md)에 있습니다.

## 문서

| 문서 | 내용 |
|---|---|
| [설치](docs/setup.md) | 처음 설치하고 켜는 순서 |
| [사용법](docs/usage.md) | 탭별 기능과 주의할 점 |
| [문제 해결](docs/troubleshooting.md) | 증상별 확인 순서, 오류 메시지 |
| [업데이트와 제거](docs/upgrading.md) | 업데이트·제거 전에 끌 것, 되돌리는 명령 |
| [검증된 환경](docs/hardware.md) | 확인한 앱 버전, 아직 확인하지 않은 것 |
| [구조](docs/architecture.md) | 프로세스, 스크립트, 후킹 목록, 저장 위치 |
| [빌드](docs/building.md) | 도구, 명령, 릴리스 |
| [기여하기](CONTRIBUTING.md) | PR 규칙 |

## 라이선스

`GPL-3.0-only`. 일부 기능은 [Ember](https://github.com/wolfdate25/ember) 코드를 수정해 만들었습니다. 제3자 고지는 [LICENSE.md](LICENSE.md)에 있습니다.
