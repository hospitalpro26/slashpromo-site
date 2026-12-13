package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;
import java.util.WeakHashMap;

/** Ordinary study windows follow the global default plus the current sign-in's exception. */
final class ScreenshotPolicy {
    private static final WeakHashMap<Window, Boolean> windows = new WeakHashMap<>();
    private static final WeakHashMap<Window, Boolean> privateWindows = new WeakHashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static long revision;
    private static final String PREFS = "slashview_screenshot_policy";
    static final String GRANT = "study_screenshot_exception";
    static final String MEMBER = "/v1/me/screenshot-policy";
    static final String DIRECTORY = "/v1/owner/screenshot-members";
    static final String CHANGE = "/v1/owner/screenshot-member";

    private static SharedPreferences account(Context c) {
        return c.getSharedPreferences(AccountClient.ACCOUNT_PREFS,Context.MODE_PRIVATE);
    }
    static void apply(Context context, Window window) {
        if (window == null) return;
        windows.put(window, Boolean.TRUE);
        SharedPreferences user = account(context);
        boolean allow = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("allow", false)
                || (user.contains("session") && user.getBoolean(GRANT,false));
        if (allow && !privateWindows.containsKey(window)) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    static void protectPrivateWindow(Context context, Window window) {
        if (window == null) return;
        privateWindows.put(window, Boolean.TRUE);
        apply(context, window);
    }
    static synchronized long revision() { return revision; }
    private static void redraw(Context c) {
        revision++;
        Context app=c.getApplicationContext();
        main.post(() -> {
            for (Window window : windows.keySet().toArray(new Window[0])) apply(app, window);
        });
    }
    // The grant is removed in the SAME preferences edit as a new or removed session.
    static synchronized void sessionChanged(Context c) {
        redraw(c);
        Context app=c.getApplicationContext();
        if(app instanceof SlashviewApplication)main.post(((SlashviewApplication)app)::refreshScreenshots);
    }
    static synchronized void save(Context c, boolean allow) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("allow", allow).apply();
        redraw(c);
    }
    static synchronized void saveMember(Context c,boolean allowed) {
        SharedPreferences user=account(c);
        if(allowed && user.contains("session"))user.edit().putBoolean(GRANT,true).apply();
        else user.edit().remove(GRANT).apply();
        redraw(c);
    }
    static synchronized void received(Context c,AccountClient.Result result,boolean signedIn,long expected) {
        if(revision!=expected)return;
        if(signedIn && (result.status==401 || result.status==403)){
            saveMember(c,false);
            return;
        }
        if(!result.ok() || !(result.body.opt("allowScreenshots") instanceof Boolean)
                || (signedIn && !(result.body.opt("memberAllowed") instanceof Boolean)))return;
        boolean global=result.body.optBoolean("allowScreenshots");
        boolean grant=signedIn && result.body.optBoolean("memberAllowed");
        if(account(c).getBoolean(GRANT,false)!=grant)saveMember(c,grant);
        if(c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean("allow",false)!=global)save(c,global);
    }
    static void sync(Context c,AccountClient client,long expected) {
        String token=client.session();
        try {
            boolean signedIn=!token.isEmpty();
            AccountClient.Result result=client.request(signedIn?MEMBER:"/v1/screenshot-policy",null,token);
            if(!token.equals(client.session()))return;
            received(c,result,signedIn,expected);
            if(signedIn && (result.status==401 || result.status==403)){
                long fresh=revision();
                AccountClient.Result fallback=client.request("/v1/screenshot-policy",null,"");
                if(token.equals(client.session()))received(c,fallback,false,fresh);
            }
        }catch(Exception offline){ /* Keep the last confirmed policy for this sign-in. */ }
    }
}
