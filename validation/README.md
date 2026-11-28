# 레마 1단계 검증: 말씀 카드 만들기

"AI가 실제 설교로 쓸 만한 말씀 카드를 만드는가"를 확인하는 명령줄 도구입니다.
설교 메모, 받아쓰기 원문, 녹음 파일을 넣으면 `validation/output/`에 카드(JSON + 읽기 쉬운 Markdown)가 저장됩니다.
받아쓰기, 카드 생성, 성경 본문 대조는 `core/` 모듈을 씁니다(OpenAI 키 하나, 루트 `.env`).
카드의 장절은 holybible.or.kr 개역한글 본문으로 대조되고, 가져온 본문은 `output/bible/`에 저장됩니다.

## 실행 (프로젝트 루트에서)

```bash
# 샘플 메모
./gradlew -q :validation:run --args="samples/memo-sample.txt"

# 받아쓰기 원문(오타·광고 섞인 텍스트)
./gradlew -q :validation:run --args="samples/transcript-sample.txt --kind transcript"

# 녹음 파일 → OpenAI 받아쓰기 → 카드
./gradlew -q :validation:run --args="samples/tts-sermon-sample.m4a"

# 같은 녹음을 이 Mac의 whisper.cpp로 받아쓰기 (받아쓰기는 무료, 모델 준비는 루트 README의 '로컬 받아쓰기')
./gradlew -q :validation:run --args="samples/tts-sermon-sample.m4a --stt local"

# 모델·생각 깊이 비교
./gradlew -q :validation:run --args="samples/memo-sample.txt --model gpt-5.4-mini --effort low"
```

받아쓰기 결과는 `output/<파일명>.<엔진>.transcript.txt`에 저장되고, 다시 실행하면 저장된 것을 씁니다.

## 샘플

`samples/`에는 테스트용으로 지어낸 메모와 받아쓰기 원문, 받아쓰기 원문을 Mac 음성(Yuna)으로 읽힌 녹음이 있습니다.

## 합격 기준 (기획서 1단계 관문)

실제 설교 3편 이상(메모 1편 이상, 녹음 2편 이상)으로 돌려 보고 아래를 체크합니다.

- [ ] 핵심 한 문장이 설교자가 실제로 강조한 메시지와 같다
- [ ] 본문 성경구절이 맞다 (없는 장절은 '검토할 부분'에 자동으로 올라옴)
- [ ] 원문에 없는 내용을 지어내지 않았다
- [ ] 요일별 고백 6개가 확정형이고 서로 다르며, 실천은 그날 실제로 해 볼 만하다
- [ ] 카드를 거의 고치지 않고 확정할 수 있다 (3편 중 2편 이상)
- [ ] 녹음 1편 처리 시간과 비용이 감당할 만하다
