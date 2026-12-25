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
    private final AskBooks mode;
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

    DavidsonStudyPanel(Activity host,String session,BooleanSupplier access,String initial,AskBooks mode){
        super(host);
        this.mode=mode;this.host=host;this.session=session;this.access=access;
        setOrientation(VERTICAL);setSaveEnabled(false);
        LinearLayout hero=section(this,false);
        GradientDrawable bg=new GradientDrawable();bg.setColor(navy);bg.setCornerRadius(dp(15));
        hero.setBackground(bg);hero.setPadding(dp(16),dp(10),dp(16),dp(10));
        label(hero,mode.book,19).setTextColor(0xffffffff);
        label(hero,mode.caption(),15).setTextColor(0xffdeefee);
        topic=label(this,"",14);topic.setVisibility(GONE);
        input=new EditText(host);input.setSaveEnabled(false);input.setMaxLines(4);
        input.setHint(mode==AskBooks.BOTH?"What topic would you like to compare?":"Ask a question about this book");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(320)});
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        if(Build.VERSION.SDK_INT>=26)input.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        addView(input);
        action(this,mode==AskBooks.BOTH?"Compare answers":mode.title,this::ask,true);
        label(this,"Study only · Check the cited page. Leave out patient details.",14);
        output=section(this,false);
        setup=section(this,true);
        modelControls("");
        missingBooks();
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
    private boolean copiesPresent(){
        return (!mode.includes(AskBooks.DAVIDSON)||DavidsonEvidence.available(host,session))
                &&(!mode.includes(AskBooks.OXFORD)||OxfordEvidence.available(host,session));
    }
    private boolean live(int token){return request==token&&allowed()&&copiesPresent();}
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
    private void openReader(AskBooks source){
        if(!allowed()||!mode.includes(source))return;
        host.startActivity(new Intent(host,source==AskBooks.OXFORD?OxfordClinicalActivity.class:DavidsonActivity.class));
    }
    private boolean missingBooks(){
        if(!allowed())return true;
        boolean d=mode.includes(AskBooks.DAVIDSON)&&!DavidsonEvidence.available(host,session);
        boolean o=mode.includes(AskBooks.OXFORD)&&!OxfordEvidence.available(host,session);
        if(!d&&!o)return false;
        label(output,mode==AskBooks.BOTH?"Save both books on this device to compare them.":"Save this edition to ask questions offline.",16);
        if(d)action(output,"Open Davidson downloads",()->openReader(AskBooks.DAVIDSON),false);
        if(o){
            label(output,"Oxford requires the original pages. Topic notes alone cannot provide page citations.",15);
            action(output,"Open Oxford downloads",()->openReader(AskBooks.OXFORD),false);
        }
        return true;
    }
    private void ask(){
        clearAnswer();if(missingBooks())return;
        final String query=mode.question(input.getText().toString(),subject);
        String focus=StudyEvidence.subject(query);
        if(!focus.equals(subject)){subject="";topic.setVisibility(GONE);}
        if(focus.isEmpty()){
            label(output,"Include a condition or topic in your question.",16);return;
        }
        int token=request;
        TextView state=label(output,"Opening saved pages…",15);
        ProgressBar bar=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);output.addView(bar,new LayoutParams(-1,-2));
        action(output,"Stop search",this::clearAnswer,false);
        search=jobs.submit(()->{
            try{
                BooleanSupplier current=()->request==token&&allowed();
                AskBooks.Results results=mode.collect(()->live(token),source->{
                    boolean oxford=source==AskBooks.OXFORD;
                    java.util.function.IntConsumer progress=pct->main.post(()->{
                        if(request!=token||closed)return;
                        int p=Math.max(0,Math.min(100,pct));
                        state.setText("Searching "+(oxford?"Oxford":"Davidson")+" · "+p+"%");
                        bar.setProgress(mode==AskBooks.BOTH?(oxford?50:0)+p/2:p);
                    });
                    progress.accept(0);
                    return oxford?OxfordEvidence.answer(host,session,query,current,progress)
                            :DavidsonEvidence.answer(host,session,query,current,progress);
                });
                main.post(()->{
                    if(request!=token||!allowed())return;
                    output.removeAllViews();
                    if(!live(token)){missingBooks();return;}
                    if(results.empty()){
                        subject="";topic.setVisibility(GONE);
                        label(output,"No clear passage found. Try the condition name or a shorter question.",16);return;
                    }
                    subject=focus;topic.setText("Current topic · "+subject);topic.setVisibility(VISIBLE);
                    display(query,results,token);
                });
            }catch(Exception e){
                main.post(()->{if(request==token&&allowed()){
                    output.removeAllViews();if(missingBooks())return;
                    label(output,"Could not read the saved pages. Check access or refresh the offline copy.",15);
                    if(mode.includes(AskBooks.DAVIDSON))action(output,"Open Davidson",()->openReader(AskBooks.DAVIDSON),false);
                    if(mode.includes(AskBooks.OXFORD))action(output,"Open Oxford",()->openReader(AskBooks.OXFORD),false);
                }});
            }
        });
    }
    private void display(String query,AskBooks.Results results,int token){
        if(mode==AskBooks.BOTH){
            String overview=StudyComparison.overview(query,results.davidson,results.oxford);
            if(!overview.isEmpty()){
                LinearLayout review=section(output,true);
                label(review,"Compare the passages",18);
                label(review,overview,15);
            }
        }
        // Put the best match from each book first, before any secondary matches.
        if(mode.includes(AskBooks.DAVIDSON))best(AskBooks.DAVIDSON,query,results.davidson,token);
        if(mode.includes(AskBooks.OXFORD))best(AskBooks.OXFORD,query,results.oxford,token);
        label(output,"Follow up on "+subject,17);
        for(String intent:new String[]{"Causes","Diagnosis","Investigations","Management","Complications"}){
            action(output,intent,()->{
                if(live(token)){input.setText(intent+" of "+subject);ask();input.requestFocus();}
            },false);
        }
        action(output,"New topic",()->{subject="";topic.setVisibility(GONE);input.setText("");input.requestFocus();},false);
        for(int n=1;n<Math.max(results.davidson.size(),results.oxford.size());n++){
            if(n<results.davidson.size())passage(AskBooks.DAVIDSON,query,results.davidson.get(n),token,false);
            if(n<results.oxford.size())passage(AskBooks.OXFORD,query,results.oxford.get(n),token,false);
        }
    }
    private void best(AskBooks source,String query,List<StudyEvidence.Answer> hits,int token){
        if(hits.isEmpty()){
            LinearLayout empty=section(output,true);label(empty,source.book,18);
            label(empty,"No clear match for this question in the readable passages.",15);
        } else passage(source,query,hits.get(0),token,true);
    }
    private void passage(AskBooks source,String query,StudyEvidence.Answer hit,int token,boolean best){
        List<StudyEvidence.Answer> one=java.util.Collections.singletonList(hit);
        if(!mode.includes(source)||!source.accepts(one))return;
        LinearLayout card=section(output,true);
        label(card,best?source.book:source.book+" · Related passage",18);
        TextView quote=label(card,hit.quote,17);
        int pg=hit.source.page;
        boolean oxford=source==AskBooks.OXFORD;
        action(card,oxford?OxfordEvidence.pageLabel(pg):"Davidson · Open PDF page "+pg,()->{
            if(!live(token))return;
            Intent intent=oxford?OxfordEvidence.open(host,session,pg):DavidsonEvidence.open(host,session,pg);
            if(intent!=null&&live(token))host.startActivity(intent);
        },false);
        if(best&&DavidsonModel.installed(host)&&DavidsonModel.compatible(host)){
            if(DavidsonStudy.canSummarize(source,query,one)){
                LinearLayout summary=section(card,false);
                action(summary,"Summarise this passage",()->explain(summary,source,query,one,token),true);
            } else label(card,"Use the original wording to check numbers and qualifications.",14);
        }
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
    }
    private void disconnect(){
        if(timeout!=null){main.removeCallbacks(timeout);timeout=null;}
        if(link!=null){
            ServiceConnection old=link;link=null;
            try{host.unbindService(old);}catch(IllegalArgumentException ignored){}
        }
    }
    private void explain(LinearLayout box,AskBooks source,String query,List<StudyEvidence.Answer> hits,int token){
        if(!mode.includes(source)||!live(token))return;
        if(link!=null){Toast.makeText(host,"Finish the first summary before starting another.",Toast.LENGTH_SHORT).show();return;}
        box.removeAllViews();
        if(!DavidsonModel.enoughMemory(host)){label(box,"Free some memory to use AI. Your passages are available below.",15);return;}
        String prompt=DavidsonStudy.prompt(source,query,hits);
        if(prompt.isEmpty())return;
        label(box,"Preparing your offline study note…",15);
        action(box,"Stop",()->{disconnect();box.removeAllViews();},false);
        link=new ServiceConnection(){
            private void finish(String draft){
                if(link!=this)return;
                disconnect();box.removeAllViews();
                if(!live(token)||!DavidsonModel.installed(host))return;
                String safe=DavidsonStudy.checked(source,draft,query,hits);
                if(safe.isEmpty()){label(box,"No reliable summary available. Read the original passage above.",15);return;}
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
        timeout=()->{disconnect();box.removeAllViews();if(live(token))label(box,"AI took too long. Read the cited passage above.",15);};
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
        else if(ready)label(setup,"Qwen 2.5 · Ready offline. All supported books use this download.",15);
        else{
            label(setup,"Use Qwen 2.5 for short study notes from matching passages. Search and recall work without it.",15);
            action(setup,(partial?"Resume":"Download")+" AI model · 547 MB",()->{
                dialog=new AlertDialog.Builder(host).setTitle("Download offline AI?")
                    .setMessage("Qwen 2.5 0.5B Instruct · Apache 2.0 · 547 MB from Hugging Face. Use Wi-Fi and keep this screen open. This model is shared by all supported books on this device. Questions and books stay here.")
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
