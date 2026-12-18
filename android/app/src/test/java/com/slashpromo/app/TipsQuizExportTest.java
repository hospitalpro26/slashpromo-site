package com.slashpromo.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.slashpromo.app.TipsQuizExport.Action.*;
import static com.slashpromo.app.TipsQuizExport.permitted;

public class TipsQuizExportTest {
    private static final String ID = "a".repeat(32);

    private static JSONObject grant() throws Exception {
        return new JSONObject().put("accountId", ID).put("status", "approved").put("googleLinked", true)
                .put("revision", 1).put("policy", new JSONObject().put("revision", 4).put("blocked", new JSONArray()));
    }

    @Test public void onlyTheRequestedActionWithExplicitFreshPermissionIsAllowed() throws Exception {
        JSONObject body = grant();
        JSONObject policy = body.getJSONObject("policy");
        AccountClient.Result result = new AccountClient.Result(200, body);
        assertFalse(permitted(result, ID, 4, COPY));
        assertFalse(permitted(result, ID, 4, WHATSAPP));
        policy.put("copyMcq", "true").put("whatsappMcq", true);
        assertFalse(permitted(result, ID, 4, COPY));
        assertTrue(permitted(result, ID, 4, WHATSAPP));
        policy.put("copyMcq", true).put("whatsappMcq", false);
        assertTrue(permitted(result, ID, 4, COPY));
        assertFalse(permitted(result, ID, 4, WHATSAPP));
        assertFalse(permitted(result, ID, 3, COPY));
        assertFalse(permitted(result, "b".repeat(32), 4, COPY));
        assertFalse(permitted(new AccountClient.Result(403, body), ID, 4, COPY));
        assertFalse(permitted(null, ID, 4, COPY));
        body.put("googleLinked", false);
        assertFalse(permitted(result, ID, 4, COPY));
        body.put("googleLinked", true).put("status", "revoked");
        assertFalse(permitted(result, ID, 4, COPY));
    }

    @Test public void blockedParentOrQuestionBankPreventsBothExports() throws Exception {
        for (String slug : new String[]{"toacs-tips", "tips-mcqs", "unknown-section"}) {
            JSONObject body = grant();
            body.getJSONObject("policy").put("blocked", new JSONArray().put(slug))
                    .put("copyMcq", true).put("whatsappMcq", true);
            AccountClient.Result result = new AccountClient.Result(200, body);
            assertFalse(permitted(result, ID, 4, COPY));
            assertFalse(permitted(result, ID, 4, WHATSAPP));
        }
    }

    @Test public void neverRevealTheAnswerOrReferenceBeforeAChoice() throws Exception {
        JSONObject row = new JSONObject().put("q", "Synthetic question").put("topic", "Hidden topic")
                .put("o", new JSONArray().put("Alpha").put("Beta").put("Gamma").put("Delta"))
                .put("s", 1).put("p", 8).put("a", 2).put("e", "Hidden reasoning");
        TipsQuizBank.Item item = new TipsQuizBank.Item(row, 6);
        String before = TipsQuizExport.format(TipsQuizBank.Set.RENAL, item, false);
        assertTrue(before.contains("Nephrology"));
        assertTrue(before.contains("Synthetic question"));
        assertTrue(before.contains("D. Delta"));
        assertFalse(before.contains("Hidden"));
        assertFalse(before.contains("Answer"));
        assertFalse(before.contains("PDF"));
        String after = TipsQuizExport.format(TipsQuizBank.Set.RENAL, item, true);
        assertTrue(after.contains("Answer · C. Gamma"));
        assertTrue(after.contains("Hidden reasoning"));
        assertTrue(after.contains("Hidden topic · Station 1 · PDF p. 8"));
    }
}
