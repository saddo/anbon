package io.github.saddo.anbon;

import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/** 알림을 어떻게 기록하고 언제 읽음으로 볼지 정하는 규칙. 안드로이드 없이 시험할 수 있게 따로 둔다. */
final class Core {
    // 안드로이드가 알려 주는 알림이 사라진 이유 (NotificationListenerService.REASON_*)
    static final int CLICK = 1, CANCEL = 2, CANCEL_ALL = 3, APP_CANCEL = 8, APP_CANCEL_ALL = 9, GROUP_SUMMARY = 12;
    static final int REPLACED = -2; // 같은 알림이 새 내용으로 바뀜
    static final int MISSED = -1;   // 앱이 꺼져 있는 동안 사라짐

    static final class Row {
        long id, when, posted, readAt;
        String key = "", pkg = "", label = "", title = "", text = "", sub = "";
        boolean msg, read, active = true;
        int reason;
        boolean same(Row o) { return title.equals(o.title) && text.equals(o.text) && sub.equals(o.sub); }
    }

    static final class Rule { boolean pin, keep, appRead, skip, remind; }

    interface Store {
        Row last(String key);
        List<Row> unread(String key);
        long insert(Row r);
        void update(Row r);
    }

    private final Store db;
    private final Map<String, long[]> groups = new HashMap<>();

    Core(Store db) { this.db = db; }

    /** @return 새로 기록한 줄 번호, 이미 있던 알림이면 그 번호 */
    long posted(Row n) {
        Row last = db.last(n.key);
        if (last != null && last.same(n) && (last.when == n.when || (!n.msg && last.active))) {
            if (!last.active || last.when != n.when) { // 같은 내용이 또 오면 시각만 새로 고친다
                last.active = true; last.reason = 0; last.when = n.when; last.posted = n.posted;
                db.update(last);
            }
            return last.id;
        }
        if (last != null && last.active) {
            last.active = false;
            last.reason = REPLACED;
            db.update(last);
        }
        return db.insert(n);
    }

    /** 묶음의 대표 알림이 사라진 이유를 기억해, 뒤따라 사라지는 묶음 안 알림에 적용한다 */
    void summaryRemoved(String group, int reason, long now) { groups.put(group, new long[]{reason, now}); }

    void removed(String key, String group, int reason, Rule rule, long now) {
        Row last = db.last(key);
        if (last == null || !last.active) return;
        if (reason == GROUP_SUMMARY) {
            long[] g = groups.get(group);
            if (g != null && now - g[1] < 5000) reason = (int) g[0];
        }
        last.active = false;
        last.reason = reason;
        db.update(last);
        if (isRead(reason, rule)) markRead(last, now);
    }

    /** 지금 이후에 처음 오는 그 시각 (하루의 몇 번째 분인지로 받는다) */
    static long nextAt(long now, int minute, TimeZone z) {
        Calendar c = Calendar.getInstance(z);
        c.setTimeInMillis(now);
        c.set(Calendar.HOUR_OF_DAY, minute / 60); c.set(Calendar.MINUTE, minute % 60); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= now) c.add(Calendar.DAY_OF_MONTH, 1);
        return c.getTimeInMillis();
    }

    /** "Claude 3, 사람인 2 외 1개 앱" */
    static String summary(Map<String, Integer> m) {
        StringBuilder b = new StringBuilder();
        int k = 0;
        for (Map.Entry<String, Integer> e : m.entrySet()) if (k++ < 3) b.append(b.length() > 0 ? ", " : "").append(e.getKey()).append(' ').append(e.getValue());
        return k > 3 ? b + " 외 " + (k - 3) + "개 앱" : b.toString();
    }

    static boolean isRead(int reason, Rule r) {
        if (reason == CLICK) return true;
        if (reason == CANCEL || reason == CANCEL_ALL) return !r.keep;
        if (reason == APP_CANCEL || reason == APP_CANCEL_ALL) return r.appRead;
        return false;
    }

    /** 대화 알림은 같은 방의 앞선 메시지도 함께 읽은 것으로, 그 밖에는 그 알림 하나만 */
    void markRead(Row r, long now) {
        if (r.msg) for (Row o : db.unread(r.key)) if (o.id != r.id) { o.read = true; o.readAt = now; db.update(o); }
        r.read = true;
        r.readAt = now;
        db.update(r);
    }
}
