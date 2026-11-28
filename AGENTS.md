# 레마 작업 수칙

- Java 21 + Gradle. 서버 `web/`, 공통 로직 `core/`, 안드로이드 `android/`(별도 Gradle 프로젝트).
- 코드를 바꾸기 전에 `ARCHITECTURE.md`의 해당 절과 관련 파일부터 읽는다.
- 변경 뒤 `./gradlew test`(키 없이 돎). 안드로이드는 `(cd android && ./gradlew assembleDebug)`.
- `.env`, `web/data/`, 업로드 키(`*.jks`)는 읽지도 커밋하지도 않는다.
- 서버가 launchd(`app.rema.server`)로 도는 동안 `./gradlew :web:bootJar`를 돌리지 않는다(실행 중 jar를 덮어써 공개 서버가 깨짐 → `docs/트러블슈팅.md` 3번).
- OpenAI를 부르는 명령(카드 생성·받아쓰기)은 비용이 드니 물어보고 실행한다.
- 출시 계획은 `docs/출시_로드맵.md`, 티켓은 `.scratch/`.
- 모르는 것은 추측하지 말고 질문한다.

## Agent skills

매트 포콕 스킬(mattpocock-skills) 흐름을 따른다.

### Issue tracker

티켓과 스펙은 `.scratch/<기능>/` 아래 로컬 마크다운 파일로 관리한다. See `docs/agents/issue-tracker.md`.

### Triage labels

기본 다섯 가지 역할 이름을 그대로 쓴다 (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`). See `docs/agents/triage-labels.md`.

### Domain docs

single-context: 루트의 `GLOSSARY.md`와 `docs/adr/`. See `docs/agents/domain.md`.
