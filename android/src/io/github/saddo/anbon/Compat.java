package io.github.saddo.anbon;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.view.View;
import android.view.WindowInsets;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/** 새 안드로이드의 공개 기능을 옛 SDK 로도 빌드할 수 있게 이름으로 부른다. */
final class Compat {
    private Compat() { }

    /** 안드로이드 16 부터 onBackPressed 가 불리지 않아, 뒤로 가기를 새 방식(안드로이드 13 이상)으로도 받는다. */
    static boolean onBack(Activity a, final Runnable r) {
        try {
            Class<?> cb = Class.forName("android.window.OnBackInvokedCallback"), di = Class.forName("android.window.OnBackInvokedDispatcher");
            Object me = Proxy.newProxyInstance(Compat.class.getClassLoader(), new Class<?>[]{cb}, new InvocationHandler() {
                @Override public Object invoke(Object p, Method m, Object[] x) {
                    switch (m.getName()) {
                        case "onBackInvoked": r.run(); return null;
                        case "hashCode": return System.identityHashCode(p);
                        case "equals": return p == x[0];
                        case "toString": return "anbon-back";
                        default: return null;
                    }
                }
            });
            Object d = Activity.class.getMethod("getOnBackInvokedDispatcher").invoke(a);
            di.getMethod("registerOnBackInvokedCallback", int.class, cb).invoke(d, 0, me); // 0 = PRIORITY_DEFAULT
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) { return false; }
    }

    /** 안드로이드 8 부터는 알림에 채널이 있어야 뜬다 */
    static Notification.Builder builder(Context c, NotificationManager nm, String id, String name) {
        try {
            Class<?> ch = Class.forName("android.app.NotificationChannel");
            NotificationManager.class.getMethod("createNotificationChannel", ch).invoke(nm, ch.getConstructor(String.class, CharSequence.class, int.class).newInstance(id, name, 3)); // 3 = 보통
            return Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, id);
        } catch (ReflectiveOperationException e) { return new Notification.Builder(c); }
    }

    /** 안드로이드 15 부터 화면이 상태 표시줄·내비게이션·키보드 밑까지 깔린다. 그만큼 안쪽으로 밀어 가려지지 않게 한다. */
    static void fit(View box) {
        box.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets w) {
                int[] p = insets(w);
                v.setPadding(p[0], p[1], p[2], p[3]);
                try { return (WindowInsets) WindowInsets.class.getField("CONSUMED").get(null); } // 웹 화면이 여백을 또 넣지 않게
                catch (ReflectiveOperationException e) { return w.consumeSystemWindowInsets(); }
            }
        });
    }
    static int[] insets(WindowInsets w) {
        try {
            Class<?> t = Class.forName("android.view.WindowInsets$Type");
            int mask = 0;
            for (String n : new String[]{"systemBars", "displayCutout", "ime"}) mask |= (Integer) t.getMethod(n).invoke(null);
            Object i = WindowInsets.class.getMethod("getInsets", int.class).invoke(w, mask);
            int[] p = new int[4]; int k = 0;
            for (String n : new String[]{"left", "top", "right", "bottom"}) p[k++] = i.getClass().getField(n).getInt(i);
            return p;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new int[]{w.getSystemWindowInsetLeft(), w.getSystemWindowInsetTop(), w.getSystemWindowInsetRight(), w.getSystemWindowInsetBottom()};
        }
    }
}
