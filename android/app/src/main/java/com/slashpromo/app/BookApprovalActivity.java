package com.slashpromo.app;

import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;

abstract class BookApprovalActivity extends ShortCaseScreen {
    String approvedAccount="", approvedSession="";
    private OxfordClinicalOffline offline;
    private final Handler downloads=new Handler(Looper.getMainLooper());
    private void showTransfer(StudyTransfer.Kind kind){
        if (!requireExamAccess()) return;
        screen(kind.title);
        final int view=generation;
        final String account=approvedAccount;
        OwnerUi.text(body,"You can leave Slashview while Android downloads this material.",16,OwnerUi.INK,false);
        TextView progress=OwnerUi.text(body,"Queued",16,OwnerUi.TEAL,true);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);bar.setIndeterminate(true);
        body.addView(bar,new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,OwnerUi.dp(this,12)));
        Button read=OwnerUi.button(body,kind.subject==null?"Read downloaded book":"Open downloaded MCQs",true,()->approved(account,approvedSession));
        read.setVisibility(hasInstalledBook(account)?View.VISIBLE:View.GONE);
        Button pause=OwnerUi.button(body,"Pause download",false,()->{StudyTransfer.cancel(this,kind,account);refresh();});
        Button retry=OwnerUi.button(body,"Resume / retry download",true,()->startTransfer(kind));
        retry.setVisibility(View.GONE);
        Button approval=OwnerUi.button(body,"Check offline approval",true,this::refresh);
        approval.setVisibility(View.GONE);
        downloads.post(new Runnable(){public void run(){
            if(!canRead(view))return;
            DownloadProgress value=StudyTransfer.progress(BookApprovalActivity.this,kind,account);
            boolean pending=StudyTransfer.pending(BookApprovalActivity.this,kind,account);
            boolean installed=hasInstalledBook(account);
            boolean ready=value.stage==DownloadProgress.Stage.READY&&(kind!=StudyTransfer.Kind.DAVIDSON||installed);
            progress.setText(ready?(value.detail().startsWith("Offline copy")?value.detail()+" · 100%":"Download complete · 100%"):value.stage==DownloadProgress.Stage.READY
                    ?"Downloaded files are unavailable. Please download again.":value.detail());
            bar.setIndeterminate(!value.determinate());
            if(value.determinate())bar.setProgress(value.percent());
            bar.setVisibility(value.active()||ready?View.VISIBLE:View.GONE);
            pause.setVisibility(pending?View.VISIBLE:View.GONE);
            read.setVisibility(installed||ready?View.VISIBLE:View.GONE);
            if(!pending){
                approval.setVisibility(value.stage==DownloadProgress.Stage.SAVED?View.VISIBLE:View.GONE);
                retry.setVisibility(ready||value.stage==DownloadProgress.Stage.SAVED?View.GONE:View.VISIBLE);
                if(ready)transferReady(kind);
                return;
            }
            downloads.postDelayed(this,500);
        }});
    }
    void startTransfer(StudyTransfer.Kind kind){
        if (!requireExamAccess()) return;
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){refresh();return;}
        if(!StudyTransfer.enqueue(this,kind,approvedAccount,new PersistableBundle())){message("Android could not queue the download. Please retry.");return;}
        showTransfer(kind);
    }
    abstract BookEdition book();
    abstract void approved(String account,String token);
    abstract void clearBook();
    abstract boolean showOfflineNotice();
    boolean hasInstalledBook(String account){return false;}
    void transferReady(StudyTransfer.Kind kind) { }
    void showDownloads(StudyTransfer.Kind kind){showTransfer(kind);}
    void renewOfflineAccess(){refresh();}
    String offlineAccount(){return cachedAccount(client.session());}
    long offlineValidUntil(){
        try{
            org.json.JSONObject grant=offline.approval(client.session());
            if(!approvedAccount.equals(grant.getString("account")))return 0;
            return grant.getLong("wall")+OxfordClinicalOffline.VALIDITY;
        }catch(Exception unavailable){return 0;}
    }
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        offline=new OxfordClinicalOffline(this,client,BookEdition.EXAM);
    }
    // The screen's ExamAccessMonitor revalidates the same ticket for every book.
    private String cachedAccount(String token) {
        try { return offline.current(token); }
        catch (Exception expired) { return ""; }
    }

    private boolean disconnected() {
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        if(network==null)return true;
        NetworkCapabilities capabilities=network.getNetworkCapabilities(network.getActiveNetwork());
        return capabilities==null || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                || !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }
    private boolean noNetwork(){
        ConnectivityManager network=(ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
        return network==null || network.getActiveNetwork()==null;
    }


    @Override void refresh() {
        if (!requireExamAccess()) return;
        screen(book().title);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { forgetAccess(); signIn(); return; }
        if (disconnected()) {
            if (useCachedApproval(token)) return;
            if (noNetwork()) {
                // No network is not a revocation. Keep downloaded files and the existing ticket.
                clearBook();
                screen(book().title+" · Offline access");
                message("Connect once to verify your Google registration and exam access. Your downloads are kept.");
                OwnerUi.button(body,"Check offline access",true,this::refresh);
                return;
            }
        }
        message("Checking "+book().title+" access…");
        call(book().access, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status == 429 || result.status >= 500) && useCachedApproval(token)) return;
                if (result != null && (result.status == 401 || result.status == 403)) forgetAccess();
                message("Could not verify your exam access. Reconnect and try again.");
                OwnerUi.button(body, "Retry access check", true, this::refresh);
                return;
            }
            if (book() == BookEdition.EXAM) {
                handleExamResponse(result.body, token);
                return;
            }
            String status = result.body.optString("status", "locked");
            String account = result.body.optString("accountId");
            if ("approved".equals(status) && account.matches("[a-f0-9]{32}")) {
                accessGranted(account, token);
            } else {
                showExamLock();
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


    private void handleExamResponse(org.json.JSONObject response, String token) {
        String status = response.optString("status");
        if ("approved".equals(status)) {
            try {
                offline.acceptExam(response, token);
            } catch (Exception invalid) {
                forgetAccess();
                screen("Exam Preparation · Access");
                message("Could not verify and save your exam permissions. Reconnect and check access again.");
                OwnerUi.button(body, "Retry access check", true, this::refresh);
                return;
            }
            approved(response.optString("accountId"), token);
            return;
        }
        forgetAccess();
        if ("google_required".equals(status) || !Boolean.TRUE.equals(response.opt("googleLinked"))) {
            signIn();
            return;
        }
        screen("Exam Preparation · Access");
        if ("blocked".equals(status)) {
            message("The owner has restricted your access to Exam Preparation.");
            OwnerUi.button(body, "Check access", true, this::refresh);
            return;
        }
        if ("pending".equals(status)) {
            message("Your earlier request is awaiting owner approval. No new password is needed.");
            OwnerUi.button(body, "Check access", true, this::refresh);
            return;
        }
        OwnerUi.text(body, "Enter your one-time exam password", 20, OwnerUi.INK, true);
        OwnerUi.text(body, "Use the personal password issued by the owner. It unlocks all permitted sections for this Google account.", 16, OwnerUi.MUTED, false);
        EditText code = new EditText(this);
        code.setSingleLine(true);
        code.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setHint("XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX");
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(39)});
        OwnerUi.styleField(code);
        body.addView(code);
        OwnerUi.button(body, "Unlock Exam Preparation", true, () -> {
            String candidate = code.getText().toString().replaceAll("[ -]", "").trim();
            if (!candidate.matches("(?i)[a-f0-9]{32}")) {
                code.setError("Enter the password issued to your account.");
                return;
            }
            if (!token.equals(client.session())) { refresh(); return; }
            call(BookEdition.EXAM.request, OxfordClinicalService.changes("code", candidate), result -> {
                code.setText("");
                if (result != null && (result.ok() || "google_required".equals(result.body.optString("status"))))
                    handleExamResponse(result.body, token);
                else message(failure(result));
            });
        });
        OwnerUi.button(body, "Check access", false, this::refresh);
        if ("revoked".equals(status)) message("Your previous access was revoked. Request a new password from the owner.");
    }

    @Override void clearExamState(){
        StudySharing.section(this, "");
        downloads.removeCallbacksAndMessages(null);
        approvedAccount=approvedSession="";
        clearBook();
    }

    private void forgetAccess(){
        StudySharing.section(this, "");
        offline.revoke();
        approvedAccount=approvedSession="";clearBook();
    }
    private void accessGranted(String account,String token){
        if (!requireExamAccess()) return;
        if (book() == BookEdition.EXAM) { approved(account, token); return; }
        approvedAccount=account;approvedSession=token;
        StudySharing.section(this, book().name().toLowerCase(java.util.Locale.ROOT));
        for(StudyTransfer.Kind kind:StudyTransfer.Kind.values()){
            if(kind.edition==book()&&StudyTransfer.pending(this,kind,account)&&!hasInstalledBook(account)
                    &&StudyTransfer.examApprovedFor(this,kind,account)){showTransfer(kind);return;}
        }
        approved(account,token);
    }
    boolean canRead(int version){return current(version)&&!approvedSession.isEmpty()&&approvedSession.equals(client.session());}
    @Override protected void onPause(){
        ReadAloud.stop(this);
        super.onPause();
    }
    @Override protected void onStop(){
        downloads.removeCallbacksAndMessages(null);approvedAccount=approvedSession="";super.onStop();
    }
}
