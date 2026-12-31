<div align="center">

<img src="docs/images/app-icon.png" alt="Tab Quick Panel 아이콘" width="88" />

# Tab Quick Panel

**One UI 9+ 갤럭시 탭용 대화면 듀얼 셰이드 · 8열 퀵패널 Xposed 모듈**

[English](README.md) · **한국어**

<p>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel"><img src="https://img.shields.io/badge/One%20UI-9.0%2B%20(Android%2017)-1428A0?style=for-the-badge&logo=samsung&logoColor=white" alt="One UI 9.0+" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel"><img src="https://img.shields.io/badge/Xposed-LSPosed%20%2F%20Vector-387AFF?style=for-the-badge&logo=android&logoColor=white" alt="LSPosed / Vector" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/releases"><img src="https://img.shields.io/badge/Release-v0.2.4-0EA5E9?style=for-the-badge" alt="Release v0.2.4" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-22C55E?style=for-the-badge" alt="License GPL-3.0" /></a>
</p>

<p>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/stargazers"><img src="https://img.shields.io/github/stars/hyeok-yoo/oneui-tab-quickpanel?style=flat-square&logo=github&color=F59E0B" alt="GitHub Stars" /></a>
  <a href="https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues"><img src="https://img.shields.io/github/issues/hyeok-yoo/oneui-tab-quickpanel?style=flat-square&color=6366F1" alt="GitHub Issues" /></a>
  <img src="https://img.shields.io/badge/Languages-English%20%7C%20%ED%95%9C%EA%B5%AD%EC%96%B4-64748B?style=flat-square" alt="Languages" />
  <a href="https://github.com/sponsors/hyeok-yoo"><img src="https://img.shields.io/badge/Sponsor-GitHub%20Sponsors-EA4AAA?style=flat-square&logo=githubsponsors&logoColor=white" alt="GitHub Sponsors" /></a>
</p>

<p>
  <a href="#적용-전후-비교">전후 비교</a> ·
  <a href="#가로--세로-화면-구분">가로·세로 구분</a> ·
  <a href="#주요-기능">주요 기능</a> ·
  <a href="#지원-환경">지원 환경</a> ·
  <a href="#설치-방법">설치</a> ·
  <a href="#기여-안내">기여</a> ·
  <a href="#개인정보-및-보안">개인정보</a> ·
  <a href="#라이선스">라이선스</a>
</p>

</div>

---

**Tab Quick Panel**은 **One UI 9.0+ (Android 17) 탑재 삼성 갤럭시 탭**의 퀵패널과 알림창을 대화면에 맞게 재구성하는 Xposed 모듈입니다. 어느 쪽에서 내려도 **왼쪽 가로 2열 알림창**과 **오른쪽 8열 퀵패널**을 동시에 표시하며, 순정 One UI 블러·이중 그림자·굿락 QuickStar·세로 밝기/볼륨 슬라이더를 그대로 유지합니다.

---

## 적용 전후 비교

### ❌ 적용 전 — 순정 One UI 9.0 (14.6인치 태블릿)

플래그십 울트라 대화면 태블릿에서도 순정 One UI 9.0은 **스마트폰 비율의 좁은 4열 팝오버**를 그대로 띄웁니다.

- **화면의 70% 이상이 빈 공간으로 낭비** — 퀵패널이 한쪽 끝에 좁은 세로 막대처럼 몰려 표시됩니다.
- **알림과 퀵패널 동시 확인 불가** — 따로 보기 모드에서 알림창과 빠른 설정창을 매번 번갈아 내려야 합니다.
- **가로 전용 배치 편집 불가** — 가로 화면에서도 좁은 세로 4열 배치를 그대로 써야 합니다.
- **산만한 배경 노출** — 작은 팝오버 영역만 블러되고 뒤쪽 홈 화면 위젯·앱이 그대로 노출됩니다.

![순정 One UI 9.0 적용 전](docs/images/en/before-stock.png)

---

### ⚡ 한눈에 보는 변화

| 항목 | 순정 One UI 9.0 | Tab Quick Panel |
| :--- | :--- | :--- |
| **화면 활용도** | 약 25% (좁은 단일 팝오버) | **대칭 여백의 듀얼 카드 전체 화면 구성** |
| **알림 + 퀵패널** | 좌·우 따로 열림 (동시 불가) | **어느 쪽에서 내려도 한 번에 동시 표시** |
| **알림 배치 (가로)** | 좁은 1열 고정 | **순정 분류 기반 가로 2열** (한쪽만 있을 시 자동 1열) |
| **퀵패널 그리드 (가로)** | 좁은 4열 | **넓은 8열 그리드 + 8열 타일 박스** |
| **가로 · 세로 배치 편집** | 세로 4열 강제 공유 | **가로(8열)·세로(4열) 완전 분리 저장 및 별도 편집** |
| **배경 블러** | 팝오버 카드 내부만 블러 | **모서리 잘림 없는 전체 화면 배경 블러** (토글 가능) |
| **세로 슬라이더** | 일부 배치에서 하단 잘림 발생 | **순정 세로 크기 유지 + `SpannableGrid` 잘림 수정** |

---

### ✅ 적용 후 — 듀얼 셰이드 (라이트 모드)

한 번만 내리면 왼쪽에는 **가로 2열 알림 카드**(실시간 활동·대화·일반 알림 좌측 / 진행 중·무음 알림 우측), 오른쪽에는 세로 슬라이더와 확장 미디어 컨트롤을 품은 **8열 퀵패널**이 전체 화면 블러 위에 나란히 열립니다.

![듀얼 셰이드 라이트 모드](docs/images/ko/after-dual-light.png)

### ✅ 적용 후 — 듀얼 셰이드 (다크 모드)

다크 모드, 테마파크, 투명도 줄이기 설정이 양쪽 카드에 일관되게 반영됩니다.

![듀얼 셰이드 다크 모드](docs/images/ko/after-dual-dark.png)

---

## 가로 · 세로 화면 구분

**가로 퀵패널과 세로 퀵패널 배치는 완전히 분리되어 독립 저장됩니다.**

삼성 순정 가로 별도 편집을 활성화해 **가로 8열 배치(`gridTiles_LANDSCAPE`)**와 **세로 4열 배치(`gridTiles_PORTRAIT`)**를 각각 따로 편집할 수 있습니다. 가로 8열을 자유롭게 꾸며도 세로 화면 배치가 흐트러지지 않으며, 모듈을 끄면 원래 순정 세로 배치가 그대로 복원됩니다.

| 항목 | 가로 화면 | 세로 화면 |
| :--- | :--- | :--- |
| **듀얼 셰이드 (좌·우 동시)** | 지원 (좌·우 50 : 50 동일 폭) | 지원 (오른쪽 순정 4열 퀵패널 + 왼쪽 나머지 폭 전체 알림 카드) |
| **퀵패널 그리드** | **8열** (별도 편집·독립 저장) | **순정 4열** (별도 편집·독립 저장) |
| **알림 열 구성** | **2열** (한쪽 열만 있을 때 자동 1열) | 알림 카드 전체 폭 **1열** |
| **타일 박스 · 원형 타일 확대** | 한 줄 8칸 + 원형 타일 `1.2x` 확대 | 순정 4열 비율 유지 |
| **전체 블러 · 마스터 스위치** | 가로·세로 공통 적용 | 가로·세로 공통 적용 |

### 세로 화면 — 듀얼 셰이드

세로 화면에서도 오른쪽은 순정 4열 퀵패널 폭을 유지하고, 왼쪽 남은 영역 전체를 대칭 여백의 알림 카드로 채워 동시에 표시합니다.

<p align="center">
  <img src="docs/images/ko/after-portrait-light.png" alt="듀얼 셰이드 세로 화면" width="640" />
</p>

---

## 태블릿 최적화 네이티브 설정 앱

실시간 미리보기 캔버스, **전체 ON/OFF 마스터 스위치**(순정 복귀), **즉시** / **재시작** 배지 구분, 앱 내 **System UI 재시작** 버튼을 제공합니다.

![설정 화면 라이트 모드](docs/images/ko/settings-light.png)

![설정 화면 다크 모드](docs/images/ko/settings-dark.png)

---

## 주요 기능

- **듀얼 셰이드 동시 표시 (한 번 당김)**
  - 화면 왼쪽·오른쪽 어디서 내려도 알림창(좌)과 퀵패널(우)이 함께 열립니다.
  - 순정 카드와 동일한 블러·이중 그림자·라이트/다크 모드·테마파크·투명도 줄이기 설정을 그대로 따릅니다.
  - 퀵패널 상단의 시계·날짜와 알림 설정·지우기 버튼을 알림 카드 헤더로 깔끔하게 옮깁니다.
  - 잠금화면에서는 순정처럼 알림과 퀵패널이 한쪽씩 열리고(가운데 정렬, 순정 알림 폭), 뒤쪽 전체 화면 블러만 함께 적용됩니다.
- **전체 화면 배경 블러**
  - 양쪽 카드 뒤 화면 전체를 모서리 잘림 없이 블러 처리하며, 설정에서 카드 전용 블러로 즉시 전환할 수 있습니다.
- **가로 2열 알림**
  - 안드로이드·One UI 순정 기준에 따라 알림을 좌우 2열로 배치합니다.
    - **왼쪽 열:** 실시간 활동, 하이라이트, 대화, 일반 알림
    - **오른쪽 열:** 진행 중, 무음 알림
  - 화면 폭이 좁거나 한쪽 열에만 알림이 있을 때는 자동으로 1열로 전환됩니다.
  - 열 상단 카테고리 제목 표시 옵션을 제공합니다(기본 꺼짐).
- **가로 8열 퀵패널 및 별도 편집 (WYSIWYG)**
  - 순정의 좁은 4열 팝오버를 대화면에 맞는 **8열 가로 그리드**로 확장하며, 순정 세로 밝기·볼륨 슬라이더 크기를 그대로 유지합니다.
  - 삼성 순정 가로 별도 편집을 활성화해 가로(8열)와 세로(4열) 배치를 완전히 독립 관리합니다.
  - 타일 박스를 한 줄 10칸에서 8칸으로 넓히고, 상단 헤더 버튼(`1.3x`)과 가로 원형 타일(`1.2x`)을 키워 터치 편의성을 높였습니다.
  - 순정 Compose `SpannableGrid` 높이 계산 버그로 세로 슬라이더 하단이 잘리는 문제를 수정했습니다.
  - 재생 중이 아닐 때도 미디어 플레이어를 설정한 크기로 유지할 수 있습니다(기본 꺼짐, 순정은 폭 4칸 이상이면 한 줄로 줄임).
- **크래시 루프 자동 보호 (세이프 모드)**
  - OS 업데이트 등으로 30초 내 `com.android.systemui`가 4회 이상 재시작되면 모든 훅을 자동으로 건너뜁니다.
  - 모듈을 끄거나 임시루팅이 해제되어도 순정 퀵패널 배치가 정상 유지됩니다.

---

## 지원 환경

| 항목 | 요구 사양 |
| :--- | :--- |
| **기기** | **Galaxy Tab S9 Ultra** (`SM-X910`)에서 개발하고 확인합니다. 다른 One UI 9 태블릿은 가능한 범위에서 지원합니다. 배치 버그는 고치지만, 부드러움은 S9 Ultra에서만 확인합니다 |
| **OS** | Compose 퀵패널이 탑재된 **One UI 9.0+ (Android 17)** |
| **미지원 OS** | One UI 8.0 / 8.5 이하 (View 기반 퀵패널) |
| **Xposed 프레임워크** | LSPosed / Vector (`xposedsharedprefs` 지원, Xposed API 93+) |
| **적용 스코프** | `com.android.systemui` 전용 |
| **지원하지 않음** | 퀵패널을 바꾸거나 라이브 블러를 강제로 켜는 다른 모듈과 함께 쓰는 경우 |
| **필수 순정 설정** | 퀵패널 설정에서 **알림 및 빠른 설정창 따로 보기** 활성화 |

---

## 설치 방법

1. [Releases](https://github.com/hyeok-yoo/oneui-tab-quickpanel/releases)에서 서명된 APK를 받아 설치합니다(또는 아래 소스 빌드).
2. **LSPosed** 또는 **Vector**에서 **Tab Quick Panel** 모듈을 켜고 **시스템 UI**(`com.android.systemui`) 스코프를 확인합니다.
3. **Tab Quick Panel** 앱을 열어 **Xposed 설정 연동 활성** 표시를 확인합니다.
4. 앱 내 **System UI 재시작** 버튼을 누릅니다(또는 기기 재부팅 / `com.android.systemui` 재시작).

### 문제 발생 시 복구
- OS 업데이트 이후 호환성 문제가 생기면 30초 내 4회 재시작 시 **세이프 모드**가 자동으로 동작해 모든 훅을 비활성화합니다.
- 설정 앱 최상단 마스터 스위치를 끄거나 LSPosed/Vector에서 모듈을 끈 뒤 System UI를 재시작하면 즉시 순정 상태로 돌아갑니다.

---

## 소스 빌드

**JDK 17+** 및 **Android SDK (compileSdk 36)**가 필요합니다.

```bash
# 디버그 APK 빌드
./gradlew assembleDebug

# 릴리즈 APK 빌드 (서명 설정 시 자동 서명)
./gradlew assembleRelease
```

### 릴리즈 서명 설정 (선택)

프로젝트 루트에 `.gitignore` 처리된 `keystore.properties` 파일을 두거나:

```properties
storeFile=/path/to/release.jks
storePassword=***
keyAlias=***
keyPassword=***
```

환경 변수(`TABQP_KEYSTORE_PATH`, `TABQP_KEYSTORE_PASSWORD`, `TABQP_KEY_ALIAS`, `TABQP_KEY_PASSWORD`)로 전달할 수 있습니다.

---

## 기여 안내

**버그 제보, 기능 요청, 번역, Pull Request를 환영합니다.**

- **버그 제보:** [이슈 양식](https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues/new/choose)을 채워 주세요. 이슈 하나에 버그 하나만 적어 주세요. 올리기 전에 System UI를 건드리는 다른 모듈을 끄고도 생기는지 확인해 주세요(스크린샷·로그에 개인정보가 포함되지 않도록 주의해 주세요).
- **기능 요청:** [기능 요청 양식](https://github.com/hyeok-yoo/oneui-tab-quickpanel/issues/new/choose)에 기능 하나씩 적어 주세요. 제가 쓰는 태블릿에 맞춰 만드는 개인 프로젝트라 요청을 다 넣지는 못합니다.
- **번역 기여:** `app/src/main/res/values-<언어코드>/strings.xml` 추가·개선 PR을 언제든 환영합니다.
- **Pull Request:** 큰 레이아웃 변경이나 새 훅 추가는 먼저 Issue로 방향을 공유해 주시면 더 수월하게 반영할 수 있습니다. 가능한 한 불필요한 외부 Gradle 의존성 추가는 지양해 주세요.

---

## 개인정보 및 보안

- **100% 오프라인 · 권한 0개:** `INTERNET`을 포함한 어떠한 Android 권한도 요구하지 않으며, 분석·추적 SDK가 전혀 없고 알림 내용을 저장하거나 외부로 전송하지 않습니다.
- **최소 루트 사용:** 루트(`su`)는 사용자가 앱 내 **System UI 재시작** 버튼을 직접 눌러 확인한 경우에만 `com.android.systemui` 재시작 용도로 실행됩니다.
- 자세한 내용은 [개인정보 처리방침(PRIVACY.md)](PRIVACY.md)을 참고해 주세요.

---

## 후원

**Tab Quick Panel**이 도움이 되셨다면 리포지토리에 Star를 눌러 주시거나 GitHub Sponsors를 통해 지속적인 One UI 업데이트 대응을 후원해 주실 수 있습니다.

<a href="https://github.com/sponsors/hyeok-yoo">
  <img src="https://img.shields.io/badge/Sponsor%20on%20GitHub-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white" alt="GitHub Sponsors" />
</a>

---

## 라이선스

Copyright © 2026 **Hyeok Yoo**.

**[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**에 따라 배포됩니다. 자유롭게 사용·학습·수정·기여할 수 있으며, 수정본이나 파생 저작물을 재배포할 경우 원저작자 표시와 함께 **전체 소스를 GPL-3.0으로 공개**해야 합니다. GPL-3.0 의무를 따르지 않는 비공개·독점 소프트웨어에 본 코드를 무단 포함하는 행위는 금지됩니다.

---

## 면책 및 상표 고지

본 프로젝트는 삼성전자와 무관한 비공식 독립 오픈소스 프로젝트입니다. *Samsung*, *Galaxy Tab*, *One UI*, *Good Lock*, *QuickStar*는 삼성전자(주)의 상표입니다. Xposed를 통한 System UI 수정의 책임은 사용자 본인에게 있으며, 본 소프트웨어는 GPL-3.0에 따라 어떠한 보증도 없이 *"있는 그대로(AS IS)"* 제공됩니다.
