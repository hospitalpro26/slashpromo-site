package com.slashpromo.app;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import static com.slashpromo.app.OwnerUi.*;

/** Opaque, non-exported credential host. Cancellation never launches another prompt. */
public final class AppLockActivity extends Activity {
    private static final int AUTH = 32;
    private AppLock lock;
    private Integer change;
    private boolean waiting;
    private TextView message;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        lock = AppLock.get(this);
        lock.gateCreated();
        int requested = getIntent().getIntExtra(AppLock.CHANGE, Integer.MIN_VALUE);
        if (AppLock.valid(requested)) change = requested;
        ScrollView root = new ScrollView(this);
        root.setBackgroundColor(BACKGROUND);
        root.setFillViewport(true);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout body = column(this);
        body.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int pad = dp(this, 22);
        body.setPadding(pad, pad, pad, pad);
        root.addView(body);
        LinearLayout panel = card(body);
        panel.addView(icon(this,"shield",TEAL,MINT), dp(this,48), dp(this,48));
        gap(panel,16);
        text(panel, change == null ? "Slashview is locked" : "Confirm security change", 23,NAVY,true);
        gap(panel,8);
        message = text(panel,"Use your phone’s screen lock to continue.",16,MUTED,false);
        gap(panel,16);
        button(panel,change == null ? "Unlock" : "Confirm identity",true,this::authenticate);
        button(panel,change == null ? "Close Slashview" : "Cancel",false,this::cancel);
        setContentView(root);
        waiting = state != null && state.getBoolean("waiting");
        if (state == null) authenticate();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBoolean("waiting", waiting);
        super.onSaveInstanceState(out);
    }

    private void authenticate() {
        if (waiting || isFinishing()) return;
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        try {
            Intent auth = keyguard == null || !keyguard.isDeviceSecure() ? null :
                    keyguard.createConfirmDeviceCredentialIntent("Slashview",
                        change == null ? "Unlock Slashview" : "Confirm your app lock setting");
            if (auth != null) {
                waiting = true;
                startActivityForResult(auth, AUTH);
                return;
            }
        } catch (RuntimeException unavailable) { waiting = false; }
        message.setText("Set up a secure screen lock in Android settings, then try again.");
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != AUTH || !waiting || isFinishing()) return;
        waiting = false;
        if (result != RESULT_OK) {
            if (change != null) cancel();
            else message.setText("Unlock cancelled. Tap Unlock when you’re ready.");
            return;
        }
        lock.confirmed(change);
        if (change != null) Toast.makeText(this, lock.summary(), Toast.LENGTH_SHORT).show();
        finish();
    }

    private void cancel() {
        if (change != null && lock.open()) finish();
        else finishAffinity();
    }
    @Override public void onBackPressed() { cancel(); }
}
