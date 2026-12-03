package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owner-only authorization editor. Every read and mutation is checked by the account service. */
public final class MlcOwnerActivity extends Activity {
    private static final int PICK_SIGNATURE = 711;
    private static final int MAX_SIGNATURE = 256 * 1024;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::lock;
    private AccountClient client;
    private LinearLayout body;
    private TextView status, signatureStatus;
    private JSONObject catalogue;
    private AlertDialog modal;
    private String pendingSignature, query = "";
    private boolean signatureChanged, pickingSignature, active, busy;
    private boolean overview;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        client = new AccountClient(this); load("");
    }
    @Override public void onResume() {
        super.onResume();
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        onUserInteraction();
    }
    @Override public void onUserInteraction() {
        super.onUserInteraction();
        main.removeCallbacks(timeout);
        if (active) main.postDelayed(timeout, 5 * 60 * 1000L);
    }
    @Override public void onStop() {
        if (!pickingSignature) lock();
        super.onStop();
    }
    @Override public void onDestroy() { main.removeCallbacksAndMessages(null); worker.shutdown(); super.onDestroy(); }
    @Override public void onBackPressed() { if (active && !overview) home(); else super.onBackPressed(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private boolean alive(int version) { return !isDestroyed() && !isFinishing() && generation == version; }
    private void screen(String title) {
        generation++;
        overview = false;
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(0xffeef3f9);
        body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL); body.setPadding(dp(20), dp(20), dp(20), dp(30));
        body.setSaveFromParentEnabled(false); scroll.addView(body); setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> { view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()); return insets; });
        scroll.requestApplyInsets();
        text("SLASHVIEW  /  OWNER CENTRE", 12); text(title, 26);
        status = text("", 15); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private TextView text(String value, int size) {
        TextView view = new TextView(this); view.setText(value); view.setTextSize(size); view.setTextColor(0xff19395e);
        view.setPadding(0, dp(6), 0, dp(8)); view.setSaveEnabled(false); body.addView(view); return view;
    }
    private Button button(String value, Runnable action) {
        Button b = new Button(this); b.setText(value); b.setAllCaps(false); b.setMinHeight(dp(48)); b.setOnClickListener(v -> action.run()); body.addView(b); return b;
    }
    private EditText field(String title, String value, int limit, boolean multiline) {
        text(title, 14); EditText edit = new EditText(this);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        edit.setSingleLine(!multiline); if (multiline) edit.setMinLines(3);
        edit.setSaveEnabled(false); edit.setSaveFromParentEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)}); edit.setText(value); body.addView(edit); return edit;
    }
    private String value(EditText edit) { return edit.getText().toString().trim(); }
    private JSONObject json(Object... pairs) {
        JSONObject result = new JSONObject();
        try { for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i + 1]); }
        catch (Exception error) { throw new IllegalArgumentException(error); }
        return result;
    }
    private void lock() {
        if (modal != null) { modal.dismiss(); modal = null; }
        active = false; busy = false; catalogue = null; pendingSignature = null; signatureChanged = false;
        main.removeCallbacks(timeout); screen("MLC owner controls locked");
        text("Connect to recheck your owner account before managing hospital authorizations.", 16);
        button("Unlock owner controls online", () -> load(query));
        button("Back to Owner Centre", this::finish);
    }
    private void load(String search) {
        if (busy) return;
        busy = true; active = false; catalogue = null; pendingSignature = null; query = search;
        screen("MLC hospital authorizations"); status.setText("Verifying owner access…"); int version = generation;
        worker.execute(() -> {
            try {
                String token = client.session();
                String path = "/v1/owner/mlc" + (search.isEmpty() ? "" : "?q=" + URLEncoder.encode(search, "UTF-8"));
                AccountClient.Result response = client.request(path, null, token);
                if (!token.equals(client.session())) throw new SecurityException("Account changed. Reopen owner controls.");
                runOnUiThread(() -> {
                    busy = false; if (!alive(version)) return;
                    if (!response.ok()) {
                        status.setText(response.body.optString("error", "Owner access is required."));
                        button("Retry", () -> load(search)); button("Back to Owner Centre", this::finish); return;
                    }
                    catalogue = response.body; active = true; onUserInteraction(); home();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { busy = false; if (alive(version)) { status.setText("Owner service unavailable. Connect to the internet and retry."); button("Retry", () -> load(search)); button("Back", this::finish); } });
            }
        });
    }
    private JSONObject assigned(String accountId) {
        JSONArray profiles = catalogue.optJSONArray("profiles");
        if (profiles != null) for (int i = 0; i < profiles.length(); i++) {
            JSONObject profile = profiles.optJSONObject(i);
            if (profile != null && accountId.equals(profile.optString("accountId"))) return profile;
        }
        return null;
    }
    private void home() {
        if (!active || catalogue == null) { lock(); return; }
        pendingSignature = null; signatureChanged = false;
        screen("MLC hospital authorizations");
        overview = true;
        text("Access starts OFF. Assign one verified hospital and proforma to a doctor, then enable access. Doctors cannot change the hospital, proforma, stamp or signature.", 16);
        text("Offline approvals last up to 7 days. A suspension or change is received at the doctor's next online check; an offline device keeps its previous approval until expiry.", 14);
        EditText search = field("Find a doctor by name or email", query, 100, false);
        button("Search members", () -> load(value(search)));
        button("Add an approved hospital", this::hospitalForm);
        button("Refresh", () -> load(query));
        JSONArray accounts = catalogue.optJSONArray("accounts");
        text("Doctor assignments", 21);
        if (accounts == null || accounts.length() == 0) text("No eligible verified members match. Approve the member's account first.", 16);
        else for (int i = 0; i < accounts.length(); i++) {
            JSONObject account = accounts.optJSONObject(i); if (account == null) continue;
            String accountId = account.optString("id"); JSONObject profile = assigned(accountId);
            String label = account.optString("name") + "\n" + account.optString("email") + "\n";
            label += profile == null ? "MLC disabled • no hospital assigned" : (profile.optBoolean("enabled") ? "Enabled • " : "Suspended • ") + profile.optJSONObject("hospital").optString("name");
            button(label, () -> edit(account, profile));
        }
        if (catalogue.optBoolean("hasMoreAccounts") || catalogue.optBoolean("hasMoreProfiles"))
            text("More results are available. Search by the doctor's exact name or email to narrow the list.", 14);
        button("Lock owner controls", this::lock);
        button("Back to Owner Centre", this::finish);
    }
    private void edit(JSONObject account, JSONObject existing) {
        if (!active) { lock(); return; }
        pendingSignature = null; signatureChanged = false;
        screen("Doctor's locked MLC profile");
        text(account.optString("name") + "\n" + account.optString("email"), 18);
        JSONArray hospitals = catalogue.optJSONArray("hospitals");
        if (hospitals != null && existing != null) {
            JSONObject assignedHospital = existing.optJSONObject("hospital"); boolean found = false;
            for (int i = 0; i < hospitals.length(); i++)
                if (hospitals.optJSONObject(i).optString("id").equals(assignedHospital.optString("id"))) found = true;
            if (!found) hospitals.put(assignedHospital);
        }
        if (hospitals == null || hospitals.length() == 0) { text("Add an approved hospital first.", 16); button("Add hospital", this::hospitalForm); return; }
        String[] names = new String[hospitals.length()];
        int selected = 0;
        for (int i = 0; i < hospitals.length(); i++) {
            JSONObject hospital = hospitals.optJSONObject(i);
            names[i] = hospital.optString("name") + " • " + hospital.optString("district");
            if (existing != null && hospital.optString("id").equals(existing.optJSONObject("hospital").optString("id"))) selected = i;
        }
        text("Approved hospital (owner selection)", 14);
        Spinner hospital = new Spinner(this); hospital.setSaveEnabled(false);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); hospital.setAdapter(adapter); hospital.setSelection(selected); body.addView(hospital);
        text("Locked proforma: Sindh provisional medicolegal certificate, version 1", 14);
        JSONObject doctor = existing == null ? new JSONObject() : existing.optJSONObject("doctor");
        EditText name = field("Doctor's name on certificate", doctor.optString("name", account.optString("name")), 160, false);
        EditText designation = field("Designation", doctor.optString("designation"), 160, false);
        EditText pmdc = field("PMDC registration number", doctor.optString("pmdc"), 80, false);
        EditText stamp = field("Approved stamp text (one line per stamp line)", doctor.optString("stampText"), 500, true);
        signatureStatus = text(existing != null && existing.optBoolean("signatureConfigured") ? "Approved signature configured. It will be retained if the doctor and hospital identity stay the same." : "Signature pending. Unsigned draft PDFs only until an approved signature is uploaded.", 15);
        button("Choose authorized signature PNG", () -> {
            pickingSignature = true;
            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/png"), PICK_SIGNATURE); }
            catch (Exception e) { pickingSignature = false; status.setText("No image picker is available on this device."); }
        });
        button("Remove signature / leave pending", () -> {
            pendingSignature = ""; signatureChanged = true; signatureStatus.setText("Signature will be removed when you save. Signed issuance will be disabled.");
        });
        text("Use only the authorized doctor's signature. PNG up to 256 KB and 2048 × 1024 pixels. A hospital or doctor identity change clears the previous signature unless you provide the matching replacement.", 14);
        int revision = existing == null ? 0 : existing.optInt("revision");
        Button save = button("Approve & lock this hospital profile", () -> {});
        save.setOnClickListener(v -> {
            if (value(name).isEmpty() || value(designation).isEmpty() || value(pmdc).isEmpty() || value(stamp).isEmpty()) { status.setText("Enter the doctor name, designation, PMDC number and approved stamp text."); return; }
            JSONObject chosen = hospitals.optJSONObject(hospital.getSelectedItemPosition());
            JSONObject payload = json("accountId", account.optString("id"), "hospitalId", chosen.optString("id"), "doctorName", value(name), "designation", value(designation), "pmdc", value(pmdc), "stampText", value(stamp), "expectedRevision", revision);
            if (signatureChanged) try { payload.put("signaturePng", pendingSignature == null ? "" : pendingSignature); } catch (Exception ignored) {}
            modal = new AlertDialog.Builder(this).setTitle("Approve this hospital assignment?")
                .setMessage(value(name) + "\n" + chosen.optString("name") + "\n\nThe doctor will issue only under this profile. Existing offline approvals expire within seven days. Review the stamp and signature before approving.")
                .setNegativeButton("Cancel", null).setPositiveButton("Approve & lock", (dialog, which) -> mutate(save, "/v1/owner/mlc/assign", payload)).show();
            ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
        });
        if (existing != null && existing.optBoolean("enabled")) {
            Button suspend = button("Suspend MLC access", () -> {});
            suspend.setOnClickListener(v -> {
                modal = new AlertDialog.Builder(this).setTitle("Suspend this doctor's MLC access?")
                .setMessage("Online access stops immediately. An offline device's existing authorization expires within seven days. Encrypted patient records remain on the doctor's device.")
                .setNegativeButton("Cancel", null).setPositiveButton("Suspend", (dialog, which) -> mutate(suspend, "/v1/owner/mlc/suspend", json("accountId", account.optString("id"), "expectedRevision", revision))).show();
                ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
            });
        }
        button("Back to doctor assignments", this::home);
    }
    private void hospitalForm() {
        if (!active) { lock(); return; }
        screen("Add an approved hospital");
        text("Only the owner can add hospital identities. Choose a proforma matching the hospital's approved form before assigning it to doctors. Existing hospital records are retained unchanged.", 16);
        EditText name = field("Official hospital name", "", 160, false);
        EditText district = field("District", "", 100, false);
        EditText heading = field("Office / department heading", "OFFICE OF THE CASUALTY MEDICAL OFFICER", 160, false);
        EditText phone = field("Official phone (optional)", "", 40, false);
        EditText prefix = field("Certificate reference prefix", "", 40, false);
        text("Available proforma: Sindh provisional medicolegal certificate (the supplied form). Other layouts require a reviewed template update.", 15);
        Button save = button("Add hospital to approved catalogue", () -> {});
        save.setOnClickListener(v -> {
            if (value(name).isEmpty() || value(district).isEmpty() || value(heading).isEmpty() || value(prefix).isEmpty()) { status.setText("Complete the hospital name, district, office heading and certificate prefix."); return; }
            JSONObject payload = json("name", value(name), "district", value(district), "heading", value(heading), "phone", value(phone), "referencePrefix", value(prefix), "templateId", "sindh-provisional-v1");
            modal = new AlertDialog.Builder(this).setTitle("Add this approved hospital?").setMessage(value(name) + "\n" + value(district) + "\nSindh provisional proforma")
                .setNegativeButton("Cancel", null).setPositiveButton("Add hospital", (dialog, which) -> mutate(save, "/v1/owner/mlc/hospital", payload)).show();
            ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
        });
        button("Back to assignments", this::home);
    }
    private void mutate(Button button, String path, JSONObject payload) {
        if (!active || busy) return;
        busy = true; button.setEnabled(false); status.setText("Saving owner authorization…"); int version = generation;
        worker.execute(() -> {
            try {
                AccountClient.Result response = client.request(path, payload, client.session());
                runOnUiThread(() -> {
                    busy = false; if (!alive(version)) return;
                    if (response.ok()) { pendingSignature = null; load(query); }
                    else { status.setText(response.body.optString("error", "The change was not saved.")); button.setEnabled(true);
                        if (response.status == 409) button("Refresh the latest profile", () -> load(query));
                        if (response.status == 401 || response.status == 403) lock();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { busy = false; if (alive(version)) { status.setText("The save could not be confirmed. Refresh the profile before retrying."); button("Refresh current authorization", () -> load(query)); } });
            }
        });
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_SIGNATURE) return;
        pickingSignature = false;
        if (!active || signatureStatus == null || result != RESULT_OK || data == null || data.getData() == null) return;
        int version = generation; signatureStatus.setText("Checking the selected PNG…");
        worker.execute(() -> {
            try {
                byte[] bytes;
                try (InputStream in = getContentResolver().openInputStream(data.getData()); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                    if (in == null) throw new IllegalArgumentException("Cannot open signature.");
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = in.read(buffer)) != -1) { if (out.size() + count > MAX_SIGNATURE) throw new IllegalArgumentException("PNG must be 256 KB or smaller."); out.write(buffer, 0, count); }
                    bytes = out.toByteArray();
                }
                try {
                    if (bytes.length < 24 || bytes[0] != (byte)137 || bytes[1] != 80 || bytes[2] != 78 || bytes[3] != 71)
                        throw new IllegalArgumentException("Select a PNG image.");
                    BitmapFactory.Options options = new BitmapFactory.Options(); options.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                    if (options.outWidth < 1 || options.outHeight < 1 || options.outWidth > 2048 || options.outHeight > 1024)
                        throw new IllegalArgumentException("Signature must fit within 2048 × 1024 pixels.");
                    Bitmap preview = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                    if (preview == null) throw new IllegalArgumentException("The signature PNG could not be decoded.");
                    String encoded = "data:image/png;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP);
                    runOnUiThread(() -> {
                        if (!alive(version) || !active) { preview.recycle(); return; }
                        ImageView image = new ImageView(this); image.setImageBitmap(preview); image.setAdjustViewBounds(true); image.setPadding(dp(12), dp(12), dp(12), dp(12));
                        AlertDialog review = new AlertDialog.Builder(this).setTitle("Use this authorized signature?").setView(image)
                            .setNegativeButton("Cancel", null).setPositiveButton("Use signature", (dialog, which) -> {
                                if (!alive(version) || !active) return;
                                pendingSignature = encoded; signatureChanged = true; signatureStatus.setText("New signature selected. Save the hospital profile to approve it.");
                            }).create();
                        modal = review;
                        review.setOnDismissListener(dialog -> { image.setImageDrawable(null); preview.recycle(); }); review.show();
                        ScreenshotPolicy.protectPrivateWindow(this, review.getWindow());
                    });
                } finally { Arrays.fill(bytes, (byte)0); }
            } catch (Exception e) {
                String error = e instanceof IllegalArgumentException ? e.getMessage() : "Could not read the signature image.";
                runOnUiThread(() -> { if (alive(version)) signatureStatus.setText(error); });
            }
        });
    }
}
