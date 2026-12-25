package com.slashpromo.app;

import android.app.Service;
import android.content.Intent;
import android.os.*;
import com.google.mediapipe.tasks.genai.llminference.LlmInference;
import com.google.mediapipe.tasks.genai.llminference.LlmInferenceSession;
import java.io.File;
import java.util.concurrent.*;

/** Bound, private secondary process. Native inference failure leaves the reader usable. */
public final class DavidsonInferenceService extends Service {
    private static final ExecutorService runner=Executors.newSingleThreadExecutor();
    private volatile boolean closed;
    private final Messenger inbox=new Messenger(new Handler(Looper.getMainLooper(), msg->{
        if(msg.replyTo==null||closed)return true;
        String input=msg.getData().getString("input","");
        Messenger recipient=msg.replyTo;
        if(!input.isEmpty()&&input.length()<=2400)runner.execute(()->generate(input,recipient));
        return true;
    }));
    @Override public IBinder onBind(Intent intent){return inbox.getBinder();}
    @Override public void onDestroy(){closed=true;super.onDestroy();}

    private void generate(String prompt,Messenger recipient){
        if(closed)return;
        String text="";
        try {
            File model=DavidsonModel.weights(this);
            if(DavidsonModel.compatible(this)&&DavidsonModel.enoughMemory(this)
                    &&DavidsonModel.verify(model,DavidsonModel.SIZE,DavidsonModel.HASH,()->!closed)&&!closed){
                try(LlmInference engine=LlmInference.createFromOptions(this,LlmInference.LlmInferenceOptions.builder()
                        .setPreferredBackend(LlmInference.Backend.CPU).setModelPath(model.getAbsolutePath())
                        .setMaxTokens(1024).build());
                    LlmInferenceSession session=LlmInferenceSession.createFromOptions(engine,
                        LlmInferenceSession.LlmInferenceSessionOptions.builder().setTopK(1).setTemperature(0.1f).build())){
                    if(!closed&&session.sizeInTokens(prompt)<=800) {
                        session.addQueryChunk(prompt);
                        if(!closed)text=session.generateResponse();
                    }
                }
            }
        } catch(Exception|LinkageError|OutOfMemoryError unavailable){ text=""; }
        if(closed)return;
        Message response=Message.obtain();
        response.getData().putString("output",text!=null&&text.length()<=520?text:"");
        try{recipient.send(response);}catch(RemoteException unavailable){/* screen left */}
    }
}
