package com.slashpromo.app;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import org.json.JSONObject;

/** Independent 30-day offline ticket. No book bytes or passwords are stored here. */
final class LongCaseOffline {
    static final long VALIDITY=30L*24*60*60*1000;
    private static final String ALIAS="slashview.longcases.approval.v1";
    private final Context context;
    private final AccountClient client;
    private final AtomicFile ticket;

    LongCaseOffline(Context context,AccountClient client){
        this.context=context.getApplicationContext();this.client=client;
        File folder=new File(context.getNoBackupFilesDir(),"long-cases-private-v1");
        if(!folder.isDirectory())folder.mkdirs();
        ticket=new AtomicFile(new File(folder,"approval"));
    }
    private SecretKey deviceKey() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(ALIAS))return (SecretKey)store.getKey(ALIAS,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return gen.generateKey();
    }
    private String binding(String token) throws Exception {
        if(token.isEmpty()||!token.equals(client.session()))throw new Exception("Session changed");
        byte[] b=MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        return ALIAS+":"+client.deviceId()+":"+MlcCrypto.hex(b);
    }
    private int boot(){
        return Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
    }
    void accept(String account,int revision,String token) throws Exception {
        if(!account.matches("[a-f0-9]{32}")||revision<1)throw new Exception("Invalid approval");
        long wall=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        JSONObject record=new JSONObject().put("account",account).put("revision",revision)
                .put("wall",wall).put("elapsed",elapsed).put("boot",boot());
        MlcAuthorization.write(ticket,MlcCrypto.encrypt(record.toString().getBytes(StandardCharsets.UTF_8),
                deviceKey(),binding(token)));
    }
    String current(String token) throws Exception {
        byte[] bytes=MlcCrypto.decrypt(MlcAuthorization.readBounded(ticket,2048),deviceKey(),binding(token));
        JSONObject state;
        try{state=new JSONObject(new String(bytes,StandardCharsets.UTF_8));}
        finally{MlcCrypto.wipe(bytes);}
        long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        long start=state.getLong("wall");
        if(now<start||now-start>=VALIDITY)throw new Exception("Reconnect to renew approval");
        if(boot()==state.getInt("boot") &&
                (elapsed<state.getLong("elapsed") || elapsed-state.getLong("elapsed")>=VALIDITY))
            throw new Exception("Offline approval expired");
        String account=state.getString("account");
        if(!account.matches("[a-f0-9]{32}")||state.getInt("revision")<1)
            throw new Exception("Approval is invalid");
        return account;
    }
    private static String studySystem(String system) throws Exception {
        if(!"respiratory".equals(system)&&!"cardiovascular".equals(system))throw new Exception("Invalid system");
        return system;
    }
    private AtomicFile studyFile(String account,String system) throws Exception {
        if(!account.matches("[a-f0-9]{32}"))throw new Exception("Invalid account");
        return new AtomicFile(new File(context.getNoBackupFilesDir(),"long-cases-private-v1/"+account+"-"+studySystem(system)+"-study.enc"));
    }
    private String studyBinding(String account,String token,String system) throws Exception {
        if(!account.equals(current(token)))throw new Exception("Offline approval required");
        return binding(token)+":"+studySystem(system)+"-study:"+account;
    }
    void saveStudy(String account,String token,JSONObject pack) throws Exception {
        String system=studySystem(pack.getString("system"));
        byte[] bytes=pack.toString().getBytes(StandardCharsets.UTF_8);
        try{
            if(bytes.length>250_000)throw new Exception("Study download too large");
            MlcAuthorization.write(studyFile(account,system),MlcCrypto.encrypt(bytes,deviceKey(),studyBinding(account,token,system)));
        }finally{MlcCrypto.wipe(bytes);}
    }
    JSONObject readStudy(String account,String token) throws Exception { return readStudy(account,token,"respiratory"); }
    JSONObject readStudy(String account,String token,String system) throws Exception {
        byte[] bytes=MlcCrypto.decrypt(MlcAuthorization.readBounded(studyFile(account,system),262144),deviceKey(),studyBinding(account,token,system));
        try{return new JSONObject(new String(bytes,StandardCharsets.UTF_8));}
        finally{MlcCrypto.wipe(bytes);}
    }
    void revoke(){ticket.delete();}
}
