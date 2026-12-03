package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Looper;
import android.util.Base64;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Actual owner UI, picker result, stream reading and native image decoding; synthetic transport. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class,
    instrumentedPackages = {"com.slashpromo.app"}, shadows = MlcSignatureImportTest.OwnerTransport.class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class MlcSignatureImportTest {
    private ActivityController<MlcOwnerActivity> controller;
    private MlcOwnerActivity activity;
    private CountDownLatch releaseRead;

    @Before public void startOwnerEditor() throws Exception {
        OwnerTransport.profile = profile();
        OwnerTransport.assigned = null;
        OwnerTransport.loads = 0;
        controller = Robolectric.buildActivity(MlcOwnerActivity.class);
        activity = controller.create().start().resume().get();
        await(() -> doctorButton() != null);
        doctorButton().performClick();
        assertNotNull(chooseButton());
    }

    @After public void finishOwnerEditor() throws Exception {
        if (releaseRead != null) releaseRead.countDown();
        if (controller != null) {
            ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
            controller.pause().stop().destroy();
            worker.shutdown();
            assertTrue(worker.awaitTermination(10, TimeUnit.SECONDS));
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }

    @Test public void photographedJpegSignatureBecomesApprovedPngAndSurvivesReload() throws Exception {
        byte[] photo = image(1600, 900, Bitmap.CompressFormat.JPEG, false);
        importAndApprove(photo);
    }

    @Test public void oversizedPngIsReducedBeforeItReachesTheAssignmentApi() throws Exception {
        byte[] photo = image(2400, 1200, Bitmap.CompressFormat.PNG, true);
        assertTrue("Fixture must exercise the original upload byte limit", photo.length > 262_144);
        assertTrue("Fixture must remain within the proposed bounded input size", photo.length < 12 * 1024 * 1024);
        importAndApprove(photo);
    }

    @Test public void existingSmallPngStillImportsAndApproves() throws Exception {
        importAndApprove(image(640, 240, Bitmap.CompressFormat.PNG, false));
    }

    @Test public void transparentWebpRetainsItsAlphaAndAspectRatio() throws Exception {
        byte[] source = cornerImage(Bitmap.CompressFormat.WEBP_LOSSLESS, true);
        MlcSignatureImage.Result normalized = MlcSignatureImage.read(new ByteArrayInputStream(source));
        try {
            assertValidNormalizedPng(normalized.dataUrl);
            assertEquals(800, normalized.bitmap.getWidth());
            assertEquals(400, normalized.bitmap.getHeight());
            assertEquals(0, Color.alpha(normalized.bitmap.getPixel(400, 100)));
            assertTrue(Color.red(normalized.bitmap.getPixel(50, 50)) > 200);
            assertTrue(Color.blue(normalized.bitmap.getPixel(750, 350)) > 200);
        } finally { normalized.bitmap.recycle(); }
    }

    @Test public void photographedJpegUsesItsExifRotationWithoutCroppingCorners() throws Exception {
        byte[] source = cornerImage(Bitmap.CompressFormat.JPEG, false);
        ByteArrayOutputStream metadata = new ByteArrayOutputStream();
        metadata.write(new byte[]{'E', 'x', 'i', 'f', 0, 0});
        java.nio.ByteBuffer tiff = java.nio.ByteBuffer.allocate(26).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        tiff.putShort((short)0x4949).putShort((short)42).putInt(8).putShort((short)1)
            .putShort((short)0x0112).putShort((short)3).putInt(1).putShort((short)6).putShort((short)0).putInt(0);
        metadata.write(tiff.array());
        ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
        jpeg.write(source, 0, 2); jpeg.write(0xff); jpeg.write(0xe1);
        jpeg.write((metadata.size() + 2) >> 8); jpeg.write((metadata.size() + 2) & 255);
        jpeg.write(metadata.toByteArray()); jpeg.write(source, 2, source.length - 2);
        MlcSignatureImage.Result normalized = MlcSignatureImage.read(new ByteArrayInputStream(jpeg.toByteArray()));
        try {
            assertValidNormalizedPng(normalized.dataUrl);
            assertEquals(400, normalized.bitmap.getWidth());
            assertEquals(800, normalized.bitmap.getHeight());
            int red = normalized.bitmap.getPixel(350, 50), blue = normalized.bitmap.getPixel(50, 750);
            assertTrue(Color.red(red) > 200 && Color.blue(red) < 80);
            assertTrue(Color.blue(blue) > 200 && Color.red(blue) < 80);
        } finally { normalized.bitmap.recycle(); }
    }

    @Test public void unreadableImageLeavesApprovalUntouchedAndAllowsAnotherSelection() throws Exception {
        Uri uri = Uri.parse("content://synthetic-signature-provider/not-an-image");
        Shadows.shadowOf(activity.getContentResolver()).registerInputStreamSupplier(uri,
            () -> new ByteArrayInputStream("SYNTHETIC INVALID IMAGE".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        chooseButton().performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, new Intent().setData(uri));
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(15, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(importDialog());
        assertNull(OwnerTransport.assigned);
        assertFalse(ReflectionHelpers.<Boolean>getField(activity, "signatureChanged"));
        assertTrue(chooseButton().isEnabled());
        importAndApprove(image(640, 240, Bitmap.CompressFormat.PNG, false));
    }

    @Test public void cancelledPickerDoesNotStageOrSubmitASignature() throws Exception {
        chooseButton().performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        controller.pause().stop().start();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, Activity.RESULT_CANCELED, null);
        controller.resume();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(ReflectionHelpers.<Boolean>getField(activity, "signatureChanged"));
        assertNull(OwnerTransport.assigned);
        assertNotNull(chooseButton());
    }

    @Test public void approvalCannotRaceAnImageStillBeingRead() throws Exception {
        byte[] bytes = image(640, 240, Bitmap.CompressFormat.PNG, false);
        CountDownLatch reading = new CountDownLatch(1);
        releaseRead = new CountDownLatch(1);
        Uri uri = Uri.parse("content://synthetic-signature-provider/delayed-image");
        Shadows.shadowOf(activity.getContentResolver()).registerInputStreamSupplier(uri, () -> new ByteArrayInputStream(bytes) {
            private boolean first = true;
            @Override public synchronized int read(byte[] buffer, int offset, int count) {
                if (first) {
                    first = false; reading.countDown();
                    try { if (!releaseRead.await(10, TimeUnit.SECONDS)) throw new AssertionError("Image read was not released"); }
                    catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new AssertionError(error); }
                }
                return super.read(buffer, offset, count);
            }
        });
        chooseButton().performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, new Intent().setData(uri));
        assertTrue(reading.await(5, TimeUnit.SECONDS));
        assertNotNull(saveButton());
        assertFalse("Saving must wait until the chosen image is processed and reviewed", saveButton().isEnabled());
        assertNull(OwnerTransport.assigned);
        releaseRead.countDown();
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(15, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(importDialog());
    }

    private void importAndApprove(byte[] bytes) throws Exception {
        Uri uri = Uri.parse("content://synthetic-signature-provider/signature-image");
        Shadows.shadowOf(activity.getContentResolver()).registerInputStreamSupplier(uri,
            () -> new ByteArrayInputStream(bytes));
        chooseButton().performClick();
        var request = Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.getAction());
        assertTrue(request.intent.hasCategory(Intent.CATEGORY_OPENABLE));
        controller.pause().stop().start();
        Shadows.shadowOf(activity).callOnActivityResult(request.requestCode, Activity.RESULT_OK, new Intent().setData(uri));
        controller.resume();
        ExecutorService worker = ReflectionHelpers.getField(activity, "worker");
        worker.submit(() -> {}).get(15, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog preview = importDialog();
        assertNotNull("Signature selection did not reach review: " + signatureStatus(), preview);
        assertNull("Choosing an image alone must not publish authorization", OwnerTransport.assigned);
        preview.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(ReflectionHelpers.<Boolean>getField(activity, "signatureChanged"));
        boolean previewRemains = false;
        for (View view : views()) if (view instanceof ImageView && view.getVisibility() == View.VISIBLE
                && ((ImageView)view).getDrawable() != null) previewRemains = true;
        assertTrue("The chosen signature preview must remain visible until the owner saves", previewRemains);
        assertNull(OwnerTransport.assigned);
        String selected = ReflectionHelpers.getField(activity, "pendingSignature");
        assertValidNormalizedPng(selected);
        Button save = saveButton();
        assertNotNull("The selected signature needs a visible explicit save action", save);
        save.performClick();
        AlertDialog approval = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(approval);
        approval.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> OwnerTransport.assigned != null && OwnerTransport.loads >= 2 && doctorButton() != null);
        assertEquals(selected, OwnerTransport.assigned.getString("signaturePng"));
        assertEquals("11111111111111111111111111111111", OwnerTransport.assigned.getString("accountId"));
        assertEquals("synthetic-hospital", OwnerTransport.assigned.getString("hospitalId"));
        doctorButton().performClick();
        assertTrue("Saved signature should be confirmed after a fresh catalogue response: " + signatureStatus(),
            signatureStatus().toLowerCase(java.util.Locale.ROOT).contains("configured")
                || signatureStatus().toLowerCase(java.util.Locale.ROOT).contains("saved"));
    }

    private static void assertValidNormalizedPng(String encoded) {
        assertNotNull(encoded);
        assertTrue(encoded.startsWith("data:image/png;base64,"));
        byte[] bytes = Base64.decode(encoded.substring("data:image/png;base64,".length()), Base64.NO_WRAP);
        assertTrue(bytes.length <= 262_144);
        BitmapFactory.Options info = new BitmapFactory.Options();
        info.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, info);
        assertTrue(info.outWidth > 0 && info.outWidth <= 2048);
        assertTrue(info.outHeight > 0 && info.outHeight <= 1024);
        Bitmap decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        assertNotNull(decoded);
        decoded.recycle();
    }

    private static byte[] image(int width, int height, Bitmap.CompressFormat format, boolean noisy) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        if (noisy) {
            int[] pixels = new int[width * height];
            Random random = new Random(1234);
            for (int i = 0; i < pixels.length; i++) pixels[i] = 0xff000000 | random.nextInt(0x1000000);
            bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
        }
        Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        ink.setColor(Color.BLACK); ink.setTextSize(Math.max(36, width / 16f));
        canvas.drawText("SYNTHETIC TEST SIGNATURE", 20, height / 2f, ink);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(format, 90, output));
        bitmap.recycle();
        return output.toByteArray();
    }

    private static byte[] cornerImage(Bitmap.CompressFormat format, boolean transparent) {
        Bitmap bitmap = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap); canvas.drawColor(transparent ? Color.TRANSPARENT : Color.WHITE);
        Paint ink = new Paint(); ink.setColor(Color.RED); canvas.drawRect(0, 0, 120, 120, ink);
        ink.setColor(Color.BLUE); canvas.drawRect(680, 280, 800, 400, ink);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        assertTrue(bitmap.compress(format, 100, output)); bitmap.recycle();
        return output.toByteArray();
    }

    private AlertDialog importDialog() {
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        return dialog != null && dialog.isShowing()
            && dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null
            && dialog.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString().toLowerCase(java.util.Locale.ROOT).contains("signature") ? dialog : null;
    }
    private String signatureStatus() {
        TextView status = ReflectionHelpers.getField(activity, "signatureStatus");
        return status == null ? "" : status.getText().toString();
    }
    private Button doctorButton() {
        for (View view : views()) if (view instanceof Button
                && ((Button) view).getText().toString().startsWith("Synthetic Test Doctor\n")) return (Button) view;
        return null;
    }
    private Button chooseButton() {
        for (View view : views()) if (view instanceof Button
                && ((Button) view).getText().toString().startsWith("Choose authorized signature")) return (Button) view;
        return null;
    }
    private Button saveButton() {
        for (View view : views()) if (view instanceof Button) {
            String text = ((Button) view).getText().toString();
            if (text.startsWith("Approve & lock") || text.startsWith("Save profile") || text.startsWith("Save & approve")) return (Button) view;
        }
        return null;
    }
    private List<View> views() {
        List<View> result = new ArrayList<>();
        collect(activity.findViewById(android.R.id.content), result);
        return result;
    }
    private static void collect(View view, List<View> out) {
        if (view == null) return;
        out.add(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
        }
    }
    private void await(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(5);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue("Timed out waiting for owner UI; signature status: " + signatureStatus(), condition.getAsBoolean());
    }

    private static JSONObject profile() throws Exception {
        JSONObject hospital = new JSONObject().put("id", "synthetic-hospital").put("name", "Synthetic Hospital")
            .put("district", "TEST ONLY").put("templateId", "sindh-provisional-v1").put("templateVersion", 1);
        JSONObject doctor = new JSONObject().put("name", "Synthetic Test Doctor").put("designation", "Test officer")
            .put("pmdc", "TEST-ONLY").put("stampText", "TEST ONLY");
        return new JSONObject().put("accountId", "11111111111111111111111111111111").put("revision", 1)
            .put("enabled", true).put("signatureConfigured", false).put("hospital", hospital).put("doctor", doctor);
    }
    @Implements(value = AccountClient.class, isInAndroidSdk = false)
    public static class OwnerTransport {
        static volatile JSONObject profile, assigned;
        static volatile int loads;
        @Implementation protected String session() { return "b".repeat(64); }
        @Implementation protected AccountClient.Result request(String path, JSONObject payload, String token) throws Exception {
            if (path.equals("/v1/owner/mlc")) {
                loads++;
                JSONObject account = new JSONObject().put("id", profile.getString("accountId"))
                    .put("name", "Synthetic Test Doctor").put("email", "synthetic@example.invalid");
                return new AccountClient.Result(200, new JSONObject().put("accounts", new JSONArray().put(account))
                    .put("hospitals", new JSONArray().put(profile.getJSONObject("hospital")))
                    .put("profiles", new JSONArray().put(new JSONObject(profile.toString()))));
            }
            assertEquals("No real network calls are allowed", "/v1/owner/mlc/assign", path);
            assigned = new JSONObject(payload.toString());
            profile = new JSONObject(profile.toString()).put("revision", 2).put("signatureConfigured", true);
            return new AccountClient.Result(200, new JSONObject().put("ok", true)
                .put("revision", profile.getInt("revision")).put("signatureConfigured", true));
        }
    }
}
