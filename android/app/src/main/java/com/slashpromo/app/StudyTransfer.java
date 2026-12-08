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
    static boolean pending(Context c,Kind k,String account){return pending(c,k,account,"");}
    static boolean pending(Context c,Kind k,String account,String unit){
        JobInfo job=c.getSystemService(JobScheduler.class).getPendingJob(jobId(k,unit));
        return job!=null && account.equals(job.getExtras().getString("account"));
    }
    static boolean enqueue(Context c,Kind k,String account,PersistableBundle info){
        if(k!=Kind.UPDATE&&!account.matches("[a-f0-9]{32}"))return false;
        String unit=info.getString("unit","");
        if(pending(c,k,account,unit))return true;
        info.putString("account",account);info.putString("kind",k.name());
        info.putString("request",UUID.randomUUID().toString());
        JobInfo.Builder builder=new JobInfo.Builder(jobId(k,unit),new ComponentName(c,StudyTransfer.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true).setExtras(info);
        if(Build.VERSION.SDK_INT>=34)builder.setUserInitiated(true);
        else if(Build.VERSION.SDK_INT>=28)builder.setImportantWhileForeground(true);
        String key=key(info);
        prefs(c).edit().putString(key,QUEUED).putString(key+".request",info.getString("request")).remove(key+".failures").apply();
        return c.getSystemService(JobScheduler.class).schedule(builder.build())==JobScheduler.RESULT_SUCCESS;
    }
    static void cancel(Context c,Kind kind,String account){
        cancel(c,kind,account,"");
    }
    static void cancel(Context c,Kind kind,String account,String unit){
        if(!pending(c,kind,account,unit))return;
        prefs(c).edit().remove(key(kind,account,unit)+".request").putString(key(kind,account,unit),"Paused").apply();
        c.getSystemService(JobScheduler.class).cancel(jobId(kind,unit));
    }
    private Notification notification(Kind k,String message){
        NotificationManager manager=getSystemService(NotificationManager.class);
        if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(
                new NotificationChannel(CHANNEL,"Slashview downloads",NotificationManager.IMPORTANCE_LOW));
        Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
        Class<?> target;
        switch(k){
            case UPDATE:target=UpdateActivity.class;break;
            case DAVIDSON:target=DavidsonActivity.class;break;
            case OXFORD:target=OxfordClinicalActivity.class;break;
            case SHORT:target=ShortCaseBookActivity.class;break;
            case LONG:target=LongCaseBookActivity.class;break;
            default:target=CmdtActivity.class;
        }
        PendingIntent open=PendingIntent.getActivity(this,k.id,new Intent(this,target),PendingIntent.FLAG_IMMUTABLE);
        return builder.setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle(k.title)
                .setContentText(message).setContentIntent(open).setOnlyAlertOnce(true).setOngoing(true).build();
    }
    private boolean valid(PersistableBundle info){
        String key=key(info);
        return info.getString("request").equals(prefs(this).getString(key+".request",""));
    }
    private void update(JobParameters job,String message){
        PersistableBundle info=job.getExtras();
        if(!valid(info))return;
        Kind k=Kind.valueOf(info.getString("kind"));
        prefs(this).edit().putString(key(info),message).apply();
        if(Build.VERSION.SDK_INT>=34 && job.isUserInitiatedJob()){
            setNotification(job,job.getJobId(),notification(k,message),JOB_END_NOTIFICATION_POLICY_REMOVE);
        }
    }
    @Override public boolean onStartJob(JobParameters job){
        PersistableBundle info=job.getExtras();
        if(!valid(info))return false;
        update(job,"Connecting…");
        Thread thread=new Thread(()->runTransfer(job),"Slashview transfer "+job.getJobId());
        running.put(job.getJobId(),thread);thread.start();return true;
    }
    private void runTransfer(JobParameters job){
        PersistableBundle info=job.getExtras();Kind k=Kind.valueOf(info.getString("kind"));
        String account=info.getString("account"),key=key(info);
        Thread self=Thread.currentThread();
        boolean retry=false; String result="Complete";
        try {
            if(k==Kind.UPDATE){
                long version=info.getLong("version");String digest=info.getString("digest");
                if(!UpdateActivity.manualDownload(this,version,digest,n->{
                    if(!self.isInterrupted())update(job,n<0?"Verifying the update…":"Downloading · "+n+"%");
                }))throw new IOException("Another update is being verified.");
            } else if(k==Kind.SHORT||k==Kind.LONG){
                downloadCases(job,k,account);
            } else {
                AccountClient client=new AccountClient(this);String token=client.session();
                approve(client,k.edition,account,token);
                if(k.subject!=null){
                    CmdtMcqBank.Subject bank=k.subject;
                    AccountClient.Result data=client.request(bank.path,null,token);
                    checkResponse(data);approve(client,k.edition,account,token);
                    if(self.isInterrupted()||!valid(info))throw new InterruptedIOException();
                    CmdtMcqBank.install(this,account,bank,data.body);
                }else{
                    for(PrivateBookDownload.Part part:PrivateBookDownload.Part.values()){
                        if(part.edition!=k.edition)continue;
                        File dest=k==Kind.DAVIDSON?DavidsonBook.directory(this,account):k==Kind.CMDT?CmdtBook.directory(this,account):new File(
                                new File(getNoBackupFilesDir(),k.edition.folder),
                                account+(part==PrivateBookDownload.Part.OXFORD_PRINT?"-eleventh-edition.pdf":"-topic-study.zip"));
                        if(k==Kind.DAVIDSON?DavidsonOfflineState.isInstalled(dest):dest.exists())continue;
                        PrivateBookDownload.install(new File(getNoBackupFilesDir(),"private-book-downloads"),
                            client,account,token,part,()->!self.isInterrupted()&&valid(info),
                            n->update(job,part.type+" · "+(100*n/part.bytes)+"%"),
                            (item,file)->{
                                if(k==Kind.CMDT||k==Kind.DAVIDSON){
                                    try(InputStream in=new FileInputStream(file)){
                                        File stage=k==Kind.DAVIDSON?DavidsonBook.extract(in,dest):CmdtBook.extract(in,dest);
                                        try{approve(client,k.edition,account,token);
                                            if(self.isInterrupted()||!valid(info))throw new InterruptedIOException();
                                            if(k==Kind.DAVIDSON)DavidsonBook.install(stage,dest);
                                            else CmdtBook.install(stage,dest);
                                        }finally{CmdtBook.discard(stage);}
                                    }
                                }else{
                                    File parent=dest.getParentFile();
                                    if(!parent.isDirectory()&&!parent.mkdirs()&&!parent.isDirectory())throw new IOException("Private storage unavailable.");
                                    Os.rename(file.getPath(),dest.getPath());
                                }
                            });
                    }
                }
                if(self.isInterrupted()||!valid(info))throw new InterruptedIOException();
                // Persist the fresh grant even if the reader was closed while Android downloaded.
                renewBookOfflineApproval(this,client,k.edition,account,token);
            }
        }catch(PrivateBookDownload.AccessChanged denied){result="Download stopped. Recheck book approval.";}
        catch(OfflineApprovalUnavailable unavailable){result="Download saved. Open the book online to enable offline reading.";}
        catch(Exception failure){
            int count=prefs(this).getInt(key+".failures",0)+1;
            if(!self.isInterrupted()&&valid(info))prefs(this).edit().putInt(key+".failures",count).apply();
            retry=failure instanceof IOException && !(failure instanceof UpdateActivity.InvalidUpdate) && count<=5;
            result=retry?"Interrupted · Android will retry":"Download could not finish. Tap to retry.";
        }
        final boolean again=retry;final String end=result;
        main.post(()->{
            if(running.get(job.getJobId())!=self)return;
            running.remove(job.getJobId());
            if(valid(info))prefs(this).edit().putString(key,end).apply();
            jobFinished(job,again);
        });
    }
    private void downloadCases(JobParameters job,Kind kind,String account)throws Exception{
        AccountClient client=new AccountClient(this);String token=client.session(),unit=job.getExtras().getString("unit");
        String path=kind==Kind.SHORT?ShortCaseService.ACCESS:LongCaseService.ACCESS;
        AccountClient.Result access=approval(client,path,account,token);
        if(kind==Kind.LONG){
            LongCaseBookActivity.SystemGroup group=LongCaseBookActivity.SystemGroup.valueOf(unit);
            AccountClient.Result r=client.request(group.path,null,token);checkResponse(r);
            LongCaseBookActivity.validateStudy(r.body,group);
            approval(client,path,account,token);
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            new LongCaseOffline(this,client).saveStudy(account,token,r.body);
            return;
        }
        ShortCaseChapter chapter=ShortCaseChapter.valueOf(unit);
        ShortCaseOffline cache=new ShortCaseOffline(this,client);
        ShortCaseOffline.Grant grant=cache.accept(account,access.body.getInt("revision"),token);
        try(ShortCaseService.ChapterStream stream=ShortCaseService.openChapter(client,token,chapter)){
            int[] last={-1};
            cache.save(grant,token,chapter,stream,stream.expected,stream.digest,(n,total)->{
                int percent=(int)(n*100/total);
                if(percent/5!=last[0]){last[0]=percent/5;update(job,chapter.title+" · "+percent+"%");}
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
    private static void approve(AccountClient client,BookEdition edition,String account,String token)throws Exception{
        approval(client,edition.access,account,token);
    }
    static void renewBookOfflineApproval(Context context,AccountClient client,BookEdition edition,String account,String token)throws Exception{
        try{
            AccountClient.Result access=approval(client,edition.access,account,token);
            new OxfordClinicalOffline(context,client,edition).accept(account,access.body.getInt("revision"),token);
        }catch(PrivateBookDownload.AccessChanged denied){throw denied;}
        catch(Exception unavailable){throw new OfflineApprovalUnavailable();}
    }
    static final class OfflineApprovalUnavailable extends Exception{}
    private static AccountClient.Result approval(AccountClient client,String path,String account,String token)throws Exception{
        if(token.isEmpty()||!token.equals(client.session()))throw new PrivateBookDownload.AccessChanged();
        AccountClient.Result r=client.request(path,null,token);checkResponse(r);
        if(!"approved".equals(r.body.optString("status"))||!account.equals(r.body.optString("accountId"))||
                !token.equals(client.session()))throw new PrivateBookDownload.AccessChanged();
        return r;
    }
    @Override public boolean onStopJob(JobParameters job){
        Thread worker=running.remove(job.getJobId());if(worker!=null)worker.interrupt();
        boolean retry=valid(job.getExtras())&&(Build.VERSION.SDK_INT<31||job.getStopReason()!=JobParameters.STOP_REASON_USER);
        if(valid(job.getExtras())){
            PersistableBundle info=job.getExtras();Kind k=Kind.valueOf(info.getString("kind"));
            prefs(this).edit().putString(key(info),retry?"Waiting to resume":"Paused").apply();
        }
        return retry;
    }
}
