package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.*;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.*;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.*;

public final class CmdtActivity extends BookApprovalActivity {
    private static final int PICK=316, PAGE_SIZE=35;
    private final ArrayList<Bundle> history=new ArrayList<>();
    private Bundle state=route("home",0);
    private String owner="", picker="";
    private boolean pendingLink;
    private Uri pending;
    private SQLiteDatabase db;
    private CmdtMcqBank mcqs;
    private CmdtMcqBank.Subject loadedSubject;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;
    private volatile int queryVersion;
    private static Bundle route(String screen,int id){
        Bundle b=new Bundle();b.putString("view",screen);b.putInt("id",id);return b;
    }
    @Override BookEdition book(){return BookEdition.CMDT;}
    @Override boolean showOfflineNotice(){return "home".equals(state.getString("view"));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        pendingLink=saved==null?getIntent().hasExtra("treatmentPage"):saved.getBoolean("pendingLink");
        if(saved!=null){
            owner=saved.getString("owner","");picker=saved.getString("picker","");
            pending=saved.getParcelable("pending");Bundle restored=saved.getBundle("route");
            if(restored!=null)state=restored;
            ArrayList<Bundle> stack=saved.getParcelableArrayList("history");
            if(stack!=null)history.addAll(stack);
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("owner",owner);b.putString("picker",picker);
        b.putBoolean("pendingLink",pendingLink);
        b.putParcelable("pending",pending);b.putBundle("route",state);b.putParcelableArrayList("history",history);
    }
    @Override void screen(String title){
        queryVersion++;if(pendingSearch!=null)handler.removeCallbacks(pendingSearch);
        super.screen(title);
    }
    private void closeDb(){if(db!=null){db.close();db=null;}}
    @Override void clearBook(){
        closeDb();mcqs=null;loadedSubject=null;owner=picker="";pending=null;history.clear();state=route("home",0);
        pendingLink=false;
    }
    @Override protected void onStop(){queryVersion++;if(pendingSearch!=null)handler.removeCallbacks(pendingSearch);super.onStop();}
    @Override protected void onDestroy(){closeDb();super.onDestroy();}
    private File directory(){return CmdtBook.directory(this,approvedAccount);}
    // Recheck every entry, including saved navigation, rendering callbacks and full-screen zoom.
    boolean originalAllowed(){
        return !approvedSession.isEmpty() && approvedSession.equals(client.session())
                && ExamPolicy.originalPdf(this,approvedAccount)
                && (!state.containsKey("treatmentSystem") || ExamPolicy.treatment(this,state.getString("treatmentSystem")));
    }
    @Override void transferReady(StudyTransfer.Kind kind){
        if(kind==StudyTransfer.Kind.CMDT && (pendingLink||state.containsKey("treatmentSystem")))
            approved(approvedAccount,approvedSession);
    }
    @Override void approved(String account,String token){
        if (!requireExamAccess()) return;
        if(!account.equals(owner)){
            if(!owner.isEmpty())pendingLink=false;
            closeDb();mcqs=null;loadedSubject=null;history.clear();state=route("home",0);owner=account;
        }
        if(pendingLink){
            pendingLink=false;
            int page=getIntent().getIntExtra("treatmentPage",0);
            String system=getIntent().getStringExtra("treatmentSystem");
            if(page>=1 && page<=CmdtBook.PAGES && ("neurology".equals(system)||"cardiology".equals(system)||"gastroenterology".equals(system))){
                state=route("page",page);
                state.putString("treatmentSystem",system);
            }
        }
        if(!picker.equals(account)){pending=null;picker="";}
        if(pending!=null && originalAllowed()){importBook(pending);return;}
        pending=null;
        if(directory().isDirectory()&&db==null){
            try{db=CmdtBook.open(directory());}catch(Exception bad){screen("CMDT 2026");message("The private study database could not be opened.");return;}
        }
        render();
    }
    private void downloadEdition(){
        if(!originalAllowed()){render();return;}
        startTransfer(StudyTransfer.Kind.CMDT);
    }
    private void choose(){
        if (!requireExamAccess()) return;
        if(!originalAllowed()){render();return;}
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){refresh();return;}
        picker=approvedAccount;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");startActivityForResult(intent,PICK);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=PICK)return;
        pending=result==RESULT_OK&&data!=null?data.getData():null;
        if(pending==null){picker="";return;}
        if(foreground)refresh();
    }
    private void importBook(Uri src){
        if (!requireExamAccess() || !originalAllowed()) return;
        screen("Import CMDT 2026");message("Verifying the book and offline search index…");
        int version=generation;File dest=directory();
        worker.execute(()->{
            try{
                File stage=CmdtBook.extract(this,src,dest);
                runOnUiThread(()->{
                    if(!canRead(version)||!originalAllowed()){CmdtBook.discard(stage);return;}
                    pending=null;picker="";
                    try{
                        CmdtBook.install(stage,dest);db=CmdtBook.open(dest);render();
                    }catch(Exception e){CmdtBook.discard(stage);importError(e);}
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(version)){pending=null;picker="";importError(e);}});}
        });
    }
    private void importError(Exception e){
        message(e.getMessage()==null?"The study file could not be opened.":e.getMessage());
        OwnerUi.button(body,"Choose study file",true,this::choose);
    }
    private void go(Bundle next){
        if (!requireExamAccess()) return;
        if(history.size()==24)history.remove(0);
        history.add(new Bundle(state));state=next;render();
    }
    @Override public void onBackPressed(){
        if (!ExamAccess.approved(this)) { super.onBackPressed(); return; }
        if(approvedSession.isEmpty()||history.isEmpty()){super.onBackPressed();return;}
        state=history.remove(history.size()-1);render();
    }
    private void heading(String title,String back){
        screen(title);ShortCaseLibraryUi.toolbar(this,back,"",0,null);ShortCaseLibraryUi.title(body,title,25);
        OwnerUi.gap(body,8);
    }
    private ArrayList<String[]> rows(String sql,String... args){return CmdtBook.rows(db,sql,args);}
    private String val(String sql,String... args){
        ArrayList<String[]> result=rows(sql,args);return result.isEmpty()?"":result.get(0)[0];
    }
    private static int num(String value){return Integer.parseInt(value);}
    private String id(){return String.valueOf(state.getInt("id"));}
    private void link(LinearLayout list,String title,String sub,Runnable onClick){
        ShortCaseLibraryUi.row(list,title,sub,0,0,"",onClick);
    }
    private void render(){
        if (!requireExamAccess()) return;
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){refresh();return;}
        String view=state.getString("view","home");
        if("mcqs".equals(view)||"mcq".equals(view)){
            if(loadedSubject!=subject()||mcqs==null){
                mcqs=CmdtMcqBank.load(this,approvedAccount,subject());
                loadedSubject=subject();
            }
            if(mcqs==null||"mcqs".equals(view))quizMenu();else quizQuestion();
            return;
        }
        boolean original=originalAllowed();
        if("page".equals(view)&&!original){
            state=route("home",0);
            history.clear();
            heading("Original CMDT PDF","Back");
            OwnerUi.text(body,"This page requires owner permission. Check access to the original PDF and the linked system.",16,OwnerUi.MUTED,false);
            OwnerUi.button(body,"Back to CMDT",true,this::render);
            return;
        }
        if(db==null){
            heading("CMDT 2026","Exam");
            LinearLayout card=OwnerUi.card(body);
            OwnerUi.text(card,"Current Medical Diagnosis & Treatment",21,OwnerUi.INK,true);
            OwnerUi.text(card,"65th edition · 48 chapters, five electronic supplements and the printed index.",15,OwnerUi.MUTED,false);
            if(original){
                OwnerUi.text(card,state.containsKey("treatmentSystem")
                        ?"Download the edition to open treatment on PDF page "+state.getInt("id")+"."
                        :"Download the full edition to read the original pages and search all topics offline.",16,OwnerUi.INK,false);
                OwnerUi.button(card,"Download CMDT 2026 · 118 MB",true,this::downloadEdition);
                OwnerUi.button(card,"Import CMDT study file",false,this::choose);
            }else OwnerUi.text(card,"The full edition contains the original PDF and requires separate owner permission. You can still practise MCQs.",16,OwnerUi.MUTED,false);
            quizEntry(card);
            return;
        }
        switch(state.getString("view","home")){
            case "system":system();break;case "chapter":chapter();break;case "topic":topic();break;
            case "search":search();break;case "index":index();break;case "page":page();break;default:home();
        }
    }
    private String key(String field){return "cmdt."+approvedAccount+"."+field;}
    private void home(){
        heading("CMDT 2026","Exam");
        OwnerUi.text(body,"Current Medical Diagnosis & Treatment · 65th edition",16,OwnerUi.MUTED,false);
        int last=getPreferences(0).getInt(key("lastTopic"),0);
        if(last>0){
            String title=val("SELECT title FROM topics WHERE id=?",String.valueOf(last));
            if(!title.isEmpty())ShortCaseLibraryUi.resume(body,title,()->{
                Bundle b=route("topic",last);b.putInt("section",getPreferences(0).getInt(key("lastSection"),0));go(b);
            });
        }
        ShortCaseLibraryUi.searchAction(body,originalAllowed()?"Search all CMDT topics and pages":"Search all CMDT topics",()->openSearch(-1,-1));
        OwnerUi.button(body,"A–Z topic index",false,()->go(route("index",0)));
        OwnerUi.button(body,"Printed alphabetical index",false,()->go(route("chapter",54)));
        quizEntry(body);
        ShortCaseLibraryUi.title(body,"Browse by system",21);
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(String[] r:rows("SELECT s.id,s.title,count(c.id) FROM systems s JOIN chapters c ON c.system=s.id GROUP BY s.id ORDER BY s.id")){
            link(list,r[1],r[2]+" collections",()->go(route("system",num(r[0]))));
        }
    }
    private void system(){
        heading(val("SELECT title FROM systems WHERE id=?",id()),"CMDT");
        int system=state.getInt("id");
        for(CmdtMcqBank.Subject bank:CmdtMcqBank.Subject.values())if(bank.system==system)quizEntry(body,bank);
        ShortCaseLibraryUi.searchAction(body,"Search this system",()->openSearch(system,-1));
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(String[] r:rows("SELECT c.id,c.title,count(t.id),p.label FROM chapters c JOIN topics t ON t.chapter=c.id JOIN pages p ON p.id=c.first WHERE c.system=? GROUP BY c.id ORDER BY c.id",id())){
            link(list,r[1],r[2]+" topics · p. "+r[3],()->go(route("chapter",num(r[0]))));
        }
    }
    private void quizEntry(LinearLayout parent){
        for(CmdtMcqBank.Subject bank:CmdtMcqBank.Subject.values())quizEntry(parent,bank);
    }
    private void quizEntry(LinearLayout parent,CmdtMcqBank.Subject bank){
        OwnerUi.button(parent,bank.label+" MCQs · 300",false,()->{
            Bundle next=route("mcqs",0);next.putString("bank",bank.slug);go(next);
        });
    }
    private CmdtMcqBank.Subject subject(){
        return CmdtMcqBank.Subject.fromRoute(state.getString("bank"));
    }
    private Bundle quizRoute(String screen,int id){
        Bundle next=route(screen,id);next.putString("bank",subject().slug);return next;
    }
    private String quizKey(String suffix){return key("mcq."+subject().prefs+".v1."+suffix);}
    private int picked(int id){return getPreferences(0).getInt(quizKey("answer."+id),-1);}
    private void quizMenu(){
        heading(subject().label+" MCQs","CMDT");
        if(mcqs==null){
            OwnerUi.text(body,"300 treatment questions in 12 sets. Download once to practise offline.",16,OwnerUi.INK,false);
            OwnerUi.button(body,"Download 300 MCQs",true,()->startTransfer(
                    StudyTransfer.Kind.forBank(subject())));
            return;
        }
        int last=getPreferences(0).getInt(quizKey("last"),-1);
        if(last>=0 && last<300)OwnerUi.button(body,"Resume · Question "+(last+1),true,()->go(quizRoute("mcq",last)));
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(int set=0;set<12;set++){
            int done=0,correct=0,first=-1;
            for(int j=0;j<25;j++){
                int at=set*25+j, choice=picked(at);
                if(choice<0){if(first<0)first=at;}
                else {done++;if(choice==mcqs.question(at).optInt("answer"))correct++;}
            }
            int start=first<0?set*25:first;
            link(list,mcqs.set(set).optString("title"),done+" of 25 answered · "+correct+" correct",()->go(quizRoute("mcq",start)));
        }
    }
    private void quizQuestion(){
        int at=state.getInt("id");
        if(at<0||at>=300){state=quizRoute("mcqs",0);render();return;}
        int group=at/25, choice=picked(at);
        org.json.JSONObject set=mcqs.set(group), q=mcqs.question(at);
        getPreferences(0).edit().putInt(quizKey("last"),at).apply();
        heading(set.optString("title"),"MCQ sets");
        OwnerUi.text(body,"Question "+(at%25+1)+" of 25 · Bank "+(at+1)+" of 300",14,OwnerUi.TEAL,true);
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,q.optString("stem"),19,0xff982b39,true);
        org.json.JSONArray options=q.optJSONArray("options");
        for(int n=0;n<4;n++){
            final int selected=n;
            String label=(char)('A'+n)+". "+options.optString(n);
            if(choice<0)OwnerUi.button(card,label,false,()->{
                if(!requireExamAccess())return;
                if(!approvedSession.equals(client.session())){refresh();return;}
                StudySharing.answer(this, "cmdt", selected == q.optInt("answer"));
                getPreferences(0).edit().putInt(quizKey("answer."+at),selected).apply();render();
            });
            else OwnerUi.text(card,(n==choice?"Your choice · ":"")+label,16,n==q.optInt("answer")?OwnerUi.TEAL:OwnerUi.INK,n==q.optInt("answer")||n==choice);
        }
        if(choice>=0){
            int correct=q.optInt("answer");
            OwnerUi.gap(card,10);
            OwnerUi.text(card,(choice==correct?"Correct · ":"Correct answer · ")+(char)('A'+correct)+". "+options.optString(correct),17,0xff174f8f,true);
            OwnerUi.text(card,q.optString("why"),16,0xff174f8f,false);
            int page=q.optInt("page");
            OwnerUi.text(card,"Related reading · CMDT 2026, p. "+page,14,OwnerUi.MUTED,false);
            if(db!=null&&originalAllowed())OwnerUi.button(card,"Read CMDT p. "+page,false,()->{
                if(!requireExamAccess()||!originalAllowed())return;
                String number=val("SELECT id FROM pages WHERE label=? LIMIT 1",String.valueOf(page));
                if(!number.isEmpty())openPage(num(number));
            });
            org.json.JSONArray source=set.optJSONObject("sources").optJSONArray(q.optString("source"));
            if(source!=null)OwnerUi.button(card,source.optString(0),false,()->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(source.optString(1))));}
                catch(android.content.ActivityNotFoundException unavailable){message("No browser is available to open this reference.");}
            });
        }
        if(at%25<24)OwnerUi.button(body,"Next question",true,()->{state=quizRoute("mcq",at+1);render();});
        else {
            OwnerUi.button(body,"Back to MCQ sets",true,this::onBackPressed);
            OwnerUi.button(body,"Practise this set again",false,()->showDialog(new AlertDialog.Builder(this)
                    .setTitle("Restart this set?").setMessage("This clears your answers to these 25 questions.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Restart",(d,w)->{
                        android.content.SharedPreferences.Editor edit=getPreferences(0).edit();
                        for(int n=group*25;n<group*25+25;n++)edit.remove(quizKey("answer."+n));
                        edit.apply();state=quizRoute("mcq",group*25);render();
                    })));
        }
        if(at%25>0)OwnerUi.button(body,"Previous question",false,()->{state=quizRoute("mcq",at-1);render();});
    }
    private void chapter(){
        String[] ch=rows("SELECT title,first,last FROM chapters WHERE id=?",id()).get(0);
        heading(ch[0],"Collections");int chapter=state.getInt("id");
        ShortCaseLibraryUi.searchAction(body,"Search within this chapter",()->openSearch(-1,chapter));
        if(originalAllowed())OwnerUi.button(body,"Open original chapter",false,()->openPage(num(ch[1])));
        int offset=state.getInt("offset",0);
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        ArrayList<String[]> topics=rows("SELECT t.id,t.title,p.label FROM topics t JOIN pages p ON p.id=t.page WHERE t.chapter=? ORDER BY t.id LIMIT 36 OFFSET ?",id(),""+offset);
        for(String[] r:topics.subList(0,Math.min(topics.size(),PAGE_SIZE))){
            boolean revised=getPreferences(0).getBoolean(key("revised."+r[0]),false);
            link(list,r[1],"p. "+r[2]+(revised?" · Revised":""),()->go(route("topic",num(r[0]))));
        }
        pagination(offset,topics.size()>PAGE_SIZE);
    }
    private void pagination(int offset,boolean more){
        if(offset>0)OwnerUi.button(body,"Previous results",false,()->{state.putInt("offset",Math.max(0,offset-PAGE_SIZE));render();});
        if(more)OwnerUi.button(body,"More results",false,()->{state.putInt("offset",offset+PAGE_SIZE);render();});
    }
    private void index(){
        heading("A–Z topic index","CMDT");
        OwnerUi.button(body,"Choose a letter",false,()->{
            String[] letters="ABCDEFGHIJKLMNOPQRSTUVWXYZ".split("(?!^)");
            showDialog(new AlertDialog.Builder(this).setTitle("Topic index").setItems(letters,(d,i)->{
                state.putString("letter",letters[i]);state.putInt("offset",0);render();
            }));
        });
        String letter=state.getString("letter","A");int offset=state.getInt("offset");
        OwnerUi.text(body,letter,20,OwnerUi.TEAL,true);
        // Remove the printed list number before alphabetizing a named disorder.
        ArrayList<String[]> found=rows("SELECT t.id,t.title,c.title,p.label,ltrim(t.title,'0123456789. ') AS sort_name FROM topics t JOIN chapters c ON c.id=t.chapter JOIN pages p ON p.id=t.page WHERE c.id BETWEEN 1 AND 53 AND ltrim(t.title,'0123456789. ') LIKE ? ORDER BY sort_name COLLATE NOCASE,t.id LIMIT 36 OFFSET ?",letter+"%",""+offset);
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(String[] r:found.subList(0,Math.min(found.size(),PAGE_SIZE)))link(list,r[1],r[2]+" · p. "+r[3],()->go(route("topic",num(r[0]))));
        if(found.isEmpty())OwnerUi.text(body,"No topic titles under "+letter+".",15,OwnerUi.MUTED,false);
        pagination(offset,found.size()>PAGE_SIZE);
    }
    private void topic(){
        int tid=state.getInt("id");
        String[] t=rows("SELECT t.title,t.page,c.title,p.label,c.id FROM topics t JOIN chapters c ON c.id=t.chapter JOIN pages p ON p.id=t.page WHERE t.id=?",id()).get(0);
        heading(t[0],"Back");OwnerUi.text(body,t[2]+" · p. "+t[3],14,OwnerUi.TEAL,true);
        ArrayList<String[]> parts=rows("SELECT id,title,page FROM sections WHERE topic=? ORDER BY id",id());
        int at=Math.min(Math.max(0,state.getInt("section")),Math.max(0,parts.size()-1));
        getPreferences(0).edit().putInt(key("lastTopic"),tid).putInt(key("lastSection"),at).apply();
        if(!parts.isEmpty()){
            String[] part=parts.get(at);
            String notes=val("SELECT notes FROM sections WHERE id=?",part[0]);
            boolean recall=state.getBoolean("recall");
            LinearLayout card=OwnerUi.card(body);
            OwnerUi.text(card,"Section "+(at+1)+" of "+parts.size(),13,OwnerUi.MUTED,false);
            String label=part[1].equals("Overview")?t[0]:part[1];
            OwnerUi.text(card,recall?"What does CMDT describe under “"+label+"”?":label,20,recall?0xff982b39:OwnerUi.INK,true);
            if(!notes.trim().isEmpty()){
                TextView answer=OwnerUi.text(card,notes,17,recall?0xff174f8f:OwnerUi.INK,false);
                answer.setTextIsSelectable(true);answer.setLineSpacing(dp(3),1.06f);
                if(recall){
                    answer.setVisibility(View.GONE);
                    Button reveal=OwnerUi.button(card,"Reveal answer",true,()->{});
                    reveal.setOnClickListener(v->{if(!requireExamAccess())return;boolean show=answer.getVisibility()==View.GONE;
                        answer.setVisibility(show?View.VISIBLE:View.GONE);reveal.setText(show?"Hide answer":"Reveal answer");});
                    card.removeView(answer);card.addView(answer);
                }
                OwnerUi.button(body,recall?"Read notes":"Practice recall",false,()->{state.putBoolean("recall",!recall);render();});
            }else OwnerUi.text(card,originalAllowed()?"Read this section in its original layout.":"This section requires original PDF permission.",15,OwnerUi.MUTED,false);
            if(parts.size()>1){
                OwnerUi.button(body,"Choose a section",false,()->{
                    String[] names=new String[parts.size()];for(int i=0;i<names.length;i++)names[i]=(i+1)+". "+parts.get(i)[1];
                    showDialog(new AlertDialog.Builder(this).setTitle("Section index").setItems(names,(d,i)->{state.putInt("section",i);render();}));
                });
                if(at>0)OwnerUi.button(body,"Previous section",false,()->{state.putInt("section",at-1);render();});
                if(at+1<parts.size())OwnerUi.button(body,"Next section",false,()->{state.putInt("section",at+1);render();});
            }
            if(originalAllowed())OwnerUi.button(body,"Original print · p. "+pageLabel(num(part[2])),false,()->openPage(num(part[2])));
            body.removeView(card);body.addView(card);
        }else if(originalAllowed())OwnerUi.button(body,"Open original print · p. "+t[3],true,()->openPage(num(t[1])));
        else OwnerUi.text(body,"This topic requires original PDF permission.",15,OwnerUi.MUTED,false);
        boolean revised=getPreferences(0).getBoolean(key("revised."+tid),false);
        OwnerUi.button(body,revised?"Mark for revision again":"Mark topic revised",false,()->{
            getPreferences(0).edit().putBoolean(key("revised."+tid),!revised).apply();render();
        });
        ArrayList<String[]> next=rows("SELECT id,title FROM topics WHERE chapter=? AND id>? ORDER BY id LIMIT 1",t[4],id());
        if(!next.isEmpty())OwnerUi.button(body,"Next topic · "+next.get(0)[1],false,()->{state=route("topic",num(next.get(0)[0]));render();});
    }
    private void openSearch(int system,int chapter){
        Bundle b=route("search",0);b.putInt("system",system);b.putInt("chapter",chapter);go(b);
    }
    private void search(){
        int system=state.getInt("system",-1),chapter=state.getInt("chapter",-1);
        heading(chapter>=0?"Search chapter":system>=0?"Search system":"Search CMDT","Back");
        String initial=state.getString("query","");
        final LinearLayout results=OwnerUi.column(this);
        EditText input=ShortCaseLibraryUi.filter(body,"Condition, abbreviation or keyword",initial,q->{
            state.putString("query",q);state.putInt("offset",0);scheduleResults(results,q);
        });
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        body.addView(results);
        scheduleResults(results,initial);
    }
    private void scheduleResults(LinearLayout results,String query){
        if (!requireExamAccess()) return;
        int ticket=++queryVersion,version=generation;
        if(pendingSearch!=null)handler.removeCallbacks(pendingSearch);
        results.removeAllViews();
        message("");
        String[] expressions=CmdtBook.expressions(query);
        if(query.trim().length()<2||expressions.length==0){
            OwnerUi.text(results,"Enter at least two characters to search.",15,OwnerUi.MUTED,false);return;
        }
        int system=state.getInt("system",-1),chapter=state.getInt("chapter",-1),offset=state.getInt("offset");
        String scope=chapter>=0?" AND c.id="+chapter:system>=0?" AND c.system="+system:"";
        File dir=directory();
        boolean includePages=originalAllowed();
        pendingSearch=()->worker.execute(()->{
            if(ticket!=queryVersion)return;
            try(SQLiteDatabase searchDb=CmdtBook.open(dir)){
                ArrayList<String[]> titles=CmdtBook.searchTitles(searchDb,expressions,scope,query,offset);
                ArrayList<String[]> pages=includePages?CmdtBook.searchPages(searchDb,expressions,scope,offset):new ArrayList<>();
                runOnUiThread(()->{
                    if(!canRead(version)||ticket!=queryVersion)return;
                    if(!pages.isEmpty()&&!originalAllowed())pages.clear();
                    results.removeAllViews();
                    if(!titles.isEmpty())OwnerUi.text(results,"Topics",19,OwnerUi.INK,true);
                    for(String[] r:titles.subList(0,Math.min(PAGE_SIZE,titles.size())))
                        link(results,r[1],r[2]+" · p. "+r[3],()->go(route("topic",num(r[0]))));
                    if(!pages.isEmpty())OwnerUi.text(results,"Matching pages",19,OwnerUi.INK,true);
                    for(String[] r:pages.subList(0,Math.min(PAGE_SIZE,pages.size())))
                        link(results,r[2]+" · p. "+r[1],r[3],()->openPage(num(r[0])));
                    if(titles.isEmpty()&&pages.isEmpty())OwnerUi.text(results,"No matches in this collection.",15,OwnerUi.MUTED,false);
                    if(offset>0)OwnerUi.button(results,"Previous results",false,()->{state.putInt("offset",offset-PAGE_SIZE);scheduleResults(results,query);});
                    if(titles.size()>PAGE_SIZE||pages.size()>PAGE_SIZE)
                        OwnerUi.button(results,"More results",false,()->{state.putInt("offset",offset+PAGE_SIZE);scheduleResults(results,query);});
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(version)&&ticket==queryVersion)message("Search could not be completed.");});}
        });
        handler.postDelayed(pendingSearch,180);
    }
    private String pageLabel(int page){return val("SELECT label FROM pages WHERE id=?",""+page);}
    private void openPage(int number){go(route("page",number));}
    private void page(){
        if(!originalAllowed()){render();return;}
        int number=state.getInt("id");
        heading("Original print","Back");
        OwnerUi.text(body,"Printed p. "+pageLabel(number)+" · PDF "+number+" / "+CmdtBook.PAGES,16,OwnerUi.TEAL,true);
        LinearLayout nav=OwnerUi.row(this);body.addView(nav);
        if(number>1)control(nav,"Previous",()->{state.putInt("id",number-1);render();});
        control(nav,"Go to page",this::jump);
        if(number<CmdtBook.PAGES)control(nav,"Next",()->{state.putInt("id",number+1);render();});
        File file=new File(directory(),"original.pdf");int version=generation;
        Runnable enlarge=()->BookPageZoom.showPdf(this,file,number,1,CmdtBook.PAGES,n->n-1,
                n->"Printed p. "+pageLabel(n),n->{state.putInt("id",n);render();});
        OwnerUi.button(body,"Enlarge page · Full screen",true,enlarge);
        worker.execute(()->{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer reader=new PdfRenderer(fd);PdfRenderer.Page p=reader.openPage(number-1)){
                int width=1200;
                Bitmap image=Bitmap.createBitmap(width,(int)((long)width*p.getHeight()/p.getWidth()),Bitmap.Config.ARGB_8888);
                image.eraseColor(Color.WHITE);p.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                runOnUiThread(()->{
                    if(!canRead(version)||!originalAllowed()){image.recycle();return;}
                    ImageView view=new ImageView(this);view.setAdjustViewBounds(true);
                    view.setImageBitmap(image);view.setContentDescription("CMDT page "+pageLabel(number)+" · Open full screen");
                    view.setOnClickListener(v->enlarge.run());body.addView(view,-1,-2);
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(version))message("This page could not be rendered.");});}
        });
    }
    private void control(LinearLayout nav,String label,Runnable action){
        Button b=OwnerUi.button(nav,label,false,action);b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
    }
    private void jump(){
        if (!requireExamAccess()||!originalAllowed()) return;
        EditText field=new EditText(this);field.setSingleLine(true);field.setHint("Printed page, e.g. 804 or e2-3");
        showDialog(new AlertDialog.Builder(this).setTitle("Go to page").setView(field)
            .setPositiveButton("Printed page",(d,w)->{
                if(!requireExamAccess())return;
                String value=val("SELECT id FROM pages WHERE label=? COLLATE NOCASE LIMIT 1",field.getText().toString().trim());
                if(value.isEmpty())message("Printed page not found.");else{state.putInt("id",num(value));render();}
            }).setNeutralButton("PDF page",(d,w)->{
                try{int n=num(field.getText().toString().trim());if(n<1||n>CmdtBook.PAGES)throw new NumberFormatException();
                    state.putInt("id",n);render();}catch(NumberFormatException e){message("Enter a PDF page from 1 to 1967.");}
            }).setNegativeButton("Cancel",null));
    }
}
