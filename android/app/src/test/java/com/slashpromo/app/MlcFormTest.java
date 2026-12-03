package com.slashpromo.app;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import java.util.List;
import static org.junit.Assert.*;

/** Clinician-entered certificate validation and metadata privacy boundaries. */
public class MlcFormTest {
    private JSONObject complete() throws Exception {
        return MlcForm.empty()
            .put("certificateNumber", "123/2026")
            .put("certificateDate", "2026-12-03")
            .put("policeStation", "Test Police Station")
            .put("patientName", "Synthetic Patient")
            .put("age", "30 years").put("sex", "Male")
            .put("address", "Test address")
            .put("identification1", "Synthetic mark one")
            .put("identification2", "Synthetic mark two")
            .put("broughtBy", "Self")
            .put("incidentDate", "2026-12-02").put("incidentTime", "23:59")
            .put("arrivalDate", "2026-12-03").put("arrivalTime", "00:01")
            .put("history", "Synthetic reported incident history.")
            .put("injuries", new JSONArray().put(new JSONObject()
                .put("description", "Synthetic injury description")
                .put("nature", "Opinion recorded by examining doctor")
                .put("weapon", "Not determined")
                .put("duration", "Opinion reserved")));
    }

    private boolean contains(List<String> errors, String phrase) {
        for (String error : errors) if (error.contains(phrase)) return true;
        return false;
    }

    @Test public void unfinishedCertificateCanBeDraftButCannotBeIssued() throws Exception {
        JSONObject partial = MlcForm.empty();
        assertTrue(MlcForm.errors(partial, false).isEmpty());
        List<String> errors = MlcForm.errors(partial, true);
        assertTrue(contains(errors, "name of injured"));
        assertTrue(contains(errors, "register number"));
        assertTrue(contains(errors, "description of injury"));
        assertTrue(MlcForm.errors(complete(), true).isEmpty());
    }

    @Test public void invalidCalendarDatesAndTimesCannotSlipIntoPdf() throws Exception {
        for (String invalid : new String[]{"2026-02-29", "2026-04-31", "2026-13-01", "2026-2-01", "03-12-2026"}) {
            JSONObject form = complete().put("incidentDate", invalid);
            assertTrue(invalid, contains(MlcForm.errors(form, true), "Date of incident must use"));
        }
        assertFalse(contains(MlcForm.errors(complete().put("incidentDate", "2024-02-29"), true), "Date of incident must use"));
        for (String invalid : new String[]{"24:00", "12:60", "9:30", "12:30 PM", "25:99"}) {
            assertTrue(invalid, contains(MlcForm.errors(complete().put("arrivalTime", invalid), true), "Time of arrival must use"));
        }
        assertTrue(contains(MlcForm.errors(complete().put("certificateDate", "2026-12-02"), true), "cannot precede arrival"));
    }

    @Test public void policeReferralsAndEveryInjuryRequireTheirOwnDetails() throws Exception {
        JSONObject form = complete().put("broughtBy", "Police");
        assertTrue(contains(MlcForm.errors(form, true), "police reference"));
        form.put("policeReference", "TEST-REF");
        assertTrue(MlcForm.errors(form, true).isEmpty());
        form.getJSONArray("injuries").put(new JSONObject().put("description", "Second synthetic injury"));
        List<String> errors = MlcForm.errors(form, true);
        assertTrue(contains(errors, "Injury 2: enter nature"));
        assertTrue(contains(errors, "Injury 2: enter kind of weapon"));
        assertTrue(contains(errors, "Injury 2: enter duration"));
        assertFalse(contains(errors, "Injury 1:"));
    }

    @Test public void longClinicalTextIsRetainedButOversizedFieldsAreRejected() throws Exception {
        JSONObject original = complete().put("history", "Line one\nLine two\n" + "Synthetic clinical text. ".repeat(400));
        assertTrue(MlcForm.errors(original, true).isEmpty());
        JSONObject copied = MlcForm.copy(original);
        assertEquals(original.getString("history"), copied.getString("history"));
        copied.getJSONArray("injuries").getJSONObject(0).put("description", "Changed copy");
        assertEquals("Synthetic injury description", original.getJSONArray("injuries").getJSONObject(0).getString("description"));
        original.put("history", "x".repeat(12001));
        assertTrue(contains(MlcForm.errors(original, false), "History as reported is too long"));
    }

    @Test public void referenceLengthMatchesIssuingStorageBoundary() throws Exception {
        assertTrue(MlcForm.errors(complete().put("certificateNumber", "1".repeat(96)), true).isEmpty());
        assertTrue(contains(MlcForm.errors(complete().put("certificateNumber", "1".repeat(97)), true), "register number is too long"));
    }

    @Test public void aggregateRecordLimitIsCheckedBeforeSavingOrIssuing() throws Exception {
        JSONObject form = complete();
        JSONArray injuries = new JSONArray();
        for (int i = 0; i < 15; i++) injuries.put(new JSONObject()
            .put("description", "x".repeat(12000)).put("nature", "Recorded")
            .put("weapon", "Undetermined").put("duration", "Reserved"));
        form.put("injuries", injuries);
        assertFalse("Oversized aggregate must be rejected before the encrypted vault write", MlcForm.errors(form, false).isEmpty());
        assertFalse(MlcForm.errors(form, true).isEmpty());
    }

    @Test public void filenamesContainNoPatientIdentityOrPathTraversal() throws Exception {
        JSONObject form = complete().put("patientName", "Secret Patient Name").put("certificateNumber", "../../123\\2026");
        String issued = MlcForm.fileName(form, false);
        assertTrue(issued.matches("MLC_[A-Za-z0-9_-]+\\.pdf"));
        assertFalse(issued.contains("Secret"));
        assertFalse(issued.contains("Patient"));
        assertFalse(issued.contains(".."));
        assertTrue(MlcForm.fileName(form, true).endsWith("_UNSIGNED_DRAFT.pdf"));
        form.put("certificateNumber", "");
        assertEquals("MLC_draft_UNSIGNED_DRAFT.pdf", MlcForm.fileName(form, true));
    }
}
