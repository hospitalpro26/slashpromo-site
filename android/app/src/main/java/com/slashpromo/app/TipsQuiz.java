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
        text(host.body,"Answers and PDF references appear after your choice. For exam revision only. Check current guidance before prescribing.",14,MUTED,false);
        gap(host.body,16);
        for (Set set : Set.values()) {
            boolean saved=set.file(host,host.approvedAccount).getBaseFile().isFile();
            LinearLayout c=card(host.body);
            text(c,set.category.tipsTitle(),19,INK,true);
            gap(c,5);
            int attempted=0;
            SharedPreferences log=log(set);
            for (int i=0;i<set.count;i++) if (log.contains("a"+i)) attempted++;
            text(c,set.count+" MCQs · "+(saved?"Offline · "+attempted+" answered":((set.bytes+1023)/1024)+" KB"),14,MUTED,false);
            if (saved) bar(c,set.count,attempted);
            button(c,saved?"Open MCQs":"Download MCQs",true,()->load(set,!saved));
        }
    }
    private ProgressBar bar(LinearLayout parent,int max,int value) {
        ProgressBar bar=new ProgressBar(host,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(max); bar.setProgress(value);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        gap(parent,8); parent.addView(bar,-1,host.dp(9)); return bar;
    }
    void select(Set set) {
        if (!allowed()) return;
        if (set.file(host,host.approvedAccount).getBaseFile().isFile()) load(set,false);
        else {
            host.quizMode("quiz",set.category); host.screen(set.category.tipsTitle()+" · MCQs");
            text(host.body,set.count+" questions with explanations and PDF references",18,INK,true);
            button(host.body,"Download MCQs",true,()->load(set,true));
        }
    }
    void load(Set set,boolean download) {
        if (!allowed()) return;
        String account=host.approvedAccount,token=host.approvedSession;
        host.quizMode("quiz",set.category); host.screen(set.category.tipsTitle()+" · MCQs");
        int view=host.generation;
        TextView state=text(host.body,download?"Downloading…":"Opening offline questions…",16,INK,true);
        ProgressBar bar=bar(host.body,100,0);
        host.worker.execute(()->{
            try {
                TipsQuizBank data=TipsQuizBank.open(host,host.client,account,token,set,download,percent->
                    host.runOnUiThread(()->{
                        if (host.generation!=view || !host.foreground) return;
                        bar.setProgress(percent); state.setText(percent<100?"Downloading · "+percent+"%":"Verifying questions…");
                    }));
                host.runOnUiThread(()->{
                    if (current(view) && account.equals(host.approvedAccount)) new Practice(set,data.items).summary();
                });
            } catch (Exception failure) {
                host.runOnUiThread(()->{
                    if (!current(view)) return;
                    if (failure instanceof SecurityException) {
                        state.setText("Reconnect to verify your exam and MCQ access.");
                        button(host.body,"Check access",true,host::refresh);
                    } else {
                        state.setText(download?"Download interrupted. Your progress is safe.":"Reconnect to download or repair this question bank.");
                        button(host.body,"Download MCQs",true,()->load(set,true));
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
        final List<Integer> order=new ArrayList<>();
        String filter;
        Practice(Set set,Item[] items) { this.set=set;this.items=items;prefs=log(set); }
        int selected(int i) { return prefs.getInt("a"+i,-1); }
        boolean marked(int i) { return prefs.getBoolean("m"+i,false); }
        void summary() {
            if (!allowed()) return;
            host.quizMode("quiz",set.category);
            host.screen(set.category.tipsTitle()+" · MCQs");
            int done=0,right=0,marks=0;
            for (int i=0;i<items.length;i++) {
                if (selected(i)>=0) done++;
                if (selected(i)==items[i].answer) right++;
                if (marked(i)) marks++;
            }
            LinearLayout c=card(host.body);
            text(c,done+" of "+items.length+" answered",21,INK,true);
            bar(c,items.length,done); gap(c,8);
            text(c,right+" correct · "+(done-right)+" missed · "+marks+" saved",15,TEAL,true);
            button(c,done==0?"Start practice":"Resume practice",true,()->start("All",0));
            if (done>0 && done<items.length) button(c,"Unanswered · "+(items.length-done),false,()->start("New",0));
            if (done>right) button(c,"Review missed · "+(done-right),false,()->start("Missed",0));
            if (marks>0) button(c,"Saved questions · "+marks,false,()->start("Saved",0));
            text(host.body,"Practise by station",18,INK,true);
            for (int n=1;n<=set.category.bundledStationCount;n++) {
                int station=n,total=0,completed=0;
                for (int i=0;i<items.length;i++) if (items[i].station==station) {
                    total++; if (selected(i)>=0) completed++;
                }
                if (total>0) button(host.body,"Station "+station+"   ·   "+completed+"/"+total+" answered",false,()->start("Station "+station,station));
            }
            gap(host.body,12);
            text(host.body,"Exam revision only. Check current guidance before prescribing.",14,MUTED,false);
        }
        void start(String mode,int station) {
            if (!allowed()) return;
            order.clear(); filter=mode;
            for (int i=0;i<items.length;i++) {
                if ("All".equals(mode) || (station>0 && items[i].station==station)
                        || ("New".equals(mode) && selected(i)<0)
                        || ("Saved".equals(mode) && marked(i))
                        || ("Missed".equals(mode) && selected(i)>=0 && selected(i)!=items[i].answer)) order.add(i);
            }
            int index="All".equals(mode)?order.indexOf(prefs.getInt("last",0)):0;
            if (order.isEmpty()) summary(); else draw(Math.max(0,index));
        }
        void draw(int pos) {
            if (!allowed()) return;
            int id=order.get(pos);
            if ("All".equals(filter)) prefs.edit().putInt("last",id).apply();
            Item item=items[id]; int chosen=selected(id);
            host.screen(set.category.tipsTitle()+" · MCQs");
            int view=host.generation;
            LinearLayout c=card(host.body);
            text(c,filter+"   ·   "+(pos+1)+" / "+order.size(),14,TEAL,true);
            bar(c,order.size(),pos+1); gap(c,14);
            text(c,item.stem,18,INK,true).setTextIsSelectable(false); gap(c,5);
            for (int i=0;i<4;i++) {
                int option=i;
                boolean correct=chosen>=0 && option==item.answer, wrong=option==chosen && !correct;
                String prefix=correct?"✓  ":wrong?"✕  ":"";
                Button b=button(c,prefix+(char)('A'+i)+"    "+item.options[i],false,()->{
                    if (chosen>=0 || !current(view) || selected(id)>=0) return;
                    prefs.edit().putInt("a"+id,option).apply(); draw(pos);
                });
                b.setTextIsSelectable(false);
                b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                b.setTextSize(16);
                if (chosen>=0) {
                    b.setOnClickListener(null); b.setClickable(false); b.setFocusable(false);
                    b.setTextColor(correct?TEAL:wrong?RED:INK);
                    b.setBackground(background(host,correct?MINT:wrong?PALE_RED:WHITE,12,correct?TEAL:wrong?RED:BORDER));
                }
            }
            if (chosen>=0) {
                gap(c,16);
                text(c,chosen==item.answer?"Correct":"Correct answer · "+(char)('A'+item.answer),17,chosen==item.answer?TEAL:RED,true);
                gap(c,6); text(c,item.explanation,16,INK,false).setTextIsSelectable(false); gap(c,8);
                text(c,item.topic+" · Station "+item.station+" · PDF p. "+item.page,14,MUTED,true);
                if (new ToacsPackStore(host).hasInstalledFiles(set.category))
                    button(c,"Open original page "+item.page,false,()->{
                        if (current(view)) host.openQuizSource(item.station,item.page);
                    });
                button(c,"Try again",false,()->{
                    if (!current(view)) return;
                    prefs.edit().remove("a"+id).apply(); draw(pos);
                });
            }
            TipsQuizExport.buttons(host,c,view,set,item,chosen>=0);
            LinearLayout controls=row(host); host.body.addView(controls,-1,-2);
            Button previous=button(controls,"Previous",false,()->{if (pos>0) draw(pos-1);});
            previous.setEnabled(pos>0); previous.setAlpha(pos>0?1f:0.45f);
            previous.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            controls.addView(new android.view.View(host),host.dp(8),1);
            boolean last=pos+1==order.size();
            Button next=button(controls,last?"Results":"Next",true,()->{if (last) summary(); else draw(pos+1);});
            next.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            button(host.body,marked(id)?"Remove from saved":"Save question",false,()->{
                if (!current(view)) return;
                prefs.edit().putBoolean("m"+id,!marked(id)).apply(); draw(pos);
            });
            button(host.body,"Score and stations",false,this::summary);
        }
    }
}
