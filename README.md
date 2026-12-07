# 레마 (Rema)

[![CI](https://github.com/Dawit-lee/rema/actions/workflows/ci.yml/badge.svg)](https://github.com/Dawit-lee/rema/actions/workflows/ci.yml)

**교인이 우리 교회 유튜브 주소를 넣으면, 매주 주일 설교를 AI가 받아써 '이번 주 말씀' 카드로 만들고 안드로이드 홈 화면 위젯에 매일 그날의 고백으로 보여주는 앱.** 처음 들어온 교회는 운영자가 공식 채널인지 확인한 뒤 엽니다(앱 0.6부터, [설계](docs/설계_여러_교회.md)).

- **원스토어 정식 출시** — "레마 - 이번 주 말씀 위젯" 0.4, 2026년 11월 판매중 (패키지 `app.rema.android`) · 상품 링크: <!-- TODO: 원스토어 상품 주소 -->(추가 예정)
- 웹: https://rema.sarl

| 앱 홈 (이번 주 말씀 카드) | 홈 화면 위젯 |
| --- | --- |
| <img src="docs/play-store/onestore-screenshot-1-home.png" width="300" alt="이번 주 말씀 카드와 월요일 묵상이 보이는 앱 홈 화면"> | <img src="docs/play-store/onestore-screenshot-2-widget.png" width="300" alt="오늘의 고백과 핵심 문장을 보여주는 홈 화면 위젯"> |

## 구조

```mermaid
flowchart TB
    YT["교회 유튜브 채널"] -- "새 설교 감지 (주일 매시, yt-dlp 목록)" --> Server
    YT -- "설교 음성 (yt-dlp)" --> Mac["집 Mac<br/>launchd · 음성 전달만"]
    Mac -- "음성 올리기" --> Server
    Dev["GitHub main 푸시"] -- "GitHub Actions<br/>테스트 → 빌드 → 교체, 안 뜨면 되돌림" --> Server
    subgraph Server["AWS · Spring Boot (Java 21)"]
        direction TB
        T["받아쓰기<br/>gpt-4o-transcribe"] --> G["말씀 카드 생성<br/>gpt-5.5 구조화 출력"] --> V["성경 본문 대조<br/>ScriptureVerifier"]
    end
    V -- "공식 본문 조회" --> Bible["holybible.or.kr<br/>개역한글"]
    Server --> Tunnel["Cloudflare Tunnel<br/>rema.sarl"]
    Tunnel --> App["안드로이드 앱<br/>(WebView)"]
    Tunnel --> Widget["홈 화면 위젯<br/>(RemoteViews)"]
```

서버는 2026년 11월 19일 집 Mac에서 AWS로 옮겼습니다. 유튜브가 AWS IP의 음성 내려받기를 막아, 음성만 집 Mac이 대신 받아 올립니다.

자세한 구성·처리 흐름·설계 결정은 [ARCHITECTURE.md](ARCHITECTURE.md), 만들면서 겪은 문제와 해결은 [docs/트러블슈팅.md](docs/트러블슈팅.md)에 있습니다.

## 기술 스택

| 영역 | 사용 기술 |
| --- | --- |
| 서버 | Java 21, Spring Boot 4, Thymeleaf, 가상 스레드, `@Scheduled` cron |
| AI | OpenAI `gpt-4o-transcribe`(받아쓰기), `gpt-5.5` 구조화 출력(카드 생성) |
| 아이폰 | SwiftUI, `WKWebView`, WidgetKit 위젯 (출시 전) |
| 안드로이드 | Java, WebView + JS 브리지, `AppWidgetProvider`/`RemoteViews` 위젯, 알림, `ContentProvider` (androidx 없이) |
| 외부 도구 | `yt-dlp`, `ffmpeg` |
| 배포 | AWS(systemd) + Cloudflare Tunnel, GitHub Actions 자동 배포(실패하면 되돌림), 유튜브 음성 전달은 집 Mac(launchd) |
| 빌드·검증 | Gradle 멀티 프로젝트, JUnit, GitHub Actions |

## 핵심 숫자

| 항목 | 값 | 근거 |
| --- | --- | --- |
| 설교 1편(34분) 처리 시간 | 2분 남짓 — 받아쓰기 약 105초 + 카드 생성 약 20초 + 음성 받기 수 초 | [ARCHITECTURE.md §2](ARCHITECTURE.md) |
| 설교 1편 받아쓰기 비용 | 약 $0.2 (300원 안팎). 카드 생성 비용은 별도이며 토큰 수가 서버 로그에 남음 | [docs/출시_로드맵.md](docs/출시_로드맵.md) |
| 사람 손이 가는 일 | 새 교회 신청 승인 한 번. 이후 주일마다 자동 감지·처리 | 아래 "동작 방식" |

## 문서

- 기획서: [레마(Rema) MVP 기획서](https://claude.ai/artifact/MG5L1HNWyRNMwERTG2GjhX)
- 아키텍처: [ARCHITECTURE.md](ARCHITECTURE.md) — 구성 요소, 처리 흐름, 모듈·API·데이터, 설계 결정
- 트러블슈팅: [docs/트러블슈팅.md](docs/트러블슈팅.md) — 실제로 겪은 문제를 문제 → 원인 → 해결 → 배운 점으로 정리
- 원스토어: [docs/원스토어_등록.md](docs/원스토어_등록.md) — 등록비·테스터 요건 없이 가장 빠른 정식 출시
- 플레이스토어: [docs/플레이스토어_등록.md](docs/플레이스토어_등록.md) — 내부 테스트로 빠르게 배포, 서명·선언·스토어 문구
- (옛 구성) 집 Mac 서버: [docs/집_서버_공개하기.md](docs/집_서버_공개하기.md) — 집 Mac + Cloudflare Tunnel, 관리자 비밀번호, 자동 실행. 2026-11-19 AWS로 옮기기 전
- (지금은 안 씀) 정적 배포: [docs/정적_사이트_배포.md](docs/정적_사이트_배포.md) — 공개 화면을 정적 파일로 뽑아 Cloudflare Pages에
- 학습 자료: [docs/study-guide/rema-study-guide.pdf](docs/study-guide/rema-study-guide.pdf) — 이 프로젝트로 배우는 Java 21·Spring Boot·AI API·안드로이드 위젯, 플레이스토어 출시 방법 (원본 HTML도 같은 폴더)

## 동작 방식

0. **교회 신청·승인** — 교인이 앱 첫 화면에 교회 유튜브 주소(채널·영상 모두)를 넣으면 신청이 쌓이고(같은 채널은 한 건), 관리자가 `/admin/churches`에서 공식 채널인지·이단 여부·교회 허락을 확인해 승인·보류·거절·중지합니다. 승인된 교회 수에는 상한(`rema.church-limit`, 기본 10)이 있습니다.
1. **새 설교 감지** — 주일에는 매시 정각, 그리고 서버가 켜질 때 승인된 교회 채널마다 동영상 목록을 확인합니다(그 밖의 날은 교회 관리 화면의 **지금 확인**). 제목에 설교 구분 단어(기본 "목사")가 든 새 영상만 처리하고, 찬양대 영상·쇼츠·같은 설교 재업로드는 건너뜁니다. 생중계는 방송이 끝난 뒤에 처리합니다.
2. **받아쓰기** — 집 Mac이 영상 음성을 받아 서버에 올리면 10분 단위로 나눠 OpenAI `gpt-4o-transcribe`로 받아씁니다. 34분 설교에 약 2분이 걸립니다. `REMA_TRANSCRIBE_ENGINE=LOCAL`이면 서버를 돌리는 Mac의 whisper.cpp로 무료로 받아씁니다(아래 [로컬 받아쓰기](#로컬-받아쓰기-무료)).
3. **말씀 카드** — OpenAI `gpt-5.5`가 핵심 한 문장, 본문 구절, 요약 3줄, 이번 주 적용, 월~토 확정형 고백과 실천, 검토할 부분을 만듭니다.
4. **성경 본문 대조** — 카드의 장절을 해석해 holybible.or.kr의 개역한글 공식 본문으로 인용과 짧은 말씀을 바로잡습니다. 없는 장절은 '검토할 부분'(화면에는 표시하지 않고 카드 데이터에만 저장)에 올립니다.
5. **폰에 표시** — 안드로이드 앱이 우리 교회 카드를 받아 저장하고, 홈 화면 위젯이 그날 요일의 고백을 보여줍니다. 자정이 지나면 다음 요일로 바뀝니다.

## 폴더 구조

| 폴더 | 내용 |
| --- | --- |
| `core/` | 공통 로직: 카드 형식(`WordCard`), 프롬프트(`CardPrompt`), 받아쓰기(`Transcriber`), 카드 생성(`CardGenerator`), 장절 해석(`BibleReference`), 성경 본문(`BibleText`), 본문 대조(`ScriptureVerifier`) |
| `web/` | Spring Boot 서버: 웹 화면, 앱 API, 교회 신청·승인과 채널 감시, APK 내려받기 |
| `android/` | 안드로이드 앱과 홈 화면 위젯 (별도 Gradle 프로젝트) → [android/README.md](android/README.md) |
| `ios/` | 아이폰 앱과 WidgetKit 위젯 (출시 전) → [ios/README.md](ios/README.md) |
| `validation/` | 명령줄 검증 도구와 샘플 → [validation/README.md](validation/README.md) |

## 준비

- JDK 21, `ffmpeg`, `uv` (유튜브 음성 내려받기 `yt-dlp`를 `uvx`로 실행)
- 루트에서 `.env.example`을 `.env`로 복사하고 `OPENAI_API_KEY`를 채웁니다. 받아쓰기와 카드 생성 모두 이 키 하나로 동작합니다. `.env`는 git에 올라가지 않습니다.

```bash
cp .env.example .env
```

### 로컬 받아쓰기 (무료)

OpenAI 대신 이 Mac에서 whisper.cpp(large-v3-turbo, Metal)로 받아씁니다. Apple M4·16GB에서 32분 설교에 약 2분, 비용 0원입니다.

```bash
brew install whisper-cpp
mkdir -p ~/.cache/whisper.cpp && curl -L -o ~/.cache/whisper.cpp/ggml-large-v3-turbo.bin https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo.bin   # 약 1.6GB
```

그다음 `.env`에 `REMA_TRANSCRIBE_ENGINE=LOCAL`을 넣고 서버를 다시 시작합니다. 기본값은 `OPENAI`입니다.
성경 고유명사는 힌트 문장(`Transcriber.LOCAL_PROMPT`)으로 대부분 맞지만, 빨리 말한 책 이름("마태복음"→"마태문", "디모데전서"→"디동연서")은 틀릴 수 있습니다 → [docs/트러블슈팅.md](docs/트러블슈팅.md) 8번.

## 서버 실행 (개발용)

```bash
./gradlew :web:bootRun
```

- 이 Mac에서는 http://localhost:8080
- 운영 서버: https://rema.sarl (AWS, Cloudflare Tunnel). main에 `web/`·`core/`를 푸시하면 [deploy.yml](.github/workflows/deploy.yml)이 테스트하고 배포합니다.
- 유튜브 음성 전달: 집 Mac에서 `scripts/install-youtube-launchd.sh`로 한 번 등록하면 주일 매시 정각에 음성을 기다리는 설교를 찾아 올립니다. Mac이 잠들어 있었다면 깨어날 때 한 번 돕니다.

## 처음 한 번 설정

1. **교회 채널 등록** — 웹의 **교회 채널** 메뉴에서 채널 주소(예: `https://www.youtube.com/@example-church`)를 넣습니다. 구독하면 가장 최근 설교 한 편으로 바로 카드를 만듭니다.
2. **앱 설치** — 폰 Chrome에서 `https://rema.sarl/app`을 열고 `rema.apk`를 내려받아 설치합니다. "이 출처의 앱 설치 허용"이 나오면 Chrome을 허용합니다.
3. **위젯 추가** — 레마 앱 첫 화면의 **위젯 추가** 버튼을 누르고 확인 창에서 추가합니다.

이후로는 매주 새 설교가 올라오면 자동으로 위젯이 바뀝니다. 설교를 직접 넣고 싶을 때는 **말씀 등록**에서 유튜브 링크, 녹음 파일, 메모 중 하나를 넣습니다.

## 설정 (`web/src/main/resources/application.properties`)

| 항목 | 기본값 | 설명 |
| --- | --- | --- |
| `rema.model` | `gpt-5.5` | 카드 생성 모델. `.env`의 `REMA_MODEL`로도 바꿀 수 있음 |
| `rema.effort` | `medium` | 모델의 생각 깊이 (`low`·`medium`·`high`) |
| `rema.bible-version` | `RHV` | 성경 번역본. `RHV` 개역한글(배포 가능), `GAE` 개역개정(대한성서공회 허락 필요) |
| `rema.channel-check-cron` | `0 0 * * * SUN` | 채널 확인 일정(한국 시간). 월요일까지 보려면 `0 0 * * * SUN,MON` |
| `rema.data-dir` | `data` | 데이터 저장 위치 (`web/data`) |
| `rema.site-deploy` | `../scripts/deploy-pages.sh` | 정적 사이트를 내보낸 뒤 부를 배포 명령. 비우면 내보내기만 (`.env`의 `REMA_SITE_DEPLOY`) |

## 데이터 (`web/data/`, git 제외)

| 위치 | 내용 |
| --- | --- |
| `sermons/{id}.json` | 등록한 설교, 처리 상태, 말씀 카드 |
| `work/{id}/` | 내려받은 음성, 받아쓴 원문(`transcript.txt`) 또는 메모(`memo.txt`) |
| `channel.json` | 구독 중인 교회 채널과 확인한 영상 |
| `bible/RHV/{책}-{장}.txt` | 가져온 성경 본문 (한 줄에 한 절) |
| `app/rema.apk` | 폰에 내려줄 안드로이드 앱 |
| `site/` | Cloudflare Pages에 올리는 정적 공개 화면 (카드 완성 때마다 새로 만듦) |

프롬프트를 고친 뒤에는 설교 상세 화면의 **저장된 원문으로 카드 다시 만들기**로 받아쓰기 비용 없이 카드만 새로 만들 수 있습니다.

## 개발

```bash
# 키 없이 도는 테스트 (카드 형식, 장절 해석, 본문 대조 등)
./gradlew test

# 명령줄로 카드 하나 만들기
./gradlew -q :validation:run --args="samples/memo-sample.txt"

# 안드로이드 APK 빌드 후 서버에 올리기
(cd android && ./gradlew assembleDebug) && cp android/app/build/outputs/apk/debug/app-debug.apk web/data/app/rema.apk
```

앱 API: `GET /api/current` — 이번 주 말씀 카드 전체(JSON). 카드가 없으면 204(정적 사이트에서는 파일이 없음).

## 알아둘 점

- **교인은 로그인 없이 봅니다.** 말씀 등록·교회 채널·카드 다시 만들기는 `.env`의 `REMA_ADMIN_PASSWORD`(HTTP Basic)로 막습니다. 비워 두면 이 Mac에서 직접 열 때만 허용됩니다.
- **성경 본문은 개역한글**을 씁니다(저작권 만료로 알려져 배포 가능). 개역개정(`GAE`)으로 바꾸려면 대한성서공회 사용 허락이 필요합니다.
- **유튜브 음성 내려받기**는 약관상 회색지대라 개인 검증용으로만 씁니다. 정식 서비스에서는 교회가 제공하는 녹음 등 정식 경로가 필요합니다.
- 설교 1편 받아쓰기 비용은 OpenAI 엔진 기준 약 $0.2입니다(로컬 엔진은 0원). 카드 생성 토큰 수는 서버 로그에 남습니다.
