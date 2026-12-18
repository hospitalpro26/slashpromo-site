package com.slashpromo.app;

import android.app.Application;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Switch;
import android.widget.TextView;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
        instrumentedPackages = {"com.slashpromo.app"}, shadows = ExamOwnerActivityTest.Transport.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class ExamOwnerActivityTest {
    private static final String ID = "d".repeat(32), SESSION = "e".repeat(64);
    private ActivityController<ExamOwnerActivity> controller;
    private ExamOwnerActivity owner;

    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class Transport {
        static JSONObject member, posted;
        static String token, mutation;
        static boolean conflict;
        @Implementation protected String session() { return token; }
        @Implementation protected AccountClient.Result request(String path, JSONObject body, String session) throws Exception {
            if (body == null) {
                assertEquals(BookEdition.EXAM.owner, path);
                return new AccountClient.Result(200, new JSONObject().put("accounts", new JSONArray().put(member)));
            }
            assertEquals(SESSION, session);
            mutation = path;
            posted = body;
            if (conflict) return new AccountClient.Result(409, new JSONObject());
            if (path.endsWith("/issue")) return new AccountClient.Result(200, new JSONObject()
                    .put("status", "issued").put("revision", 2).put("code", "ABCD-".repeat(7) + "ABCD"));
            assertEquals("/v1/owner/exam-preparation/policy", path);
            JSONObject policy = new JSONObject(body.toString()).put("revision", 8);
            member.put("policy", policy);
            return new AccountClient.Result(200, new JSONObject().put("policy", policy));
        }
    }

    @Before public void member() throws Exception {
        Transport.token = SESSION;
        Transport.posted = null;
        Transport.mutation = "";
        Transport.conflict = false;
        Transport.member = new JSONObject().put("id", ID).put("email", "member@example.test")
                .put("revision", 1).put("status", "revoked").put("googleLinked", true)
                .put("policy", new JSONObject().put("revision", 7).put("blocked", new JSONArray().put("cmdt-2026"))
                        .put("copyMcq", false).put("whatsappMcq", false));
    }

    private void open() throws Exception {
        controller = Robolectric.buildActivity(ExamOwnerActivity.class);
        owner = controller.create().start().resume().get();
        settle();
    }

    @After public void close() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private void settle() throws Exception {
        owner.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private Switch control(String tag) { return owner.body.findViewWithTag(tag); }

    private View find(View v, String label) {
        if (v instanceof TextView && label.contentEquals(((TextView) v).getText())) return v;
        if (v instanceof ViewGroup) {
            ViewGroup children = (ViewGroup) v;
            for (int i = 0; i < children.getChildCount(); i++) {
                View match = find(children.getChildAt(i), label);
                if (match != null) return match;
            }
        }
        return null;
    }

    @Test public void googleFirstThenOneExamPassword() throws Exception {
        Transport.member.put("googleLinked", false);
        open();
        assertNull(find(owner.body, "Issue one-time exam password"));
        Transport.member.put("googleLinked", true);
        owner.refresh();
        settle();
        find(owner.body, "Issue one-time exam password").performClick();
        settle();
        assertEquals("/v1/owner/exam-preparation/issue", Transport.mutation);
        assertEquals(ID, Transport.posted.getString("accountId"));
        assertEquals(1, Transport.posted.getInt("expectedRevision"));
        assertNotNull(find(owner.body, "Copy exam password"));
    }

    @Test public void allSectionsAndIndependentExportSwitchesUseTheSelectedMembersPolicyRevision() throws Exception {
        open();
        owner.body.findViewWithTag("exam-sections-" + ID).performClick();
        for (String slug : ExamPolicy.SECTIONS)
            assertEquals(slug, !slug.equals("cmdt-2026"), control("exam-section-" + slug).isChecked());
        assertFalse(control("exam-copy").isChecked());
        assertFalse(control("exam-whatsapp").isChecked());
        control("exam-section-toacs-tips").performClick();
        assertFalse(control("exam-section-tips-mcqs").isEnabled());
        assertFalse(control("exam-section-tips-mcqs").isChecked());
        control("exam-section-toacs-tips").performClick();
        assertTrue(control("exam-section-tips-mcqs").isChecked());
        control("exam-section-cmdt-2026").performClick();
        control("exam-section-oxford-clinical").setChecked(false);
        control("exam-whatsapp").performClick();
        owner.body.findViewWithTag("exam-save").performClick();
        settle();
        settle();
        assertEquals(ID, Transport.posted.getString("accountId"));
        assertEquals(7, Transport.posted.getInt("expectedRevision"));
        assertEquals(1, Transport.posted.getJSONArray("blocked").length());
        assertEquals("oxford-clinical", Transport.posted.getJSONArray("blocked").getString(0));
        assertFalse(Transport.posted.getBoolean("copyMcq"));
        assertTrue(Transport.posted.getBoolean("whatsappMcq"));
        assertNotNull(find(owner.root, "Section and sharing permissions saved."));
    }

    @Test public void separateTreatmentSwitchesPreserveChoicesAndVerifyEverySavedValue() throws Exception {
        JSONObject saved = new JSONObject().put("enabled", true).put("neurology", true)
                .put("cardiology", true).put("originalPdf", false);
        Transport.member.getJSONObject("policy").put("treatment", saved);
        open();
        owner.body.findViewWithTag("exam-sections-" + ID).performClick();
        assertFalse(control("treatment-original").isChecked());
        assertFalse(control("treatment-original").isEnabled());
        control("exam-section-cmdt-2026").performClick();
        assertTrue(control("treatment-original").isEnabled());
        control("treatment-original").performClick();
        control("treatment-cardiology").performClick();
        control("treatment-enabled").performClick();
        assertFalse(control("treatment-neurology").isEnabled());
        assertTrue(control("treatment-neurology").isChecked());
        assertFalse(control("treatment-cardiology").isChecked());
        control("treatment-enabled").performClick();
        owner.body.findViewWithTag("exam-save").performClick();
        settle();
        settle();
        JSONObject posted = Transport.posted.getJSONObject("treatment");
        assertTrue(posted.getBoolean("originalPdf"));
        assertTrue(posted.getBoolean("neurology"));
        assertFalse(posted.getBoolean("cardiology"));
        JSONObject returned = Transport.member.getJSONObject("policy");
        assertTrue(ExamMemberPolicy.confirmed(Transport.posted, returned));
        returned.getJSONObject("treatment").put("originalPdf", false);
        assertFalse(ExamMemberPolicy.confirmed(Transport.posted, returned));
    }

    @Test public void conflictDoesNotRetryOrReportSuccess() throws Exception {
        Transport.conflict = true;
        open();
        owner.body.findViewWithTag("exam-sections-" + ID).performClick();
        control("exam-copy").performClick();
        owner.body.findViewWithTag("exam-save").performClick();
        settle();
        assertNotNull(find(owner.body, "Refresh member status"));
        assertTrue(owner.notice.getText().toString().contains("changed elsewhere"));
    }

    @Test public void changedSessionCannotSaveAnOldMembersSettings() throws Exception {
        open();
        owner.body.findViewWithTag("exam-sections-" + ID).performClick();
        control("exam-copy").performClick();
        Transport.token = "a".repeat(64);
        owner.body.findViewWithTag("exam-save").performClick();
        settle();
        assertNull(Transport.posted);
    }
}
