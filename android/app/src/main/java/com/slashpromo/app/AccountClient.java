package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import org.json.JSONObject;

final class AccountClient {
 // Review build only. Never turn on before staging, policy publication and security tests.
 static final boolean ENABLED = true;
 private static final String BASE = "https://slashview-api.slashview.workers.dev";
 static URL shortCaseChapterUrl(ShortCaseChapter chapter) throws java.net.MalformedURLException {
  return new URL(BASE + "/v1/short-cases/content/" + chapter.id + ".html");
 }
 HttpsURLConnection bookConnection(PrivateBookDownload.Part part,int piece,String token,long bytes) throws Exception {
  if (part.edition == BookEdition.CMDT && (!token.equals(session()) || !ExamPolicy.originalPdf(context)))
   throw new SecurityException("Original CMDT permission required");
  if (bytes <= 0 || bytes > BookRefresh.BOOK_LIMIT || piece < 0 || (long)piece * PrivateBookDownload.PIECE >= bytes) throw new IllegalArgumentException("Unknown book segment");
  String path=part.edition.access.substring(0,part.edition.access.lastIndexOf('/'))+"/download/"+part.type+"/"+piece;
  HttpsURLConnection c=(HttpsURLConnection)new URL(BASE+path).openConnection();
  c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(15000);c.setReadTimeout(45000);
  c.setRequestProperty("Accept-Encoding","identity");c.setRequestProperty("Authorization","Bearer "+token);
  c.setRequestProperty("X-Slashview-Exam","2");
  c.setRequestProperty("X-Slashview-Treatment","1");
  c.setRequestProperty("X-Slashview-Installation",deviceId());return c;
 }
 private static final String ALIAS = "slashview.account.session.v1";
 static final String ACCOUNT_PREFS = "slashview_account_v1";
 private final SharedPreferences prefs;
 private final Context context;
 AccountClient(Context c){context=c.getApplicationContext();prefs=c.getSharedPreferences(ACCOUNT_PREFS,Context.MODE_PRIVATE);}
 synchronized String deviceId(){
  String id=prefs.getString("installation",null);
  if(id!=null&&id.matches("[a-f0-9]{64}"))return id;
  byte[] b=new byte[32];new SecureRandom().nextBytes(b);
  StringBuilder s=new StringBuilder();for(byte v:b)s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));
  id=s.toString();if(!prefs.edit().putString("installation",id).commit())throw new IllegalStateException("Cannot save installation");
  return id;
 }
 private SecretKey key() throws Exception {
  KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
  if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
  KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
  g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
  return g.generateKey();
 }
 synchronized void saveSession(String token) throws Exception {
  if(!token.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Invalid session");
  Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());
  String record=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(token.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
  DictionaryRequests.stop(context);
  synchronized(ScreenshotPolicy.class){
   if(!prefs.edit().remove(ScreenshotPolicy.GRANT).putString("session",record).commit())throw new IllegalStateException("Cannot save session");
   ScreenshotPolicy.sessionChanged(context);
  }
 }
 synchronized String session() {
  try{String record=prefs.getString("session","");if(record.isEmpty())return "";String[] parts=record.split(":");if(parts.length!=2)throw new Exception();
   Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
   String token=new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);if(!token.matches("[a-f0-9]{64}"))throw new Exception();return token;
  }catch(Exception e){return "";}
 }
 HttpsURLConnection mrcpConnection(String token,MrcpBank.Edition edition) throws Exception {
  if(token.isEmpty() || !token.equals(session()))throw new SecurityException();
  HttpsURLConnection c=(HttpsURLConnection)new URL(BASE+edition.route).openConnection();
  c.setConnectTimeout(12000); c.setReadTimeout(30000);
  c.setInstanceFollowRedirects(false); c.setUseCaches(false);
  c.setRequestProperty("Accept-Encoding","identity");
  c.setRequestProperty("Authorization","Bearer "+token);
  c.setRequestProperty("X-Slashview-Installation",deviceId());
  return c;
 }
 void clearSession(){DictionaryRequests.stop(context);OxfordClinicalOffline.mrcp(context,this).revoke();new OxfordClinicalOffline(context,this,BookEdition.EXAM).revoke();synchronized(ScreenshotPolicy.class){
   prefs.edit().remove("session").remove(ScreenshotPolicy.GRANT).apply();
   ScreenshotPolicy.sessionChanged(context);
  }
  new ShortCaseOffline(context,this).revoke();new LongCaseOffline(context,this).revoke();new OxfordClinicalOffline(context,this).revoke();new OxfordClinicalOffline(context,this,BookEdition.CMDT).revoke();new OxfordClinicalOffline(context,this,BookEdition.DAVIDSON).revoke();new OxfordClinicalOffline(context,this,BookEdition.TIPS).revoke();OxfordClinicalOffline.smartMonitor(context,this).revoke();}
 static final class Result {
  final int status;final JSONObject body;
  Result(int s,JSONObject b){status=s;body=b;}
  boolean ok(){return status>=200&&status<300;}
 }
 static boolean isInsightsPath(String path) {
  if (path == null) return false;
  String days = "(?:1|7|30|90)";
  return path.matches("/v1/insights(?:/consent|/sync)?")
          || path.matches("/v1/owner/insights\\?days=" + days)
          || path.matches("/v1/owner/insights/member\\?days=" + days + "&id=[0-9a-f]{32}")
          || path.matches("/v1/owner/insights/members\\?days=" + days
                  + "&q=[A-Za-z0-9%+_.~*\\-]{0,1200}&after=(?:[0-9a-f]{32})?");
 }
 static boolean isAllowedMessagePath(String path) {
  return path != null && path.matches("/v1/messages(?:/[0-9a-f-]{36}(?:\\?before=[0-9]{1,16})?|/members\\?q=[A-Za-z0-9%+_.~*\\-]{1,1200}|/broadcast|\\?(?:before=[0-9]{1,16}(?:&notifications=1)?(?:&sent=1)?|notifications=1(?:&sent=1)?|sent=1))?");
 }
 Result request(String path,JSONObject payload,String token) throws Exception {
  if(!ENABLED)throw new IllegalStateException("Account service is not enabled");
  boolean capture=ScreenshotPolicy.MEMBER.equals(path)||ScreenshotPolicy.DIRECTORY.equals(path)||ScreenshotPolicy.CHANGE.equals(path);
  if(capture && (token==null||token.isEmpty()||!token.equals(session())||(payload==null)!=ScreenshotPolicy.MEMBER.equals(path)))
   throw new IllegalArgumentException("Invalid screenshot request");
  boolean accountPath=capture||path.matches("/v1/(register|login|me|logout|verification/request|verification/confirm|recovery/request|recovery/confirm|google/nonce|google/login|smart-monitor/access|owner/smart-monitor|owner/summary|owner/approve|owner/devices/reset|owner/registration-policy|registration-policy|owner/screenshot-policy|screenshot-policy)");
  boolean dictionaryPath=DictionaryRequests.path(path);
  if(dictionaryPath && (payload==null || token==null || token.isEmpty() || !token.equals(session())))
   throw new IllegalArgumentException("Invalid dictionary request");
  boolean messagePath=isAllowedMessagePath(path);
  boolean insightsPath=isInsightsPath(path);
  if(insightsPath && ((payload!=null)!=("/v1/insights/sync".equals(path)||"/v1/insights/consent".equals(path))
      || token==null || token.isEmpty() || !token.equals(session()))) throw new IllegalArgumentException("Invalid analytics request");
  boolean mlcPath=path.matches("/v1/mlc/profile|/v1/owner/mlc(?:/(?:assign|suspend|hospital)|\\?q=[A-Za-z0-9%+_.~*\\-]{1,1200})?");
  boolean shortCasePath=ShortCaseService.isJsonPath(path);
  boolean longCasePath=LongCaseService.isJsonPath(path);
  boolean examPolicy="/v1/owner/exam-preparation/policy".equals(path);
  if(examPolicy && (payload==null || token==null || token.isEmpty() || !token.equals(session())))
   throw new IllegalArgumentException("Signed-in owner session required");
  String treatmentRoot="/v1/exam-preparation/treatment/";
  boolean treatmentPath=path.startsWith(treatmentRoot) && TreatmentSearch.SYSTEMS.contains(path.substring(treatmentRoot.length()));
  if(treatmentPath && (payload!=null || token==null || token.isEmpty() || !token.equals(session())))
   throw new IllegalArgumentException("Signed-in treatment request required");
  boolean oxfordClinicalPath=examPolicy||treatmentPath||OxfordClinicalService.isJsonPath(path)||BookEdition.CMDT.allows(path)||BookEdition.DAVIDSON.allows(path)||BookEdition.TIPS.allows(path)||BookEdition.EXAM.allows(path);
  if(!dictionaryPath&&!insightsPath&&!accountPath&&!messagePath&&!mlcPath&&!shortCasePath&&!longCasePath&&!oxfordClinicalPath)throw new IllegalArgumentException("Invalid endpoint");
  int responseLimit=treatmentPath?768*1024:mlcPath||ShortCaseService.TOPICS.equals(path)?1048576:insightsPath||messagePath||shortCasePath||longCasePath||oxfordClinicalPath?262144:65536;
  HttpsURLConnection c=(HttpsURLConnection)new URL(BASE+path).openConnection();
  try{
   c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);c.setUseCaches(false);
   c.setRequestProperty("Accept","application/json");
   if(treatmentPath)c.setRequestProperty("X-Slashview-Study","2");
   if(oxfordClinicalPath || shortCasePath || longCasePath){
    c.setRequestProperty("X-Slashview-Exam","2");
    c.setRequestProperty("X-Slashview-Treatment","1");
   }
   if(token!=null&&!token.isEmpty()){
    c.setRequestProperty("Authorization","Bearer "+token);
   }
   if((token!=null&&!token.isEmpty())||path.equals("/v1/login")||path.equals("/v1/google/login")){
    c.setRequestProperty("X-Slashview-Installation",deviceId());
   }
   if(payload!=null){c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");byte[] data=payload.toString().getBytes(StandardCharsets.UTF_8);c.setFixedLengthStreamingMode(data.length);try(java.io.OutputStream out=c.getOutputStream()){out.write(data);}}
   int status=c.getResponseCode();
   if((ShortCaseService.ACCESS.equals(path)||ShortCaseService.TOPICS.equals(path)||LongCaseService.ACCESS.equals(path)||OxfordClinicalService.ACCESS.equals(path)||BookEdition.CMDT.access.equals(path)||BookEdition.DAVIDSON.access.equals(path)||BookEdition.TIPS.access.equals(path)||BookEdition.EXAM.access.equals(path)) && (status==401 || status==403))
    return new Result(status,new JSONObject().put("error","Book access requires an approved account."));
   if(status>=300&&status<400)throw new Exception("Unexpected redirect");
   InputStream raw=status>=400?c.getErrorStream():c.getInputStream();if(raw==null)throw new Exception("Empty response");
   try(InputStream in=raw;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(out.size()+n>responseLimit)throw new Exception("Response too large");out.write(buffer,0,n);}return new Result(status,new JSONObject(out.toString("UTF-8")));}
  }finally{c.disconnect();}
 }
}
