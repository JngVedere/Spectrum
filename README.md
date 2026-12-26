# Spectrum

OPPO Pad Mini 중국판을 글로벌판처럼, 또는 그보다 편하게 쓰기 위한 루트 앱입니다.

- **Google 기능**: Circle to Search, 모서리·전원 버튼 어시스턴트 호출, Google Discover, Google Lens
- **한국어 ColorOS**: 남아 있는 중국어와 영어 문구를 한국어로 바꾸고, OPPO 검색에 Google·Naver·Google Play를 추가
- **기기 조정**: 앱별 주사율, 저지연 오디오, SSC·L2HC 코덱, GPU 최소 클럭, 펜 저지연

[설치](docs/setup.md) · [사용법](docs/usage.md) · [문제 해결](docs/troubleshooting.md) · [호환성](docs/compatibility.md)

> [!IMPORTANT]
> **OPD2515 / Android 17 / `OPD2515_17.0.1.201(CN01)`** 에서만 직접 확인했습니다. [다른 펌웨어](docs/compatibility.md)에서도 쓸 수 있지만, 일부 기능이 동작하지 않거나 시스템이 불안정해질 수 있습니다.

## 기능

| 탭 | 할 수 있는 일 |
|---|---|
| [글로벌화](docs/usage.md#글로벌화) | 한국어 보완, 앱에 글로벌판으로 알리기, Google 앱 보호 |
| [Google](docs/usage.md#google) | Circle to Search, 어시스턴트 호출, Google·Gemini 바로가기 |
| [앱별 설정](docs/usage.md#앱별-설정) | 앱별 주사율, 저지연 오디오, 백그라운드 유지, 루팅 숨기기 |
| [기본 앱](docs/usage.md#기본-앱) | Android 파일 선택기, 기본 브라우저, Google Play로 링크 열기 |
| [홈 화면](docs/usage.md#홈-화면) | 왼쪽 페이지 선택, 일반 앱 위젯, 10x6까지 레이아웃, 앱 검색 아이콘 |
| [화면 및 테마](docs/usage.md#화면-및-테마) | 시스템 글꼴, Netflix HDR, 테마 스토어 |
| [오디오](docs/usage.md#오디오) | 볼륨 키, SSC·L2HC 코덱, LHDC v3 허용 목록, 전화 문자 연동, 기기 이미지와 아이콘 |
| [버튼 및 입력](docs/usage.md#버튼-및-입력) | 전원 버튼, 펜 저지연, 컨트롤러 진동 시험 |
| [성능](docs/usage.md#성능) | GPU 최소 클럭, 백그라운드 유지, Wi-Fi 저지연 |
| [시스템](docs/usage.md#시스템) | 루팅 숨기기, 시스템 업데이트 막기, 설정 앱에 표시, 신뢰 Wi-Fi 잠금 해제, 설정 백업 |
| [설정](docs/usage.md#설정) | 앱 업데이트, 오픈소스 라이선스 |

## 요구 사항

- OPPO Pad Mini 중국판(OPD2515), 위에 적은 빌드를 권장
- 이미 확보한 루트 권한. Spectrum은 루트를 만들지 않습니다.
- 소프트 재부팅 기능이 있는 KernelSU
- Vector(LSPosed)와 Zygisk Next. `codecLab` 빌드의 후킹 기능에 필요합니다.

### 빌드가 두 가지인 이유

| | 일반(`debug`) | `codecLab` |
|---|---|---|
| 필요한 것 | 루트 | 루트 + Vector |
| 들어 있는 기능 | 주사율, 글꼴, 저지연 오디오, 볼륨 키, LHDC 목록, 코덱 확인, Google 바로가기, Wi-Fi, GPU, 진동 시험 | 전체 |

두 빌드는 패키지 ID(`dev.opd.spectrum`)가 같아 함께 설치할 수 없습니다. 이 문서는 `codecLab`을 기준으로 설명합니다.

## 시작하기

1. [릴리스](https://github.com/JngVedere/Spectrum/releases/latest)의 APK를 설치하고 Spectrum을 엽니다.
2. 루트 권한 요청을 허용합니다.
3. Vector 관리자에서 Spectrum 모듈을 켭니다.
4. 원하는 기능을 켭니다. Vector 대상에 추가할 앱이 있으면 물어보며, **수락**하면 추가합니다.
5. **소프트 재부팅**을 누릅니다.

자세한 순서는 [설치](docs/setup.md)에 있습니다.

> [!WARNING]
> 시스템 업데이트가 설치되면 기능을 자동으로 일시 정지하지만, 되지 않는 경우가 있습니다. Spectrum을 지울 때는 일부 기능을 먼저 직접 꺼야 합니다. [업데이트와 제거](docs/upgrading.md)를 확인하세요.

## 빌드

```sh
./gradlew :app:assembleDebug      # 일반
./gradlew :app:assembleCodecLab   # Vector 모듈 포함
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
