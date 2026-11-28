package app.rema.web;

import app.rema.core.WordCard;

/**
 * 등록된 설교 한 편과 처리 상태. data/sermons/{id}.json 으로 저장된다.
 * createdAt은 ISO-8601 문자열(서울 시간)로 둔다. videoId는 유튜브로 등록했을 때만 있다.
 * churchId가 없으면(여러 교회 전 설교·관리자가 직접 등록한 설교) 기본 교회 것이다.
 */
public record Sermon(
        String id,
        String createdAt,
        String source,
        Status status,
        String error,
        WordCard card,
        String model,
        String videoId,
        String churchId) {

    public enum Status {
        QUEUED("대기 중"),
        DOWNLOADING("영상에서 음성을 내려받는 중"),
        TRANSCRIBING("설교를 받아쓰는 중"),
        SUMMARIZING("말씀 카드를 만드는 중"),
        DONE("완료"),
        FAILED("실패");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public boolean inProgress() {
            return this != DONE && this != FAILED;
        }
    }

    public Sermon withStatus(Status next) {
        return new Sermon(id, createdAt, source, next, error, card, model, videoId, churchId);
    }

    public Sermon done(WordCard result, String servedBy) {
        return new Sermon(id, createdAt, source, Status.DONE, null, result, servedBy, videoId, churchId);
    }

    public Sermon failed(String message) {
        return new Sermon(id, createdAt, source, Status.FAILED, message, card, model, videoId, churchId);
    }
}
