package com.slashpromo.app;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Review state shares the existing account/bank preferences; legacy answers and marks are retained. */
final class TipsQuizReview {
    static final String ALL="All", WRONG="Previous wrong", IMPORTANT="Important", NEW="Unanswered";
    private static final String SESSION="review.session.v1";
    final SharedPreferences prefs;
    final TipsQuizBank.Item[] items;

    static final class Session {
        final String mode;
        final int station;
        final List<Integer> order;
        final boolean replay;
        final Set<Integer> submitted=new HashSet<>(), pending=new HashSet<>();
        int position;
        boolean finished;
        Session(String mode,int station,List<Integer> order,boolean replay) {
            this.mode=mode;this.station=station;this.order=new ArrayList<>(order);this.replay=replay;
        }
    }

    TipsQuizReview(SharedPreferences prefs,TipsQuizBank.Item[] items) { this.prefs=prefs;this.items=items; }
    int selected(int id) {
        int value=prefs.getInt("a"+id,-1);
        return value>=0 && value<items[id].options.length?value:-1;
    }
    boolean wrong(int id) { return selected(id)>=0 && selected(id)!=items[id].answer; }
    boolean important(int id) { return prefs.getBoolean("m"+id,false); }
    void toggleImportant(int id) { prefs.edit().putBoolean("m"+id,!important(id)).apply(); }
    List<Integer> questions(int station,String mode) {
        List<Integer> out=new ArrayList<>();
        for(int i=0;i<items.length;i++) {
            if(station>0 && items[i].station!=station) continue;
            if(ALL.equals(mode) || (WRONG.equals(mode)&&wrong(i))
                    || (IMPORTANT.equals(mode)&&important(i)) || (NEW.equals(mode)&&selected(i)<0)) out.add(i);
        }
        return out;
    }
    Session begin(String mode,int station,boolean replayAll) {
        List<Integer> order=questions(station,mode);
        if(order.isEmpty()) return null;
        Session session=new Session(mode,station,order,replayAll||WRONG.equals(mode)||IMPORTANT.equals(mode));
        if(ALL.equals(mode) && !session.replay) {
            int previous=prefs.getInt(station==0?"last":"review.last.station."+station,order.get(0));
            session.position=Math.max(0,order.indexOf(previous));
        }
        save(session);return session;
    }
    Session restore() {
        try {
            String raw=prefs.getString(SESSION,"");
            if(raw.isEmpty() || raw.length()>items.length*40+1024) return null;
            JSONObject json=new JSONObject(raw);
            if(json.getInt("version")!=1) return null;
            String mode=json.getString("mode");
            if(!ALL.equals(mode)&&!WRONG.equals(mode)&&!IMPORTANT.equals(mode)&&!NEW.equals(mode)) return null;
            int station=json.getInt("station");
            if(station<0) return null;
            JSONArray ids=json.getJSONArray("order");
            if(ids.length()==0 || ids.length()>items.length) return null;
            List<Integer> order=new ArrayList<>();Set<Integer> seen=new HashSet<>();
            for(int n=0;n<ids.length();n++) {
                int id=ids.getInt(n);
                if(id<0 || id>=items.length || !seen.add(id) || (station>0&&items[id].station!=station)) return null;
                order.add(id);
            }
            Session session=new Session(mode,station,order,json.optBoolean("replay"));
            session.position=json.getInt("position");
            if(session.position<0 || session.position>=order.size()) return null;
            session.finished=json.optBoolean("finished");
            readSubset(json.optJSONArray("submitted"),seen,session.submitted);
            readSubset(json.optJSONArray("pending"),seen,session.pending);
            return session;
        } catch(Exception malformed) { return null; }
    }
    private static void readSubset(JSONArray array,Set<Integer> allowed,Set<Integer> out) throws Exception {
        if(array==null) return;
        if(array.length()>allowed.size()) throw new IllegalArgumentException();
        for(int n=0;n<array.length();n++) {
            int id=array.getInt(n);
            if(!allowed.contains(id) || !out.add(id)) throw new IllegalArgumentException();
        }
    }
    int visibleAnswer(Session session,int id) {
        if(session.pending.contains(id) || (session.replay&&!session.submitted.contains(id))) return -1;
        return selected(id);
    }
    void answer(Session session,int id,int option) {
        if(!session.order.contains(id) || option<0 || option>=items[id].options.length || visibleAnswer(session,id)>=0) return;
        session.submitted.add(id);session.pending.remove(id);session.finished=false;
        write(session,prefs.edit().putInt("a"+id,option));
    }
    void retry(Session session,int id) {
        if(!session.order.contains(id)) return;
        session.pending.add(id);session.submitted.remove(id);session.finished=false;save(session);
    }
    void visit(Session session,int position) {
        if(position<0||position>=session.order.size()) return;
        session.position=position;session.finished=false;
        SharedPreferences.Editor edit=prefs.edit();
        if(ALL.equals(session.mode)) {
            int id=session.order.get(position);
            edit.putInt(session.station==0?"last":"review.last.station."+session.station,id);
        }
        write(session,edit);
    }
    int unanswered(Session session,List<Integer> ids) {
        int count=0;for(int id:ids) if(visibleAnswer(session,id)<0) count++;return count;
    }
    void finish(Session session) { session.finished=true;save(session); }
    void save(Session session) { write(session,prefs.edit()); }
    private void write(Session session,SharedPreferences.Editor edit) {
        if(QuizRevisionSource.MODE.equals(session.mode)){edit.apply();return;}
        try {
            JSONObject data=new JSONObject().put("version",1).put("mode",session.mode).put("station",session.station)
                .put("order",new JSONArray(session.order)).put("position",session.position).put("replay",session.replay)
                .put("submitted",new JSONArray(session.submitted)).put("pending",new JSONArray(session.pending))
                .put("finished",session.finished);
            edit.putString(SESSION,data.toString()).apply();
        } catch(org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
    }
}
