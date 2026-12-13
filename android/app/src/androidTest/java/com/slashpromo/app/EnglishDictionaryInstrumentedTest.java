package com.slashpromo.app;

import android.os.SystemClock;
import android.text.Layout;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.ArrayList;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise Android text layout and touch dispatch with the actual dictionary link handler. */
@RunWith(AndroidJUnit4.class)
public class EnglishDictionaryInstrumentedTest {
    @Test public void tapsOnWrappedTextOpenWholeWords(){
        try(ActivityScenario<SupportActivity> host=ActivityScenario.launch(SupportActivity.class)){
            host.onActivity(activity->{
                String sentence="The patient’s plan includes a long-term review. Check the meaning of words, e.g. benefits.";
                TextView view=OwnerUi.text(OwnerUi.column(activity),sentence,17,OwnerUi.INK,false);
                ArrayList<String> opened=new ArrayList<>();
                WordLinks.bind(view,opened::add);
                view.measure(View.MeasureSpec.makeMeasureSpec(OwnerUi.dp(activity,300),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                view.layout(0,0,view.getMeasuredWidth(),view.getMeasuredHeight());
                Layout layout=view.getLayout();
                assertTrue(layout.getLineCount()>1);
                String[] expected={"patient’s","long-term","meaning","e.g.","benefits"};
                for(String word:expected){
                    int offset=sentence.indexOf(word)+1;
                    int line=layout.getLineForOffset(offset);
                    float x=layout.getPrimaryHorizontal(offset);
                    float y=(layout.getLineTop(line)+layout.getLineBottom(line))/2f;
                    long time=SystemClock.uptimeMillis();
                    for(int type:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
                        MotionEvent tap=MotionEvent.obtain(time,time+type,type,x,y,0);
                        try{view.dispatchTouchEvent(tap);}finally{tap.recycle();}
                    }
                }
                assertEquals(Arrays.asList(expected),opened);
            });
        }
    }
}
