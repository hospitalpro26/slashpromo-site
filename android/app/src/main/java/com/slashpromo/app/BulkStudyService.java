package com.slashpromo.app;

import android.app.DownloadManager;
import android.app.job.*;
import android.content.*;
import android.os.Handler;
import android.os.Looper;
import java.util.Map;
import org.json.JSONObject;

/** Finishes a confirmed "Download and install" selection without retaining its screen. */
public final class BulkStudyService extends JobService {
    private static final int JOB=8810;
    private Thread thread;
    private static SharedPreferences records(Context c){return c.getSharedPreferences("selected_study_downloads",MODE_PRIVATE);}
    static boolean selected(Context c,ToacsCategory category){return records(c).contains(category.id);}
    static synchronized boolean start(Context c,Map<ToacsCategory,ToacsCatalog.Entry> plan){
        return start(c,plan,false);
    }
    static synchronized boolean start(Context c,Map<ToacsCategory,ToacsCatalog.Entry> plan,boolean repair){
        ExamPolicy policy=ExamPolicy.current(c);
        if(policy==null)return false;
        for(ToacsCategory category:plan.keySet())if(!policy.allows(category.examSection()))return false;
        SharedPreferences.Editor edit=records(c).edit();
        for(Map.Entry<ToacsCategory,ToacsCatalog.Entry> item:plan.entrySet()){
            edit.putString(item.getKey().id,item.getValue().metadata.toString());
            edit.remove(item.getKey().id+".attempt");
            edit.putBoolean(item.getKey().id+".repair",repair);
        }
        if(!edit.commit())return false;
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(scheduler.getPendingJob(JOB)!=null)return true;
        try {
            if(scheduler.schedule(new JobInfo.Builder(JOB,new ComponentName(c,BulkStudyService.class))
                    .setPersisted(true).setMinimumLatency(0).build())==JobScheduler.RESULT_SUCCESS)return true;
        } catch (RuntimeException unavailable) {
            android.util.Log.w("Slashview","Android could not schedule the requested study download",unavailable);
        }
        // A rejected request must not leave the section permanently stuck in a queued state.
        for(Map.Entry<ToacsCategory,ToacsCatalog.Entry> item:plan.entrySet())
            forget(c,item.getKey(),item.getValue().metadata.toString());
        return false;
    }
    static synchronized void forget(Context c,ToacsCategory category,String expected){
        if(expected==null || expected.equals(records(c).getString(category.id,null)))
            records(c).edit().remove(category.id).remove(category.id+".attempt").remove(category.id+".repair").commit();
    }
    @Override public boolean onStartJob(JobParameters job){
        if(!ExamAccess.approved(this))return false;
        thread=new Thread(()->runSelected(job),"Slashview selected study packs");
        thread.start();return true;
    }
    private void runSelected(JobParameters job){
        Thread self=Thread.currentThread();
        ToacsDownloadState state=new ToacsDownloadState(this);
        ToacsDownloadController downloads=new ToacsDownloadController(this);
        ToacsInstallCoordinator installer=new ToacsInstallCoordinator(this);
        ToacsPackStore store=new ToacsPackStore(this);
        try{
            work: while(!self.isInterrupted()){
                if(!ExamAccess.approved(this))break;
                Map<String,?> plan=records(this).getAll();
                if(plan.isEmpty())break;
                for(ToacsCategory category:ToacsCategory.values()){
                    if(self.isInterrupted())return;
                    String selection=(String)plan.get(category.id);
                    if(selection==null)continue;
                    try{
                        ExamPolicy policy=ExamPolicy.current(this);
                        if(policy==null)break work;
                        if(!policy.allows(category.examSection())) { forget(this,category,selection); continue; }
                        JSONObject data=new JSONObject(selection);
                        ToacsCatalog.Entry entry=ToacsCatalog.readEntry(category,data.getString("tag"),data.getJSONObject("pack"));
                        synchronized(ToacsDownloadController.class){
                            if(!selection.equals(records(this).getString(category.id,null)))continue;
                        if((store.matchesInstalled(category,entry)&&!records(this).getBoolean(category.id+".repair",false))||store.installedRevision(category)>entry.manifest.getLong("version")){
                                forget(this,category,selection);continue;
                            }
                            long id=state.jobId(category);
                            ToacsCatalog.Entry current=state.selectedEntry(category);
                            if(id<0){enqueue(downloads,category,entry);continue;}
                            if(current==null||!current.digest.equals(entry.digest)){
                                downloads.discardJob(category,id);
                                enqueue(downloads,category,entry);continue;
                            }
                            int status=downloads.progress(category).status;
                            if(status==DownloadManager.STATUS_SUCCESSFUL){
                                installer.installCompleted(category,id,entry.bytes,entry.digest,entry.manifest);
                                forget(this,category,selection);
                            }else if(status==0||status==DownloadManager.STATUS_FAILED){
                                if(records(this).getLong(category.id+".attempt",-1)!=id && downloads.discardJob(category,id))
                                    enqueue(downloads,category,entry);
                                else forget(this,category,selection);
                            }
                        }
                    }catch(Exception error){
                        if(self.isInterrupted())return;
                        if(!ExamAccess.approved(this))break work;
                        android.util.Log.w("Slashview","Could not finish selected pack "+category.id,error);
                        forget(this,category,selection);
                    }
                }
                if(!records(this).getAll().isEmpty())Thread.sleep(2200);
            }
        }catch(InterruptedException stopped){return;}
        new Handler(Looper.getMainLooper()).post(()->{
            if(thread!=self)return;
            synchronized(BulkStudyService.class){
                thread=null;jobFinished(job,ExamAccess.approved(this)&&!records(this).getAll().isEmpty());
            }
        });
    }
    private void enqueue(ToacsDownloadController downloads,ToacsCategory category,ToacsCatalog.Entry entry)throws java.io.IOException{
        long id=downloads.enqueueSelected(this,category,entry,false);
        records(this).edit().putLong(category.id+".attempt",id).commit();
    }
    @Override public boolean onStopJob(JobParameters job){
        if(thread!=null)thread.interrupt();
        thread=null;return ExamAccess.approved(this)&&!records(this).getAll().isEmpty();
    }
}
