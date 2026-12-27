package com.slashpromo.app;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import static com.slashpromo.app.OwnerUi.*;
import com.slashpromo.app.TipsQuizBank.Set;
import com.slashpromo.app.TipsQuizBank.Item;

/** Views are detached by TipsActivity on lock, backgrounding or account change. */
final class TipsQuiz {
    private final TipsActivity host;
    TipsQuiz(TipsActivity host) { this.host=host; }
    private boolean allowed() {
        if (!host.canRead(host.generation)) { host.refresh(); return false; }
        if (ExamPolicy.allowed(host, "tips-mcqs", host.approvedAccount)) return true;
        host.quizMode("menu", null);
        host.screen("TOACS at Your Tips · MCQs");
        host.message("The owner has restricted access to these MCQs.");
        button(host.body, "Back to systems", true, host::refresh);
        return false;
    }
    private boolean current(int view) {
        return host.canRead(view) && ExamPolicy.allowed(host, "tips-mcqs", host.approvedAccount);
    }
    private SharedPreferences log(Set set) {
        return host.getSharedPreferences(set.key(host.approvedAccount),0);
    }
    void menu() {
        if (!allowed()) return;
        host.quizMode("mcqs",null);
        host.screen("TOACS at Your Tips · MCQs");
        text(host.body,"Choose a system",22,INK,true);
        gap(host.body,6);
        text(host.body,"Answers and references appear after your choice. For exam revision only. Check current guidance before prescribing.",14,MUTED,false);
        gap(host.body,16);
        for (Set set : Set.values()) {
            boolean saved=set.file(host,host.approvedAccount).getBaseFile().isFile();
            LinearLayout c=card(host.body);
            text(c,set.title(),19,INK,true);
            if(set==Set.FUNDUS) text(c,"52 photo questions and 48 text questions. Answer to reveal labelled arrows.",14,MUTED,false);
            gap(c,5);
            int attempted=0;
            SharedPreferences log=log(set);
            for (int i=0;i<set.count;i++) if (log.contains("a"+i)) attempted++;
            text(c,set.count+" MCQs · "+(saved?"Offline · "+attempted+" answered":((set.bytes+1023)/1024)+" KB"),14,MUTED,false);
            if (saved) bar(c,set.count,attempted);
            button(c,saved?"Open MCQs":"Download MCQs",true,()->load(set,!saved));
            if(saved) button(c,"Refresh offline copy",false,()->load(set,true));
        }
    }
    private ProgressBar bar(LinearLayout parent,int max,int value) {
        ProgressBar bar=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(max); bar.setProgress(value);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        gap(parent,8); parent.addView(bar,-1,host.dp(9)); return bar;
    }
    void select(Set set) { select(set,0); }
    void select(Set set,int station) {
        if (!allowed()) return;
        if (station<0 || station>set.stations()) return;
        if (set.file(host,host.approvedAccount).getBaseFile().isFile()) load(set,false,station);
        else {
            host.quizMode(set.mode(),set.category); host.screen(set.title()+" · MCQs");
            text(host.body,set==Set.FUNDUS
                    ? "100 questions in 5 groups · 52 photo questions with labelled answers"
                    : set.count+" questions with explanations and PDF references",18,INK,true);
            if (station>0) text(host.body,"Station "+station+" selected · one download covers all stations.",15,MUTED,false);
            button(host.body,"Download MCQs",true,()->load(set,true,station));
        }
    }
    void load(Set set,boolean download) { load(set,download,0); }
    private void load(Set set,boolean download,int station) {
        if (!allowed()) return;
        String account=host.approvedAccount,token=host.approvedSession;
        host.quizMode(set.mode(),set.category); host.screen(set.title()+" · MCQs");
        int view=host.generation;
        boolean refreshing=download&&set.file(host,account).getBaseFile().isFile();
        TextView state=text(host.body,refreshing?"Refreshing offline copy…":download?"Downloading…":"Opening offline questions…",16,INK,true);
        ProgressBar bar=bar(host.body,100,0);
        host.worker.execute(()->{
            try {
                TipsQuizBank data=TipsQuizBank.open(host,host.client,account,token,set,download,percent->
                    host.runOnUiThread(()->{
                        if (host.generation!=view || !host.foreground) return;
                        bar.setProgress(percent); state.setText(percent<100?"Downloading · "+percent+"%":"Verifying questions…");
                    }));
                host.runOnUiThread(()->{
                    if(!current(view)||!account.equals(host.approvedAccount))return;
                    Practice practice=new Practice(set,data.items);
                    if(host.getIntent().hasExtra(QuizRevisionSource.INDEX)){
                        int id=host.getIntent().getIntExtra(QuizRevisionSource.INDEX,-1);
                        if(id<0||id>=data.items.length){host.finish();return;}
                        practice.session=new TipsQuizReview.Session(QuizRevisionSource.MODE,data.items[id].station,
                                java.util.Collections.singletonList(id),true);
                        practice.draw(0);return;
                    }
                    practice.choices(station);
                    if(refreshing)android.widget.Toast.makeText(host,"Offline copy refreshed",android.widget.Toast.LENGTH_SHORT).show();
                });
            } catch (Exception failure) {
                host.runOnUiThread(()->{
                    if (!current(view)) return;
                    if (failure instanceof SecurityException) {
                        state.setText("Reconnect to verify your exam and MCQ access.");
                        button(host.body,"Check access",true,host::refresh);
                    } else {
                        state.setText(refreshing?"Refresh failed. Your previous questions and progress are kept."
                                :download?"Download interrupted. Your progress is safe.":"Reconnect to download or repair this question bank.");
                        button(host.body,refreshing?"Refresh offline copy":"Download MCQs",true,()->load(set,true,station));
                        if(refreshing)button(host.body,"Open MCQs",false,()->load(set,false));
                    }
                    button(host.body,"All MCQ systems",false,this::menu);
                });
            }
        });
    }
    final class Practice {
        final Set set;
        final Item[] items;
        final SharedPreferences prefs;
        final TipsQuizReview review;
        final String account,token;
        TipsQuizReview.Session session;
        Practice(Set set,Item[] items) {
            this.set=set;this.items=items;account=host.approvedAccount;token=host.approvedSession;
            prefs=log(set);review=new TipsQuizReview(prefs,items);
        }
        int selected(int i) { return review.selected(i); }
        boolean marked(int i) { return review.important(i); }
        private boolean access() {
            if(!account.equals(host.approvedAccount)||!token.equals(host.approvedSession)) {host.refresh();return false;}
            return allowed();
        }
        private boolean valid(int view) {
            return account.equals(host.approvedAccount)&&token.equals(host.approvedSession)&&current(view);
        }
        private Button action(LinearLayout parent,String label,boolean primary,int view,Runnable run) {
            return button(parent,label,primary,()->{if(valid(view)) run.run();});
        }
        private void heading() {
            host.quizMode(set.mode(),set.category);host.screen(set.title()+" · MCQs");
        }
        private String scopeLabel(int station) {return set.scopeLabel(station);}
        void summary() {choices(0);}
        void choices(int station) {
            if(!access()) return;
            heading();int view=host.generation;
            List<Integer> all=review.questions(station,TipsQuizReview.ALL);
            int done=0,right=0,marks=0;
            for(int id:all) {
                if(selected(id)>=0) done++;
                if(selected(id)==items[id].answer) right++;
                if(marked(id)) marks++;
            }
            LinearLayout c=card(host.body);
            text(c,scopeLabel(station),19,INK,true);gap(c,5);
            text(c,done+" of "+all.size()+" answered",21,INK,true);
            bar(c,all.size(),done);gap(c,8);
            text(c,right+" correct · "+(done-right)+" wrong · "+marks+" important",15,TEAL,true);
            if(station==0 && set.file(host,account).getBaseFile().isFile())
                action(c,"Refresh offline copy",false,view,()->load(set,true));
            text(c,"Choose what to practise",17,INK,true);
            TipsQuizReview.Session saved=review.restore();
            if(saved!=null && (station==0||saved.station==station)
                    && (!saved.finished||review.unanswered(saved,saved.order)>0)) {
                String label="Resume session · "+scopeLabel(saved.station)+" · "+saved.mode+" · "+(saved.position+1)+"/"+saved.order.size();
                action(c,label,true,view,()->{session=saved;draw(saved.position);});
            }
            action(c,done==0?"Start all questions":"Continue all questions",true,view,()->start(TipsQuizReview.ALL,station));
            if(done==all.size() && done>0)
                action(c,"Practise all again",false,view,()->start(TipsQuizReview.ALL,station,true));
            Button wrong=action(c,"Previous wrong questions · "+(done-right),false,view,()->start(TipsQuizReview.WRONG,station));
            wrong.setEnabled(done>right);
            Button important=action(c,"Important questions · "+marks,false,view,()->start(TipsQuizReview.IMPORTANT,station));
            important.setEnabled(marks>0);
            if(done<all.size() && done>0)
                action(c,"Unanswered questions · "+(all.size()-done),false,view,()->start(TipsQuizReview.NEW,station));
            if(done>right) action(c,"See wrong-question list · "+(done-right),false,view,()->wrongList(station));
            if(done==right) text(c,"No previous wrong answers in this selection.",14,MUTED,false);
            if(marks==0) text(c,"Tap Mark important on any question to save it for revision.",14,MUTED,false);
            if(station==0) {
                gap(host.body,12);text(host.body,set==Set.FUNDUS?"Practise by group":"Practise by station",18,INK,true);
                for(int n=1;n<=set.stations();n++) {
                    int number=n,total=0,completed=0,missed=0,stars=0;
                    for(int id:review.questions(number,TipsQuizReview.ALL)) {
                        total++;if(selected(id)>=0) completed++;
                        if(review.wrong(id)) missed++;if(marked(id)) stars++;
                    }
                    if(total>0) action(host.body,scopeLabel(number)+" · "+completed+"/"+total+" answered · "+missed+" wrong · "+stars+" important",
                            false,view,()->choices(number));
                }
            } else action(host.body,scopeLabel(0),false,view,this::summary);
            gap(host.body,12);
            text(host.body,"Exam revision only. Check current guidance before prescribing.",14,MUTED,false);
        }
        void start(String mode,int station) {start(mode,station,false);}
        private void start(String mode,int station,boolean replayAll) {
            if(!access()) return;
            // Keep the existing entry points compatible while making the new labels explicit.
            if("Missed".equals(mode)) mode=TipsQuizReview.WRONG;
            if("Saved".equals(mode)) mode=TipsQuizReview.IMPORTANT;
            if("New".equals(mode)) mode=TipsQuizReview.NEW;
            if(mode.startsWith("Station ")) mode=TipsQuizReview.ALL;
            session=review.begin(mode,station,replayAll);
            if(session==null) {choices(station);return;}
            draw(session.position);
        }
        void draw(int pos) {
            if(!access()||session==null||pos<0||pos>=session.order.size()) return;
            review.visit(session,pos);
            int id=session.order.get(pos);
            Item item=items[id];int chosen=review.visibleAnswer(session,id);
            heading();int view=host.generation;
            LinearLayout c=card(host.body);
            text(c,session.mode+" · "+scopeLabel(item.station)+" · "+(pos+1)+" / "+session.order.size(),14,TEAL,true);
            bar(c,session.order.size(),pos+1);gap(c,14);
            text(c,item.stem,18,INK,true).setTextIsSelectable(false);gap(c,5);
            FundusFigure.add(c,item.image,item.points,chosen>=0);
            importantButton(c,id,view,()->draw(pos));
            for(int i=0;i<item.options.length;i++) {
                int option=i;
                boolean correct=chosen>=0&&option==item.answer,wrong=option==chosen&&!correct;
                String prefix=correct?"✓  ":wrong?"✕  ":"";
                Button b=action(c,prefix+(char)('A'+i)+"    "+item.options[i],false,view,()->{
                    if(chosen>=0||review.visibleAnswer(session,id)>=0) return;
                    boolean previouslyWrong=review.wrong(id);
                    review.answer(session,id,option);
                    RevisionSchedule.record(host,account,QuizRevisionSource.tips(set,id),option==item.answer,previouslyWrong);
                    draw(pos);
                });
                b.setTextIsSelectable(false);b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);b.setTextSize(16);
                if(chosen>=0) {
                    b.setOnClickListener(null);b.setClickable(false);b.setFocusable(false);
                    b.setTextColor(correct?TEAL:wrong?RED:INK);
                    b.setBackground(background(host,correct?MINT:wrong?PALE_RED:WHITE,12,correct?TEAL:wrong?RED:BORDER));
                }
            }
            if(chosen>=0) {
                gap(c,16);
                text(c,chosen==item.answer?"Correct":"Correct answer · "+(char)('A'+item.answer),17,chosen==item.answer?TEAL:RED,true);
                explanation(c,item,view);
                action(c,"Try again",false,view,()->{review.retry(session,id);draw(pos);});
            }
            TipsQuizExport.buttons(host,c,view,set,item,chosen>=0);
            if(QuizRevisionSource.MODE.equals(session.mode)){
                action(host.body,"Back to My Revision",true,view,host::finish);return;
            }
            LinearLayout controls=row(host);host.body.addView(controls,-1,-2);
            Button previous=action(controls,"Previous",false,view,()->draw(pos-1));
            previous.setEnabled(pos>0);previous.setAlpha(pos>0?1f:0.45f);
            previous.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            controls.addView(new android.view.View(host),host.dp(8),1);
            boolean last=pos+1==session.order.size();
            boolean stationEnd=!last && items[session.order.get(pos+1)].station!=item.station;
            Button next=action(controls,last?"Results":stationEnd?(set==Set.FUNDUS?"Group results":"Station results"):"Next",true,view,()->{
                if(last) results(new ArrayList<>(session.order),session.station,-1,true);
                else if(stationEnd) results(stationQuestions(item.station),item.station,pos+1,false);
                else draw(pos+1);
            });
            next.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            action(host.body,"View session results",false,view,()->results(new ArrayList<>(session.order),session.station,-1,true));
            action(host.body,set==Set.FUNDUS?"Score and groups":"Score and stations",false,view,()->choices(session.station));
        }
        private void importantButton(LinearLayout parent,int id,int view,Runnable redraw) {
            Button mark=action(parent,marked(id)?"★ Important · tap to remove":"☆ Mark important",false,view,()->{
                review.toggleImportant(id);
                RevisionSchedule.mark(host,account,QuizRevisionSource.tips(set,id),marked(id));
                redraw.run();
            });
            mark.setContentDescription(marked(id)?"Remove question from Important":"Mark question important");
        }
        private void explanation(LinearLayout parent,Item item,int view) {
            gap(parent,6);text(parent,item.explanation,16,INK,false).setTextIsSelectable(false);gap(parent,8);
            if(set==Set.FUNDUS) {
                text(parent,item.topic,14,TEAL,true);
                TextView source=text(parent,item.reference+(item.image==null?"":"\n"+item.image.optString("credit")),13,MUTED,false);
                source.setVisibility(android.view.View.GONE);
                action(parent,"Sources and image credit",false,view,()->source.setVisibility(
                      source.getVisibility()==android.view.View.VISIBLE?android.view.View.GONE:android.view.View.VISIBLE));
                return;
            }
            text(parent,item.topic+" · Station "+item.station+" · PDF p. "+item.page,14,MUTED,true);
            if(new ToacsPackStore(host).hasInstalledFiles(set.category))
                action(parent,(set.category.modifiedStudyBook()?"Open study page ":"Open original page ")+item.page,false,view,()->host.openQuizSource(item.station,item.page));
        }
        private List<Integer> stationQuestions(int station) {
            List<Integer> ids=new ArrayList<>();
            for(int id:session.order) if(items[id].station==station) ids.add(id);
            return ids;
        }
        private void results(List<Integer> ids,int station,int nextPosition,boolean finish) {
            if(!access()||session==null) return;
            if(finish) review.finish(session);
            heading();int view=host.generation;
            int answered=0,correct=0,important=0;
            for(int id:ids) {
                int choice=review.visibleAnswer(session,id);
                if(choice>=0) {answered++;if(choice==items[id].answer) correct++;}
                if(marked(id)) important++;
            }
            int unanswered=ids.size()-answered;
            LinearLayout c=card(host.body);
            text(c,scopeLabel(station)+" · Results",22,INK,true);
            text(c,session.mode+" · "+answered+" of "+ids.size()+" answered",16,MUTED,true);
            bar(c,ids.size(),answered);gap(c,8);
            text(c,correct+" correct · "+(answered-correct)+" wrong · "+unanswered+" unanswered",17,TEAL,true);
            text(c,important+" important",15,MUTED,false);
            if(unanswered>0) {
                text(c,"This selection is not complete. Unanswered questions are not counted as wrong.",14,MUTED,false);
                action(c,"Continue unanswered · "+unanswered,true,view,()->{
                    for(int id:ids) if(review.visibleAnswer(session,id)<0) {draw(session.order.indexOf(id));return;}
                });
            }
            if(nextPosition>=0) action(c,set==Set.FUNDUS?"Continue next group":"Continue next station",true,view,()->draw(nextPosition));
            int wrongCount=review.questions(station,TipsQuizReview.WRONG).size();
            int importantCount=review.questions(station,TipsQuizReview.IMPORTANT).size();
            if(wrongCount>0) action(c,"Practise previous wrong questions · "+wrongCount,false,view,()->start(TipsQuizReview.WRONG,station));
            if(importantCount>0) action(c,"Practise important questions · "+importantCount,false,view,()->start(TipsQuizReview.IMPORTANT,station));
            action(c,"Choose questions",false,view,()->choices(station));
            Runnable back=()->results(ids,station,nextPosition,finish);
            wrongRows(ids,view,back);
        }
        private void wrongList(int station) {
            if(!access()) return;
            heading();int view=host.generation;
            text(host.body,scopeLabel(station)+" · Wrong questions",22,INK,true);
            List<Integer> ids=review.questions(station,TipsQuizReview.ALL);
            int count=review.questions(station,TipsQuizReview.WRONG).size();
            if(count>0) action(host.body,"Practise previous wrong questions · "+count,true,view,()->start(TipsQuizReview.WRONG,station));
            action(host.body,"Choose questions",false,view,()->choices(station));
            wrongRows(ids,view,()->wrongList(station));
        }
        private void wrongRows(List<Integer> ids,int view,Runnable back) {
            gap(host.body,12);text(host.body,"Wrong questions from your latest answers",18,INK,true);
            text(host.body,"Tap a question to review your answer and the explanation. Previous mistakes stay listed until you answer correctly.",14,MUTED,false);
            int count=0;
            for(int id:ids) if(review.wrong(id)) {
                count++;Item item=items[id];
                LinearLayout c=card(host.body);
                text(c,scopeLabel(item.station)+" · Question "+(id+1)+(marked(id)?" · ★ Important":""),14,TEAL,true);
                action(c,item.stem,false,view,()->reviewQuestion(id,back));
                text(c,"Your answer: "+(char)('A'+selected(id))+" · Correct answer: "+(char)('A'+item.answer),14,MUTED,false);
            }
            if(count==0) text(host.body,"No recorded wrong answers in this selection.",16,TEAL,true);
        }
        private void reviewQuestion(int id,Runnable back) {
            if(!access()||selected(id)<0) return;
            Item item=items[id];heading();int view=host.generation;
            LinearLayout c=card(host.body);
            text(c,"Review · "+scopeLabel(item.station)+" · Question "+(id+1),15,TEAL,true);
            text(c,item.stem,18,INK,true).setTextIsSelectable(false);gap(c,10);
            FundusFigure.add(c,item.image,item.points,true);
            text(c,"Your answer · "+(char)('A'+selected(id))+"  "+item.options[selected(id)],16,RED,true);
            text(c,"Correct answer · "+(char)('A'+item.answer)+"  "+item.options[item.answer],16,TEAL,true);
            explanation(c,item,view);
            importantButton(c,id,view,()->reviewQuestion(id,back));
            TipsQuizExport.buttons(host,c,view,set,item,true);
            action(host.body,"Back to wrong questions",true,view,back);
        }
    }
}
