package com.slashpromo.app;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.junit.Assert.*;

public class ToacsPackUpdateTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final ToacsCategory category = ToacsCategory.CLINICAL_RESP_SECTION_B;

    private String stations(int count) throws Exception {
        JSONArray result = new JSONArray();
        for (int i = 1; i <= count; i++) {
            result.put(new JSONObject().put("id", "SV-LONG-RESP-B-" + i)
                    .put("scenario", "Patient history " + i).put("findings", new JSONArray())
                    .put("questions", new JSONArray().put(new JSONObject()
                            .put("question", "Original question?").put("answer", "Original answer."))));
        }
        return result.toString();
    }

    private JSONObject manifest(String text, int count, long version) throws Exception {
        StringBuilder digest = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)))
            digest.append(String.format("%02x", b & 255));
        return new JSONObject().put("schemaVersion", 1).put("category", category.id)
                .put("version", version).put("stationCount", count)
                .put("sha256", new JSONObject().put(category.stationFileName(), digest.toString()));
    }

    private File archive(String text) throws Exception {
        File file = temporary.newFile();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            zip.putNextEntry(new ZipEntry(category.stationFileName()));
            zip.write(text.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return file;
    }

    private ToacsCatalog.Entry entry(JSONObject manifest) {
        return new ToacsCatalog.Entry(null, 1, "test-digest", manifest, new JSONObject());
    }

    private ToacsPackStore installed(int count, long revision) throws Exception {
        ToacsPackStore store = new ToacsPackStore(temporary.newFolder());
        String text = stations(count);
        new ToacsPackInstaller(store).install(category, archive(text), manifest(text, count, revision));
        return store;
    }

    @Test public void detectsAddedStationsWithoutRemovingInstalledMaterial() throws Exception {
        ToacsPackStore store = installed(3, 12);
        assertTrue(store.updateAvailable(category, entry(manifest(stations(15), 15, 13))));
        assertEquals(3, store.installedStationCount(category));
        assertTrue(store.hasInstalledFiles(category));
    }

    @Test public void detectsRevisedContentAtTheSameRevision() throws Exception {
        ToacsPackStore store = installed(3, 12);
        String changed = stations(3).replace("Patient history 1", "Updated history 1");
        assertTrue(store.updateAvailable(category, entry(manifest(changed, 3, 12))));
        assertFalse(store.updateAvailable(category, entry(manifest(stations(3), 3, 12))));
    }

    @Test public void staleCatalogDoesNotOfferDowngrade() throws Exception {
        ToacsPackStore store = installed(15, 13);
        assertFalse(store.updateAvailable(category, entry(manifest(stations(3), 3, 12))));
    }

    @Test public void validUpdateReplacesPackAndPreservesUnrelatedStudyFiles() throws Exception {
        ToacsPackStore store = installed(3, 12);
        File userNotes = temporary.newFile("private-notes.txt");
        Files.write(userNotes.toPath(), "Keep my notes".getBytes(StandardCharsets.UTF_8));
        String text = stations(15);
        new ToacsPackInstaller(store).install(category, archive(text), manifest(text, 15, 13));
        assertEquals(15, store.installedStationCount(category));
        assertEquals(13, store.installedRevision(category));
        assertTrue(store.matchesInstalled(category, entry(manifest(text, 15, 13))));
        assertEquals("Keep my notes", new String(Files.readAllBytes(userNotes.toPath()), StandardCharsets.UTF_8));
    }

    @Test public void refreshChecksTheFilesEvenWhenTheManifestMatches() throws Exception {
        ToacsPackStore store = installed(3, 12);
        ToacsCatalog.Entry latest = entry(manifest(stations(3), 3, 12));
        assertTrue(ToacsCatalog.verifiedOfflineCopy(store, category, latest));
        File station = new File(store.installedDirectory(category), category.stationFileName());
        Files.write(station.toPath(), "[]".getBytes(StandardCharsets.UTF_8));
        assertTrue(store.matchesInstalled(category, latest));
        assertFalse(ToacsCatalog.verifiedOfflineCopy(store, category, latest));
        new ToacsPackInstaller(store).install(category, archive(stations(3)), latest.manifest);
        assertTrue(ToacsCatalog.verifiedOfflineCopy(store, category, latest));
    }

    @Test public void invalidUpdateKeepsOldPackReadable() throws Exception {
        ToacsPackStore store = installed(3, 12);
        JSONObject expected = manifest(stations(15), 15, 13);
        try {
            new ToacsPackInstaller(store).install(category, archive(stations(2)), expected);
            fail("Mismatched archive must be rejected");
        } catch (Exception expectedFailure) {
            assertEquals(3, store.installedStationCount(category));
            assertEquals(12, store.installedRevision(category));
            assertTrue(store.matchesInstalled(category, entry(manifest(stations(3), 3, 12))));
        }
    }

    @Test public void staleCompletedDownloadCannotOverwriteNewerPack() throws Exception {
        ToacsPackStore store = installed(15, 13);
        try {
            new ToacsPackInstaller(store).install(category, archive(stations(3)), manifest(stations(3), 3, 12));
            fail("Older revision must be rejected");
        } catch (Exception expectedFailure) {
            assertEquals(15, store.installedStationCount(category));
            assertEquals(13, store.installedRevision(category));
        }
    }
}
