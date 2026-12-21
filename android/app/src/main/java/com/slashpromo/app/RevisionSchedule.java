package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import java.util.TimeZone;

/** A member's local review calendar. The original readers remain authoritative for marks and grades. */
final class RevisionSchedule {
    private static final int[] GAPS={1,3,7,14,30};
    static int today(){
        long now=System.currentTimeMillis();
        return (int)((now+TimeZone.getDefault().getOffset(now))/86400000L);
    }
    private static SharedPreferences ledger(Context c,String account) {
        return c.getSharedPreferences("revision.calendar.v1."+account, Context.MODE_PRIVATE);
    }
    static final class Entry {
        final int misses,step,due,reviewed;
        final boolean marked;
        Entry(int misses,int step,int due,int reviewed,boolean marked){
            this.misses=misses;this.step=step;this.due=due;this.reviewed=reviewed;this.marked=marked;
        }
        String encode(){
            return misses+","+step+","+due+","+reviewed+","+(marked?1:0);
        }
        static Entry read(Object value){
            if(value instanceof String){
                try {
                    String[] f=((String)value).split(",");
                    if(f.length==5){
                        Entry e=new Entry(Integer.parseInt(f[0]),Integer.parseInt(f[1]),Integer.parseInt(f[2]),
                                Integer.parseInt(f[3]),"1".equals(f[4]));
                        if(e.step>=0 && e.step<=GAPS.length && e.misses>=0 && e.due>=0 && e.reviewed>=0)return e;
                    }
                }catch(NumberFormatException ignored){}
            }
            return new Entry(0,0,0,0,false);
        }
        Entry record(boolean correct,boolean previouslyWrong,int day){
            // Legacy answers contain just one last result. Seed only that known miss.
            int prior=Math.max(misses,previouslyWrong?1:0);
            if(!correct)return new Entry(prior+1,0,day,day,marked);
            if(step>0 && day<due && !previouslyWrong)return this;
            int next=previouslyWrong?1:Math.min(step+1,GAPS.length);
            return new Entry(prior,next,day+GAPS[next-1],day,marked);
        }
        Entry mark(boolean on){
            if(on && !marked && misses==0)return new Entry(0,0,0,0,true);
            return new Entry(misses,step,due,reviewed,on);
        }
    }

    private static Entry get(SharedPreferences p,String id){
        try{return Entry.read(p.getString(id,null));}
        catch(ClassCastException e){return Entry.read(null);}
    }
    static synchronized void record(Context c,String account,String id,boolean correct,boolean previouslyWrong){
        if(account==null || account.isEmpty() || id==null || id.isEmpty())return;
        SharedPreferences prefs=ledger(c,account);
        Entry entry=get(prefs,id).record(correct,previouslyWrong,today());
        prefs.edit().putString(id,entry.encode()).apply();
    }
    static synchronized void mark(Context c,String account,String id,boolean important){
        if(account==null || account.isEmpty() || id==null || id.isEmpty())return;
        SharedPreferences prefs=ledger(c,account);
        prefs.edit().putString(id,get(prefs,id).mark(important).encode()).apply();
    }
    static synchronized void clear(Context c,String account,String id){
        if(account==null || account.isEmpty() || id==null || id.isEmpty())return;
        ledger(c,account).edit().remove(id).apply();
    }
    static Map<String,?> history(Context c,String account){return ledger(c,account).getAll();}
}
