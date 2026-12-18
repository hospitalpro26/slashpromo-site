package com.slashpromo.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Synthetic account response, written through the same Android keystore path as the online gate. */
final class ExamDeviceGrant {
    static void allow(Context context, AccountClient client, String account, String token,
                      int policyRevision, String... blocked) throws Exception {
        JSONArray denied = new JSONArray();
        for (String section : blocked) denied.put(section);
        JSONObject policy = new JSONObject().put("revision", policyRevision).put("blocked", denied)
                .put("copyMcq", false).put("whatsappMcq", false);
        JSONObject grant = new JSONObject().put("status", "approved").put("revision", 1)
                .put("googleLinked", true).put("accountId", account).put("policy", policy);
        new OxfordClinicalOffline(context, client, BookEdition.EXAM).acceptExam(grant, token);
    }

    private ExamDeviceGrant() { }
}
