package com.slashpromo.app;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class MlcStampTest {
    @Test public void legacyDraftsKeepTheirStampAndExplicitChoicesAreRespected() throws Exception {
        assertTrue(MlcStamp.enabled(new JSONObject()));
        assertTrue(MlcStamp.enabled(new JSONObject().put("useStamp", true)));
        assertFalse(MlcStamp.enabled(new JSONObject().put("useStamp", false)));
    }

    @Test public void malformedChoiceCannotSilentlyChangeTheCertificate() throws Exception {
        for (Object value : new Object[]{"false", "true", 0, 1, JSONObject.NULL, new JSONObject()}) {
            try {
                MlcStamp.enabled(new JSONObject().put("useStamp", value));
                fail("Expected a real boolean for " + value);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("approved stamp"));
            }
        }
    }

    @Test public void profileRegistrationIsNotAppendedAndProfileRemainsUntouched() throws Exception {
        JSONObject profile = profile("Dr. Example\nMedical Officer\nExample Hospital", "12345-P");
        String before = profile.toString();
        assertEquals("Dr. Example\nMedical Officer\nExample Hospital", MlcStamp.text(profile));
        assertEquals(before, profile.toString());
        assertEquals("12345-P", profile.getJSONObject("doctor").getString("pmdc"));
    }

    @Test public void legacyLabelVariationsAreRemovedWithoutDroppingOtherLines() throws Exception {
        for (String label : new String[]{"PMDC: 12345-P", "pm&dc Reg. No.: 12345-P",
                "P.M.D.C. Registration Number: 12345-P", "PMDC # 12345-P",
                "PMDC No. 67890-S", "PM&DC registration 76543/ABC"}) {
            assertEquals(label, "Dr. Example\nMedical Officer\nExample Hospital", MlcStamp.text(
                    profile("Dr. Example\n" + label + "\nMedical Officer\nExample Hospital", "12345-P")));
        }
    }

    @Test public void inlineRegistrationRemovalPreservesSurroundingStampContent() throws Exception {
        assertEquals("Dr. Example | Medical Officer", MlcStamp.text(
                profile("Dr. Example | PM&DC Reg No: 12345-P | Medical Officer", "12345-P")));
        assertEquals("Dr. Example Medical Officer", MlcStamp.text(
                profile("Dr. Example (PMDC: 12345-P) Medical Officer", "12345-P")));
        assertEquals("Dr. Example • Example Hospital", MlcStamp.text(
                profile("Dr. Example • Registration No. 12345-P • Example Hospital", "12345-P")));
    }

    @Test public void exactUnlabelledRegistrationIsRemovedButLongerNumbersAndWordsRemain() throws Exception {
        assertEquals("Dr. Example\nContact 123456\nRoom A12345\nExample Hospital", MlcStamp.text(
                profile("Dr. Example\n12345\nContact 123456\nRoom A12345\nExample Hospital", "12345")));
        assertEquals("Dr. Example • Example Hospital", MlcStamp.text(
                profile("Dr. Example • 12345-P • Example Hospital", "12345-P")));
    }

    @Test public void spacesAroundKnownRegistrationSeparatorsDoNotLeaveOrphanSuffixes() throws Exception {
        assertEquals("Dr. Example\nMedical Officer", MlcStamp.text(
                profile("Dr. Example\nPM&DC No. 12345 - P\nMedical Officer", "12345-P")));
        assertEquals("Dr. Example\nMedical Officer", MlcStamp.text(
                profile("Dr. Example\nPMDC: 12345/P\nMedical Officer", "12345 / P")));
        assertEquals("Dr. Example normal hospital role", MlcStamp.text(
                profile("Dr. Example PMDC normal hospital role", "12345-P")));
    }

    @Test public void blankOrRegistrationOnlyStampFallsBackToApprovedIdentityWithoutPmdc() throws Exception {
        for (String stamp : new String[]{"", " \r\n ", "PMDC: 12345-P", "12345-P"}) {
            assertEquals("Dr. Example\nMedical Officer\nExample Hospital", MlcStamp.text(profile(stamp, "12345-P")));
        }
    }

    @Test public void missingRegistrationDoesNotStripUnrelatedNumbersOrClinicalTitles() throws Exception {
        assertEquals("Dr. Example\nFCPS (Medicine)\nRoom 12\nPhone 0300-1234567", MlcStamp.text(
                profile("Dr. Example\r\nFCPS (Medicine)\rRoom 12\nPhone 0300-1234567", "")));
        assertEquals("Dr. Example\nMedical Officer", MlcStamp.text(
                profile("Dr. Example\nPMDC: 12345-P\nMedical Officer", "")));
    }

    private static JSONObject profile(String stamp, String registration) throws Exception {
        return new JSONObject().put("doctor", new JSONObject().put("name", "Dr. Example")
                .put("designation", "Medical Officer").put("pmdc", registration).put("stampText", stamp)
                .put("signaturePng", "retained-signature-image"))
                .put("hospital", new JSONObject().put("name", "Example Hospital"));
    }
}
