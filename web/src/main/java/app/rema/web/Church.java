package app.rema.web;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 레마를 받는 교회 하나. data/churches/{id}.json 으로 저장된다. id는 유튜브 채널 ID(UC…)라
 * 어떤 주소로 신청해도 같은 교회는 한 건이 된다. 바꾸는 곳은 {@link ChurchService}(synchronized) 하나뿐이다.
 */
public class Church {

    public enum Status {
        REQUESTED("신청"), APPROVED("승인"), HELD("보류"), REJECTED("거절"), STOPPED("중지");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public record RecentVideo(String videoId, String title, String publishedAt, String result) {}

    public String id;
    public String url;
    public String name;
    public Long subscribers;
    public Status status = Status.REQUESTED;
    /** 기본 교회(예시교회). `/`와 `/api/current`가 이 교회를 보여 준다 */
    public boolean primary;
    /** 제목에 이 단어가 있는 영상만 설교로 본다 (예: "목사") */
    public String keyword = ChurchService.DEFAULT_KEYWORD;
    public int requestCount;
    public String requestedAt;
    public String decidedAt;
    /** 교회 담당자 연락처 (선택). 승인·거절을 정하면 지운다 */
    public String contact;
    public String adminNote;
    /** 신청 때 읽은 최근 영상 제목 (관리자 확인용) */
    public List<String> recentTitles = new ArrayList<>();
    public String lastCheckedAt;
    public String lastError;
    /** 이미 확인한 영상. 다시 처리하지 않는다 */
    public Set<String> seenVideoIds = new LinkedHashSet<>();
    /** 처리한 설교 제목(정규화). 같은 설교를 다시 올려도 한 번만 처리한다 */
    public Set<String> sermonTitles = new LinkedHashSet<>();
    /** 최근 확인한 영상과 결과 (화면 표시용) */
    public List<RecentVideo> recent = new ArrayList<>();

    /** 카드를 보여 주는 교회. 중지된 교회도 마지막 카드는 그대로 보인다 */
    public boolean showsCards() {
        return status == Status.APPROVED || status == Status.STOPPED;
    }
}
