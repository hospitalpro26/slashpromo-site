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
 private final ExecutorService worker=Executors.newFixedThreadPool(2);
 private int generation=0;
 private boolean examGoogle;
 private Button ownerButton;
 private TextView sharingSummary;
 void updateSharingSummary(){
  if(sharingSummary!=null)sharingSummary.setText(StudySharing.summary(this));
 }
 @Override protected void onResume(){super.onResume();updateSharingSummary();}
 boolean onMembershipScreen(){return ownerButton!=null;}
 private static final String GOOGLE_CLIENT_ID="166627999058-jhqsuk4urhlalnlcrhh98djdoh0lui5l.apps.googleusercontent.com"; // public web OAuth client ID, provision before enabling
 private android.os.CancellationSignal googleCancel;
 private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
 private void label(String s,int size){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);body.addView(t);}
 private EditText field(String hint,int type){EditText e=new EditText(this);e.setHint(hint);e.setInputType(type);e.setSaveEnabled(false);e.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);body.addView(e);return e;}
 private Button button(String s,Runnable r){Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setOnClickListener(v->r.run());body.addView(b);return b;}
 private JSONObject data(Object... pairs){JSONObject o=new JSONObject();try{for(int i=0;i<pairs.length;i+=2)o.put((String)pairs[i],pairs[i+1]);}catch(Exception e){throw new IllegalArgumentException(e);}return o;}
 private String value(EditText e){return e.getText().toString();}
 private void call(Button b,TextView status,String path,JSONObject payload,boolean authenticated){
  b.setEnabled(false);status.setText("Connecting…");int version=generation;
  worker.execute(()->{
   String message;boolean owner=false;boolean signedIn=false;boolean submitted=false, registrationClosed=false, googleProfile=false;
   try{
    String token=authenticated?client.session():"";
    AccountClient.Result r=client.request(path,payload,token);
    if(path.equals("/v1/me") && getApplication() instanceof SlashviewApplication)
      ((SlashviewApplication)getApplication()).sharing.verified(token,r);
    googleProfile=path.equals("/v1/google/login") && "google_profile_required".equals(r.body.optString("code"));
    if(path.equals("/v1/register")){submitted=r.ok(); registrationClosed="email_registration_unavailable".equals(r.body.optString("code"));}
    if(r.ok()&&(path.equals("/v1/login")||path.equals("/v1/google/login"))&&r.body.has("token")){client.saveSession(r.body.getString("token"));signedIn=true;message="Signed in. Checking membership…";}
    else if(r.ok()&&path.equals("/v1/me")){JSONObject a=r.body.getJSONObject("account");owner="owner".equals(r.body.optString("membership"));message="Membership: "+r.body.optString("membership")+"\nTrial ends: "+a.optString("trial_until")+"\nPaid until: "+a.optString("paid_until");}
    else{if(authenticated&&r.status==401){
     client.clearSession();message="Your session ended. Sign in again to continue.";
    }else if(examGoogle && r.status==409 && path.equals("/v1/google/login")){
     message="This address already belongs to another membership. Contact the owner for help with Google registration.";
    }else message=r.body.optString(r.ok()?"message":"error",r.ok()?"Request completed":"Request failed");}
   }catch(Exception e){message="Account service unavailable. Your library is unchanged.";}
   final String result=message;final boolean showOwner=owner;final boolean collectProfile=googleProfile, openMembership=signedIn, registrationSubmitted=submitted, reloadRegistration=registrationClosed;runOnUiThread(()->{if(!isFinishing()&&!isDestroyed()&&generation==version){if(collectProfile){googleProfile(b,status,payload.optString("idToken"));return;}if(openMembership){if(examGoogle)finish();else screen("Membership");return;}if(registrationSubmitted){renderScreen("Password sign in",null,payload.optString("email"),result);return;}if(reloadRegistration){screen("Register");return;}status.setText(result);b.setEnabled(AccountClient.ENABLED);if(ownerButton!=null)ownerButton.setVisibility(showOwner?android.view.View.VISIBLE:android.view.View.GONE);}});
  });
 }
 private void signOut() {
  String token = client.session();
  client.clearSession();
  screen("Sign in");
  if (!token.isEmpty()) {
   worker.execute(() -> {
    try { client.request("/v1/logout", data(), token); }
    catch (Exception unavailable) { /* Local sign-out also works without a connection. */ }
   });
  }
 }
 private void screen(String mode){renderScreen(mode,null,"","");}
 private void loadRegistrationPolicy(TextView status){
  int version=generation;
  worker.execute(()->{
   JSONObject policy=null;
   try{AccountClient.Result r=client.request("/v1/registration-policy",null,"");
    if(r.ok() && r.body.opt("emailEnabled") instanceof Boolean && r.body.opt("googleEnabled") instanceof Boolean)policy=r.body;
   }catch(Exception unavailable){ }
   final JSONObject confirmed=policy;
   runOnUiThread(()->{
    if(isFinishing()||isDestroyed()||version!=generation)return;
    if(confirmed==null){
     status.setText("Could not load registration options. Check your connection and try again.");
     googleButton(status);
     button("Retry registration options",()->screen("Register"));
    }else renderScreen("Register",confirmed,"","");
   });
  });
 }
 private void googleButton(TextView status){
  Button google=button("Continue with Google",()->{});
  google.setEnabled(AccountClient.ENABLED&&!GOOGLE_CLIENT_ID.isEmpty());
  google.setOnClickListener(v->googleSignIn(google,status));
 }
 private boolean invalid(EditText field,String message){
  field.setError(message);field.requestFocus();return false;
 }
 private boolean registrationValid(EditText name,EditText email,EditText password,EditText confirm,EditText city,EditText address,EditText whatsapp){
  if(value(name).trim().isEmpty()||value(name).trim().length()>100)return invalid(name,"Enter your full name (up to 100 characters).");
  if(value(email).trim().length()>254 || !android.util.Patterns.EMAIL_ADDRESS.matcher(value(email).trim()).matches())return invalid(email,"Enter a valid email address.");
  if(value(password).length()<12||value(password).length()>128)return invalid(password,"Use 12–128 characters.");
  if(!value(password).equals(value(confirm)))return invalid(confirm,"Passwords must match.");
  if(value(city).trim().isEmpty()||value(city).trim().length()>100)return invalid(city,"Enter your city (up to 100 characters).");
  if(value(address).trim().length()>200)return invalid(address,"Use up to 200 characters.");
  String number=value(whatsapp).trim();
  if(number.length()>32||!number.matches("[+0-9 ()-]*"))return invalid(whatsapp,"Enter a phone number or leave this blank.");
  return true;
 }
 private void renderScreen(String mode,JSONObject policy,String verificationEmail,String notice){
  if(mode.equals("Owner Centre")){startActivity(new android.content.Intent(this,OwnerCentreActivity.class));return;}
  generation++;ownerButton=null;sharingSummary=null;ScrollView sc=new ScrollView(this);body=new LinearLayout(this);body.setOrientation(1);body.setPadding(dp(20),dp(24),dp(20),dp(24));sc.addView(body);setContentView(sc);sc.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());return insets;});sc.requestApplyInsets();
  label("Slashview",32);label("Read. Learn. Explore.",16);label(mode,24);
  if(!AccountClient.ENABLED)label("Design preview only. Do not enter real credentials. Nothing is submitted.",16);
  label("Your books, notes and highlights remain on this device.",14);
  int emailType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
  int passType=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD;
  TextView status=new TextView(this);status.setTextSize(16);status.setPadding(0,dp(12),0,dp(12));body.addView(status);status.setText(notice);status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
  if(examGoogle){
   label("Use your Google membership to unlock Exam Preparation with one personal code.",16);
   if(!client.session().isEmpty())label("Signing in will switch the active Slashview account. Your existing account will stay separate.",14);
   googleButton(status);
   button("Help & Support",()->startActivity(new android.content.Intent(this,SupportActivity.class)));
   button("Back",this::finish);
   return;
  }
  boolean ownerNotifications=mode.equals("Owner notifications");
  if(mode.equals("Message Centre")||mode.equals("Notifications")||ownerNotifications){
   if(ownerNotifications)button("Back to Owner Centre",()->screen("Owner Centre"));
   new MessageCentre(this,body,status,client,worker,!mode.equals("Message Centre")).open();
  }else if(mode.equals("Membership")){
   Button check=button("Check membership",()->{});check.setOnClickListener(v->call(check,status,"/v1/me",null,true));check.setEnabled(AccountClient.ENABLED);
   ownerButton=button("Owner Centre",()->screen("Owner Centre"));ownerButton.setVisibility(android.view.View.GONE);
   OwnerUi.gap(body,12);
   LinearLayout privacy=OwnerUi.card(body);
   OwnerUi.label(privacy,"PRIVACY");
   OwnerUi.gap(privacy,6);
   OwnerUi.text(privacy,"Activity sharing",19,OwnerUi.INK,true);
   OwnerUi.gap(privacy,8);
   sharingSummary=OwnerUi.text(privacy,"",15,OwnerUi.TEAL,true);
   sharingSummary.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
   updateSharingSummary();
   OwnerUi.gap(privacy,8);
   OwnerUi.text(privacy,"Optional and off by default. The Slashview owner can see your name and registration city. If you opt in, the owner can also see your shared activity under your name for up to 90 days.",14,OwnerUi.MUTED,false);
   OwnerUi.button(privacy,"Manage activity sharing",false,()->StudySharing.open(this)).setEnabled(AccountClient.ENABLED);
   call(check,status,"/v1/me",null,true);
   button("Sign out", this::signOut).setEnabled(AccountClient.ENABLED);
  }else if(mode.equals("Register")){
   if(policy==null){
    status.setText("Checking registration options…");
    if(AccountClient.ENABLED)loadRegistrationPolicy(status);
   }else{
    if(policy.optBoolean("googleEnabled"))googleButton(status);
    if(!policy.optBoolean("emailEnabled")){
     status.setText(policy.optBoolean("googleEnabled")?"Choose Continue with Google to create your account.":"Registration is currently closed.");
    }else{
   label("Register with email",20);
   EditText name=field("Full name",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PERSON_NAME),email=field("Email address",emailType),password=field("Password (12–128 characters)",passType),confirm=field("Confirm password",passType);
   EditText city=field("City *",InputType.TYPE_CLASS_TEXT),address=field("Address (optional)",InputType.TYPE_CLASS_TEXT),whatsapp=field("WhatsApp (optional)",InputType.TYPE_CLASS_PHONE);
   label("Profile details are submitted to Slashview for account administration. Address and WhatsApp are optional.",14);
   label("The owner reviews manual registration requests. Three calendar months free after approval, then USD $1 per month. No automatic payment.",16);
   CheckBox[] consent=new CheckBox[3];String[] labels={"I accept the Terms of Service","I acknowledge the Privacy Policy","I accept the trial and monthly renewal terms"};
   for(int i=0;i<3;i++){consent[i]=new CheckBox(this);consent[i].setText(labels[i]);consent[i].setSaveEnabled(false);body.addView(consent[i]);}
   Button b=button("Request registration",()->{});
   body.removeView(status);body.addView(status);
   b.setEnabled(AccountClient.ENABLED);b.setOnClickListener(v->{
    if(!registrationValid(name,email,password,confirm,city,address,whatsapp))return;
    if(!consent[0].isChecked()||!consent[1].isChecked()||!consent[2].isChecked()){status.setText("Accept all three terms to submit your registration.");return;}
    call(b,status,"/v1/register",data("name",value(name),"email",value(email).trim(),"password",value(password),"city",value(city),"address",value(address),"whatsapp",value(whatsapp),"termsAccepted",true,"privacyAcknowledged",true,"pricingAccepted",true,"policyVersion","review-1"),false);
   });
    }
   }
  }else if(mode.equals("Verify email")||mode.equals("Reset password")){
   boolean reset=mode.equals("Reset password");
   if(reset){label("For help accessing a manual account, contact Slashview support. Email codes are for existing verified email accounts.",14);
    button("Contact support",()->startActivity(new android.content.Intent(this,SupportActivity.class)));}
   String prefix=reset?"/v1/recovery":"/v1/verification";
   EditText email=field("Email address",emailType);email.setText(verificationEmail);Button send=button("Request email code",()->{});send.setEnabled(AccountClient.ENABLED);send.setOnClickListener(v->call(send,status,prefix+"/request",data("email",value(email)),false));
   EditText code=field("Code received by email",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);EditText password=reset?field("New password",passType):null;
   Button confirm=button(reset?"Reset password":"Verify email",()->{});confirm.setEnabled(AccountClient.ENABLED);confirm.setOnClickListener(v->{call(confirm,status,prefix+"/confirm",reset?data("code",value(code).trim(),"password",value(password)):data("code",value(code).trim()),false);code.setText("");if(password!=null)password.setText("");});
  }else if(mode.equals("Password sign in")){
   EditText email=field("Email address",emailType),password=field("Password",passType);
   email.setText(verificationEmail);
   Button b=button("Sign in with password",()->{});b.setEnabled(AccountClient.ENABLED);b.setOnClickListener(v->call(b,status,"/v1/login",data("email",value(email),"password",value(password),"deviceId",client.deviceId()),false));
   button("Forgot password",()->screen("Reset password"));
  }else{
   googleButton(status);
   label("Use the Google account already signed in on this phone.",14);
   Button manual=button("Register with email",()->screen("Register"));manual.setVisibility(android.view.View.GONE);
   int version=generation;
   if(AccountClient.ENABLED)worker.execute(()->{
    try{AccountClient.Result r=client.request("/v1/registration-policy",null,"");
     if(r.ok()&&r.body.optBoolean("emailEnabled"))runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()&&version==generation)manual.setVisibility(android.view.View.VISIBLE);});
    }catch(Exception unavailable){ }
   });
   button("Sign in with password",()->screen("Password sign in"));
  }
if(!mode.equals("Sign in"))button("Sign in",()->screen("Sign in"));button("Membership",()->screen("Membership"));button("Message Centre",()->screen("Message Centre")).setEnabled(AccountClient.ENABLED);if(!ownerNotifications&&!mode.equals("Owner Centre")&&!mode.equals("Notifications"))button("Notifications",()->screen("Notifications")).setEnabled(AccountClient.ENABLED);button("Help & Support",()->startActivity(new android.content.Intent(this,SupportActivity.class)));button("Return to library",this::finish);
 }
 private void googleSignIn(Button button,TextView status){
  if(!AccountClient.ENABLED||GOOGLE_CLIENT_ID.isEmpty())return;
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
          call(button,status,"/v1/google/login",data("idToken",idToken,"deviceId",client.deviceId()),false);
         }catch(Exception e){status.setText("Google credential unavailable.");button.setEnabled(true);}
        }
        public void onError(androidx.credentials.exceptions.GetCredentialException error){if(!isDestroyed()&&generation==version){status.setText(error instanceof androidx.credentials.exceptions.GetCredentialCancellationException?"Google sign-in cancelled.":error instanceof androidx.credentials.exceptions.NoCredentialException?"No eligible Google account found. Check Google Play services and your Google account.":"Google sign-in provider error: "+error.getClass().getSimpleName());button.setEnabled(true);}}
       });
      }catch(Exception e){status.setText("Google sign-in unavailable.");button.setEnabled(true);}
     });
    }catch(Exception e){runOnUiThread(()->{if(!isDestroyed()&&generation==version){status.setText("Google sign-in unavailable.");button.setEnabled(true);}});}});
 }
 private void googleProfile(Button button,TextView status,String idToken){
  LinearLayout profile=new LinearLayout(this);profile.setOrientation(1);profile.setPadding(dp(20),0,dp(20),0);
  EditText city=new EditText(this),address=new EditText(this),whatsapp=new EditText(this);
  city.setHint("City (required)");address.setHint("Address (optional)");whatsapp.setHint("WhatsApp (optional)");whatsapp.setInputType(InputType.TYPE_CLASS_PHONE);
  profile.addView(city);profile.addView(address);profile.addView(whatsapp);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Create your Google membership").setView(profile)
   .setMessage("By continuing, you accept the Terms of Service, Privacy Policy and membership terms. Three calendar months are free, then USD $1 per month with manual renewal.")
   .setNegativeButton("Cancel",null).setPositiveButton("Accept and continue",null).create();
  dialog.setOnDismissListener(d->{button.setEnabled(true);status.setText("");});
  dialog.show();
  dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   if(value(city).trim().isEmpty()||value(city).trim().length()>100){invalid(city,"Enter your city (up to 100 characters).");return;}
   if(value(address).trim().length()>200){invalid(address,"Use up to 200 characters.");return;}
   if(!value(whatsapp).trim().matches("[+0-9 ()-]{0,32}")){invalid(whatsapp,"Enter a phone number or leave this blank.");return;}
   dialog.setOnDismissListener(null);dialog.dismiss();
   call(button,status,"/v1/google/login",data("idToken",idToken,"deviceId",client.deviceId(),"city",value(city),"address",value(address),"whatsapp",value(whatsapp),"termsAccepted",true,"privacyAcknowledged",true,"pricingAccepted",true,"policyVersion","review-1"),false);
  });
 }
 private java.util.concurrent.Executor getMainExecutorCompat(){return command->runOnUiThread(command);}
 @Override public void onCreate(Bundle b){super.onCreate(b);client=new AccountClient(this);ScreenshotPolicy.protectPrivateWindow(this,getWindow());examGoogle=getIntent().getBooleanExtra("examGoogle",false);screen(examGoogle?"Exam Preparation":client.session().isEmpty()?"Sign in":"Membership");}
 @Override protected void onDestroy(){generation++;if(googleCancel!=null)googleCancel.cancel();worker.shutdown();super.onDestroy();}
}
