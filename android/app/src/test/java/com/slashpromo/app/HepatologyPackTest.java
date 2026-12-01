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

public class HepatologyPackTest {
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

    @Test public void allHepatologyPacksPassRealInstallerValidation() throws Exception {
        int packs = 0, topics = 0, questions = 0;
        for (ToacsCategory category : ToacsCategory.values()) if (category.isHepatology()) {
            packs++;
            JSONArray cards = read(category);
            assertEquals(category.bundledStationCount, cards.length());
            validate(cards, category);
            for (int i = 0; i < cards.length(); i++) {
                JSONObject card = cards.getJSONObject(i);
                if ("topic".equals(card.getString("kind"))) topics++;
                else if (category != ToacsCategory.HEPMIXED) questions++;
            }
        }
        assertEquals(26, packs); assertEquals(175, topics); assertEquals(725, questions);
        assertFalse(ToacsCategory.HEPATOBILIARYCT.isHepatology());
        assertFalse(ToacsCategory.TB_TOPICS.isHepatology());
    }

    @Test public void ambiguousAnswerKeyIsRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.HEPB);
        cards.getJSONObject(7).getJSONArray("options").getJSONObject(1).put("correct", true);
        try { validate(cards, ToacsCategory.HEPB); fail("Accepted ambiguous answer"); }
        catch (IOException expected) { assertEquals("Invalid Hepatology answer key", expected.getMessage()); }
    }

    @Test public void gameWithNoIncorrectOptionsIsRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.HEPA);
        JSONArray game = cards.getJSONObject(0).getJSONArray("challenge");
        for (int i = 0; i < game.length(); i++) game.getJSONObject(i).put("correct", true);
        try { validate(cards, ToacsCategory.HEPA); fail("Accepted invalid game"); }
        catch (IOException expected) { assertEquals("Invalid Hepatology game", expected.getMessage()); }
    }

    @Test public void unknownCardKindsAreRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.HEPC);
        cards.getJSONObject(0).put("kind", "unknown");
        try { validate(cards, ToacsCategory.HEPC); fail("Accepted unknown card"); }
        catch (IOException expected) { assertEquals("Invalid Hepatology card", expected.getMessage()); }
    }

    @Test public void emptySourceAndDuplicateChoicesAreRejected() throws Exception {
        JSONArray cards = read(ToacsCategory.HEPD);
        cards.getJSONObject(0).put("guideline", "");
        try { validate(cards, ToacsCategory.HEPD); fail("Accepted missing source"); }
        catch (IOException expected) { assertEquals("Invalid Hepatology card", expected.getMessage()); }
        cards = read(ToacsCategory.HEPD);
        JSONArray options = cards.getJSONObject(7).getJSONArray("options");
        options.getJSONObject(1).put("text", options.getJSONObject(0).getString("text"));
        try { validate(cards, ToacsCategory.HEPD); fail("Accepted duplicate choices"); }
        catch (IOException expected) { assertEquals("Duplicate Hepatology choice", expected.getMessage()); }
    }
}
