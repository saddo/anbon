package io.github.saddo.anbon;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** 알림 보관소. 이 앱의 전용 공간에만 저장되고 밖으로 나가지 않는다. */
final class Db extends SQLiteOpenHelper implements Core.Store {
    static final String CLAUDE = "com.anthropic.claude";
    private static final long DAY = 86400000L;
    private static Db me;
    final Core core = new Core(this);

    static synchronized Db get(Context c) {
        if (me == null) me = new Db(c.getApplicationContext());
        return me;
    }
    private final Context ctx;
    private final java.util.Map<String, Boolean> sys = new java.util.HashMap<>();
    private Db(Context c) { super(c, "alerts.db", null, 2); ctx = c; }

    /** 앱 목록에 아이콘이 없는 앱을 시스템으로 본다 (메시지·시계 같은 기본 앱은 해당하지 않음) */
    private boolean system(String pkg) {
        Boolean b = sys.get(pkg);
        if (b == null) {
            try { ctx.getPackageManager().getApplicationInfo(pkg, 0); b = ctx.getPackageManager().getLaunchIntentForPackage(pkg) == null; }
            catch (android.content.pm.PackageManager.NameNotFoundException e) { b = false; }
            sys.put(pkg, b);
        }
        return b;
    }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE noti(id INTEGER PRIMARY KEY AUTOINCREMENT,k TEXT,pkg TEXT,label TEXT,title TEXT,body TEXT,sub TEXT,msg INT,wh INT,posted INT,active INT,isread INT,read_at INT,reason INT)");
        d.execSQL("CREATE INDEX noti_k ON noti(k,id)");
        d.execSQL("CREATE INDEX noti_r ON noti(isread,posted)");
        d.execSQL("CREATE TABLE rule(pkg TEXT PRIMARY KEY,pin INT,keep INT,appread INT,skip INT,remind INT DEFAULT 0)");
        // Claude 알림: 맨 위에 고정, 밀어서 지워도 눌러 볼 때까지 안 읽음
        d.execSQL("INSERT INTO rule VALUES('" + CLAUDE + "',1,1,0,0,1)");
    }
    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) {
        if (a < 2) {
            d.execSQL("ALTER TABLE rule ADD COLUMN remind INT DEFAULT 0");
            d.execSQL("UPDATE rule SET remind=1 WHERE pkg='" + CLAUDE + "'");
        }
    }

    private static Core.Row row(Cursor c) {
        Core.Row r = new Core.Row();
        r.id = c.getLong(0); r.key = c.getString(1); r.pkg = c.getString(2); r.label = c.getString(3); r.title = c.getString(4);
        r.text = c.getString(5); r.sub = c.getString(6); r.msg = c.getInt(7) == 1; r.when = c.getLong(8); r.posted = c.getLong(9);
        r.active = c.getInt(10) == 1; r.read = c.getInt(11) == 1; r.readAt = c.getLong(12); r.reason = c.getInt(13);
        return r;
    }
    private List<Core.Row> list(String where, String... args) {
        List<Core.Row> out = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT * FROM noti WHERE " + where, args)) {
            while (c.moveToNext()) out.add(row(c));
        }
        return out;
    }
    @Override public synchronized Core.Row last(String key) {
        List<Core.Row> l = list("k=? ORDER BY id DESC LIMIT 1", key);
        return l.isEmpty() ? null : l.get(0);
    }
    @Override public synchronized List<Core.Row> unread(String key) { return list("k=? AND isread=0", key); }
    synchronized Core.Row byId(long id) {
        List<Core.Row> l = list("id=?", String.valueOf(id));
        return l.isEmpty() ? null : l.get(0);
    }
    synchronized List<Core.Row> active() { return list("active=1"); }

    @Override public synchronized long insert(Core.Row r) {
        r.id = getWritableDatabase().insertOrThrow("noti", null, values(r));
        return r.id;
    }
    @Override public synchronized void update(Core.Row r) {
        getWritableDatabase().update("noti", values(r), "id=?", new String[]{String.valueOf(r.id)});
    }
    private static ContentValues values(Core.Row r) {
        ContentValues v = new ContentValues();
        v.put("k", r.key); v.put("pkg", r.pkg); v.put("label", r.label); v.put("title", r.title); v.put("body", r.text); v.put("sub", r.sub);
        v.put("msg", r.msg ? 1 : 0); v.put("wh", r.when); v.put("posted", r.posted); v.put("active", r.active ? 1 : 0);
        v.put("isread", r.read ? 1 : 0); v.put("read_at", r.readAt); v.put("reason", r.reason);
        return v;
    }

    synchronized Core.Rule rule(String pkg) {
        Core.Rule r = new Core.Rule();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pin,keep,appread,skip,remind FROM rule WHERE pkg=?", new String[]{pkg})) {
            if (c.moveToNext()) { r.pin = c.getInt(0) == 1; r.keep = c.getInt(1) == 1; r.appRead = c.getInt(2) == 1; r.skip = c.getInt(3) == 1; r.remind = c.getInt(4) == 1; }
        }
        return r;
    }
    synchronized void setRule(String pkg, Core.Rule r) {
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO rule(pkg,pin,keep,appread,skip,remind) VALUES(?,?,?,?,?,?)",
                new Object[]{pkg, r.pin ? 1 : 0, r.keep ? 1 : 0, r.appRead ? 1 : 0, r.skip ? 1 : 0, r.remind ? 1 : 0});
    }

    /** 안내문에 동의했는지. 예전 버전에서 안내를 보고 허용해 쓰던 사람은 동의한 것으로 본다. */
    synchronized boolean agreed() {
        android.content.SharedPreferences p = ctx.getSharedPreferences("anbon", Context.MODE_PRIVATE);
        if (p.getBoolean("agreed", false)) return true;
        try (Cursor c = getReadableDatabase().rawQuery("SELECT 1 FROM noti LIMIT 1", null)) { if (!c.moveToNext()) return false; }
        agree();
        return true;
    }
    void agree() { ctx.getSharedPreferences("anbon", Context.MODE_PRIVATE).edit().putBoolean("agreed", true).apply(); }

    /** 다시 알림에 넣기로 고른 앱의 안 읽은 건수, 많은 순 */
    synchronized java.util.Map<String, Integer> important() {
        java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT MAX(n.label),COUNT(*) FROM noti n JOIN rule r ON r.pkg=n.pkg WHERE r.remind=1 AND r.skip=0 AND n.isread=0 GROUP BY n.pkg ORDER BY 2 DESC", null)) {
            while (c.moveToNext()) { Integer had = m.get(c.getString(0)); m.put(c.getString(0), c.getInt(1) + (had == null ? 0 : had)); }
        }
        return m;
    }

    /** 읽은 알림만 읽은 지 7일 뒤 삭제한다. 안 읽은 알림은 읽을 때까지 지우지 않는다. */
    synchronized void prune(long now) {
        getWritableDatabase().execSQL("DELETE FROM noti WHERE active=0 AND isread=1 AND read_at<?", new Object[]{now - 7 * DAY});
    }

    synchronized String json() throws JSONException {
        JSONArray a = new JSONArray(), apps = new JSONArray();
        List<Core.Row> l = list("isread=0 ORDER BY id DESC LIMIT 5000");
        l.addAll(list("isread=1 ORDER BY read_at DESC LIMIT 500"));
        for (Core.Row r : l) {
            a.put(new JSONObject().put("id", r.id).put("pkg", r.pkg).put("label", r.label).put("title", r.title).put("text", r.text).put("sub", r.sub)
                    .put("at", r.posted).put("active", r.active).put("read", r.read).put("readAt", r.readAt).put("reason", r.reason).put("msg", r.msg).put("key", r.key).put("link", NotiService.linked(r.id)));
        }
        try (Cursor c = getReadableDatabase().rawQuery(
                "SELECT p.pkg,(SELECT label FROM noti n WHERE n.pkg=p.pkg ORDER BY id DESC LIMIT 1),r.pin,r.keep,r.appread,r.skip,r.remind,(SELECT COUNT(*) FROM noti n WHERE n.pkg=p.pkg AND n.posted>" + (System.currentTimeMillis() - 7 * DAY) + ") FROM (SELECT pkg FROM noti UNION SELECT pkg FROM rule) p LEFT JOIN rule r ON r.pkg=p.pkg", null)) {
            while (c.moveToNext()) {
                String pkg = c.getString(0), label = c.getString(1);
                apps.put(new JSONObject().put("pkg", pkg).put("label", label != null ? label : pkg.equals(CLAUDE) ? "Claude" : pkg)
                        .put("pin", c.getInt(2) == 1).put("keep", c.getInt(3) == 1).put("appRead", c.getInt(4) == 1).put("skip", c.getInt(5) == 1).put("remind", c.getInt(6) == 1).put("n", c.getInt(7)).put("sys", system(pkg)));
            }
        }
        return new JSONObject().put("alerts", a).put("apps", apps).toString();
    }
}
