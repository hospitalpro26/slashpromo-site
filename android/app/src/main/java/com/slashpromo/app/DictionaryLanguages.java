package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.view.*;
import android.widget.*;
import com.google.mlkit.common.model.*;
import com.google.mlkit.nl.translate.*;
import java.util.*;
import static com.slashpromo.app.OwnerUi.*;

final class DictionaryLanguages {
    private final Activity activity;
    private final SharedPreferences prefs;
    private Translator translator;
    private TextToSpeech speech;
    private boolean busy, speakingReady;
    private String message="";
    private LinearLayout panel;

    DictionaryLanguages(Activity a,SharedPreferences prefs) {
        this.activity=a;this.prefs=prefs;
    }
    private boolean alive(){return !activity.isDestroyed()&&!activity.isFinishing();}
    private void notice(String message){Toast.makeText(activity,message,Toast.LENGTH_LONG).show();}

    void pronounce(String word,Locale locale){
        if(speech==null){
            try{
                speech=new TextToSpeech(activity,status->activity.runOnUiThread(()->{
                    if(!alive())return;
                    speakingReady=status==TextToSpeech.SUCCESS;
                    if(speakingReady && speech!=null)pronounce(word,locale);
                    else notice("No speech engine is available.");
                }));
            }catch(RuntimeException e){notice("Speech is unavailable on this device.");}
            return;
        }
        if(!speakingReady){notice("The speech engine is not ready yet.");return;}
        try {
            Set<Voice> voices=speech.getVoices();
            if(voices!=null)for(Voice voice:voices){
                if(voice.isNetworkConnectionRequired() || !locale.getLanguage().equals(voice.getLocale().getLanguage())
                        || !locale.getCountry().equals(voice.getLocale().getCountry()))continue;
                if(voice.getFeatures()!=null && voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))continue;
                if(speech.setVoice(voice)==TextToSpeech.SUCCESS && speech.speak(word,TextToSpeech.QUEUE_FLUSH,null,"word")==TextToSpeech.SUCCESS)return;
            }
        }catch(RuntimeException ignored){}
        notice("Install an offline "+locale.getDisplayName(Locale.ENGLISH)+" voice in Android text-to-speech settings.");
    }
    private Translator client(){
        if(translator==null)translator=Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH).setTargetLanguage(TranslateLanguage.URDU).build());
        return translator;
    }
    private TranslateRemoteModel model(){
        return new TranslateRemoteModel.Builder(TranslateLanguage.URDU).build();
    }
    void close(){
        if(translator!=null)translator.close();
        if(speech!=null){speech.stop();speech.shutdown();}
    }
    void pause(){if(speech!=null)speech.stop();}
    private boolean installed(){return prefs.getBoolean("urdu",false);}
    void panel(LinearLayout box){
        panel=box;
        box.removeAllViews();
        label(box,"OPTIONAL  /  اردو");
        gap(box,8);
        text(box,"Offline Urdu translator",19,NAVY,true);
        gap(box,5);
        text(box,"Add on-device translations for words, definitions and examples. Google Translate may make mistakes, especially with technical terms.",14,MUTED,false);
        if(!message.isEmpty()){gap(box,8);text(box,message,15,TEAL,true);}
        if(!busy){
            if(installed())button(box,"Remove translation model",false,()->new AlertDialog.Builder(activity)
                .setTitle("Remove offline Urdu translation?")
                .setMessage("Dictionary entries and saved words will stay on this device.")
                .setNegativeButton("Keep",null).setPositiveButton("Remove",(d,b)->change(false)).show());
            else button(box,"Download Urdu model · about 30 MB",false,()->change(true));
        }
    }
    private void change(boolean add){
        if(busy)return;
        busy=true;
        message=add?"Downloading Urdu model…":"Removing Urdu model…";
        panel(panel);
        try{
            if(add){
                client().downloadModelIfNeeded(new DownloadConditions.Builder().build())
                        .addOnCompleteListener(task->complete(true,task.isSuccessful()));
            }else{
                if(translator!=null){translator.close();translator=null;}
                RemoteModelManager.getInstance().deleteDownloadedModel(model())
                        .addOnCompleteListener(task->complete(false,task.isSuccessful()));
            }
        }catch(RuntimeException e){complete(add,false);}
    }
    private void complete(boolean add,boolean ok){
        busy=false;
        if(ok)prefs.edit().putBoolean("urdu",add).apply();
        message=ok?(add?"Ready for offline use":"Model removed"):"Could not update the model. Check storage and connectivity, then retry.";
        if(alive() && panel!=null)panel(panel);
    }
    void translate(LinearLayout box,String english,Runnable downloads){
        if(!installed()){
            new AlertDialog.Builder(activity).setTitle("Offline Urdu translation")
                    .setMessage(busy?message:"Download the optional Urdu model first. Google Translate will then work on this device.")
                    .setNegativeButton("Close",null).setPositiveButton("Downloads",(d,b)->downloads.run()).show();
            return;
        }
        box.removeAllViews();
        TextView status=text(box,"Translating on this device…",14,MUTED,false);
        try{
            RemoteModelManager.getInstance().isModelDownloaded(model()).addOnCompleteListener(activity,check->{
                if(!check.isSuccessful() || !check.getResult()){
                    if(check.isSuccessful())prefs.edit().putBoolean("urdu",false).apply();
                    retry(box,english,downloads);return;
                }
                try{
                    client().translate(english).addOnCompleteListener(activity,task->{
                        if(!task.isSuccessful()){retry(box,english,downloads);return;}
                        status.setText("Machine translation  ·  اردو");
                        urdu(box,task.getResult());
                        badge(box);
                    });
                }catch(RuntimeException e){retry(box,english,downloads);}
            });
        }catch(RuntimeException e){retry(box,english,downloads);}
    }
    private void retry(LinearLayout box,String english,Runnable downloads){
        box.removeAllViews();
        text(box,"Urdu translation unavailable.",14,AMBER,false);
        button(box,"Retry",false,()->translate(box,english,downloads));
    }
    static TextView urdu(LinearLayout box,String s){
        TextView u=text(box,s,20,TEAL,false);
        u.setIncludeFontPadding(true);
        u.setTextDirection(View.TEXT_DIRECTION_RTL);
        u.setGravity(Gravity.RIGHT);
        u.setLineSpacing(dp(box.getContext(),4),1.1f);
        return u;
    }
    private void badge(LinearLayout box){
        LinearLayout line=row(activity);
        line.setBackgroundColor(WHITE);
        line.setMinimumHeight(dp(activity,40));
        line.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        line.addView(text(activity,"Powered by ",13,MUTED,false));
        ImageView logo=new ImageView(activity);
        logo.setImageResource(R.drawable.translate_google);
        logo.setContentDescription("Google");
        line.addView(logo,dp(activity,42),dp(activity,16));
        line.addView(text(activity," Translate",13,MUTED,false));
        line.setOnClickListener(v->{
            try{activity.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://translate.google.com/")));}
            catch(ActivityNotFoundException e){notice("A browser is required to open this link.");}
        });
        box.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }
}
