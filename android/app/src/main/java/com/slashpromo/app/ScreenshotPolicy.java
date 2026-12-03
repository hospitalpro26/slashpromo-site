package com.slashpromo.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;
import java.util.WeakHashMap;

/** Owner policy is cached for offline use; only a successful server response changes it. */
final class ScreenshotPolicy {
    private static final WeakHashMap<Window, Boolean> windows = new WeakHashMap<>();
    private static final WeakHashMap<Window, Boolean> privateWindows = new WeakHashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static long revision;
    private static final String PREFS = "slashview_screenshot_policy";
    static void apply(Context context, Window window) {
        if (window == null) return;
        windows.put(window, Boolean.TRUE);
        boolean allow = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("allow", false);
        if (allow && !privateWindows.containsKey(window)) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    /** Certificate records and signing settings stay private regardless of study screenshot preferences. */
    static void protectPrivateWindow(Context context, Window window) {
        if (window == null) return;
        privateWindows.put(window, Boolean.TRUE);
        apply(context, window);
    }
    static synchronized long revision() { return revision; }
    static synchronized void save(Context context, boolean allow) {
        revision++;
        Context app = context.getApplicationContext();
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("allow", allow).apply();
        main.post(() -> {
            for (Window window : windows.keySet().toArray(new Window[0])) apply(app, window);
        });
    }
    static synchronized void saveIfCurrent(Context context, boolean allow, long expected) {
        if (revision == expected) save(context, allow);
    }
}
