package com.slashpromo.app;

import org.junit.Test;
import java.io.*;
import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class VisibleUpdateTest {
    @Test public void interruptedAt64PercentResumesSavedFileWithOneTap() throws Exception {
        File part = File.createTempFile("visible-update", ".part");
        try {
            byte[] apk = new byte[1000000];
            new Random(42).nextBytes(apk);
            List<Long> offsets = new ArrayList<>(), delays = new ArrayList<>();
            VisibleUpdate update = new VisibleUpdate(190, "digest", progress -> {
                long offset = part.length();
                offsets.add(offset);
                int count = offset == 0 ? 640000 : apk.length - (int) offset;
                if (offset > 0) assertTrue(UpdateActivity.validRange("bytes 640000-999999/1000000", offset));
                try (InputStream in = new ByteArrayInputStream(apk, (int) offset, count)) {
                    UpdateActivity.copyApk(in, part, offset > 0, apk.length - offset, () -> true, progress);
                }
                progress.accept(-1);
                return Arrays.equals(apk, Files.readAllBytes(part.toPath()));
            }, delays::add);
            update.run();
            assertTrue(update.finished && update.verified);
            assertEquals(Arrays.asList(0L, 640000L), offsets);
            assertEquals(Arrays.asList(1000L), delays);
            assertArrayEquals(apk, Files.readAllBytes(part.toPath()));
        } finally { part.delete(); }
    }

    @Test public void retriesAreBoundedAndKeepProgress() {
        List<Long> delays = new ArrayList<>();
        AtomicInteger starts = new AtomicInteger();
        VisibleUpdate update = new VisibleUpdate(190, "digest", progress -> {
            if (starts.incrementAndGet() == 1) progress.accept(64);
            throw new SocketTimeoutException();
        }, delays::add);
        update.run();
        assertEquals(Arrays.asList(1000L, 2000L, 4000L, 8000L, 15000L), delays);
        assertEquals(6, starts.get());
        assertTrue(update.message.contains("64%"));
        assertTrue(update.finished && !update.verified);
        assertTrue(update.failure instanceof SocketTimeoutException);
    }

    @Test public void noRetryOnStopInvalidPackageOrUntrustedAddress() {
        for (Exception failure : Arrays.asList(new InterruptedIOException(),
                new UpdateActivity.InvalidUpdate("Signing certificate mismatch"),
                new UpdateActivity.InvalidUpdate("Checksum mismatch"),
                new javax.net.ssl.SSLHandshakeException("Untrusted"),
                new IOException("Untrusted update address"), new IOException("HTTP 404"),
                new IOException("Invalid update range"))) {
            VisibleUpdate update = new VisibleUpdate(190, "digest", p -> { throw failure; },
                    ms -> fail("Should not retry " + failure));
            update.run();
            assertTrue(update.finished && !update.verified);
            assertSame(failure, update.failure);
        }
    }

    @Test public void transferEndsWhenVerificationFails() {
        VisibleUpdate update = new VisibleUpdate(190, "digest", p -> {
            p.accept(-1);
            throw new IOException("Could not save update metadata");
        }, ms -> fail("No retry during verification"));
        update.run();
        assertTrue(update.finished && !update.verified);
    }

    @Test public void acceptedBackgroundHandoffCancelsFurtherVisibleRetries() throws Exception {
        CountDownLatch waiting = new CountDownLatch(1), stopped = new CountDownLatch(1);
        AtomicInteger starts = new AtomicInteger();
        VisibleUpdate update = new VisibleUpdate(190, "digest", p -> {
            starts.incrementAndGet();
            throw new EOFException();
        }, ms -> {
            waiting.countDown();
            try { Thread.sleep(10000); }
            finally { stopped.countDown(); }
        });
        update.start();
        assertTrue(waiting.await(3, TimeUnit.SECONDS));
        update.handOff();
        assertTrue(stopped.await(3, TimeUnit.SECONDS));
        assertEquals(1, starts.get());
    }

    @Test public void retriesServerBusyWithoutRepeatingSuccessfulRequest() {
        AtomicInteger calls = new AtomicInteger();
        VisibleUpdate update = new VisibleUpdate(190, "digest", p -> {
            if (calls.incrementAndGet() == 1) throw new IOException("HTTP 503");
            p.accept(-1);
            return true;
        }, ms -> {});
        update.run();
        assertTrue(update.finished && update.verified);
        assertEquals(2, calls.get());
    }
}
