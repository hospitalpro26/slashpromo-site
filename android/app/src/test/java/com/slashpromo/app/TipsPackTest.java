package com.slashpromo.app;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

/** Exercises complete downloaded packs, including their original PDF, without network access. */
@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28,
    instrumentedPackages={"com.slashpromo.app"},shadows={BookOfflineAccessTest.Transport.class,
        BookOfflineAccessTest.DeviceKey.class})
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
public class TipsPackTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final ToacsCategory category = ToacsCategory.TIPS_NEUROLOGY;
    private static final String PDF_PATH = "tipsneurology/station-01.pdf";

    @Before public void initializePdfLibrary() throws Exception {
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        BookOfflineAccessTest.Transport.session=BookOfflineAccessTest.SESSION;
        BookOfflineAccessTest.DeviceKey.fail=false;
        ExamAccessTestSupport.grant(RuntimeEnvironment.getApplication());
    }

    private byte[] pdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int page = 0; page < pages; page++) document.addPage(new PDPage(PDRectangle.A4));
            document.save(out);
            return out.toByteArray();
        }
    }

    private byte[] station(String path, JSONArray originalPages) throws Exception {
        JSONObject question = new JSONObject().put("question", "What is your diagnosis?")
                .put("answer", "Synthetic answer for an offline test.");
        JSONObject station = new JSONObject().put("id", "tips-test-01")
                .put("title", "Neurology - Station 1").put("system", "Neurology")
                .put("scenario", "A synthetic clinical scenario without patient data.")
                .put("findings", new JSONArray()).put("questions", new JSONArray().put(question))
                .put("originalPdf", path).put("originalPages", originalPages);
        return new JSONArray().put(station).toString().getBytes(StandardCharsets.UTF_8);
    }

    private Map<String, byte[]> files(byte[] pdf) throws Exception {
        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(category.stationFileName(), station(PDF_PATH, new JSONArray().put(1).put(2)));
        files.put(PDF_PATH, pdf);
        return files;
    }

    private JSONObject manifest(Map<String, byte[]> files, long revision) throws Exception {
        JSONObject hashes = new JSONObject();
        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            StringBuilder hash = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-256").digest(file.getValue()))
                hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            hashes.put(file.getKey(), hash.toString());
        }
        return new JSONObject().put("schemaVersion", 1).put("category", category.id)
                .put("version", revision).put("stationCount", new JSONArray(new String(
                        files.get(category.stationFileName()), StandardCharsets.UTF_8)).length()).put("sha256", hashes);
    }

    private File archive(Map<String, byte[]> files) throws Exception {
        File file = temporary.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return file;
    }

    private ToacsPackStore installed(Map<String, byte[]> files) throws Exception {
        ToacsPackStore store = new ToacsPackStore(RuntimeEnvironment.getApplication(), temporary.newFolder());
        new ToacsPackInstaller(store).install(category, archive(files), manifest(files, 1));
        return store;
    }

    private void assertStillInstalled(ToacsPackStore store, Map<String, byte[]> expected) throws Exception {
        assertTrue(store.hasInstalledFiles(category));
        assertEquals(1, store.installedRevision(category));
        assertArrayEquals(expected.get(PDF_PATH), Files.readAllBytes(store.originalPdfFile(category, PDF_PATH).toPath()));
        try (InputStream in = store.openStations(category); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024]; int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            assertArrayEquals(expected.get(category.stationFileName()), out.toByteArray());
        }
    }

    @Test public void statusQueriesDoNotInstallOrCreateAStorageDirectory() throws Exception {
        File root = new File(temporary.getRoot(), "uninstalled");
        ToacsPackStore store = new ToacsPackStore(RuntimeEnvironment.getApplication(), root);
        assertTrue(category.isTips());
        assertFalse(ToacsCategory.NEURO.isTips());
        assertFalse(store.hasInstalledFiles(category));
        assertEquals(0, store.installedStationCount(category));
        assertEquals(0, store.installedRevision(category));
        assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
        assertFalse(root.exists());
    }

    @Test public void completeTwoPagePackInstallsBothViewsForOfflineReading() throws Exception {
        Map<String, byte[]> files = files(pdf(2));
        ToacsPackStore store = installed(files);
        assertStillInstalled(store, files);
        assertEquals(1, store.installedStationCount(category));
        try (PDDocument document = PDDocument.load(store.originalPdfFile(category, PDF_PATH))) {
            assertEquals(2, document.getNumberOfPages());
        }
    }


    @Test public void revokedExamApprovalLocksSavedContentWithoutRemovingThePack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        ExamAccessTestSupport.revoke(RuntimeEnvironment.getApplication());
        assertTrue(store.hasInstalledFiles(category));
        assertEquals(1, store.installedRevision(category));
        assertThrows(IOException.class, () -> store.openStations(category));
        assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
        ExamAccessTestSupport.grant(RuntimeEnvironment.getApplication());
        assertStillInstalled(store, good);
    }

    @Test public void ownerCanBlockAndRestoreSavedTipsWithoutASecondCode() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        ExamAccessTestSupport.restrict(context, "toacs-tips");
        assertTrue(ExamAccess.approved(context));
        assertThrows(IOException.class, () -> store.openStations(category));
        assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
        assertTrue(store.hasInstalledFiles(category));
        ExamAccessTestSupport.grant(context, BookOfflineAccessTest.ACCOUNT, BookOfflineAccessTest.SESSION,
                ExamAccessTestSupport.policy(2, false, false, "tips-mcqs"));
        assertStillInstalled(store, good);
        assertFalse(ExamPolicy.allowed(context, "tips-mcqs"));
    }

    @Test public void logoutOrAnotherSessionCannotReadTheSavedPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        for (String session : new String[]{"", "c".repeat(64)}) {
            BookOfflineAccessTest.Transport.session = session;
            assertThrows(IOException.class, () -> store.openStations(category));
            assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
            assertTrue(store.hasInstalledFiles(category));
        }
        BookOfflineAccessTest.Transport.session = BookOfflineAccessTest.SESSION;
        assertStillInstalled(store, good);
    }

    @Test public void expiredExamApprovalLocksSavedContent() throws Exception {
        ToacsPackStore store = installed(files(pdf(2)));
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofDays(30));
        assertTrue(store.hasInstalledFiles(category));
        assertThrows(IOException.class, () -> store.openStations(category));
        assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
    }

    @Test public void deniedInstallKeepsThePreviouslyVerifiedPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        File replacement = archive(good);
        JSONObject next = manifest(good, 2);
        ExamAccessTestSupport.revoke(RuntimeEnvironment.getApplication());
        assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, replacement, next));
        assertTrue(replacement.isFile());
        assertEquals(1, store.installedRevision(category));
        ExamAccessTestSupport.grant(RuntimeEnvironment.getApplication());
        assertStillInstalled(store, good);
    }


    @Test
    @Config(shadows={BookOfflineAccessTest.Transport.class,BookOfflineAccessTest.DeviceKey.class,
            LogoutDuringValidation.class})
    public void logoutDuringVerificationCannotPromoteTheReplacement() throws Exception {
        LogoutDuringValidation.logout = false;
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        File replacement = archive(good);
        JSONObject next = manifest(good, 2);
        LogoutDuringValidation.logout = true;
        try {
            assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, replacement, next));
            assertEquals("", BookOfflineAccessTest.Transport.session);
            assertEquals(1, store.installedRevision(category));
        } finally {
            LogoutDuringValidation.logout = false;
            BookOfflineAccessTest.Transport.session = BookOfflineAccessTest.SESSION;
        }
        assertStillInstalled(store, good);
    }

    @org.robolectric.annotation.Implements(value=ToacsPackValidator.class,isInAndroidSdk=false)
    public static class LogoutDuringValidation {
        static boolean logout;
        @org.robolectric.annotation.Implementation
        protected static void validate(File directory, ToacsCategory category, JSONObject manifest) {
            org.robolectric.shadow.api.Shadow.directlyOn(ToacsPackValidator.class,"validate",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(File.class,directory),
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(ToacsCategory.class,category),
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(JSONObject.class,manifest));
            if (logout) BookOfflineAccessTest.Transport.session = "";
        }
    }

    @Test public void fileOnlyValidationStoreCannotOpenReaderContent() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = new ToacsPackStore(temporary.newFolder());
        new ToacsPackInstaller(store).install(category, archive(good), manifest(good, 1));
        assertTrue(store.hasInstalledFiles(category));
        assertThrows(IOException.class, () -> store.openStations(category));
        assertThrows(IOException.class, () -> store.originalPdfFile(category, PDF_PATH));
    }

    @Test public void scenarioImageIsVerifiedAndRequiredForOfflineReadiness() throws Exception {
        Map<String,byte[]> good=files(pdf(2));
        String path="tipsneurology/scan.webp";
        android.graphics.Bitmap scan=android.graphics.Bitmap.createBitmap(20,10,android.graphics.Bitmap.Config.ARGB_8888);
        ByteArrayOutputStream out=new ByteArrayOutputStream();scan.compress(android.graphics.Bitmap.CompressFormat.WEBP,90,out);scan.recycle();
        JSONArray data=new JSONArray(new String(good.get(category.stationFileName()),StandardCharsets.UTF_8));
        data.getJSONObject(0).put("scenarioImage",path).put("scenarioImageCaption","Synthetic scan");
        good.put(category.stationFileName(),data.toString().getBytes(StandardCharsets.UTF_8));good.put(path,out.toByteArray());
        ToacsPackStore store=installed(good);assertTrue(store.hasInstalledFiles(category));
        try(InputStream in=store.openScenarioImage(category,path)){assertTrue(in.read()!=-1);}
        Map<String,byte[]> bad=new LinkedHashMap<>(good);bad.put(path,new byte[]{1,2,3});
        assertThrows(IOException.class,()->new ToacsPackInstaller(store).install(category,archive(bad),manifest(bad,2)));
        assertTrue(store.hasInstalledFiles(category));
        assertThrows(IOException.class,()->store.openScenarioImage(category,"tipsnephrology/scan.webp"));
        assertTrue(new File(store.installedDirectory(category),path).delete());assertFalse(store.hasInstalledFiles(category));
    }

    @Test public void backgroundCoordinatorInitializesPdfResourcesWithoutOpeningAnActivity() throws Exception {
        // Simulate a new process: no reader has initialized the library's asset loader.
        java.lang.reflect.Field assets = null;
        for (java.lang.reflect.Field field : PDFBoxResourceLoader.class.getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(field.getModifiers())
                    && android.content.res.AssetManager.class.equals(field.getType())) {
                assets = field;
                break;
            }
        }
        assertNotNull("PDFBox resource loader must expose its asset manager state", assets);
        assets.setAccessible(true);
        assets.set(null, null);
        try {
            new ToacsInstallCoordinator(RuntimeEnvironment.getApplication());
            assertNotNull("A background installation must initialize PDFBox", assets.get(null));
            Map<String, byte[]> files = files(pdf(2));
            assertStillInstalled(installed(files), files);
        } finally {
            PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        }
    }

    @Test public void missingOriginalIsNeverReportedAsReadyOffline() throws Exception {
        ToacsPackStore store = installed(files(pdf(2)));
        assertTrue(store.originalPdfFile(category, PDF_PATH).delete());
        assertFalse(store.hasInstalledFiles(category));
        assertEquals(0, store.installedStationCount(category));
    }

    @Test public void malformedPdfWithMatchingTrustedChecksumCannotReplaceInstalledPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        Map<String, byte[]> malformed = files("%PDF-1.4\nnot a PDF body\n%%EOF\n".getBytes(StandardCharsets.US_ASCII));
        JSONObject trusted = manifest(malformed, 2);
        assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, archive(malformed), trusted));
        assertStillInstalled(store, good);
    }

    @Test public void wrongPageCountCannotReplaceInstalledPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        Map<String, byte[]> shortPdf = files(pdf(1));
        JSONObject trusted = manifest(shortPdf, 2);
        assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, archive(shortPdf), trusted));
        assertStillInstalled(store, good);
    }

    @Test public void missingPdfCannotReplaceInstalledPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        Map<String, byte[]> missing = new LinkedHashMap<>(good);
        missing.remove(PDF_PATH);
        JSONObject trusted = manifest(good, 2);
        assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, archive(missing), trusted));
        assertStillInstalled(store, good);
    }

    @Test public void changedPdfCannotReplaceInstalledPackEvenWhenItParses() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        JSONObject trusted = manifest(good, 2);
        Map<String, byte[]> changed = new LinkedHashMap<>(good);
        changed.put(PDF_PATH, pdf(1));
        assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, archive(changed), trusted));
        assertStillInstalled(store, good);
    }

    @Test public void originalPdfPathsStayInsideTheirOwnSystem() throws Exception {
        ToacsPackStore store = new ToacsPackStore(RuntimeEnvironment.getApplication(), temporary.newFolder());
        for (String path : new String[]{"../station-01.pdf", "tipsneurology/../station-01.pdf",
                "/tipsneurology/station-01.pdf", "neurology/station-01.pdf", "tipsneurology/sub/station-01.pdf",
                "tipsneurology/station-01.html", "tipsneurology/station-01.pdf?download=1"}) {
            assertFalse(path, category.acceptsOriginalPdf(path));
            assertThrows(IOException.class, () -> store.originalPdfFile(category, path));
            Map<String, byte[]> files = new LinkedHashMap<>();
            files.put(category.stationFileName(), station(PDF_PATH, new JSONArray().put(1).put(2)));
            files.put(path, pdf(2));
            File stage = temporary.newFolder();
            assertThrows(IOException.class, () -> ToacsPackExtractor.extract(archive(files), stage, category));
        }
        assertTrue(category.acceptsOriginalPdf(PDF_PATH));
        assertFalse(ToacsCategory.NEURO.acceptsOriginalPdf(PDF_PATH));
        assertThrows(IOException.class, () -> store.originalPdfFile(ToacsCategory.NEURO, PDF_PATH));
        assertFalse(new File(temporary.getRoot(), "station-01.pdf").exists());
    }

    @Test public void nonIncreasingOriginalPageLabelsCannotInstall() throws Exception {
        for (JSONArray pages : new JSONArray[]{new JSONArray().put(2).put(1), new JSONArray().put(1).put(1),
                new JSONArray().put(0).put(1)}) {
            Map<String, byte[]> invalid = files(pdf(2));
            invalid.put(category.stationFileName(), station(PDF_PATH, pages));
            ToacsPackStore store = new ToacsPackStore(RuntimeEnvironment.getApplication(), temporary.newFolder());
            JSONObject trusted = manifest(invalid, 1);
            assertThrows(IOException.class, () -> new ToacsPackInstaller(store).install(category, archive(invalid), trusted));
            assertFalse(store.hasInstalledFiles(category));
        }
    }

    @Test public void oneStationPackUpgradesToNineWithOriginalIndexWithoutRemovingFirstStation() throws Exception {
        Map<String, byte[]> original = files(pdf(2));
        ToacsPackStore store = installed(original);
        Map<String, byte[]> expanded = new LinkedHashMap<>(original);
        JSONArray stations = new JSONArray(new String(original.get(category.stationFileName()), StandardCharsets.UTF_8));
        stations.getJSONObject(0).put("originalIndexPdf", "tipsneurology/index.pdf")
                .put("originalIndexPages", new JSONArray().put(18));
        expanded.put("tipsneurology/index.pdf", pdf(1));
        for (int number = 2; number <= 9; number++) {
            String path = String.format(java.util.Locale.ROOT, "tipsneurology/station-%02d.pdf", number);
            JSONObject next = new JSONArray(new String(station(path, new JSONArray().put(number + 1)),
                    StandardCharsets.UTF_8)).getJSONObject(0).put("id", "tips-test-" + number);
            next.put("clinicalUpdate", "Synthetic clinical update")
                    .put("reviewedDate", "2026-12-11")
                    .put("references", new JSONArray().put("https://example.org/guideline"))
                    .put("examTips", new JSONArray().put("Synthetic learning point"))
                    .put("mnemonic", "Synthetic memory aid");
            stations.put(next);
            expanded.put(path, pdf(1));
        }
        expanded.put(category.stationFileName(), stations.toString().getBytes(StandardCharsets.UTF_8));
        new ToacsPackInstaller(store).install(category, archive(expanded), manifest(expanded, 2));
        assertEquals(2, store.installedRevision(category));
        assertEquals(9, store.installedStationCount(category));
        assertArrayEquals(original.get(PDF_PATH), Files.readAllBytes(store.originalPdfFile(category, PDF_PATH).toPath()));
        assertTrue(store.originalPdfFile(category, "tipsneurology/index.pdf").isFile());
        try (InputStream in = store.openStations(category)) {
            JSONArray installed = new JSONArray(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("tips-test-01", installed.getJSONObject(0).getString("id"));
        }
        assertTrue(store.originalPdfFile(category, "tipsneurology/index.pdf").delete());
        assertFalse("Incomplete originals must not be labelled ready offline", store.hasInstalledFiles(category));
    }

    @Test public void invalidIndexAndUnsourcedClinicalUpdateCannotReplaceInstalledPack() throws Exception {
        Map<String, byte[]> good = files(pdf(2));
        ToacsPackStore store = installed(good);
        for (boolean invalidIndex : new boolean[]{true, false}) {
            Map<String, byte[]> changed = new LinkedHashMap<>(good);
            JSONArray stations = new JSONArray(new String(changed.get(category.stationFileName()), StandardCharsets.UTF_8));
            JSONObject station = stations.getJSONObject(0);
            if (invalidIndex) {
                station.put("originalIndexPdf", "tipsneurology/index.pdf")
                        .put("originalIndexPages", new JSONArray().put(18));
                changed.put("tipsneurology/index.pdf", pdf(2));
            } else {
                station.put("clinicalUpdate", "Synthetic update without references")
                        .put("reviewedDate", "2026-12-11").put("references", new JSONArray());
            }
            changed.put(category.stationFileName(), stations.toString().getBytes(StandardCharsets.UTF_8));
            assertThrows(Exception.class, () -> new ToacsPackInstaller(store)
                    .install(category, archive(changed), manifest(changed, 2)));
            assertStillInstalled(store, good);
        }
    }
}
