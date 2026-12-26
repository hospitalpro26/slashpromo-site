package com.slashpromo.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** One local medicine draft per Explore identity. Never put its contents into an Intent or Bundle. */
final class ExploreDraft {
    private static final String STORE = "slashview.explore.drafts.v1";
    private final String member;
    private final SharedPreferences prefs;

    ExploreDraft(Context context, String member) {
        if (member == null || !member.matches("[a-f0-9]{64}")) throw new IllegalArgumentException();
        this.member = member;
        prefs = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private static synchronized SecretKey key() throws Exception {
        KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
        keys.load(null);
        if (keys.containsAlias(STORE)) return (SecretKey) keys.getKey(STORE, null);
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(STORE,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }

    JSONObject read() throws Exception {
        String record = prefs.getString(member, null);
        if (record == null) return null;
        String[] parts = record.split(":", 2);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
        cipher.updateAAD(member.getBytes(StandardCharsets.UTF_8));
        return new JSONObject(new String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8));
    }

    void save(JSONObject draft) throws Exception {
        SharedPreferences.Editor editor = prefs.edit();
        if (draft == null) editor.remove(member);
        else {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key());
            cipher.updateAAD(member.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(draft.toString().getBytes(StandardCharsets.UTF_8));
            editor.putString(member, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP));
        }
        if (!editor.commit()) throw new java.io.IOException();
    }
}
