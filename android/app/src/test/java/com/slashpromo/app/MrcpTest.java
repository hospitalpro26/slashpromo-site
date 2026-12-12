package com.slashpromo.app;
import android.app.*;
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
        byte[] sealed=gate.protectMrcp(bytes,ACCOUNT,SESSION,true);
        assertFalse(Arrays.equals(sealed,bytes));
        assertArrayEquals(bytes,gate.protectMrcp(sealed,ACCOUNT,SESSION,false));
        Transport.session="f".repeat(64);
        assertThrows(Exception.class,()->gate.current(SESSION));
        assertThrows(Exception.class,()->gate.current(Transport.session));
        String other="2".repeat(32);
        gate.accept(other,1,Transport.session);
        assertThrows(Exception.class,()->gate.protectMrcp(sealed,other,Transport.session,false));
        assertNotEquals(MrcpBank.file(c,ACCOUNT).getBaseFile(),MrcpBank.file(c,other).getBaseFile());
        gate.revoke();assertThrows(Exception.class,()->gate.current(Transport.session));
    }
    @Test public void interruptedOversizedAndTamperedPayloadsAreRejected()throws Exception{
        assertThrows(EOFException.class,()->MrcpBank.read(new ByteArrayInputStream(new byte[9]),p->{}));
        assertThrows(IOException.class,()->MrcpBank.read(new ByteArrayInputStream(new byte[MrcpBank.SIZE+1]),p->{}));
        assertThrows(IOException.class,()->new MrcpBank(new byte[MrcpBank.SIZE]));
    }
    @Test public void percentageIsMonotonicAndNeverClaimsUnverifiedCompletion()throws Exception{
        List<Integer> steps=new ArrayList<>();
        MrcpBank.read(new ByteArrayInputStream(new byte[MrcpBank.SIZE]),steps::add);
        assertTrue(steps.size()>2);
        for(int i=1;i<steps.size();i++)assertTrue(steps.get(i)>steps.get(i-1));
        assertEquals(99,(int)steps.get(steps.size()-1));
    }
}
