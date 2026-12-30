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

    private String examSection() {
        if (this instanceof VivaExaminerActivity) return VivaExaminerActivity.SECTION;
        if (this instanceof ShortCaseBookActivity) return "short-cases";
        if (this instanceof LongCaseBookActivity || this instanceof DrsClinicalActivity) return "long-cases";
        if (this instanceof BookApprovalActivity) {
            BookEdition edition = ((BookApprovalActivity) this).book();
            if (edition != BookEdition.EXAM) return edition.slug;
        }
        return null;
    }

    private boolean hasSectionAccess() {
        String section = examSection();
        return section == null || ExamPolicy.allowed(this, section);
    }

    final boolean requireExamAccess() {
        if (examSection() == null) return true;
        if (!hasSectionAccess()) { showExamLock(); return false; }
        if (foreground) {
            if (examMonitor == null) examMonitor = new ExamAccessMonitor(this, this::showExamLock,
                    this::examPolicyChanged);
            examMonitor.start();
        }
        return true;
    }

    private void examPolicyChanged() {
        if (!hasSectionAccess()) { showExamLock(); return; }
        // Refresh both the MCQ entry and any visible share buttons on a permission change.
        if (this instanceof TipsActivity || this instanceof CmdtActivity) refresh();
    }

    final void showExamLock() {
        if (examMonitor != null) examMonitor.stop();
        clearExamState();
        if (ExamAccess.approved(this)) {
            screen("Exam Preparation · Section restricted");
            message("The owner has restricted this section for your account. Your downloads are kept.");
            OwnerUi.button(body, "Check section access", true, () -> ExamAccess.open(this));
        } else {
            screen("Exam Preparation · Access required");
            message("Sign in with Google and enter your one-time exam password to open all permitted sections.");
            OwnerUi.button(body, "Unlock Exam Preparation", true, () -> ExamAccess.open(this));
        }
        OwnerUi.button(body, "Back", false, this::finish);
    }

    /** Child endpoints inherit exam access. Never route a denial to another password form. */
    private boolean checkSectionResponse(String path, String token, AccountClient.Result result) {
        String section = examSection();
        if (section == null || !path.equals("/v1/" + section + "/access")
                || result == null || result.status >= 500 || result.status == 429) return true;
        String status = result.body.optString("status");
        if (result.ok() && ("approved".equals(status) || "blocked".equals(status))) {
            try {
                new OxfordClinicalOffline(this, client, BookEdition.EXAM).updateExamPolicy(result.body, token);
                if ("approved".equals(status) && hasSectionAccess()) return true;
                showExamLock();
                return false;
            } catch (Exception invalid) { /* Require a fresh master check below. */ }
        }
        // A missing policy, mismatched account or explicit exam denial invalidates the old ticket.
        ExamAccess.revoke(this);
        showExamLock();
        return false;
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
        if (isFinishing() || isChangingConfigurations() || !pauseReader()) clearContent();
        super.onStop();
    }

    /** A reader may keep a hidden view if it revalidates access before showing it again. */
    boolean pauseReader() { return false; }

    @Override protected void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }

    abstract void refresh();

    /** Drop reader authorization and navigation without deleting saved book grants or files. */
    void clearExamState() { }

    @Override public void onBackPressed() {
        if (!hasSectionAccess()) {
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
                && hasSectionAccess();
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
                if (result != null && result.status == 401) {
                    client.clearSession();
                    if (examSection() == null) signIn(); else showExamLock();
                    return;
                }
                if (checkSectionResponse(path, token, result)) completed.receive(result);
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
