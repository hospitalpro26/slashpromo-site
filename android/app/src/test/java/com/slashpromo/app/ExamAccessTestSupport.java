package com.slashpromo.app;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit Google-linked exam responses for tests of the gate and individual sections. */
final class ExamAccessTestSupport {
    static JSONObject policy(int revision, boolean copy, boolean whatsapp, String... blocked) throws Exception {
        JSONArray sections = new JSONArray();
        for (String item : blocked) sections.put(item);
        return new JSONObject().put("revision", revision).put("blocked", sections)
                .put("copyMcq", copy).put("whatsappMcq", whatsapp);
    }

    static JSONObject approval(String account) throws Exception {
        return new JSONObject().put("status", "approved").put("googleLinked", true)
                .put("accountId", account).put("revision", 1)
                .put("policy", policy(0, false, false));
    }

    static void grant(Context context) throws Exception {
        grant(context, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION);
    }

    static void restrict(Context context, String... blocked) throws Exception {
        grant(context, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION,
                policy(1, false, false, blocked));
    }

    static void grant(Context context, String account, String session) throws Exception {
        grant(context, account, session, policy(0, false, false));
    }

    static void grant(Context context, String account, String session, JSONObject policy) throws Exception {
        new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM)
                .acceptExam(approval(account).put("policy", policy), session);
    }

    static void revoke(Context context) {
        new OxfordClinicalOffline(context, new AccountClient(context), BookEdition.EXAM).revoke();
    }

    private ExamAccessTestSupport() {}
}
