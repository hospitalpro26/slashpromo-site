package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Only the access check uses the account API. The dashboard has no device or network input. */
public final class SmartMonitorActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable verifyAgain = this::verify;
    private AccountClient client;
    private OxfordClinicalOffline grant;
    private LinearLayout root, content;
    private TextView accessStatus;
    private WebView dashboard;
    private int generation;
    private boolean active, dashboardLabEnabled;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.apply(this, getWindow());
        client = new AccountClient(this);
        grant = OxfordClinicalOffline.smartMonitor(this, client);
        root = OwnerUi.column(this);
        root.setBackgroundColor(Color.WHITE);
        LinearLayout toolbar = OwnerUi.row(this);
        toolbar.addView(OwnerUi.iconButton(this, "back", "Back", this::finish),
                OwnerUi.dp(this, 48), OwnerUi.dp(this, 48));
        OwnerUi.text(toolbar, "Smart Monitor (Beta)", 18, OwnerUi.INK, true);
        root.addView(toolbar);
        accessStatus = OwnerUi.text(root, "", 13, OwnerUi.MUTED, false);
        accessStatus.setPadding(OwnerUi.dp(this,16), 0, OwnerUi.dp(this,16), OwnerUi.dp(this,8));
        content = OwnerUi.column(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
    }

    @Override protected void onResume() {
        super.onResume();
        active = true;
        verify();
    }

    @Override protected void onPause() {
        active = false;
        generation++;
        handler.removeCallbacks(verifyAgain);
        clearDashboard();
        super.onPause();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    private void verify() {
        if (!active) return;
        handler.removeCallbacks(verifyAgain);
        final int version = ++generation;
        final String token = client.session();
        if (token.isEmpty()) {
            grant.revoke();
            locked("Sign in to Slashview to check your demo access.");
            return;
        }
        if (dashboard == null) {
            content.removeAllViews();
            accessStatus.setText("Checking demo access…");
        }
        ConnectivityManager network = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        boolean offline = network != null && network.getActiveNetwork() == null;
        worker.execute(() -> {
            AccountClient.Result response = null;
            if (!offline) {
                try { response = client.request("/v1/smart-monitor/access", null, token); }
                catch (Exception unavailable) { /* Only previously authorized sessions may continue. */ }
            }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!active || generation != version) return;
                if (!token.equals(client.session())) { locked("Sign-in changed. Recheck demo access."); return; }
                if (result == null || result.status >= 500) {
                    try {
                        boolean labEnabled = grant.approval(token).optBoolean("labEnabled", false);
                        showDashboard("Offline demo · using this device’s last access check", labEnabled);
                    } catch (Exception noGrant) {
                        locked("Connect to verify member access before starting the offline demo.");
                    }
                } else if (result.ok() && Boolean.TRUE.equals(result.body.opt("enabled"))
                        && result.body.optString("accountId").matches("[a-f0-9]{32}")) {
                    boolean labEnabled = Boolean.TRUE.equals(result.body.opt("labEnabled"));
                    try { grant.accept(result.body.getString("accountId"), 1, token, labEnabled); }
                    catch (Exception unavailable) { grant.revoke(); }
                    showDashboard("Research demo · simulated input only", labEnabled);
                } else {
                    grant.revoke();
                    locked(result.ok() ? "Demo access is off. The owner can enable it in Owner Centre."
                            : "An active, approved Slashview account on this device is required.");
                }
                if (dashboard != null) handler.postDelayed(verifyAgain, 60_000);
            });
        });
    }

    private void locked(String reason) {
        clearDashboard();
        accessStatus.setText("Research demo");
        LinearLayout card = OwnerUi.card(content);
        OwnerUi.text(card, reason, 16, OwnerUi.INK, false);
        OwnerUi.button(card, "Check access", true, this::verify);
    }

    private void clearDashboard() {
        content.removeAllViews();
        if (dashboard != null) {
            dashboard.onPause();
            dashboard.stopLoading();
            dashboard.destroy();
            dashboard = null;
        }
    }

    private void showDashboard(String message, boolean labEnabled) {
        accessStatus.setText(message);
        if (dashboard != null && dashboardLabEnabled == labEnabled) return;
        clearDashboard();
        dashboardLabEnabled = labEnabled;
        String html;
        try (InputStream in = getResources().openRawResource(R.raw.smart_monitor_dashboard);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] bytes = new byte[4096];
            int count;
            while ((count = in.read(bytes)) != -1) out.write(bytes, 0, count);
            html = out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException unavailable) {
            locked("Could not load the bundled simulator.");
            return;
        }
        content.removeAllViews();
        dashboard = new WebView(this);
        dashboard.setSaveEnabled(false);
        dashboard.setSaveFromParentEnabled(false);
        WebSettings settings = dashboard.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setBlockNetworkLoads(true);
        settings.setDomStorageEnabled(false);
        settings.setGeolocationEnabled(false);
        dashboard.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) { return true; }
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) { return true; }
        });
        content.addView(dashboard, new LinearLayout.LayoutParams(-1, -1));
        if (labEnabled) html = html.replace("data-signal-lab=\"off\"", "data-signal-lab=\"on\"");
        String encoded = android.util.Base64.encodeToString(html.getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
        dashboard.loadData(encoded, "text/html; charset=utf-8", "base64");
    }
}
