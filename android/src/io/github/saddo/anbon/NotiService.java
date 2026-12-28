package io.github.saddo.anbon;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public class NotiService extends NotificationListenerService {
    static volatile NotiService live;
    static volatile Runnable onChange;
    /** 알림을 눌렀을 때 열 화면. 앱이 살아 있는 동안만 기억한다. */
    static final Map<Long, PendingIntent> intents = new LinkedHashMap<Long, PendingIntent>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, PendingIntent> e) { return size() > 2000; }
    };
    static boolean linked(long id) { synchronized (intents) { return intents.containsKey(id); } }
    private final Handler h = new Handler(Looper.getMainLooper());
    private Db db;

    @Override public void onCreate() { super.onCreate(); db = Db.get(this); }

    @Override public void onListenerConnected() {
        live = this;
        capture();
        Remind.plan(this);
    }

    /** 지금 알림창에 떠 있는 알림을 모두 다시 확인해 빠진 것을 담는다 */
    void capture() {
        try {
            StatusBarNotification[] now = getActiveNotifications();
            if (now == null) return;
            Set<String> keys = new HashSet<>();
            for (StatusBarNotification s : now) { keys.add(s.getKey()); handle(s); }
            for (Core.Row r : db.active()) if (!keys.contains(r.key)) { r.active = false; r.reason = Core.MISSED; db.update(r); }
            db.prune(System.currentTimeMillis());
        } catch (RuntimeException e) { android.util.Log.w("anbon", e.getClass().getSimpleName()); }
        changed();
    }
    public void onListenerDisconnected() { live = null; }
    @Override public void onDestroy() { live = null; super.onDestroy(); }

    @Override public void onNotificationPosted(StatusBarNotification s) { handle(s); }

    private static boolean summary(StatusBarNotification s) { return (s.getNotification().flags & Notification.FLAG_GROUP_SUMMARY) != 0; }

    /** 알림창에서 지울 수 있는 알림 (묶음 대표는 안에 다른 알림이 있으면 세지 않음) */
    private java.util.List<StatusBarNotification> shade() {
        java.util.List<StatusBarNotification> out = new java.util.ArrayList<>();
        StatusBarNotification[] all = getActiveNotifications();
        if (all == null) return out;
        for (StatusBarNotification s : all) {
            if (!s.isClearable() || s.getPackageName().equals(getPackageName())) continue;
            boolean alone = true;
            if (summary(s)) for (StatusBarNotification o : all)
                if (o != s && o.getPackageName().equals(s.getPackageName()) && o.getUser().equals(s.getUser())) alone = false;
            if (alone) out.add(s);
        }
        return out;
    }
    private boolean saved(StatusBarNotification s) { Core.Row r = db.last(s.getKey()); return r != null && r.active; }

    /** {알림창 건수, 저장된 건수, 기록을 꺼 둔 앱의 건수} */
    int[] stat() {
        int[] n = new int[3];
        for (StatusBarNotification s : shade()) { n[0]++; if (saved(s)) n[1]++; else if (db.rule(s.getPackageName()).skip) n[2]++; }
        return n;
    }
    /** 저장된 것이 확인된 알림만 알림창에서 지운다. 보관함에는 안 읽음으로 남는다. */
    int clearShade() {
        int n = 0;
        for (StatusBarNotification s : shade()) if (saved(s)) { cancelNotification(s.getKey()); n++; }
        return n;
    }

    private void handle(final StatusBarNotification s) {
        if (!summary(s)) {
            try { record(s); } catch (RuntimeException e) { android.util.Log.w("anbon", e.getClass().getSimpleName()); } // 알림 하나가 이상해도 기록은 계속
            return;
        }
        // 묶음의 대표 알림: 안에 다른 알림이 있으면 건너뛰고, 혼자뿐이면 기록한다
        h.postDelayed(new Runnable() { @Override public void run() {
            try {
                StatusBarNotification[] all = live == null ? null : getActiveNotifications();
                if (all == null) return;
                boolean alone = true, still = false;
                for (StatusBarNotification o : all) {
                    if (o.getKey().equals(s.getKey())) still = true;
                    else if (o.getPackageName().equals(s.getPackageName()) && o.getUser().equals(s.getUser())) alone = false;
                }
                if (still && alone) record(s);
            } catch (RuntimeException ignored) { }
        } }, 1500);
    }

    private static String str(Bundle b, String k) { CharSequence c = b.getCharSequence(k); return c == null ? "" : c.toString().trim(); }
    private static String cut(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    private void record(StatusBarNotification s) {
        Notification n = s.getNotification();
        String pkg = s.getPackageName();
        if (pkg.equals(getPackageName()) || !s.isClearable()) return;
        Bundle x = n.extras;
        if (x == null || x.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 || Notification.CATEGORY_TRANSPORT.equals(n.category)) return;
        if (!db.agreed() || db.rule(pkg).skip) return; // 동의하기 전에는 아무것도 저장하지 않는다
        Core.Row r = new Core.Row();
        r.key = s.getKey(); r.pkg = pkg; r.label = label(pkg);
        r.title = str(x, Notification.EXTRA_TITLE);
        String big = str(x, Notification.EXTRA_BIG_TEXT), text = str(x, Notification.EXTRA_TEXT);
        r.text = big.length() > text.length() ? big : text;
        CharSequence[] lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (r.text.isEmpty() && lines != null) {
            StringBuilder b = new StringBuilder();
            for (CharSequence l : lines) if (l != null) b.append(b.length() > 0 ? "\n" : "").append(l);
            r.text = b.toString();
        }
        String conv = str(x, "android.conversationTitle");
        r.sub = !conv.isEmpty() ? conv : str(x, Notification.EXTRA_SUB_TEXT);
        if (r.title.isEmpty() && r.text.isEmpty()) return;
        r.title = cut(r.title, 300); r.text = cut(r.text, 4000); r.sub = cut(r.sub, 200);
        r.msg = Notification.CATEGORY_MESSAGE.equals(n.category) || x.containsKey("android.messages");
        r.when = n.when; r.posted = s.getPostTime();
        long id = db.core.posted(r);
        if (n.contentIntent != null) synchronized (intents) { intents.put(id, n.contentIntent); }
        changed();
    }

    private String label(String pkg) {
        PackageManager pm = getPackageManager();
        try { return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (PackageManager.NameNotFoundException e) { return pkg; }
    }

    /** 안드로이드 8 이상에서 사라진 이유와 함께 불린다 (빌드에 쓰는 구버전 SDK에는 없어 Override 표시를 뺐다) */
    public void onNotificationRemoved(StatusBarNotification s, RankingMap map, int reason) {
        long now = System.currentTimeMillis();
        if (summary(s)) db.core.summaryRemoved(s.getGroupKey(), reason, now);
        db.core.removed(s.getKey(), s.getGroupKey(), reason, db.rule(s.getPackageName()), now);
        changed();
    }
    @Override public void onNotificationRemoved(StatusBarNotification s) { }

    static void changed() { Runnable r = onChange; if (r != null) r.run(); }
}
