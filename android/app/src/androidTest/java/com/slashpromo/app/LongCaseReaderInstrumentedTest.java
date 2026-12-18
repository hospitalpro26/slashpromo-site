package com.slashpromo.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.common.PDStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29) // The system Downloads collection starts with API 29.
public class LongCaseReaderInstrumentedTest {
    private static final String ACCOUNT = "11112222333344445555666677778888";
    private static final String TOKEN = "9999888877776666555544443333222211112222333344445555666677778888";
    private static final String QUESTION = "Which marker is printed?";
    private static final String ANSWER = "The synthetic blue marker.";
    private static final String SECOND_PAGE = "Synthetic second page";

    @Test public void approvedReaderRendersOriginalAndEnlargedPagesAndRevealsAnswersOnTap()
            throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client = new AccountClient(context);
        File directory = new File(context.getNoBackupFilesDir(), "long-cases-private-v1");
        assertTrue(directory.isDirectory() || directory.mkdirs());
        File imported = new File(directory, ACCOUNT + "-first-edition.pdf");
        Uri pickedFile = null;
        int airplane = Settings.Global.getInt(context.getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0);
        try {
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown(
                    (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context, client, ACCOUNT, TOKEN, 0);
            if (imported.exists()) assertTrue(imported.delete());

            try (ActivityScenario<LongCaseBookActivity> reader = ActivityScenario.launch(LongCaseBookActivity.class)) {
                awaitText(reader, "Import original Long Cases PDF");
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, "Slashview synthetic reader test.pdf");
                values.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                pickedFile = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                assertNotNull(pickedFile);
                try (OutputStream file = context.getContentResolver().openOutputStream(pickedFile)) {
                    assertNotNull(file);
                    createSyntheticBook(file);
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING, 0);
                assertEquals(1, context.getContentResolver().update(pickedFile, values, null, null));
                Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
                IntentFilter openPdf = new IntentFilter(Intent.ACTION_OPEN_DOCUMENT);
                openPdf.addCategory(Intent.CATEGORY_OPENABLE);
                openPdf.addDataType("application/pdf");
                Intent selection = new Intent().setData(pickedFile).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Instrumentation.ActivityMonitor picker = instrumentation.addMonitor(openPdf,
                        new Instrumentation.ActivityResult(Activity.RESULT_OK, selection), true);
                try {
                    click(reader, "Import original Long Cases PDF");
                    awaitText(reader, "Replace my personal PDF");
                    assertEquals("Reader must launch Android's document picker", 1, picker.getHits());
                    assertTrue("The verified PDF should be imported privately", imported.length() >= 1_000_000);
                } finally {
                    instrumentation.removeMonitor(picker);
                }
                reader.onActivity(a -> a.getPreferences(Context.MODE_PRIVATE).edit()
                        .remove("longcase." + ACCOUNT + ".case")
                        .remove("longcase." + ACCOUNT + ".page.0")
                        .remove("longcase." + ACCOUNT + ".mode.0").apply());
                click(reader, "Respiratory System · 15 cases");
                reader.onActivity(a -> ShortCaseLayoutChecks.capture(a, "long-cases-respiratory-index"));
                click(reader, "01  Bronchial Asthma");
                click(reader, "Original print · page-by-page");
                awaitText(reader, "Next");
                reader.onActivity(activity -> assertTrue("The original page should contain a rendered image",
                        hasImage(activity.body)));
                reader.onActivity(a -> ShortCaseLayoutChecks.capture(a, "long-cases-original-print"));
                click(reader,"Full screen"); BookZoomChecks.check(reader,false);
                click(reader, "Next");
                awaitText(reader, "Next");
                reader.onActivity(activity -> assertNotNull("Original page navigation must reach p. 60",
                        findText(activity.body, "Printed p. 60")));
                click(reader, "Enlarge text");
                awaitText(reader, SECOND_PAGE);
                reader.onActivity(a -> ShortCaseLayoutChecks.capture(a, "long-cases-enlarged-print"));
                click(reader, "← Previous");
                awaitText(reader, "Bronchial Asthma");
                click(reader, "Questions");
                awaitText(reader, QUESTION);
                reader.onActivity(activity -> {
                    TextView answer = findText(activity.body, ANSWER);
                    assertNotNull("A separate answer view must exist", answer);
                    assertEquals("Answers start hidden", View.GONE, answer.getVisibility());
                    ShortCaseLayoutChecks.capture(activity, "long-cases-question-hidden");
                    tap(activity.body, "Reveal answer");
                    assertEquals(View.VISIBLE, answer.getVisibility());
                    ShortCaseLayoutChecks.capture(activity, "long-cases-answer-revealed");
                    tap(activity.body, "Hide answer");
                    assertEquals(View.GONE, answer.getVisibility());
                    tap(activity.body, "See original page");
                });
                awaitText(reader, "Next");
                reader.onActivity(activity -> {
                    assertTrue(hasImage(activity.body));
                    assertNotNull("The source link must return to the question's printed page",
                            findText(activity.body, "Printed p. 59"));
                    activity.onBackPressed();activity.onBackPressed();activity.onBackPressed();
                });
                click(reader,"Cardiovascular System · 17 cases");
                click(reader,"01  Mitral Stenosis");
                click(reader,"Enlarged print · readable text");
                awaitText(reader,"Synthetic cardiovascular first page");
                reader.onActivity(activity->assertNotNull(findText(activity.body,"Printed p. 162")));
            }
        } finally {
            client.clearSession();
            if (airplane == 0) ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
            if (pickedFile != null) context.getContentResolver().delete(pickedFile, null, null);
            if (imported.exists()) assertTrue(imported.delete());
        }
    }

    @Test public void downloadedPracticeOpensWithoutImportingAnyBookAndAnswersStartHidden() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        AccountClient client=new AccountClient(context);
        File directory=new File(context.getNoBackupFilesDir(),"long-cases-private-v1");
        assertTrue(directory.isDirectory()||directory.mkdirs());
        File original=new File(directory,ACCOUNT+"-first-edition.pdf");
        File downloaded=new File(directory,ACCOUNT+"-respiratory-study.enc");
        File cardioDownloaded=new File(directory,ACCOUNT+"-cardiovascular-study.enc");
        String[] newSystems={"gastroenterology","hepatobiliary","nephrology","rheumatology","neurology","endocrinology","hematology","dermatology","miscellaneous"};
        int[] bounds={32,39,48,55,62,76,86,95,108,112};
        int airplane=Settings.Global.getInt(context.getContentResolver(),Settings.Global.AIRPLANE_MODE_ON,0);
        try{
            if(original.exists())assertTrue(original.delete());
            ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode enable");
            ShortCaseOfflineInstrumentedTest.awaitAirplaneNetworkShutdown((ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE));
            client.saveSession(TOKEN);
            ExamDeviceGrant.allow(context, client, ACCOUNT, TOKEN, 0);
            LongCaseOffline offline=new LongCaseOffline(context,client);
            java.lang.reflect.Field names=LongCaseBookActivity.class.getDeclaredField("CASES");
            names.setAccessible(true);
            String[] titles=(String[])names.get(null);
            org.json.JSONArray cases=new org.json.JSONArray();
            for(int i=0;i<15;i++)cases.put(new org.json.JSONObject()
                    .put("id",i+1).put("title",titles[i]).put("scenario","Synthetic practice presentation")
                    .put("reference","Synthetic reference")
                    .put("questions",new org.json.JSONArray().put(new org.json.JSONObject()
                            .put("question",QUESTION).put("answer",ANSWER))));
            offline.saveStudy(ACCOUNT,TOKEN,new org.json.JSONObject().put("schema",1).put("revision",1)
                    .put("kind","original-practice").put("system","respiratory").put("cases",cases));
            assertTrue(downloaded.isFile());
            org.json.JSONArray cardiac=new org.json.JSONArray();
            for(int i=15;i<32;i++)cardiac.put(new org.json.JSONObject()
                    .put("id",i-14).put("title",titles[i]).put("scenario","Synthetic cardiovascular presentation")
                    .put("reference","Synthetic reference")
                    .put("questions",new org.json.JSONArray().put(new org.json.JSONObject()
                            .put("question","Synthetic cardiac question?").put("answer","Synthetic cardiac answer."))));
            offline.saveStudy(ACCOUNT,TOKEN,new org.json.JSONObject().put("schema",1).put("revision",1)
                    .put("kind","original-practice").put("system","cardiovascular").put("cases",cardiac));
            assertTrue(cardioDownloaded.isFile());
            assertEquals("respiratory",offline.readStudy(ACCOUNT,TOKEN).getString("system"));
            assertEquals("cardiovascular",offline.readStudy(ACCOUNT,TOKEN,"cardiovascular").getString("system"));
            for(int group=0;group<newSystems.length;group++){
                String id=newSystems[group];
                org.json.JSONArray prepared=new org.json.JSONArray();
                for(int i=bounds[group];i<bounds[group+1];i++)prepared.put(new org.json.JSONObject()
                        .put("id",i-bounds[group]+1).put("title",titles[i]).put("scenario","Synthetic "+id+" presentation")
                        .put("reference","Synthetic reference")
                        .put("questions",new org.json.JSONArray().put(new org.json.JSONObject()
                                .put("question","Synthetic "+id+" question?").put("answer","Synthetic "+id+" answer."))));
                offline.saveStudy(ACCOUNT,TOKEN,new org.json.JSONObject().put("schema",1).put("revision",1)
                        .put("kind","original-practice").put("system",id).put("cases",prepared));
            }
            for(int group=0;group<newSystems.length;group++){
                org.json.JSONObject pack=offline.readStudy(ACCOUNT,TOKEN,newSystems[group]);
                assertEquals(newSystems[group],pack.getString("system"));
                assertEquals(bounds[group+1]-bounds[group],pack.getJSONArray("cases").length());
            }
            try(ActivityScenario<LongCaseBookActivity> reader=ActivityScenario.launch(LongCaseBookActivity.class)){
                awaitText(reader,"Respiratory System · 15 cases");
                assertFalse("Prepared study must never require a personal PDF",original.exists());
                click(reader,"Respiratory System · 15 cases");
                click(reader,"01  Bronchial Asthma");
                click(reader,"Read case and examiner questions");
                awaitText(reader,QUESTION);
                reader.onActivity(a->{
                    assertNotNull(findText(a.body,"Synthetic practice presentation"));
                    TextView answer=findText(a.body,ANSWER);
                    assertNotNull(answer);
                    assertEquals(View.GONE,answer.getVisibility());
                    tap(a.body,"Reveal answer");
                    assertEquals(View.VISIBLE,answer.getVisibility());
                    tap(a.body,"Hide answer");
                    assertEquals(View.GONE,answer.getVisibility());
                });
                click(reader,"Enlarge text");
                awaitText(reader,QUESTION);
                reader.onActivity(a->{
                    assertEquals(View.GONE,findText(a.body,ANSWER).getVisibility());
                    a.onBackPressed();a.onBackPressed();a.onBackPressed();
                });
                click(reader,"Cardiovascular System · 17 cases");
                click(reader,"01  Mitral Stenosis");
                click(reader,"Read case and examiner questions");
                awaitText(reader,"Synthetic cardiac question?");
                reader.onActivity(a->{
                    TextView answer=findText(a.body,"Synthetic cardiac answer.");
                    assertNotNull(answer);assertEquals(View.GONE,answer.getVisibility());
                    tap(a.body,"Reveal answer");assertEquals(View.VISIBLE,answer.getVisibility());
                    a.onBackPressed();a.onBackPressed();a.onBackPressed();
                });
                reader.onActivity(a->{
                    String[] labels={"Gastroenterology · 7 cases","Hepatobiliary System · 9 cases",
                        "Nephrology · 7 cases","Rheumatology · 7 cases","Neurology · 14 cases",
                        "Endocrinology · 10 cases","Hematology · 9 cases","Dermatology · 13 cases","Miscellaneous · 4 cases"};
                    for(String label:labels)assertNotNull(label,findText(a.body,label));
                });
                click(reader,"Miscellaneous · 4 cases");
                click(reader,"01  Kala-azar");
                click(reader,"Read case and examiner questions");
                awaitText(reader,"Synthetic miscellaneous question?");
                reader.onActivity(a->{
                    TextView answer=findText(a.body,"Synthetic miscellaneous answer.");
                    assertNotNull(answer);assertEquals(View.GONE,answer.getVisibility());
                    tap(a.body,"Reveal answer");assertEquals(View.VISIBLE,answer.getVisibility());
                    a.onBackPressed();a.onBackPressed();a.onBackPressed();
                });
                click(reader,"Search all case titles");
                reader.onActivity(a->{
                    android.widget.EditText field=findSearchField(a.body);
                    assertNotNull("Cross-system title search",field);
                    field.setText("Lupus Nephritis");
                    tap(a.body,"Lupus Nephritis");
                });
                click(reader,"Read case and examiner questions");
                awaitText(reader,"Synthetic nephrology question?");
            }
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,1,"long-cases");
            assertTrue(ExamAccess.approved(context));
            assertTrue(ExamPolicy.allowed(context,"short-cases"));
            try(ActivityScenario<LongCaseBookActivity> blocked=ActivityScenario.launch(LongCaseBookActivity.class)){
                awaitText(blocked,"Check section access");
                blocked.onActivity(a->{
                    assertNull(findText(a.body,"Respiratory System"));
                    assertNull(findText(a.body,"Import original Long Cases PDF"));
                    assertNull(findSearchField(a.body));
                });
            }
            for(String id:newSystems){
                try{offline.readStudy(ACCOUNT,TOKEN,id);fail("Revoked approval opened "+id);}
                catch(Exception expected){}
            }
            try {offline.readStudy(ACCOUNT,TOKEN,"cardiovascular");fail("Revocation must lock both collections");}
            catch(Exception expected) { }
            try {offline.readStudy(ACCOUNT,TOKEN);fail("Section block must prevent offline reads");}
            catch(SecurityException expected) { }
            assertTrue(downloaded.isFile());
            assertTrue(cardioDownloaded.isFile());
            ExamDeviceGrant.allow(context,client,ACCOUNT,TOKEN,2);
            assertEquals("respiratory",offline.readStudy(ACCOUNT,TOKEN).getString("system"));
            assertEquals("cardiovascular",offline.readStudy(ACCOUNT,TOKEN,"cardiovascular").getString("system"));
            ExamAccess.revoke(context);
            try {offline.readStudy(ACCOUNT,TOKEN);fail("Revoking exam access must lock the cache");}
            catch(Exception expected) { }
        }finally{
            client.clearSession();
            if(downloaded.exists())assertTrue(downloaded.delete());
            if(cardioDownloaded.exists())assertTrue(cardioDownloaded.delete());
            for(String id:newSystems){File cache=new File(directory,ACCOUNT+"-"+id+"-study.enc");if(cache.exists())assertTrue(cache.delete());}
            if(airplane==0)ShortCaseOfflineInstrumentedTest.shell("cmd connectivity airplane-mode disable");
        }
    }

    /** Print p. 59 starts on physical PDF page 75 in the reviewed edition. */
    private static void createSyntheticBook(OutputStream output) throws IOException {
        try (PDDocument pdf = new PDDocument()) {
            for (int n = 1; n <= 844; n++) pdf.addPage(new PDPage());
            writeLines(pdf, 3, "Long Cases synthetic fixture");
            writeLines(pdf, 75, "Bronchial Asthma", "Q. " + QUESTION, "A. " + ANSWER);
            writeLines(pdf, 76, SECOND_PAGE);
            writeLines(pdf, 177, "Synthetic cardiovascular first page");
            // A valid, uncompressed PDF comment stream meets the real importer's minimum file size.
            PDStream padding = new PDStream(pdf);
            byte[] comment = new byte[1024];
            Arrays.fill(comment, (byte) ' ');
            comment[0] = '%';
            comment[comment.length - 1] = '\n';
            try (OutputStream comments = padding.createOutputStream()) {
                for (int line = 0; line < 1024; line++) comments.write(comment);
            }
            pdf.getPage(843).setContents(padding);
            pdf.save(output);
        }
    }

    private static void writeLines(PDDocument pdf, int number, String... lines) throws IOException {
        try (PDPageContentStream text = new PDPageContentStream(pdf, pdf.getPage(number - 1))) {
            text.beginText();
            text.setFont(PDType1Font.HELVETICA, 14);
            text.newLineAtOffset(40, 720);
            for (String line : lines) {
                text.showText(line);
                text.newLineAtOffset(0, -30);
            }
            text.endText();
        }
    }

    private static void awaitText(ActivityScenario<LongCaseBookActivity> reader, String prefix) {
        AtomicBoolean ready = new AtomicBoolean();
        AtomicReference<String> notice = new AtomicReference<>("");
        long deadline = SystemClock.elapsedRealtime() + 30_000;
        do {
            reader.onActivity(activity -> {
                notice.set(activity.notice.getText().toString());
                ready.set(findText(activity.body, prefix) != null);
            });
            if (ready.get()) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        fail("Missing " + prefix + " in reader. Status: " + notice.get());
    }

    private static android.widget.EditText findSearchField(View view){
        if(view instanceof android.widget.EditText)return (android.widget.EditText)view;
        if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++){
                android.widget.EditText found=findSearchField(group.getChildAt(i));if(found!=null)return found;
            }
        }
        return null;
    }

    private static void click(ActivityScenario<LongCaseBookActivity> reader, String prefix) {
        reader.onActivity(activity -> tap(activity.body, prefix));
    }

    private static void tap(View root, String prefix) {
        View button = findText(root, prefix);
        assertNotNull("Missing action " + prefix, button);
        while(!button.isClickable()&&button.getParent() instanceof View)button=(View)button.getParent();
        assertTrue("Inactive action " + prefix, button.performClick());
    }

    private static TextView findText(View view, String prefix) {
        // The query input is also a TextView. Only match displayed labels/results, not typed text.
        if (view instanceof TextView && !(view instanceof android.widget.EditText)
                && ((TextView) view).getText().toString().startsWith(prefix)) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView child = findText(group.getChildAt(i), prefix);
                if (child != null) return child;
            }
        }
        return null;
    }

    private static boolean hasImage(View view) {
        if (view instanceof ImageView) return ((ImageView) view).getDrawable() != null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (hasImage(group.getChildAt(i))) return true;
            }
        }
        return false;
    }
}
