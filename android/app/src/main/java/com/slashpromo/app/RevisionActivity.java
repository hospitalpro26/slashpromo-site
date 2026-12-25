package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;
import static com.slashpromo.app.RevisionIndex.*;

/** Local, permission-filtered overview. The normal reader owns each practice attempt. */
public final class RevisionActivity extends Activity {
    private static final int PAGE=18, READER=763;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private LinearLayout body;
    private ScrollView scroll;
    private ExamAccessMonitor monitor;
    private boolean foreground,loading;
    private int generation,mode,offset;
    private String subject,topic,lastOpened;
    private Access access;
    private RevisionIndex index;
    private List<String> pending=Collections.emptyList();
    private List<String> session;
    private int cursor;
    private boolean firstSnapshot = true;

    // Only select a view. The existing account and policy checks still supply every row.
    static int studyMode(String requested, boolean hasAccess) {
        if (!hasAccess) return 0;
        if ("today".equals(requested)) return TODAY;
        if ("weak".equals(requested)) return WEAK;
        return 0;
    }

    static final class Access {
        final String account,token;
        final ExamPolicy policy;
        final boolean mrcp;
        Access(String account,String token,ExamPolicy policy,boolean mrcp){
            this.account=account;this.token=token;this.policy=policy;this.mrcp=mrcp;
        }
        static Access read(Context context){
            AccountClient client=new AccountClient(context);
            String token=client.session(),member="",exam="";
            ExamPolicy policy=null;
            if(!token.isEmpty()){
                try{
                    JSONObject ticket=new OxfordClinicalOffline(context,client,BookEdition.EXAM).approval(token);
                    policy=new ExamPolicy(ticket.getJSONObject("policy"));
                    exam=ticket.getString("account");
                }catch(Exception locked){policy=null;exam="";}
                try{member=OxfordClinicalOffline.mrcp(context,client).current(token);}
                catch(Exception locked){member="";}
            }
            String id=exam.isEmpty()?member:exam;
            return new Access(id,token,policy,!member.isEmpty()&&member.equals(id));
        }
        boolean same(Access b){
            return b!=null && account.equals(b.account) && token.equals(b.token) && mrcp==b.mrcp &&
                (policy==null?b.policy==null:b.policy!=null&&policy.revision==b.policy.revision);
        }
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        AppLock.get(this);
        ScreenshotPolicy.apply(this,getWindow());
        scroll=new ScrollView(this);
        scroll.setBackgroundColor(BACKGROUND);scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        body=column(this);
        body.setPadding(d(16),d(10),d(16),d(36));
        scroll.addView(body);setContentView(scroll);
        monitor=new ExamAccessMonitor(this,this::changed,this::changed);
    }

    @Override public void onResume(){
        super.onResume();
        foreground=true;
        if(AppLock.get(this).open())load(false);
        main.postDelayed(clock,5000);
    }
    @Override public void onPause(){
        foreground=false;generation++;monitor.stop();main.removeCallbacks(clock);
        body.removeAllViews();index=null;loading=false;
        super.onPause();
    }
    @Override public void onDestroy(){
        io.shutdownNow();super.onDestroy();
    }
    private final Runnable clock=new Runnable(){
        @Override public void run(){
            if(!foreground||isFinishing())return;
            if(!AppLock.get(RevisionActivity.this).open()){body.removeAllViews();index=null;}
            else if(!loading && (index==null || index.today!=RevisionSchedule.today()
                    || !access.same(Access.read(RevisionActivity.this))))load(false);
            main.postDelayed(this,5000);
        }
    };
    private void resetView(){
        session=null;subject=null;topic=null;lastOpened=null;cursor=0;offset=0;mode=0;
    }
    private void changed(){
        if(foreground&&!isFinishing()){resetView();load(false);}
    }
    private boolean current(){
        if(!foreground||isFinishing()||isDestroyed()||!AppLock.get(this).open())return false;
        if(access==null||!access.same(Access.read(this))){changed();return false;}
        return true;
    }
    private void load(boolean reconcile){
        if(!foreground || isFinishing())return;
        Access grant=Access.read(this);
        if(!grant.same(access))resetView();
        access=grant;index=null;loading=true;
        int request=++generation;
        if(grant.policy!=null)monitor.start();else monitor.stop();
        top("My Revision");
        text(body,reconcile?"Checking earlier results online…":"Reading your progress…",16,MUTED,false);
        io.execute(()->{
            List<RevisionItem> items=new ArrayList<>();
            boolean partial=false;
            List<String> missing=Collections.emptyList();
            if(!grant.account.isEmpty()){
                try{
                    if(grant.mrcp && reconcile)QuizRevisionSource.reconcile(this,grant.account);
                    if(Thread.currentThread().isInterrupted())return;
                    QuizRevisionSource.collect(this,grant.account,grant.policy,grant.mrcp,items);
                    if(grant.mrcp)missing=QuizRevisionSource.pending(this,grant.account);
                }catch(Exception unavailable){partial=true;}
                try{ClinicalRevisionSource.collect(this,grant.account,grant.policy,items);}
                catch(Exception unavailable){partial=true;}
            }
            final RevisionIndex result=new RevisionIndex(items,grant.account.isEmpty()?Collections.emptyMap():
                    RevisionSchedule.history(this,grant.account),RevisionSchedule.today(),grant.policy,grant.mrcp);
            final boolean incomplete=partial;
            final List<String> unresolved=missing;
            main.post(()->{
                if(!foreground||request!=generation||isDestroyed()||isFinishing())return;
                loading=false;
                if(!current())return;
                pending=unresolved;index=result;
                if (firstSnapshot) {
                    firstSnapshot=false;
                    Intent requestIntent=getIntent();
                    mode=studyMode(requestIntent==null?null:requestIntent.getStringExtra("study.mode"),
                            !grant.account.isEmpty());
                }
                if(session!=null){
                    // A revoked, removed or no-longer-available entry must never be shown from the old snapshot.
                    String at=cursor<session.size()?session.get(cursor):null;
                    session.removeIf(id->!index.rows.containsKey(id));
                    if(session.isEmpty())session=null;
                    else cursor=session.contains(at)?session.indexOf(at):Math.min(cursor,session.size()-1);
                }
                render();
                if(incomplete)text(body,"Some progress could not be read. Reopen the affected collection and try again.",14,RED,false);
            });
        });
    }

    private int d(int n){return dp(this,n);}
    private void top(String title){
        body.removeAllViews();scroll.scrollTo(0,0);
        TextView back=text(body,"‹  "+(mode==0?"Slashview home":"My Revision"),15,BLUE,true);
        back.setGravity(Gravity.CENTER_VERTICAL);back.setMinHeight(d(48));
        back.setOnClickListener(v->onBackPressed());
        text(body,title,26,NAVY,true);gap(body,12);
    }
    private void link(LinearLayout parent,String title,String detail,String value,int colour,Runnable tap){
        LinearLayout line=row(this);line.setPadding(d(14),d(13),d(12),d(13));
        LinearLayout copy=column(this);
        line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        TextView name=text(copy,title,16,INK,true);
        name.setMaxLines(3);name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(!detail.isEmpty()){gap(copy,3);text(copy,detail,13,MUTED,false);}
        if(!value.isEmpty()){
            TextView count=badge(this,value,colour,colour==RED?PALE_RED:colour==AMBER?PALE_AMBER:colour==TEAL?MINT:PALE_BLUE);
            line.addView(count);
        }
        TextView arrow=text(this,"  ›",21,colour,true);line.addView(arrow);
        clickable(line,WHITE,15,BORDER,()->{if(current()&&index!=null)tap.run();});
        parent.addView(line,-1,-2);gap(parent,8);
    }
    private String name(int id){
        switch(id){
            case TODAY:return "Today’s revision";
            case WRONG:return "Previous mistakes";
            case CLINICAL:return "Needs revision";
            case FINAL:return "Final exam revision";
            case SUBJECT:return "Subject progress";
            case WEAK:return "Weakest topics";
            default:return "Important";
        }
    }
    private void tile(int id,String subtitle,int color){
        int n=id==SUBJECT?index.subjects.size():id==WEAK?index.weak.size():index.list(id,null,null).size();
        link(body,name(id),subtitle,String.valueOf(n),color,()->{resetView();mode=id;render();});
    }
    private void home(){
        top("My Revision");
        if(access.account.isEmpty()){
            LinearLayout prompt=card(body);
            text(prompt,"Your private study lists",18,NAVY,true);gap(prompt,5);
            text(prompt,"Open an approved section to use its saved progress on this device.",15,MUTED,false);
            if(access.token.isEmpty())button(prompt,"Register or sign in",true,()->startActivity(new Intent(this,AccountPreviewActivity.class)));
            else{
                button(prompt,"Exam Preparation",true,()->ExamAccess.open(this));
                button(prompt,"MRCP Part 2",false,()->startActivity(new Intent(this,MrcpActivity.class)));
            }
            return;
        }
        int due=index.list(TODAY,null,null).size();
        LinearLayout hero=card(body);hero.setBackground(background(this,NAVY,18,0));
        text(hero,"TODAY’S REVISION",12,0xffa7e8dd,true);gap(hero,5);
        text(hero,due==0?"Nothing due today":due+(due==1?" item due":" items due"),24,WHITE,true);
        gap(hero,5);
        String summary=index.total.graded>0?index.total.accuracy():"Your saved questions and clinical ratings";
        text(hero,summary,14,0xffdae6f2,false);
        if(due>0)button(hero,"Review today’s list",true,()->{if(current()){mode=TODAY;render();}});
        else if(index.nextDay<Integer.MAX_VALUE)text(hero,"Next review in "+days(index.nextDay-index.today),14,WHITE,false);
        if(index.rows.isEmpty()){
            text(body,"Mark a question Important, answer an MCQ or rate a clinical prompt to get started.",15,MUTED,false);
            gap(body,12);
        }
        tile(IMPORTANT,"Questions and prompts you marked",AMBER);
        tile(WRONG,"Retry incorrect answers and challenges",RED);
        tile(CLINICAL,"Clinical prompts to revisit",TEAL);
        tile(FINAL,"Important items and unresolved mistakes, once each",BLUE);
        gap(body,8);label(body,"YOUR PROGRESS");gap(body,8);
        tile(SUBJECT,"Latest grades and clinical ratings",TEAL);
        tile(WEAK,"Topics ranked by repeated misses",RED);
        if(!pending.isEmpty()){
            LinearLayout notice=card(body);
            text(notice,"Earlier online results",16,NAVY,true);
            text(notice,"Connect to check your old answers in "+android.text.TextUtils.join(", ",pending)+
                    ". This temporarily loads the questions without saving another download.",14,MUTED,false);
            button(notice,"Include earlier results",true,()->{if(current())load(true);});
        }
        if(access.policy==null)button(body,"Open Exam Preparation",false,()->ExamAccess.open(this));
        if(!access.mrcp)button(body,"Open MRCP Part 2",false,()->startActivity(new Intent(this,MrcpActivity.class)));
        gap(body,8);
        text(body,"Based on available collections on this device. Reopen removed packs to include their history. "+
                "Mistakes are due immediately. Successful reviews return after 1, 3, 7, 14 and 30 days.",13,MUTED,false);
    }
    private static String days(int n){return n+(n==1?" day":" days");}
    private void groups(){
        top(name(mode));
        List<Stats> groups=mode==WEAK?index.weak:new ArrayList<>(index.subjects.values());
        if(mode==SUBJECT)groups.sort((a,b)->a.subject.compareToIgnoreCase(b.subject));
        text(body,mode==WEAK?"Repeat mistakes come first. Older history contributes only the last known mistake.":
                "Accuracy uses the latest graded answer to each attempted question. Self-assessment is shown separately.",14,MUTED,false);
        gap(body,12);
        if(groups.isEmpty())text(body,mode==WEAK?"No recorded mistakes yet.":"No study history yet.",16,TEAL,true);
        page(groups.size(),i->{
            Stats s=groups.get(i);
            String detail=mode==WEAK?s.subject+" · "+s.misses+(s.misses==1?" miss":" misses")+" · "+s.unresolved+" still to review":
                    s.accuracy()+" · "+s.important+" important";
            if(s.recalled+s.revise>0)detail+="\n"+s.recalled+" recalled · "+s.revise+" need revision";
            link(body,s.topic==null?s.subject:s.topic,detail,
                    mode==WEAK?s.repeat+(s.repeat==1?" repeat":" repeats"):s.graded==0?"":s.percent()+"%",mode==WEAK?RED:TEAL,()->{
                        subject=s.subject;topic=s.topic;offset=0;lastOpened=null;render();
                    });
        });
    }
    private void page(int size,java.util.function.IntConsumer renderRow){
        offset=Math.min(offset,Math.max(0,(size-1)/PAGE*PAGE));
        for(int i=offset;i<Math.min(size,offset+PAGE);i++)renderRow.accept(i);
        if(size<=PAGE)return;
        text(body,(offset+1)+"–"+Math.min(size,offset+PAGE)+" of "+size,14,MUTED,false);
        if(offset>0)button(body,"Previous page",false,()->{offset-=PAGE;render();});
        if(offset+PAGE<size)button(body,"Next page",false,()->{offset+=PAGE;render();});
    }
    private void subjectFilter(){
        List<String> names=new ArrayList<>();
        for(Row r:index.list(mode,null,null))
            if(!names.contains(r.item.subject))names.add(r.item.subject);
        if(names.size()<2 && subject==null)return;
        Collections.sort(names,String.CASE_INSENSITIVE_ORDER);
        names.add(0,"All subjects");
        Spinner picker=new Spinner(this);
        picker.setContentDescription("Filter by subject");
        picker.setMinimumHeight(d(48));
        picker.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,names));
        picker.setSelection(subject==null?0:Math.max(0,names.indexOf(subject)),false);
        picker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onNothingSelected(AdapterView<?> parent){}
            public void onItemSelected(AdapterView<?> parent,View view,int at,long id){
                String next=at==0?null:names.get(at);
                if(!picker.isAttachedToWindow()||Objects.equals(next,subject)||index==null||!current())return;
                subject=next;offset=0;render();
            }
        });
        body.addView(picker,-1,-2);gap(body,6);
    }
    private void render(){
        if(index==null||!foreground)return;
        if(mode==0){home();return;}
        if((mode==SUBJECT||mode==WEAK)&&subject==null){groups();return;}
        if(session!=null){sessionView();return;}
        top(topic!=null?topic:mode==SUBJECT&&subject!=null?subject:name(mode));
        if(mode!=SUBJECT&&mode!=WEAK)subjectFilter();
        List<Row> list=index.list(mode,subject,topic);
        if(list.isEmpty()){
            text(body,mode==IMPORTANT?"Mark a question or clinical prompt Important to find it here.":
                    mode==CLINICAL?"Mark a prompt Needs revision after checking the answer.":"There are no items in this list.",15,MUTED,false);
            return;
        }
        text(body,list.size()+(list.size()==1?" item":" items")+" · Tap any item to open it in its reader.",14,MUTED,false);
        button(body,"Start revision",true,()->start(0));gap(body,10);
        String saved=getPreferences(0).getString(access.account+"."+mode,"");
        for(int i=0;i<list.size();i++)if(i>0&&list.get(i).item.id.equals(saved)){
            final int at=i;
            button(body,"Resume at item "+(i+1),false,()->start(at));gap(body,10);break;
        }
        page(list.size(),i->{
            Row r=list.get(i);
            link(body,r.item.title,description(r),r.item.important?"★":"",r.item.important?AMBER:BLUE,()->start(i));
        });
    }
    private String description(Row r){
        RevisionItem q=r.item;
        String status=q.state==RevisionItem.REVISE?"Needs revision":q.state==RevisionItem.WRONG?"Incorrect":
                q.state==RevisionItem.CORRECT?"Correct":q.state==RevisionItem.RECALLED?"Recalled correctly":"Unanswered";
        return q.subject+(q.topic.equals(q.subject)?"":" · "+q.topic)+"\n"+status+(q.important?" · Important":"");
    }
    private void start(int at){
        if(index==null||!current())return;
        session=new ArrayList<>();
        for(Row r:index.list(mode,subject,topic))session.add(r.item.id);
        if(at>=session.size()){session=null;render();return;}
        cursor=at;open();
    }
    private void open(){
        if(!current() || index==null||session==null)return;
        RevisionItem item=index.rows.get(session.get(cursor)).item;
        if(!item.allowed(access.policy,access.mrcp)){changed();return;}
        try{
            Intent intent=item.target.open(this);
            intent.putExtra(RevisionItem.ACCOUNT,access.account);
            getPreferences(0).edit().putString(access.account+"."+mode,item.id).apply();
            lastOpened=item.id;
            startActivityForResult(intent,READER);
        }catch(Exception unavailable){
            Toast.makeText(this,"Reopen this collection to check availability.",Toast.LENGTH_SHORT).show();
            sessionView();
        }
    }
    private void sessionView(){
        top(name(mode));
        Row r=index.rows.get(session.get(cursor));
        LinearLayout panel=card(body);
        text(panel,"Item "+(cursor+1)+" of "+session.size(),14,TEAL,true);gap(panel,10);
        text(panel,r.item.title,19,INK,true);gap(panel,8);
        text(panel,description(r),15,MUTED,false);
        if(r.due>index.today && r.due<Integer.MAX_VALUE)
            text(panel,"Due again in "+days(r.due-index.today),14,TEAL,false);
        button(panel,r.item.id.equals(lastOpened)?"Reopen item":"Open item",false,this::open);
        if(cursor+1<session.size())button(body,"Next item",true,()->{cursor++;open();});
        else button(body,"Finish revision",true,()->{resetView();render();});
        if(cursor>0)button(body,"Previous item",false,()->{cursor--;open();});
        button(body,"Return to list",false,()->{offset=cursor/PAGE*PAGE;session=null;render();});
    }
    @Override public void onBackPressed(){
        if(index==null||mode==0){finish();return;}
        if(session!=null){session=null;offset=cursor/PAGE*PAGE;}
        else if(subject!=null){subject=topic=null;offset=0;}
        else resetView();
        render();
    }
}
