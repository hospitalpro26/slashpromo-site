package com.slashpromo.app;

import android.app.AlertDialog;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONObject;

/** Manual recall is separate from grades, bookmarks and edition-specific reading positions.
 * Persist only local identifiers and flags, never prompts, case text or answers. */
final class RecallReview {
    static final int DASHBOARD=0, IMPORTANT=1, AGAIN=2, KNOWN=4;
    private final String account,collection;
    private final SharedPreferences prefs;
    private final BooleanSupplier allowed;
    private final Context context;

    RecallReview(Context context, String account, String collection, BooleanSupplier allowed) {
        this.context=context;this.account=account;this.collection=collection;
        this.allowed=()->account!=null && !account.isEmpty() && allowed.getAsBoolean();
        prefs=preferences(context,account,collection);
    }

    static SharedPreferences preferences(Context context,String account,String collection) {
        return context.getSharedPreferences("recall.v1."+account+"."+collection,Context.MODE_PRIVATE);
    }

    static RecallReview book(ShortCaseScreen host,String account,String section) {
        return book(host,account,section,section);
    }

    static RecallReview book(ShortCaseScreen host,String account,String scope,String section) {
        final int version=host.generation;
        return new RecallReview(host,account,scope,()->host.current(version)
                && ExamPolicy.allowed(host,section,account));
    }

    int flags(String id) {
        try { return prefs.getInt("item."+id,0); }
        catch (ClassCastException damaged) { return 0; }
    }

    void toggle(String id,int flag) {
        if (!allowed.getAsBoolean() || id.isEmpty()
                || (flag!=IMPORTANT && flag!=AGAIN && flag!=KNOWN)) return;
        int before=flags(id);
        int after=flag==IMPORTANT ? before^IMPORTANT
                : (before&IMPORTANT) | ((before&flag)==0 ? flag : 0);
        SharedPreferences.Editor edit=prefs.edit();
        if(after==0)edit.remove("item."+id);else edit.putInt("item."+id,after);
        edit.apply();
        String key=ClinicalRevisionSource.key(collection,id);
        if(flag==IMPORTANT)RevisionSchedule.mark(context,account,key,(after&IMPORTANT)!=0);
        else if((after&(AGAIN|KNOWN))==0)RevisionSchedule.clear(context,account,key);
        else RevisionSchedule.record(context,account,key,flag==KNOWN,(before&AGAIN)!=0);
    }

    private static String label(int mode) {
        return mode==AGAIN?"Needs revision":mode==IMPORTANT?"Important":"Recalled correctly";
    }

    /** Two independent choices. A second tap on the current rating clears it. */
    void controls(LinearLayout parent,String id) {
        LinearLayout row=OwnerUi.row(context);
        parent.addView(row,-1,-2);
        Activity host=context instanceof Activity?(Activity)context:null;
        boolean dashboard=host!=null && ClinicalRevisionSource.launched(host)
                && id.equals(host.getIntent().getStringExtra(ClinicalRevisionSource.ID))
                && collection.equals(host.getIntent().getStringExtra(ClinicalRevisionSource.SCOPE));
        for(int flag:new int[]{IMPORTANT,AGAIN,KNOWN}) {
            Button b=OwnerUi.button(row,label(flag),false,()->{});
            b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
            b.setTextSize(13);
            int pad=OwnerUi.dp(context,4);
            b.setPadding(pad,pad,pad,pad);
            b.setOnClickListener(v->{
                if(!allowed.getAsBoolean())return;
                if(dashboard && flag!=IMPORTANT && (flags(id)&flag)!=0){
                    // A repeated rating in a scheduled review is a new observation.
                    RevisionSchedule.record(context,account,ClinicalRevisionSource.key(collection,id),
                            flag==KNOWN,flag==AGAIN);
                    android.widget.Toast.makeText(context,"Review recorded",android.widget.Toast.LENGTH_SHORT).show();
                }else toggle(id,flag);
                paint(row,id);
            });
            b.setTag(flag);
        }
        paint(row,id);
        if(dashboard)OwnerUi.button(parent,"Clear self-assessment",false,()->{
            int flag=flags(id)&(AGAIN|KNOWN);
            if(flag!=0){toggle(id,flag);paint(row,id);}
        });
    }

    private void paint(LinearLayout row,String id) {
        int flags=flags(id);
        for(int i=0;i<row.getChildCount();i++){
            Button b=(Button)row.getChildAt(i);
            int flag=(int)b.getTag();
            boolean on=(flags&flag)!=0;
            int color=flag==KNOWN?OwnerUi.TEAL:flag==AGAIN?OwnerUi.RED:OwnerUi.AMBER;
            b.setSelected(on);
            b.setText((on?(flag==IMPORTANT?"★ ":"✓ "):"")+label(flag));
            b.setTextColor(on?OwnerUi.WHITE:color);
            b.setBackground(OwnerUi.background(context,on?color:OwnerUi.WHITE,10,OwnerUi.BORDER));
        }
    }

    // WebView chapters are read-only. Capture the active native reading location on demand.
    void assess(String id, String title, Consumer<AlertDialog.Builder> show) {
        if(!allowed.getAsBoolean())return;
        LinearLayout content=OwnerUi.column(context);
        int pad=OwnerUi.dp(context,12);content.setPadding(pad,pad,pad,pad);
        controls(content,id);
        show.accept(new AlertDialog.Builder(context).setTitle(title).setView(content).setPositiveButton("Done",null));
    }

    static final class Focus {
        final List<String> ids;
        final int mode,at;
        Focus(List<String> items,int mode,int at) {
            ids=items;this.mode=mode;this.at=at;
        }
        String id(){return ids.get(at);}
    }

    List<String> select(int mode,Function<String,String> describe) {
        List<String> ids=new ArrayList<>();
        for(Map.Entry<String,?> entry:prefs.getAll().entrySet()) {
            if(!entry.getKey().startsWith("item.")||!(entry.getValue() instanceof Integer)
                    ||((int)entry.getValue()&mode)==0)continue;
            String id=entry.getKey().substring(5);
            if(describe.apply(id)!=null)ids.add(id);
        }
        Collections.sort(ids);
        return ids;
    }

    private void visit(Focus focus,Consumer<Focus> open) {
        if(!allowed.getAsBoolean())return;
        prefs.edit().putString("last."+focus.mode,focus.id()).apply();
        open.accept(focus);
    }

    void menu(LinearLayout parent,Function<String,String> describe,Consumer<Focus> open,
              Consumer<AlertDialog.Builder> show) {
        if(!allowed.getAsBoolean())return;
        LinearLayout row=OwnerUi.row(context);
        parent.addView(row,-1,-2);
        for(int mode:new int[]{AGAIN,IMPORTANT}) {
            List<String> ids=select(mode,describe);
            Button b=OwnerUi.button(row,label(mode)+" · "+ids.size(),false,()->{
                if(!allowed.getAsBoolean())return;
                if(ids.isEmpty()) {
                    show.accept(new AlertDialog.Builder(context).setTitle(label(mode))
                            .setMessage("Select “"+label(mode)+"” during practice to add items here.")
                            .setPositiveButton("OK",null));
                    return;
                }
                String[] names=new String[ids.size()];
                int resume=ids.indexOf(prefs.getString("last."+mode,""));
                for(int i=0;i<ids.size();i++)names[i]=(i==resume?"Resume · ":"")+describe.apply(ids.get(i));
                AlertDialog.Builder list=new AlertDialog.Builder(context).setTitle(label(mode)+" · "+ids.size())
                        .setItems(names,(d,i)->visit(new Focus(ids,mode,i),open))
                        .setPositiveButton("Start",(d,w)->visit(new Focus(ids,mode,0),open))
                        .setNegativeButton("Cancel",null);
                if(resume>=0)list.setNeutralButton("Resume",(d,w)->visit(new Focus(ids,mode,resume),open));
                show.accept(list);
            });
            b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        }
    }

    /** Keep the current session stable even if a learner clears the flag being reviewed. */
    void navigation(LinearLayout parent,Focus focus,Consumer<Focus> open,Runnable exit) {
        if(focus==null)return;
        if(focus.mode==DASHBOARD){
            OwnerUi.button(parent,"Back to My Revision",false,()->((Activity)context).finish());
            return;
        }
        OwnerUi.text(parent,label(focus.mode)+" · "+(focus.at+1)+" of "+focus.ids.size(),14,OwnerUi.TEAL,true);
        LinearLayout row=OwnerUi.row(context);
        parent.addView(row,-1,-2);
        if(focus.at>0)OwnerUi.button(row,"Previous",false,
                ()->visit(new Focus(focus.ids,focus.mode,focus.at-1),open))
                .setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(focus.at+1<focus.ids.size())OwnerUi.button(row,"Next",true,
                ()->visit(new Focus(focus.ids,focus.mode,focus.at+1),open))
                .setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        OwnerUi.button(row,focus.at+1<focus.ids.size()?"Exit":"Finish",false,()->{
            if(allowed.getAsBoolean())exit.run();
        }).setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
    }

    static String prompt(JSONObject station,int index) {
        String id=station.optString("id");
        // Preserve flags from retired editions without attaching them to reordered questions.
        if (id.startsWith("tipsscan-") || id.startsWith("tipschest-") || id.startsWith("tipsspine-")
                || id.startsWith("tipshand-") || id.startsWith("tipsskull-"))
            return id + ".book" + ToacsCategory.IMAGING_BOOK_REVISION + "." + index;
        return id+(id.startsWith("tipsinstruments-")?".book4.":".")+index;
    }

    static int[] find(JSONArray stations,String id) {
        int separator=id.lastIndexOf('.');
        if(separator<=0||stations==null)return null;
        int q;
        try{q=Integer.parseInt(id.substring(separator+1));}catch(NumberFormatException bad){return null;}
        if(q<0)return null;
        for(int i=0;i<stations.length();i++){
            JSONObject station=stations.optJSONObject(i);
            if(station==null||!prompt(station,q).equals(id))continue;
            JSONArray questions=station.optJSONArray("questions");
            if(q<(questions==null?3:questions.length()))return new int[]{i,q};
        }
        return null;
    }

    static String describe(JSONArray stations,String id) {
        int[] item=find(stations,id);
        if(item==null)return null;
        return "Station "+(item[0]+1)+" · Question "+(item[1]+1);
    }
}
