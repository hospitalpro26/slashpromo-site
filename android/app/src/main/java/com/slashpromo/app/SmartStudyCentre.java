package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import static com.slashpromo.app.OwnerUi.*;

/** Personal-device study workspace. Exam content and history remain in their
 *  permission-aware readers. No exam title or text is written to this deck. */
final class SmartStudyCentre {
    private static final int PAGE = 16;
    private final LibraryActivity host;
    private final Runnable home;
    private final SharedPreferences prefs;
    private PersonalDeck deck;
    private String snapshot;
    private String filter;
    private int offset;

    SmartStudyCentre(LibraryActivity host, Runnable home) {
        this.host = host;
        this.home = home;
        prefs = host.getPreferences(0);
    }
    private int d(int n) { return dp(host, n); }
    private void notice(String message) { Toast.makeText(host, message, Toast.LENGTH_LONG).show(); }
    private boolean load() {
        try {
            snapshot = prefs.getString(PersonalDeck.KEY, "[]");
            deck = new PersonalDeck(snapshot);
            return true;
        } catch (JSONException | ClassCastException invalid) {
            notice("Saved cards could not be read. Nothing was changed.");
            return false;
        }
    }
    /** Re-read before a mutation so a stale dialog or second activity cannot
     *  overwrite another change. Never replace unreadable data with an empty deck. */
    private interface Change { void apply(PersonalDeck next) throws JSONException; }
    private boolean save(Change change) {
        if (host.isFinishing() || host.isDestroyed() || !AppLock.get(host).open()) return false;
        synchronized (prefs) {
            try {
                if (!snapshot.equals(prefs.getString(PersonalDeck.KEY, "[]"))) {
                    notice("The deck changed. Reopen Flashcards and try again.");
                    return false;
                }
                PersonalDeck next = new PersonalDeck(snapshot);
                change.apply(next);
                String encoded = next.encode();
                if (encoded == null) throw new JSONException("Unable to encode cards");
                if (next.size() == 0) prefs.edit().remove(PersonalDeck.KEY).apply();
                else prefs.edit().putString(PersonalDeck.KEY, encoded).apply();
                snapshot = encoded; deck = next;
                return true;
            } catch (JSONException | ClassCastException invalid) {
                notice("Unable to save. Your existing cards are unchanged.");
                return false;
            }
        }
    }

    private void link(LinearLayout parent, String title, String detail, String iconName, Runnable open) {
        LinearLayout item = row(host);
        item.setPadding(d(12),d(12),d(12),d(12));
        item.addView(icon(host, iconName, TEAL, MINT), d(40), d(40));
        LinearLayout copy = column(host);
        copy.setPadding(d(10),0,d(6),0);
        item.addView(copy, new LinearLayout.LayoutParams(0,-2,1));
        text(copy,title,16,INK,true);
        gap(copy,3); text(copy,detail,13,MUTED,false);
        item.addView(icon(host,"chevron",MUTED,WHITE),d(20),d(20));
        clickable(item,WHITE,14,BORDER,open);
        parent.addView(item,-1,-2); gap(parent,8);
    }

    private String dueText(long stamp) {
        if (stamp <= System.currentTimeMillis()) return "Due now";
        return "Due " + android.text.format.DateUtils.getRelativeTimeSpanString(
                stamp,System.currentTimeMillis(),android.text.format.DateUtils.MINUTE_IN_MILLIS);
    }
    private void summary(LinearLayout body, String topic, Runnable back) {
        long now = System.currentTimeMillis();
        List<Integer> cards = deck.matching(topic,false,now);
        List<Integer> due = deck.matching(topic,true,now);
        int seen = 0;
        for (int i : cards) if (deck.reviews(i)>0) seen++;
        LinearLayout hero = card(body);
        GradientDrawable paint = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff163854,0xff086d72});
        paint.setCornerRadius(d(18)); hero.setBackground(paint);
        text(hero,topic == null ? "PERSONAL FLASHCARDS" : topicName(topic),13,0xffbff7ea,true);
        gap(hero,6);
        text(hero,cards.isEmpty() ? "Create your first card" :
                due.isEmpty() ? "All caught up" : due.size() + " due now",24,WHITE,true);
        gap(hero,6);
        String detail = cards.isEmpty() ? "Add a question and answer, then review them offline."
                : seen+" of "+cards.size()+" reviewed  ·  "+(cards.size()-seen)+" new";
        text(hero,detail,14,0xffebf5fc,false);
        if (!due.isEmpty()) {
            button(hero,"Review due cards",false,()->review(due,0,back));
        } else if (!cards.isEmpty()) {
            gap(hero,5); text(hero,dueText(deck.due(cards.get(0))),14,WHITE,false);
            // A due time may pass while the screen is open.
            button(hero,"Check again",false,back);
        }
        button(hero,"Create flashcard",true,()->editor(-1,"",back));
    }

    void open() {
        filter=null; offset=0;
        LinearLayout body=host.studyCentrePage("Smart Study Centre","Library",home);
        if (load()) {
            summary(body,null,this::open);
            link(body,"Browse flashcards","Filter by topic, edit or practise any card","book",this::browse);
        }
        gap(body,6); label(body,"SMART REVISION"); gap(body,8);
        link(body,"Today’s revision","Due questions and clinical prompts","refresh",()->revision("today"));
        link(body,"Weakest topics","Review topics with repeated mistakes","check",()->revision("weak"));
        if (ExamPolicy.allowed(host, VivaExaminerActivity.SECTION)) {
            link(body, "Viva revision", "Revisit missed points in your oral cases", "refresh", () -> {
                if (host.isFinishing() || host.isDestroyed() || !AppLock.get(host).open()) return;
                if (!ExamPolicy.allowed(host, VivaExaminerActivity.SECTION)) {
                    notice("Clinical Cases access is required for viva revision.");
                    open();
                    return;
                }
                host.startActivity(AppLock.entry(new Intent(host, VivaExaminerActivity.class)
                        .putExtra(VivaExaminerActivity.REVIEW, true)));
            });
        }
        gap(body,6); label(body,"CONNECTED MEDICAL TOPICS"); gap(body,8);
        LinearLayout explore=card(body);
        EditText topic=field(explore,"Topic or condition","",PersonalDeck.TOPIC,true);
        button(explore,"Find related material",true,()->{
            String value=topic.getText().toString().trim();
            if (!hasWords(value)) { topic.setError("Enter a medical topic"); return; }
            host.searchStudyTopic(value,this::open);
        });
        text(body,"Cards are stored in this device’s personal library. Anyone who unlocks it can read them.",13,MUTED,false);
    }

    private void revision(String mode) {
        host.startActivity(new Intent(host, RevisionActivity.class).putExtra("study.mode",mode));
    }
    private static boolean hasWords(String text) {
        return !text.replaceAll("[^\\p{L}\\p{N}]+","").isEmpty();
    }
    private static String topicName(String name) { return name.isEmpty() ? "Untagged" : name; }
    private void chooseTopic() {
        List<String> names=new ArrayList<>(deck.topics());
        String[] labels=new String[names.size()+1];
        labels[0]="All topics";
        for(int i=0;i<names.size();i++)labels[i+1]=topicName(names.get(i));
        new AlertDialog.Builder(host).setTitle("Filter by topic")
                .setItems(labels,(d,i)->{ filter=i==0?null:names.get(i-1); offset=0; browse(); })
                .setNegativeButton("Cancel",null).show();
    }

    void browse() {
        LinearLayout body=host.studyCentrePage("Offline flashcards","Smart Study Centre",this::open);
        if (!load()) return;
        if (filter!=null && !deck.topics().contains(filter)) filter=null;
        long now=System.currentTimeMillis();
        List<Integer> all=deck.matching(filter,false,now);
        if (deck.size()>0) {
            button(body, filter==null ? "Filter by topic" : "Topic · "+topicName(filter),false,this::chooseTopic);
            gap(body,10);
        }
        summary(body,filter,this::browse);
        if (filter!=null && hasWords(filter))
            button(body,"Find related material",false,()->host.searchStudyTopic(filter,this::browse));
        offset=Math.max(0,Math.min(offset,Math.max(0,(all.size()-1)/PAGE)*PAGE));
        int end=Math.min(offset+PAGE,all.size());
        if (all.size()>PAGE) {
            text(body,(offset+1)+"–"+end+" of "+all.size(),14,MUTED,true);
            if (offset>0) button(body,"Previous cards",false,()->{offset-=PAGE; browse();});
        }
        gap(body,8);
        for(int pos=offset;pos<end;pos++){
            final int id=all.get(pos);
            LinearLayout item=card(body);
            clickable(item,WHITE,16,BORDER,()->review(java.util.Collections.singletonList(id),0,this::browse));
            text(item,topicName(deck.topic(id))+"  ·  "+(deck.reviews(id)==0?"New":dueText(deck.due(id))),
                    13,deck.due(id)<=now?TEAL:MUTED,true);
            gap(item,6);
            TextView prompt=text(item,deck.question(id),17,INK,true);
            prompt.setMaxLines(3);prompt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if (end<all.size()) button(body,"Next cards",false,()->{offset+=PAGE; browse();});
        text(body,"Saved on this device and included in your private library backup.",13,MUTED,false);
    }

    private void review(List<Integer> queue,int position,Runnable back) {
        int id=queue.get(position);
        LinearLayout body=host.studyCentrePage("Review flashcards","Study",back);
        String tag=deck.topic(id);
        LinearLayout face=card(body);
        text(face,"Card "+(position+1)+" of "+queue.size()+"  ·  "+topicName(tag),14,TEAL,true);
        gap(face,12);
        text(face,deck.question(id),21,NAVY,true);
        LinearLayout reveal=column(host);
        face.addView(reveal,-1,-2);
        button(reveal,"Reveal answer",true,()->{
            reveal.removeAllViews();
            gap(reveal,18); label(reveal,"ANSWER"); gap(reveal,6);
            text(reveal,deck.answer(id),18,INK,false);
            gap(reveal,16); label(reveal,"REVIEW AGAIN IN");
            LinearLayout pair=null;
            for (PersonalDeck.Rating rating:PersonalDeck.Rating.values()) {
                if (rating.ordinal()%2==0) {
                    pair=row(host); reveal.addView(pair,-1,-2); gap(reveal,8);
                } else pair.addView(new View(host),d(8),1);
                final int[] ink={RED,AMBER,TEAL,BLUE};
                final int[] fill={PALE_RED,PALE_AMBER,MINT,PALE_BLUE};
                TextView choice=text(host,rating.label+"\n"+deck.plan(id,rating).interval(),15,ink[rating.ordinal()],true);
                choice.setGravity(Gravity.CENTER); choice.setPadding(d(6),d(11),d(6),d(11));
                pair.addView(choice,new LinearLayout.LayoutParams(0,-2,1));
                clickable(choice,fill[rating.ordinal()],12,0,()->{
                    if (choice.getRootView() != host.getWindow().getDecorView().getRootView()) return;
                    long now=System.currentTimeMillis();
                    if (!save(next->next.rate(id,rating,now))) return;
                    if (position+1<queue.size()) review(queue,position+1,back);
                    else { notice(dueText(deck.due(id))); back.run(); }
                });
            }
        });
        if (hasWords(tag)) button(body,"Find related material · "+tag,false,
                ()->host.searchStudyTopic(tag,()->review(queue,position,back)));
        button(body,"Edit card",false,()->editor(id,"",back));
        button(body,"Delete card",false,()->new AlertDialog.Builder(host)
                .setTitle("Delete this flashcard?").setMessage("Its review history will also be removed.")
                .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                    if (save(next->next.remove(id))) back.run();
                }).show()).setTextColor(RED);
    }

    private EditText field(LinearLayout parent,String name,String value,int max,boolean single) {
        text(parent,name,14,NAVY,true);
        EditText field=new EditText(host);
        field.setHint(name); field.setSaveEnabled(false);
        field.setSingleLine(single);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|
                (single?0:InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        if (!single) { field.setMinLines(2); field.setGravity(Gravity.TOP); }
        field.setText(value);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        styleField(field);parent.addView(field);
        return field;
    }
    void fromNote(String note) {
        if (note.trim().isEmpty() || note.length()>PersonalDeck.ANSWER) {
            notice("Select up to 8,000 characters of your note for the answer.");
            return;
        }
        if (load()) editor(-1,note,()->notice("Flashcard saved on this device"));
    }
    private void editor(int id,String seed,Runnable after) {
        ScrollView scroll=new ScrollView(host);
        LinearLayout form=column(host); scroll.addView(form);
        form.setPadding(d(20),d(14),d(20),d(8));
        EditText tag=field(form,"Topic (optional)",id>=0?deck.topic(id):filter==null?"":filter,
                PersonalDeck.TOPIC,true);
        EditText front=field(form,"Question",id>=0?deck.question(id):"",PersonalDeck.QUESTION,false);
        EditText answer=field(form,"Answer",id>=0?deck.answer(id):seed,PersonalDeck.ANSWER,false);
        text(form,"This card will be visible to anyone who unlocks the personal library.",13,MUTED,false);
        AlertDialog editor=new AlertDialog.Builder(host).setTitle(id<0?"New flashcard":"Edit flashcard")
                .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null).create();
        editor.setOnShowListener(x->editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String q=front.getText().toString().trim(),a=answer.getText().toString().trim();
            String topic=tag.getText().toString().trim();
            if(q.isEmpty()){front.setError("Enter a question");front.requestFocus();return;}
            if(a.isEmpty()){answer.setError("Enter an answer");answer.requestFocus();return;}
            if(!topic.isEmpty()&&!hasWords(topic)){tag.setError("Enter a topic or leave blank");return;}
            if (save(next->next.save(id,q,a,topic))) {
                if (filter!=null) filter=topic;
                editor.dismiss(); after.run();
            }
        }));
        editor.show();
    }
}
