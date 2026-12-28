package io.github.saddo.anbon;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.Map;
import java.util.TimeZone;

/** 고른 앱의 안 읽은 알림을 하루 한 번 앱 이름과 건수로만 알려 준다. 내용은 보여 주지 않는다. */
public final class Remind extends BroadcastReceiver {
    static final String PERMISSION = "android.permission.POST_NOTIFICATIONS", CHANNEL = "remind";
    private static final long DAY = 86400000L;

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("remind", Context.MODE_PRIVATE); }
    static boolean on(Context c) { return prefs(c).getBoolean("on", true); }
    static int minute(Context c) { return prefs(c).getInt("at", 20 * 60); }
    static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(PERMISSION) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }
    static void set(Context c, boolean on, int minute) {
        prefs(c).edit().putBoolean("on", on).putInt("at", Math.max(0, Math.min(1439, minute))).remove("due").apply();
        plan(c);
    }

    @Override public void onReceive(Context c, Intent i) { plan(c.getApplicationContext()); }

    /** 때가 지났으면 지금 알리고, 다음 시각을 예약한다. 앱을 열 때와 기록이 다시 시작될 때도 불러 놓친 것을 메운다. */
    static synchronized void plan(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        PendingIntent p = PendingIntent.getBroadcast(c, 0, new Intent(c, Remind.class), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        if (!on(c)) { am.cancel(p); return; }
        long now = System.currentTimeMillis(), due = prefs(c).getLong("due", 0), next = Core.nextAt(now, minute(c), TimeZone.getDefault());
        if (due > 0 && due <= now && now - due < DAY) send(c);
        prefs(c).edit().putLong("due", next).apply();
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, p); // 정확한 시각이 아니라 그 무렵에 울린다 (특별한 권한이 필요 없음)
    }

    /** @return 알린 건수, 0 = 안 읽은 것이 없음, -1 = 알림을 띄울 권한이 없음 */
    static int send(Context c) {
        if (!allowed(c)) return -1;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Map<String, Integer> m = Db.get(c).important();
        int n = 0;
        for (int x : m.values()) n += x;
        if (n == 0) { nm.cancel(1); return 0; }
        Notification.Builder b = Compat.builder(c, nm, CHANNEL, "하루 한 번 다시 알림");
        b.setSmallIcon(R.drawable.ic_noti).setColor(0xff17694a).setContentTitle("안 읽은 중요 알림 " + n + "건").setContentText(Core.summary(m))
                .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class).setAction(Intent.ACTION_MAIN)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        nm.notify(1, b.build());
        return n;
    }
}
