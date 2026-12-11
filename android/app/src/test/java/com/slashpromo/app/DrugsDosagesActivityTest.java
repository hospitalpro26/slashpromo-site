package com.slashpromo.app;

import android.app.Application;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import org.json.JSONObject;
import org.json.JSONArray;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.Shadows;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class)
public class DrugsDosagesActivityTest {
    private ActivityController<DrugsDosagesActivity> controller;
    private DrugsDosagesActivity activity;

    @Before public void clearSavedReferences() {
        RuntimeEnvironment.getApplication().getSharedPreferences("drug-reference", 0).edit().clear().commit();
    }
    @After public void closeActivity() {
        if (controller != null) controller.pause().stop().destroy();
    }
    private void open(String query) {
        Intent intent = new Intent(RuntimeEnvironment.getApplication(), DrugsDosagesActivity.class);
        if (query != null) intent.putExtra("query", query);
        controller = Robolectric.buildActivity(DrugsDosagesActivity.class, intent).setup();
        activity = controller.get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(findText(root(), "Reference unavailable"));
    }

    @Test public void conditionSearchOpensIndicationSpecificDrugAndReturnsToQuery() throws Exception {
        open("HIGH blood PRESSURE");
        clickDescription("Hypertension. Condition · treatment approach and doses");
        assertNotNull(findText(root(), "Medicines for this condition"));
        DrugReferenceCatalog catalog = DrugReferenceCatalog.load(activity);
        JSONObject hypertension = catalog.condition("hypertension");
        JSONObject regimen = hypertension.getJSONArray("regimens").getJSONObject(0);
        String expectedDrug = catalog.drug(regimen.getString("drugId")).getString("name");
        assertNotNull(findText(root(), regimen.getString("dose")));
        clickText("Drug details, adjustments & interactions");
        assertNotNull(findText(root(), expectedDrug));
        assertNotNull(findText(root(), "Doses by condition"));
        assertNotNull(findText(root(), regimen.getString("dose")));
        assertNotNull(findText(root(), "Hypertension  ›"));
        activity.onBackPressed();
        assertNotNull(findText(root(), "Medicines for this condition"));
        activity.onBackPressed();
        assertEquals("HIGH blood PRESSURE", queryField().getText().toString());
        assertNotNull(findText(root(), "Hypertension  ›"));
    }

    @Test public void systemNavigationFindsConditionAndSavedReferenceSurvivesRecreation() throws Exception {
        open(null);
        DrugReferenceCatalog catalog = DrugReferenceCatalog.load(activity);
        String systemId = catalog.condition("hypertension").getString("systemId");
        String systemName = "";
        for (int i = 0; i < catalog.systems.length(); i++) {
            JSONObject candidate = catalog.systems.getJSONObject(i);
            if (candidate.getString("id").equals(systemId)) systemName = candidate.getString("title");
        }
        clickText("Browse by system");
        clickRow(systemName);
        clickDescription("Hypertension. Condition · treatment approach and doses");
        clickText("☆ Save reference");
        assertNotNull(findText(root(), "★ Saved · tap to remove"));
        recreate();
        assertNotNull(findText(root(), "Hypertension"));
        assertNotNull(findText(root(), "★ Saved · tap to remove"));
        clickText("Home");
        clickText("Saved references");
        assertNotNull(findText(root(), "Hypertension  ›"));
    }

    @Test public void queryAndNavigationStackSurviveRecreation() throws Exception {
        open(null);
        queryField().setText("Amlodipine");
        clickText("Search");
        DrugReferenceCatalog catalog = DrugReferenceCatalog.load(activity);
        clickDescription("Amlodipine. " + catalog.drug("amlodipine").getString("drugClass"));
        assertNotNull(findText(root(), "Doses by condition"));
        recreate();
        assertNotNull(findText(root(), "Amlodipine"));
        activity.onBackPressed();
        assertEquals("Amlodipine", queryField().getText().toString());
        queryField().setText("zzzz-not-a-medicine");
        clickText("Search");
        assertNotNull(findText(root(), "No match in this edition. Try a generic drug name or a shorter condition name. This is a selected reference, not a complete formulary."));
    }

    @Test public void doseAndCautionTextRemainReadableAtCompactWidthAndLargeFont() throws Exception {
        Configuration configuration = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        configuration.fontScale = 1.5f;
        RuntimeEnvironment.getApplication().getResources().updateConfiguration(configuration,
                RuntimeEnvironment.getApplication().getResources().getDisplayMetrics());
        open("Amlodipine");
        DrugReferenceCatalog catalog = DrugReferenceCatalog.load(activity);
        clickDescription("Amlodipine. " + catalog.drug("amlodipine").getString("drugClass"));
        clickDescription("Pregnancy considerations, collapsed");
        View root = root();
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(720 * density);
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
        assertTextFits(root);
        assertNotNull(findText(root(), catalog.drug("amlodipine").getString("pregnancy")));
    }

    @Test public void homeClearsNavigationAndSearchInputIsBounded() {
        open("A".repeat(180));
        assertEquals(120, queryField().length());
        queryField().setText("B".repeat(180));
        assertEquals(120, queryField().length());
        clickText("Home");
        assertNotNull(findText(root(), "Browse by system"));
        activity.onBackPressed();
        assertTrue("Home must return to the library instead of reopening old details", activity.isFinishing());
    }

    @Test public void procedureLedConditionShowsItsPlanWithoutEmptyDrugHeading() throws Exception {
        open(null);
        JSONObject data = DrugReferenceCatalogTest.sourceData();
        JSONObject condition = data.getJSONArray("conditions").getJSONObject(0);
        String plan = "Urgent specialist assessment for definitive procedural treatment; stabilize and monitor while arranging transfer.";
        condition.put("regimens", new JSONArray());
        condition.put("nonDrugManagement", plan);
        java.lang.reflect.Field catalogField = DrugsDosagesActivity.class.getDeclaredField("catalog");
        catalogField.setAccessible(true);
        catalogField.set(activity, new DrugReferenceCatalog(data));
        java.lang.reflect.Method navigate = DrugsDosagesActivity.class.getDeclaredMethod("navigate", String.class, String.class, String.class);
        navigate.setAccessible(true);
        navigate.invoke(activity, "condition", condition.getString("id"), "");
        assertNotNull(findText(root(), "Supportive, procedural or specialist management"));
        assertNotNull(findText(root(), plan));
        assertNull(findText(root(), "Medicines for this condition"));
        clickText("☆ Save reference");
        clickText("Home");
        clickText("Saved references");
        assertNotNull(findText(root(), condition.getString("name") + "  ›"));
    }

    private void recreate() {
        Bundle state = new Bundle();
        Intent intent = activity.getIntent();
        controller.pause().saveInstanceState(state).stop().destroy();
        controller = Robolectric.buildActivity(DrugsDosagesActivity.class, intent).create(state).start().resume().visible();
        activity = controller.get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private View root() { return activity.getWindow().getDecorView(); }
    private EditText queryField() {
        View found = findDescription(root(), "Search condition or generic drug");
        assertTrue("Search box must be accessible", found instanceof EditText);
        return (EditText) found;
    }
    private void clickText(String label) {
        View found = findText(root(), label);
        assertNotNull("Control missing: " + label, found);
        assertTrue("Control not clickable: " + label, found.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void clickDescription(String label) {
        View found = findDescription(root(), label);
        assertNotNull("Accessible control missing: " + label, found);
        assertTrue(found.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void clickRow(String label) {
        View heading = findText(root(), label + "  ›");
        assertNotNull(heading);
        assertTrue(((View) heading.getParent()).performClick());
    }
    private static View findText(View view, String expected) {
        if (view instanceof TextView && expected.contentEquals(((TextView) view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) {
                View found = findText(group.getChildAt(i), expected);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static View findDescription(View view, String expected) {
        if (expected.contentEquals(view.getContentDescription() == null ? "" : view.getContentDescription())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) {
                View found = findDescription(group.getChildAt(i), expected);
                if (found != null) return found;
            }
        }
        return null;
    }
    private void assertTextFits(View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            if (text.getLayout() != null) for (int i=0; i<text.getLayout().getLineCount(); i++)
                assertEquals("Text was truncated: " + text.getText(), 0, text.getLayout().getEllipsisCount(i));
            if (view instanceof Button) assertTrue("Buttons need a 48dp touch target",
                    text.getMinimumHeight() >= Math.round(48 * activity.getResources().getDisplayMetrics().density));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i=0; i<group.getChildCount(); i++) assertTextFits(group.getChildAt(i));
        }
    }
}
