package com.slashpromo.app;

import static org.junit.Assert.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class PrivateBookDownloadInstrumentedTest {
    @Test public void interruptedDownloadResumesAtCompletePieceAndRejectsCorruption() throws Exception {
        File file = File.createTempFile("download-test", ".part",
                InstrumentationRegistry.getInstrumentation().getTargetContext().getCacheDir());
        try {
            byte[] data = new byte[PrivateBookDownload.PIECE + 64];
            Arrays.fill(data, (byte)42);
            String hash = MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(data));
            try {
                PrivateBookDownload.receive(file, data.length, hash, (piece, length) ->
                        new ByteArrayInputStream(data, piece * PrivateBookDownload.PIECE, piece == 0 ? length : 2),
                        () -> true, received -> {});
                fail("Interrupted piece should fail");
            } catch (IOException expected) { assertEquals(PrivateBookDownload.PIECE, file.length()); }
            ArrayList<Integer> requested = new ArrayList<>();
            PrivateBookDownload.receive(file, data.length, hash, (piece, length) -> {
                requested.add(piece);
                return new ByteArrayInputStream(data, piece*PrivateBookDownload.PIECE, length);
            }, () -> true, received -> {});
            assertEquals(Arrays.asList(1), requested);
            assertEquals(hash, OxfordTopicStudy.digest(file));
            try(RandomAccessFile disk = new RandomAccessFile(file, "rw")) { disk.write(31); }
            try {
                PrivateBookDownload.receive(file, data.length, hash, (piece,length) -> {
                    throw new AssertionError("Existing file should be verified");
                }, () -> true, received -> {});
                fail("Corrupted file should fail");
            } catch (IOException expected) { assertEquals(0, file.length()); }
        } finally {file.delete();}
    }
}
