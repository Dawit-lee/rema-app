# 레마 iOS 앱

레마 서버(`https://rema.sarl`)를 `WKWebView`로 보여 주고, 홈 화면 **WidgetKit 위젯(작은·가로·큰)**, **매일 아침 알림**, **말씀 카드 이미지 공유**, **교회 승인 확인**을 제공하는 iOS 앱입니다.

## 구성

| 경로 | 역할 |
| --- | --- |
| `RemaCore/` | 앱과 위젯이 공유하는 로컬 Swift 패키지(`WordStore`, `WordCard`, `BibleBooks`, `ReminderSchedule`, `RemaTheme`). macOS에서 `swift test`로 단위 테스트 가능 |
| `Rema/` | 메인 iOS 앱(`app.rema.ios`). `WKWebView` + `window.RemaApp` 브리지, 아침 알림, 교회 승인 확인, 카드 공유 |
| `RemaWidget/` | WidgetKit 위젯(`app.rema.ios.widget`). 소/중/대 3종, 낮/밤 색표(위젯 A안), iOS 17+ `AppIntent` 아멘 토글(iOS 16은 `rema://amen` 딥링크) |
| `Rema.xcodeproj` | Xcode 프로젝트 (최소 iOS 16.0, App Group `group.app.rema.ios`) |

## 테스트 및 빌드

1. **공통 로직 단위 테스트 (시뮬레이터 불필요)**
   ```bash
   swift test --package-path ios/RemaCore
   ```
2. **iOS 시뮬레이터용 컴파일 빌드**
   ```bash
   xcodebuild -project ios/Rema.xcodeproj -scheme Rema -sdk iphonesimulator CODE_SIGNING_ALLOWED=NO build
   ```
3. **Xcode에서 아이폰/시뮬레이터 실행**
   - `open ios/Rema.xcodeproj`
   - `Rema`와 `RemaWidget` 두 타겟의 **Signing & Capabilities → Team**에 본인 Apple ID(또는 Apple Developer 팀)를 선택합니다.
   - 무료 Apple ID는 App Group 등록에 제한이 있을 수 있으므로, 실기기 테스트 시 Bundle ID(`app.rema.ios`)나 App Group ID(`group.app.rema.ios`)를 본인 팀에 맞게 바꾸면 됩니다(변경 시 `RemaCore/Sources/RemaCore/WordStore.swift`의 `appGroupID`와 두 `.entitlements` 파일을 같이 맞춥니다).
   - 시뮬레이터 실행 시 Xcode → **Settings → Components**에서 **iOS Simulator** 런타임을 먼저 내려받습니다.
