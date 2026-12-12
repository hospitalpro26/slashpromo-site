package com.slashpromo.app;
import android.app.*;
import static com.slashpromo.app.MrcpBank.Edition.*;
import android.content.Context;
import android.os.Looper;
import android.view.*;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;
import static com.slashpromo.app.BookOfflineAccessTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34,manifest=Config.NONE,application=Application.class,qualifiers="w320dp-h568dp-mdpi",
    instrumentedPackages={"com.slashpromo.app"},shadows={Transport.class,DeviceKey.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class MrcpTest {
    Context c; OxfordClinicalOffline gate;
    @Before public void prepare(){
        c=RuntimeEnvironment.getApplication();
        Transport.session=SESSION;DeviceKey.fail=false;Transport.requests=0;
        gate=OxfordClinicalOffline.mrcp(c,new AccountClient(c));gate.revoke();
    }
    static TextView find(View v,String prefix){
        if(v instanceof TextView && ((TextView)v).getText().toString().startsWith(prefix))return (TextView)v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;
            for(int i=0;i<g.getChildCount();i++){TextView t=find(g.getChildAt(i),prefix);if(t!=null)return t;}}
        return null;
    }
    @Test public void registeredMenuOpensAllBanksWithoutAutomaticDownload()throws Exception{
        gate.accept(ACCOUNT,1,SESSION);
        ActivityController<MrcpActivity> ctl=Robolectric.buildActivity(MrcpActivity.class).setup();
        try{
            MrcpActivity a=ctl.get();
            java.util.concurrent.ExecutorService io=org.robolectric.util.ReflectionHelpers.getField(a,"io");
            io.submit(()->{}).get(15,java.util.concurrent.TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            View root=a.getWindow().getDecorView();
            assertNotNull(find(root,"3,000 best-of-five"));
            for(MrcpBank.Edition item:MrcpBank.Edition.values()){
                TextView label=find(root,item.title);
                assertNotNull(label);
                find((View)label.getParent(),"Open question bank").performClick();
                assertEquals(item.id,Shadows.shadowOf(a).getNextStartedActivity().getStringExtra(MrcpActivity.BANK));
            }
            assertEquals(0,Transport.requests);
        }finally{ctl.pause().stop().destroy();}
    }
    @Test public void guestCannotBrowseOrDownload(){
        Transport.session="";
        ActivityController<MrcpActivity> ctl=Robolectric.buildActivity(MrcpActivity.class).setup();
        try{
            MrcpActivity a=ctl.get();View root=a.getWindow().getDecorView();
            assertNotNull(find(root,"Registration required"));
            assertNull(find(root,"Browse all"));assertNull(find(root,"Download for"));
            find(root,"Register or sign in").performClick();
            assertEquals(AccountPreviewActivity.class.getName(),Shadows.shadowOf(a).getNextStartedActivity().getComponent().getClassName());
        }finally{ctl.pause().stop().destroy();}
    }
    @Test public void noFcpsCredentialRequiredAndSwitchLocksPreviousSession()throws Exception{
        gate.accept(ACCOUNT,1,SESSION);
        assertFalse(ExamAccess.approved(c));
        byte[] bytes={12,10,9};
        byte[] sealed=gate.protectMrcp(bytes,ACCOUNT,SESSION,true,HAEM);
        assertFalse(Arrays.equals(sealed,bytes));
        assertArrayEquals(bytes,gate.protectMrcp(sealed,ACCOUNT,SESSION,false,HAEM));
        Transport.session="f".repeat(64);
        assertThrows(Exception.class,()->gate.current(SESSION));
        assertThrows(Exception.class,()->gate.current(Transport.session));
        String other="2".repeat(32);
        gate.accept(other,1,Transport.session);
        assertThrows(Exception.class,()->gate.protectMrcp(sealed,other,Transport.session,false,HAEM));
        assertNotEquals(MrcpBank.file(c,ACCOUNT,HAEM).getBaseFile(),MrcpBank.file(c,other,HAEM).getBaseFile());
        gate.revoke();assertThrows(Exception.class,()->gate.current(Transport.session));
    }
    @Test public void separateBanksShareRegistrationButNotStorageOrProgress()throws Exception{
        gate.accept(ACCOUNT,1,SESSION);
        assertEquals("mrcp2.haem.v1."+ACCOUNT, HAEM.preferences(ACCOUNT));
        assertEquals(ACCOUNT+"-haem-v1", MrcpBank.file(c,ACCOUNT,HAEM).getBaseFile().getName());
        assertNotEquals(HAEM.preferences(ACCOUNT),EMERG.preferences(ACCOUNT));
        assertNotEquals(MrcpBank.file(c,ACCOUNT,HAEM).getBaseFile(),MrcpBank.file(c,ACCOUNT,EMERG).getBaseFile());
        byte[] original={1,2,3};
        byte[] bytes=gate.protectMrcp(original,ACCOUNT,SESSION,true,EMERG);
        assertThrows(Exception.class,()->gate.protectMrcp(bytes,ACCOUNT,SESSION,false,HAEM));
        assertArrayEquals(original,gate.protectMrcp(bytes,ACCOUNT,SESSION,false,EMERG));
        assertEquals(NEPH,MrcpBank.Edition.from("neph"));
        assertNotEquals(NEPH.preferences(ACCOUNT),EMERG.preferences(ACCOUNT));
        assertNotEquals(NEPH.preferences(ACCOUNT),HAEM.preferences(ACCOUNT));
        assertThrows(Exception.class,()->gate.protectMrcp(bytes,ACCOUNT,SESSION,false,NEPH));
        assertThrows(IOException.class,()->new MrcpBank(new byte[NEPH.size],NEPH));
        assertEquals(PULM,MrcpBank.Edition.from("pulm"));
        for(MrcpBank.Edition other:MrcpBank.Edition.values()){
            if(other==PULM)continue;
            assertNotEquals(PULM.preferences(ACCOUNT),other.preferences(ACCOUNT));
            assertNotEquals(MrcpBank.file(c,ACCOUNT,PULM).getBaseFile(),MrcpBank.file(c,ACCOUNT,other).getBaseFile());
            byte[] ciphertext=gate.protectMrcp(original,ACCOUNT,SESSION,true,other);
            assertThrows(Exception.class,()->gate.protectMrcp(ciphertext,ACCOUNT,SESSION,false,PULM));
        }
        assertThrows(IOException.class,()->new MrcpBank(new byte[PULM.size],PULM));
        assertEquals(ENDO,MrcpBank.Edition.from("endo"));
        for(MrcpBank.Edition other:MrcpBank.Edition.values()){
            if(other==ENDO)continue;
            assertNotEquals(ENDO.preferences(ACCOUNT),other.preferences(ACCOUNT));
            assertNotEquals(MrcpBank.file(c,ACCOUNT,ENDO).getBaseFile(),MrcpBank.file(c,ACCOUNT,other).getBaseFile());
            byte[] ciphertext=gate.protectMrcp(original,ACCOUNT,SESSION,true,other);
            assertThrows(Exception.class,()->gate.protectMrcp(ciphertext,ACCOUNT,SESSION,false,ENDO));
        }
        assertThrows(IOException.class,()->new MrcpBank(new byte[ENDO.size],ENDO));
        assertEquals(GASTRO,MrcpBank.Edition.from("gastro"));
        for(MrcpBank.Edition other:MrcpBank.Edition.values()){
            if(other==GASTRO)continue;
            assertNotEquals(GASTRO.preferences(ACCOUNT),other.preferences(ACCOUNT));
            assertNotEquals(MrcpBank.file(c,ACCOUNT,GASTRO).getBaseFile(),MrcpBank.file(c,ACCOUNT,other).getBaseFile());
            byte[] ciphertext=gate.protectMrcp(original,ACCOUNT,SESSION,true,other);
            assertThrows(Exception.class,()->gate.protectMrcp(ciphertext,ACCOUNT,SESSION,false,GASTRO));
        }
        assertThrows(IOException.class,()->new MrcpBank(new byte[GASTRO.size],GASTRO));
        assertEquals(HEP,MrcpBank.Edition.from("hep"));
        for(MrcpBank.Edition other:MrcpBank.Edition.values()){
            if(other==HEP)continue;
            assertNotEquals(HEP.preferences(ACCOUNT),other.preferences(ACCOUNT));
            assertNotEquals(MrcpBank.file(c,ACCOUNT,HEP).getBaseFile(),MrcpBank.file(c,ACCOUNT,other).getBaseFile());
            byte[] ciphertext=gate.protectMrcp(original,ACCOUNT,SESSION,true,other);
            assertThrows(Exception.class,()->gate.protectMrcp(ciphertext,ACCOUNT,SESSION,false,HEP));
        }
        assertThrows(IOException.class,()->new MrcpBank(new byte[HEP.size],HEP));
        Set<String> routes=new HashSet<>(), keys=new HashSet<>(), files=new HashSet<>(), purposes=new HashSet<>();
        for(MrcpBank.Edition bank:MrcpBank.Edition.values()){
            assertEquals(bank, MrcpBank.Edition.from(bank.id));
            assertTrue(routes.add(bank.route));
            assertTrue(keys.add(bank.preferences(ACCOUNT)));
            assertTrue(files.add(MrcpBank.file(c,ACCOUNT,bank).getBaseFile().getName()));
            assertTrue(purposes.add(bank.purpose));
        }
        assertEquals(10,routes.size());
        for(MrcpBank.Edition bank:new MrcpBank.Edition[]{NEURO,CARDIO,RHEUM}){
            byte[] sealed=gate.protectMrcp(original,ACCOUNT,SESSION,true,bank);
            for(MrcpBank.Edition other:MrcpBank.Edition.values()){
                if(other==bank)continue;
                assertThrows(Exception.class,()->gate.protectMrcp(sealed,ACCOUNT,SESSION,false,other));
            }
            assertThrows(IOException.class,()->new MrcpBank(new byte[bank.size],bank));
        }
        assertNull(MrcpBank.Edition.from("unrecognised"));
        assertThrows(IOException.class,()->new MrcpBank(new byte[EMERG.size],EMERG));
    }
    @Test public void interruptedOversizedAndTamperedPayloadsAreRejected()throws Exception{
        assertThrows(EOFException.class,()->MrcpBank.read(new ByteArrayInputStream(new byte[9]),p->{},HAEM));
        assertThrows(IOException.class,()->MrcpBank.read(new ByteArrayInputStream(new byte[HAEM.size+1]),p->{},HAEM));
        assertThrows(IOException.class,()->new MrcpBank(new byte[HAEM.size],HAEM));
    }
    @Test public void percentageIsMonotonicAndNeverClaimsUnverifiedCompletion()throws Exception{
        List<Integer> steps=new ArrayList<>();
        MrcpBank.read(new ByteArrayInputStream(new byte[HAEM.size]),steps::add,HAEM);
        assertTrue(steps.size()>2);
        for(int i=1;i<steps.size();i++)assertTrue(steps.get(i)>steps.get(i-1));
        assertEquals(99,(int)steps.get(steps.size()-1));
    }
}
