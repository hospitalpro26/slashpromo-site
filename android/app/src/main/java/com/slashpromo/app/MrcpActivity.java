package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import android.util.AtomicFile;
import android.net.Uri;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import static com.slashpromo.app.OwnerUi.*;

/** Independent registered-account module. No dependency on FCPS codes or book approvals. */
public final class MrcpActivity extends Activity {
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private AccountClient client;
    private OxfordClinicalOffline ticket;
    private String token="", account="";
    private SharedPreferences prefs;
    private AtomicFile file;
    private MrcpBank bank;
    private Dialog scanDialog;
    private MrcpBank.Edition edition;
    static final String BANK="mrcp.bank";
    private LinearLayout body;
    private ScrollView scroll;
    private boolean working, offline, reviewing, inCase;
    private List<Integer> queue=new ArrayList<>();
    private int position, pending=-1;
    private final Set<String> retried=new HashSet<>();
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable monitor=new Runnable(){
        public void run(){
            if(!account.isEmpty())allowed();
            if(!isFinishing())handler.postDelayed(this,60000);
        }
    };
    public void onCreate(Bundle state){
        super.onCreate(state);
        ScreenshotPolicy.apply(this,getWindow());
        edition=MrcpBank.Edition.from(getIntent().getStringExtra(BANK));
        client=new AccountClient(this);
        ticket=OxfordClinicalOffline.mrcp(this,client);
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        body=column(this); body.setPadding(d(16),d(14),d(16),d(30));
        scroll.addView(body); setContentView(scroll);
    }
    protected void onResume(){
        super.onResume();
        handler.postDelayed(monitor,60000);
        if(working)return;
        if(account.isEmpty())check();else if(allowed() && edition==null)chooseBank();
    }
    protected void onPause(){closeScan();handler.removeCallbacks(monitor);super.onPause();}
    protected void onDestroy(){io.shutdownNow();super.onDestroy();}
    public void onBackPressed(){if(inCase && allowed())dashboard();else finish();}
    private int d(int n){return dp(this,n);}
    private TextView line(LinearLayout parent,String value,int size,int colour,boolean strong){
        TextView view=text(this,value,size,colour,strong);
        view.setPadding(0,d(4),0,d(7)); parent.addView(view); return view;
    }
    private TextView action(LinearLayout parent,String name,int bg,int fg,Runnable tap){
        TextView v=text(this,name,16,fg,true); v.setMinHeight(d(49));
        v.setGravity(Gravity.CENTER_VERTICAL); v.setPadding(d(14),d(11),d(12),d(11));
        clickable(v,bg,12,bg==WHITE?BORDER:0,()->{if(account.isEmpty() || allowed())tap.run();});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=d(9);
        parent.addView(v,lp);return v;
    }
    private void page(boolean question){
        inCase=question;body.removeAllViews();
        String back=question?"Bank overview":edition==null?"Slashview home":"MRCP Part 2";
        action(body,"‹   "+back,BACKGROUND,BLUE,this::onBackPressed);
        if(edition!=null)line(body,question?"MRCP PART 2    /    "+edition.title:"MRCP PART 2",13,TEAL,true);
        scroll.scrollTo(0,0);
    }
    private boolean allowed(){
        try{if(!account.isEmpty()&&account.equals(ticket.current(token)))return true;}catch(Exception ignored){}
        locked("Reconnect to verify your registered account. Your study history is saved.");
        return false;
    }
    private void locked(String message){
        StudySharing.section(this, "");
        closeScan();
        account="";token="";bank=null;prefs=null;file=null;queue.clear();offline=false;working=false;
        page(false);
        line(body,"Registration required",25,NAVY,true);
        line(body,message,16,INK,false);
        action(body,"Register or sign in",NAVY,WHITE,()->startActivity(new Intent(this,AccountPreviewActivity.class)));
        action(body,"Check access again",WHITE,BLUE,this::check);
    }
    private void check(){
        if(working)return;
        token=client.session();
        if(token.isEmpty()){locked("Use your Slashview account to open the questions and download them for offline practice.");return;}
        working=true;page(false);
        line(body,"Checking your account…",18,NAVY,true);
        final String session=token;
        io.execute(()->{
            try{
                String id;
                try{id=ticket.current(session);}
                catch(Exception renew){
                    AccountClient.Result me=client.request("/v1/me",null,session);
                    if(me.status==401||me.status==403)throw new SecurityException();
                    if(!me.ok())throw new java.io.IOException();
                    id=me.body.getJSONObject("account").getString("id");
                    ticket.accept(id,1,session);
                }
                String current=id;
                if(edition==null){
                    ui(()->{
                        working=false; account=current;
                        if(allowed())chooseBank();
                    });
                    return;
                }
                AtomicFile storage=MrcpBank.file(this,id,edition);
                MrcpBank cached=null;
                boolean corrupt=false;
                if(storage.getBaseFile().exists() || new java.io.File(storage.getBaseFile()+".bak").exists()){
                    try{cached=MrcpBank.open(storage,ticket,id,session,edition);}catch(Exception e){corrupt=true;}
                }
                final MrcpBank local=cached;
                final boolean damaged=corrupt;
                ui(()->{
                    working=false; account=current;
                    if(!allowed())return;
                    prefs=getSharedPreferences(edition.preferences(account),MODE_PRIVATE);
                    bank=local;offline=local!=null;file=storage;dashboard();
                    if(damaged)line(body,"Could not verify the saved copy. Download again to repair it.",15,RED,true);
                });
            }catch(SecurityException denied){ui(()->locked("Your account needs to be active. Please check your membership."));}
            catch(Exception unavailable){ui(()->locked("Connect once to verify registration or renew offline access."));}
        });
    }
    private void ui(Runnable task){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())task.run();});}
    private void load(boolean save){
        if(working||!allowed())return;
        working=true;page(false);
        String label=save?"Downloading":"Opening online";
        TextView status=line(body,label+" · 0%",21,NAVY,true);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);body.addView(bar);
        String who=account,session=token;
        AtomicFile dest=save?file:null;
        io.execute(()->{
            try{
                MrcpBank loaded=MrcpBank.fetch(client,ticket,who,session,dest,n->ui(()->{
                    bar.setProgress(n);status.setText(label+" · "+n+"%");
                }),edition);
                ui(()->{
                    working=false;if(!who.equals(account)||!allowed())return;
                    bank=loaded;offline=save;dashboard();
                    if(save) StudySharing.download(this, "mrcp-" + edition.id, true);
                    if(save)Toast.makeText(this,"100% · Available offline",Toast.LENGTH_SHORT).show();
                });
            }catch(SecurityException denied){
                ui(()->{if(session.equals(client.session()))ticket.revoke();locked("Sign in again to verify access.");});
            }catch(Exception problem){
                ui(()->{working=false;if(!allowed())return;dashboard();
                    if(save && session.equals(token) && who.equals(account)) StudySharing.download(this, "mrcp-" + edition.id, false);
                    line(body,"Could not download a verified copy. Check the connection and retry. Progress is unchanged.",15,RED,true);});
            }
        });
    }
    private int chosen(int i){return prefs.getInt("pick."+i,-1);}
    private boolean saved(int i){return prefs.getBoolean("flag."+i,false);}
    private void chooseBank(){
        StudySharing.section(this, "mrcp");
        page(false);
        line(body,"MRCP Part 2",28,NAVY,true);
        int banks=MrcpBank.Edition.values().length;
        line(body,java.text.NumberFormat.getIntegerInstance(java.util.Locale.UK).format(banks*MrcpBank.COUNT)+" best-of-five cases  ·  "+banks+" banks",16,TEAL,true);
        for(MrcpBank.Edition item:MrcpBank.Edition.values()){
            LinearLayout section=card(body);
            line(section,item.title,21,NAVY,true);
            line(section,item==MrcpBank.Edition.NEURO?"300 cases  ·  Stroke, seizures and neuromuscular disease"
                    :item==MrcpBank.Edition.CARDIO?"300 cases  ·  Rhythm disorders, valve disease and heart failure"
                    :item==MrcpBank.Edition.RHEUM?"300 cases  ·  Arthritis, connective tissue disease and vasculitis"
                    :item==MrcpBank.Edition.HEP?"300 cases  ·  20 liver imaging questions"
                    :item==MrcpBank.Edition.GASTRO?"300 cases  ·  20 abdominal imaging questions"
                    :item==MrcpBank.Edition.ENDO?"300 cases  ·  20 graph questions"
                    :item==MrcpBank.Edition.PULM?"300 cases  ·  20 chest imaging questions"
                    :item==MrcpBank.Edition.NEPH?"300 cases  ·  6 CTs and 14 ultrasounds"
                    :item==MrcpBank.Edition.EMERG
                    ?"150 poisoning cases  ·  150 clinical emergencies"
                    :"300 cases  ·  Blood disorders and their management",15,INK,false);
            SharedPreferences history=getSharedPreferences(item.preferences(account),MODE_PRIVATE);
            int done=0;
            for(int i=0;i<MrcpBank.COUNT;i++)if(history.contains("pick."+i))done++;
            line(section,done+" / 300 attempted",14,MUTED,true);
            action(section,history.contains("last")?"Continue practice  ›":"Open question bank  ›",TEAL,WHITE,
                    ()->startActivity(new Intent(this,MrcpActivity.class).putExtra(BANK,item.id)));
        }
        line(body,"Open a bank to practise online or download it separately. Your answers and bookmarks stay with each bank.",15,MUTED,false);
    }
    private void dashboard(){
        StudySharing.section(this, "mrcp-" + edition.id);
        page(false);
        LinearLayout hero=card(body);
        line(hero,edition.title,25,NAVY,true);
        line(hero,"300 clinical scenarios  ·  Best of five",16,INK,false);
        if(edition==MrcpBank.Edition.HEP)
            line(hero,"20 image cases  ·  Liver CT, MRI and ultrasound"+(offline?"":"  ·  2.7 MB with images"),15,INK,false);
        if(edition==MrcpBank.Edition.GASTRO)
            line(hero,"20 image cases  ·  Abdominal CT and MRI"+(offline?"":"  ·  2.3 MB with images"),15,INK,false);
        if(edition==MrcpBank.Edition.ENDO)
            line(hero,"20 graphs  ·  Glucose and hormone tests"+(offline?"":"  ·  1.4 MB with charts"),15,INK,false);
        if(edition==MrcpBank.Edition.PULM)
            line(hero,"20 image cases  ·  Chest CT and X-ray"+(offline?"":"  ·  2.2 MB with images"),15,INK,false);
        if(edition==MrcpBank.Edition.NEPH)
            line(hero,"20 image cases  ·  6 CTs and 14 ultrasounds"+(offline?"":"  ·  2.1 MB with scans"),15,INK,false);
        line(hero,offline?"100%  ·  Available offline":bank==null?"Available to download":"Online session  ·  Not saved",14,TEAL,true);
        if(bank==null){
            action(body,"Download for offline practice",NAVY,WHITE,()->load(true));
            action(body,"Practise online",WHITE,BLUE,()->load(false));
            line(body,"Choose one answer, then check the reasoning for all five options. Bookmark cases or revisit mistakes.",16,INK,false);
        }else{
            int done=0,right=0,marks=0;
            Map<String,Integer> topics=new LinkedHashMap<>();
            for(int i=0;i<MrcpBank.COUNT;i++){
                MrcpBank.Question q=bank.questions.get(i);
                if(saved(i))marks++;
                if(chosen(i)>=0){done++;if(chosen(i)==q.answer)right++;}
                topics.put(q.topic,topics.getOrDefault(q.topic,0)+(chosen(i)>=0?1:0));
            }
            ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            bar.setMax(300);bar.setProgress(done);hero.addView(bar);
            line(hero,done+" / 300 attempted     ·     "+right+" correct",15,INK,true);
            if(!offline)action(body,"Download for offline practice",MINT,TEAL,()->load(true));
            if(prefs.contains("last"))action(body,"Resume question "+(1+prefs.getInt("last",0)),NAVY,WHITE,()->start("resume",""));
            if(done<300)action(body,"Mixed practice  ·  "+(300-done)+" unseen",TEAL,WHITE,()->start("new",""));
            if(bank.imageCount>0)
                action(body,edition==MrcpBank.Edition.ENDO?"Graph practice  ·  "+bank.imageCount+" charts":"Image practice  ·  "+bank.imageCount+" scans",PALE_BLUE,BLUE,()->start("images",""));
            action(body,"Browse all 300 questions",WHITE,BLUE,()->start("all",""));
            action(body,"Go to question number",WHITE,BLUE,this::jump);
            if(done>right)action(body,"Retry incorrect  ·  "+(done-right),PALE_RED,RED,()->start("wrong",""));
            if(marks>0)action(body,"Bookmarks  ·  "+marks,PALE_BLUE,BLUE,()->start("saved",""));
            line(body,"Practice by topic",20,NAVY,true);
            for(String topic:topics.keySet())
                action(body,topic+"   ·   "+topics.get(topic)+"/30",WHITE,INK,()->start("topic",topic));
            if(offline)action(body,"Remove offline copy",WHITE,RED,()->new AlertDialog.Builder(this)
                .setMessage("Remove the downloaded questions? Your answers and bookmarks will stay.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dialog,w)->{
                    if(allowed()){MrcpBank.remove(file);offline=false;bank=null;dashboard();}
                }).show());
        }
        line(body,"Offline access is tied to this account and device. Reconnect every 30 days. Sign-out locks the bank.",14,MUTED,false);
        line(body,"Independent revision material. For study only. Check current local guidance before clinical use.",14,MUTED,false);
    }
    private void jump(){
        EditText field=new EditText(this);
        field.setHint("1–300");
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Go to question").setView(field)
                .setPositiveButton("Open",null).setNegativeButton("Cancel",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(account.isEmpty() || !allowed()){dialog.dismiss();return;}
            int n=0;
            try{n=Integer.parseInt(field.getText().toString());}catch(NumberFormatException ignored){}
            if(n<1 || n>MrcpBank.COUNT){field.setError("Choose 1 to 300");return;}
            dialog.dismiss();start("all","");visit(n-1);
        });
    }
    private void start(String mode,String topic){
        queue.clear();retried.clear();position=0;reviewing=mode.equals("wrong");
        if(mode.equals("resume")){
            try{
                JSONArray a=new JSONArray(prefs.getString("queue","[]"));
                for(int i=0;i<a.length();i++)queue.add(a.getInt(i));
                position=queue.indexOf(prefs.getInt("last",0));
                reviewing=prefs.getBoolean("review",false);
                retried.addAll(prefs.getStringSet("retried",Collections.emptySet()));
                if(position<0)throw new JSONException("Missing queue");
            }catch(JSONException e){start("all","");return;}
        }else{
            for(int i=0;i<300;i++){
                MrcpBank.Question q=bank.questions.get(i);
                if(mode.equals("all") || mode.equals("images")&&q.figure!=null
                        || mode.equals("topic")&&topic.equals(q.topic)
                        || mode.equals("new")&&chosen(i)<0 || mode.equals("saved")&&saved(i)
                        || reviewing&&chosen(i)>=0&&chosen(i)!=q.answer)queue.add(i);
            }
            if(mode.equals("new")||reviewing)Collections.shuffle(queue);
            if(queue.isEmpty()){dashboard();return;}
            prefs.edit().putString("queue",new JSONArray(queue).toString()).putBoolean("review",reviewing).remove("retried").apply();
        }
        visit(position);
    }
    private void visit(int pos){
        position=pos;pending=-1;
        int i=queue.get(pos);prefs.edit().putInt("last",i).apply();
        showQuestion((!reviewing || retried.contains(String.valueOf(i))) && chosen(i)>=0,false);
    }
    private void showQuestion(boolean revealed,boolean focus){
        if(!allowed())return;
        int i=queue.get(position);MrcpBank.Question q=bank.questions.get(i);
        page(true);
        line(body,"Question "+(i+1)+"     ·     "+(position+1)+" of "+queue.size()+" in this set",15,MUTED,true);
        LinearLayout caseCard=card(body);
        line(caseCard,q.stem,17,INK,false);
        if(q.figure!=null)figure(caseCard,q.figure);
        line(caseCard,q.ask,17,NAVY,true);
        TextView[] options=new TextView[5];
        TextView submit=text(this,"Check answer",16,WHITE,true);
        int pick=revealed?chosen(i):pending;
        for(int k=0;k<5;k++){
            int key=k;
            String name=(char)('A'+k)+"    "+q.labels[k];
            if(revealed){
                boolean correct=k==q.answer;
                TextView a=line(body,name+(correct?"   ✓":"")+(k==pick?"  ·  Your answer":""),16,
                        correct?TEAL:k==pick?RED:MUTED,correct||k==pick);
                a.setPadding(d(12),d(12),d(12),d(12));a.setBackgroundColor(correct?MINT:k==pick?PALE_RED:WHITE);
            }else{
                options[k]=action(body,name,WHITE,INK,()->{
                    pending=key;
                    for(int m=0;m<5;m++)highlight(options[m],m==key);
                    submit.setEnabled(true);submit.setAlpha(1);
                });
                highlight(options[k],k==pending);
            }
        }
        if(!revealed){
            submit.setGravity(Gravity.CENTER);submit.setMinHeight(d(50));
            clickable(submit,NAVY,12,0,()->{
                if(!allowed()||pending<0)return;
                if(reviewing)retried.add(String.valueOf(i));
                StudySharing.answer(this, "mrcp-" + edition.id, pending == q.answer);
                prefs.edit().putInt("pick."+i,pending).putStringSet("retried",new HashSet<>(retried)).apply();
                showQuestion(true,true);
            });
            submit.setEnabled(pending>=0);submit.setAlpha(pending<0?.5f:1f);body.addView(submit);
        }else{
            LinearLayout result=card(body);
            line(result,(pick==q.answer?"Correct":"Review your answer")+"  ·  "+(char)('A'+q.answer),16,pick==q.answer?TEAL:RED,true);
            line(result,q.labels[q.answer],21,NAVY,true);
            line(result,q.why,16,INK,false);
            line(result,"Key finding",14,TEAL,true);line(result,q.clues[q.answer],16,INK,false);
            line(body,"Why the other options fit less well",18,NAVY,true);
            for(int k=0;k<5;k++)if(k!=q.answer){
                LinearLayout note=card(body);
                line(note,(char)('A'+k)+"   "+q.labels[k],16,k==pick?RED:NAVY,true);
                line(note,q.clues[k],15,INK,false);
            }
            if(q.figure!=null){
                LinearLayout credits=card(body);
                line(credits,edition==MrcpBank.Edition.ENDO?"Chart data":"Image credit",14,TEAL,true);
                line(credits,q.figure.credit,14,INK,false);
                if(edition!=MrcpBank.Edition.ENDO){
                    action(credits,"Original figure  ↗",WHITE,BLUE,()->openWeb(q.figure.source));
                    String version=q.figure.licence.contains("/2.0/")?"2.0":q.figure.licence.contains("/3.0/")?"3.0":"4.0";
                    action(credits,"CC BY "+version+" licence  ↗",
                            WHITE,BLUE,()->openWeb(q.figure.licence));
                }
            }
            action(body,"Reading for this topic",WHITE,BLUE,()->references(q));
            action(body,"Try again",WHITE,BLUE,()->{pending=-1;showQuestion(false,false);});
            if(focus)scroll.post(()->scroll.scrollTo(0,Math.max(0,result.getTop()-d(32))));
        }
        TextView flag=action(body,saved(i)?"★  Bookmarked":"☆  Bookmark",BACKGROUND,BLUE,()->{});
        flag.setOnClickListener(v->{if(allowed()){
            boolean yes=!saved(i);prefs.edit().putBoolean("flag."+i,yes).apply();
            flag.setText(yes?"★  Bookmarked":"☆  Bookmark");
        }});
        if(position+1<queue.size())action(body,"Next question  ›",TEAL,WHITE,()->visit(position+1));
        else action(body,"Finish set",TEAL,WHITE,this::dashboard);
        if(position>0)action(body,"‹  Previous question",WHITE,BLUE,()->visit(position-1));
    }
    private void highlight(TextView view,boolean yes){
        view.setSelected(yes);
        view.setBackground(background(this,yes?PALE_BLUE:WHITE,12,yes?BLUE:BORDER));
        view.setTextColor(yes?BLUE:INK);
    }
    private void figure(LinearLayout parent,MrcpBank.Figure figure){
        boolean chart=edition==MrcpBank.Edition.ENDO;
        android.graphics.Bitmap bitmap=figure.bitmap();
        if(bitmap==null){
            line(parent,"Unable to display this figure. Reopen the bank to retry.",15,RED,true);
            return;
        }
        line(parent,figure.modality+(chart?"  ·  Simulated":"  ·  Teaching image"),14,TEAL,true);
        ImageView image=new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setAdjustViewBounds(true);
        image.setImageBitmap(bitmap);
        image.setContentDescription(figure.modality+(chart?". "+figure.credit+" Open full-screen chart":". Open full-screen scan"));
        Runnable inspect=()->{
            if(!allowed() || scanDialog!=null)return;
            Dialog window=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
            scanDialog=window;
            LinearLayout panel=column(this);
            panel.setBackgroundColor(NAVY);
            panel.setOnApplyWindowInsetsListener((v,insets)->{
                v.setPadding(insets.getSystemWindowInsetLeft()+d(8),insets.getSystemWindowInsetTop()+d(6),
                    insets.getSystemWindowInsetRight()+d(8),insets.getSystemWindowInsetBottom()+d(6));
                return insets;
            });
            action(panel,"‹   Back to question",NAVY,WHITE,window::dismiss);
            EcgView viewer=new EcgView(this,bitmap);
            viewer.setBackgroundColor(android.graphics.Color.BLACK);
            viewer.setContentDescription(figure.modality+". Pinch to zoom and drag to move.");
            panel.addView(viewer,new LinearLayout.LayoutParams(-1,0,1));
            line(panel,"Pinch to zoom  ·  Drag to inspect",15,WHITE,false);
            window.setContentView(panel);
            ScreenshotPolicy.apply(this,window.getWindow());
            window.setOnDismissListener(d->{if(scanDialog==window)scanDialog=null;});
            window.show();
        };
        image.setOnClickListener(v->inspect.run());
        parent.addView(image,new LinearLayout.LayoutParams(-1,-2));
        action(parent,chart?"Enlarge chart":"Enlarge scan",PALE_BLUE,BLUE,inspect);
    }
    private void closeScan(){
        if(scanDialog!=null){scanDialog.dismiss();scanDialog=null;}
    }
    private void openWeb(String link){
        if(!allowed())return;
        Uri url=Uri.parse(link);
        if("https".equals(url.getScheme()))try{startActivity(new Intent(Intent.ACTION_VIEW,url));}
        catch(ActivityNotFoundException ignored){Toast.makeText(this,"Browser unavailable",Toast.LENGTH_SHORT).show();}
    }
    private void references(MrcpBank.Question q){
        String[] keys=q.refs.split(" "),labels=new String[keys.length];
        for(int i=0;i<keys.length;i++)labels[i]=bank.sources.optJSONArray(keys[i]).optString(0);
        new AlertDialog.Builder(this).setTitle(q.section+" · online reading").setItems(labels,(dlg,index)->{
            openWeb(bank.sources.optJSONArray(keys[index]).optString(1));
        }).show();
    }
}
