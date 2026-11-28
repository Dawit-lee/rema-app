# 레마 안드로이드 앱

레마 웹 화면을 보여주는 Java 앱과 홈 화면 위젯입니다. 서버(`web/`)와는 별도의 Gradle 프로젝트입니다.

## 구성

| 파일 | 역할 |
| --- | --- |
| `MainActivity.java` | 레마 웹(`/`)을 WebView로 보여줌. 받아 오는 동안 로딩 표시, 서버에 못 붙으면 서버 주소를 고치는 화면. 웹에서 쓰는 `RemaApp` 브리지(`hasWidget`, `pinWidget`, `shareToday`, `reminderTime`, `setReminder`, `appVersion`, `refresh`) 제공. 하단 탭(오늘·지난 말씀·설정)과 당겨서 새로 고침은 웹 쪽(`web/.../templates/fragments.html`, `home.html`)에 있고 `appVersion`이 있을 때만 보임 |
| `RemaWidget.java` | 홈 화면 위젯. 30분마다, 앱을 열 때, 자정 1분 뒤에 새로 그림. 하트를 누르면 그날 '아멘' 표시 |
| `WordStore.java` | `/api/current`에서 카드를 받아 폰에 저장하고, 오늘 요일의 고백·부제·말씀을 계산 |
| `res/layout/widget_rema.xml` | 위젯 화면 (마미톡형: 말풍선 · 일러스트 · 핵심 문장 · 본문과 요일 · 짧은 말씀 · 하트) |
| `src/debug/.../WidgetPreviewActivity.java` | 디버그 빌드 전용. 위젯과 같은 화면을 앱 안에 그려 에뮬레이터에서 확인 |

위젯은 카드를 폰에 저장해 두고 요일을 폰에서 계산하므로, 서버가 꺼져 있거나 집 밖에 있어도 한 주 내내 보입니다.

## 빌드

Android SDK가 필요합니다(Homebrew `android-commandlinetools`, 경로는 `local.properties`의 `sdk.dir`).

```bash
./gradlew assembleDebug
# 서버에서 내려받을 수 있게 복사
cp app/build/outputs/apk/debug/app-debug.apk ../web/data/app/rema.apk
```

처음 연결할 서버 주소는 빌드할 때 정합니다(기본 `https://rema.sarl`, 집 Mac 서버를 Cloudflare Tunnel로 연결).

```bash
./gradlew assembleDebug -PremaServerUrl=https://다른-주소
```

앱을 고쳤으면 `app/build.gradle.kts`의 `versionCode`를 올려야 폰에서 업데이트로 설치됩니다.

## 에뮬레이터로 확인

```bash
SDK=/opt/homebrew/share/android-commandlinetools
$SDK/emulator/emulator -avd rema_phone -no-window -no-audio &
$SDK/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
$SDK/platform-tools/adb shell am start -n app.rema.android/.WidgetPreviewActivity
$SDK/platform-tools/adb exec-out screencap -p > widget.png
```

다크 모드는 `adb shell cmd uimode night yes`로 바꿔 봅니다.

## 알아둘 점

- HTTPS만 씁니다(평문 HTTP 허용 없음). 예전 버전이 저장한 `http://` 주소는 무시하고 기본 주소를 씁니다.
- 디버그 서명 APK라 Play 프로텍트 경고가 나올 수 있습니다.
