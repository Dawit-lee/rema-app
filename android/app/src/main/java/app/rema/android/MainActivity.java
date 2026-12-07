package app.rema.android;

import android.app.Activity;
import android.Manifest;
import android.appwidget.AppWidgetManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.graphics.Insets;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/**
 * 앱 화면은 레마 웹(이번 주 말씀, 말씀 등록, 교회 채널)을 그대로 보여준다.
 * 서버에 못 붙으면 주소를 고칠 수 있는 화면을 띄운다.
 */
public class MainActivity extends Activity {

    private WordStore store;
    private WebView web;
    private View offline;
    private View loading;
    private EditText serverInput;
    private OnBackInvokedCallback backCallback;
    /** 알림 허용을 묻는 동안 기다리는 알림 시각 */
    private String pendingReminderTime;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // 안드로이드 15 이상은 화면이 시스템 막대 밑까지 그려지고 adjustResize도 듣지 않는다.
            // 상태 막대·내비게이션 막대·키보드 높이만큼 안쪽 여백을 줘서 입력 칸과 버튼이 키보드에 가리지 않게 한다
            View root = ((ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return WindowInsets.CONSUMED;
            });
        }
        store = new WordStore(this);
        web = findViewById(R.id.web);
        offline = findViewById(R.id.offline);
        loading = findViewById(R.id.loading);
        serverInput = findViewById(R.id.server_input);
        Button retry = findViewById(R.id.retry);

        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        // 끝에서 당길 때 화면이 늘어나며 하단 탭까지 같이 움직이지 않게
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new AppBridge(), "RemaApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                updateBackHandling();
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                webTab = ""; // 새 화면이 탭을 다시 알려 준다
                updateBackHandling();
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                loading.setVisibility(View.GONE);
            }

            // mailto:·tel: 같은 주소는 WebView가 못 열어 「인터넷에 연결되지 않았어요」가 떴다. 메일 앱 등으로 넘긴다
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String scheme = request.getUrl().getScheme();
                if ("http".equals(scheme) || "https".equals(scheme)) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl()));
                } catch (ActivityNotFoundException e) {
                    android.widget.Toast.makeText(MainActivity.this, "이 주소를 열 앱이 없어요.", android.widget.Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showOffline();
                }
            }
        });

        retry.setOnClickListener(v -> {
            if (BuildConfig.DEBUG) {
                store.setServerUrl(serverInput.getText().toString().trim());
            }
            load();
        });
        load();
        Reminder.schedule(this);
        ChurchCheck.schedule(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 앱을 열 때마다 위젯도 최신 카드로
        RemaWidget.requestRefresh(this);
        // 화면을 띄운 뒤 교회 상태가 바뀌었으면(승인 알림을 누르고 돌아옴 등) 새 화면으로
        if (loadedStatus != null && !loadedStatus.equals(store.churchStatus())) {
            load();
        }
        // 우리 교회 승인을 기다리는 중이면 열 때마다 확인하고, 승인됐으면 카드 화면으로
        if (ChurchCheck.waiting(store.churchStatus())) {
            new Thread(() -> {
                if (ChurchCheck.check(this)) {
                    runOnUiThread(this::load);
                }
            }).start();
        }
    }

    /**
     * 레마 웹 화면에서 부르는 앱 기능. 웹은 window.RemaApp이 있을 때만 버튼을 보여준다.
     */
    private final class AppBridge {

        /** 홈 화면에 레마 위젯이 하나라도 있으면 true */
        @JavascriptInterface
        public boolean hasWidget() {
            return AppWidgetManager.getInstance(MainActivity.this)
                    .getAppWidgetIds(new ComponentName(MainActivity.this, RemaWidget.class)).length > 0;
        }

        /** 런처에 위젯을 홈 화면에 놓아 달라고 요청한다. 사용자가 확인 창에서 "추가"를 누르면 놓인다. */
        @JavascriptInterface
        public boolean pinWidget() {
            AppWidgetManager manager = AppWidgetManager.getInstance(MainActivity.this);
            if (!manager.isRequestPinAppWidgetSupported()) {
                return false;
            }
            runOnUiThread(() -> manager.requestPinAppWidget(
                    new ComponentName(MainActivity.this, RemaWidget.class), null, null));
            return true;
        }

        /** 앱 버전 이름. 웹은 이 함수가 있을 때만 앱 메뉴(☰)와 당겨서 새로 고침을 켠다 */
        @JavascriptInterface
        public String appVersion() {
            return BuildConfig.VERSION_NAME;
        }

        /** 새로 고침(메뉴·당겨서): 지금 화면과 위젯 카드를 다시 받는다 */
        @JavascriptInterface
        public void refresh() {
            runOnUiThread(() -> {
                RemaWidget.requestRefresh(MainActivity.this);
                web.reload();
            });
        }

        /** 우리 교회 ID. 아직 고르지 않았으면 빈 문자열. 웹은 이 값으로 탭 주소(/c/{id})를 만든다 */
        @JavascriptInterface
        public String churchId() {
            String id = store.churchId();
            return id == null ? "" : id;
        }

        /**
         * 주소 입력 화면에서 신청한 교회를 우리 교회로 정한다. 승인 전이면 승인 알림을 위해 알림 허용을 묻고
         * 하루 한 번 확인을 예약한다. 위젯·아침 알림·카드 공유는 이제 이 교회 카드를 쓴다.
         */
        @JavascriptInterface
        public void setChurch(String id, String status) {
            if (id == null || !id.matches("[\\w-]{1,64}")) {
                return;
            }
            store.setChurch(id, status == null ? "" : status);
            loadedStatus = store.churchStatus(); // 웹이 곧 이 교회 화면으로 넘어간다
            ChurchCheck.schedule(MainActivity.this);
            RemaWidget.requestRefresh(MainActivity.this);
            if (ChurchCheck.waiting(status) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                runOnUiThread(() -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 2));
            }
        }

        /** 홈 탭이 바뀔 때 웹이 부른다. 뒤로가기가 다른 탭에서 오늘 탭으로 돌아가게 한다 */
        @JavascriptInterface
        public void setTab(String tab) {
            webTab = tab == null ? "" : tab;
            runOnUiThread(MainActivity.this::updateBackHandling);
        }

        /** 클립보드의 글(주소 입력 화면의 [붙여넣기]). 없거나 못 읽으면 빈 문자열. 사용자가 버튼을 누를 때만 부른다 */
        @JavascriptInterface
        public String clipboardText() {
            FutureTask<String> read = new FutureTask<>(() -> {
                ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
                if (clip == null || clip.getItemCount() == 0) {
                    return "";
                }
                CharSequence text = clip.getItemAt(0).coerceToText(MainActivity.this);
                return text == null ? "" : text.toString().strip();
            });
            runOnUiThread(read); // 클립보드는 화면 스레드에서 읽는다
            try {
                return read.get(2, TimeUnit.SECONDS);
            } catch (Exception e) {
                return "";
            }
        }

        /** 오늘 아멘했으면 true. 웹은 toggleAmen이 있을 때(0.7 이상)만 오늘 탭에 아멘을 보여 준다 */
        @JavascriptInterface
        public boolean amenToday() {
            return store.amenToday();
        }

        /** 위젯 기도손과 같은 오늘 아멘을 켜거나 끄고 새 상태를 돌려준다. 서버에는 숫자만 올린다(오프라인이면 다음에) */
        @JavascriptInterface
        public boolean toggleAmen() {
            boolean amen = store.toggleAmen();
            RemaWidget.render(MainActivity.this);
            new Thread(() -> {
                if (store.syncAmens()) {
                    RemaWidget.render(MainActivity.this);
                }
            }).start();
            return amen;
        }

        /** 오늘의 말씀 카드를 이미지로 만들어 공유 창을 연다 */
        @JavascriptInterface
        public void shareToday() {
            runOnUiThread(() -> CardShare.share(MainActivity.this));
        }

        /** 아침 알림 시각 "HH:mm". 꺼져 있으면 빈 문자열 */
        @JavascriptInterface
        public String reminderTime() {
            return Reminder.time(MainActivity.this);
        }

        /**
         * 아침 알림을 켜거나(시각) 끈다(빈 문자열). "ok", 알림 허용을 묻는 중이면 "asking", 잘못된 시각이면 "invalid".
         * 허용 창의 답은 웹의 window.remaReminderChanged()로 알려 준다.
         */
        @JavascriptInterface
        public String setReminder(String time) {
            if (!time.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                pendingReminderTime = time;
                runOnUiThread(() -> requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 1));
                return "asking";
            }
            return Reminder.setTime(MainActivity.this, time) ? "ok" : "invalid";
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != 1 || pendingReminderTime == null) {
            return;
        }
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        Reminder.setTime(this, granted ? pendingReminderTime : "");
        pendingReminderTime = null;
        web.evaluateJavascript("window.remaReminderChanged && window.remaReminderChanged(" + granted + ")", null);
    }

    /**
     * 홈에서 보고 있는 탭(today·past·settings, 홈이 아니면 빈 문자열). 웹이 RemaApp.setTab으로 알려 준다.
     * 탭 전환은 방문 기록에 쌓지 않고(location.replace) WebView 주소에도 #이 반영되지 않아서 웹에 묻는다.
     */
    private volatile String webTab = "";

    private boolean onOtherTab() {
        return "past".equals(webTab) || "settings".equals(webTab);
    }

    /** 웹 안에서 뒤로 갈 곳: 이전 화면, 없으면 다른 탭에서 오늘 탭으로 */
    private boolean canGoBackInWeb() {
        return web.getVisibility() == View.VISIBLE && (web.canGoBack() || onOtherTab());
    }

    private void goBackInWeb() {
        if (web.canGoBack()) {
            web.goBack();
        } else {
            web.evaluateJavascript("location.replace('#today')", null);
        }
    }

    /**
     * 시스템 뒤로가기(predictive back): 웹 안에서 뒤로 갈 곳이 있을 때만 가로채고,
     * 오늘 탭에서는 시스템에 맡겨 앱을 닫는다.
     */
    private void updateBackHandling() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        boolean wanted = canGoBackInWeb();
        OnBackInvokedDispatcher dispatcher = getOnBackInvokedDispatcher();
        if (wanted && backCallback == null) {
            backCallback = this::goBackInWeb;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } else if (!wanted && backCallback != null) {
            dispatcher.unregisterOnBackInvokedCallback(backCallback);
            backCallback = null;
        }
    }

    /** 지금 화면을 띄울 때의 우리 교회 상태 */
    private volatile String loadedStatus;

    private void load() {
        loadedStatus = store.churchStatus();
        offline.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        loading.setVisibility(View.VISIBLE);
        web.loadUrl(store.homeUrl());
    }

    private void showOffline() {
        web.setVisibility(View.GONE);
        loading.setVisibility(View.GONE);
        offline.setVisibility(View.VISIBLE);
        if (BuildConfig.DEBUG) { // 시험 서버로 바꿀 때만. 출시 빌드에는 주소 칸이 없다
            serverInput.setText(store.serverUrl());
            serverInput.setVisibility(View.VISIBLE);
        }
        updateBackHandling();
    }

    // Android 12 이하
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (canGoBackInWeb()) {
            goBackInWeb();
        } else {
            super.onBackPressed();
        }
    }
}
