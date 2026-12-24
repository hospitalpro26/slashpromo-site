package com.slashpromo.app;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.*;
import android.system.Os;
import java.io.*;
import java.util.HashMap;
import java.util.UUID;

/** User-requested transfers. The scheduler owns the request across screen and process changes. */
public final class StudyTransfer extends JobService {
    enum Kind {
        UPDATE(8510,"Slashview update",null), CMDT(8511,"CMDT 2026",BookEdition.CMDT),
        OXFORD(8512,"Oxford Handbook",BookEdition.OXFORD),
        CARDIO(8513,CmdtMcqBank.Subject.CARDIO), LUNG(8514,CmdtMcqBank.Subject.LUNG),
        HEME(8515,CmdtMcqBank.Subject.HEME), GI(8516,CmdtMcqBank.Subject.GI),
        OBGYN(8517,CmdtMcqBank.Subject.OBGYN), RHEUM(8518,CmdtMcqBank.Subject.RHEUM),
        RENAL(8519,CmdtMcqBank.Subject.RENAL), NEURO(8520,CmdtMcqBank.Subject.NEURO),
        ENDO(8521,CmdtMcqBank.Subject.ENDO), ID(8522,CmdtMcqBank.Subject.ID), EMERGENCY(8523,CmdtMcqBank.Subject.EMERGENCY),
        ONC(8524,CmdtMcqBank.Subject.ONC),
        ORTHO(8525,CmdtMcqBank.Subject.ORTHO),
        SEX(8526,CmdtMcqBank.Subject.SEX),
        GENERAL(8527,CmdtMcqBank.Subject.GENERAL),
        SENSE(8528,CmdtMcqBank.Subject.SENSE),
        DAVIDSON(8529,"Davidson’s Medicine",BookEdition.DAVIDSON),
        DICTIONARY(8530,"Medical Dictionary",null),
        ENGLISH(8531,"English Dictionary",null),
        SHORT(8600,"ABM Short Cases",null), LONG(8700,"ABM Long Cases",null);
        final int id; final String title; final BookEdition edition;
        final CmdtMcqBank.Subject subject;
        Kind(int id,String title,BookEdition edition){this.id=id;this.title=title;this.edition=edition;this.subject=null;}
        Kind(int id,CmdtMcqBank.Subject subject){
            this.id=id;this.subject=subject;this.title=subject.label+" MCQs";this.edition=BookEdition.CMDT;
        }
        static Kind forBank(CmdtMcqBank.Subject subject){
            for(Kind kind:values())if(kind.subject==subject && subject!=null)return kind;
            throw new IllegalArgumentException("Unknown question bank");
        }
    }
    private static final String CHANNEL="user_downloads";
    private static final String QUEUED="Waiting for Android and a network connection";
    private final HashMap<Integer,Thread> running=new HashMap<>();
    private final Handler main=new Handler(Looper.getMainLooper());

    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("user_downloads",MODE_PRIVATE);}
    private static int jobId(Kind kind,String unit){
        if(kind==Kind.SHORT)return kind.id+ShortCaseChapter.valueOf(unit).ordinal();
        if(kind==Kind.LONG)return kind.id+LongCaseBookActivity.SystemGroup.valueOf(unit).ordinal();
        return kind.id;
    }
    private static String key(Kind k,String account,String unit){return k.name()+"."+account+"."+unit;}
    private static String key(PersistableBundle b){return key(Kind.valueOf(b.getString("kind")),b.getString("account"),b.getString("unit",""));}
    static String status(Context c,Kind k,String account){return status(c,k,account,"");}
    static String status(Context c,Kind k,String account,String unit){return prefs(c).getString(key(k,account,unit),QUEUED);}
    static DownloadProgress progress(Context c,Kind kind,String account){return progress(c,kind,account,"");}
    static DownloadProgress progress(Context c,Kind kind,String account,String unit){
        DownloadProgress result=DownloadProgress.read(prefs(c),key(kind,account,unit));
        if(result.active()&&!pending(c,kind,account,unit))
            return new DownloadProgress(DownloadProgress.Stage.PAUSED,result.received,result.total,
                    "Download paused. Tap download to resume.");
        return result;
    }
    static void saveProgress(Context c,Kind kind,String account,String unit,DownloadProgress progress){
        SharedPreferences.Editor edit=prefs(c).edit();progress.save(edit,key(kind,account,unit));edit.apply();
    }
    static boolean pending(Context c,Kind k,String account){return pending(c,k,account,"");}
    static boolean pending(Context c,Kind k,String account,String unit){
        JobInfo job=c.getSystemService(JobScheduler.class).getPendingJob(jobId(k,unit));
        return job!=null && account.equals(job.getExtras().getString("account"));
    }
    static boolean examApprovedFor(Context context,Kind kind,String account){
        if(kind==Kind.UPDATE || kind==Kind.DICTIONARY || kind==Kind.ENGLISH)return true;
        // Only the full CMDT archive includes original.pdf. Question banks are separate.
        if(kind==Kind.CMDT)return account!=null&&!account.isEmpty()&&ExamPolicy.originalPdf(context,account);
        String section=kind==Kind.SHORT?"short-cases":kind==Kind.LONG?"long-cases":kind.edition.slug;
        return ExamPolicy.allowed(context,section,account);
    }
    static boolean enqueue(Context c,Kind k,String account,PersistableBundle info){
        if(k!=Kind.UPDATE&&k!=Kind.DICTIONARY&&k!=Kind.ENGLISH&&(account==null||!account.matches("[a-f0-9]{32}")||!examApprovedFor(c,k,account)))return false;
        String unit=info.getString("unit","");
        if(pending(c,k,account,unit))return true;
        info.putString("account",account);info.putString("kind",k.name());
        info.putString("request",UUID.randomUUID().toString());
        JobInfo.Builder builder=new JobInfo.Builder(jobId(k,unit),new ComponentName(c,StudyTransfer.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setExtras(info);
        if(Build.VERSION.SDK_INT>=34)builder.setUserInitiated(true);
        else if(Build.VERSION.SDK_INT>=28)builder.setImportantWhileForeground(true);
        String key=key(info);
        SharedPreferences.Editor edit=prefs(c).edit().putString(key+".request",info.getString("request")).remove(key+".failures");
        new DownloadProgress(DownloadProgress.Stage.QUEUED,0,0,QUEUED).save(edit,key);edit.apply();
        boolean scheduled=c.getSystemService(JobScheduler.class).schedule(builder.build())==JobScheduler.RESULT_SUCCESS;
        if(!scheduled)saveProgress(c,k,account,unit,new DownloadProgress(DownloadProgress.Stage.ERROR,0,0,
                "Android could not queue the download. Please retry."));
        return scheduled;
    }
    static void cancel(Context c,Kind kind,String account){
        cancel(c,kind,account,"");
    }
    static void cancel(Context c,Kind kind,String account,String unit){
        if(!pending(c,kind,account,unit))return;
        String key=key(kind,account,unit);
        DownloadProgress previous=DownloadProgress.read(prefs(c),key);
        SharedPreferences.Editor edit=prefs(c).edit().remove(key+".request");
        new DownloadProgress(DownloadProgress.Stage.PAUSED,previous.received,previous.total,"Paused · Tap download to resume").save(edit,key);
        edit.apply();
        c.getSystemService(JobScheduler.class).cancel(jobId(kind,unit));
    }
    private Notification notification(Kind k,DownloadProgress progress){
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(
                new NotificationChannel(CHANNEL,"Slashview downloads",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        Class<?> target;
        switch(k){
            case DICTIONARY:target=MedicalDictionaryActivity.class;break;
            case ENGLISH:target=EnglishDictionaryActivity.class;break;
            case UPDATE:target=UpdateActivity.class;break;
            case DAVIDSON:target=DavidsonActivity.class;break;
            case OXFORD:target=OxfordClinicalActivity.class;break;
            case SHORT:target=ShortCaseBookActivity.class;break;
            case LONG:target=LongCaseBookActivity.class;break;
            default:target=CmdtActivity.class;
        }
        PendingIntent open=PendingIntent.getActivity(this,k.id,AppLock.entry(new Intent(this,target)),PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(k.title)
                .setContentText(progress.detail()).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true)
                .setProgress(100,Math.max(0,progress.percent()),!progress.determinate()).build();
    }
    private boolean valid(PersistableBundle info){
        String key=key(info);
        return info.getString("request").equals(prefs(this).getString(key+".request",""));
    }
    private boolean authorized(PersistableBundle info){
        return examApprovedFor(this,Kind.valueOf(info.getString("kind")),info.getString("account"));
    }
    private boolean active(PersistableBundle info){return valid(info)&&authorized(info);}
    private void update(JobParameters job,DownloadProgress progress){
        PersistableBundle info=job.getExtras();
        if(!valid(info))return;
        Kind k=Kind.valueOf(info.getString("kind"));
        SharedPreferences.Editor edit=prefs(this).edit();progress.save(edit,key(info));edit.apply();
        if(Build.VERSION.SDK_INT>=34 && job.isUserInitiatedJob()){
            setNotification(job,job.getJobId(),notification(k,progress),JOB_END_NOTIFICATION_POLICY_REMOVE);
        }
    }
    private void stage(JobParameters job,DownloadProgress.Stage stage,String message){
        DownloadProgress previous=DownloadProgress.read(prefs(this),key(job.getExtras()));
        update(job,new DownloadProgress(stage,previous.received,previous.total,message));
    }
    @Override public boolean onStartJob(JobParameters job){
        PersistableBundle info=job.getExtras();
        if(!valid(info))return false;
        if(!authorized(info)){
            stage(job,DownloadProgress.Stage.PAUSED,"Open Exam Preparation to check access to this section.");
            return false;
        }
        stage(job,DownloadProgress.Stage.CONNECTING,"Connecting…");
        Thread thread=new Thread(()->runTransfer(job),"Slashview transfer "+job.getJobId());
        running.put(job.getJobId(),thread);thread.start();return true;
    }
    private void runTransfer(JobParameters job){
        PersistableBundle info=job.getExtras();Kind k=Kind.valueOf(info.getString("kind"));
        String account=info.getString("account"),key=key(info);
        Thread self=Thread.currentThread();
        boolean retry=false; String result="Complete";
        DownloadProgress.Stage resultStage=DownloadProgress.Stage.READY;
        try {
            if(!authorized(info))throw new PrivateBookDownload.AccessChanged();
            if(k==Kind.UPDATE){
                long version=info.getLong("version");String digest=info.getString("digest");
                if(!UpdateActivity.manualDownload(this,version,digest,n->{
                    if(!self.isInterrupted())stage(job,n<0?DownloadProgress.Stage.VERIFYING:DownloadProgress.Stage.DOWNLOADING,
                            n<0?"Verifying the update…":"Downloading · "+Math.min(99,n)+"%");
                }))throw new IOException("Another update is being verified.");
            } else if(k==Kind.DICTIONARY || k==Kind.ENGLISH){
                result=MedicalDictionary.download(this,info.getString("selection",""),new MedicalDictionary.Transfer(){
                    public boolean active(){return !self.isInterrupted() && valid(info);}
                    public void update(DownloadProgress progress){StudyTransfer.this.update(job,progress);}
                },k==Kind.ENGLISH);
            } else if(k==Kind.SHORT||k==Kind.LONG){
                downloadCases(job,k,account);
            } else {
                AccountClient client=new AccountClient(this);String token=client.session();
                approve(client,k,account,token);
                if(k.subject!=null){
                    CmdtMcqBank.Subject bank=k.subject;
                    AccountClient.Result data=client.request(bank.path,null,token);
                    checkResponse(data);approve(client,k,account,token);
                    if(self.isInterrupted()||!active(info))throw new InterruptedIOException();
                    CmdtMcqBank.install(this,account,bank,data.body);
                }else{
                    stage(job,DownloadProgress.Stage.CONNECTING,"Checking for new material…");
                    org.json.JSONObject latest=BookRefresh.index();
                    boolean changed=false;
                    for(PrivateBookDownload.Part part:PrivateBookDownload.Part.values()){
                        if(part.edition!=k.edition)continue;
                        File dest=k==Kind.DAVIDSON?DavidsonBook.directory(this,account):k==Kind.CMDT?CmdtBook.directory(this,account):new File(
                                new File(getNoBackupFilesDir(),k.edition.folder),
                                account+(part==PrivateBookDownload.Part.OXFORD_PRINT?"-eleventh-edition.pdf":"-topic-study.zip"));
                        BookRefresh wanted=new BookRefresh(latest,part);
                        stage(job,DownloadProgress.Stage.VERIFYING,"Checking offline copy…");
                        if(wanted.current(dest))continue;
                        changed=true;
                        PrivateBookDownload.install(new File(getNoBackupFilesDir(),"private-book-downloads"),
                            client,account,token,part,wanted,()->!self.isInterrupted()&&active(info),
                            new PrivateBookDownload.Progress(){
                                public void update(long received){
                                    DownloadProgress.Stage state=received>=wanted.size?DownloadProgress.Stage.VERIFYING:DownloadProgress.Stage.DOWNLOADING;
                                    DownloadProgress value=new DownloadProgress(state,received,wanted.size,
                                            state==DownloadProgress.Stage.VERIFYING?"Verifying downloaded files…":"Downloading "+part.type);
                                    StudyTransfer.this.update(job,value);
                                }
                                public void verifying(){stage(job,DownloadProgress.Stage.VERIFYING,"Verifying downloaded files…");}
                                public void installing(){stage(job,DownloadProgress.Stage.INSTALLING,"Installing original pages and search index…");}
                            },
                            (item,file)->{
                                approveExam(client,k,account,token);
                                if(!active(info))throw new PrivateBookDownload.AccessChanged();
                                if(k==Kind.CMDT||k==Kind.DAVIDSON){
                                    try(InputStream in=new FileInputStream(file)){
                                        File stage=CmdtBook.extract(in,dest,wanted.pdf,wanted.db,k.title);
                                        try{approve(client,k,account,token);
                                            if(self.isInterrupted()||!active(info))throw new InterruptedIOException();
                                            if(k==Kind.DAVIDSON){
                                                if(!DavidsonOfflineState.isInstalled(stage))throw new IOException("Invalid study index");
                                            }else try(android.database.sqlite.SQLiteDatabase db=CmdtBook.open(stage)){
                                                if(CmdtBook.rows(db,"SELECT title FROM topics LIMIT 1").isEmpty())
                                                    throw new IOException("Invalid study index");
                                            }
                                            if(!active(info)||!token.equals(client.session()))throw new InterruptedIOException();
                                            DavidsonBook.replace(stage,dest);
                                        }finally{CmdtBook.discard(stage);}
                                    }
                                }else{
                                    File parent=dest.getParentFile();
                                    if(!parent.isDirectory()&&!parent.mkdirs()&&!parent.isDirectory())throw new IOException("Private storage unavailable.");
                                    Os.rename(file.getPath(),dest.getPath());
                                }
                            });
                    }
                    result=changed?"Offline copy updated":"Offline copy is up to date";
                }
                if(self.isInterrupted()||!active(info))throw new InterruptedIOException();
                // Persist the fresh grant even if the reader was closed while Android downloaded.
                stage(job,DownloadProgress.Stage.VERIFYING,"Files saved · Confirming offline approval…");
                renewBookOfflineApproval(this,client,k.edition,account,token);
            }
        }catch(PrivateBookDownload.AccessChanged denied){result="Download stopped. Check section access in Exam Preparation.";resultStage=DownloadProgress.Stage.ERROR;}
        catch(OfflineApprovalUnavailable unavailable){result="Download saved. Open the book online to enable offline reading.";resultStage=DownloadProgress.Stage.SAVED;}
        catch(Exception failure){
            int count=prefs(this).getInt(key+".failures",0)+1;
            if(!self.isInterrupted()&&valid(info))prefs(this).edit().putInt(key+".failures",count).apply();
            retry=!self.isInterrupted()&&active(info)&&failure instanceof IOException && !(failure instanceof UpdateActivity.InvalidUpdate) && count<=5;
            result=retry?"Interrupted · Android will retry":"Download could not finish. Tap to retry.";
            resultStage=retry?DownloadProgress.Stage.RETRYING:DownloadProgress.Stage.ERROR;
        }
        final boolean again=retry;final String end=result;final DownloadProgress.Stage finalStage=resultStage;
        main.post(()->{
            if(running.get(job.getJobId())!=self)return;
            running.remove(job.getJobId());
            if(valid(info)) {
                stage(job,finalStage,end);
                if(k != Kind.UPDATE && k != Kind.DICTIONARY && k != Kind.ENGLISH && (finalStage == DownloadProgress.Stage.READY ||
                        finalStage == DownloadProgress.Stage.SAVED || finalStage == DownloadProgress.Stage.ERROR)) {
                    String section = k == Kind.SHORT ? "short" : k == Kind.LONG ? "long"
                            : k == Kind.OXFORD ? "oxford" : k == Kind.DAVIDSON ? "davidson" : "cmdt";
                    StudySharing.download(this, section, finalStage != DownloadProgress.Stage.ERROR, account);
                }
            }
            jobFinished(job,again);
        });
    }
    private void downloadCases(JobParameters job,Kind kind,String account)throws Exception{
        AccountClient client=new AccountClient(this);String token=client.session(),unit=job.getExtras().getString("unit");
        String path=kind==Kind.SHORT?ShortCaseService.ACCESS:LongCaseService.ACCESS;
        approveExam(client,kind,account,token);
        AccountClient.Result access=approval(this,client,path,account,token);
        if(kind==Kind.LONG){
            LongCaseBookActivity.SystemGroup group=LongCaseBookActivity.SystemGroup.valueOf(unit);
            AccountClient.Result r=client.request(group.path,null,token);checkResponse(r);
            LongCaseBookActivity.validateStudy(r.body,group);
            approval(this,client,path,account,token);
            approveExam(client,kind,account,token);
            if(Thread.currentThread().isInterrupted()||!active(job.getExtras()))throw new InterruptedIOException();
            new LongCaseOffline(this,client).saveStudy(account,token,r.body);
            return;
        }
        ShortCaseChapter chapter=ShortCaseChapter.valueOf(unit);
        ShortCaseOffline cache=new ShortCaseOffline(this,client);
        ShortCaseOffline.Grant grant=cache.accept(account,access.body.getInt("revision"),token);
        try(ShortCaseService.ChapterStream stream=ShortCaseService.openChapter(client,token,chapter)){
            int[] last={-1};
            cache.save(grant,token,chapter,stream,stream.expected,stream.digest,(n,total)->{
                if(!active(job.getExtras()))throw new SecurityException("Exam Preparation approval changed");
                if(n==total)try{approveExam(client,kind,account,token);}
                    catch(Exception denied){throw new SecurityException("Exam Preparation approval could not be confirmed",denied);}
                int percent=(int)(n*100/total);
                if(percent!=last[0]){last[0]=percent;
                    update(job,new DownloadProgress(n>=total?DownloadProgress.Stage.VERIFYING:DownloadProgress.Stage.DOWNLOADING,n,total,
                            n>=total?"Verifying downloaded files…":"Downloading "+chapter.title));}
            });
        }catch(ShortCaseService.ChapterError e){
            if(e.status==401||e.status==403)throw new PrivateBookDownload.AccessChanged();
            throw e;
        }
    }
    private static void checkResponse(AccountClient.Result r)throws IOException{
        if(r.status==401||r.status==403)throw new PrivateBookDownload.AccessChanged();
        if(!r.ok())throw new IOException("Download unavailable.");
    }
    private void approveExam(AccountClient client,Kind kind,String account,String token)throws Exception{
        if(!examApprovedFor(this,kind,account))throw new PrivateBookDownload.AccessChanged();
        try{
            AccountClient.Result access=approval(this,client,BookEdition.EXAM.access,account,token);
            new OxfordClinicalOffline(this,client,BookEdition.EXAM).renewExam(access.body,token);
        }catch(PrivateBookDownload.AccessChanged denied){
            if(token.equals(client.session()))ExamAccess.revoke(this);
            throw denied;
        }
        // A single section block must not discard the ticket for unrelated downloads.
        if(!examApprovedFor(this,kind,account))throw new PrivateBookDownload.AccessChanged();
    }
    private void approve(AccountClient client,Kind kind,String account,String token)throws Exception{
        approveExam(client,kind,account,token);
        approval(this,client,kind.edition.access,account,token);
        if(!examApprovedFor(this,kind,account))throw new PrivateBookDownload.AccessChanged();
    }
    static void renewBookOfflineApproval(Context context,AccountClient client,BookEdition edition,String account,String token)throws Exception{
        try{
            if(!ExamPolicy.allowed(context,edition.slug,account))throw new PrivateBookDownload.AccessChanged();
            AccountClient.Result access=approval(context,client,edition.access,account,token);
            if(!ExamPolicy.allowed(context,edition.slug,account))throw new PrivateBookDownload.AccessChanged();
            new OxfordClinicalOffline(context,client,edition).accept(account,access.body.getInt("revision"),token);
        }catch(PrivateBookDownload.AccessChanged denied){throw denied;}
        catch(Exception unavailable){throw new OfflineApprovalUnavailable();}
    }
    static final class OfflineApprovalUnavailable extends Exception{}
    private static AccountClient.Result approval(Context context,AccountClient client,String path,String account,String token)throws Exception{
        if(token.isEmpty()||!token.equals(client.session()))throw new PrivateBookDownload.AccessChanged();
        AccountClient.Result r=client.request(path,null,token);checkResponse(r);
        if(!token.equals(client.session()))throw new PrivateBookDownload.AccessChanged();
        String status=r.body.optString("status");
        if(!path.equals(BookEdition.EXAM.access)){
            try{
                if(!"approved".equals(status)&&!"blocked".equals(status))throw new SecurityException();
                new OxfordClinicalOffline(context,client,BookEdition.EXAM).updateExamPolicy(r.body,token);
            }catch(Exception invalid){
                if(token.equals(client.session()))ExamAccess.revoke(context);
                throw new PrivateBookDownload.AccessChanged();
            }
        }
        if(!"approved".equals(status)||!account.equals(r.body.optString("accountId")))
            throw new PrivateBookDownload.AccessChanged();
        return r;
    }
    @Override public boolean onStopJob(JobParameters job){
        Thread worker=running.remove(job.getJobId());if(worker!=null)worker.interrupt();
        boolean retry=active(job.getExtras())&&(Build.VERSION.SDK_INT<31||job.getStopReason()!=JobParameters.STOP_REASON_USER);
        if(valid(job.getExtras())){
            PersistableBundle info=job.getExtras();Kind k=Kind.valueOf(info.getString("kind"));
            DownloadProgress previous=DownloadProgress.read(prefs(this),key(info));
            saveProgress(this,k,info.getString("account"),info.getString("unit",""),
                    new DownloadProgress(retry?DownloadProgress.Stage.RETRYING:DownloadProgress.Stage.PAUSED,
                            previous.received,previous.total,retry?"Waiting to resume":"Paused · Tap download to resume"));
        }
        return retry;
    }
}
