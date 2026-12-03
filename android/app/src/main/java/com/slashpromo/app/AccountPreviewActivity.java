package com.slashpromo.app;
import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.*;
import org.json.JSONObject;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;

public class AccountPreviewActivity extends Activity {
 private LinearLayout body;
 private AccountClient client;
 private final ExecutorService worker=Executors.newSingleThreadExecutor();
 private int generation=0;
 private Button ownerButton;
 private LinearLayout ownerMembers;
 private static final String GOOGLE_CLIENT_ID="166627999058-jhqsuk4urhlalnlcrhh98djdoh0lui5l.apps.googleusercontent.com"; // public web OAuth client ID, provision before enabling
 private android.os.CancellationSignal googleCancel;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private void label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);body.addView(t);}
 private void newOwnerControl(String key,String title,Runnable open){
  android.content.SharedPreferences seen=getSharedPreferences("owner_controls",MODE_PRIVATE);
  LinearLayout row=new LinearLayout(this);
  row.setGravity(android.view.Gravity.CENTER_VERTICAL);
  body.addView(row);
  Button control=new Button(this);
  control.setAllCaps(false);
  control.setText(title);
  row.addView(control,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1));
  if(!seen.getBoolean(key,false)){
   TextView badge=new TextView(this);
   badge.setText("New");
   badge.setTextColor(0xFF173E78);
   badge.setBackgroundColor(0xFFDDEBFF);
   badge.setPadding(dp(8),dp(3),dp(8),dp(3));
   LinearLayout.LayoutParams badgeLayout=new LinearLayout.LayoutParams(-2,-2);
   badgeLayout.setMarginStart(dp(8));
   row.addView(badge,badgeLayout);
  }
  control.setOnClickListener(v->{
   seen.edit().putBoolean(key,true).apply();
   open.run();
  });
 }
 private EditText field(String hint,int type){EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSaveEnabled(false);e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);body.addView(e);return e;}
 private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());body.addView(b);return b;}
 private JSONObject data(Object... pairs){JSONObject o=new JSONObject();try{for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}catch(Exception e){throw new IllegalArgumentException(e);}return o;}
 private String value(EditText e){return e.getText().toString();}
 private void call(Button b,TextView status,String path,JSONObject payload,boolean authenticated){
  b.setEnabled(false);status.setText("Connecting…");int version=generation;
  worker.execute(()->{
   String message;boolean owner=false;boolean signedIn=false;
   try{
    String token=authenticated?client.session():"";
    AccountClient.Result r=client.request(path,payload,token);
    if(r.ok()&&(path.equals("/v1/login")||path.equals("/v1/google/login"))&&r.body.has("token")){client.saveSession(r.body.getString("token"));signedIn=true;message="Signed in. Checking membership…";}
    else if(r.ok()&&path.equals("/v1/me")){JSONObject a=r.body.getJSONObject("account");owner="owner".equals(r.body.optString("membership"));message="Membership: "+r.body.optString("membership")+"\nTrial ends: "+a.optString("trial_until")+"\nPaid until: "+a.optString("paid_until");}
    else if(r.ok()&&path.equals("/v1/owner/summary")){
     JSONObject counts=r.body.getJSONObject("counts");
     message="Registered: "+counts.optInt("total")+" | Pending: "+counts.optInt("pending")
       +"\nFree trials: "+counts.optInt("trial")+" | Paid: "+counts.optInt("paid");
     org.json.JSONArray recent=r.body.getJSONArray("recent");
     runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&generation==version)showOwnerMembers(recent,b,status);});
    }
    else if(r.ok()&&path.equals("/v1/logout")){
     client.clearSession();
     runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&generation==version)screen("Sign in");});
     return;
    }
    else{if(authenticated&&r.status==401){
     client.clearSession();message="Your session ended. Sign in again to continue.";
    }else message=r.body.optString(r.ok()?"message":"error",r.ok()?"Request completed":"Request failed");}
   }catch(Exception e){message="Account service unavailable. Your library is unchanged.";}
   final String result=message;final boolean showOwner=owner;final boolean openMembership=signedIn;runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&generation==version){if(openMembership){screen("Membership");return;}status.setText(result);b.setEnabled(AccountClient.ENABLED);if(ownerButton!=null)ownerButton.setVisibility(showOwner?android.view.View.VISIBLE:android.view.View.GONE);}});
  });
 }
 private void screen(String mode){
  generation++;ownerButton=null;ownerMembers=null;ScrollView sc=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(20),dp(24),dp(20),dp(24));sc.addView(body);setContentView(sc);sc.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});sc.requestApplyInsets();
  label("Slashview",32);label("Read. Learn. Explore.",16);label(mode,24);
  if(!AccountClient.ENABLED)label("Design preview only. Do not enter real credentials. Nothing is submitted.",16);
  label("Your books, notes and highlights remain on this device.",14);
  int emailType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
  int passType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
  TextView status=new TextView(this);status.setTextSize(16);status.setPadding(0,dp(12),0,dp(12));body.addView(status);
  boolean ownerNotifications=mode.equals("Owner notifications");
  if(mode.equals("Message Centre")||mode.equals("Notifications")||ownerNotifications){
   if(ownerNotifications)button("Back to Owner Centre",()->screen("Owner Centre"));
   new MessageCentre(this,body,status,client,worker,!mode.equals("Message Centre")).open();
  }else if(mode.equals("Owner Centre")){
   newOwnerControl("mlc_hospital_authorizations","MLC hospital authorizations",()->startActivity(new android.content.Intent(this,MlcOwnerActivity.class)));
   newOwnerControl("member_notifications","Notifications",()->screen("Owner notifications"));
   label("Screenshots",18);
   label("Choose whether screenshots and screen recording are allowed in updated apps. Devices sync online and keep the last setting offline.",14);
   TextView policyStatus=new TextView(this);policyStatus.setTextSize(16);body.addView(policyStatus);
   Button allow=button("Allow screenshots",()->{}),block=button("Block screenshots",()->{});
   allow.setOnClickListener(v->screenshotSetting(policyStatus,allow,block,Boolean.TRUE));
   block.setOnClickListener(v->screenshotSetting(policyStatus,allow,block,Boolean.FALSE));
   screenshotSetting(policyStatus,allow,block,null);
   label("Member management",18);
   Button refresh=button("Refresh members",()->{});
   refresh.setOnClickListener(v->call(refresh,status,"/v1/owner/summary",null,true));
   ownerMembers=new LinearLayout(this);ownerMembers.setOrientation(LinearLayout.VERTICAL);body.addView(ownerMembers);
   call(refresh,status,"/v1/owner/summary",null,true);
  }else if(mode.equals("Membership")){
   Button check=button("Check membership",()->{});check.setOnClickListener(v->call(check,status,"/v1/me",null,true));check.setEnabled(AccountClient.ENABLED);
   ownerButton=button("Owner Centre",()->screen("Owner Centre"));ownerButton.setVisibility(android.view.View.GONE);
   call(check,status,"/v1/me",null,true);
   Button logout=button("Sign out",()->{});logout.setOnClickListener(v->call(logout,status,"/v1/logout",data(),true));logout.setEnabled(AccountClient.ENABLED);
  }else if(mode.equals("Register")){
   EditText name=field("Full name",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PERSON_NAME),email=field("Email address",emailType),password=field("Password (12–128 characters)",passType),confirm=field("Confirm password",passType);
   EditText city=field("City *",InputType.TYPE_CLASS_TEXT),address=field("Address (optional)",InputType.TYPE_CLASS_TEXT),whatsapp=field("WhatsApp (optional)",InputType.TYPE_CLASS_PHONE);
   label("Profile details are submitted to Slashview for account administration. Address and WhatsApp are optional.",14);
   label("Email verification and administrator approval are required. Three calendar months free after approval, then USD $1 per month. No automatic payment.",16);
   CheckBox[] consent=new CheckBox[3];String[] labels={"I accept the Terms of Service","I acknowledge the Privacy Policy","I accept the trial and monthly renewal terms"};
   for(int i=0;i<3;i++){consent[i]=new CheckBox(this);consent[i].setText(labels[i]);consent[i].setSaveEnabled(false);body.addView(consent[i]);}
   Button b=button("Request registration",()->{});b.setEnabled(AccountClient.ENABLED);b.setOnClickListener(v->{String p=value(password);if(value(name).trim().isEmpty()||value(city).trim().isEmpty()){status.setText("Enter your full name and city.");return;}if(p.length()<12||p.length()>128||!p.equals(value(confirm))||!consent[0].isChecked()||!consent[1].isChecked()||!consent[2].isChecked()){status.setText("Confirm password and accept all required terms.");return;}call(b,status,"/v1/register",data("name",value(name),"email",value(email),"password",p,"city",value(city),"address",value(address),"whatsapp",value(whatsapp),"termsAccepted",true,"privacyAcknowledged",true,"pricingAccepted",true,"policyVersion","review-1"),false);password.setText("");confirm.setText("");});
  }else if(mode.equals("Verify email")||mode.equals("Reset password")){
   boolean reset=mode.equals("Reset password");String prefix=reset?"/v1/recovery":"/v1/verification";
   EditText email=field("Email address",emailType);Button send=button("Request email code",()->{});send.setEnabled(AccountClient.ENABLED);send.setOnClickListener(v->call(send,status,prefix+"/request",data("email",value(email)),false));
   EditText code=field("Code received by email",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);EditText password=reset?field("New password",passType):null;
   Button confirm=button(reset?"Reset password":"Verify email",()->{});confirm.setEnabled(AccountClient.ENABLED);confirm.setOnClickListener(v->{call(confirm,status,prefix+"/confirm",reset?data("code",value(code).trim(),"password",value(password)):data("code",value(code).trim()),false);code.setText("");if(password!=null)password.setText("");});
  }else{
   EditText email=field("Email address",emailType),password=field("Password",passType);
   Button b=button("Sign in",()->{});b.setEnabled(AccountClient.ENABLED);b.setOnClickListener(v->{call(b,status,"/v1/login",data("email",value(email),"password",value(password),"deviceId",client.deviceId()),false);password.setText("");});
   Button google=button("Continue with Google",()->{});google.setEnabled(AccountClient.ENABLED&&!GOOGLE_CLIENT_ID.isEmpty());google.setOnClickListener(v->googleSignIn(google,status));
   label("Register with Google for automatic approval and three months free. Email/password registration is not yet available.",14);
  }
  button("Register",()->screen("Register"));button("Sign in",()->screen("Sign in"));button("Verify email",()->screen("Verify email"));button("Forgot password",()->screen("Reset password"));button("Membership",()->screen("Membership"));button("Message Centre",()->screen("Message Centre")).setEnabled(AccountClient.ENABLED);if(!ownerNotifications&&!mode.equals("Owner Centre")&&!mode.equals("Notifications"))button("Notifications",()->screen("Notifications")).setEnabled(AccountClient.ENABLED);button("Help & Support",()->startActivity(new android.content.Intent(this,SupportActivity.class)));button("Return to library",this::finish);
 }
 private void showOwnerMembers(org.json.JSONArray recent,Button refresh,TextView status){
  ownerMembers.removeAllViews();
  TextView title=new TextView(this);
  title.setText("Recent members ("+recent.length()+")");
  ownerMembers.addView(title);
  for(int i=0;i<recent.length();i++){
   JSONObject member=recent.optJSONObject(i);
   if(member==null)continue;
   String state=member.optString("status"),name=member.optString("name");
   boolean verified=member.optInt("verified")==1;
   TextView details=new TextView(this);
   details.setPadding(0,dp(12),0,dp(4));
   String summary=name+" — "+state+(verified?"":" (email unverified)");
   if(!member.isNull("trial_until"))summary+="\nTrial ends: "+member.optString("trial_until");
   if(!member.isNull("paid_until"))summary+="\nPaid until: "+member.optString("paid_until");
   details.setText(summary);
   ownerMembers.addView(details);

   if(!verified||member.optBoolean("self")||(!state.equals("pending")&&!state.equals("approved")))continue;
   boolean approve=state.equals("pending");
   String action=approve?"Approve and start trial":"Reset authorized devices";
   Button control=new Button(this);
   control.setAllCaps(false);
   control.setText(action);
   ownerMembers.addView(control);
   control.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
     .setTitle(action)
     .setMessage(approve?"Start the three-month trial for "+name+"?":
       "Sign "+name+" out on all devices and free their device slots?")
     .setNegativeButton("Cancel",null)
     .setPositiveButton("Confirm",(dialog,which)->ownerMemberAction(control,refresh,status,member.optString("id"),approve))
     .show());
  }
 }
 private void ownerMemberAction(Button control,Button refresh,TextView status,String id,boolean approve){
  int version=generation;
  control.setEnabled(false);
  status.setText("Saving…");
  worker.execute(()->{
   String message;
   boolean approved=false;
   try{
    String path=approve?"/v1/owner/approve":"/v1/owner/devices/reset";
    AccountClient.Result result=client.request(path,data("id",id),client.session());
    message=result.body.optString(result.ok()?"message":"error","Request failed");
    approved=approve&&result.ok();
   }catch(Exception e){message="Could not confirm the change. Refresh before trying again.";}
   final String outcome=message;
   final boolean reload=approved;
   runOnUiThread(()->{
    if(isFinishing()||isDestroyed()||generation!=version)return;
    if(reload){
     control.setText("Approved");
     refresh.setEnabled(true);
    }else control.setEnabled(true);
    status.setText(outcome);
   });
  });
 }
 private void screenshotSetting(TextView status,Button allow,Button block,Boolean choice){
  int version=generation;allow.setEnabled(false);block.setEnabled(false);status.setText("Connecting…");
  worker.execute(()->{
   String message;
   try{
    AccountClient.Result response=client.request(choice==null?"/v1/screenshot-policy":"/v1/owner/screenshot-policy",choice==null?null:data("allowScreenshots",choice),choice==null?"":client.session());
    if(response.ok() && response.body.opt("allowScreenshots") instanceof Boolean){
     boolean enabled=response.body.getBoolean("allowScreenshots");
     ScreenshotPolicy.save(this,enabled);
     message=(choice==null?"Current setting: ":"Saved: ")+(enabled?"screenshots allowed":"screenshots blocked");
    }else message=response.body.optString("error","Could not save screenshot setting.");
   }catch(Exception e){message="Could not connect. Screenshot setting unchanged.";}
   final String result=message;
   runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&generation==version){status.setText(result);allow.setEnabled(true);block.setEnabled(true);}});
  });
 }
 private void googleSignIn(Button button,TextView status){
  if(!AccountClient.ENABLED||GOOGLE_CLIENT_ID.isEmpty())return;
  LinearLayout profile=new LinearLayout(this);profile.setOrientation(1);profile.setPadding(dp(20),0,dp(20),0);
  EditText city=new EditText(this),address=new EditText(this),whatsapp=new EditText(this);city.setHint("City (required for new accounts)");address.setHint("Address (optional)");whatsapp.setHint("WhatsApp (optional)");whatsapp.setInputType(InputType.TYPE_CLASS_PHONE);profile.addView(city);profile.addView(address);profile.addView(whatsapp);
  new android.app.AlertDialog.Builder(this).setTitle("Google account and membership").setView(profile)
   .setMessage("Review the published Terms of Service and Privacy Policy before continuing. New verified Google accounts receive automatic approval and three free calendar months, then USD $1 monthly manual renewal. No automatic charges. Accept all three to continue.")
   .setNegativeButton("Cancel",null).setPositiveButton("Accept and continue",(dialog,which)->{
    button.setEnabled(false);int version=generation;status.setText("Connecting…");
    worker.execute(()->{try{
     AccountClient.Result r=client.request("/v1/google/nonce",data(),"");
     if(!r.ok()){final String message="Google service: "+r.body.optString("error","Request failed")+" (HTTP "+r.status+")";runOnUiThread(()->{if(!isDestroyed()&&generation==version){status.setText(message);button.setEnabled(true);}});return;}String nonce=r.body.getString("nonce");
     runOnUiThread(()->{if(isDestroyed()||isFinishing()||generation!=version)return;
      try{
       googleCancel=new android.os.CancellationSignal();
       com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption option=new com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder(GOOGLE_CLIENT_ID).setNonce(nonce).build();
       androidx.credentials.GetCredentialRequest request=new androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(option).build();
       androidx.credentials.CredentialManager.create(this).getCredentialAsync(this,request,googleCancel,getMainExecutorCompat(),new androidx.credentials.CredentialManagerCallback<androidx.credentials.GetCredentialResponse,androidx.credentials.exceptions.GetCredentialException>(){
        public void onResult(androidx.credentials.GetCredentialResponse response){
         if(isDestroyed()||isFinishing()||generation!=version)return;
         try{androidx.credentials.Credential credential=response.getCredential();
          if(!(credential instanceof androidx.credentials.CustomCredential))throw new Exception();
          String type=credential.getType();
          if(!com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL.equals(type))throw new Exception();
          String idToken=com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(credential.getData()).getIdToken();
          call(button,status,"/v1/google/login",data("idToken",idToken,"city",value(city),"address",value(address),"whatsapp",value(whatsapp),"deviceId",client.deviceId(),"termsAccepted",true,"privacyAcknowledged",true,"pricingAccepted",true,"policyVersion","review-1"),false);
         }catch(Exception e){status.setText("Google credential unavailable.");button.setEnabled(true);}
        }
        public void onError(androidx.credentials.exceptions.GetCredentialException error){if(!isDestroyed()&&generation==version){status.setText(error instanceof androidx.credentials.exceptions.GetCredentialCancellationException?"Google sign-in cancelled.":error instanceof androidx.credentials.exceptions.NoCredentialException?"No eligible Google account found. Check Google Play services and your Google account.":"Google sign-in provider error: "+error.getClass().getSimpleName());button.setEnabled(true);}}
       });
      }catch(Exception e){status.setText("Google sign-in unavailable.");button.setEnabled(true);}
     });
    }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&generation==version){status.setText("Google sign-in unavailable.");button.setEnabled(true);}});}});
   }).show();
 }
 private java.util.concurrent.Executor getMainExecutorCompat(){return command->runOnUiThread(command);}
 @Override public void onCreate(Bundle b){super.onCreate(b);client=new AccountClient(this);ScreenshotPolicy.apply(this,getWindow());screen(client.session().isEmpty()?"Sign in":"Membership");}
 @Override protected void onDestroy(){generation++;if(googleCancel!=null)googleCancel.cancel();worker.shutdown();super.onDestroy();}
}
