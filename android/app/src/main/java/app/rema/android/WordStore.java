package app.rema.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * 서버에서 이번 주 말씀 카드를 받아 폰에 저장한다.
 * 위젯은 저장된 카드로 그리므로 집 밖(서버에 못 붙을 때)에서도 한 주 내내 보인다.
 */
final class WordStore {

    private static final String PREFS = "rema";
    private static final String KEY_SERVER = "server_url";
    private static final String KEY_CARD = "card_json";
    private static final String KEY_AMEN_PREFIX = "amen_";
    private static final String KEY_CHURCH = "church_id";
    private static final String KEY_CHURCH_STATUS = "church_status";
    /** 이 폰의 아멘(+1)이 서버에 올라가 있는 날짜. 같은 폰이 하루에 두 번 올리지 않게 폰이 기억한다 */
    private static final String KEY_AMEN_SENT = "amen_sent";
    /** 마지막으로 받은 우리 교회 아멘 수 "날짜 수" */
    private static final String KEY_AMENS = "amens";
    /** 서버에서 기본 교회(예시교회)를 가리키는 이름. 0.5 이하에서 올라온 사용자가 쓴다 */
    static final String DEFAULT_CHURCH = "default";

    /** 위젯 한 장에 필요한 오늘의 내용. bubble은 오늘의 고백 */
    record Today(String bubble, String keySentence, String subtitle, String verse, boolean amen) {}

    private final SharedPreferences prefs;

    WordStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    String serverUrl() {
        String saved = prefs.getString(KEY_SERVER, BuildConfig.SERVER_URL);
        // 예전 버전에서 저장한 http:// 주소는 평문 통신이 막혀 쓸 수 없으니 기본 HTTPS 주소로
        return saved.startsWith("https://") ? saved : BuildConfig.SERVER_URL;
    }

    void setServerUrl(String url) {
        prefs.edit().putString(KEY_SERVER, url.replaceAll("/+$", "")).apply();
    }

    /**
     * 우리 교회 ID(유튜브 채널 ID). 아직 고르지 않았으면 null.
     * 0.5 이하에서 올라와 카드가 저장돼 있으면 그 카드를 주던 기본 교회(예시교회)로 정한다.
     */
    String churchId() {
        String id = prefs.getString(KEY_CHURCH, null);
        if (id == null && prefs.contains(KEY_CARD)) {
            id = DEFAULT_CHURCH;
            prefs.edit().putString(KEY_CHURCH, id).putString(KEY_CHURCH_STATUS, "APPROVED").apply();
        }
        return id;
    }

    /** 마지막으로 확인한 우리 교회 상태 (REQUESTED·APPROVED·HELD·REJECTED·STOPPED) */
    String churchStatus() {
        return prefs.getString(KEY_CHURCH_STATUS, "");
    }

    void setChurchStatus(String status) {
        prefs.edit().putString(KEY_CHURCH_STATUS, status).apply();
    }

    /** 우리 교회를 정한다. 교회가 바뀌면 저장된 카드를 지워 위젯이 다른 교회 카드를 보이지 않게 한다 */
    void setChurch(String id, String status) {
        SharedPreferences.Editor edit = prefs.edit().putString(KEY_CHURCH, id).putString(KEY_CHURCH_STATUS, status);
        if (!id.equals(prefs.getString(KEY_CHURCH, null))) {
            edit.remove(KEY_CARD).remove(KEY_AMENS).remove(KEY_AMEN_SENT);
        }
        edit.apply();
    }

    /** 앱 첫 화면: 우리 교회 홈, 아직 없으면 주소 입력 화면 */
    String homeUrl() {
        String church = churchId();
        return serverUrl() + (church == null ? "/start" : "/c/" + church);
    }

    /** 서버에서 우리 교회 상태를 읽는다. 네트워크 스레드에서. 못 읽으면 null */
    String fetchChurchStatus() {
        String church = churchId();
        if (church == null) {
            return null;
        }
        try {
            String body = get("/api/churches/" + church);
            return body == null ? null : new JSONObject(body).getString("status");
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    /** 서버에서 우리 교회 최신 카드를 받아 저장한다. 네트워크 스레드에서 불러야 한다. 받으면 true. */
    boolean refresh() {
        String church = churchId();
        if (church == null) {
            return false;
        }
        try {
            String body = get("/api/churches/" + church + "/current");
            if (body == null) {
                return false;
            }
            new JSONObject(body); // 형식 확인
            prefs.edit().putString(KEY_CARD, body).apply();
            return true;
        } catch (IOException | JSONException e) {
            return false;
        }
    }

    private String get(String path) throws IOException {
        return request("GET", path);
    }

    /** 200이면 본문, 아니면 null */
    private String request(String method, String path) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(serverUrl() + path).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            if (connection.getResponseCode() != 200) {
                return null;
            }
            return read(connection.getInputStream());
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String read(InputStream in) throws IOException {
        try (in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static String todayKey() {
        return KEY_AMEN_PREFIX + LocalDate.now();
    }

    boolean amenToday() {
        return prefs.getBoolean(todayKey(), false);
    }

    /** 오늘 아멘을 켜거나 끄고 새 상태를 돌려준다. 서버에는 syncAmens()가 올린다 */
    boolean toggleAmen() {
        boolean amen = !amenToday();
        prefs.edit().putBoolean(todayKey(), amen).apply();
        return amen;
    }

    /** 오늘 우리 교회 아멘 수. 오늘 받은 적이 없으면 -1 */
    int amenCount() {
        String[] saved = prefs.getString(KEY_AMENS, "").split(" ");
        return saved.length == 2 && saved[0].equals(LocalDate.now().toString()) ? Integer.parseInt(saved[1]) : -1;
    }

    /**
     * 내 아멘을 서버에 맞추고(숫자만 +1·-1) 오늘 아멘 수를 받는다. 네트워크 스레드에서.
     * 실패하면(오프라인) 조용히 넘어가고, 다음 새로 고침 때 다시 맞춘다. 받으면 true.
     */
    boolean syncAmens() {
        // 위젯 새로 고침과 앱의 하트가 겹쳐도 한 번만 올리게
        synchronized (WordStore.class) {
            return syncAmensLocked();
        }
    }

    private boolean syncAmensLocked() {
        String church = churchId();
        if (church == null) {
            return false;
        }
        String today = LocalDate.now().toString();
        boolean sent = today.equals(prefs.getString(KEY_AMEN_SENT, ""));
        boolean mine = amenToday();
        String path = "/api/churches/" + church + "/amens";
        try {
            String body = request(mine == sent ? "GET" : mine ? "POST" : "DELETE", path);
            if (body == null) {
                return false;
            }
            int count = new JSONObject(body).getInt("count");
            SharedPreferences.Editor edit = prefs.edit().putString(KEY_AMENS, today + " " + count);
            if (mine != sent) {
                edit.putString(KEY_AMEN_SENT, mine ? today : "");
            }
            edit.apply();
            return true;
        } catch (IOException | JSONException e) {
            return false;
        }
    }

    private static String withReference(String reference, String label) {
        return reference.isEmpty() ? label : reference + " · " + label;
    }

    /** 저장된 카드와 오늘 요일로 위젯 내용을 만든다. 카드가 없으면 null. */
    Today today() {
        String json = prefs.getString(KEY_CARD, null);
        if (json == null) {
            return null;
        }
        try {
            JSONObject card = new JSONObject(json).getJSONObject("card");
            JSONArray refs = card.getJSONArray("scriptureReferences");
            String reference = refs.length() > 0 ? refs.getString(0) : "";
            DayOfWeek day = LocalDate.now().getDayOfWeek();
            boolean amen = prefs.getBoolean(todayKey(), false);
            String verse = card.optString("keyVerse", "");

            if (day == DayOfWeek.SUNDAY) {
                return new Today("오늘은 주일이에요. 새 말씀을 기다려요!", card.getString("keySentence"),
                        withReference(reference, "지난 한 주의 말씀"), verse, amen);
            }
            JSONArray meditations = card.getJSONArray("dailyMeditations");
            int index = Math.min(day.getValue() - 1, meditations.length() - 1);
            JSONObject today = meditations.getJSONObject(index);
            // 예전 카드는 질문형(question), 지금은 확정형 고백(confession)
            String confession = today.optString("confession", today.optString("question"));
            return new Today(confession, card.getString("keySentence"),
                    withReference(reference, today.getString("day") + "요일 묵상"), verse, amen);
        } catch (JSONException e) {
            return null;
        }
    }
}
