package com.slashpromo.app;

import android.graphics.BitmapFactory;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

/** Validates unpacked content against metadata obtained from a trusted catalog.
 * Archive extraction must separately enforce size limits and reject unsafe paths.
 */
final class ToacsPackValidator {
    private static final long MAX_FILE = 32L * 1024 * 1024;
    private static final int MAX_JSON = 4 * 1024 * 1024;
    private ToacsPackValidator() {}

    static void validate(File directory, ToacsCategory category, JSONObject trustedManifest) throws Exception {
        if (!category.id.equals(trustedManifest.getString("category"))
                || trustedManifest.getInt("schemaVersion") != 1
                || trustedManifest.getLong("version") < 1) throw new IOException("Invalid pack metadata");
        int expected = trustedManifest.getInt("stationCount");
        if (expected < 1 || expected > 1000) throw new IOException("Invalid station count");
        JSONObject hashes = trustedManifest.getJSONObject("sha256");
        Set<String> required = new HashSet<>();
        String stationPath = category.stationFileName();
        required.add(stationPath);
        File stationFile = verifiedFile(directory, stationPath, hashes);
        if (stationFile.length() > MAX_JSON) throw new IOException("Station JSON too large");
        JSONArray stations;
        try (FileInputStream in = new FileInputStream(stationFile);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > MAX_JSON) throw new IOException("Station JSON too large");
                out.write(buffer, 0, count);
            }
            stations = new JSONArray(new String(out.toByteArray(), StandardCharsets.UTF_8));
        }
        if (stations.length() != expected) throw new IOException("Station count mismatch");
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < stations.length(); i++) {
            JSONObject station = stations.getJSONObject(i);
            String id = station.getString("id");
            if (id.trim().isEmpty() || !ids.add(id) || station.getString("scenario").trim().isEmpty())
                throw new IOException("Invalid station identity or scenario");
            if (category != ToacsCategory.MIXED) {
                if (station.getJSONArray("questions").length() == 0) throw new IOException("Missing questions");
                station.getJSONArray("findings");
            }
            if (category.isTips()) {
                if (station.getString("title").trim().isEmpty() || station.getString("system").trim().isEmpty())
                    throw new IOException("Invalid exam station heading");
                validateTipsEnrichment(station);
                if (station.has("scenarioImage")) {
                    String image = station.getString("scenarioImage");
                    if (!category.acceptsScenarioImage(image)) throw new IOException("Invalid scenario image");
                    validateTipsImage(verifiedFile(directory, image, hashes), category);
                    required.add(image);
                    if (station.optString("scenarioImageCaption").trim().isEmpty())
                        throw new IOException("Missing scenario image caption");
                }
                JSONArray questions = station.getJSONArray("questions");
                TipsProtectedPack pack = TipsProtectedPack.forCategory(category);
                boolean illustrated = TipsProtectedPack.illustrated(category)
                        && !pack.updateAvailable(trustedManifest.getLong("version"));
                if (illustrated) {
                    validateIllustratedStation(directory, category, station, i, hashes, required);
                } else if (category == ToacsCategory.TIPS_INSTRUMENTS) {
                    String diagram = station.getString("answerImage");
                    if (!category.acceptsScenarioImage(diagram)
                            || !diagram.matches("tipsinstruments/parts-[0-9]+[.]jpg")
                            || diagram.equals(station.getString("scenarioImage"))
                            || !(station.opt("answerImageCaption") instanceof String)
                            || station.getString("answerImageCaption").trim().isEmpty()
                            || !Integer.valueOf(2).equals(station.opt("answerImageQuestion"))
                            || questions.length() < 2)
                        throw new IOException("Invalid instrument diagram");
                    validateTipsImage(verifiedFile(directory, diagram, hashes), category);
                    required.add(diagram);
                    // A previously installed revision may only have the photographed original.
                    if (trustedManifest.getLong("version") >= 2 || station.has("studyPdf")) {
                        String study = station.getString("studyPdf");
                        String suffix = String.format(java.util.Locale.ROOT, "%02d.pdf", i + 1);
                        int pageCount = station.getInt("studyPageCount");
                        if (!study.equals("tipsinstruments/study-" + suffix)
                                || !category.acceptsOriginalPdf(study) || pageCount < 1 || pageCount > 20)
                            throw new IOException("Invalid station study pages");
                        validateOriginalPdf(verifiedFile(directory, study, hashes), pageCount);
                        required.add(study);
                    }
                } else if (station.has("answerImage") || station.has("answerImageCaption")
                        || station.has("answerImageQuestion")) {
                    throw new IOException("Unexpected answer image");
                }
                for (int q = 0; q < questions.length(); q++) {
                    JSONObject question = questions.getJSONObject(q);
                    if (question.getString("question").trim().isEmpty()
                            || question.getString("answer").trim().isEmpty())
                        throw new IOException("Incomplete exam question");
                    if (question.has("scenario") && question.getString("scenario").trim().isEmpty())
                        throw new IOException("Empty question scenario");
                    if (question.has("clinicalUpdate")) {
                        if (question.getString("clinicalUpdate").trim().isEmpty())
                            throw new IOException("Empty clinical update");
                        JSONArray references = question.getJSONArray("references");
                        if (references.length() == 0) throw new IOException("Missing clinical update references");
                        for (int r = 0; r < references.length(); r++) {
                            java.net.URI reference = new java.net.URI(references.getString(r));
                            if (!"https".equals(reference.getScheme()) || reference.getHost() == null
                                    || reference.getUserInfo() != null)
                                throw new IOException("Invalid clinical update reference");
                        }
                    }
                }
                if (!illustrated) validateSourcePages(directory, category, station, hashes, required);
            }
            if (category == ToacsCategory.CRITERIA
                    && (station.getString("system").trim().isEmpty()
                    || station.getString("basis").trim().isEmpty()
                    || station.getString("recall").trim().isEmpty()
                    || !"https".equals(new java.net.URI(station.getString("guideline")).getScheme())
                    || station.getJSONArray("questions").getJSONObject(0).getString("answer").trim().isEmpty())) {
                throw new IOException("Invalid diagnostic criteria card");
            }
            if (category.isTuberculosis()) {
                if (station.optString("title").trim().isEmpty() || station.optString("system").trim().isEmpty()
                        || station.optString("guideline").trim().isEmpty()) throw new IOException("Invalid TB card");
                JSONArray questions = station.getJSONArray("questions");
                for (int q = 0; q < questions.length(); q++) {
                    JSONObject question = questions.getJSONObject(q);
                    if (question.getString("question").trim().isEmpty() || question.getString("answer").trim().isEmpty())
                        throw new IOException("Invalid TB question");
                }
                if (category == ToacsCategory.TB_MCQS) {
                    JSONArray options = station.getJSONArray("options");
                    int correct = 0; Set<String> texts = new HashSet<>();
                    if (options.length() != 4 || station.optString("explanation").trim().isEmpty())
                        throw new IOException("Invalid TB MCQ");
                    for (int o = 0; o < options.length(); o++) {
                        JSONObject option = options.getJSONObject(o);
                        String text = option.getString("text").trim();
                        if (text.isEmpty() || !texts.add(text)) throw new IOException("Invalid TB choice");
                        if (option.getBoolean("correct")) correct++;
                    }
                    if (correct != 1) throw new IOException("Invalid TB answer key");
                }
                if (category == ToacsCategory.TB_TOPICS || category == ToacsCategory.TB_EXTRA) {
                    JSONArray options = station.getJSONArray("challenge");
                    boolean correct = false, incorrect = false;
                    if (options.length() < 4) throw new IOException("Invalid TB challenge");
                    for (int o = 0; o < options.length(); o++) {
                        JSONObject option = options.getJSONObject(o);
                        if (option.getString("text").trim().isEmpty()) throw new IOException("Empty challenge");
                        if (option.getBoolean("correct")) correct = true; else incorrect = true;
                    }
                    if (!correct || !incorrect) throw new IOException("Invalid challenge answers");
                }
            }
            if (category.isHepatology()) {
                String kind = station.optString("kind");
                if ((!"topic".equals(kind) && !"mcq".equals(kind))
                        || station.optString("title").trim().isEmpty()
                        || station.optString("system").trim().isEmpty()
                        || !station.optString("guideline").contains("https://"))
                    throw new IOException("Invalid Hepatology card");
                JSONArray questions = station.getJSONArray("questions");
                for (int q = 0; q < questions.length(); q++) {
                    JSONObject question = questions.getJSONObject(q);
                    if (question.optString("question").trim().isEmpty() || question.optString("answer").trim().isEmpty())
                        throw new IOException("Invalid Hepatology question");
                }
                boolean mcq = "mcq".equals(kind);
                JSONArray choices = station.getJSONArray(mcq ? "options" : "challenge");
                if ((mcq && choices.length() != 4) || (!mcq && choices.length() < 4))
                    throw new IOException("Invalid Hepatology choices");
                int correct = 0; Set<String> texts = new HashSet<>();
                for (int o = 0; o < choices.length(); o++) {
                    JSONObject choice = choices.getJSONObject(o);
                    String text = choice.getString("text").trim().toLowerCase(java.util.Locale.ROOT);
                    if (text.isEmpty() || !texts.add(text)) throw new IOException("Duplicate Hepatology choice");
                    if (choice.getBoolean("correct")) correct++;
                    if (!mcq && choice.optString("explanation").trim().isEmpty()) throw new IOException("Missing game explanation");
                }
                if (mcq && (correct != 1 || station.optString("explanation").trim().isEmpty()))
                    throw new IOException("Invalid Hepatology answer key");
                if (!mcq && (correct == 0 || correct == choices.length())) throw new IOException("Invalid Hepatology game");
            }
            if (category.hasImages()) {
                String image = station.getString(category.imageKey());
                if (!category.acceptsImage(image))
                    throw new IOException("Invalid clinical image path");
                String requiredStatus = category == ToacsCategory.XRAY ? "clinical_review_complete" : "source_review_complete";
                if (category != ToacsCategory.ECG && (!requiredStatus.equals(station.optString("status"))
                        || station.optString(category.imageCreditKey()).trim().isEmpty()))
                    throw new IOException("Unapproved clinical image");
                if (required.add(image)) {
                    File file = verifiedFile(directory, image, hashes);
                    BitmapFactory.Options options = new BitmapFactory.Options();
                    options.inJustDecodeBounds = true;
                    BitmapFactory.decodeFile(file.getPath(), options);
                    if (options.outWidth <= 0 || options.outHeight <= 0)
                        throw new IOException("Invalid image");
                }
            }
        }
        if (hashes.length() != required.size()) throw new IOException("Unexpected manifest entries");
    }

    private static void validateIllustratedStation(File directory, ToacsCategory category,
            JSONObject station, int index, JSONObject hashes, Set<String> required) throws Exception {
        String suffix = String.format(java.util.Locale.ROOT, "%02d", index + 1);
        String diagram = station.getString("answerImage");
        String study = station.getString("studyPdf");
        Object question = station.opt("answerImageQuestion");
        if (!station.getString("scenarioImage").equals(category.id + "/film-" + suffix + ".jpg")
                || !diagram.equals(category.id + "/parts-" + suffix + ".jpg")
                || !(station.opt("answerImageCaption") instanceof String)
                || station.getString("answerImageCaption").trim().isEmpty()
                || !(question instanceof Integer) || (int) question < 1
                || (int) question > station.getJSONArray("questions").length()
                || (category == ToacsCategory.TIPS_INSTRUMENTS && (int) question != 2))
            throw new IOException("Invalid station diagram");
        int count = station.getInt("studyPageCount");
        if (!study.equals(category.id + "/study-" + suffix + ".pdf") || count < 1 || count > 20
                || station.has("originalPdf") || station.has("originalPages")
                || station.has("originalIndexPdf") || station.has("originalIndexPages"))
            throw new IOException("Invalid illustrated study pages");
        validateTipsImage(verifiedFile(directory, diagram, hashes), category);
        validateOriginalPdf(verifiedFile(directory, study, hashes), count);
        required.add(diagram);
        required.add(study);
    }

    private static void validateSourcePages(File directory, ToacsCategory category,
            JSONObject station, JSONObject hashes, Set<String> required) throws Exception {
        String original = station.getString("originalPdf");
        if (!category.acceptsOriginalPdf(original)) throw new IOException("Invalid original PDF path");
        JSONArray pages = station.getJSONArray("originalPages");
        if (pages.length() < 1 || pages.length() > 1000) throw new IOException("Invalid original pages");
        int previous = 0;
        for (int p = 0; p < pages.length(); p++) {
            int page = pages.getInt(p);
            if (page <= previous || page > 10000) throw new IOException("Invalid original page order");
            previous = page;
        }
        File originalFile = verifiedFile(directory, original, hashes);
        required.add(original);
        validateOriginalPdf(originalFile, pages.length());
        if (station.has("originalIndexPdf")) {
            String index = station.getString("originalIndexPdf");
            if (!category.acceptsOriginalPdf(index)) throw new IOException("Invalid PDF index path");
            JSONArray indexPages = station.getJSONArray("originalIndexPages");
            if (indexPages.length() == 0 || indexPages.length() > 1000)
                throw new IOException("Invalid PDF index pages");
            int start = station.optInt("originalIndexStartPage", 0);
            if (start < 0 || start >= indexPages.length()) throw new IOException("Invalid PDF index start");
            int previousIndex = 0;
            for (int p = 0; p < indexPages.length(); p++) {
                int page = indexPages.getInt(p);
                if (page <= previousIndex || page > 10000) throw new IOException("Invalid PDF index page order");
                previousIndex = page;
            }
            validateOriginalPdf(verifiedFile(directory, index, hashes), indexPages.length());
            required.add(index);
        } else if (station.has("originalIndexPages")) {
            throw new IOException("Missing PDF index file");
        }
    }

    private static void validateTipsImage(File file, ToacsCategory category) throws IOException {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0
                || (long) options.outWidth * options.outHeight > 16_000_000L
                || (category == ToacsCategory.TIPS_INSTRUMENTS
                    && (options.outWidth > 1600 || options.outHeight > 1900)))
            throw new IOException("Invalid or oversized station image");
    }

    private static void validateTipsEnrichment(JSONObject station) throws Exception {
        for (String field : new String[]{"sourceNotes", "mnemonic"}) {
            if (station.has(field) && station.getString(field).trim().isEmpty())
                throw new IOException("Empty study note");
        }
        if (station.has("examTips")) {
            JSONArray tips = station.getJSONArray("examTips");
            if (tips.length() == 0) throw new IOException("Empty exam tips");
            for (int i = 0; i < tips.length(); i++)
                if (tips.getString(i).trim().isEmpty()) throw new IOException("Empty exam tip");
        }
        if (station.has("clinicalUpdate")) {
            if (station.getString("clinicalUpdate").trim().isEmpty()
                    || !station.getString("reviewedDate").matches("\\d{4}-\\d{2}-\\d{2}"))
                throw new IOException("Invalid clinical review");
            JSONArray references = station.getJSONArray("references");
            if (references.length() == 0) throw new IOException("Missing clinical update references");
            for (int i = 0; i < references.length(); i++) {
                java.net.URI reference = new java.net.URI(references.getString(i));
                if (!"https".equals(reference.getScheme()) || reference.getHost() == null
                        || reference.getUserInfo() != null)
                    throw new IOException("Invalid clinical update reference");
            }
        }
    }

    private static void validateOriginalPdf(File file, int pageCount) throws IOException {
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] header = new byte[5];
            if (input.read(header) != header.length
                    || !"%PDF-".equals(new String(header, StandardCharsets.US_ASCII)))
                throw new IOException("Invalid original PDF header");
        }
        // Parse before installation, rather than reporting a corrupt file as downloaded.
        try (com.tom_roush.pdfbox.pdmodel.PDDocument pdf = com.tom_roush.pdfbox.pdmodel.PDDocument.load(
                file, com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly())) {
            if (pdf.isEncrypted() || pdf.getNumberOfPages() != pageCount)
                throw new IOException("Original PDF page count mismatch");
            for (com.tom_roush.pdfbox.pdmodel.PDPage page : pdf.getPages()) {
                if (page.getMediaBox().getWidth() <= 0 || page.getMediaBox().getHeight() <= 0)
                    throw new IOException("Invalid original PDF page dimensions");
            }
        }
    }

    private static File verifiedFile(File directory, String path, JSONObject hashes) throws Exception {
        File root = directory.getCanonicalFile();
        File file = new File(root, path).getCanonicalFile();
        if (!file.getPath().startsWith(root.getPath() + File.separator) || !file.isFile()
                || file.length() <= 0 || file.length() > MAX_FILE) throw new IOException("Invalid pack file");
        String expected = hashes.getString(path);
        if (!expected.matches("[a-fA-F0-9]{64}")) throw new IOException("Invalid checksum");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder actual = new StringBuilder();
        for (byte b : digest.digest()) actual.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        if (!expected.equalsIgnoreCase(actual.toString())) throw new IOException("Pack checksum mismatch");
        return file;
    }
}
