package com.slashpromo.app;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Account/bank-scoped practice state. Question content and access checks belong to the caller. */
final class McqReviewState {
    static final String ALL="All", WRONG="Previous wrong", IMPORTANT="Important", NEW="Unanswered";
    static final int WHOLE_BANK=-1;
    interface Bank {
        int count();
        int groupCount();
        int group(int question);
        int answer(int question);
        int optionCount(int question);
    }
    static final class Session {
        final String id,mode;
        final int group;
        final List<Integer> order;
        final boolean replay;
        final Set<Integer> submitted=new HashSet<>(),pending=new HashSet<>();
        int position;
        boolean finished;
        Session(String id,String mode,int group,List<Integer> order,boolean replay) {
            this.id=id;this.mode=mode;this.group=group;this.order=new ArrayList<>(order);this.replay=replay;
        }
    }
    final SharedPreferences prefs;
    final Bank bank;
    final String prefix;
    McqReviewState(SharedPreferences prefs,Bank bank,String prefix) {
        if(prefix==null||prefix.isEmpty()||bank.count()<1||bank.groupCount()<1)throw new IllegalArgumentException();
        this.prefs=prefs;this.bank=bank;this.prefix=prefix;
    }
    private String key(String suffix){return prefix+suffix;}
    private boolean valid(int question){return question>=0&&question<bank.count();}
    private boolean validGroup(int group){return group>=WHOLE_BANK&&group<bank.groupCount();}
    private static boolean mode(String mode){return ALL.equals(mode)||WRONG.equals(mode)||IMPORTANT.equals(mode)||NEW.equals(mode);}
    int selected(int question) {
        if(!valid(question))return -1;
        int choice=prefs.getInt(key("answer."+question),-1);
        return choice>=0&&choice<bank.optionCount(question)?choice:-1;
    }
    boolean wrong(int question){return selected(question)>=0&&selected(question)!=bank.answer(question);}
    boolean important(int question){return valid(question)&&prefs.getBoolean(key("important."+question),false);}
    void toggleImportant(int question){if(valid(question))prefs.edit().putBoolean(key("important."+question),!important(question)).apply();}
    List<Integer> questions(int group,String mode) {
        List<Integer> result=new ArrayList<>();
        if(!validGroup(group)||!mode(mode))return result;
        for(int id=0;id<bank.count();id++) {
            if(group!=WHOLE_BANK&&bank.group(id)!=group)continue;
            if(ALL.equals(mode)||(WRONG.equals(mode)&&wrong(id))||(IMPORTANT.equals(mode)&&important(id))
                    ||(NEW.equals(mode)&&selected(id)<0))result.add(id);
        }
        return result;
    }
    Session begin(String mode,int group,boolean replayAll) {
        List<Integer> order=questions(group,mode);
        if(order.isEmpty())return null;
        Session session=new Session(UUID.randomUUID().toString(),mode,group,order,replayAll||WRONG.equals(mode)||IMPORTANT.equals(mode));
        if(ALL.equals(mode)&&!session.replay) {
            int first=order.get(0);
            for(int id:order)if(selected(id)<0){first=id;break;}
            int previous=prefs.getInt(key("last"),first);
            if(group!=WHOLE_BANK)previous=prefs.getInt(key("review.last.group."+group),previous);
            int position=order.indexOf(previous);
            session.position=position<0?order.indexOf(first):position;
        }
        save(session);return session;
    }
    Session restore() {
        try {
            String raw=prefs.getString(key("review.session.v1"),"");
            if(raw.isEmpty()||raw.length()>bank.count()*40+2048)return null;
            JSONObject json=new JSONObject(raw);
            if(json.getInt("version")!=1)return null;
            String id=json.getString("id"),mode=json.getString("mode");int group=json.getInt("group");
            if(!id.matches("[a-f0-9-]{36}")||!mode(mode)||!validGroup(group))return null;
            JSONArray stored=json.getJSONArray("order");
            if(stored.length()==0||stored.length()>bank.count())return null;
            List<Integer> order=new ArrayList<>();Set<Integer> seen=new HashSet<>();
            for(int n=0;n<stored.length();n++) {
                int question=stored.getInt(n);
                if(!valid(question)||!seen.add(question)||(group!=WHOLE_BANK&&bank.group(question)!=group))return null;
                order.add(question);
            }
            Session session=new Session(id,mode,group,order,json.optBoolean("replay")||WRONG.equals(mode)||IMPORTANT.equals(mode));
            session.position=json.getInt("position");
            if(session.position<0||session.position>=order.size())return null;
            session.finished=json.optBoolean("finished");
            readSubset(json.optJSONArray("submitted"),seen,session.submitted);
            readSubset(json.optJSONArray("pending"),seen,session.pending);
            return session;
        }catch(Exception malformed){return null;}
    }
    private static void readSubset(JSONArray array,Set<Integer> allowed,Set<Integer> result)throws Exception {
        if(array==null)return;
        if(array.length()>allowed.size())throw new IllegalArgumentException();
        for(int n=0;n<array.length();n++) {
            int id=array.getInt(n);if(!allowed.contains(id)||!result.add(id))throw new IllegalArgumentException();
        }
    }
    int visibleAnswer(Session session,int question) {
        if(!session.order.contains(question)||session.pending.contains(question)
                ||(session.replay&&!session.submitted.contains(question)))return -1;
        return selected(question);
    }
    boolean answer(Session session,int question,int choice) {
        if(!valid(question)||!session.order.contains(question)||choice<0||choice>=bank.optionCount(question)
                ||visibleAnswer(session,question)>=0)return false;
        session.submitted.add(question);session.pending.remove(question);session.finished=false;
        write(session,prefs.edit().putInt(key("answer."+question),choice));return true;
    }
    void retry(Session session,int question) {
        if(!session.order.contains(question))return;
        session.pending.add(question);session.submitted.remove(question);session.finished=false;save(session);
    }
    void visit(Session session,int position) {
        if(position<0||position>=session.order.size())return;
        session.position=position;session.finished=false;
        SharedPreferences.Editor edit=prefs.edit();
        if(ALL.equals(session.mode)) {
            int id=session.order.get(position);
            if(session.group==WHOLE_BANK)edit.putInt(key("last"),id);
            edit.putInt(key("review.last.group."+bank.group(id)),id);
        }
        write(session,edit);
    }
    int unanswered(Session session,List<Integer> ids){int count=0;for(int id:ids)if(visibleAnswer(session,id)<0)count++;return count;}
    List<Integer> sessionQuestions(Session session,int group) {
        List<Integer> result=new ArrayList<>();
        for(int id:session.order)if(group==WHOLE_BANK||bank.group(id)==group)result.add(id);
        return result;
    }
    void finish(Session session){session.finished=true;save(session);}
    void save(Session session){write(session,prefs.edit());}
    private void write(Session session,SharedPreferences.Editor edit) {
        if(QuizRevisionSource.MODE.equals(session.mode)){edit.apply();return;}
        try {
            JSONObject json=new JSONObject().put("version",1).put("id",session.id).put("mode",session.mode)
                    .put("group",session.group).put("order",new JSONArray(session.order)).put("replay",session.replay)
                    .put("position",session.position).put("submitted",new JSONArray(session.submitted))
                    .put("pending",new JSONArray(session.pending)).put("finished",session.finished);
            edit.putString(key("review.session.v1"),json.toString()).apply();
        }catch(org.json.JSONException impossible){throw new IllegalStateException(impossible);}
    }
}
