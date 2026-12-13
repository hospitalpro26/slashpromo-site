package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/** One device-local lock for the whole task. Only the delay survives process death. */
final class AppLock implements Application.ActivityLifecycleCallbacks {
    static final int OFF = -1, DEFAULT = 5;
    private static final int[] VALUES = {0, 1, 5, 15, 30, 60, OFF};
    private static final String[] LABELS = {"Immediately", "1 minute", "5 minutes", "15 minutes",
            "30 minutes", "1 hour", "Off"};
    static final String CHANGE = "security.change";
    private static final String GUARDED = "slashview.guarded";
    private static AppLock current;
    private final Application app;
    private final SharedPreferences settings;
    private final WeakHashMap<Activity, Integer> hidden = new WeakHashMap<>();
    private final Set<Activity> visible = Collections.newSetFromMap(new WeakHashMap<>());
    private long awaySince = -1;
    private boolean unlocked, showing;

    private AppLock(Application app) {
        this.app = app;
        settings = app.getSharedPreferences("slashview_security", Context.MODE_PRIVATE);
        app.registerActivityLifecycleCallbacks(this);
    }

    // The launcher, restored tasks and notification entry points all share this session.
    static AppLock get(Context context) {
        Application app = (Application) context.getApplicationContext();
        if (current == null || current.app != app) current = new AppLock(app);
        return current;
    }

    static Intent entry(Intent intent) { return intent.putExtra(GUARDED, true); }
    static void restore(Activity activity, Bundle saved) {
        if (activity instanceof LibraryActivity || activity instanceof AppLockActivity
                || (saved != null && saved.getBoolean(GUARDED))
                || (activity.getIntent() != null && activity.getIntent().getBooleanExtra(GUARDED, false))) get(activity);
    }

    static boolean valid(int value) {
        for (int option : VALUES) if (option == value) return true;
        return false;
    }
    int minutes() {
        int value = settings.getInt("minutes", DEFAULT);
        return valid(value) ? value : DEFAULT;
    }
    private int selection() {
        int minutes = minutes();
        for (int i = 0; i < VALUES.length; i++) if (VALUES[i] == minutes) return i;
        throw new IllegalStateException();
    }
    String summary() {
        int delay = minutes();
        if (delay == OFF) return "App lock off";
        if (delay == 0) return "Lock as soon as you leave";
        return "Lock after " + LABELS[selection()] + " away";
    }

    void settings(Activity host) {
        if (!open() || showing) return;
        int selected = selection();
        android.widget.LinearLayout heading = OwnerUi.column(host);
        int pad = OwnerUi.dp(host, 20);
        heading.setPadding(pad, pad, pad, pad / 2);
        OwnerUi.text(heading, "Security", 21, OwnerUi.NAVY, true);
        OwnerUi.gap(heading, 6);
        OwnerUi.text(heading, "Lock Slashview after you leave the app. Choose Off to skip the app lock even after a restart.",
                14, OwnerUi.MUTED, false);
        AlertDialog.Builder dialog = new AlertDialog.Builder(host).setCustomTitle(heading)
                .setSingleChoiceItems(LABELS, selected, null)
                .setPositiveButton("Save", (d, unused) -> {
                    int i = ((AlertDialog)d).getListView().getCheckedItemPosition();
                    if (i < 0 || i >= VALUES.length || i == selected || !open()) return;
                    if (VALUES[i] != OFF) {
                        launch(host, VALUES[i]);
                        return;
                    }
                    new AlertDialog.Builder(host).setTitle("Turn off app lock?")
                            .setMessage("Anyone using this unlocked phone can open Slashview and read your library. Your private album, exam and account protections stay in place.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Confirm identity", (confirm, which) -> {
                                if (open()) launch(host, OFF);
                            }).show();
                }).setNegativeButton("Cancel", null);
        if (minutes() != OFF) dialog.setNeutralButton("Lock now", (d, w) -> {
            unlocked = false;
            protect(host);
        });
        AlertDialog picker = dialog.create();
        android.widget.TextView hint = OwnerUi.text(host,
                "Android confirms changes on this phone. Your private album and exam access have separate locks.",
                14, OwnerUi.MUTED, false);
        hint.setPadding(pad, pad / 2, pad, pad);
        picker.getListView().addFooterView(hint, null, false);
        picker.show();
    }

    // Called only after Android has confirmed the device credential.
    void confirmed(Integer newDelay) {
        if (newDelay != null && valid(newDelay)) settings.edit().putInt("minutes", newDelay).apply();
        unlocked = true;
        awaySince = -1;
        showing = false;
        for (Activity a : hidden.keySet().toArray(new Activity[0])) reveal(a);
    }

    boolean open() {
        int delay = minutes();
        if (delay == OFF) return true;
        if (unlocked && awaySince >= 0 && SystemClock.elapsedRealtime() - awaySince >= delay * 60000L)
            unlocked = false;
        return unlocked;
    }

    private void reveal(Activity a) {
        Integer visibility = hidden.remove(a);
        if (visibility != null && !a.isDestroyed() && !a.isFinishing())
            a.findViewById(android.R.id.content).setVisibility(visibility);
    }
    private void launch(Activity a, Integer change) {
        if (showing || a.isFinishing() || a.isDestroyed()) return;
        showing = true;
        Intent gate = new Intent(a, AppLockActivity.class);
        if (change != null) gate.putExtra(CHANGE, change);
        try { a.startActivity(gate); }
        catch (RuntimeException unavailable) {
            showing = false;
            if (change == null) a.finishAffinity();
        }
    }
    private void protect(Activity a) {
        if (a instanceof AppLockActivity || a.isFinishing()) return;
        if (open()) {
            reveal(a);
            return;
        }
        // Keep the activity window alive while the opaque lock screen is opening.
        // Hide its content from rendering, touch and accessibility until confirmed.
        if (!hidden.containsKey(a)) {
            View content = a.findViewById(android.R.id.content);
            hidden.put(a, content.getVisibility());
            content.setVisibility(View.INVISIBLE);
        }
        launch(a, null);
    }

    @Override public void onActivityStarted(Activity a) {
        if (visible.isEmpty()) {
            open(); // Evaluate elapsed time before clearing the background timestamp.
            awaySince = -1;
        }
        visible.add(a);
        protect(a);
    }
    @Override public void onActivityStopped(Activity a) {
        if (visible.remove(a) && visible.isEmpty() && !a.isChangingConfigurations())
            awaySince = SystemClock.elapsedRealtime();
    }
    @Override public void onActivityResumed(Activity a) { protect(a); }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { b.putBoolean(GUARDED, true); }
    @Override public void onActivityDestroyed(Activity a) {
        hidden.remove(a);
        visible.remove(a);
        if (a instanceof AppLockActivity && !a.isChangingConfigurations()) showing = false;
    }
    void gateCreated() { showing = true; }
}
