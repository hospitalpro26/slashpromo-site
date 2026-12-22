package com.slashpromo.app;

import android.content.Context;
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

/** Encrypted case receipt, limited by the current exam policy. No book bytes or passwords are stored here. */
final class LongCaseOffline {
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
    String current(String token) throws Exception {
        JSONObject master=new OxfordClinicalOffline(context,client,BookEdition.EXAM).approval(token);
        if(!new ExamPolicy(master.getJSONObject("policy")).allows("long-cases"))
            throw new SecurityException("Long Cases access required");
        return master.getString("account");
    }
    private static String studySystem(String system) throws Exception {
        if(!LongCaseService.isStudySystem(system))throw new Exception("Invalid system");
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
    // A distinct encrypted file and authenticated purpose keep this separate from ABM packs.
    private AtomicFile drsFile(String account) {
        if (!account.matches("[a-f0-9]{32}")) throw new SecurityException();
        return new AtomicFile(new File(context.getNoBackupFilesDir(),
                "long-cases-private-v1/" + account + "-drs-respiratory-v1.enc"));
    }
    private String drsBinding(String account, String token) throws Exception {
        if (!account.equals(current(token))) throw new SecurityException();
        return binding(token) + ":drs-respiratory-v1:" + account;
    }
    boolean hasDrs(String account) { return drsFile(account).getBaseFile().isFile(); }
    void saveDrs(String account, String token, byte[] bytes) throws Exception {
        DrsClinicalPack.validate(bytes);
        byte[] sealed = MlcCrypto.encrypt(bytes, deviceKey(), drsBinding(account, token));
        synchronized (LongCaseOffline.class) {
            MlcAuthorization.write(drsFile(account), sealed);
        }
    }
    byte[] readDrs(String account, String token) throws Exception {
        String purpose = drsBinding(account, token);
        byte[] sealed;
        synchronized (LongCaseOffline.class) {
            sealed = MlcAuthorization.readBounded(drsFile(account), DrsClinicalPack.LIMIT + 64);
        }
        return MlcCrypto.decrypt(sealed, deviceKey(), purpose);
    }

    // Remove the pre-upgrade book ticket on logout. It is never used to authorize a read.
    void revoke(){ticket.delete();}
}
