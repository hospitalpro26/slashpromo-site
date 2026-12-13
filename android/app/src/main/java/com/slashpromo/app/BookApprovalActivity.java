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
        Button read=OwnerUi.button(body,"Read downloaded book",true,()->approved(account,approvedSession));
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
            progress.setText(ready?"Download complete · 100%":value.stage==DownloadProgress.Stage.READY
                    ?"Downloaded files are unavailable. Please download again.":value.detail());
            bar.setIndeterminate(!value.determinate());
            if(value.determinate())bar.setProgress(value.percent());
            bar.setVisibility(value.active()||ready?View.VISIBLE:View.GONE);
            pause.setVisibility(pending?View.VISIBLE:View.GONE);
            read.setVisibility(installed||ready?View.VISIBLE:View.GONE);
            if(!pending){
                approval.setVisibility(value.stage==DownloadProgress.Stage.SAVED?View.VISIBLE:View.GONE);
                retry.setVisibility(ready||value.stage==DownloadProgress.Stage.SAVED?View.GONE:View.VISIBLE);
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
        accessTimer.removeCallbacks(verifyOpenReader);
        screen(book().title);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { forgetAccess(); signIn(); return; }
        if (disconnected()) {
            if (useCachedApproval(token)) return;
            if ((book()==BookEdition.DAVIDSON || book()==BookEdition.TIPS || book()==BookEdition.EXAM) && noNetwork()) {
                // No network is not a revocation. Keep downloaded files and the existing ticket.
                clearBook();
                screen(book().title+" · Offline access");
                message("Connect once to confirm or renew offline access. Your downloaded book is kept on this device.");
                OwnerUi.button(body,"Check offline access",true,this::refresh);
                return;
            }
        }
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
                if(!account.equals(cachedAccount(token)))
                    message("Online reading is available, but offline access could not be saved. Reconnect and check offline access before travelling.");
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
        OwnerUi.text(card,book()==BookEdition.EXAM ? "Use your personal Exam Preparation password issued in Owner Centre. An account and owner approval are required." : "Use the personal code issued for this book in Owner Centre.",14,OwnerUi.MUTED,false);
        if("pending".equals(status)){
            OwnerUi.text(body,"Awaiting owner approval",20,OwnerUi.INK,true);
            OwnerUi.text(body,"Your one-time code was accepted and cannot be used again. The owner must approve your account.",15,OwnerUi.MUTED,false);
            OwnerUi.button(body,"Check approval",true,this::refresh);return;
        }
        OwnerUi.text(body,book()==BookEdition.EXAM ? "Enter your one-time exam password" : "Enter your personal one-time code",18,OwnerUi.INK,true);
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
                if(response!=null&&response.ok()){
                    if("approved".equals(response.body.optString("status")))refresh();
                    else showCode(response.body.optString("status","pending"));
                }
                else message(failure(response));
            });
        });
        if("revoked".equals(status))message("Your previous approval was revoked. Request a new code from the owner.");
    }


    @Override void clearExamState(){
        StudySharing.section(this, "");
        downloads.removeCallbacksAndMessages(null);
        accessTimer.removeCallbacks(verifyOpenReader);
        approvedAccount=approvedSession="";
        clearBook();
    }

    private void forgetAccess(){
        StudySharing.section(this, "");
        accessTimer.removeCallbacks(verifyOpenReader);offline.revoke();
        approvedAccount=approvedSession="";clearBook();
    }
    private void accessGranted(String account,String token){
        if (!requireExamAccess()) return;
        approvedAccount=account;approvedSession=token;
        StudySharing.section(this, book().name().toLowerCase(java.util.Locale.ROOT));
        accessTimer.removeCallbacks(verifyOpenReader);accessTimer.postDelayed(verifyOpenReader,60_000L);
        for(StudyTransfer.Kind kind:StudyTransfer.Kind.values()){
            if(kind.edition==book()&&StudyTransfer.pending(this,kind,account)&&!hasInstalledBook(account)){showTransfer(kind);return;}
        }
        approved(account,token);
    }
    boolean canRead(int version){return current(version)&&!approvedSession.isEmpty()&&approvedSession.equals(client.session());}
    @Override protected void onStop(){
        downloads.removeCallbacksAndMessages(null);accessTimer.removeCallbacks(verifyOpenReader);approvedAccount=approvedSession="";super.onStop();
    }
}
