# 레마 아키텍처

레마는 **서버 하나(집 Mac의 Spring Boot)** 가 설교 감지·받아쓰기·카드 생성·성경 본문 대조를 모두 맡고,
**안드로이드 앱과 위젯** 은 완성된 카드를 받아 보여주기만 하는 구조입니다.
이 문서는 2026년 10월 26일 시제품 기준이며, 정식 출시 때 바뀔 부분은 마지막 절에 정리했습니다.

## 1. 전체 구성

```mermaid
flowchart LR
    subgraph Phone["갤럭시 폰"]
        App["레마 앱<br/>MainActivity (WebView)"]
        Widget["홈 화면 위젯<br/>RemaWidget"]
        Store[("WordStore<br/>SharedPreferences")]
        App -- "위젯 새로 고침" --> Widget
        Widget --- Store
    end

    subgraph Mac["집 Mac · Spring Boot (Java 21)"]
        Web["웹 화면 · API<br/>SermonController · ChannelController · AppApiController"]
        Watch["교회 신청·채널 감시<br/>ChurchService (주일 매시)"]
        Proc["처리 작업<br/>SermonService (가상 스레드)"]
        Core["core<br/>Transcriber · CardGenerator · ScriptureVerifier"]
        Data[("web/data<br/>JSON 파일")]
        Watch --> Proc
        Web --> Proc
        Proc --> Core
        Proc --> Data
        Web --> Data
    end

    Pages["Cloudflare Pages<br/>정적 공개 화면 (rema.sarl)"]
    Web -- "카드 완성 때 내보내기 · wrangler" --> Pages

    subgraph Ext["외부 서비스"]
        YT["유튜브<br/>채널 동영상 목록 · 영상 음성"]
        OAI["OpenAI<br/>gpt-4o-transcribe · gpt-5.5"]
        Bible["holybible.or.kr<br/>개역한글 본문"]
    end

    App -- "rema.sarl" --> Pages
    Widget -- "GET /api/current" --> Pages
    Admin["관리자"] -- "admin.rema.sarl (Tunnel)" --> Web
    Watch -- "yt-dlp 목록" --> YT
    Core -- "yt-dlp" --> YT
    Core --> OAI
    Core --> Bible
```

| 구성 요소 | 하는 일 | 어디에 |
| --- | --- | --- |
| 레마 앱 | 레마 웹 화면을 WebView로 보여줌. 웹에서 부르는 `RemaApp` 브리지로 위젯 추가 요청 | `android/` |
| 홈 화면 위젯 | 저장된 카드로 오늘 요일의 고백·핵심 문장·구절·말씀을 그림 | `android/` |
| 웹 화면·API | 화면(Thymeleaf), 앱 API, APK 내려받기 | `web/` |
| 정적 공개 화면 | 카드가 완성될 때 공개 화면을 파일로 내보내 Cloudflare Pages에 올림. Mac이 꺼져도 `rema.sarl`이 열림 | `web/` → Pages |
| 채널 감시 | 주일 매시 정각·서버 시작 때 채널 동영상 목록을 읽고 새 설교 영상이면 처리 작업에 넘김 | `web/` |
| 처리 작업 | 영상 음성 받기 → 받아쓰기 → 카드 생성 → 본문 대조 → 저장 | `web/` + `core/` |
| core | 외부 서비스 호출과 카드 규칙. 웹과 명령줄 도구가 함께 씀 | `core/` |
| 검증 도구 | 같은 core로 파일 하나를 카드로 만들어 품질을 평가 | `validation/` |

## 2. 매주 자동 처리 흐름

```mermaid
sequenceDiagram
    autonumber
    participant S as ChurchService<br/>(주일 매시, 승인된 교회마다)
    participant Y as 유튜브
    participant P as SermonService<br/>(가상 스레드)
    participant T as Transcriber
    participant G as CardGenerator
    participant V as ScriptureVerifier
    participant D as SermonStore<br/>(web/data)
    participant W as 폰 위젯

    S->>Y: 채널 동영상 탭 목록 (yt-dlp, 최근 15개)
    Y-->>S: 영상 ID · 제목
    Note over S: 쇼츠·제목에 '목사' 없음·같은 제목 재업로드·이미 카드 있음 → 건너뜀
    S->>P: submit(유튜브 주소)
    P->>D: 상태 QUEUED
    P->>Y: yt-dlp로 음성(m4a) 받기
    P->>D: 상태 TRANSCRIBING
    P->>T: ffmpeg로 10분씩 자른 뒤 gpt-4o-transcribe
    T-->>P: 받아쓴 원문 (work/{id}/transcript.txt)
    P->>D: 상태 SUMMARIZING
    P->>G: 원문 + 프롬프트 → gpt-5.5 구조화 출력
    G->>V: 카드의 장절 대조
    V-->>G: 공식 본문으로 바로잡은 카드
    G-->>P: WordCard
    P->>D: 상태 DONE + 카드
    P->>D: StaticSite: 공개 화면을 web/data/site로 내보내고 Cloudflare Pages에 배포
    W->>D: GET /api/current (Pages, 30분마다·앱 열 때·자정)
    D-->>W: 이번 주 카드 (폰에 저장)
```

34분 설교 기준으로 음성 받기 수 초, 받아쓰기 약 105초, 카드 생성 약 20초가 걸립니다.
`rema.transcribe-engine=LOCAL`(환경 변수 `REMA_TRANSCRIBE_ENGINE`)이면 받아쓰기를 OpenAI 대신 이 Mac의 whisper.cpp(large-v3-turbo)로 합니다: ffmpeg로 16kHz wav로 바꾼 뒤 `whisper-cli`에 성경 용어 힌트를 설교 내내 유지해 넘깁니다. 32분 설교에 약 117초(M4·16GB), 비용 0원. 로컬 받아쓰기가 실패하면 다른 단계와 같이 설교가 '실패'로 남습니다.
처리 중 단계는 설교 상세 화면이 3초마다 새로고침해 보여줍니다.

## 3. 모듈과 클래스

### core — 외부 서비스와 카드 규칙

| 클래스 | 역할 |
| --- | --- |
| `WordCard` | 카드 형식(레코드). GPT 구조화 출력의 스키마로도 쓰이고, 형식 점검(`check()`: 핵심 문장 40자, 말씀 50자, 요약 3줄, 월~토 6개, 질문형 고백 금지)을 가짐 |
| `CardPrompt` | 시스템 프롬프트와 사용자 메시지. 메모와 받아쓰기 원문을 구분 |
| `Transcriber` | 받아쓰기(OpenAI `gpt-4o-transcribe` 또는 로컬 whisper.cpp, `rema.transcribe-engine`으로 선택)와 유튜브 음성 받기(`yt-dlp`) |
| `CardGenerator` | OpenAI Responses API로 카드 생성. 결과를 `ScriptureVerifier`에 통과시킴 |
| `BibleReference` | "요한복음 14:6", "로마서 8장 28절", "요일 5:11" 같은 장절 표기 해석, 66권 이름·줄임말 |
| `BibleText` | holybible.or.kr에서 장 단위로 본문을 받아 저장(`bible/{번역본}/{책}-{장}.txt`) |
| `ScriptureVerifier` | 장절을 표준 표기로 바꾸고, 인용 본문을 공식 본문으로, 짧은 말씀을 공식 본문의 가장 비슷한 구간으로 바꿈. 없는 장절은 빼고 '검토할 부분'에 기록 |

### web — Spring Boot 서버

| 클래스 | 역할 |
| --- | --- |
| `RemaWebApplication` | 빈 구성(OpenAI 클라이언트, `BibleText`, `CardGenerator`), 스케줄링 켜기 |
| `SermonController` | 홈·말씀 등록·설교 상세·앱 설치 화면, 카드 다시 만들기 |
| `ChurchController` | 교회 주소 입력 화면(`/start`), 관리자 교회 목록·승인·보류·거절·중지·지금 확인(`/admin/churches`) |
| `AppApiController` | `GET /api/current`(기본 교회), `POST /api/churches`, `GET /api/churches/{id}`, `GET /api/churches/{id}/current`, `GET /app/rema.apk` |
| `SermonService` | 처리 작업. 설교마다 가상 스레드 하나에서 단계별로 진행하고 상태를 저장. 카드가 완성되면 `StaticSite`를 부름 |
| `StaticSite` | 공개 화면을 이 서버에 직접 요청해 `data/site/`에 정적 파일로 쓰고(관리자 메뉴 감춤, 해시 붙은 CSS·SVG, `_headers`), `rema.site-deploy` 명령(`scripts/deploy-pages.sh`, wrangler)으로 Pages에 올림. `POST /site/publish`로 수동 실행 |
| `SermonStore` | 설교 저장소. 메모리 맵 + 설교마다 JSON 파일. 시작할 때 처리 중이던 설교는 실패로 표시 |
| `AmenCounter` | 교회·날짜(한국 시간)별 아멘 수. 숫자만 `amens.json`에 저장(누가·기기·IP 없음) |
| `ChurchService` | 교회 신청(같은 채널은 한 건, 신청 횟수 제한)·관리자 결정·활성 상한, 승인된 교회 채널을 주일 매시·서버 시작 때 확인. 설교 판별 규칙과 중복 방지. 처음 켤 때 옛 `channel.json`을 기본 교회로 옮김 |
| `YoutubeFeed` | yt-dlp로 채널 '동영상' 탭 목록 읽기, 채널 주소에서 채널 ID 찾기 |
| `Sermon`, `Church` | 저장되는 데이터. `Sermon.churchId`가 없으면 기본 교회 설교 |

### android — 앱과 위젯 (별도 Gradle 프로젝트)

| 클래스 | 역할 |
| --- | --- |
| `MainActivity` | 서버 주소의 웹 화면을 WebView로 띄움. 받아 오는 동안 로딩 표시(아이콘+진행 표시), 연결 실패 시 주소 수정 화면. `RemaApp` 브리지: 위젯 확인·추가, 말씀 카드 공유, 아침 알림 켜기·끄기(알림 허용 요청 포함), 앱 버전(`appVersion`), 새로 고침(`refresh`: 화면+위젯 카드). 시스템 뒤로가기 처리 |
| `RemaWidget` | `AppWidgetProvider`. 저장된 카드로 즉시 그린 뒤 서버에서 새 카드를 받아 다시 그림. 하트(아멘) 토글과 서버에 숫자만 올리기, 오늘 우리 교회 아멘 수(큰 위젯은 문장, 작은·가로는 하트 옆 숫자), 자정 알람. 안드로이드 12 이상은 크기별 레이아웃(작게·가로·크게) |
| `WordStore` | 서버 주소, 우리 교회 ID·상태, 마지막 카드 저장, 오늘 요일의 위젯 내용 계산. 0.5 이하에서 올라와 카드가 있으면 교회를 `default`(기본 교회)로 정함 |
| `ChurchCheck` | 우리 교회가 승인 전이면 하루 한 번(그리고 앱을 열 때) 상태를 묻고, 승인되면 알림 한 번 |
| `Reminder` | 매일 아침 알림. 정한 시각(10분 창, 정확한 알람 권한 불필요)에 새 카드를 받아 보고 오늘의 고백을 알림. 주일은 쉼. 재부팅·시간 변경·업데이트 뒤 다시 예약 |
| `CardShare`, `CardImageProvider` | 위젯 큰 화면을 이미지로 그려 공유 창(카톡 등)으로 보냄. 이미지 파일 하나만 읽기 전용으로 내주는 작은 `ContentProvider` (androidx 없이) |
| `WidgetPreviewActivity` | 디버그 빌드 전용. 위젯과 같은 `RemoteViews`를 앱 안에 그려 확인 |

### validation — 명령줄 검증 도구

`GenerateCard`가 메모·원문·녹음 파일 하나로 카드를 만들어 `validation/output/`에 JSON과 Markdown(`CardMarkdown`)으로 남깁니다.
웹과 같은 `core`를 쓰므로 프롬프트 수정 효과를 서버 없이 확인할 수 있습니다.

## 4. API와 화면 주소

| 메서드 | 주소 | 내용 |
| --- | --- | --- |
| GET | `/` | 홈: 이번 주 말씀 카드, 오늘의 묵상, 위젯 미리보기, 등록한 설교 |
| GET | `/new` | 말씀 등록 화면 |
| POST | `/sermons` | 등록 (`youtubeUrl` 또는 `file` 또는 `memo` 중 하나) → 설교 상세로 이동 |
| GET | `/sermons/{id}` | 설교 상세 (처리 중이면 단계 표시, 3초마다 새로고침) |
| POST | `/sermons/{id}/regenerate` | 저장된 원문으로 카드만 다시 만들기 |
| GET | `/start` | 우리 교회 유튜브 주소 입력 (앱 0.6) |
| GET | `/c/{id}` | 교회별 홈. 승인·중지 → 카드, 신청·보류 → 준비 중 안내, 거절 → 지원 안 함 안내. `id`는 채널 ID 또는 `default` |
| GET | `/admin/churches` | 교회 관리: 신청 목록(채널 이름·구독자·최근 영상·신청 수·연락처) |
| POST | `/admin/churches/{id}` | `action`=approve(`keyword`)·hold·reject·stop·check, `note` |
| GET | `/admin/churches/{id}/qr.svg` | 주보용 QR(SVG, 600×800). `https://rema.sarl/c/{id}`를 가리킴. 승인된 교회만, 나머지는 404 |
| GET | `/channel` | `/admin/churches`로 보냄 |
| POST | `/api/churches` | `{url, contact?}` → `{id, name, status}`. 주소가 유튜브가 아니면 400, 신청이 너무 많으면 429 |
| GET | `/api/churches/{id}` | `{id, name, status}` |
| GET | `/api/churches/{id}/current` | 그 교회 이번 주 카드. 승인 전·카드 없음은 204 |
| GET·POST·DELETE | `/api/churches/{id}/amens` | 오늘(한국 시간) 아멘 수 `{date, count}`. POST +1, DELETE -1(0 밑으로 안 내려감). 카드를 보여 주는 교회만, 아니면 404. 0.7 앱 |
| GET | `/app` | 앱 설치 안내 |
| GET | `/app/rema.apk` | APK 내려받기 |
| GET | `/api/current` | 기본 교회(예시교회) 이번 주 카드 전체(JSON). 없으면 204. 0.4·0.5 앱이 씀 |
| POST | `/site/publish` | 공개 화면 내보내기 + Pages 배포 (관리자, `scripts/publish-site.sh`) |

정적 사이트(Pages)에는 기본 교회의 `/`, `/sermons/{id}`(완료된 것만), `/app`, `/privacy`, `/app/rema.apk`, `/api/current`만 있습니다(여러 교회 화면 `/start`·`/c/{id}`·`/api/churches`(아멘 수 포함)는 집 Mac에만 있어, Pages로 옮길 때 다시 정해야 함). 관리자 주소와 POST는 `admin.rema.sarl`(터널)로 집 Mac에 갑니다.
오늘 날짜·요일(월~토 묵상, 주일 안내, 위젯 미리보기 말풍선)은 서버가 아니라 페이지 JS(`fragments.html`의 `today-script`)가 폰 시계로 고릅니다. 한 번 올린 파일이 한 주 내내 맞게 보이도록 하기 위해서입니다.

`/api/current` 응답 예:

```json
{
  "sermonId": "2806445f",
  "createdAt": "2026-10-26T00:23:18.35235+09:00",
  "source": "유튜브 · [예시교회] 왜, 한 길인가? - 홍길동 목사",
  "card": {
    "sermonTitle": "왜 한길인가? 예수의 유일성에 대한 변증",
    "scriptureReferences": ["요한복음 14:6", "사도행전 4:12"],
    "scriptureQuote": "예수께서 이르시되 내가 곧 길이요 진리요 생명이니 나로 말미암지 않고는 아버지께로 올 자가 없느니라",
    "keyVerse": "내가 곧 길이요 진리요 생명이니",
    "keySentence": "예수님만이 구원에 이르는 유일한 길입니다",
    "summary": ["…", "…", "…"],
    "application": "…",
    "dailyMeditations": [
      { "day": "월", "confession": "나는 예수님만이 구원에 이르는 유일한 길이심을 믿습니다.", "action": "…" }
    ],
    "uncertainPoints": ["…"]
  }
}
```

위젯은 이 카드를 통째로 저장하고 요일을 폰에서 계산합니다. 그래서 서버는 요일별 응답을 따로 만들지 않습니다.

## 5. 데이터

모든 데이터는 `web/data/` 아래 파일로 둡니다(git 제외). 시제품 규모(주 1편)에는 DB 없이 충분합니다.

| 위치 | 내용 | 쓰는 곳 |
| --- | --- | --- |
| `sermons/{id}.json` | 설교: 등록 시각, 출처, 상태, 오류, 카드, 모델, 유튜브 영상 ID | `SermonStore` |
| `work/{id}/` | 내려받은 음성, `transcript.txt` 또는 `memo.txt` | `SermonService` |
| `churches/{채널ID}.json` | 교회: 채널 주소·이름·구독자, 상태(신청·승인·보류·거절·중지), 기본 교회 여부, 설교 구분 단어, 신청 수, 담당자 연락처(결정 때 지움), 관리자 메모, 확인한 영상 ID, 처리한 설교 제목, 최근 결과 15개 | `ChurchService` |
| `amens.json` | `{교회 ID: {날짜: 아멘 수}}`. 숫자만 | `AmenCounter` |
| `channel.json` | 여러 교회 전의 단일 채널 구독. 처음 켤 때 기본 교회로 복사만 하고 그대로 둠(되돌리기용) | (읽기만) |
| `bible/RHV/{책}-{장}.txt` | 성경 본문 캐시(한 줄에 한 절) | `BibleText` |
| `app/rema.apk` | 폰에 내려줄 APK | `AppApiController` |
| `site/` | Pages에 올리는 정적 공개 화면. 내보낼 때마다 지우고 새로 만듦 | `StaticSite` |

설교 상태는 `QUEUED → DOWNLOADING → TRANSCRIBING → SUMMARIZING → DONE` 순으로 진행하고, 어느 단계에서든 실패하면 `FAILED`(오류 문구 포함)가 됩니다.
'이번 주 말씀'은 그 교회에서 가장 최근에 `DONE`이 된 설교입니다. 기본 교회 설교는 `churchId` 없이 저장해 옛 버전으로 되돌려도 그대로 읽힙니다.

폰에는 `SharedPreferences`에 서버 주소, 우리 교회 ID·상태, 마지막 카드 JSON, 날짜별 아멘 표시, 오늘 내 아멘을 서버에 올렸는지(날짜), 마지막으로 받은 오늘 아멘 수만 저장합니다.
아멘은 폰이 하루 한 번만 +1을 올리고 취소하면 -1을 올립니다. 서버는 기기를 구분하지 않으므로 남용 방지는 폰의 기억에 맡깁니다. 못 올리면(오프라인) 다음 위젯 새로 고침 때 다시 맞춥니다.

## 6. 동시성과 실패 처리

- **처리 작업:** 설교마다 가상 스레드 하나(`Executors.newVirtualThreadPerTaskExecutor()`). 요청 스레드는 바로 설교 상세로 넘어갑니다.
- **채널 확인:** `@Scheduled` cron(`rema.channel-check-cron`, 기본 주일 매시 정각, 한국 시간)과 서버 시작 때 한 번. 다른 요일은 [지금 확인]으로 수동 확인. `ChurchService`의 공개 메서드는 `synchronized`라 수동 확인과 예약 확인이 겹치지 않습니다.
- **서버 재시작:** 처리 중이던 설교는 시작할 때 `FAILED`("서버가 다시 시작되어 처리가 중단되었습니다")로 바꿉니다. 원문이 저장돼 있으면 카드 다시 만들기로 이어갈 수 있습니다.
- **중복 방지:** 영상 ID(이미 카드가 있으면 건너뜀), 정규화한 설교 제목(교회 이름 머리말·설교자 꼬리말·문장부호 제거), '동영상' 탭만 읽어 쇼츠 제외.
- **성경 본문 실패:** 본문을 못 가져오면 카드는 그대로 두고 '검토할 부분'에 남깁니다. 카드 생성 자체는 실패시키지 않습니다.
- **정적 사이트:** 내보내기·배포가 실패해도 카드는 그대로 저장되고 로그에만 남습니다. Pages에는 직전 배포가 그대로 보이므로 `scripts/publish-site.sh`로 다시 올립니다.
- **폰 쪽:** 서버에 못 붙으면 위젯은 저장된 카드를 그대로 보여주고, 앱은 서버 주소를 고치는 화면을 띄웁니다.

## 7. 주요 설계 결정

| 결정 | 이유 |
| --- | --- |
| 서버·앱 모두 Java 21 | 개발자가 Java에 가장 익숙함. 서버(Spring Boot)·도구(Gradle)·안드로이드 앱을 한 언어로 |
| 앱은 WebView + 위젯만 네이티브 | 화면을 웹 하나로 관리하고, 앱 업데이트 없이 화면을 고칠 수 있음. 위젯은 OS 기능이라 네이티브(`RemoteViews`) |
| 위젯이 카드를 저장하고 요일을 직접 계산 | 서버가 꺼져 있거나 집 밖이어도 한 주 내내 보임 |
| 새 설교 감지는 yt-dlp로 채널 '동영상' 탭 목록 | API 키가 필요 없음. 처음엔 공식 RSS였으나 2026년 11월 404가 나서 바꿈 → [docs/트러블슈팅.md](docs/트러블슈팅.md) |
| 받아쓰기 엔진을 설정으로 선택 (기본 OPENAI) | 교회가 늘어도 받아쓰기 비용이 0이 되게 로컬 whisper.cpp를 쓸 수 있게 하되, 품질 확인 전까지 기본값은 그대로 |
| OpenAI 키 하나 | 받아쓰기와 카드 생성을 한 계정·한 키로 관리 |
| AI는 장절만 정확히, 본문은 공식 사이트에서 | AI가 기억으로 쓴 본문이나 받아쓰기 오류가 카드에 들어가지 않게 |
| 요일별 묵상은 확정형 고백 | 사용자 요청. 질문형이면 형식 점검에서 걸러냄 |
| 공개 화면은 정적 파일로 Cloudflare Pages에 | 카드 생성은 유튜브가 클라우드 IP를 막아 집 Mac에 두고, 보기만 Mac이 꺼져도 되게. 템플릿은 그대로 쓰고 서버가 자기 화면을 받아 저장 |
| DB 대신 JSON 파일 | 주 1편 규모라 충분하고, 파일을 열어 바로 확인할 수 있음 |
| 받아쓴 원문 보관 + 카드 다시 만들기 | 프롬프트를 고칠 때 받아쓰기 비용 없이 다시 확인 |

## 8. 보안과 권한

- **교회 신청 남용 방지:** 유튜브 주소 모양만 받고, IP당 하루 5건(`rema.church-requests-per-day`), 대기 신청 100건(`rema.church-pending-limit`) 상한. 같은 사람의 같은 교회 신청은 하루 1번만 셈. 횟수는 메모리에만 둠.
- **보기는 공개, 바꾸기는 관리자 비밀번호.** `AdminAuthFilter`가 말씀 등록·교회 관리(`/admin/`)·카드 다시 만들기만 HTTP Basic(`REMA_ADMIN_PASSWORD`)으로 막습니다. 비밀번호가 없으면 이 Mac에서 직접 연 요청만 허용합니다(터널 요청은 `Cf-Connecting-Ip`로 구분).
- **키:** 루트 `.env`의 `OPENAI_API_KEY`를 Gradle 실행 태스크가 환경 변수로 넘깁니다. Pages 배포는 `wrangler login`으로 로그인한 계정을 쓰고, 토큰을 쓸 때는 `CLOUDFLARE_API_TOKEN`(권한: Account · Cloudflare Pages · Edit만)을 `.env`에만 둡니다. 코드와 git에는 키가 없습니다.
- **관리자 주소:** Pages로 옮긴 뒤에는 관리자 화면이 `admin.rema.sarl`(터널)에만 있습니다. 정적 사이트에는 관리자 메뉴가 감춰져 있고 POST 주소가 없습니다.
- **앱:** 집 서버(`http://`)에 붙기 위해 평문 HTTP를 허용합니다. WebView의 `RemaApp` 브리지는 위젯 확인·추가, 오늘 카드 공유, 아침 알림 설정, 오늘 아멘 켜고 끄기(0.7)만 할 수 있습니다. 웹은 브리지 함수가 있을 때만 해당 버튼을 보여 줘 옛 앱 버전에서도 깨지지 않습니다. 하단 탭(오늘·지난 말씀·설정)과 당겨서 새로 고침은 웹(`fragments.html`의 header)에 있고 `RemaApp.appVersion`이 있을 때만 켜집니다. 홈(`home.html`)의 구역마다 `data-tab`을 달아 고른 탭의 구역만 보이게 하고(주소의 `#today`·`#past`·`#settings`, 방문 기록에 쌓지 않음), 0.4 앱·일반 브라우저·정적 사이트(브라우저로 볼 때)에서는 탭 없이 긴 한 화면 그대로입니다.
- **콘텐츠 권한:** 성경 본문은 개역한글(저작권 만료로 알려짐, 배포 가능), 유튜브 음성 내려받기는 약관상 회색지대(개인 검증용)입니다.

## 9. 정식 출시 때 바뀔 부분

```mermaid
flowchart LR
    Phone["안드로이드 · iOS 앱<br/>위젯 (WidgetKit 추가)"] -- HTTPS --> Server["클라우드 Spring Boot<br/>(상시 실행)"]
    Server --> DB[("Postgres")]
    Server --> Auth["계정 로그인"]
    Server --> OAI["OpenAI"]
    Server --> Bible["성경 본문<br/>(허락받은 번역본)"]
    Church["교회 제공 녹음<br/>또는 채널 RSS"] --> Server
```

| 지금 | 정식 출시 때 |
| --- | --- |
| 집 Mac에서 카드 생성, 공개 화면은 Cloudflare Pages | 상시 실행 클라우드 + HTTPS |
| JSON 파일 | Postgres (`SermonStore`·`ChurchService` 저장 부분만 교체) |
| 로그인 없음 | 계정 로그인, 사용자·교회별 데이터 분리 |
| yt-dlp로 영상 음성 | 교회가 제공하는 녹음 등 정식 경로 |
| 개역한글 | 같음 (개역개정을 원하면 대한성서공회 허락) |
| 안드로이드만 | iOS 앱과 WidgetKit 위젯 |
| 카드를 바로 위젯에 표시 | 확인·수정 화면을 거쳐 확정 (선택) |
