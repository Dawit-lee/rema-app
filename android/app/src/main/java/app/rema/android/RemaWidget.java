package app.rema.android;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.ArrayMap;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

/**
 * 홈 화면 위젯. 말풍선(오늘의 고백) · 일러스트 · 이번 주 핵심 문장 · 본문과 요일 · 기도손 아멘 버튼.
 * 30분마다(시스템 최소 주기) 그리고 자정 직후에 새로 그린다.
 */
public class RemaWidget extends AppWidgetProvider {

    static final String ACTION_REFRESH = "app.rema.android.REFRESH";
    static final String ACTION_AMEN = "app.rema.android.AMEN";

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        render(context);
        updateThenRender(context, true);
        scheduleMidnight(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (ACTION_AMEN.equals(action)) {
            new WordStore(context).toggleAmen();
            render(context);
            updateThenRender(context, false);
        } else if (ACTION_REFRESH.equals(action)) {
            render(context);
            updateThenRender(context, true);
            scheduleMidnight(context);
        } else {
            super.onReceive(context, intent);
        }
    }

    /** 서버에서 새 카드(card일 때)와 오늘 아멘 수를 받아 다시 그린다. 실패하면 저장된 것 그대로 둔다. */
    private void updateThenRender(Context context, boolean card) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                WordStore store = new WordStore(context);
                boolean changed = card && store.refresh();
                if (store.syncAmens() | changed) {
                    render(context);
                }
            } finally {
                pending.finish();
            }
        }).start();
    }

    /** 앱 화면 등 다른 곳에서 위젯을 새로 고칠 때 */
    static void requestRefresh(Context context) {
        context.sendBroadcast(new Intent(context, RemaWidget.class).setAction(ACTION_REFRESH));
    }

    static void render(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, RemaWidget.class));
        if (ids.length > 0) {
            manager.updateAppWidget(ids, build(context));
        }
    }

    /**
     * 위젯 크기에 맞는 화면. 안드로이드 12 이상은 런처가 크기마다 알맞은 레이아웃을 고른다.
     * shortcut: 11 이하는 큰 레이아웃 하나만 쓴다(크기 변경 콜백 미구현), 11 이하 사용자가 많아지면 onAppWidgetOptionsChanged로 확장.
     */
    static RemoteViews build(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return build(context, R.layout.widget_rema);
        }
        Map<SizeF, RemoteViews> sizes = new ArrayMap<>();
        sizes.put(new SizeF(110, 110), build(context, R.layout.widget_rema_small));
        sizes.put(new SizeF(220, 110), build(context, R.layout.widget_rema_wide));
        sizes.put(new SizeF(220, 260), build(context, R.layout.widget_rema));
        return new RemoteViews(sizes);
    }

    /** 저장된 카드로 주어진 레이아웃의 위젯 화면을 만든다. 레이아웃에 없는 칸은 RemoteViews가 건너뛴다. */
    static RemoteViews build(Context context, int layout) {
        RemoteViews views = new RemoteViews(context.getPackageName(), layout);
        boolean small = layout == R.layout.widget_rema_small;
        int button = small ? R.id.amen_icon : R.id.amen; // 작은 위젯은 글자 없이 기도손만
        WordStore store = new WordStore(context);
        WordStore.Today today = store.today();
        if (today == null) {
            views.setTextViewText(R.id.bubble, "앱을 열어 레마 서버에 연결해 주세요");
            views.setTextViewText(R.id.title, "이번 주 말씀");
            views.setTextViewText(R.id.subtitle, "아직 받은 말씀이 없어요");
            views.setTextViewText(R.id.day, "레마");
            views.setViewVisibility(button, View.GONE);
            views.setViewVisibility(R.id.amens, View.GONE);
        } else {
            views.setTextViewText(R.id.bubble, today.bubble());
            views.setTextViewText(R.id.title, today.keySentence());
            // 작은 위젯은 요일을 위 줄에 따로 두고, 아래 줄은 줄임 장절만 (숫자가 잘리지 않게)
            views.setTextViewText(R.id.day, today.dayLabel());
            views.setTextViewText(R.id.subtitle, small ? today.shortReference() : today.subtitle());
            // 오늘 우리 교회 아멘 수. 큰 위젯은 버튼 글자 안에, 작은 위젯은 기도손 옆 숫자로. 가로 위젯은 제목 자리를 지키려고 뺀다
            int amens = Math.max(store.amenCount(), today.amen() ? 1 : 0); // 못 올라간 내 아멘도 센다
            boolean large = layout == R.layout.widget_rema;
            views.setViewVisibility(button, View.VISIBLE);
            views.setImageViewResource(R.id.amen_icon, today.amen() ? R.drawable.ic_pray_filled : R.drawable.ic_pray_outline);
            views.setTextViewText(R.id.amens, small ? String.valueOf(amens)
                    : large && amens > 0 ? "아멘 · 오늘 " + amens + "명" : "아멘");
            views.setViewVisibility(R.id.amens, small && amens <= 0 ? View.GONE : View.VISIBLE);
            if (!small) {
                views.setInt(R.id.amen, "setBackgroundResource", today.amen() ? R.drawable.amen_on : R.drawable.amen_off);
            }
            views.setContentDescription(button, (today.amen() ? "오늘 아멘 취소" : "오늘 아멘")
                    + (amens > 0 ? ", 오늘 우리 교회 " + amens + "명이 아멘했어요" : ""));
        }

        Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        views.setOnClickPendingIntent(R.id.widget_root,
                PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE));
        Intent amen = new Intent(context, RemaWidget.class).setAction(ACTION_AMEN);
        views.setOnClickPendingIntent(button,
                PendingIntent.getBroadcast(context, 1, amen, PendingIntent.FLAG_IMMUTABLE));
        return views;
    }

    /** 요일이 바뀌면 바로 오늘의 묵상으로 바뀌도록 자정 1분 뒤에 새로 그린다. */
    private static void scheduleMidnight(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        long at = LocalDate.now().plusDays(1).atStartOfDay(ZoneId.systemDefault()).plusMinutes(1)
                .toInstant().toEpochMilli();
        Intent refresh = new Intent(context, RemaWidget.class).setAction(ACTION_REFRESH);
        alarms.set(AlarmManager.RTC, at,
                PendingIntent.getBroadcast(context, 2, refresh, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }
}
