package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import static com.slashpromo.app.OwnerUi.*;

/** Native member area. No browser session, credentials in intents or arbitrary destinations. */
public final class ExploreActivity extends Activity {
    static final String ENDPOINT="https://app.slashview.workers.dev/native/explore";
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final Handler clock=new Handler(Looper.getMainLooper());
    private AccountClient account;
    private String session="";
    private boolean active,polling,busy,initialized;
    private Runnable back;
    private TextView heading,notice;
    private ScrollView scroll;
    private ProgressBar loading;
    private AlertDialog confirmation;
    private ExploreBoard board;
    int epoch;
    LinearLayout body;
    JSONObject user=new JSONObject(),hub=new JSONObject();

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this,getWindow());
        account=new AccountClient(this);
        LinearLayout root=column(this);
        root.setBackgroundColor(BACKGROUND);
        int pad=dp(this,16);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        LinearLayout bar=row(this);
        bar.setPadding(pad,dp(this,10),pad,dp(this,10));
        bar.addView(iconButton(this,"back","Back",this::goBack),dp(this,48),dp(this,48));
        heading=OwnerUi.text(this,"Explore more",21,NAVY,true);
        heading.setPadding(dp(this,12),0,0,0);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1f));
        loading=new ProgressBar(this);
        loading.setVisibility(View.GONE);
        bar.addView(loading,dp(this,26),dp(this,26));
        root.addView(bar,-1,-2);
        notice=OwnerUi.text(root,"",14,RED,false);
        notice.setPadding(pad,0,pad,dp(this,10));
        notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        notice.setVisibility(View.GONE);
        body=column(this);body.setPadding(pad,dp(this,4),pad,pad);
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);scroll.addView(body,-1,-2);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));
        setContentView(root);
        root.requestApplyInsets();
        back=this::finish;
    }
    @Override protected void onResume(){
        super.onResume();active=true;
        ScreenshotPolicy.protectPrivateWindow(this,getWindow());
        String token=account.session();
        if(!initialized||!session.equals(token)){
            initialized=true;session=token;user=new JSONObject();hub=new JSONObject();
            home();
        }
    }
    @Override protected void onPause(){active=false;super.onPause();}
    @Override protected void onDestroy(){
        epoch++;clock.removeCallbacksAndMessages(null);executor.shutdownNow();
        if(confirmation!=null)confirmation.dismiss();
        session="";super.onDestroy();
    }
    @Override public void onBackPressed(){goBack();}
    private void goBack(){if(back!=null)back.run();else finish();}
    void page(String title,Runnable previous){
        epoch++;clock.removeCallbacksAndMessages(null);
        if(confirmation!=null){confirmation.dismiss();confirmation=null;}
        back=previous;busy=false;polling=false;board=null;
        heading.setText(title);loading.setVisibility(View.GONE);notice.setVisibility(View.GONE);
        ((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(body.getWindowToken(),0);
        body.removeAllViews();scroll.scrollTo(0,0);
    }
    LinearLayout card(String title){
        LinearLayout c=OwnerUi.card(body);
        if(title!=null&&!title.isEmpty()){OwnerUi.text(c,title,18,NAVY,true);gap(c,6);}
        return c;
    }
    TextView text(LinearLayout parent,String value){return OwnerUi.text(parent,value,15,MUTED,false);}
    Button button(LinearLayout parent,String title,Runnable fn){return OwnerUi.button(parent,title,false,fn);}
    EditText input(LinearLayout parent,String hint,int max){
        EditText e=new EditText(this);e.setHint(hint);e.setSaveEnabled(false);
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        if(android.os.Build.VERSION.SDK_INT>=26)e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        styleField(e);parent.addView(e);return e;
    }
    Spinner pick(LinearLayout parent,String label,String[] options){
        OwnerUi.text(parent,label,14,INK,true);
        Spinner s=new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));
        s.setPrompt(label);s.setContentDescription(label);
        s.setMinimumHeight(dp(this,48));s.setSaveEnabled(false);parent.addView(s,-1,-2);
        gap(parent,8);return s;
    }
    void confirm(String title,String message,Runnable ok){
        int current=epoch;
        confirmation=new AlertDialog.Builder(this).setTitle(title).setMessage(message)
          .setNegativeButton("Cancel",null).setPositiveButton("Confirm",(d,w)->{if(current==epoch&&active)ok.run();}).create();
        ScreenshotPolicy.protectPrivateWindow(this,confirmation.getWindow());confirmation.show();
    }
    void toast(String msg){Toast.makeText(this,msg,Toast.LENGTH_SHORT).show();}
    JSONObject obj(Object... kv){
        JSONObject o=new JSONObject();
        try{for(int i=0;i<kv.length;i+=2)o.put((String)kv[i],kv[i+1]);}
        catch(org.json.JSONException e){throw new IllegalArgumentException("Invalid member form",e);}
        return o;
    }
    static String[] choices(JSONArray data,String prompt){
        String[] rows=new String[data.length()+1];rows[0]=prompt;
        for(int i=0;i<data.length();i++)rows[i+1]=data.optString(i);
        return rows;
    }
    void repeat(int ms,Runnable task){
        int current=epoch;
        clock.postDelayed(new Runnable(){public void run(){
            if(current!=epoch||isFinishing()||isDestroyed())return;
            if(active&&!busy&&!polling&&AppLock.get(ExploreActivity.this).open())task.run();
            if(current==epoch)clock.postDelayed(this,ms);
        }},ms);
    }
    void call(String action,JSONObject data,Consumer<JSONObject> success){send(action,data,success,false);}
    void poll(String action,JSONObject data,Consumer<JSONObject> success){send(action,data,success,true);}
    private void send(String action,JSONObject data,Consumer<JSONObject> success,boolean quiet){
        if(isDestroyed()||isFinishing()||busy||quiet&&polling)return;
        final String token=session;
        if(token.isEmpty()){signIn();return;}
        final int current=epoch;
        if(quiet)polling=true;
        else{busy=true;notice.setVisibility(View.GONE);loading.setVisibility(View.VISIBLE);}
        final byte[] payload=obj("action",action,"data",data==null?obj():data).toString().getBytes(StandardCharsets.UTF_8);
        executor.execute(()->{
            AccountClient.Result result;
            try{result=request(token,payload);}
            catch(Exception e){result=new AccountClient.Result(0,obj("error","Cannot connect. Check your internet connection and try again."));}
            final AccountClient.Result reply=result;
            runOnUiThread(()->{
                if(current!=epoch||isFinishing()||isDestroyed())return;
                if(quiet)polling=false;else{busy=false;loading.setVisibility(View.GONE);}
                if(!token.equals(account.session())){session=account.session();home();return;}
                if(reply.status==401){signIn();return;}
                if(!reply.ok()){
                    String message=reply.body.optString("error","Please try again.");
                    if(reply.status==403){
                        page("Explore more",this::finish);
                        text(card("Access unavailable"),message);
                        button(body,"Return to Explore more",this::home);
                    }else if(!quiet){
                        notice.setText(message);notice.setVisibility(View.VISIBLE);
                        if(body.getChildCount()==0)button(body,"Try again",()->call(action,data,success));
                    }
                    return;
                }
                if(!quiet||active&&!busy)success.accept(reply.body);
            });
        });
    }
    private AccountClient.Result request(String token,byte[] payload)throws Exception{
        if(!token.equals(account.session())||!token.matches("[a-f0-9]{64}"))throw new SecurityException();
        HttpsURLConnection c=(HttpsURLConnection)new URL(ENDPOINT).openConnection();
        try{
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(12000);c.setReadTimeout(20000);
            c.setRequestMethod("POST");c.setDoOutput(true);
            c.setRequestProperty("Authorization","Bearer "+token);
            c.setRequestProperty("X-Slashview-Installation",account.deviceId());
            c.setRequestProperty("X-Slashview","android-explore-1");
            c.setRequestProperty("Content-Type","application/json");
            c.setRequestProperty("Accept","application/json");
            c.setFixedLengthStreamingMode(payload.length);
            try(OutputStream out=c.getOutputStream()){out.write(payload);}
            int code=c.getResponseCode();
            if(code>=300&&code<400)throw new IOException("Unexpected redirect");
            try(InputStream in=code>=400?c.getErrorStream():c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                if(in==null)throw new IOException("No response");
                byte[] chunk=new byte[8192];int n;
                while((n=in.read(chunk))!=-1){if(out.size()+n>2*1024*1024)throw new IOException("Oversized response");out.write(chunk,0,n);}
                return new AccountClient.Result(code,new JSONObject(out.toString("UTF-8")));
            }
        }finally{c.disconnect();}
    }
    private void signIn(){
        page("Explore more",this::finish);
        text(card("Sign in to Slashview"),"Use your approved account for the online community, marketplace, jobs and MedConnect.");
        OwnerUi.button(body,"Open my account",true,()->{
            initialized=false;startActivity(new Intent(this,AccountPreviewActivity.class));
        });
    }
    private void tile(String symbol,String title,String sub,Runnable fn){
        LinearLayout tile=row(this);int p=dp(this,14);
        tile.setPadding(p,p,p,p);
        tile.addView(icon(this,symbol,TEAL,MINT),dp(this,45),dp(this,45));
        LinearLayout labels=column(this);labels.setPadding(p,0,p,0);
        OwnerUi.text(labels,title,17,INK,true);gap(labels,3);OwnerUi.text(labels,sub,14,MUTED,false);
        tile.addView(labels,new LinearLayout.LayoutParams(0,-2,1f));
        tile.addView(icon(this,"chevron",MUTED,WHITE),dp(this,20),dp(this,20));
        clickable(tile,WHITE,16,BORDER,fn);tile.setContentDescription(title+". "+sub);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
        params.bottomMargin=dp(this,10);body.addView(tile,params);
    }
    void home(){
        if(session.isEmpty()){signIn();return;}
        page("Explore more",this::finish);
        call("hub",obj(),this::showHub);
    }
    void showHub(JSONObject data){
        page("Explore more",this::finish);
        hub=data;user=data.optJSONObject("user");
        JSONObject access=data.optJSONObject("access");
        if(access==null||user==null){text(card("Unable to load"),"Reopen Explore more.");return;}
        OwnerUi.label(body,"SLASHVIEW MEMBERS");gap(body,10);
        if(access.optBoolean("chat")){
            tile("messages","Community chat","General, clinical discussions and polls",()->new ExploreChat(this).open("chat",null));
            tile("members","Study groups","FCPS Medicine, MRCP, IMM and TOACS",()->new ExploreChat(this).open("groups",null));
            tile("notifications","Private messages","Your conversations",()->new ExploreChat(this).open("inbox",null));
            TextView badge=OwnerUi.text(body,"",14,TEAL,true);
            badge.setVisibility(View.GONE);
            Runnable update=()->poll("chat.summary",obj(),r->{
                int unread=r.optInt("unread"),reports=r.optInt("reports");
                badge.setText(unread+" unread"+(reports>0?" · "+reports+" reports":""));
                badge.setVisibility(unread+reports>0?View.VISIBLE:View.GONE);
            });
            if(!session.isEmpty()){update.run();repeat(30000,update);}
        }
        if(access.optBoolean("market"))tile("book","Marketplace","Buy and sell original non-medical goods",()->new ExploreBoard(this,"market").list());
        if(access.optBoolean("jobs"))tile("mlc","Jobs & residency","Browse and post vacancies",()->new ExploreBoard(this,"jobs").list());
        if(access.optBoolean("med"))tile("shield","MedConnect","Private drafts and pharmacy registration in Sukkur",()->new ExploreMedicine(this).open());
        if(user.optBoolean("owner"))tile("shield","Explore more settings","Moderation, access and approvals",()->new ExploreOwner(this).open());
        text(body,"Online · Members see your display name, "+user.optString("name")+", on posts and messages. Keep patient data out of Explore more.");
        button(body,"Refresh",this::home);
    }
    void choosePhoto(ExploreBoard owner){
        board=owner;
        Intent pick=new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(pick,205);}
        catch(android.content.ActivityNotFoundException unavailable){toast("No photo picker available.");}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=205||result!=RESULT_OK||board==null||data==null||data.getData()==null)return;
        final android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){toast("Choose a local photo.");return;}
        int current=epoch;ExploreBoard owner=board;
        busy=true;loading.setVisibility(View.VISIBLE);
        executor.execute(()->{
            String value;
            try{value=ExploreBoard.photo(this,uri);}catch(Exception e){value=null;}
            final String image=value;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()||current!=epoch)return;
                busy=false;loading.setVisibility(View.GONE);
                if(image==null)toast("Please use a smaller JPEG, PNG or WebP image.");
                else owner.attach(image);
            });
        });
    }
}
