package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Independent, default-off permission for the current signed-in session on this phone. */
final class DictionaryRequests {
    static final String SUBMIT="/v1/dictionary/misses", LIST="/v1/owner/dictionary/list",
            STATUS="/v1/owner/dictionary/status";
    static final long DAY=86400000L, GRACE=15000L;
    private static final String VERSION="misses-v1", PREFS="dictionary_misses_v1";
    private static final Pattern BLOCKED=Pattern.compile(
            "\\b(?:i|im|my|me|we|our|he|she|his|her|you|your|name|patient|patients|doctor|dr|mr|mrs|miss|prof|address|phone|email|contact|cnic|dob|age|aged|years|old|born|mobile|hospital|ward|bed|record|file|id|whatsapp|www|com|https?|gmail|password|secret|token|son|daughter|father|mother|wife|husband|male|female|boy|girl|case|suffering|please|have|has|am|feeling|live|living)\\b");
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final AtomicBoolean busy=new AtomicBoolean();
    private final SharedPreferences prefs;
    private final AccountClient client;

    DictionaryRequests(Context context) {
        prefs=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        client=new AccountClient(context);
    }

    static boolean path(String path) {
        return SUBMIT.equals(path)||LIST.equals(path)||STATUS.equals(path);
    }
    static String clean(String raw) {
        if(raw==null || raw.length()>80)return "";
        String s=raw.replace('’','\'');
        if(!s.matches("[a-zA-Z '-]+"))return "";
        s=s.toLowerCase(Locale.ROOT).trim().replaceAll(" +"," ");
        if(s.length()<3 || s.length()>60 || s.split(" ").length>5 || BLOCKED.matcher(s).find()
            || !s.matches("[a-z]+(?:[ '-][a-z]+)*") || s.matches(".*(.)\\1{3}.*"))return "";
        return s;
    }
    static boolean eligible(boolean submitted,boolean allPacks,String mode,String filter,String raw) {
        return submitted && allPacks && "All".equals(mode) && filter.isEmpty() && !clean(raw).isEmpty();
    }
    private static String digest(String value) {
        try {
            byte[] result=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return android.util.Base64.encodeToString(result,android.util.Base64.NO_WRAP);
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    static void stop(Context c) {
        SharedPreferences prefs=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        synchronized(DictionaryRequests.class){prefs.edit().clear().apply();}
    }
    boolean enabled() {return prefs.contains("permission") && matches(client.session());}
    boolean matches(String token) {
        return token!=null && !token.isEmpty() && digest(VERSION+token).equals(prefs.getString("permission",""));
    }
    boolean start(String token) {
        synchronized(DictionaryRequests.class){
            if(token.isEmpty()||!token.equals(client.session()))return false;
            prefs.edit().clear().putString("permission",digest(VERSION+token)).apply();
            return true;
        }
    }
    private static long day(long now){ return (now+18000000L)/DAY; }
    private void prune(long now) {
        SharedPreferences.Editor edit=prefs.edit();
        for(Map.Entry<String,?> entry:prefs.getAll().entrySet()) {
            String key=entry.getKey();
            if(key.startsWith("sent.") && prefs.getLong(key,0)!=day(now))edit.remove(key);
            if(key.startsWith("pending.")){
                try {
                    long at=new JSONObject((String)entry.getValue()).getLong("at");
                    if(at>now+60000L || at<now-7*DAY)edit.remove(key);
                } catch(Exception ignored){edit.remove(key);}
            }
        }
        edit.apply();
    }
    // Only a deliberately submitted, empty, unfiltered search may reach this method.
    String queue(String raw,String token,long now) {
        synchronized(DictionaryRequests.class){
            String term=clean(raw);
            if(term.isEmpty()||!matches(token)||!token.equals(client.session()))return "";
            prune(now);
            String key=digest(term);
            if(prefs.contains("pending."+key)||prefs.contains("sent."+key)||prefs.getAll().size()>=41)return "";
            try{
                JSONObject request=new JSONObject().put("at",now).put("term",term)
                        .put("receipt",UUID.randomUUID().toString()).put("consent",VERSION);
                prefs.edit().putString("pending."+key,request.toString()).apply();
                return key;
            }catch(Exception e){return "";}
        }
    }
    boolean undo(String key,long now) {
        synchronized(DictionaryRequests.class){
            try {
                JSONObject row=new JSONObject(prefs.getString("pending."+key,""));
                if(now>=row.getLong("at")+GRACE)return false;
                prefs.edit().remove("pending."+key).apply();return true;
            }catch(Exception e){return false;}
        }
    }
    static void later(Context context) {
        Context app=context.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(()->flush(app),GRACE+200);
    }
    static void flush(Context context) {
        SharedPreferences p=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
        if(!p.contains("permission") || p.getAll().size()<2 || !busy.compareAndSet(false,true))return;
        Context app=context.getApplicationContext();
        IO.execute(()->{
            try{new DictionaryRequests(app).send(System.currentTimeMillis());}
            finally{busy.set(false);}
        });
    }
    void send(long now) {
        String token=client.session();
        if(!matches(token))return;
        Set<String> keys;
        synchronized(DictionaryRequests.class){
            prune(now);
            keys=new HashSet<>(prefs.getAll().keySet());
        }
        for(String key:keys){
            if(!key.startsWith("pending."))continue;
            try {
                String raw=prefs.getString(key,"");
                if(raw.isEmpty())continue;
                JSONObject row=new JSONObject(raw);
                if(now<row.getLong("at")+GRACE)continue;
                row.remove("at");
                if(!matches(token)||!token.equals(client.session())||!raw.equals(prefs.getString(key,"")))return;
                AccountClient.Result result=client.request(SUBMIT,row,token);
                boolean accepted=result.ok() && result.body.optBoolean("accepted");
                if(!accepted && result.status!=400)return;
                synchronized(DictionaryRequests.class) {
                    if(!matches(token)||!raw.equals(prefs.getString(key,"")))return;
                    prefs.edit().remove(key).putLong("sent."+key.substring(8),day(now)).apply();
                }
            } catch(Exception transientFailure){return;}
        }
    }
}
