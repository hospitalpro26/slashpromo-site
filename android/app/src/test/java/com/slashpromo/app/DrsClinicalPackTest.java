package com.slashpromo.app;

import static org.junit.Assert.*;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class DrsClinicalPackTest {
    private static final String PAGE = "<!doctype html><html><head>"
            + "<meta name=\"slashview-case\" content=\"drs-respiratory-v1\">"
            + "</head><body>Sample</body></html>";
    private static final String ACCOUNT = "0123456789abcdef0123456789abcdef";

    @Test public void boundedDocumentAcceptsKnownOrStreamedLength() throws Exception {
        byte[] expected = PAGE.getBytes(StandardCharsets.UTF_8);
        List<Integer> progress = new ArrayList<>();
        for (long length : new long[]{expected.length, -1}) {
            byte[] data = DrsClinicalPack.read(new ByteArrayInputStream(expected), length, progress::add);
            assertArrayEquals(expected, data);
            assertEquals(PAGE, DrsClinicalPack.validate(data));
        }
        assertFalse(progress.isEmpty());
        assertTrue(progress.get(0) > 0 && progress.get(0) < 100);
    }

    @Test public void wrongVersionTruncationAndOversizeFailClosed() {
        for (String bad : new String[]{"", "<html>Sign in</html>", PAGE.replace("v1", "v2"),
                PAGE.replace("</html>", ""), PAGE.replace("</head>", "")})
            assertThrows(IOException.class, () -> DrsClinicalPack.validate(bad.getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> DrsClinicalPack.read(
                new ByteArrayInputStream(new byte[1]), 2, p -> {}));
        assertThrows(IOException.class, () -> DrsClinicalPack.read(
                new ByteArrayInputStream(new byte[1]), 1L + DrsClinicalPack.LIMIT, p -> {}));
        assertThrows(IOException.class, () -> DrsClinicalPack.read(
                new ByteArrayInputStream(new byte[DrsClinicalPack.LIMIT + 1]), -1, p -> {}));
    }

    @Test public void memberOriginsIsolateProgressAndNeverContainCredentials() throws Exception {
        String origin = DrsClinicalPack.origin(ACCOUNT);
        assertTrue(origin.matches("https://[a-f0-9]{40}\\.drs\\.invalid/"));
        assertFalse(origin.contains(ACCOUNT));
        assertEquals(origin, DrsClinicalPack.origin(ACCOUNT));
        assertNotEquals(origin, DrsClinicalPack.origin("f" + ACCOUNT.substring(1)));
        assertThrows(SecurityException.class, () -> DrsClinicalPack.origin(""));
        assertThrows(SecurityException.class, () -> DrsClinicalPack.fetch("", "", p -> {}));
    }
}
