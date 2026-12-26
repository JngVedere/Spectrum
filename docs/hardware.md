# 검증된 환경

[← README](../README.md)

2026-12-26 기준입니다. 앱 버전의 전체 목록은 [`apps.json`](../app/src/main/assets/apps.json), 기능별 앱은 [`features.json`](../app/src/main/assets/features.json)에 있습니다.

## 기기

| 항목 | 값 |
|---|---|
| 모델 | OPPO Pad Mini 중국판, OPD2515 |
| 칩 | SM8845P |
| 빌드 | `OPD2515_17.0.1.201(CN01)`, Android 17 (API 37) |
| 언어 | 한국어 (`ko-KR`) |

다른 빌드도 Android 17이면 쓸 수 있지만 일부 기능은 동작하지 않을 수 있습니다. 다른 ColorOS 기기는 시험하지 않았습니다. 자세한 내용은 [호환성](compatibility.md)에 있습니다.

## 루트 환경

| 구성 | 버전 |
|---|---|
| KernelSU (`ksud`) | 3.3.2 |
| Zygisk Next | 1.5.3 |
| Vector | 2.2 (3120) |

## 앱 버전

아래 기능은 앱 내부 코드에 연결되므로 앱이 업데이트되면 동작하지 않을 수 있습니다. 연결할 위치를 찾지 못하면 대부분 원래 동작을 유지합니다.

| 앱 | 버전 | 관련 기능 |
|---|---|---|
| 홈 화면 `com.android.launcher` | 17.5.5 | 왼쪽 페이지, 레이아웃, 작업 표시줄 아이콘, Circle to Search |
| 위젯 모아보기 `com.coloros.assistantscreen` | 17.0.54 | 앱 위젯, 추천, Lens 버튼 |
| OPPO 검색 `com.heytap.quicksearchbox` | 11.67.4 | 한국어 보완의 검색 기능 |
| AI 검색 `com.oplus.dmp` | 17.21.21 | 한국어 AI 검색 |
| 내 기기 `com.heytap.mydevices` | 17.25.20 | 기기 이미지 |
| Bluetooth 설정 `com.oplus.wirelesssettings` | 17.6.6 | 기기 아이콘, 코덱 목록 |
| 테마 스토어 `com.heytap.themestore` | 17.11.21 | 테마 스토어 스위치 |
| Breeno Memory `com.oplus.aimemory` | 17.7.2 | Gemini로 보내기 |
| 도움말 `com.coloros.operationManual` | 17.20.27 | 글로벌판 화면 |
| 시스템 UI `com.android.systemui` | 17.99.02 | 제스처와 전원 메뉴, 신뢰 Wi-Fi |
| 전화 `com.android.contacts` | 17.31.6 | 전화 문자 연동 |
| 메시지 `com.android.mms` | 17.80.0 | 전화 문자 연동 |
| 통화 화면 `com.android.incallui` | 17.7.15 | 전화 문자 연동 |
| OPPO 호출어 `com.oplus.ovoicemanager.wakeup` | 17.1.260 | 화면 꺼짐 "Hey Google" |
| Netflix `com.netflix.mediaclient` | 9.96.1 | Netflix HDR |
| Google Play 서비스 | 26.49.34 | Quick Share |
| 사진 `com.coloros.gallery3d` | 17.24.84 | 공유 화면의 Quick Share 버튼, Google Lens 버튼 |
| 스마트 사이드바 `com.coloros.smartsidebar` | 17.11.2 | 화면 번역 |
| Google 앱 | 17.84.16 | Circle to Search, Lens, Discover |

## 실기기에서 확인한 것

- **Circle to Search**: 제스처 바를 길게 눌러 열기
- **Discover**: 가로 화면에서 전체 화면 전환, 짧은 스와이프 취소, 스와이프와 홈 키로 복귀, 위젯 모아보기로 원복
- **링크**: OPPO 브라우저를 지정한 링크를 기본 브라우저로 열기, Play 상세·검색 링크 전환과 원복
- **앱에 글로벌판으로 알리기**: Quick Share 활성화와 파일 전송. 켠 상태에서 Widevine L1과 Play Integrity STRONG 유지
- **L2HC**: 지원 이어폰과 48 kHz, 24 bit로 연결
- **해외 테마 스토어**: 홈, 카테고리, 검색, 상세 화면이 영어로 나오는 것, 무료 테마 다운로드, 끈 뒤 중국 스토어로 원복
- **레이아웃**: 일곱 가지 크기 모두 적용
- **앱 위젯**: 추가, 크기 변경(4×1 포함), 추천
- **한국어 보완**: 검색 엔진, Play 결과, 인기 검색어, 결과 탭, Lens, AI 검색의 한국어 답변
- **Netflix HDR**: OnePlus 12로 표시했을 때
- **화면 꺼짐 "Hey Google"**: 화면이 꺼진 상태에서 Gemini 열기
- **전화 문자 연동**: 폰 연결, 패드에서 전화 걸고 받기, 통화 마이크, 연결을 끊은 뒤 정리
- **전원 메뉴의 소프트 재부팅**, **모두 일시 정지 · 다시 켜기**, 가짜 업데이트 신호로 자동 일시 정지
- **설정 백업 · 복원**, 설정 검색의 Google 서비스 항목

## 아직 확인하지 않은 것

| 기능 | 남은 확인 |
|---|---|
| Discover | 세로 화면, 화면 분할, 연결 실패 후 복구 |
| SSC | 실제 Galaxy Buds 연결과 음질 |
| L2HC | 음질 비교 |
| 펜 저지연 | 실제 필기에서 느껴지는 차이 |
| 테마 스토어 | 서명 없는 테마 적용, 해외 스토어에서 받은 테마 적용과 결제 |
| 설정의 Google 서비스 항목 | 세로 화면, 끈 뒤 원복 |
| 전화 문자 연동 | 보낸 문자가 한 번만 보이는지, 이어폰과 함께 쓰기, 오래 연결해 두기 |
| 자동 일시 정지 | 실제 시스템 업데이트 |
| 앱에 글로벌판으로 알리기 | Quick Share 외에 앱별로 달라지는 점, 끈 뒤 Quick Share가 다시 꺼지는지 |

## 바꾸지 않는 것

Play Integrity와 Widevine에 영향을 줄 수 있는 모델, 빌드 지문, 시스템 속성, 읽기 전용 파티션의 파일은 고치지 않습니다. 글꼴과 LHDC 목록은 파일을 고치는 대신 임시로 덮어 연결합니다. 그래도 루트와 Vector 자체의 영향까지 보장하지는 않습니다.
