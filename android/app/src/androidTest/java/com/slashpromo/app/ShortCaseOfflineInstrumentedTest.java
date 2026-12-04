package com.slashpromo.app;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class ShortCaseOfflineInstrumentedTest {
    private static final String TOKEN = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String ACCOUNT = "0123456789abcdef0123456789abcdef";
    private static final ShortCaseChapter SYSTEM = ShortCaseChapter.RESPIRATORY;
    private Context context;
    private AccountClient client;
    private ShortCaseOffline store;
    private ShortCaseOffline.Grant grant;

    @Before public void prepare() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        client = new AccountClient(context);
        client.clearSession();
        client.saveSession(TOKEN);
        store = new ShortCaseOffline(context, client);
        grant = store.accept(ACCOUNT, 3, TOKEN);
    }

    @After public void cleanup() { if (client != null) client.clearSession(); }

    private static byte[] fixture() {
        byte[] payload = new byte[300_000];
        Arrays.fill(payload, (byte) ' ');
        byte[] html = ("<!doctype html><title>Offline fixture</title><h1>Synthetic study chapter</h1>"
                + "<section class='topic' id='topic-3'><nav><small>p. 6</small></nav>"
                + "<header><h2>Offline searchable fixture</h2></header></section>").getBytes(StandardCharsets.UTF_8);
        System.arraycopy(html, 0, payload, 0, html.length);
        return payload;
    }

    private static String digest(byte[] data) throws Exception {
        return MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private void save(byte[] bytes, String sha) throws Exception {
        store.save(grant, TOKEN, SYSTEM, new ByteArrayInputStream(bytes), bytes.length, sha, null);
    }

    private byte[] read() throws Exception {
        try (InputStream in = store.open(grant, TOKEN, SYSTEM); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    @Test public void encryptedDownloadsSurviveInterruptedUpdatesAndRejectAlteration() throws Exception {
        byte[] bytes = fixture();
        String sha = digest(bytes);
        save(bytes, sha);
        assertArrayEquals(bytes, read());
        File directory = new File(context.getNoBackupFilesDir(), "short-cases-v1");
        File[] copies = directory.listFiles((dir, name) -> name.endsWith(".book"));
        assertNotNull(copies);
        assertEquals(1, copies.length);
        try (RandomAccessFile file = new RandomAccessFile(copies[0], "r")) {
            byte[] encrypted = new byte[(int)file.length()];
            file.readFully(encrypted);
            assertFalse(new String(encrypted, StandardCharsets.ISO_8859_1).contains("Synthetic study chapter"));
        }
        try { store.save(grant, TOKEN, SYSTEM, new ByteArrayInputStream(new byte[17]), bytes.length, sha, null); fail(); }
        catch (EOFException expected) { }
        byte[] changed = bytes.clone();
        changed[0] ^= 1;
        try { save(changed, sha); fail(); } catch (IOException expected) { }
        assertArrayEquals(bytes, read());
        try (RandomAccessFile file = new RandomAccessFile(copies[0], "rw")) {
            file.seek(file.length() - 1);
            int last = file.read();
            file.seek(file.length() - 1);
            file.write(last ^ 1);
        }
        try { read(); fail(); } catch (IOException expected) { }
        assertTrue(store.remove(grant, SYSTEM));
        assertFalse(store.saved(grant, SYSTEM));
    }

    @Test public void changedSessionRevisionAndRevocationInvalidateOfflineAccess() throws Exception {
        byte[] bytes = fixture();
        save(bytes, digest(bytes));
        client.saveSession("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb");
        try { store.current(client.session()); fail(); } catch (Exception expected) { }
        try { read(); fail(); } catch (IOException expected) { }
        client.saveSession(TOKEN);
        ShortCaseOffline.Grant changed = store.accept(ACCOUNT, 6, TOKEN);
        assertFalse(store.saved(changed, SYSTEM));
        try { read(); fail(); } catch (IOException expected) { }
        grant = changed;
        save(bytes, digest(bytes));
        store.revoke();
        try { read(); fail(); } catch (IOException expected) { }
        assertFalse(store.saved(grant, SYSTEM));
    }

    @Test public void downloadedChapterOpensInAirplaneModeAndSignOutRemovesIt() throws Exception {
        byte[] bytes = fixture();
        save(bytes, digest(bytes));
        for (ShortCaseChapter unit : ShortCaseChapter.values()) {
            if (unit == SYSTEM) continue;
            byte[] tiny = ("<section class='topic' id='topic-0'><nav><small>1</small></nav><header><h2>"
                    + "Synthetic " + unit.title + "</h2></header></section>").getBytes(StandardCharsets.UTF_8);
            store.save(grant, TOKEN, unit, new ByteArrayInputStream(tiny), tiny.length, digest(tiny), null);
        }
        new ShortCaseBookActivity.ReadingPlace(ShortCaseChapter.RHEUMATOLOGY, "topic-0", 0).save(
                context.getSharedPreferences("short_case_reading_places", 0), ACCOUNT);
        int airplane = Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
        try {
            shell("cmd connectivity airplane-mode enable");
            ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            awaitAirplaneNetworkShutdown(cm);
            assertEquals("Existing grant must remain bound to the signed-in installation", grant.scope, store.current(TOKEN).scope);
            assertTrue("Encrypted download must exist before launching the reader", store.saved(grant, SYSTEM));
            try (ActivityScenario<ShortCaseBookActivity> scenario = ActivityScenario.launch(ShortCaseBookActivity.class)) {
                AtomicReference<Boolean> menuReady = new AtomicReference<>(false);
                AtomicReference<String> notice = new AtomicReference<>("");
                long deadline = SystemClock.elapsedRealtime() + 30_000;
                do {
                    scenario.onActivity(activity -> {
                        menuReady.set(find(activity.root, "Search the whole book") != null);
                        notice.set(activity.notice.getText().toString());
                    });
                    if (!menuReady.get()) SystemClock.sleep(100);
                } while (!menuReady.get() && SystemClock.elapsedRealtime() < deadline);
                assertTrue("Approved offline menu did not open. Last status: " + notice.get(), menuReady.get());
                scenario.onActivity(activity -> {
                    assertNull(find(activity.root, "Read online"));
                    ShortCaseLayoutChecks.capture(activity, "book-home");
                    tap(activity.root, "System collections");
                });
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                scenario.onActivity(activity -> {
                    assertNotNull(find(activity.root, "1–10"));
                    ShortCaseLayoutChecks.capture(activity, "system-collections");
                    tap(activity.root, "11–20");
                    assertNotNull(find(activity.root, "Congenital heart disease"));
                    activity.navigateUp();
                    tap(activity.root, "Search the whole book");
                });
                scenario.onActivity(activity -> {
                    android.widget.EditText input = (android.widget.EditText) findInput(activity.body);
                    assertNotNull(input);
                    input.setText("Offline searchable fixture");
                });
                AtomicReference<Boolean> selected = new AtomicReference<>(false);
                deadline = SystemClock.elapsedRealtime() + 15_000;
                do {
                    scenario.onActivity(activity -> {
                        android.widget.ListView list = (android.widget.ListView) activity.root.getChildAt(activity.root.getChildCount() - 1);
                        int pos = list.getHeaderViewsCount();
                        if (list.getCount() == pos + 1 && list.getItemAtPosition(pos) instanceof ShortCaseTopics.Topic
                                && "Offline searchable fixture".equals(((ShortCaseTopics.Topic) list.getItemAtPosition(pos)).title)) {
                            list.performItemClick(null, pos, pos);
                            selected.set(true);
                        }
                    });
                    if (!selected.get()) SystemClock.sleep(100);
                } while (!selected.get() && SystemClock.elapsedRealtime() < deadline);
                assertTrue("Search should find and open the topic in the existing encrypted download", selected.get());
                AtomicReference<String> title = new AtomicReference<>();
                deadline = SystemClock.elapsedRealtime() + 15_000;
                do {
                    scenario.onActivity(activity -> {
                        View reader = activity.root.getChildAt(activity.root.getChildCount() - 1);
                        if (reader instanceof WebView) title.set(((WebView) reader).getTitle());
                    });
                    if ("Offline fixture".equals(title.get())) break;
                    SystemClock.sleep(100);
                } while (SystemClock.elapsedRealtime() < deadline);
                assertEquals("Offline fixture", title.get());
                scenario.onActivity(activity -> {
                    WebView reader = (WebView) activity.root.getChildAt(activity.root.getChildCount() - 1);
                    assertEquals(SYSTEM.page + "#topic-3", reader.getUrl());
                });
            }
            try (ActivityScenario<AccountPreviewActivity> account = ActivityScenario.launch(AccountPreviewActivity.class)) {
                account.onActivity(activity -> {
                    View signOut = find(activity.getWindow().getDecorView(), "Sign out");
                    assertNotNull(signOut);
                    assertTrue(signOut.performClick());
                    assertTrue(client.session().isEmpty());
                    assertFalse(store.saved(grant, SYSTEM));
                });
            }
            try (ActivityScenario<ShortCaseBookActivity> reader = ActivityScenario.launch(ShortCaseBookActivity.class)) {
                reader.onActivity(activity -> {
                    assertNotNull(find(activity.root, "Open account"));
                    assertNull(find(activity.root, "Read offline"));
                });
            }
        } finally {
            if (airplane == 0) shell("cmd connectivity airplane-mode disable");
        }
    }

    private static void tap(View root, String title) {
        View control = find(root, title);
        assertNotNull("Missing " + title, control);
        while (!control.isClickable() && control.getParent() instanceof View) control = (View) control.getParent();
        assertTrue("No action for " + title, control.performClick());
    }

    private static View findInput(View view) {
        if (view instanceof android.widget.EditText) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = findInput(group.getChildAt(i));
                if (child != null) return child;
            }
        }
        return null;
    }

    private static void awaitAirplaneNetworkShutdown(ConnectivityManager cm) {
        // Android can briefly report no default while handing over from cellular to Wi-Fi.
        // Wait for the advertised internet-capable transports themselves to disconnect.
        long deadline = SystemClock.elapsedRealtime() + 15_000;
        do {
            boolean online = cm.getActiveNetwork() != null;
            for (Network network : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) online = true;
            }
            if (!online) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("The emulator still has an internet-capable network in airplane mode");
    }

    private static void shell(String command) throws Exception {
        ParcelFileDescriptor descriptor = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
            byte[] output = new byte[256];
            while (in.read(output) != -1) { }
        }
    }

    private static View find(View view, String label) {
        if (view instanceof TextView && label.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = find(group.getChildAt(i), label);
                if (child != null) return child;
            }
        }
        return null;
    }
}
