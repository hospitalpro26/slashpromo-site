package com.slashpromo.app;

import android.app.Application;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Looper;
import android.os.PersistableBundle;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowSystemClock;
import static org.junit.Assert.*;

/** Real encrypted grants and activity lifecycle; synthetic identity, key and network transport. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,application=Application.class,
    instrumentedPackages={"com.slashpromo.app"},shadows={BookOfflineAccessTest.Transport.class,
        BookOfflineAccessTest.DeviceKey.class,BookOfflineAccessTest.Connection.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class BookOfflineAccessTest {
    static final String ACCOUNT="1".repeat(32),SESSION="a".repeat(64);
    private Context context;
    private OxfordClinicalOffline cache;

    @Before public void setup() throws Exception {
        context=RuntimeEnvironment.getApplication();
        Transport.session=SESSION;Transport.status="approved";Transport.requests=0;Transport.fail=false;Transport.revision=3;
        DeviceKey.fail=false;Connection.connected=false;Connection.validated=false;
        Reader.installed=true;
        Settings.Global.putInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,8);
        cache=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
        cache.revoke();
        ExamAccessTestSupport.grant(context);
        context.getSystemService(android.app.job.JobScheduler.class).cancelAll();
    }
    private void grant() throws Exception {cache.accept(ACCOUNT,3,SESSION);}
    private ActivityController<Reader> open() {return Robolectric.buildActivity(Reader.class).create().start().resume();}
    private static void settle(Reader reader) throws Exception {
        reader.worker.submit(()->{}).get(10,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private static String text(View view) {
        StringBuilder result=new StringBuilder();
        if(view instanceof TextView)result.append(((TextView)view).getText()).append('\n');
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)result.append(text(((ViewGroup)view).getChildAt(i)));
        return result.toString();
    }

    @Test public void downloadedReaderOpensInAirplaneModeAndAfterRestartWithoutNetwork() throws Exception {
        grant();ActivityController<Reader> controller=open();Reader reader=controller.get();
        try{
            assertTrue(text(reader.root).contains("Downloaded content"));
            assertEquals(0,Transport.requests);
            assertEquals(ACCOUNT,reader.offlineAccount());
            assertEquals(cache.approval(SESSION).getLong("wall")+OxfordClinicalOffline.VALIDITY,reader.offlineValidUntil());
            controller.pause().stop();assertEquals(0,reader.root.getChildCount());
            controller.restart().start().resume();
            assertTrue(text(reader.root).contains("Downloaded content"));
            assertEquals(0,Transport.requests);
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void wifiWithoutWorkingInternetUsesDownloadedReaderImmediately() throws Exception {
        grant();Connection.connected=true;
        ActivityController<Reader> controller=open();
        try{assertTrue(text(controller.get().root).contains("Downloaded content"));assertEquals(0,Transport.requests);}
        finally{controller.pause().stop().destroy();}
    }
    @Test public void unvalidatedWifiCanStillRenewWhenTheApprovalServiceIsReachable() throws Exception {
        Connection.connected=true;
        ActivityController<Reader> controller=open();Reader reader=controller.get();
        try{
            settle(reader);assertTrue(text(reader.root).contains("Downloaded content"));
            assertEquals(1,Transport.requests);assertEquals(ACCOUNT,reader.offlineAccount());
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void queuedTransferDoesNotHideAnAlreadyDownloadedBook() throws Exception {
        grant();assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        ActivityController<Reader> controller=open();
        try{
            assertTrue(StudyTransfer.pending(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT));
            assertTrue(text(controller.get().root).contains("Downloaded content"));
            assertFalse(text(controller.get().root).contains("Pause download"));
            assertEquals(0,Transport.requests);
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void missingDownloadStillShowsItsQueuedTransfer() throws Exception {
        grant();Reader.installed=false;
        assertTrue(StudyTransfer.enqueue(context,StudyTransfer.Kind.DAVIDSON,ACCOUNT,new PersistableBundle()));
        ActivityController<Reader> controller=open();
        try{assertTrue(text(controller.get().root).contains("Pause download"));assertFalse(text(controller.get().root).contains("Downloaded content"));}
        finally{controller.pause().stop().destroy();}
    }
    @Test public void missingGrantAsksToReconnectWithoutRequestingAnotherOneTimeCode() {
        ActivityController<Reader> controller=open();
        try{
            String shown=text(controller.get().root);
            assertTrue(shown.contains("Connect once"));assertFalse(shown.contains("personal one-time code"));
            assertFalse(shown.contains("Downloaded content"));assertEquals(0,Transport.requests);
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void thirtyDayExpiryStillRequiresRenewal() throws Exception {
        grant();ShadowSystemClock.advanceBy(Duration.ofDays(30));
        ExamAccessTestSupport.grant(context);
        ActivityController<Reader> controller=open();
        try{assertTrue(text(controller.get().root).contains("Connect once"));assertEquals(0,controller.get().offlineValidUntil());}
        finally{controller.pause().stop().destroy();}
    }
    @Test public void anotherSessionCannotReuseAnOfflineGrant() throws Exception {
        grant();Transport.session="c".repeat(64);
        ExamAccessTestSupport.grant(context,ACCOUNT,Transport.session);
        ActivityController<Reader> controller=open();
        try{assertTrue(text(controller.get().root).contains("Connect once"));assertEquals("",controller.get().offlineAccount());}
        finally{controller.pause().stop().destroy();}
    }
    @Test public void onlineRevocationStillLocksAndRemovesOfflineGrant() throws Exception {
        grant();Connection.connected=Connection.validated=true;Transport.status="revoked";
        ActivityController<Reader> controller=open();Reader reader=controller.get();
        try{
            settle(reader);assertTrue(text(reader.root).contains("previous approval was revoked"));
            assertFalse(text(reader.root).contains("Downloaded content"));assertEquals("",reader.offlineAccount());
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void onlineKeyFailureIsVisibleInsteadOfClaimingOfflineReady() throws Exception {
        Connection.connected=Connection.validated=true;DeviceKey.fail=true;
        ActivityController<Reader> controller=open();Reader reader=controller.get();
        try{
            settle(reader);assertTrue(text(reader.root).contains("offline access could not be saved"));
            assertTrue(text(reader.root).contains("Downloaded content"));assertEquals("",reader.offlineAccount());
        }finally{controller.pause().stop().destroy();}
    }
    @Test public void backgroundCompletionPersistsGrantWithoutOpeningReader() throws Exception {
        StudyTransfer.renewBookOfflineApproval(context,new AccountClient(context),BookEdition.DAVIDSON,ACCOUNT,SESSION);
        assertEquals(ACCOUNT,cache.current(SESSION));assertEquals(1,Transport.requests);
        ActivityController<Reader> controller=open();
        try{assertTrue(text(controller.get().root).contains("Downloaded content"));assertEquals(1,Transport.requests);}
        finally{controller.pause().stop().destroy();}
    }
    @Test public void backgroundCompletionCannotGrantRevokedOrDifferentAccount() throws Exception {
        Transport.status="revoked";
        try{StudyTransfer.renewBookOfflineApproval(context,new AccountClient(context),BookEdition.DAVIDSON,ACCOUNT,SESSION);fail();}
        catch(PrivateBookDownload.AccessChanged expected){}
        Transport.status="approved";
        try{StudyTransfer.renewBookOfflineApproval(context,new AccountClient(context),BookEdition.DAVIDSON,"2".repeat(32),SESSION);fail();}
        catch(PrivateBookDownload.AccessChanged expected){}
        try{cache.current(SESSION);fail("No offline grant may have been written");}catch(Exception expected){}
    }
    @Test public void finalNetworkFailureRetainsExistingGrantAndReportsSavedDownload() throws Exception {
        grant();Transport.fail=true;
        try{StudyTransfer.renewBookOfflineApproval(context,new AccountClient(context),BookEdition.DAVIDSON,ACCOUNT,SESSION);fail();}
        catch(StudyTransfer.OfflineApprovalUnavailable expected){}
        assertEquals(ACCOUNT,cache.current(SESSION));
    }
    @Test public void invalidRevisionDoesNotCreateOfflineGrant() throws Exception {
        Transport.revision=0;
        try{StudyTransfer.renewBookOfflineApproval(context,new AccountClient(context),BookEdition.DAVIDSON,ACCOUNT,SESSION);fail();}
        catch(StudyTransfer.OfflineApprovalUnavailable expected){}
        try{cache.current(SESSION);fail("Invalid revision must not be saved");}catch(Exception expected){}
    }
    @Test public void readerAndBackgroundGrantRenewalsKeepOneReadableTicket() throws Exception {
        grant();java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try{
            java.util.ArrayList<java.util.concurrent.Future<?>> tasks=new java.util.ArrayList<>();
            for(int n=0;n<2;n++)tasks.add(pool.submit(()->{
                OxfordClinicalOffline other=new OxfordClinicalOffline(context,new AccountClient(context),BookEdition.DAVIDSON);
                for(int i=0;i<8;i++)try{other.accept(ACCOUNT,3,SESSION);assertEquals(ACCOUNT,other.current(SESSION));}
                catch(Exception failure){throw new RuntimeException(failure);}
            }));
            for(java.util.concurrent.Future<?> task:tasks)task.get(10,TimeUnit.SECONDS);
            assertEquals(ACCOUNT,cache.current(SESSION));
        }finally{pool.shutdownNow();}
    }

    public static class Reader extends BookApprovalActivity {
        static boolean installed;
        @Override BookEdition book(){return BookEdition.DAVIDSON;}
        @Override boolean showOfflineNotice(){return true;}
        @Override boolean hasInstalledBook(String account){return installed;}
        @Override void approved(String account,String token){screen("Downloaded content");}
        @Override void clearBook(){}
    }
    @Implements(value=AccountClient.class,isInAndroidSdk=false)
    public static class Transport {
        static String session,status;static int requests,revision;static boolean fail;
        @Implementation protected String session(){return session;}
        @Implementation protected String deviceId(){return "b".repeat(64);}
        @Implementation protected AccountClient.Result request(String path,JSONObject body,String token)throws Exception {
            if(BookEdition.EXAM.access.equals(path)) return new AccountClient.Result(200,new JSONObject()
                .put("status","approved").put("accountId",ACCOUNT).put("revision",1));
            assertEquals(BookEdition.DAVIDSON.access,path);assertEquals(SESSION,token);requests++;
            if(fail)throw new java.io.IOException("Synthetic offline connection");
            return new AccountClient.Result(200,new JSONObject().put("status",status).put("accountId",ACCOUNT).put("revision",revision));
        }
    }
    @Implements(value=OxfordClinicalOffline.class,isInAndroidSdk=false)
    public static class DeviceKey {
        static boolean fail;
        @org.robolectric.annotation.RealObject OxfordClinicalOffline target;
        @Implementation protected SecretKey deviceKey()throws Exception {
            if(fail && !BookEdition.EXAM.alias.equals(org.robolectric.util.ReflectionHelpers.getField(target,"alias")))
                throw new Exception("Synthetic book keystore failure");
            return new SecretKeySpec(new byte[32],"AES");
        }
    }
    @Implements(ConnectivityManager.class)
    public static class Connection {
        static boolean connected,validated;
        @Implementation protected Network getActiveNetwork(){return connected?Shadow.newInstanceOf(Network.class):null;}
        @Implementation protected NetworkCapabilities getNetworkCapabilities(Network network){
            if(network==null)return null;
            NetworkCapabilities capabilities=new NetworkCapabilities();
            Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
            if(validated)Shadows.shadowOf(capabilities).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
            return capabilities;
        }
    }
}
