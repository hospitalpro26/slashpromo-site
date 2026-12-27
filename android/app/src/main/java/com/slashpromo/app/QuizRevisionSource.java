package com.slashpromo.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Build the personal question index from the same account-scoped records as the
 * readers. A normal scan never downloads a bank or writes prompts to disk. */
final class QuizRevisionSource {
    static final String INDEX="revision.quiz.index", CATEGORY="revision.quiz.category",
            CARD="revision.quiz.card", MODE="My Revision";
    private QuizRevisionSource() {}
    static String tips(TipsQuizBank.Set set,int n){return "tips-mcq/"+set.slug+"/"+n;}
    static String cmdt(CmdtMcqBank.Subject s,int n){return "cmdt/"+s.slug+"/"+n;}
    static String mrcp(MrcpBank.Edition e,int n){return "mrcp/"+e.id+"/"+n;}
    static String exam(ToacsCategory category,String id){return "exam/"+category.id+"/"+id;}

    private static int state(int choice,int answer){
        return choice<0?RevisionItem.UNANSWERED:choice==answer?RevisionItem.CORRECT:RevisionItem.WRONG;
    }

    static void collect(Context context,String account,ExamPolicy policy,boolean mrcpAllowed,List<RevisionItem> out){
        if(account==null||!account.matches("[a-f0-9]{32}"))return;
        AccountClient client=new AccountClient(context);
        String token=client.session();
        if(mrcpAllowed){
            OxfordClinicalOffline access=OxfordClinicalOffline.mrcp(context,client);
            for(MrcpBank.Edition edition:MrcpBank.Edition.values()){
                if(Thread.currentThread().isInterrupted())return;
                try{
                    if(!account.equals(access.current(token)))break;
                    SharedPreferences prefs=context.getSharedPreferences(edition.preferences(account),0);
                    if(prefs.getAll().isEmpty())continue;
                    MrcpBank bank=null;
                    AtomicFile file=MrcpBank.file(context,account,edition);
                    if(file.getBaseFile().isFile()||new java.io.File(file.getBaseFile()+".bak").isFile()){
                        try{bank=MrcpBank.open(file,access,account,token,edition);}
                        catch(SecurityException denied){break;}
                        catch(Exception damaged){/* Retain known scores until the copy is repaired. */}
                    }
                    if(!account.equals(access.current(token)))break;
                    if(bank!=null)indexMrcp(prefs,bank.questions,edition);
                    mrcpRows(prefs,bank,edition,out);
                }catch(Exception unavailable){/* Other editions remain usable. */}
            }
        }
        if(policy==null||Thread.currentThread().isInterrupted())return;
        if(policy.allows("tips-mcqs"))for(TipsQuizBank.Set set:TipsQuizBank.Set.values()){
            if(Thread.currentThread().isInterrupted())return;
            try{
                SharedPreferences prefs=context.getSharedPreferences(set.key(account),0);
                if(prefs.getAll().isEmpty())continue;
                TipsQuizBank bank=TipsQuizBank.open(context,client,account,token,set,false,n->{});
                tipsRows(prefs,bank.items,set,out);
            }catch(Exception unavailable){/* No local bank or access changed. */}
        }
        if(policy.allows("cmdt-2026")&&ExamPolicy.allowed(context,"cmdt-2026",account)){
            SharedPreferences prefs=context.getSharedPreferences("CmdtActivity",0);
            for(CmdtMcqBank.Subject subject:CmdtMcqBank.Subject.values()){
                if(Thread.currentThread().isInterrupted())return;
                try{
                    CmdtMcqBank bank=CmdtMcqBank.load(context,account,subject);
                    if(bank!=null)cmdtRows(prefs,account,bank,subject,out);
                }catch(RuntimeException unavailable){/* Skip a damaged subject. */}
            }
        }
        ToacsPackStore store=new ToacsPackStore(context);
        ExamReview history=new ExamReview(context.getSharedPreferences("LibraryActivity",0),account,false);
        for(ToacsCategory category:ToacsCategory.values()){
            if(Thread.currentThread().isInterrupted())return;
            if(!supported(category)||!policy.allows(category.examSection())||!store.hasInstalledFiles(category))continue;
            if(!ExamPolicy.allowed(context,category.examSection(),account))continue;
            try(InputStream in=store.openStations(category); ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1)bytes.write(buffer,0,count);
                examRows(history,category,new JSONArray(bytes.toString("UTF-8")),out);
            }catch(Exception unavailable){/* A pack may be removed during the scan. */}
        }
    }

    static void tipsRows(SharedPreferences prefs,TipsQuizBank.Item[] items,TipsQuizBank.Set set,List<RevisionItem> out){
        TipsQuizReview review=new TipsQuizReview(prefs,items);
        for(int i=0;i<items.length;i++){
            final int id=i;
            int answer=review.selected(i);
            if(answer<0&&!review.important(i))continue;
            TipsQuizBank.Item q=items[i];
            out.add(new RevisionItem(tips(set,i),"tips-mcqs","TOACS MCQs · "+set.title(),
                "Station "+q.station,"Q"+(i+1)+" · "+q.stem,state(answer,q.answer),review.important(i),
                ctx->new Intent(ctx,TipsActivity.class).putExtra("tips.mode",set.mode())
                    .putExtra("tips.section",set.category==null?"":set.category.id).putExtra(INDEX,id)));
        }
    }

    static void cmdtRows(SharedPreferences prefs,String account,CmdtMcqBank bank,CmdtMcqBank.Subject subject,List<RevisionItem> out){
        McqReviewState review=new McqReviewState(prefs,bank,"cmdt."+account+".mcq."+subject.prefs+".v1.");
        for(int i=0;i<bank.count();i++){
            final int id=i;
            int answer=review.selected(i);
            if(answer<0&&!review.important(i))continue;
            out.add(new RevisionItem(cmdt(subject,i),"cmdt-2026","CMDT · "+subject.label,
                bank.set(bank.group(i)).optString("title"),"Q"+(i+1)+" · "+bank.question(i).optString("stem"),
                state(answer,bank.answer(i)),review.important(i),
                ctx->new Intent(ctx,CmdtActivity.class).putExtra(CATEGORY,subject.slug).putExtra(INDEX,id)));
        }
    }
    static boolean revealCard(ToacsCategory c){
        return c==ToacsCategory.TB_GUIDES || c==ToacsCategory.TB_RADIOLOGY;
    }
    static boolean supported(ToacsCategory c){
        return revealCard(c) || graded(c);
    }
    static boolean graded(ToacsCategory c){
        return c.isHepatology()||c==ToacsCategory.TB_MCQS||c==ToacsCategory.TB_TOPICS
                ||c==ToacsCategory.TB_EXTRA||c==ToacsCategory.CRITERIA;
    }
    static void examRows(ExamReview history,ToacsCategory c,JSONArray cards,List<RevisionItem> out){
        String subject=c.isHepatology()?"Hepatology Exam":c.isTuberculosis()?"Tuberculosis":"Diagnostic Criteria";
        for(int i=0;i<cards.length();i++){
            JSONObject q=cards.optJSONObject(i);
            boolean manual=revealCard(c);
            if(q==null || (manual ? q.optJSONArray("questions")==null : !q.has("options")&&!q.has("challenge")))continue;
            String id=q.optString("id");
            if(id.isEmpty())continue;
            int rating=manual ? history.recall(c,id) : state(history.result(c,id),1);
            if(rating==RevisionItem.UNANSWERED&&!history.marked(id))continue;
            String topic=c==ToacsCategory.CRITERIA?q.optString("system",c.title):c.title;
            String label=q.has("options")?q.optString("scenario"):q.optString("title",q.optString("scenario"));
            out.add(new RevisionItem(exam(c,id),c.examSection(),subject,topic,label,rating,history.marked(id),
                ctx->new Intent(ctx,LibraryActivity.class).putExtra(CATEGORY,c.id).putExtra(CARD,id)));
        }
    }

    // A sealed bank is required to interpret an old answer. Keep only a score
    // associated with that choice and edition, never the answer key or text.
    private static String scoreKey(MrcpBank.Edition e,int n){return "revision.grade."+e.sha+"."+n;}
    static void remember(SharedPreferences.Editor edit,MrcpBank.Edition e,int id,int choice,boolean correct){
        edit.putInt(scoreKey(e,id),2*choice+(correct?1:0));
    }
    static int score(SharedPreferences prefs,MrcpBank.Edition edition,int i){
        int chosen=prefs.getInt("pick."+i,-1);
        int saved=prefs.getInt(scoreKey(edition,i),-1);
        return chosen>=0&&chosen<5&&saved>=0&&saved/2==chosen?saved%2:-1;
    }
    static void indexMrcp(SharedPreferences prefs,List<MrcpBank.Question> questions,MrcpBank.Edition edition){
        SharedPreferences.Editor edit=null;
        for(int i=0;i<MrcpBank.COUNT;i++){
            int choice=prefs.getInt("pick."+i,-1);
            if(choice>=0&&choice<5&&score(prefs,edition,i)<0){
                if(edit==null)edit=prefs.edit();
                remember(edit,edition,i,choice,choice==questions.get(i).answer);
            }
        }
        if(edit!=null)edit.apply();
    }
    private static boolean needsIndex(SharedPreferences prefs,MrcpBank.Edition e){
        for(int i=0;i<MrcpBank.COUNT;i++){
            int choice=prefs.getInt("pick."+i,-1);
            if(choice>=0&&choice<5&&score(prefs,e,i)<0)return true;
        }
        return false;
    }
    static List<String> pending(Context context,String account){
        List<String> missing=new ArrayList<>();
        AccountClient client=new AccountClient(context);
        try{
            if(!account.equals(OxfordClinicalOffline.mrcp(context,client).current(client.session())))return missing;
            for(MrcpBank.Edition e:MrcpBank.Edition.values())
                if(needsIndex(context.getSharedPreferences(e.preferences(account),0),e))missing.add(e.title);
        }catch(Exception denied){missing.clear();}
        return missing;
    }
    /** Explicit user action for earlier online-only attempts. No files installed. */
    static void reconcile(Context context,String account){
        AccountClient client=new AccountClient(context);
        OxfordClinicalOffline access=OxfordClinicalOffline.mrcp(context,client);
        String token=client.session();
        for(MrcpBank.Edition e:MrcpBank.Edition.values()){
            try{
                if(Thread.currentThread().isInterrupted()||!account.equals(access.current(token)))return;
                SharedPreferences prefs=context.getSharedPreferences(e.preferences(account),0);
                if(!needsIndex(prefs,e))continue;
                MrcpBank bank=MrcpBank.fetch(client,access,account,token,null,n->{},e);
                if(!account.equals(access.current(token)))return;
                indexMrcp(prefs,bank.questions,e);
            }catch(SecurityException denied){return;}
            catch(Exception offline){/* A failed request leaves the bank pending. */}
        }
    }
    static void mrcpRows(SharedPreferences prefs,MrcpBank bank,MrcpBank.Edition e,List<RevisionItem> out){
        for(int i=0;i<MrcpBank.COUNT;i++){
            final int id=i;
            int grade=score(prefs,e,i);
            boolean marked=prefs.getBoolean("flag."+i,false);
            if(grade<0&&!marked)continue;
            MrcpBank.Question q=bank==null?null:bank.questions.get(i);
            String topic=q==null?"Set "+MrcpReview.setOf(i):q.topic;
            String label="Q"+(i+1)+" · "+(q==null?"Open online":q.stem);
            out.add(new RevisionItem(mrcp(e,i),null,"MRCP · "+e.title,topic,label,state(grade,1),marked,
                ctx->new Intent(ctx,MrcpActivity.class).putExtra(MrcpActivity.BANK,e.id).putExtra(INDEX,id)));
        }
    }
}
