package io.github.saddo.anbon;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.util.Base64;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net", HOME = "https://" + HOST + "/index.html";
    private static final int SAVE = 1, PICK = 2, ASK = 3;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final List<String> shared = new ArrayList<>();
    private WebView web;
    private FrameLayout box;
    private Db db;
    private volatile String backup;
    private ValueCallback<Uri[]> picking;
    private final Runnable push = new Runnable() { @Override public void run() { js("window.onNative&&onNative()"); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        db = Db.get(this);
        web = new WebView(this);
        box = new FrameLayout(this);
        box.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(box);
        if (Build.VERSION.SDK_INT >= 35) Compat.fit(box);
        if (Build.VERSION.SDK_INT >= 33) Compat.onBack(this, new Runnable() { @Override public void run() { back(); } });
        paint();
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "AnbonApp");
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return HOST.equals(r.getUrl().getHost()) ? asset(r.getUrl().getPath()) : null;
            }
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (HOST.equals(r.getUrl().getHost())) return false;
                view(r.getUrl());
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (picking != null) picking.onReceiveValue(null);
                picking = cb;
                try { startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK); }
                catch (ActivityNotFoundException e) { picking = null; return false; }
                return true;
            }
        });
        if (b == null) take(getIntent());
        web.loadUrl(HOME);
    }

    private WebResourceResponse asset(String path) {
        String f = path == null || path.equals("/") ? "index.html" : path.substring(1);
        String type = f.endsWith(".html") ? "text/html" : f.endsWith(".png") ? "image/png" : "text/plain";
        try { return new WebResourceResponse(type, type.startsWith("text") ? "utf-8" : null, getAssets().open(f)); }
        catch (IOException e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0])); }
    }

    private void view(Uri u) {
        if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException e) { toast("링크를 열 앱이 없습니다"); }
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
    private void js(String code) { if (web != null) web.evaluateJavascript(code, null); }

    private void take(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String title = i.getStringExtra(Intent.EXTRA_SUBJECT);
        if (title == null) title = i.getStringExtra(Intent.EXTRA_TITLE);
        if (t == null) return;
        try { synchronized (shared) { shared.add(new JSONObject().put("text", t.toString()).put("title", title == null ? "" : title).toString()); } }
        catch (JSONException ignored) { }
    }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); take(i); h.post(push); }

    @Override protected void onResume() {
        super.onResume();
        web.onResume();
        Remind.plan(this);
        NotiService.onChange = new Runnable() { @Override public void run() { h.removeCallbacks(push); h.postDelayed(push, 300); } };
        if (enabled() && NotiService.live == null) {
            try { // 업데이트 뒤 연결이 끊겨 있으면 다시 붙인다 (안드로이드 7 이상)
                NotificationListenerService.class.getMethod("requestRebind", ComponentName.class).invoke(null, new ComponentName(this, NotiService.class));
            } catch (Exception ignored) { }
        }
        h.post(new Runnable() { @Override public void run() { js("window.onNative&&onNative(true)"); } });
    }
    @Override protected void onPause() { NotiService.onChange = null; web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { WebView w = web; web = null; h.removeCallbacks(push); if (w != null) w.destroy(); super.onDestroy(); }

    /** 밝은·어두운 화면에 맞춰 바탕색과 위아래 표시줄 글자색을 정한다 */
    private void paint() {
        int bg = getResources().getColor(R.color.bg, getTheme());
        web.setBackgroundColor(bg); box.setBackgroundColor(bg);
        if (Build.VERSION.SDK_INT < 35) return;
        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        getWindow().getDecorView().setSystemUiVisibility(night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | 0x10); // 0x10 = 밝은 내비게이션 바
    }
    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); if (web != null) paint(); }

    /** 안드로이드 15 이하에서만 불린다. 16 부터는 Compat.onBack 이 대신한다. */
    @Override public void onBackPressed() { back(); }
    private void back() {
        if (web == null) return;
        web.evaluateJavascript("window.onBack?onBack():false", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) { if (!"true".equals(v)) moveTaskToBack(true); }
        });
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { super.onRequestPermissionsResult(code, p, r); if (code == ASK) js("onAllowed()"); }

    private boolean enabled() {
        String all = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (all != null) for (String c : all.split(":")) {
            ComponentName n = ComponentName.unflattenFromString(c);
            if (n != null && n.getPackageName().equals(getPackageName())) return true;
        }
        return false;
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        Uri u = result == RESULT_OK && data != null ? data.getData() : null;
        if (code == PICK && picking != null) { picking.onReceiveValue(u == null ? null : new Uri[]{u}); picking = null; }
        if (code == SAVE) {
            String text = backup; backup = null;
            if (u == null || text == null) return;
            try (OutputStream o = getContentResolver().openOutputStream(u)) {
                o.write(text.getBytes("UTF-8"));
                js("backupDone()");
            } catch (IOException | RuntimeException e) { toast("백업 파일을 저장하지 못했습니다"); }
        }
    }

    private void open(Core.Row r) {
        PendingIntent p;
        synchronized (NotiService.intents) { p = NotiService.intents.get(r.id); }
        if (p != null) {
            try {
                ActivityOptions o = ActivityOptions.makeBasic();
                try { // 안드로이드 14부터는 화면을 여는 쪽이 허용한다고 밝혀야 한다 (1 = MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    ActivityOptions.class.getMethod("setPendingIntentBackgroundActivityStartMode", int.class).invoke(o, 1);
                } catch (Exception ignored) { }
                Bundle opt = o.toBundle();
                p.send(this, 0, null, null, null, null, opt);
                return;
            } catch (PendingIntent.CanceledException e) { synchronized (NotiService.intents) { NotiService.intents.remove(r.id); } }
        }
        Intent i = getPackageManager().getLaunchIntentForPackage(r.pkg);
        if (i == null) { toast("이 앱은 바로 열 수 없습니다"); return; }
        Toast.makeText(this, "알림이 가리키던 화면 정보가 사라져 앱 첫 화면을 엽니다", Toast.LENGTH_LONG).show();
        startActivity(i);
    }

    private static void clear(Core.Row r) {
        NotiService s = NotiService.live;
        if (s != null && r.active) try { s.cancelNotification(r.key); } catch (RuntimeException ignored) { }
    }

    /** 화면(index.html)에서 부르는 기능. 앱 안의 화면 파일만 열리므로 다른 사이트는 쓸 수 없다. */
    public final class Bridge {
        @JavascriptInterface public String state() throws JSONException { return db.json(); }
        @JavascriptInterface public boolean enabled() { return MainActivity.this.enabled(); }
        @JavascriptInterface public boolean agreed() { return db.agreed(); }
        @JavascriptInterface public void agree() { db.agree(); }
        @JavascriptInterface public boolean running() { return NotiService.live != null; }
        @JavascriptInterface public String stat() {
            NotiService s = NotiService.live;
            if (s == null) return "null";
            try { int[] n = s.stat(); return "[" + n[0] + "," + n[1] + "," + n[2] + "]"; } catch (RuntimeException e) { return "null"; }
        }
        @JavascriptInterface public void capture() { ui(new Runnable() { @Override public void run() {
            NotiService s = NotiService.live;
            if (s != null) s.capture();
            h.postDelayed(new Runnable() { @Override public void run() { js("onCaptured()"); } }, 1800); } }); }
        @JavascriptInterface public int clearShade() {
            NotiService s = NotiService.live;
            try { return s == null ? -1 : s.clearShade(); } catch (RuntimeException e) { return -1; }
        }
        @JavascriptInterface public void askAccess() { ui(new Runnable() { @Override public void run() {
            startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")); } }); }
        @JavascriptInterface public void appInfo() { ui(new Runnable() { @Override public void run() {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null))); } }); }
        @JavascriptInterface public String takeShared() {
            synchronized (shared) { String s = "[" + android.text.TextUtils.join(",", shared) + "]"; shared.clear(); return s; }
        }
        @JavascriptInterface public void setRead(String ids, boolean read) throws JSONException {
            JSONArray a = new JSONArray(ids);
            long now = System.currentTimeMillis();
            for (int k = 0; k < a.length(); k++) {
                Core.Row r = db.byId(a.getLong(k));
                if (r == null) continue;
                r.read = read; r.readAt = read ? now : 0;
                db.update(r);
                if (read) clear(r);
            }
        }
        @JavascriptInterface public void open(final long id) { ui(new Runnable() { @Override public void run() {
            Core.Row r = db.byId(id);
            if (r == null) return;
            MainActivity.this.open(r);
            if (!r.read) db.core.markRead(r, System.currentTimeMillis());
            clear(r);
        } }); }
        @JavascriptInterface public void setRule(String pkg, boolean pin, boolean keep, boolean appRead, boolean skip, boolean remind) {
            Core.Rule r = new Core.Rule(); r.pin = pin; r.keep = keep; r.appRead = appRead; r.skip = skip; r.remind = remind; db.setRule(pkg, r);
        }
        @JavascriptInterface public String remind() throws JSONException {
            return new JSONObject().put("on", Remind.on(MainActivity.this)).put("at", Remind.minute(MainActivity.this)).put("allowed", Remind.allowed(MainActivity.this)).toString();
        }
        @JavascriptInterface public void setRemind(boolean on, int minute) { Remind.set(MainActivity.this, on, minute); }
        @JavascriptInterface public int testRemind() { return Remind.send(MainActivity.this); }
        @JavascriptInterface public void askNoti() { ui(new Runnable() { @Override public void run() {
            boolean asked = Remind.prefs(MainActivity.this).getBoolean("asked", false);
            if (Build.VERSION.SDK_INT >= 33 && (!asked || shouldShowRequestPermissionRationale(Remind.PERMISSION))) {
                Remind.prefs(MainActivity.this).edit().putBoolean("asked", true).apply();
                requestPermissions(new String[]{Remind.PERMISSION}, ASK);
            } else startActivity(new Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", getPackageName()));
        } }); }
        @JavascriptInterface public String icon(String pkg) {
            try {
                Drawable d = getPackageManager().getApplicationIcon(pkg);
                Bitmap m = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888);
                d.setBounds(0, 0, 72, 72); d.draw(new Canvas(m));
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                m.compress(Bitmap.CompressFormat.PNG, 100, o);
                return "data:image/png;base64," + Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
            } catch (PackageManager.NameNotFoundException | RuntimeException e) { return ""; }
        }
        @JavascriptInterface public void copy(final String s) { ui(new Runnable() { @Override public void run() {
            ((ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("안본것", s)); } }); }
        @JavascriptInterface public void share(final String text) { ui(new Runnable() { @Override public void run() {
            Intent c = Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "공유");
            c.putExtra("android.intent.extra.EXCLUDE_COMPONENTS", new ComponentName[]{new ComponentName(MainActivity.this, MainActivity.class)});
            startActivity(c); } }); }
        @JavascriptInterface public void saveBackup(final String name, String html) { backup = html; ui(new Runnable() { @Override public void run() {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/html").putExtra(Intent.EXTRA_TITLE, name), SAVE); } }); }
        private void ui(final Runnable r) { h.post(new Runnable() { @Override public void run() {
            try { r.run(); } catch (ActivityNotFoundException e) { toast("이 기기에서는 열 수 없습니다"); } } }); }
    }
}
