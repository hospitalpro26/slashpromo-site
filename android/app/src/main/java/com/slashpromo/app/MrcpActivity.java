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
    private MrcpReview bank;
    private Dialog scanDialog;
    private MrcpBank.Edition edition;
    static final String BANK="mrcp.bank";
    private LinearLayout body;
    private ScrollView scroll;
    private boolean working, offline, inCase;
    private MrcpReview.Session practice;
    private Runnable backAction;
    private int screen, pending=-1;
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
    public void onBackPressed(){if(!inCase){finish();return;}if(allowed())backAction.run();}
    private int d(int n){return dp(this,n);}
    private TextView line(LinearLayout parent,String value,int size,int colour,boolean strong){
        TextView view=text(this,value,size,colour,strong);
        view.setPadding(0,d(4),0,d(7)); parent.addView(view); return view;
    }
    private TextView action(LinearLayout parent,String name,int bg,int fg,Runnable tap){
        TextView v=text(this,name,16,fg,true); v.setMinHeight(d(49));
        v.setGravity(Gravity.CENTER_VERTICAL); v.setPadding(d(14),d(11),d(12),d(11));
        int view=screen;
        clickable(v,bg,12,bg==WHITE?BORDER:0,()->{
            if(view==screen&&!isFinishing()&&!isDestroyed()&&(account.isEmpty()||allowed()))tap.run();
        });
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=d(9);
        parent.addView(v,lp);return v;
    }
    private void topPage(){
        page(edition==null?"Slashview home":"MRCP Part 2",null);
    }
    private void page(String back,Runnable goBack){
        screen++;inCase=goBack!=null;backAction=goBack;body.removeAllViews();
        action(body,"‹   "+back,BACKGROUND,BLUE,this::onBackPressed);
        if(edition!=null)line(body,inCase?"MRCP PART 2    /    "+edition.title:"MRCP PART 2",13,TEAL,true);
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
        account="";token="";bank=null;prefs=null;file=null;practice=null;pending=-1;offline=false;working=false;
        topPage();
        line(body,"Registration required",25,NAVY,true);
        line(body,message,16,INK,false);
        action(body,"Register or sign in",NAVY,WHITE,()->startActivity(new Intent(this,AccountPreviewActivity.class)));
        action(body,"Check access again",WHITE,BLUE,this::check);
    }
    private void check(){
        if(working)return;
        token=client.session();
        if(token.isEmpty()){locked("Use your Slashview account to open the questions and download them for offline practice.");return;}
        working=true;topPage();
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
                    bank=local==null?null:new MrcpReview(prefs,local);offline=local!=null;file=storage;dashboard();
                    if(damaged)line(body,"Could not verify the saved copy. Download again to repair it.",15,RED,true);
                });
            }catch(SecurityException denied){ui(()->locked("Your account needs to be active. Please check your membership."));}
            catch(Exception unavailable){ui(()->locked("Connect once to verify registration or renew offline access."));}
        });
    }
    private void ui(Runnable task){runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())task.run();});}
    private void load(boolean save){
        if(working||!allowed())return;
        working=true;topPage();
        boolean refreshing=save&&offline;
        String label=refreshing?"Refreshing offline copy":save?"Downloading":"Opening online";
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
                    bank=new MrcpReview(prefs,loaded);offline=save;dashboard();
                    if(save) StudySharing.download(this, "mrcp-" + edition.id, true);
                    if(save)Toast.makeText(this,refreshing?"Offline copy refreshed":"100% · Available offline",Toast.LENGTH_SHORT).show();
                });
            }catch(SecurityException denied){
                ui(()->{if(session.equals(client.session()))ticket.revoke();locked("Sign in again to verify access.");});
            }catch(Exception problem){
                ui(()->{working=false;if(!allowed())return;dashboard();
                    if(save && session.equals(token) && who.equals(account)) StudySharing.download(this, "mrcp-" + edition.id, false);
                    line(body,refreshing?"Refresh failed. Your existing questions and progress are still available.":"Could not download a verified copy. Check the connection and retry. Progress is unchanged.",15,RED,true);});
            }
        });
    }
    private void chooseBank(){
        StudySharing.section(this, "mrcp");
        topPage();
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
        line(body,"Open a bank to practise online or download it separately. Your answers and Important marks stay with each bank.",15,MUTED,false);
    }
    private void dashboard(){
        StudySharing.section(this, "mrcp-" + edition.id);
        boolean revision=getIntent().hasExtra(QuizRevisionSource.INDEX);
        if(revision&&!account.equals(getIntent().getStringExtra(RevisionItem.ACCOUNT))){finish();return;}
        if(bank!=null){
            // Also reconcile answers made online in earlier app versions.
            QuizRevisionSource.indexMrcp(prefs,bank.questions,edition);
            if(revision){
                int id=getIntent().getIntExtra(QuizRevisionSource.INDEX,-1);
                if(id<0||id>=bank.questions.size()){finish();return;}
                practice=new MrcpReview.Session(QuizRevisionSource.MODE,MrcpReview.setOf(id),Collections.singletonList(id));
                visit(0);return;
            }
        }
        if(revision)page("My Revision",this::finish);else topPage();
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
            line(body,"Choose one answer, then check the reasoning for all five options. Mark cases Important or revisit mistakes.",16,INK,false);
        }else{
            choices(hero,0);
            action(body,offline?"Refresh offline copy":"Download for offline practice",MINT,TEAL,()->load(true));
            action(body,"Choose a 10-question set",WHITE,BLUE,this::sets);
            action(body,"Go to question number",WHITE,BLUE,this::jump);
            int unseen=bank.select(MrcpReview.NEW,0,"").size();
            if(unseen>0)action(body,"Mixed practice  ·  "+unseen+" unseen",TEAL,WHITE,()->start(MrcpReview.NEW,0,""));
            if(bank.imageCount>0)
                action(body,edition==MrcpBank.Edition.ENDO?"Graph practice  ·  "+bank.imageCount+" charts":"Image practice  ·  "+bank.imageCount+" scans",PALE_BLUE,BLUE,()->start(MrcpReview.IMAGES,0,""));
            Map<String,Integer> topics=new LinkedHashMap<>(),totals=new LinkedHashMap<>();
            for(int i=0;i<bank.questions.size();i++){
                String topic=bank.questions.get(i).topic;
                topics.put(topic,topics.getOrDefault(topic,0)+(bank.chosen(i)>=0?1:0));
                totals.put(topic,totals.getOrDefault(topic,0)+1);
            }
            line(body,"Practice by topic",20,NAVY,true);
            for(String topic:topics.keySet())
                action(body,topic+"   ·   "+topics.get(topic)+"/"+totals.get(topic),WHITE,INK,()->start(MrcpReview.TOPIC,0,topic));
            int view=screen;
            if(offline)action(body,"Remove offline copy",WHITE,RED,()->new AlertDialog.Builder(this)
                .setMessage("Remove the downloaded questions? Your answers and Important marks will stay.")
                .setNegativeButton("Cancel",null).setPositiveButton("Remove",(dialog,w)->{
                    if(view==screen&&allowed()){MrcpBank.remove(file);offline=false;bank=null;practice=null;dashboard();}
                }).show());
        }
        line(body,"Offline access is tied to this account and device. Reconnect every 30 days. Sign-out locks the bank.",14,MUTED,false);
        line(body,"Independent revision material. For study only. Check current local guidance before clinical use.",14,MUTED,false);
    }
    private void jump(){
        int view=screen;
        EditText field=new EditText(this);
        field.setHint("1–300");
        field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Go to question").setView(field)
                .setPositiveButton("Open",null).setNegativeButton("Cancel",null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(view!=screen||account.isEmpty()||!allowed()){dialog.dismiss();return;}
            int n=0;
            try{n=Integer.parseInt(field.getText().toString());}catch(NumberFormatException ignored){}
            if(n<1 || n>MrcpBank.COUNT){field.setError("Choose 1 to 300");return;}
            dialog.dismiss();practice=bank.begin(MrcpReview.ALL,0,"");visit(n-1);
        });
    }
    private String scope(int set){return set==0?"All sets":"Set "+set;}
    private void sets(){
        page("Bank overview",this::dashboard);
        line(body,"Choose a set",24,NAVY,true);
        for(int n=1;n<=MrcpReview.SETS;n++) {
            int set=n;
            int wrong=bank.select(MrcpReview.WRONG,set,"").size();
            int marked=bank.select(MrcpReview.IMPORTANT,set,"").size();
            int done=MrcpReview.PER_SET-bank.select(MrcpReview.NEW,set,"").size();
            action(body,scope(set)+"  ·  "+done+"/10 answered  ·  "+wrong+" wrong  ·  "+marked+" important",WHITE,INK,()->options(set));
        }
    }
    private void options(int set){
        if(set==0){dashboard();return;}
        page("All sets",this::sets);
        LinearLayout hero=card(body);
        line(hero,scope(set),24,NAVY,true);
        choices(hero,set);
        action(body,"Bank overview",WHITE,BLUE,this::dashboard);
    }
    private void choices(LinearLayout hero,int set){
        int count=set==0?MrcpBank.COUNT:MrcpReview.PER_SET;
        int unseen=bank.select(MrcpReview.NEW,set,"").size();
        List<Integer> wrong=bank.select(MrcpReview.WRONG,set,""),important=bank.select(MrcpReview.IMPORTANT,set,"");
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(count);bar.setProgress(count-unseen);hero.addView(bar);
        line(hero,(count-unseen)+" / "+count+" answered  ·  "+(count-unseen-wrong.size())+" correct  ·  "+wrong.size()+" wrong",15,INK,true);
        MrcpReview.Session saved=bank.restore();
        if(saved!=null&&(set==0||set==saved.set)){
            String title=saved.summary!=0?"View saved results":"Resume question "+(1+saved.id());
            if(MrcpReview.WRONG.equals(saved.mode))title+="  ·  Previous wrong";
            if(MrcpReview.IMPORTANT.equals(saved.mode))title+="  ·  Important";
            action(body,title+"  ·  "+(saved.position+1)+"/"+saved.queue.size(),NAVY,WHITE,()->{
                practice=saved;
                if(saved.summary!=0)results();else visit(saved.position);
            });
        }
        line(body,"Choose how to practise",19,NAVY,true);
        action(body,unseen==count?"Start all questions":"Continue all questions",TEAL,WHITE,()->start(MrcpReview.ALL,set,""));
        action(body,"Previous wrong questions  ·  "+wrong.size(),PALE_RED,RED,()->start(MrcpReview.WRONG,set,"")).setEnabled(!wrong.isEmpty());
        action(body,"Important questions  ·  "+important.size(),PALE_BLUE,BLUE,()->start(MrcpReview.IMPORTANT,set,"")).setEnabled(!important.isEmpty());
        if(!wrong.isEmpty())action(body,"View wrong questions",WHITE,RED,()->questionList(MrcpReview.WRONG,set));
        if(!important.isEmpty())action(body,"View Important questions",WHITE,BLUE,()->questionList(MrcpReview.IMPORTANT,set));
        if(unseen==0)action(body,"Practise all again",WHITE,BLUE,()->start(MrcpReview.REPLAY,set,""));
        line(body,"A correct retry clears a mistake. Important marks stay until you remove them. Your previous bookmarks are included.",14,MUTED,false);
    }
    private void start(String mode,int set,String topic){
        practice=bank.begin(mode,set,topic);
        if(practice==null){options(set);return;}
        visit(practice.position);
    }
    private void visit(int position){
        bank.visit(practice,position);pending=-1;
        showQuestion(practice.id(),bank.visible(practice,practice.id())>=0,false,null);
    }
    private void questionList(String mode,int set){
        boolean wrong=MrcpReview.WRONG.equals(mode);
        page("Practice choices",()->options(set));
        line(body,wrong?"Previous wrong questions":"Important questions",23,NAVY,true);
        List<Integer> ids=bank.select(mode,set,"");
        line(body,scope(set)+"  ·  "+ids.size()+" questions",15,TEAL,true);
        if(ids.isEmpty()){line(body,"No questions here yet.",16,MUTED,false);return;}
        action(body,"Practise these questions",TEAL,WHITE,()->start(mode,set,""));
        rows(ids,()->questionList(mode,set),wrong);
    }
    private void results(){
        int set=practice.summary>0?practice.summary:practice.set;
        page("Practice choices",()->options(set));
        List<Integer> ids=bank.results(practice),wrong=new ArrayList<>(),skipped=new ArrayList<>();
        for(int id:ids){
            int answer=bank.visible(practice,id);
            if(answer<0)skipped.add(id);
            else if(answer!=bank.questions.get(id).answer)wrong.add(id);
        }
        line(body,scope(set)+"  ·  Results",23,NAVY,true);
        LinearLayout summary=card(body);
        int done=ids.size()-skipped.size();
        line(summary,done+" of "+ids.size()+" answered",19,NAVY,true);
        line(summary,(done-wrong.size())+" correct  ·  "+wrong.size()+" wrong  ·  "+skipped.size()+" unanswered",16,TEAL,true);
        if(!skipped.isEmpty()){
            line(summary,"Unanswered questions are not counted as wrong.",14,MUTED,false);
            action(summary,"Continue unanswered questions",TEAL,WHITE,()->visit(practice.queue.indexOf(skipped.get(0))));
        }
        if(practice.summary>0)
            action(summary,"Continue to the next set",TEAL,WHITE,()->visit(practice.position+1));
        else if(practice.set>0&&practice.set<MrcpReview.SETS)
            action(summary,"Continue to Set "+(practice.set+1),TEAL,WHITE,()->options(practice.set+1));
        if(!wrong.isEmpty())action(body,"Retry these mistakes  ·  "+wrong.size(),PALE_RED,RED,()->{
            practice=bank.retryMistakes(practice);
            if(practice==null)options(set);else visit(0);
        });
        int important=bank.select(MrcpReview.IMPORTANT,set,"").size();
        if(important>0)action(body,"Practise Important questions  ·  "+important,PALE_BLUE,BLUE,()->start(MrcpReview.IMPORTANT,set,""));
        action(body,"Practice choices",WHITE,BLUE,()->options(set));
        line(body,"Wrong questions in this practice",20,NAVY,true);
        if(wrong.isEmpty())line(body,"No wrong answers in this practice.",16,TEAL,true);
        else rows(wrong,this::results,true);
    }
    private void rows(List<Integer> ids,Runnable back,boolean wrong){
        for(int id:ids) {
            MrcpBank.Question q=bank.questions.get(id);
            LinearLayout row=card(body);
            line(row,"Set "+MrcpReview.setOf(id)+"  ·  Question "+(id+1)+(bank.marked(id)?"  ·  ★ Important":""),14,TEAL,true);
            line(row,q.stem,16,INK,false);
            line(row,q.ask,16,NAVY,true);
            int a=bank.chosen(id);
            if(wrong&&a>=0){
                line(row,"Your answer: "+(char)('A'+a)+". "+q.labels[a],15,RED,true);
                line(row,"Correct answer: "+(char)('A'+q.answer)+". "+q.labels[q.answer],15,TEAL,true);
            }
            action(row,a<0?"View question":"Review question and explanation",PALE_BLUE,BLUE,()->{
                pending=-1;showQuestion(id,a>=0,false,back);
            });
        }
    }
    private void marker(LinearLayout parent,int id){
        int view=screen;
        TextView mark=action(parent,bank.marked(id)?"★  Important":"☆  Mark important",BACKGROUND,BLUE,()->{});
        mark.setOnClickListener(v->{
            if(view!=screen||isDestroyed()||isFinishing()||!allowed())return;
            bank.toggle(id);
            RevisionSchedule.mark(this,account,QuizRevisionSource.mrcp(edition,id),bank.marked(id));
            mark.setText(bank.marked(id)?"★  Important":"☆  Mark important");
        });
    }
    private void showQuestion(int i,boolean revealed,boolean focus,Runnable returnTo){
        if(!allowed())return;
        MrcpBank.Question q=bank.questions.get(i);
        boolean detail=returnTo!=null;
        boolean revision=!detail&&QuizRevisionSource.MODE.equals(practice.mode);
        if(revision)page("My Revision",this::finish);
        else if(detail)page("Back to review",returnTo);else page("Practice choices",()->options(practice.set));
        int view=screen;
        line(body,"Set "+MrcpReview.setOf(i)+"  ·  Question "+(i+1)+(detail?"":"  ·  "+(practice.position+1)+" of "+practice.queue.size()+" in this practice"),15,MUTED,true);
        marker(body,i);
        LinearLayout caseCard=card(body);
        line(caseCard,q.stem,17,INK,false);
        if(q.figure!=null)figure(caseCard,q.figure);
        line(caseCard,q.ask,17,NAVY,true);
        TextView[] options=new TextView[5];
        TextView submit=text(this,"Check answer",16,WHITE,true);
        int pick=revealed?bank.chosen(i):pending;
        for(int k=0;k<5;k++){
            int key=k;
            String name=(char)('A'+k)+"    "+q.labels[k];
            if(revealed){
                boolean correct=k==q.answer;
                TextView a=line(body,name+(correct?"   ✓":"")+(k==pick?"  ·  Your answer":""),16,
                        correct?TEAL:k==pick?RED:MUTED,correct||k==pick);
                a.setPadding(d(12),d(12),d(12),d(12));a.setBackgroundColor(correct?MINT:k==pick?PALE_RED:WHITE);
            }else if(detail){
                line(body,name,16,INK,false);
            }else{
                options[k]=action(body,name,WHITE,INK,()->{
                    pending=key;
                    for(int m=0;m<5;m++)highlight(options[m],m==key);
                    submit.setEnabled(true);submit.setAlpha(1);
                });
                highlight(options[k],k==pending);
            }
        }
        if(!revealed&&detail){
            line(body,"Start Important practice to answer this question.",15,MUTED,false);
        }else if(!revealed){
            submit.setGravity(Gravity.CENTER);submit.setMinHeight(d(50));
            clickable(submit,NAVY,12,0,()->{
                if(view!=screen||isFinishing()||isDestroyed()||!allowed()||pending<0)return;
                boolean previouslyWrong=bank.wrong(i);
                if(!bank.submit(practice,pending))return;
                SharedPreferences.Editor edit=prefs.edit();
                QuizRevisionSource.remember(edit,edition,i,pending,pending==q.answer);edit.apply();
                RevisionSchedule.record(this,account,QuizRevisionSource.mrcp(edition,i),pending==q.answer,previouslyWrong);
                StudySharing.answer(this, "mrcp-" + edition.id, pending == q.answer);
                showQuestion(i,true,true,null);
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
            if(!detail)action(body,"Try again",WHITE,BLUE,()->{bank.retry(practice);visit(practice.position);});
            if(focus)scroll.post(()->{if(view==screen)scroll.scrollTo(0,Math.max(0,result.getTop()-d(32)));});
        }
        if(revision){action(body,"Back to My Revision",TEAL,WHITE,this::finish);return;}
        if(detail){action(body,"Back to review",WHITE,BLUE,returnTo);return;}
        if(practice.position+1==practice.queue.size())
            action(body,"Finish set",TEAL,WHITE,()->{bank.finish(practice,false);results();});
        else {
            if(practice.boundary())action(body,"Set results",TEAL,WHITE,()->{bank.finish(practice,true);results();});
            else action(body,"Next question  ›",TEAL,WHITE,()->visit(practice.position+1));
            action(body,"Review this practice",WHITE,BLUE,()->{bank.finish(practice,false);results();});
        }
        if(practice.position>0)action(body,"‹  Previous question",WHITE,BLUE,()->visit(practice.position-1));
        action(body,"Practice choices",WHITE,BLUE,()->options(practice.set));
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
        int view=screen;
        String[] keys=q.refs.split(" "),labels=new String[keys.length];
        for(int i=0;i<keys.length;i++)labels[i]=bank.sources.optJSONArray(keys[i]).optString(0);
        new AlertDialog.Builder(this).setTitle(q.section+" · online reading").setItems(labels,(dlg,index)->{
            if(view==screen&&allowed())openWeb(bank.sources.optJSONArray(keys[index]).optString(1));
        }).show();
    }
}
