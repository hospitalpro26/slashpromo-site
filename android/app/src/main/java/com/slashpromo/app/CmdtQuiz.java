package com.slashpromo.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** CMDT question review uses the same section grant, offline bank and existing answer keys. */
final class CmdtQuiz {
    private final CmdtActivity host;
    private final CmdtMcqBank.Subject subject;
    private final CmdtMcqBank bank;
    private final String account,token;
    final McqReviewState review;
    private Bundle route;
    private McqReviewState.Session session;
    CmdtQuiz(CmdtActivity host,CmdtMcqBank.Subject subject,CmdtMcqBank bank) {
        this.host=host;this.subject=subject;this.bank=bank;account=host.approvedAccount;token=host.approvedSession;
        review=new McqReviewState(host.getPreferences(0),bank,"cmdt."+account+".mcq."+subject.prefs+".v1.");
    }
    boolean matches(CmdtMcqBank.Subject subject,CmdtMcqBank bank) {
        return this.subject==subject&&this.bank==bank&&account.equals(host.approvedAccount)&&token.equals(host.approvedSession);
    }
    private boolean access() {
        if(!host.requireExamAccess())return false;
        if(!account.equals(host.approvedAccount)||!token.equals(host.approvedSession)||!host.canRead(host.generation)) {
            host.refresh();return false;
        }
        return true;
    }
    private boolean valid(int view) {
        return account.equals(host.approvedAccount)&&token.equals(host.approvedSession)&&host.canRead(view);
    }
    private Button action(LinearLayout parent,String title,boolean primary,int view,Runnable run) {
        return button(parent,title,primary,()->{if(valid(view))run.run();});
    }
    private Bundle page(String view,int id) {
        Bundle next=new Bundle();next.putString("view",view);next.putString("bank",subject.slug);next.putInt("id",id);return next;
    }
    private int group(Bundle state){int group=state.getInt("group",McqReviewState.WHOLE_BANK);return group>=-1&&group<bank.groupCount()?group:-1;}
    private String scope(int group){return group<0?"All sets":"Set "+(group+1);}
    private void heading(String title){host.quizHeading(title);}
    private void progress(LinearLayout parent,int total,int done) {
        ProgressBar bar=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(total);bar.setProgress(done);bar.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        gap(parent,8);parent.addView(bar,-1,host.dp(9));gap(parent,8);
    }
    void render(Bundle state) {
        if(!access())return;
        route=new Bundle(state);
        String screen=route.getString("view","mcqs");
        if("mcq-dashboard".equals(screen)){
            int id=route.getInt("id",-1);
            if(id<0||id>=bank.count()){host.finish();return;}
            if(session==null||!QuizRevisionSource.MODE.equals(session.mode)||session.order.get(0)!=id)
                session=new McqReviewState.Session("dashboard",QuizRevisionSource.MODE,bank.group(id),
                        java.util.Collections.singletonList(id),true);
            question(0);return;
        }
        if("mcqs".equals(screen)){choices(-1);return;}
        if("mcq-options".equals(screen)){choices(group(route));return;}
        if("mcq-wrong".equals(screen)){wrongList(group(route));return;}
        if("mcq-review".equals(screen)){reviewQuestion(route.getInt("id",-1));return;}
        session=review.restore();
        if("mcq".equals(screen)&&!route.containsKey("review")) {
            // Older saved routes point directly to a bank index. Keep them usable without resetting answers.
            int id=route.getInt("id",-1);
            if(id<0||id>=bank.count()){showChoices(-1);return;}
            session=review.begin(McqReviewState.ALL,bank.group(id),false);
            showQuestion(session.order.indexOf(id));return;
        }
        if(session==null||!session.id.equals(route.getString("review",""))) {showChoices(group(route));return;}
        if("mcq-results".equals(screen))results(group(route),route.getInt("next",-1),route.getBoolean("finish",true));
        else question(route.getInt("position",session.position));
    }
    boolean back() {
        if(route==null||"mcqs".equals(route.getString("view")))return false;
        if(!access())return true;
        switch(route.getString("view","")) {
            case "mcq-dashboard":host.finish();break;
            case "mcq-review":
                Bundle parent=route.getBundle("returnRoute");
                if(parent!=null)host.showQuizRoute(new Bundle(parent));else showChoices(group(route));
                break;
            case "mcq-options":showChoices(-1);break;
            default:showChoices(group(route));
        }
        return true;
    }
    private void showChoices(int group) {
        Bundle next=page(group<0?"mcqs":"mcq-options",0);next.putInt("group",group);host.showQuizRoute(next);
    }
    private void start(String mode,int group,boolean replay) {
        if(!access())return;
        session=review.begin(mode,group,replay);
        if(session==null){showChoices(group);return;}
        showQuestion(session.position);
    }
    private void resume(McqReviewState.Session saved){session=saved;showQuestion(saved.position);}
    private void showQuestion(int position) {
        if(session==null||position<0||position>=session.order.size())return;
        if(QuizRevisionSource.MODE.equals(session.mode)){question(position);return;}
        Bundle next=page("mcq",session.order.get(position));next.putInt("position",position);
        next.putInt("group",session.group);next.putString("review",session.id);host.showQuizRoute(next);
    }
    private void showResults(int group,int nextPosition,boolean finish) {
        Bundle next=page("mcq-results",0);next.putInt("group",group);next.putInt("next",nextPosition);
        next.putBoolean("finish",finish);next.putString("review",session.id);host.showQuizRoute(next);
    }
    private void showWrong(int group){Bundle next=page("mcq-wrong",0);next.putInt("group",group);host.showQuizRoute(next);}
    private void showReview(int id,int group) {
        Bundle next=page("mcq-review",id);next.putInt("group",group);next.putBundle("returnRoute",new Bundle(route));
        host.showQuizRoute(next);
    }
    private void choices(int group) {
        heading(group<0?subject.label+" MCQs":bank.set(group).optString("title"));int view=host.generation;
        List<Integer> ids=review.questions(group,McqReviewState.ALL);
        int done=0,correct=0,marks=0;
        for(int id:ids){int chosen=review.selected(id);if(chosen>=0)done++;if(chosen==bank.answer(id))correct++;if(review.important(id))marks++;}
        LinearLayout card=card(host.body);
        text(card,scope(group)+" · "+ids.size()+" questions",19,INK,true);
        text(card,done+" of "+ids.size()+" answered",20,INK,true);progress(card,ids.size(),done);
        text(card,correct+" correct · "+(done-correct)+" wrong · "+marks+" important",15,TEAL,true);
        gap(card,8);text(card,"Choose what to practise",17,INK,true);
        McqReviewState.Session saved=review.restore();
        if(saved!=null&&(group<0||saved.group==group)&&(!saved.finished||review.unanswered(saved,saved.order)>0))
            action(card,"Resume session · "+scope(saved.group)+" · "+saved.mode+" · "+(saved.position+1)+"/"+saved.order.size(),true,view,()->resume(saved));
        action(card,done==0?"Start all questions":"Continue all questions",true,view,()->start(McqReviewState.ALL,group,false));
        if(done==ids.size()&&done>0)action(card,"Practise all again",false,view,()->start(McqReviewState.ALL,group,true));
        action(card,"Previous wrong questions · "+(done-correct),false,view,()->start(McqReviewState.WRONG,group,false)).setEnabled(done>correct);
        action(card,"Important questions · "+marks,false,view,()->start(McqReviewState.IMPORTANT,group,false)).setEnabled(marks>0);
        if(done>0&&done<ids.size())action(card,"Unanswered questions · "+(ids.size()-done),false,view,()->start(McqReviewState.NEW,group,false));
        if(done>correct)action(card,"See wrong-question list · "+(done-correct),false,view,()->showWrong(group));
        else text(card,"No previous wrong answers in this selection.",14,MUTED,false);
        if(marks==0)text(card,"Tap Mark important on any question to save it for revision.",14,MUTED,false);
        if(group<0) {
            action(card,"Refresh offline copy",false,view,()->host.startTransfer(StudyTransfer.Kind.forBank(subject)));
            gap(host.body,12);text(host.body,"Practise by set",20,INK,true);
            LinearLayout list=ShortCaseLibraryUi.rows(host.body);
            for(int n=0;n<bank.groupCount();n++) {
                int set=n,answered=0,right=0,important=0;
                List<Integer> questions=review.questions(set,McqReviewState.ALL);
                for(int id:questions){if(review.selected(id)>=0)answered++;if(review.selected(id)==bank.answer(id))right++;if(review.important(id))important++;}
                ShortCaseLibraryUi.row(list,bank.set(set).optString("title"),answered+" of "+questions.size()+" answered · "+right+" correct · "+(answered-right)+" wrong · "+important+" important",0,0,"",()->{if(valid(view))showChoices(set);});
            }
        }else action(host.body,"All MCQ sets",false,view,()->showChoices(-1));
    }
    private void importantButton(LinearLayout parent,int id,int view) {
        Button mark=action(parent,review.important(id)?"★ Important · tap to remove":"☆ Mark important",false,view,()->{
            review.toggleImportant(id);
            RevisionSchedule.mark(host,account,QuizRevisionSource.cmdt(subject,id),review.important(id));
            host.showQuizRoute(new Bundle(route));
        });
        mark.setContentDescription(review.important(id)?"Remove question from Important":"Mark question important");
    }
    private void question(int position) {
        if(position<0||position>=session.order.size()){showChoices(session.group);return;}
        McqReviewState.Session active=session;review.visit(active,position);
        int id=active.order.get(position),set=bank.group(id),chosen=review.visibleAnswer(active,id);
        JSONObject question=bank.question(id);JSONArray options=question.optJSONArray("options");
        heading(bank.set(set).optString("title"));int view=host.generation;
        text(host.body,"Question "+(id%CmdtMcqBank.SET_SIZE+1)+" of "+CmdtMcqBank.SET_SIZE+" · Bank "+(id+1)+" of "+bank.count(),14,TEAL,true);
        text(host.body,active.mode+" · "+(position+1)+" of "+active.order.size()+" in this session",14,MUTED,false);
        LinearLayout card=card(host.body);text(card,question.optString("stem"),19,0xff982b39,true);
        importantButton(card,id,view);
        for(int n=0;n<options.length();n++) {
            int selected=n;String label=(char)('A'+n)+". "+options.optString(n);
            if(chosen<0) {
                Button option=action(card,label,false,view,()->{
                    boolean previouslyWrong=review.wrong(id);
                    if(review.answer(active,id,selected)){
                        boolean right=selected==bank.answer(id);
                        StudySharing.answer(host,"cmdt",right);
                        RevisionSchedule.record(host,account,QuizRevisionSource.cmdt(subject,id),right,previouslyWrong);
                    }
                    showQuestion(position);
                });
                option.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            }else text(card,(n==chosen?"Your choice · ":"")+label,16,n==bank.answer(id)?TEAL:n==chosen?RED:INK,n==bank.answer(id)||n==chosen);
        }
        if(chosen>=0) {
            gap(card,10);text(card,(chosen==bank.answer(id)?"Correct · ":"Correct answer · ")+(char)('A'+bank.answer(id))+". "+options.optString(bank.answer(id)),17,0xff174f8f,true);
            explanation(card,id,view);
            action(card,"Try again",false,view,()->{review.retry(active,id);showQuestion(position);});
        }
        if(QuizRevisionSource.MODE.equals(active.mode)){
            action(host.body,"Back to My Revision",true,view,host::finish);return;
        }
        boolean last=position+1==active.order.size(),setEnd=!last&&bank.group(active.order.get(position+1))!=set;
        action(host.body,last?"Results":setEnd?"Set results":"Next question",true,view,()->{
            if(last)showResults(active.group,-1,true);
            else if(setEnd)showResults(set,position+1,false);
            else showQuestion(position+1);
        });
        Button previous=action(host.body,"Previous question",false,view,()->showQuestion(position-1));previous.setEnabled(position>0);
        action(host.body,"View session results",false,view,()->showResults(active.group,-1,true));
        action(host.body,"Choose questions",false,view,()->showChoices(active.group));
    }
    private void explanation(LinearLayout parent,int id,int view) {
        JSONObject question=bank.question(id);text(parent,question.optString("why"),16,0xff174f8f,false);
        int page=question.optInt("page");text(parent,"Related reading · CMDT 2026, p. "+page,14,MUTED,false);
        if(host.quizOriginalAvailable())action(parent,"Read CMDT p. "+page,false,view,()->host.readQuizPage(page));
        JSONArray source=bank.set(bank.group(id)).optJSONObject("sources").optJSONArray(question.optString("source"));
        if(source!=null)action(parent,source.optString(0),false,view,()->{
            try{host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(source.optString(1))));}
            catch(ActivityNotFoundException unavailable){host.message("No browser is available to open this reference.");}
        });
    }
    private void results(int group,int next,boolean finish) {
        if(finish)review.finish(session);
        List<Integer> ids=review.sessionQuestions(session,group);
        heading(scope(group)+" · Results");int view=host.generation;
        int answered=0,correct=0,marks=0;
        for(int id:ids){int choice=review.visibleAnswer(session,id);if(choice>=0){answered++;if(choice==bank.answer(id))correct++;}if(review.important(id))marks++;}
        int unanswered=ids.size()-answered;
        LinearLayout card=card(host.body);text(card,session.mode+" · "+answered+" of "+ids.size()+" answered",18,INK,true);
        progress(card,ids.size(),answered);text(card,correct+" correct · "+(answered-correct)+" wrong · "+unanswered+" unanswered",17,TEAL,true);
        text(card,marks+" important",15,MUTED,false);
        if(unanswered>0) {
            text(card,"This selection is not complete. Unanswered questions are not counted as wrong.",14,MUTED,false);
            action(card,"Continue unanswered · "+unanswered,true,view,()->{for(int id:ids)if(review.visibleAnswer(session,id)<0){showQuestion(session.order.indexOf(id));return;}});
        }
        if(next>=0&&next<session.order.size())action(card,"Continue next set",true,view,()->showQuestion(next));
        int wrong=review.questions(group,McqReviewState.WRONG).size(),important=review.questions(group,McqReviewState.IMPORTANT).size();
        if(wrong>0)action(card,"Practise previous wrong questions · "+wrong,false,view,()->start(McqReviewState.WRONG,group,false));
        if(important>0)action(card,"Practise important questions · "+important,false,view,()->start(McqReviewState.IMPORTANT,group,false));
        action(card,"Choose questions",false,view,()->showChoices(group));
        wrongRows(ids,group,view);
    }
    private void wrongList(int group) {
        heading(scope(group)+" · Wrong questions");int view=host.generation;
        int count=review.questions(group,McqReviewState.WRONG).size();
        if(count>0)action(host.body,"Practise previous wrong questions · "+count,true,view,()->start(McqReviewState.WRONG,group,false));
        action(host.body,"Choose questions",false,view,()->showChoices(group));
        wrongRows(review.questions(group,McqReviewState.ALL),group,view);
    }
    private void wrongRows(List<Integer> ids,int group,int view) {
        gap(host.body,12);text(host.body,"Wrong questions from your latest answers",18,INK,true);
        text(host.body,"Tap a question to review your answer and the explanation. Previous mistakes stay listed until you answer correctly.",14,MUTED,false);
        int count=0;
        for(int id:ids)if(review.wrong(id)) {
            count++;LinearLayout card=card(host.body);
            text(card,"Set "+(bank.group(id)+1)+" · Question "+(id%CmdtMcqBank.SET_SIZE+1)+(review.important(id)?" · ★ Important":""),14,TEAL,true);
            action(card,bank.question(id).optString("stem"),false,view,()->showReview(id,group));
            text(card,"Your answer: "+(char)('A'+review.selected(id))+" · Correct answer: "+(char)('A'+bank.answer(id)),14,MUTED,false);
        }
        if(count==0)text(host.body,"No recorded wrong answers in this selection.",16,TEAL,true);
    }
    private void reviewQuestion(int id) {
        if(id<0||id>=bank.count()||review.selected(id)<0){showChoices(group(route));return;}
        JSONObject question=bank.question(id);JSONArray options=question.optJSONArray("options");
        heading("Review · Set "+(bank.group(id)+1)+" · Question "+(id%CmdtMcqBank.SET_SIZE+1));int view=host.generation;
        LinearLayout card=card(host.body);text(card,question.optString("stem"),19,0xff982b39,true);gap(card,10);
        int chosen=review.selected(id),answer=bank.answer(id);
        text(card,"Your answer · "+(char)('A'+chosen)+". "+options.optString(chosen),16,chosen==answer?TEAL:RED,true);
        text(card,"Correct answer · "+(char)('A'+answer)+". "+options.optString(answer),16,TEAL,true);
        explanation(card,id,view);importantButton(card,id,view);
        action(host.body,"Back to wrong questions",true,view,this::back);
    }
}
