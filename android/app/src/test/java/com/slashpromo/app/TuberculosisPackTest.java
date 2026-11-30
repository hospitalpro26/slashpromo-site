package com.slashpromo.app;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import static org.junit.Assert.*;

public class TuberculosisPackTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private void validate(JSONArray cards, ToacsCategory category) throws Exception {
        byte[] bytes = cards.toString().getBytes(StandardCharsets.UTF_8);
        File folder = temporary.newFolder();
        Files.write(new File(folder, category.stationFileName()).toPath(), bytes);
        StringBuilder hash = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hash.append(String.format("%02x", b & 255));
        JSONObject manifest = new JSONObject().put("schemaVersion", 1).put("category", category.id)
                .put("version", 1).put("stationCount", cards.length())
                .put("sha256", new JSONObject().put(category.stationFileName(), hash.toString()));
        ToacsPackValidator.validate(folder, category, manifest);
    }

    private JSONArray read(ToacsCategory category) throws Exception {
        return new JSONArray(new String(Files.readAllBytes(new File("src/main/assets/" + category.stationFileName()).toPath()), StandardCharsets.UTF_8));
    }

    @Test public void authoredTextPacksPassInstallerValidation() throws Exception {
        for (ToacsCategory category : new ToacsCategory[]{ToacsCategory.TB_MCQS, ToacsCategory.TB_TOPICS,
                ToacsCategory.TB_EXTRA, ToacsCategory.TB_GUIDES}) {
            JSONArray cards = read(category);
            assertEquals(category.bundledStationCount, cards.length());
            validate(cards, category);
        }
    }

    @Test public void multipleCorrectMcqAnswersAreRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.TB_MCQS);
        cards.getJSONObject(0).getJSONArray("options").getJSONObject(1).put("correct", true);
        try { validate(cards, ToacsCategory.TB_MCQS); fail("Accepted ambiguous MCQ"); }
        catch (IOException expected) { assertEquals("Invalid TB answer key", expected.getMessage()); }
    }

    @Test public void missingChallengeIsRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.TB_TOPICS);
        cards.getJSONObject(0).put("challenge", new JSONArray());
        try { validate(cards, ToacsCategory.TB_TOPICS); fail("Accepted missing game"); }
        catch (IOException expected) { assertEquals("Invalid TB challenge", expected.getMessage()); }
    }

    @Test public void radiologyAllowsOnlyItsOwnSafeImagePaths() {
        assertTrue(ToacsCategory.TB_RADIOLOGY.acceptsImage("tbradiology/01.jpg"));
        assertFalse(ToacsCategory.TB_RADIOLOGY.acceptsImage("tbradiology/../private.jpg"));
        assertFalse(ToacsCategory.TB_RADIOLOGY.acceptsImage("brainmri/01.jpg"));
        assertFalse(ToacsCategory.TB_TOPICS.acceptsImage("tbtopics/01.jpg"));
    }
}
