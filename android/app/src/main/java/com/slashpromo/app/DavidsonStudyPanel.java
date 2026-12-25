package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** A single foreground study session. Detached views discard prompts, tasks and callbacks. */
final class DavidsonStudyPanel extends LinearLayout {
    private final Activity host;
    private final String session;
    private final BooleanSupplier access;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService jobs=Executors.newFixedThreadPool(2);
    private final LinearLayout output,setup;
    private final EditText input;
    private final TextView topic;
    private volatile boolean closed;
    private volatile int request,transfer;
    private Future<?> search,download;
    private String subject="";
    private ServiceConnection link;
    private Runnable timeout;
    private AlertDialog dialog;
    private final int navy=0xff102e4d,teal=0xff106b63;

    DavidsonStudyPanel(Activity host,String session,BooleanSupplier access,String initial){
        super(host);
        this.host=host;this.session=session;this.access=access;
        setOrientation(VERTICAL);setSaveEnabled(false);
        topic=label(this,"",14);topic.setVisibility(GONE);
        input=new EditText(host);input.setSaveEnabled(false);input.setMaxLines(4);
        input.setHint("Ask about a topic in Davidson");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(320)});
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        if(Build.VERSION.SDK_INT>=26)input.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        addView(input);
        action(this,"Ask Davidson",this::ask,true);
        label(this,"Study only · Check the cited page. Leave out patient details.",14);
        output=section(this,false);
        setup=section(this,true);
        modelControls("");
        input.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){clearAnswer();}
        });
        if(initial!=null&&!initial.trim().isEmpty()){
            input.setText(initial);post(()->{if(allowed()&&initial.equals(input.getText().toString()))ask();});
        }
    }
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private LinearLayout section(LinearLayout parent,boolean card){
        LinearLayout col=new LinearLayout(host);col.setOrientation(VERTICAL);
        LayoutParams params=new LayoutParams(-1,-2);
        if(card){
            GradientDrawable bg=new GradientDrawable();bg.setColor(0xfff3f7fa);bg.setStroke(dp(1),0xffd4dfe7);
            bg.setCornerRadius(dp(15));col.setBackground(bg);col.setPadding(dp(13),dp(10),dp(13),dp(12));
            params.topMargin=dp(12);
        }
        parent.addView(col,params);return col;
    }
    private TextView label(LinearLayout parent,String text,int size){
        TextView v=new TextView(host);v.setText(text);v.setTextSize(size);v.setTextColor(navy);
        v.setPadding(0,dp(5),0,dp(5));v.setSaveEnabled(false);
        if(size>=18)v.setTypeface(null,android.graphics.Typeface.BOLD);
        parent.addView(v);return v;
    }
    private Button action(LinearLayout parent,String text,Runnable run,boolean primary){
        Button b=new Button(host);b.setAllCaps(false);b.setText(text);b.setTextSize(16);
        b.setTextColor(primary?0xffffffff:teal);
        b.setBackgroundTintList(android.content.res.ColorStateList.valueOf(primary?navy:0xffdef4ef));
        b.setOnClickListener(v->{if(allowed())run.run();});
        parent.addView(b,new LayoutParams(-1,-2));return b;
    }
    private boolean allowed(){return !closed&&access.getAsBoolean();}
    private boolean live(int token){return request==token&&allowed()&&DavidsonEvidence.available(host,session);}
    private void clearAnswer(){
        request++;if(search!=null)search.cancel(true);
        disconnect();output.removeAllViews();
    }
    @Override protected void onDetachedFromWindow(){
        closed=true;transfer++;if(download!=null)download.cancel(true);
        if(dialog!=null)dialog.dismiss();
        clearAnswer();jobs.shutdownNow();main.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }
    private void ask(){
        clearAnswer();if(!allowed())return;
        String text=input.getText().toString().trim();
        if(!DavidsonEvidence.available(host,session)){
            label(output,"Save this edition to the device to ask questions offline.",16);
            action(output,"Open Davidson downloads",()->host.startActivity(new Intent(host,DavidsonActivity.class)),false);
            return;
        }
        String focus=StudyEvidence.subject(text);
        if(focus.isEmpty()&&!subject.isEmpty()&&text.matches("(?i)(?:what about |and )?(?:causes?|symptoms?|features|investigations|diagnosis|treatment|management|complications)\\??")){
            text=text.replace("?","")+" of "+subject;
            input.setText(text);focus=subject;
        }
        if(focus.isEmpty()){
            label(output,"Include a condition or topic in your question.",16);return;
        }
        final String query=text;
        if(!focus.equals(subject)){subject="";topic.setVisibility(GONE);}
        int token=request;
        TextView state=label(output,"Searching the saved book…",15);
        action(output,"Stop search",this::clearAnswer,false);
        search=jobs.submit(()->{
            try{
                List<StudyEvidence.Answer> hits=DavidsonEvidence.answer(host,session,query,
                        ()->request==token&&allowed(),pct->main.post(()->{
                            if(request==token&&!closed)state.setText("Searching Davidson · "+pct+"%");
                        }));
                main.post(()->{
                    if(request!=token||!allowed())return;
                    output.removeAllViews();
                    if(!live(token)){label(output,"Reopen the saved edition to check access.",15);return;}
                    if(hits.isEmpty()){label(output,"No clear passage found. Try the condition name or a shorter question.",16);return;}
                    subject=StudyEvidence.subject(query);topic.setText("Current topic · "+subject);topic.setVisibility(VISIBLE);
                    display(query,hits,token);
                });
            }catch(Exception e){
                main.post(()->{if(request==token&&allowed()){
                    output.removeAllViews();label(output,"Could not open this edition. Check access or refresh your offline copy.",15);
                    action(output,"Open Davidson",()->host.startActivity(new Intent(host,DavidsonActivity.class)),false);
                }});
            }
        });
    }
    private void display(String query,List<StudyEvidence.Answer> hits,int token){
        LinearLayout summary=section(output,false);
        if(DavidsonModel.installed(host)&&DavidsonModel.compatible(host)){
            if(DavidsonStudy.canSummarize(query,hits))
                action(summary,"Summarise on this device",()->explain(summary,query,hits,token),true);
            else label(summary,"Direct quotations only for this question. Check numbers and qualifications on the original page.",14);
        }
        int n=0;
        for(StudyEvidence.Answer hit:hits){
            LinearLayout card=section(output,true);
            label(card,(n++==0?"Best matching passage":"Related passage"),18);
            TextView quote=label(card,hit.quote,17);
            int pg=hit.source.page;
            action(card,"Davidson · Open PDF page "+pg,()->{
                if(!live(token))return;
                Intent intent=DavidsonEvidence.open(host,session,pg);
                if(intent!=null&&live(token))host.startActivity(intent);
            },false);
            DavidsonStudy.Quiz quiz=DavidsonStudy.quiz(hit.quote);
            if(quiz!=null){
                LinearLayout answers=section(card,false);
                action(answers,"Test my recall",()->{
                    if(!live(token))return;
                    quote.setText(quiz.exercise);answers.removeAllViews();
                    label(answers,"Which word completes this passage?",15);
                    for(String choice:quiz.choices)action(answers,choice,()->{
                        if(!live(token))return;
                        answers.removeAllViews();quote.setText(hit.quote);
                        label(answers,(quiz.answer.equals(choice)?"Correct · ":"The original word is ")+quiz.answer,16);
                    },false);
                },false);
            }
            if(n==1){
                label(output,"Follow up on "+subject,17);
                for(String intent:new String[]{"Causes","Diagnosis","Management","Complications"}){
                    action(output,intent,()->{if(live(token)){input.setText(intent+" of "+subject);ask();input.requestFocus();}},false);
                }
                action(output,"New topic",()->{subject="";topic.setVisibility(GONE);input.setText("");input.requestFocus();},false);
            }
        }
    }
    private void disconnect(){
        if(timeout!=null){main.removeCallbacks(timeout);timeout=null;}
        if(link!=null){
            ServiceConnection old=link;link=null;
            try{host.unbindService(old);}catch(IllegalArgumentException ignored){}
        }
    }
    private void explain(LinearLayout box,String query,List<StudyEvidence.Answer> hits,int token){
        if(!live(token)||link!=null)return;
        box.removeAllViews();
        if(!DavidsonModel.enoughMemory(host)){label(box,"Free some memory to use AI. Your passages are available below.",15);return;}
        String prompt=DavidsonStudy.prompt(query,hits);
        if(prompt.isEmpty())return;
        label(box,"Preparing your offline study note…",15);
        action(box,"Stop",()->{disconnect();box.removeAllViews();},false);
        link=new ServiceConnection(){
            private void finish(String draft){
                if(link!=this)return;
                disconnect();box.removeAllViews();
                if(!live(token)||!DavidsonModel.installed(host))return;
                String safe=DavidsonStudy.checked(draft,query,hits);
                if(safe.isEmpty()){label(box,"No reliable summary available. Read the cited passages below.",15);return;}
                label(box,"Offline AI study note",18);label(box,safe,17);
                label(box,"AI can make mistakes. Verify the full passage before using this note.",14);
            }
            public void onServiceConnected(ComponentName n,IBinder binder){
                if(link!=this)return;
                if(!live(token)){disconnect();return;}
                Message msg=Message.obtain();msg.getData().putString("input",prompt);
                msg.replyTo=new Messenger(new Handler(Looper.getMainLooper(),reply->{
                    finish(reply.getData().getString("output",""));return true;
                }));
                try{new Messenger(binder).send(msg);}catch(RemoteException e){finish("");}
            }
            public void onNullBinding(ComponentName n){finish("");}
            public void onBindingDied(ComponentName n){finish("");}
            public void onServiceDisconnected(ComponentName n){finish("");}
        };
        timeout=()->{disconnect();box.removeAllViews();if(live(token))label(box,"AI took too long. Read the cited passage instead.",15);};
        main.postDelayed(timeout,120000);
        try{
            if(host.bindService(new Intent(host,DavidsonInferenceService.class),link,Context.BIND_AUTO_CREATE))return;
        }catch(RuntimeException unavailable){/* ordinary reader remains available */}
        disconnect();box.removeAllViews();label(box,"On-device AI unavailable. You can still read the quoted passages.",15);
    }
    private void modelControls(String note){
        setup.removeAllViews();
        label(setup,"Optional offline AI",18);
        if(!note.isEmpty())label(setup,note,15);
        boolean ready=DavidsonModel.installed(host);
        boolean partial=DavidsonModel.partial(host).length()>0;
        if(!DavidsonModel.compatible(host))label(setup,"This device supports passage search and recall. The optional model needs a compatible 64-bit ARM phone.",15);
        else if(ready)label(setup,"Qwen 2.5 · Saved on this device. Ask a question to summarise eligible passages.",15);
        else{
            label(setup,"Use Qwen 2.5 for short study notes from matching passages. Search and recall work without it.",15);
            action(setup,(partial?"Resume":"Download")+" AI model · 547 MB",()->{
                dialog=new AlertDialog.Builder(host).setTitle("Download offline AI?")
                    .setMessage("Qwen 2.5 0.5B Instruct · Apache 2.0 · 547 MB from Hugging Face. Use Wi-Fi and keep this screen open. The model is shared on this device. Your questions and book stay here.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Download",(d,w)->{if(allowed())startDownload();}).show();
            },false);
        }
        if(ready||partial)action(setup,ready?"Remove AI model":"Delete partial download",()->{
            dialog=new AlertDialog.Builder(host).setTitle("Remove the AI download?")
                .setMessage("This removes the optional model from this phone. Your books and progress stay in place.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{
                    if(!allowed())return;
                    clearAnswer();setup.removeAllViews();label(setup,"Removing…",15);
                    jobs.submit(()->{boolean ok=DavidsonModel.remove(host);main.post(()->{
                        if(allowed())modelControls(ok?"AI download removed.":"Could not remove the download.");
                    });});
                }).show();
        },false);
    }
    private void startDownload(){
        int id=++transfer;setup.removeAllViews();
        TextView status=label(setup,"Preparing download…",16);
        ProgressBar bar=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);bar.setMax(100);setup.addView(bar);
        Button stop=action(setup,"Pause download",()->{
            transfer++;if(download!=null)download.cancel(true);modelControls("Download paused.");
        },false);
        download=jobs.submit(()->{
            try{
                DavidsonModel.download(host,()->transfer==id&&allowed(),pct->main.post(()->{
                    if(id!=transfer||closed)return;
                    bar.setProgress(pct);status.setText(pct<100?"Downloading AI model · "+pct+"%":"Verifying model…");
                    if(pct==100)stop.setVisibility(GONE);
                }));
                main.post(()->{if(transfer==id&&allowed()){
                    modelControls("Ready to use offline.");
                    if(!input.getText().toString().trim().isEmpty())ask();
                }});
            }catch(Exception e){main.post(()->{
                if(transfer==id&&allowed())modelControls("Download interrupted. Check your connection and storage, then retry.");
            });}
        });
    }
}
