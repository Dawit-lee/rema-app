package app.rema.android;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * 우리 교회가 아직 승인 전(신청·보류)이면 하루 한 번 서버에 상태를 묻고, 승인되면 알림을 한 번 보낸다.
 * 승인(또는 거절)되면 예약을 지운다. 재부팅·앱 업데이트 뒤에는 다시 예약한다.
 */
public class ChurchCheck extends BroadcastReceiver {

    static final String ACTION_CHECK = "app.rema.android.CHURCH_CHECK";
    private static final String CHANNEL = "church";
    private static final int NOTIFICATION_ID = 2;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION_CHECK.equals(intent.getAction())) {
            schedule(context); // 재부팅, 앱 업데이트
            return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                if (check(context)) {
                    notifyApproved(context);
                }
            } finally {
                schedule(context);
                pending.finish();
            }
        }).start();
    }

    static boolean waiting(String status) {
        return "REQUESTED".equals(status) || "HELD".equals(status);
    }

    /**
     * 서버에 우리 교회 상태를 물어 저장한다. 네트워크 스레드에서. 기다리던 교회가 방금 승인됐으면 true
     * (카드도 받아 위젯을 다시 그린다).
     */
    static boolean check(Context context) {
        WordStore store = new WordStore(context);
        String before = store.churchStatus();
        if (!waiting(before)) {
            return false;
        }
        String now = store.fetchChurchStatus();
        if (now == null || now.equals(before)) {
            return false;
        }
        store.setChurchStatus(now);
        if (!"APPROVED".equals(now)) {
            return false;
        }
        store.refresh();
        RemaWidget.render(context);
        return true;
    }

    /** 승인을 기다리는 동안만 하루 한 번 깨운다 */
    static void schedule(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent check = PendingIntent.getBroadcast(context, 4,
                new Intent(context, ChurchCheck.class).setAction(ACTION_CHECK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (!waiting(new WordStore(context).churchStatus())) {
            alarms.cancel(check);
            return;
        }
        long first = System.currentTimeMillis() + AlarmManager.INTERVAL_HOUR;
        alarms.setInexactRepeating(AlarmManager.RTC, first, AlarmManager.INTERVAL_DAY, check);
    }

    private static void notifyApproved(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            return;
        }
        manager.createNotificationChannel(
                new NotificationChannel(CHANNEL, "우리 교회 레마 열림", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("우리 교회 레마가 열렸어요")
                .setContentText("이번 주 말씀을 확인해 보세요. 홈 화면 위젯도 놓을 수 있어요.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }
}
