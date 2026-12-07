package app.rema.android;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** 디버그 빌드 전용. 서버에서 카드를 받아 홈 화면 위젯과 같은 RemoteViews를 크기별로 그린다. */
public class WidgetPreviewActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setGravity(Gravity.CENTER_HORIZONTAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(getColor(R.color.widget_wall));
        scroll.addView(column);
        setContentView(scroll);
        new Thread(() -> {
            WordStore store = new WordStore(this);
            store.refresh();
            store.syncAmens();
            runOnUiThread(() -> {
                // 갤럭시 2x2, 4x2, 4x3 위젯과 비슷한 크기
                add(column, R.layout.widget_rema_small, 170, 170);
                add(column, R.layout.widget_rema_wide, 340, 160);
                add(column, R.layout.widget_rema, 340, 320);
            });
        }).start();
    }

    private void add(LinearLayout column, int layout, int widthDp, int heightDp) {
        float dp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 1, getResources().getDisplayMetrics());
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(Math.round(widthDp * dp), Math.round(heightDp * dp));
        params.topMargin = Math.round(24 * dp);
        column.addView(RemaWidget.build(this, layout).apply(this, column), params);
    }
}
