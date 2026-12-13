package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.widget.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** Owner-only editorial list. Grouped totals are never cached or attached to member profiles. */
public final class OwnerDictionaryActivity extends Activity {
    private static final String[] STATES={"new","planned","added","dismissed"};
    private static final String[] NAMES={"New","Planned","Added","Dismissed"};
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile int generation;
    private AccountClient client;
    private LinearLayout body;
    private ScrollView scroll;
    private int tab,offset;
    private boolean foreground;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this,getWindow());
        client=new AccountClient(this);
        LinearLayout root=column(this);
        root.setBackgroundColor(BACKGROUND);
        root.setSaveFromParentEnabled(false);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        LinearLayout bar=row(this);
        bar.setPadding(d(6),d(4),d(6),d(4));
        bar.addView(iconButton(this,"back","Back to Owner Centre",this::finish),d(48),d(48));
        TextView title=text(this,"Dictionary requests",17,NAVY,true);
        title.setPadding(d(8),0,d(4),0);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        bar.addView(iconButton(this,"refresh","Refresh requests",this::load),d(48),d(48));
        root.addView(bar,new LinearLayout.LayoutParams(-1,-2));
        scroll=new ScrollView(this);
        scroll.setSaveEnabled(false);
        body=column(this);
        body.setSaveFromParentEnabled(false);
        body.setPadding(d(15),d(10),d(15),d(32));
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
    }
    private int d(int n){return dp(this,n);}
    @Override protected void onStart(){
        super.onStart();foreground=true;load();
    }
    @Override protected void onStop(){
        foreground=false;generation++;
        if(dialog!=null){dialog.dismiss();dialog=null;}
        body.removeAllViews();
        super.onStop();
    }
    @Override protected void onDestroy(){generation++;worker.shutdownNow();super.onDestroy();}
    private void load(){reload(null,0);}
    private void reload(String term,int next){
        if(!foreground||isFinishing()||isDestroyed())return;
        int current=++generation;
        String token=client.session(), state=STATES[tab];
        int start=offset;
        body.removeAllViews();scroll.scrollTo(0,0);
        text(card(body),term==null?"Loading missing terms…":"Saving review status…",16,INK,true);
        worker.execute(()->{
            AccountClient.Result response=null;
            try{
                if(current!=generation||token.isEmpty()||!token.equals(client.session()))throw new SecurityException();
                if(term!=null)response=client.request(DictionaryRequests.STATUS,new JSONObject()
                    .put("term",term).put("from",state).put("state",STATES[next]),token);
                if((term==null||response.ok()) && current==generation && token.equals(client.session()))
                    response=client.request(DictionaryRequests.LIST,new JSONObject().put("state",state).put("offset",start),token);
            }catch(Exception unavailable){response=null;}
            final AccountClient.Result result=response;
            runOnUiThread(()->{
                if(!foreground||current!=generation||isFinishing()||isDestroyed())return;
                body.removeAllViews();
                if(token.isEmpty()||!token.equals(client.session())||result!=null&&(result.status==401||result.status==403)){
                    text(card(body),"Sign in as the owner on an authorized device.",16,INK,true);
                    return;
                }
                if(result==null||!result.ok()||result.body.optJSONArray("items")==null||result.body.optJSONObject("counts")==null){
                    text(card(body),result!=null&&result.status==409?"The list changed. Refresh before editing.":"Could not load the list. Check your connection and refresh.",16,INK,true);
                    button(body,"Refresh",true,this::load);
                    return;
                }
                show(result.body.optJSONObject("counts"),result.body.optJSONArray("items"),token);
                if(term!=null)Toast.makeText(this,"Moved to "+NAMES[next],Toast.LENGTH_SHORT).show();
            });
        });
    }
    private void show(JSONObject counts,JSONArray items,String token){
        if(items.length()==0&&offset>0){offset=Math.max(0,offset-30);load();return;}
        label(body,"OWNER CENTRE   /   MEDICAL DICTIONARY");
        gap(body,8);
        text(body,"Most requested terms",23,NAVY,true);
        gap(body,6);
        text(body,"Only shared searches with no matches appear here. Each count shows reports, including repeat requests on different days. Review spelling and clinical meaning before adding an entry.",14,MUTED,false);
        gap(body,10);
        for(int i=0;i<4;i+=2){
            LinearLayout row=row(this);
            for(int j=i;j<i+2;j++){
                int index=j;
                TextView option=text(this,NAMES[j]+"  "+counts.optInt(STATES[j]),14,tab==j?WHITE:INK,true);
                option.setPadding(d(12),d(12),d(8),d(12));option.setMinHeight(d(46));
                clickable(option,tab==j?TEAL:WHITE,12,tab==j?0:BORDER,()->{tab=index;offset=0;load();});
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
                lp.setMargins(d(3),d(3),d(3),d(3));
                row.addView(option,lp);
            }
            body.addView(row);
        }
        gap(body,12);
        if(items.length()==0){
            text(card(body),tab==0?"No new suggestions yet. Members can opt in from Medical Dictionary.":"No terms in this list yet.",16,MUTED,false);
            return;
        }
        text(body,(offset+1)+"–"+(offset+items.length())+" of "+counts.optInt(STATES[tab])+" terms",13,MUTED,true);
        gap(body,8);
        if(offset>0)button(body,"Previous",false,()->{offset-=30;load();});
        for(int i=0;i<items.length();i++){
            JSONObject item=items.optJSONObject(i);
            if(item==null)continue;
            String term=item.optString("term","");
            int n=item.optInt("reports");
            if(term.isEmpty()||!term.equals(DictionaryRequests.clean(term))||n<1)continue;
            LinearLayout panel=card(body);
            TextView title=text(panel,term,19,NAVY,true);
            title.setTextIsSelectable(true);
            gap(panel,7);
            text(panel,n+(n==1?" report":" reports")+"  ·  Last received "+item.optString("lastDay"),14,TEAL,true);
            button(panel,"Change status",false,()->choose(term,token));
        }
        if(offset+items.length()<counts.optInt(STATES[tab]))button(body,"Next",true,()->{offset+=30;load();});
    }
    private void choose(String term,String token){
        dialog=new AlertDialog.Builder(this).setTitle(term)
            .setSingleChoiceItems(NAMES,tab,(d,i)->{
                d.dismiss();
                if(!foreground||i==tab)return;
                if(!token.equals(client.session())){finish();return;}
                reload(term,i);
            }).setNegativeButton("Cancel",null).create();
        dialog.setOnShowListener(d->{
            TextView footer=text(this,"Changing status only organizes the queue. Adding a definition requires a dictionary update.",13,MUTED,false);
            footer.setPadding(d(18),d(12),d(18),d(12));
            dialog.getListView().addFooterView(footer,null,false);
        });
        dialog.show();
    }
}
