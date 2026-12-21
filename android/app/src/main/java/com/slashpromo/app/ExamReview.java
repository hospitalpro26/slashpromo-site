package com.slashpromo.app;

import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/** Practice state for downloaded MCQs and multi-select challenges. Store only IDs
 * and answer indexes. Never persist the question text or shuffled positions. */
final class ExamReview {
    static final String ALL="all", WRONG="wrong", IMPORTANT="important", NEW="unanswered", MIX="mix", ONE="one";
    private static final String ROOT="offlineStudy.practice.";
    private static final String OWNER=ROOT+"legacyOwner";
    private final SharedPreferences prefs;
    final String account;
    private final boolean legacy;
    private final String prefix;

    ExamReview(SharedPreferences prefs,String account) {this(prefs,account,true);}

    // A cross-section scan must not assign legacy device history to an account.
    ExamReview(SharedPreferences prefs,String account,boolean claimLegacy) {
        if (account==null || account.isEmpty()) throw new IllegalArgumentException();
        this.prefs=prefs;
        this.account=account;
        prefix=ROOT+account+".";
        // Old builds stored the entire library locally without a member key.
        // Keep legacy flags available to the first member using this library.
        if (claimLegacy && !prefs.contains(OWNER)) prefs.edit().putString(OWNER,account).apply();
        legacy=account.equals(prefs.getString(OWNER,""));
    }

    String resume(String section,String field,String fallback) {
        return prefs.getString(prefix+section+".resume."+field,
                legacy ? prefs.getString("offlineStudy."+section+".resume."+field,fallback) : fallback);
    }

    void remember(ToacsCategory category,String id,String mode) {
        if (category==ToacsCategory.CRITERIA) return;
        String key=prefix+(category.isHepatology()?"hep":"tb")+".resume.";
        prefs.edit().putString(key+"category",category.id).putString(key+"id",id)
                .putString(key+"mode",mode).apply();
    }

    boolean marked(String id) {
        return prefs.getBoolean(prefix+"mark."+id,legacy && prefs.getStringSet(
                "offlineStudy.toacsSaved",Collections.emptySet()).contains(id));
    }

    void toggle(String id) {prefs.edit().putBoolean(prefix+"mark."+id,!marked(id)).apply();}

    // Unscored TB card self-assessments are separate from challenge results.
    int recall(ToacsCategory category,String id) {
        int rating=prefs.getInt(prefix+"recall."+category.id+"."+id,RevisionItem.UNANSWERED);
        return rating==RevisionItem.REVISE || rating==RevisionItem.RECALLED ? rating : RevisionItem.UNANSWERED;
    }

    void assess(android.content.Context context,ToacsCategory category,String id,int rating) {
        if(!QuizRevisionSource.revealCard(category) || id.isEmpty())return;
        String pref=prefix+"recall."+category.id+"."+id;
        String key=QuizRevisionSource.exam(category,id);
        if(rating==RevisionItem.UNANSWERED){
            prefs.edit().remove(pref).apply();
            RevisionSchedule.clear(context,account,key);
        }else if(rating==RevisionItem.REVISE || rating==RevisionItem.RECALLED){
            RevisionSchedule.record(context,account,key,rating==RevisionItem.RECALLED,
                    recall(category,id)==RevisionItem.REVISE);
            prefs.edit().putInt(pref,rating).apply();
        }
    }

    int result(ToacsCategory category,String id) {
        String key="offlineStudy."+(category.isHepatology()?"hep":"tb")+".result."+id;
        int score=prefs.getInt(prefix+"result."+category.id+"."+id,legacy?prefs.getInt(key,-1):-1);
        return score==0 || score==1 ? score : -1;
    }

    final class Bank {
        final ToacsCategory category;
        final boolean games;
        final List<JSONObject> cards=new ArrayList<>();
        final Map<String,JSONObject> byId=new LinkedHashMap<>();
        private final String key;

        Bank(ToacsCategory category,List<JSONObject> source,boolean games,String scope) {
            this.category=category;
            this.games=games;
            key=prefix+category.id+(games?".games.":".mcqs.")+scope+".";
            for (JSONObject card:source) {
                JSONArray items=options(card);
                if (items==null || items.length()==0) continue;
                String id=card.optString("id");
                if (id.isEmpty() || byId.put(id,card)!=null) throw new IllegalArgumentException("Invalid practice item");
                cards.add(card);
            }
        }

        JSONArray options(JSONObject card) {return card.optJSONArray(games?"challenge":"options");}

        List<String> select(String mode) {
            List<String> ids=new ArrayList<>();
            for (String id:byId.keySet()) {
                if (ALL.equals(mode) || MIX.equals(mode) || IMPORTANT.equals(mode) && marked(id)
                        || WRONG.equals(mode) && result(category,id)==0
                        || NEW.equals(mode) && result(category,id)<0) ids.add(id);
            }
            return ids;
        }

        final class Session {
            final String mode;
            final List<String> queue;
            final Set<String> answered=new HashSet<>();
            int index;
            boolean finished;
            Session(String mode,List<String> queue){this.mode=mode;this.queue=queue;}
            String id(){return queue.get(index);}
            void save(){
                if(QuizRevisionSource.MODE.equals(mode))return;
                JSONObject state=new JSONObject();
                try {
                    state.put("ids",new JSONArray(queue)).put("index",index).put("finished",finished)
                            .put("answered",new JSONArray(answered));
                } catch(JSONException impossible){throw new IllegalStateException(impossible);}
                prefs.edit().putString(key+"last",mode).putString(key+"session."+mode,state.toString()).apply();
            }
            void retry(){answered.remove(id());save();}
            void submit(List<JSONObject> selected) {
                JSONObject card=byId.get(id());
                JSONArray choices=options(card);
                if (selected.isEmpty() || !games && selected.size()!=1) throw new IllegalArgumentException();
                JSONArray picked=new JSONArray();
                boolean right=true;
                for (int i=0;i<choices.length();i++) {
                    JSONObject choice=choices.optJSONObject(i);
                    boolean checked=selected.contains(choice);
                    if (checked) picked.put(i);
                    if (choice.optBoolean("correct")!=checked) right=false;
                }
                if (picked.length()!=selected.size()) throw new IllegalArgumentException();
                prefs.edit().putInt(prefix+"result."+category.id+"."+id(),right?1:0)
                        .putString(keyForPick(id()),fingerprint(choices)+picked).apply();
                answered.add(id());save();
            }
        }

        private String keyForPick(String id){return prefix+"pick."+category.id+"."+id;}
        private String fingerprint(JSONArray choices){
            // Do not attribute a stored index to a different option after a pack update.
            return choices.toString().hashCode()+"/";
        }
        String selection(String id,boolean correct) {
            JSONArray choices=options(byId.get(id));
            JSONArray indices=null;
            if (!correct) {
                String saved=prefs.getString(keyForPick(id),"");
                String stamp=fingerprint(choices);
                if (!saved.startsWith(stamp)) return "Not recorded for this version";
                try {indices=new JSONArray(saved.substring(stamp.length()));}
                catch(JSONException invalid){return "Not recorded for this version";}
            }
            List<String> labels=new ArrayList<>();
            for (int i=0;i<choices.length();i++) {
                JSONObject option=choices.optJSONObject(i);
                boolean include=correct && option.optBoolean("correct");
                if (!correct) for (int j=0;j<indices.length();j++) if (indices.optInt(j,-1)==i) include=true;
                if (include) labels.add(option.optString("text"));
            }
            return labels.isEmpty()?"Not recorded for this version":android.text.TextUtils.join("\n• ",labels);
        }

        String latest(){return prefs.getString(key+"last","");}
        Session restore(String mode) {
            if (!Arrays.asList(ALL,WRONG,IMPORTANT,NEW,MIX,ONE).contains(mode)) return null;
            try {
                JSONObject state=new JSONObject(prefs.getString(key+"session."+mode,""));
                JSONArray ids=state.getJSONArray("ids"),done=state.getJSONArray("answered");
                if (ids.length()==0 || ids.length()>cards.size()) return null;
                List<String> queue=new ArrayList<>();
                for (int i=0;i<ids.length();i++) {
                    String id=ids.getString(i);
                    if (!byId.containsKey(id) || queue.contains(id)) return null;
                    queue.add(id);
                }
                if (ALL.equals(mode) && !queue.equals(select(ALL))) return null;
                if (ONE.equals(mode) && queue.size()!=1) return null;
                Session s=new Session(mode,queue);
                s.index=state.getInt("index");
                if (s.index<0 || s.index>=queue.size()) return null;
                s.finished=state.getBoolean("finished");
                for (int i=0;i<done.length();i++) {
                    String id=done.getString(i);
                    if (!queue.contains(id) || result(category,id)<0) return null;
                    s.answered.add(id);
                }
                return s;
            } catch(JSONException malformed){return null;}
        }

        Session begin(String mode,String startId) {
            List<String> queue=select(mode);
            if(ONE.equals(mode)&&byId.containsKey(startId))queue.add(startId);
            if(queue.isEmpty())return null;
            if(MIX.equals(mode))Collections.shuffle(queue);
            Session s=new Session(mode,queue);
            if(startId!=null)s.index=Math.max(0,queue.indexOf(startId));
            s.save();return s;
        }
    }
}
