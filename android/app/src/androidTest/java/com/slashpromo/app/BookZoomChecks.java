package com.slashpromo.app;

import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

final class BookZoomChecks {
    static View described(View v,String label) {
        if(label.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){
            View match=described(g.getChildAt(i),label);if(match!=null)return match;
        }}
        return null;
    }
    static boolean caption(View v,String end) {
        if(v instanceof TextView && ((TextView)v).getText().toString().endsWith(end))return true;
        if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)if(caption(g.getChildAt(i),end))return true;}
        return false;
    }
    static <T extends ShortCaseScreen> void check(ActivityScenario<T> app,boolean twoColumns) {
        AtomicBoolean ready=new AtomicBoolean();
        for(int i=0;i<120&&!ready.get();i++){
            app.onActivity(a->{if(a.bookZoomWindow!=null)ready.set(caption(a.bookZoomWindow.getWindow().getDecorView(),"180%"));});
            if(!ready.get())SystemClock.sleep(75);
        }
        assertTrue("Full screen opened the page at reading size",ready.get());
        app.onActivity(a->{
            View root=a.bookZoomWindow.getWindow().getDecorView();
            View page=described(root,"Book page. Pinch to zoom, drag to move, or double-tap to fit.");
            assertNotNull(page);
            assertTrue("Page fills phone width",page.getWidth()>=root.getWidth()*.97f);
            assertTrue("Controls occupy only a small part of the screen",page.getHeight()>=root.getHeight()*.70f);
            described(root,"Zoom in").performClick();assertTrue(caption(root,"252%"));
            if(twoColumns){
                for(int i=0;i<6;i++)drag(page);
                Bitmap pixel=Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
                Canvas c=new Canvas(pixel);c.translate(-page.getWidth()*.5f,-page.getHeight()*.5f);page.draw(c);
                assertEquals("Bottom of the right column is reachable",Color.BLUE,pixel.getPixel(0,0));pixel.recycle();
            }
            described(root,"Fit whole page").performClick();assertFalse(caption(root,"252%"));
            described(root,"Close full screen").performClick();
        });
    }
    private static void drag(View page) {
        long now=SystemClock.uptimeMillis();float x=page.getWidth()*.9f,y=page.getHeight()*.9f;
        for(int i=0;i<4;i++){
            int a=i==0?MotionEvent.ACTION_DOWN:i==3?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE;
            MotionEvent e=MotionEvent.obtain(now,now+20L*i,a,x*(1-i*.28f),y*(1-i*.28f),0);
            page.dispatchTouchEvent(e);e.recycle();
        }
    }
}
