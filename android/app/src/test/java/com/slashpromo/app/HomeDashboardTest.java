package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Intent;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupMenu;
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
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowPopupMenu;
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

    @Test public void personalSecurityIsOnHomeAndInAccountOptions() {
        unlock();
        View row = action(label(descendants(screen()), "Security"));
        assertTrue(row.getContentDescription().toString().contains("5 minutes"));
        assertTrue(row.performClick());
        AlertDialog picker = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("5 minutes",picker.getListView().getItemAtPosition(2));
        assertEquals(2,picker.getListView().getCheckedItemPosition());
        picker.dismiss();
        assertTrue(control("Account options").performClick());
        AlertDialog account = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Security",account.getListView().getItemAtPosition(2));
        account.dismiss();
    }

    @Test public void dictionaryOpensImmediatelyAfterMrcp() {
        unlock();
        List<View> views = descendants(screen());
        View entry = label(views, "Medical Dictionary");
        assertTrue(views.indexOf(entry) > views.indexOf(label(views,"MRCP Part 2")));
        assertTrue(views.indexOf(entry) < views.indexOf(label(views,"Drugs & Dosages")));
        assertTrue(action(entry).performClick());
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(MedicalDictionaryActivity.class.getName(),intent.getComponent().getClassName());
        View english = label(views,"English Dictionary");
        assertTrue(views.indexOf(english) > views.indexOf(entry));
        assertTrue(views.indexOf(english) < views.indexOf(label(views,"Drugs & Dosages")));
        assertTrue(action(english).performClick());
        assertEquals(EnglishDictionaryActivity.class.getName(),Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());
    }

    @Test public void exploreOpensTheMemberHubWithoutSharingNativeData() {
        unlock();
        List<View> views = descendants(screen());
        View explore = action(label(views, "Explore more"));
        assertFalse(explore.getContentDescription().toString().contains("browser"));
        assertTrue(explore.performClick());
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ExploreActivity.class.getName(), intent.getComponent().getClassName());
        assertNull(intent.getData());
        assertNull(intent.getAction());
        assertFalse(intent.hasCategory(Intent.CATEGORY_BROWSABLE));
        assertTrue(intent.getBooleanExtra("slashview.guarded",false));
        assertEquals(1,intent.getExtras().size());
        assertNull(intent.getClipData());
        assertNotSame(explore, action(label(views, "Nearby Chat")));
    }

    @Test public void mrcpIsAStandAloneHomeDestination() {
        unlock();
        List<View> views = descendants(screen());
        View entry = label(views, "MRCP Part 2");
        assertTrue(views.indexOf(entry) > views.indexOf(label(views,"Exam preparation")));
        assertTrue(views.indexOf(entry) < views.indexOf(label(views,"Drugs & Dosages")));
        assertTrue(action(entry).performClick());
        Intent intent=Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(MrcpActivity.class.getName(),intent.getComponent().getClassName());
    }

    @Test public void studyCentreOpensOriginalCardsWithoutRewritingOrRevealingAnswers() {
        String legacy="[{\"question\":\"Original question\",\"answer\":\"Private answer\"}]";
        activity.getPreferences(Activity.MODE_PRIVATE).edit().putString("offlineStudy.flashcards",legacy).apply();
        unlock();
        assertTrue(action(label(descendants(screen()), "Smart Study Centre")).performClick());
        label(descendants(screen()), "1 due now");
        assertTrue(action(label(descendants(screen()), "Review due cards")).performClick());
        label(descendants(screen()), "Original question");
        assertNull(labelOrNull(descendants(screen()), "Private answer"));
        assertTrue(action(label(descendants(screen()), "Reveal answer")).performClick());
        label(descendants(screen()), "Private answer");
        assertEquals(legacy,activity.getPreferences(Activity.MODE_PRIVATE).getString("offlineStudy.flashcards",""));
    }

    @Test public void askDoesNotOfferLockedBooksWithoutAGrant(){
        unlock();
        assertTrue(action(label(descendants(screen()),"Ask Slashview")).performClick());
        label(descendants(screen()),"Choose a source");
        assertNull(labelOrNull(descendants(screen()),"Ask DRs Clinical"));
        assertEquals(0,activity.getPreferences(Activity.MODE_PRIVATE).getInt("study.legacy.lastPage",0));
    }

    @Test public void universalSearchIsAccessibleWithoutImportingOrDeletingBooks() {
        unlock();
        ViewGroup root = screen();
        assertTrue(action(label(descendants(root), "Universal smart search")).performClick());
        List<View> searchViews = descendants(screen());
        label(searchViews, "Universal smart search");
        label(searchViews, "Search accessible material");
        assertTrue(action(label(searchViews, "Search accessible material")).performClick());
        label(descendants(screen()), "Universal smart search");
        assertEquals(0, activity.getPreferences(Activity.MODE_PRIVATE).getInt("study.legacy.lastPage", 0));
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
        controller.visible();
        assertTrue(control("Library options").performClick());
        Menu tools = ShadowPopupMenu.getLatestPopupMenu().getMenu();
        assertEquals(2, tools.size());
        assertEquals("Manage books", tools.getItem(0).getTitle().toString());
        assertEquals("Backup & restore", tools.getItem(1).getTitle().toString());
    }

    @Test public void smartShelfFiltersExistingBooksAndRecoversFromAnEmptySelection() throws Exception {
        File directory = new File(activity.getNoBackupFilesDir(), "medical-library");
        for (File volume : new File[]{directory, new File(directory, "volume-a")}) {
            assertTrue(volume.isDirectory() || volume.mkdirs());
            assertTrue(new File(volume, "book.pdf").createNewFile());
            assertTrue(new File(volume, "book.sqlite").createNewFile());
        }
        activity.getPreferences(Activity.MODE_PRIVATE).edit()
                .putString("bookTitle", "Clinical Medicine")
                .putString("study.volume-a.title", "Bedside ECG")
                .putString("study.volume-a.subject", "Cardiology")
                .putInt("study.legacy.lastPage", 74)
                .putInt("study.legacy.readerTotal", 100)
                .putLong("study.legacy.lastOpened", 20L).apply();
        unlock();
        controller.visible();
        assertTrue(action(label(descendants(screen()), "My library")).performClick());
        assertNotNull(control("Options for Clinical Medicine"));
        assertNotNull(control("Options for Bedside ECG"));
        chooseFilter("All books", "Subject: Cardiology");
        assertNull(controlOrNull("Options for Clinical Medicine"));
        assertNotNull(control("Options for Bedside ECG"));
        chooseFilter("Subject: Cardiology", "Recently read");
        assertNotNull(control("Options for Clinical Medicine"));
        assertNull(controlOrNull("Options for Bedside ECG"));
        chooseFilter("Recently read", "Favourites");
        assertNull(controlOrNull("Options for Clinical Medicine"));
        assertNull(controlOrNull("Options for Bedside ECG"));
        assertTrue(action(label(descendants(screen()), "Show all books")).performClick());
        assertNotNull(control("Options for Clinical Medicine"));
        assertTrue(control("Options for Bedside ECG").performClick());
        PopupMenu popup = ShadowPopupMenu.getLatestPopupMenu();
        Menu options = popup.getMenu();
        assertEquals("Add favourite", options.getItem(0).getTitle().toString());
        assertEquals("Set subject folder", options.getItem(1).getTitle().toString());
        assertTrue(options.performIdentifierAction(options.getItem(0).getItemId(), 0));
        popup.dismiss();
        assertTrue(activity.getPreferences(Activity.MODE_PRIVATE).getBoolean("study.volume-a.favourite", false));
        chooseFilter("All books", "Favourites");
        assertNotNull(control("Options for Bedside ECG"));
        assertNull(controlOrNull("Options for Clinical Medicine"));
    }

    private void chooseFilter(String current, String target) {
        assertTrue(control("Filter: " + current).performClick());
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        ListView choices = dialog.getListView();
        for (int i = 0; i < choices.getCount(); i++) {
            if (target.equals(choices.getItemAtPosition(i))) {
                assertTrue(choices.performItemClick(null, i, choices.getItemIdAtPosition(i)));
                return;
            }
        }
        fail("Missing filter option " + target);
    }

    private View controlOrNull(String description) {
        for (View view : descendants(screen())) {
            if (description.equals(view.getContentDescription())) return view;
        }
        return null;
    }

    private View control(String description) {
        View result = controlOrNull(description);
        assertNotNull("Missing control " + description, result);
        return result;
    }

    private void unlock() {
        AppLockTest.unlock(controller);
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
