package com.slashpromo.app;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Intent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
        qualifiers = "w320dp-h568dp-mdpi", shadows = HomeDashboardTest.DeviceLock.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class HomeDashboardTest {
    private ActivityController<LibraryActivity> controller;
    private LibraryActivity activity;

    @Before public void start() {
        controller = Robolectric.buildActivity(LibraryActivity.class);
        activity = controller.create().start().resume().get();
        activity.getPreferences(Activity.MODE_PRIVATE).edit().putBoolean("onlineAccount.promptSeen", true).apply();
    }

    @After public void stop() {
        controller.pause().stop().destroy();
    }

    @Test public void emptyLibraryOffersImportAndKeepsSharingLastAboveFixedTabs() {
        unlock();
        ViewGroup screen = screen();
        screen.measure(exact(320), exact(568));
        screen.layout(0, 0, 320, 568);
        List<View> views = descendants(screen);
        ScrollView scroll = null;
        for (View view : views) if (view instanceof ScrollView) { scroll = (ScrollView) view; break; }
        assertNotNull("Home content scrolls on a compact phone", scroll);
        assertTrue(scroll.getChildAt(0).getHeight() > scroll.getHeight());
        List<View> scrolling = descendants(scroll);
        int previous = -1;
        for (String title : new String[]{"Import your first book", "Exam preparation", "Study tools",
                "My library", "Scan book", "Personal workspace", "MLC Certificates", "More",
                "Help & Support", "Share Slashview with friends"}) {
            int current = scrolling.indexOf(label(scrolling, title));
            assertTrue(title + " must follow the preceding section", current > previous);
            previous = current;
        }
        assertNull(labelOrNull(scrolling, "Resume station"));

        View share = action(label(scrolling, "Share Slashview with friends"));
        View lastAction = null;
        for (View view : scrolling) if (view.isClickable() && view.isEnabled()) lastAction = view;
        assertSame("Only the fixed navigation follows Share", share, lastAction);
        for (String tab : new String[]{"Home", "Library", "Study"}) {
            List<View> outsideScroll = new ArrayList<>(views);
            outsideScroll.removeAll(scrolling);
            assertNotNull(label(outsideScroll, tab));
        }
        assertTrue(action(label(scrolling, "Import your first book")).performClick());
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(request);
        Intent picker = request.intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
        assertEquals("application/pdf", picker.getType());

        assertTrue(share.performClick());
        Intent chooser = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_CHOOSER, chooser.getAction());
        Intent message = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertNotNull(message);
        assertEquals(Intent.ACTION_SEND, message.getAction());
        assertTrue(message.getStringExtra(Intent.EXTRA_TEXT)
                .contains("https://github.com/hospitalpro26/slashpromo-site/releases/latest"));
    }

    @Test public void existingLibraryRestoresBookPageAndOffersSeparateStationAndStudyDestinations() throws Exception {
        File directory = new File(activity.getNoBackupFilesDir(), "medical-library");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        assertTrue(new File(directory, "book.pdf").createNewFile());
        assertTrue(new File(directory, "book.sqlite").createNewFile());
        activity.getPreferences(Activity.MODE_PRIVATE).edit().putString("bookTitle", "Reader fixture")
                .putInt("study.legacy.lastPage", 17).putInt("study.legacy.readerTotal", 40)
                .putString("offlineStudy.toacsResume.section", "gastroenterology")
                .putString("offlineStudy.toacsResume.id", "fixture-station")
                .putInt("offlineStudy.toacsResume.question", 2).apply();
        unlock();
        List<View> views = descendants(screen());
        label(views, "Reader fixture");
        label(views, "Page 18 of 40");
        assertNotSame(action(label(views, "Resume reading")), action(label(views, "Resume station")));
        label(views, "Gastroenterology · Question 3");

        assertTrue(action(label(views, "Daily goal")).performClick());
        List<View> progress = descendants(screen());
        label(progress, "Recent activity");
        assertTrue(action(label(progress, "Study analytics")).performClick());
        label(descendants(screen()), "Study analytics");
        backToHome();

        assertTrue(action(label(descendants(screen()), "Study")).performClick());
        label(descendants(screen()), "Study & revision");
        backToHome();
        // 'Library' is both a heading and a bottom tab. Only the tab is interactive.
        List<View> home = descendants(screen());
        View libraryTab = null;
        for (View view : home) {
            if (hasText(view, "Library") && clickableAncestor(view) != null) libraryTab = clickableAncestor(view);
        }
        assertNotNull(libraryTab);
        assertTrue(libraryTab.performClick());
        List<View> library = descendants(screen());
        label(library, "Smart library");
        label(library, "Manage books");
        label(library, "Backup & restore");
    }

    private void unlock() {
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull("Device credential confirmation requested", request);
        assertEquals("android.app.action.CONFIRM_DEVICE_CREDENTIAL", request.intent.getAction());
        activity.onActivityResult(request.requestCode, Activity.RESULT_OK, null);
    }

    private void backToHome() {
        assertTrue(action(label(descendants(screen()), "← Library menu")).performClick());
    }

    private ViewGroup screen() {
        return activity.findViewById(android.R.id.content);
    }

    private static int exact(int size) {
        return View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    }

    private static List<View> descendants(View root) {
        List<View> found = new ArrayList<>();
        collect(root, found);
        return found;
    }

    private static void collect(View view, List<View> found) {
        if (view.getVisibility() != View.VISIBLE) return;
        found.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), found);
        }
    }

    private static boolean hasText(View view, String text) {
        return view instanceof TextView && text.equalsIgnoreCase(((TextView) view).getText().toString());
    }

    private static View labelOrNull(List<View> views, String text) {
        for (View view : views) if (hasText(view, text)) return view;
        return null;
    }

    private static View label(List<View> views, String text) {
        View match = labelOrNull(views, text);
        assertNotNull(text, match);
        return match;
    }

    private static View clickableAncestor(View view) {
        while (view != null && !view.isClickable()) {
            view = view.getParent() instanceof View ? (View) view.getParent() : null;
        }
        return view;
    }

    private static View action(View label) {
        View target = clickableAncestor(label);
        assertNotNull("Missing tap action", target);
        return target;
    }

    @Implements(KeyguardManager.class)
    public static class DeviceLock {
        @Implementation protected boolean isDeviceSecure() { return true; }
        @Implementation protected Intent createConfirmDeviceCredentialIntent(CharSequence title, CharSequence message) {
            return new Intent("android.app.action.CONFIRM_DEVICE_CREDENTIAL");
        }
    }
}
