package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** Common lifecycle for member and owner screens that show restricted book data. */
abstract class ShortCaseScreen extends Activity {
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    AccountClient client;
    LinearLayout root, body;
    TextView notice;
    AlertDialog dialog;
    android.app.Dialog bookZoomWindow;
    int generation;
    boolean foreground, busy;
    private ExamAccessMonitor examMonitor;

    private boolean requiresExamAccess() {
        return this instanceof ShortCaseBookActivity || this instanceof LongCaseBookActivity
                || (this instanceof BookApprovalActivity && ((BookApprovalActivity) this).book() != BookEdition.EXAM);
    }

    final boolean requireExamAccess() {
        if (!requiresExamAccess()) return true;
        if (!ExamAccess.approved(this)) { showExamLock(); return false; }
        if (foreground) {
            if (examMonitor == null) examMonitor = new ExamAccessMonitor(this, this::showExamLock);
            examMonitor.start();
        }
        return true;
    }

    private void showExamLock() {
        if (examMonitor != null) examMonitor.stop();
        clearExamState();
        screen("Exam Preparation · Access required");
        message("Register or sign in, enter your one-time exam password, and receive owner approval before studying.");
        OwnerUi.button(body, "Unlock Exam Preparation", true, () -> ExamAccess.open(this));
        OwnerUi.button(body, "Back", false, this::finish);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        client = new AccountClient(this);
        ScreenshotPolicy.apply(this, getWindow());
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        if (!requireExamAccess()) return;
        refresh();
    }

    @Override protected void onStop() {
        foreground = false;
        if (examMonitor != null) examMonitor.stop();
        generation++;
        busy = false;
        clearContent();
        super.onStop();
    }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    abstract void refresh();

    /** Drop reader authorization and navigation without deleting saved book grants or files. */
    void clearExamState() { }

    @Override public void onBackPressed() {
        if (requiresExamAccess() && !ExamAccess.approved(this)) {
            showExamLock();
            finish();
            return;
        }
        super.onBackPressed();
    }

    void clearContent() {
        if (bookZoomWindow != null) { bookZoomWindow.dismiss(); bookZoomWindow = null; }
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        if (root != null) root.removeAllViews();
    }

    void navigateUp() { onBackPressed(); }

    void screen(String title) {
        clearContent();
        generation++;
        busy = false;
        root = OwnerUi.column(this);
        root.setSaveFromParentEnabled(false);
        root.setBackgroundColor(OwnerUi.BACKGROUND);
        LinearLayout toolbar = OwnerUi.row(this);
        toolbar.setPadding(dp(6), dp(2), dp(12), dp(2));
        toolbar.setBackgroundColor(OwnerUi.WHITE);
        toolbar.addView(OwnerUi.iconButton(this, "back", "Back", this::navigateUp), dp(48), dp(48));
        OwnerUi.text(toolbar, title, 18, OwnerUi.INK, true);
        root.addView(toolbar, -1, -2);
        notice = OwnerUi.text(this, "", 14, OwnerUi.INK, false);
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.setBackgroundColor(OwnerUi.PALE_AMBER);
        notice.setPadding(dp(16), dp(10), dp(16), dp(10));
        root.addView(notice, -1, -2);
        message("");
        ScrollView scroll = new ScrollView(this);
        body = OwnerUi.column(this);
        body.setPadding(dp(16), dp(16), dp(16), dp(20));
        body.setSaveFromParentEnabled(false);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(root);
        root.requestApplyInsets();
    }

    void message(String value) {
        notice.setText(value);
        notice.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    int dp(int value) { return OwnerUi.dp(this, value); }

    boolean current(int version) {
        return foreground && !isFinishing() && !isDestroyed() && version == generation
                && (!requiresExamAccess() || ExamAccess.approved(this));
    }

    void downloadCase(StudyTransfer.Kind kind,String unit,String account,Runnable ready){
        if (!requireExamAccess()) return;
        android.os.PersistableBundle data=new android.os.PersistableBundle();
        data.putString("unit",unit);String token=client.session();
        if(token.isEmpty()||!StudyTransfer.enqueue(this,kind,account,data)){message("Could not queue the download.");return;}
        int view=generation;
        android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
        handler.post(new Runnable(){public void run(){
            if(!current(view)||!token.equals(client.session()))return;
            String status=StudyTransfer.status(ShortCaseScreen.this,kind,account,unit);
            if(StudyTransfer.pending(ShortCaseScreen.this,kind,account,unit)){
                message(status+" · You can leave Slashview.");handler.postDelayed(this,1000);
            }else if("Complete".equals(status)){ready.run();}else message(status);
        }});
    }

    void signIn() {
        screen("Book access");
        message("Sign in to your Slashview account to continue.");
        OwnerUi.button(body, "Open account", true,
                () -> startActivity(new Intent(this, AccountPreviewActivity.class)));
    }

    interface Response { void receive(AccountClient.Result result); }

    void call(String path, JSONObject payload, Response completed) {
        if (busy || !foreground || !requireExamAccess()) return;
        String token = client.session();
        if (token.isEmpty()) { signIn(); return; }
        busy = true;
        int version = generation;
        worker.execute(() -> {
            AccountClient.Result pending = null;
            try {
                if (token.equals(client.session())) pending = client.request(path, payload, token);
            } catch (Exception ignored) { }
            final AccountClient.Result result = pending;
            runOnUiThread(() -> {
                if (!current(version)) return;
                busy = false;
                if (!token.equals(client.session())) { refresh(); return; }
                if (result != null && result.status == 401) { client.clearSession(); signIn(); return; }
                completed.receive(result);
            });
        });
    }

    String failure(AccountClient.Result result) {
        return result == null ? "Could not connect. Check your connection and try again."
                : result.body.optString("error", "Could not complete this request.");
    }

    void showDialog(AlertDialog.Builder builder) {
        if (!requireExamAccess()) return;
        if (dialog != null) dialog.dismiss();
        dialog = builder.create();
        dialog.show();
        ScreenshotPolicy.protectPrivateWindow(this, dialog.getWindow());
    }
}
