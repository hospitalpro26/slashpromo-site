package com.slashpromo.app;

import android.content.SharedPreferences;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only the active queue changes when practice starts. The last submitted pick and
 * the member's original bookmark are retained independently for each question. */
final class MrcpReview {
    static final int PER_SET=10, SETS=MrcpBank.COUNT/PER_SET;
    static final String ALL="all", WRONG="wrong", IMPORTANT="saved", NEW="new",
            IMAGES="images", TOPIC="topic", REPLAY="replay", LEGACY="legacy";
    final List<MrcpBank.Question> questions;
    final JSONObject sources;
    final int imageCount;
    private final SharedPreferences prefs;
    private static final String MODE="practice.mode", SET="practice.set", SUMMARY="practice.summary",
            PENDING="practice.pending", BANK_LAST="practice.bank.last", SET_LAST="practice.set.last.";
    static final class Session {
        final String mode;
        final int set;
        final List<Integer> queue;
        final Set<String> submitted=new HashSet<>(),pending=new HashSet<>();
        int position,summary; // 0 = question, -1 = final results, positive = results at a set boundary
        Session(String mode,int set,List<Integer> queue) {
            this.mode=mode;this.set=set;this.queue=Collections.unmodifiableList(new ArrayList<>(queue));
        }
        int id(){return queue.get(position);}
        boolean fresh(){return QuizRevisionSource.MODE.equals(mode)||WRONG.equals(mode)||IMPORTANT.equals(mode)||REPLAY.equals(mode);}
        boolean boundary(){
            return set==0&&(ALL.equals(mode)||REPLAY.equals(mode))&&position+1<queue.size()
                    &&setOf(id())!=setOf(queue.get(position+1));
        }
    }
    MrcpReview(SharedPreferences prefs,MrcpBank bank){this(prefs,bank.questions,bank.sources);}
    MrcpReview(SharedPreferences prefs,List<MrcpBank.Question> questions,JSONObject sources) {
        if(questions.size()!=MrcpBank.COUNT)throw new IllegalArgumentException("Incomplete question bank");
        this.prefs=prefs;this.questions=questions;this.sources=sources;
        int figures=0;
        for(MrcpBank.Question q:questions)if(q.figure!=null)figures++;
        this.imageCount=figures;
    }
    static int setOf(int id){return id/PER_SET+1;}
    int chosen(int id) {
        int choice=prefs.getInt("pick."+id,-1);
        return choice>=0&&choice<5?choice:-1;
    }
    boolean wrong(int id){int a=chosen(id);return a>=0&&a!=questions.get(id).answer;}
    boolean marked(int id){return prefs.getBoolean("flag."+id,false);}
    void toggle(int id){prefs.edit().putBoolean("flag."+id,!marked(id)).apply();}
    List<Integer> select(String mode,int set,String topic) {
        List<Integer> ids=new ArrayList<>();
        if(set<0||set>SETS)return ids;
        for(int i=set==0?0:(set-1)*PER_SET;i<(set==0?questions.size():set*PER_SET);i++) {
            MrcpBank.Question q=questions.get(i);
            if(ALL.equals(mode)||REPLAY.equals(mode)||WRONG.equals(mode)&&wrong(i)
                    ||IMPORTANT.equals(mode)&&marked(i)||NEW.equals(mode)&&chosen(i)<0
                    ||TOPIC.equals(mode)&&q.topic.equals(topic)||IMAGES.equals(mode)&&q.figure!=null)ids.add(i);
        }
        return ids;
    }
    Session begin(String mode,int set,String topic) {
        List<Integer> ids=select(mode,set,topic);
        if(ids.isEmpty())return null;
        if(NEW.equals(mode)||WRONG.equals(mode))Collections.shuffle(ids);
        Session s=new Session(mode,set,ids);
        // Older releases stored one "last" for every mode. Keep the ordinary
        // all-question position even if the first post-update action is a retry.
        if(!prefs.contains(BANK_LAST)&&prefs.contains("last")) {
            Session prior=restore();
            if(prior==null||ALL.equals(prior.mode)&&prior.set==0)
                prefs.edit().putInt(BANK_LAST,prefs.getInt("last",0)).apply();
        }
        if(ALL.equals(mode)) {
            int bankLast=prefs.getInt(BANK_LAST,0);
            int last=set==0?bankLast:prefs.getInt(SET_LAST+set,bankLast);
            s.position=Math.max(0,ids.indexOf(last));
        }
        persist(s,prefs.edit());
        return s;
    }
    Session retryMistakes(Session previous) {
        List<Integer> wrong=new ArrayList<>();
        for(int id:results(previous))if(visible(previous,id)>=0&&wrong(id))wrong.add(id);
        if(wrong.isEmpty())return null;
        int set=previous.summary>0?previous.summary:previous.set;
        Session s=new Session(WRONG,set,wrong);
        persist(s,prefs.edit());
        return s;
    }
    Session restore() {
        try {
            String raw=prefs.getString("queue","");
            if(raw.isEmpty()||raw.length()>4096)return null;
            JSONArray stored=new JSONArray(raw);
            if(stored.length()<1||stored.length()>questions.size())return null;
            int set=prefs.getInt(SET,0);
            if(set<0||set>SETS)return null;
            List<Integer> ids=new ArrayList<>();
            Set<String> valid=new HashSet<>();
            boolean ordered=stored.length()==questions.size();
            for(int i=0;i<stored.length();i++) {
                int id=stored.getInt(i);
                if(id<0||id>=questions.size()||!valid.add(String.valueOf(id))||set!=0&&setOf(id)!=set)return null;
                if(i!=id)ordered=false;
                ids.add(id);
            }
            String mode=prefs.getString(MODE,prefs.getBoolean("review",false)?WRONG:ordered?ALL:LEGACY);
            if(!Arrays.asList(ALL,WRONG,IMPORTANT,NEW,TOPIC,IMAGES,REPLAY,LEGACY).contains(mode))return null;
            Session s=new Session(mode,set,ids);
            s.position=ids.indexOf(prefs.getInt("last",-1));
            if(s.position<0)return null;
            s.submitted.addAll(prefs.getStringSet("retried",Collections.emptySet()));
            s.pending.addAll(prefs.getStringSet(PENDING,Collections.emptySet()));
            if(!valid.containsAll(s.submitted)||!valid.containsAll(s.pending))return null;
            s.summary=prefs.getInt(SUMMARY,0);
            if(s.summary< -1||s.summary>0&&(!s.boundary()||s.summary!=setOf(s.id())))return null;
            return s;
        } catch(org.json.JSONException|ClassCastException bad){return null;}
    }
    int visible(Session s,int id) {
        String key=String.valueOf(id);
        if(s.pending.contains(key)||s.fresh()&&!s.submitted.contains(key))return -1;
        return chosen(id);
    }
    void visit(Session s,int position) {
        if(position<0||position>=s.queue.size())return;
        s.position=position;s.summary=0;persist(s,prefs.edit());
    }
    void retry(Session s) {
        String key=String.valueOf(s.id());
        s.pending.add(key);s.submitted.remove(key);s.summary=0;persist(s,prefs.edit());
    }
    boolean submit(Session s,int choice) {
        int id=s.id();
        if(choice<0||choice>=5||s.summary!=0||visible(s,id)>=0)return false;
        String key=String.valueOf(id);
        s.submitted.add(key);s.pending.remove(key);
        persist(s,prefs.edit().putInt("pick."+id,choice));
        return true;
    }
    void finish(Session s,boolean boundary) {
        s.summary=boundary&&s.boundary()?setOf(s.id()):-1;persist(s,prefs.edit());
    }
    List<Integer> results(Session s) {
        if(s.summary<=0)return s.queue;
        List<Integer> ids=new ArrayList<>();
        for(int id:s.queue)if(setOf(id)==s.summary)ids.add(id);
        return ids;
    }
    private void persist(Session s, SharedPreferences.Editor edit) {
        if(QuizRevisionSource.MODE.equals(s.mode)){edit.apply();return;}
        if(ALL.equals(s.mode)) {
            if(s.set==0)edit.putInt(BANK_LAST,s.id());
            edit.putInt(SET_LAST+setOf(s.id()),s.id());
        }
        edit.putString(MODE,s.mode).putInt(SET,s.set).putInt(SUMMARY,s.summary)
            .putString("queue",new JSONArray(s.queue).toString()).putInt("last",s.id())
            .putBoolean("review",s.fresh()).putStringSet("retried",new HashSet<>(s.submitted))
            .putStringSet(PENDING,new HashSet<>(s.pending)).apply();
    }
}
