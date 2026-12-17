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
final class OxfordClinicalOffline {
    static final long VALIDITY=30L*24*60*60*1000;
    // Reader and background download instances may renew the same AtomicFile at once.
    private static final Object TICKET_LOCK=new Object();
    private final String alias;
    private final long validFor;
    private final Context context;
    private final AccountClient client;
    private final AtomicFile ticket;

    OxfordClinicalOffline(Context context,AccountClient client){
        this(context,client,BookEdition.OXFORD);
    }
    OxfordClinicalOffline(Context context,AccountClient client,BookEdition book){
        this(context,client,book.alias,book.folder,VALIDITY);
    }
    static OxfordClinicalOffline mrcp(Context context, AccountClient client) {
        return new OxfordClinicalOffline(context,client,"slashview.mrcp2.v1","mrcp2",VALIDITY);
    }
    byte[] protectMrcp(byte[] bytes, String account, String token, boolean seal, MrcpBank.Edition edition) throws Exception {
        if (!alias.equals("slashview.mrcp2.v1") || !current(token).equals(account)) throw new SecurityException();
        String purpose = alias + ":" + edition.purpose + ":" + client.deviceId() + ":" + account;
        return seal ? MlcCrypto.encrypt(bytes,deviceKey(),purpose) : MlcCrypto.decrypt(bytes,deviceKey(),purpose);
    }
    byte[] protectTipsQuiz(byte[] bytes, String account, String token, boolean seal, TipsQuizBank.Set edition) throws Exception {
        if (!alias.equals(BookEdition.TIPS.alias) || !current(token).equals(account)
                || !new OxfordClinicalOffline(context,client,BookEdition.EXAM).current(token).equals(account))
            throw new SecurityException();
        String purpose=alias + ":quiz:" + client.deviceId() + ":" + edition.key(account);
        return seal ? MlcCrypto.encrypt(bytes,deviceKey(),purpose) : MlcCrypto.decrypt(bytes,deviceKey(),purpose);
    }
    static OxfordClinicalOffline smartMonitor(Context context,AccountClient client){
        return new OxfordClinicalOffline(context,client,"slashview.smart.monitor.demo.v1","smart-monitor-demo-v1",24L*60*60*1000);
    }
    private OxfordClinicalOffline(Context context,AccountClient client,String alias,String directory,long validFor){
        this.alias=alias;
        this.validFor=validFor;
        this.context=context.getApplicationContext();this.client=client;
        File folder=new File(context.getNoBackupFilesDir(),directory);
        if(!folder.isDirectory())folder.mkdirs();
        ticket=new AtomicFile(new File(folder,"approval"));
    }
    private SecretKey deviceKey() throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(store.containsAlias(alias))return (SecretKey)store.getKey(alias,null);
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build());
        return gen.generateKey();
    }
    private String binding(String token) throws Exception {
        if(token.isEmpty()||!token.equals(client.session()))throw new Exception("Session changed");
        byte[] b=MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII));
        return alias+":"+client.deviceId()+":"+MlcCrypto.hex(b);
    }
    private int boot(){
        return Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
    }
    void accept(String account,int revision,String token) throws Exception {
        accept(account,revision,token,false);
    }
    void accept(String account,int revision,String token,boolean labEnabled) throws Exception {
        synchronized(TICKET_LOCK){
        if(!account.matches("[a-f0-9]{32}")||revision<1)throw new Exception("Invalid approval");
        long wall=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        JSONObject record=new JSONObject().put("account",account).put("revision",revision)
                .put("wall",wall).put("elapsed",elapsed).put("boot",boot());
        if (labEnabled) record.put("labEnabled", true);
        MlcAuthorization.write(ticket,MlcCrypto.encrypt(record.toString().getBytes(StandardCharsets.UTF_8),
                deviceKey(),binding(token)));
        }
    }
    String current(String token) throws Exception {
        return approval(token).getString("account");
    }
    JSONObject approval(String token) throws Exception {
        synchronized(TICKET_LOCK){
        byte[] bytes=MlcCrypto.decrypt(MlcAuthorization.readBounded(ticket,2048),deviceKey(),binding(token));
        JSONObject state;
        try{state=new JSONObject(new String(bytes,StandardCharsets.UTF_8));}
        finally{MlcCrypto.wipe(bytes);}
        long now=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime();
        long start=state.getLong("wall");
        if(now<start||now-start>=validFor)throw new Exception("Reconnect to renew approval");
        if(boot()==state.getInt("boot") &&
                (elapsed<state.getLong("elapsed") || elapsed-state.getLong("elapsed")>=validFor))
            throw new Exception("Offline approval expired");
        String account=state.getString("account");
        if(!account.matches("[a-f0-9]{32}")||state.getInt("revision")<1)
            throw new Exception("Approval is invalid");
        return state;
        }
    }
    void revoke(){synchronized(TICKET_LOCK){ticket.delete();}}
}
