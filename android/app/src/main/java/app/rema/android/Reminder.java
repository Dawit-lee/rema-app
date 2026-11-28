package app.rema.android;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * 매일 아침 알림. 사용자가 정한 시각에 오늘의 고백을 알림으로 보낸다(주일은 쉼).
 * 서버 없이 폰 안에서만 동작하고, 재부팅·시간 변경·앱 업데이트 뒤에는 다시 예약한다.
 */
public class Reminder extends BroadcastReceiver {

    static final String ACTION_REMIND = "app.rema.android.REMIND";
    private static final String CHANNEL = "morning";
    private static final String KEY_TIME = "reminder_time"; // "HH:mm", 없으면 꺼짐
    private static final int NOTIFICATION_ID = 1;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (!ACTION_REMIND.equals(intent.getAction())) {
            schedule(context); // 재부팅, 시간·시간대 변경, 앱 업데이트
            return;
        }
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                WordStore store = new WordStore(context);
                store.refresh(); // 월요일 아침에 새 카드가 있으면 받아 둔다. 실패해도 저장된 카드로
                notifyToday(context, store.today());
                RemaWidget.render(context);
            } finally {
                schedule(context);
                pending.finish();
            }
        }).start();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("rema", Context.MODE_PRIVATE);
    }

    /** 알림 시각 "HH:mm". 꺼져 있으면 빈 문자열 */
    static String time(Context context) {
        return prefs(context).getString(KEY_TIME, "");
    }

    /** "HH:mm"이면 켜고, 빈 문자열이면 끈다. 잘못된 형식은 무시하고 false */
    static boolean setTime(Context context, String time) {
        if (!time.isEmpty()) {
            try {
                LocalTime.parse(time);
            } catch (RuntimeException e) {
                return false;
            }
        }
        prefs(context).edit().putString(KEY_TIME, time).apply();
        schedule(context);
        return true;
    }

    /** 다음 알림 시각에 깨우도록 예약한다. 꺼져 있으면 예약을 지운다. */
    static void schedule(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent remind = PendingIntent.getBroadcast(context, 3,
                new Intent(context, Reminder.class).setAction(ACTION_REMIND),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String time = time(context);
        if (time.isEmpty()) {
            alarms.cancel(remind);
            return;
        }
        long at = next(LocalDateTime.now(), LocalTime.parse(time))
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        // 정확한 알람 권한 없이 쓸 수 있는 10분 창. 아침 알림에는 충분하다.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, 10 * 60 * 1000L, remind);
    }

    /** now 이후 처음 오는 time. 같은 분이면 내일로 넘겨 두 번 울리지 않게 한다. */
    static LocalDateTime next(LocalDateTime now, LocalTime time) {
        LocalDateTime at = now.toLocalDate().atTime(time);
        return at.isAfter(now) ? at : at.plusDays(1);
    }

    private static void notifyToday(Context context, WordStore.Today today) {
        if (today == null || LocalDate.now().getDayOfWeek() == DayOfWeek.SUNDAY) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (!manager.areNotificationsEnabled()) {
            return;
        }
        manager.createNotificationChannel(
                new NotificationChannel(CHANNEL, "매일 아침 말씀", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(today.subtitle())
                .setContentText(today.bubble())
                .setStyle(new Notification.BigTextStyle().bigText(today.bubble() + "\n\n" + today.keySentence()))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build();
        manager.notify(NOTIFICATION_ID, notification);
    }
}
