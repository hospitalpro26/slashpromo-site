package com.slashpromo.app;

import android.net.ConnectivityManager;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;

abstract class BookApprovalActivity extends ShortCaseScreen {
    String approvedAccount="", approvedSession="";
    private OxfordClinicalOffline offline;
    private volatile int downloadTicket;
    @Override void screen(String title) { downloadTicket++; super.screen(title); }

    void download(PrivateBookDownload.Part[] parts, PrivateBookDownload.Installer install) {
        final String token = approvedSession, account = approvedAccount;
        if (token.isEmpty() || !token.equals(client.session()) || account.isEmpty()) { refresh(); return; }
        if (parts.length == 0) { refresh(); return; }
        if (disconnected()) { message("Connect to the internet to download this book. Completed portions are saved."); return; }
        long bytes = 0;
        for (PrivateBookDownload.Part part : parts) {
            if (part.edition != book()) throw new IllegalArgumentException("Wrong book");
            bytes += part.bytes;
        }
        final long total = bytes;
        screen("Download " + book().title);
        final int ticket = downloadTicket;
        OwnerUi.text(body, "Keep this screen open. If you leave, tap download again to resume.", 16, OwnerUi.INK, false);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100); body.addView(bar,-1,-2);
        TextView amount = OwnerUi.text(body, "Connecting…", 16, OwnerUi.TEAL, true);
        OwnerUi.button(body, "Pause download", false, this::refresh);
        java.io.File root = new java.io.File(getNoBackupFilesDir(), "private-book-downloads");
        worker.execute(() -> {
            long finished = 0;
            try {
                for (PrivateBookDownload.Part part : parts) {
                    long previous = finished;
                    PrivateBookDownload.install(root, client, account, token, part, () -> ticket == downloadTicket,
                        received -> runOnUiThread(() -> {
                            if (ticket != downloadTicket) return;
                            long count = previous + received;
                            bar.setProgress((int)(count*100/total));
                            amount.setText(count == total ? "Verifying and installing…" :
                                Math.round(count/1000000.0)+" of "+Math.round(total/1000000.0)+" MB");
                        }), install);
                    finished += part.bytes;
                }
                runOnUiThread(() -> { if (ticket == downloadTicket) refresh(); });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (ticket != downloadTicket) return;
                    if (error instanceof PrivateBookDownload.AccessChanged || !token.equals(client.session())) { refresh(); return; }
                    String msg = error.getMessage();
                    message(error instanceof java.io.IOException && msg != null ? msg : "Could not finish the download.");
                    OwnerUi.button(body, "Back to book", true, this::refresh);
                });
            }
        });
    }
    abstract BookEdition book();
    abstract void approved(String account,String token);
    abstract void clearBook();
    abstract boolean showOfflineNotice();
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        offline=new OxfordClinicalOffline(this,client,book());
    }
    private final Handler accessTimer = new Handler(Looper.getMainLooper());
    private final Runnable verifyOpenReader = new Runnable() {
        @Override public void run() {
            if (!foreground || approvedSession.isEmpty()) return;
            accessTimer.postDelayed(this, 60_000L);
            String token = approvedSession;
            if (!token.equals(client.session())) { refresh(); return; }
            if (disconnected()) {
                if (!approvedAccount.equals(cachedAccount(token))) refresh();
                return;
            }
            call(book().access, null, result -> {
                if (result == null || result.status >= 500) {
                    if (!approvedAccount.equals(cachedAccount(token))) refresh();
                    return;
                }
                if (result.ok() && "approved".equals(result.body.optString("status"))
                        && approvedAccount.equals(result.body.optString("accountId"))) {
                    try { offline.accept(approvedAccount, result.body.optInt("revision"), token); }
                    catch (Exception unavailable) { /* The online approval is still valid. */ }
                    return;
                }
                forgetAccess();
                showCode(result.ok() ? result.body.optString("status", "locked") : "locked");
            });
        }
    };

    private String cachedAccount(String token) {
        try { return offline.current(token); }
        catch (Exception expired) { return ""; }
    }

    private boolean disconnected() {
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        return network != null && network.getActiveNetwork() == null;
    }


    @Override void refresh() {
        accessTimer.removeCallbacks(verifyOpenReader);
        screen(book().title);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { forgetAccess(); signIn(); return; }
        if (disconnected() && useCachedApproval(token)) return;
        message("Checking "+book().title+" approval…");
        call(book().access, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status >= 500) && useCachedApproval(token)) return;
                if (result != null && (result.status == 401 || result.status == 403)) forgetAccess();
                message(result != null && result.status == 403 ? "Owner approval is required." :
                        "Could not verify your approval. Reconnect and try again.");
                OwnerUi.button(body, "Retry access check", true, this::refresh);
                return;
            }
            String status = result.body.optString("status", "locked");
            String account = result.body.optString("accountId");
            if ("approved".equals(status) && account.matches("[a-f0-9]{32}")) {
                try { offline.accept(account, result.body.optInt("revision"), token); }
                catch (Exception unavailable) { /* The current online approval is still valid. */ }
                accessGranted(account, token);
            } else {
                forgetAccess();
                showCode(status);
            }
        });
    }

    private boolean useCachedApproval(String token) {
        String account = cachedAccount(token);
        if (account.isEmpty()) return false;
        accessGranted(account, token);
        if (showOfflineNotice() && notice.getText().length() == 0)
            message("Offline access · reconnect within 30 days to renew approval");
        return true;
    }


    private void showCode(String status){
        screen(book().title+" · Access");
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,book().title+" · "+book().subtitle,20,OwnerUi.INK,true);
        OwnerUi.text(card,"Use the personal code issued for this book in Owner Centre.",14,OwnerUi.MUTED,false);
        if("pending".equals(status)){
            OwnerUi.text(body,"Awaiting owner approval",20,OwnerUi.INK,true);
            OwnerUi.text(body,"Your one-time code was accepted and cannot be used again. The owner must approve your account.",15,OwnerUi.MUTED,false);
            OwnerUi.button(body,"Check approval",true,this::refresh);return;
        }
        OwnerUi.text(body,"Enter your personal one-time code",18,OwnerUi.INK,true);
        EditText code=new EditText(this);code.setSingleLine(true);
        code.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setHint("XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX");
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(39)});
        OwnerUi.styleField(code);body.addView(code);
        OwnerUi.button(body,"Request owner approval",true,()->{
            String candidate=code.getText().toString().replaceAll("[ -]","").trim();
            if(!candidate.matches("(?i)[a-f0-9]{32}")){code.setError("Enter the unique code issued to your account.");return;}
            call(book().request,OxfordClinicalService.changes("code",candidate),response->{
                if(response!=null&&response.ok())showCode(response.body.optString("status","pending"));
                else message(failure(response));
            });
        });
        if("revoked".equals(status))message("Your previous approval was revoked. Request a new code from the owner.");
    }


    private void forgetAccess(){
        accessTimer.removeCallbacks(verifyOpenReader);offline.revoke();
        approvedAccount=approvedSession="";clearBook();
    }
    private void accessGranted(String account,String token){
        approvedAccount=account;approvedSession=token;
        accessTimer.removeCallbacks(verifyOpenReader);accessTimer.postDelayed(verifyOpenReader,60_000L);
        approved(account,token);
    }
    boolean canRead(int version){return current(version)&&!approvedSession.isEmpty()&&approvedSession.equals(client.session());}
    @Override protected void onStop(){
        downloadTicket++;accessTimer.removeCallbacks(verifyOpenReader);approvedAccount=approvedSession="";super.onStop();
    }
}
