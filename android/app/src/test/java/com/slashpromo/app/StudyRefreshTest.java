package com.slashpromo.app;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import javax.crypto.SecretKey;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudyRefreshTest {
    private static final byte[] OLD = "[1]".getBytes(StandardCharsets.UTF_8);
    private static final byte[] NEW = "[2,3]".getBytes(StandardCharsets.UTF_8);
    private static String digest(byte[] data) throws Exception {
        return MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(data));
    }
    private static StudyRefresh.Pin pinned() throws Exception {
        return new StudyRefresh.Pin(OLD.length, digest(OLD));
    }
    private static JSONObject metadata(int revision, byte[] data) throws Exception {
        return new JSONObject().put("revision", revision).put("bytes", data.length).put("sha256", digest(data));
    }

    @Test public void legacyOfflineCopyRemainsReadableWithoutNetwork() throws Exception {
        StudyRefresh.Pin pin = StudyRefresh.Pin.saved(OLD, pinned());
        pin.verify(pin.content(OLD));
        assertArrayEquals(OLD, pin.record(OLD));
        assertThrows(IOException.class, () -> pin.verify(NEW));
    }

    @Test public void refreshedCopyReopensWithNewDigestInsideAccountEncryption() throws Exception {
        StudyRefresh.Pin changed = pinned().select(metadata(2, NEW), 100);
        changed.checkReplacement(OLD);
        SecretKey device = MlcCrypto.aes(MlcCrypto.random(32));
        byte[] sealed = MlcCrypto.encrypt(changed.record(NEW), device, "test.bank.account1");
        assertThrows(java.security.GeneralSecurityException.class,
                () -> MlcCrypto.decrypt(sealed, device, "test.bank.account2"));
        byte[] local = MlcCrypto.decrypt(sealed, device, "test.bank.account1");
        StudyRefresh.Pin saved = StudyRefresh.Pin.saved(local, pinned());
        assertEquals(2, saved.revision);
        assertArrayEquals(NEW, saved.content(local));
        saved.verify(saved.content(local));
        changed.checkReplacement(local);
        assertThrows(IOException.class, () -> pinned().checkReplacement(local));
        assertThrows(IOException.class, () -> pinned().select(metadata(2, OLD), 100).checkReplacement(local));
    }

    @Test public void badRevisionOrDamagedContentCannotReplaceCurrentCopy() throws Exception {
        StudyRefresh.Pin old = pinned();
        assertThrows(IOException.class, () -> old.select(metadata(0, NEW), 100));
        assertThrows(IOException.class, () -> old.select(metadata(1, NEW), 100));
        assertThrows(IOException.class, () -> old.select(metadata(2, NEW), 2));
        assertThrows(IOException.class, () -> old.select(metadata(2, NEW).put("sha256", "broken"), 100));
        StudyRefresh.Pin changed = old.select(metadata(2, NEW), 100);
        byte[] damaged = NEW.clone();
        damaged[1] ^= 1;
        assertThrows(IOException.class, () -> changed.record(damaged));
        assertThrows(IOException.class, () -> changed.record(OLD));
        old.verify(OLD);
    }
}
