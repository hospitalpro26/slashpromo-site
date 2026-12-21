package com.slashpromo.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Counts and session lists use the same filtered snapshot, including after a policy change. */
final class RevisionIndex {
    static final int TODAY=1, IMPORTANT=2, WRONG=3, CLINICAL=4, FINAL=5, SUBJECT=6, WEAK=7;
    final Map<String,Row> rows=new LinkedHashMap<>();
    final List<Row> ordered=new ArrayList<>();
    final Map<String,Stats> subjects=new LinkedHashMap<>();
    final List<Stats> weak=new ArrayList<>();
    final Stats total=new Stats("",null);
    final int today;
    int nextDay=Integer.MAX_VALUE;

    static final class Row {
        final RevisionItem item;
        final int misses,due;
        Row(RevisionItem item, Object saved, int day){
            this.item=item;
            RevisionSchedule.Entry e=RevisionSchedule.Entry.read(saved);
            misses=Math.max(item.missed()?1:0,e.misses);
            if(item.missed())due=day;
            else if(item.important || misses>0)due=e.due>0?e.due:day;
            else due=Integer.MAX_VALUE;
        }
        boolean in(int mode,int day){
            switch(mode){
                case TODAY:return due<=day;
                case IMPORTANT:return item.important;
                case WRONG:return item.state==RevisionItem.WRONG;
                case CLINICAL:return item.state==RevisionItem.REVISE;
                case FINAL:return item.important || item.missed();
                default:return true;
            }
        }
    }

    static final class Stats {
        final String subject,topic;
        int graded,correct,recalled,revise,important,misses,repeat,unresolved,count;
        Stats(String subject,String topic){this.subject=subject;this.topic=topic;}
        void add(Row row){
            RevisionItem q=row.item;
            count++;
            if(q.graded())graded++;
            if(q.state==RevisionItem.CORRECT)correct++;
            if(q.state==RevisionItem.RECALLED)recalled++;
            if(q.state==RevisionItem.REVISE)revise++;
            if(q.important)important++;
            if(q.missed())unresolved++;
            misses+=row.misses;
            repeat+=Math.max(0,row.misses-1);
        }
        int percent(){return graded==0?-1:Math.round(100f*correct/graded);}
        String accuracy(){return graded==0?"No graded answers":percent()+"% correct · "+correct+" of "+graded+" answered correctly";}
    }

    RevisionIndex(List<RevisionItem> items,Map<String,?> history,int day,ExamPolicy policy,boolean mrcp){
        today=day;
        Map<String,Stats> topics=new LinkedHashMap<>();
        for(RevisionItem q:items){
            if(q==null || q.id==null || q.id.isEmpty() || q.subject==null || !q.allowed(policy,mrcp)
                    || rows.containsKey(q.id))continue;
            Row r=new Row(q,history.get(q.id),day);
            if(q.state==RevisionItem.UNANSWERED && !q.important && r.misses==0)continue;
            rows.put(q.id,r);
            total.add(r);
            if(r.due>day)nextDay=Math.min(nextDay,r.due);
            subjects.computeIfAbsent(q.subject,k->new Stats(q.subject,null)).add(r);
            topics.computeIfAbsent(q.subject+"\n"+q.topic,k->new Stats(q.subject,q.topic)).add(r);
        }
        ordered.addAll(rows.values());
        Collections.sort(ordered,(a,b)->{
            int d=Boolean.compare(b.item.missed(),a.item.missed());
            if(d==0)d=Integer.compare(b.misses,a.misses);
            if(d==0)d=Integer.compare(a.due,b.due);
            if(d==0)d=a.item.subject.compareToIgnoreCase(b.item.subject);
            return d;
        });
        for(Stats s:topics.values())if(s.misses>0)weak.add(s);
        Collections.sort(weak,(a,b)->{
            int d=Integer.compare(b.repeat,a.repeat);
            if(d==0)d=Integer.compare(b.unresolved,a.unresolved);
            if(d==0)d=Integer.compare(b.misses,a.misses);
            if(d==0)d=a.topic.compareToIgnoreCase(b.topic);
            return d;
        });
    }

    List<Row> list(int mode,String subject,String topic){
        List<Row> selected=new ArrayList<>();
        for(Row r:ordered){
            if(subject!=null&&!subject.equals(r.item.subject))continue;
            if(topic!=null&&!topic.equals(r.item.topic))continue;
            if(mode==WEAK && r.misses==0)continue;
            if(r.in(mode,today))selected.add(r);
        }
        return selected;
    }
}
