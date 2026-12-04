package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owner-only authorization editor. Every read and mutation is checked by the account service. */
public final class MlcOwnerActivity extends Activity {
    private static final int PICK_SIGNATURE = 711;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = this::lock;
    private AccountClient client;
    private LinearLayout body, content;
    private TextView status, signatureStatus;
    private JSONObject catalogue;
    private AlertDialog modal;
    private String pendingSignature, query = "";
    private String ownerSession = "", editingAccountId, savedSignatureStatus, lastSaveMessage;
    private String pickerSession, pickerAccount;
    private int pickerGeneration = -1;
    private long importOperation;
    private boolean signatureChanged, pickingSignature, importingSignature, active, busy, saveUnconfirmed;
    private boolean overview;
    private int generation;
    private Bitmap selectedSignature;
    private ImageView signaturePreview;
    private Button profileSave, signatureChoose, signatureRemove, profileSuspend;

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
    @Override public void onDestroy() { main.removeCallbacksAndMessages(null); clearSignatureEditor(); worker.shutdown(); super.onDestroy(); }
    @Override public void onBackPressed() { if (active && !overview) home(); else super.onBackPressed(); }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private boolean alive(int version) { return !isDestroyed() && !isFinishing() && generation == version; }
    private void screen(String title) {
        generation++;
        clearSignatureEditor();
        overview = false;
        LinearLayout shell = OwnerUi.column(this); shell.setBackgroundColor(OwnerUi.BACKGROUND);
        LinearLayout toolbar = OwnerUi.row(this); toolbar.setPadding(dp(12), dp(8), dp(18), dp(8));
        toolbar.addView(OwnerUi.iconButton(this, "back", "Back", this::onBackPressed), new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView context = OwnerUi.text(this, "Owner Centre", 16, OwnerUi.INK, true);
        LinearLayout.LayoutParams contextLayout = new LinearLayout.LayoutParams(0, -2, 1); contextLayout.setMarginStart(dp(10));
        toolbar.addView(context, contextLayout);
        toolbar.addView(OwnerUi.badge(this, "Private", OwnerUi.TEAL, OwnerUi.MINT)); shell.addView(toolbar);
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.setClipToPadding(false);
        content = OwnerUi.column(this); content.setPadding(dp(20), dp(8), dp(20), dp(30));
        content.setFocusableInTouchMode(true); content.requestFocus();
        content.setSaveFromParentEnabled(false); body = content; scroll.addView(content);
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1)); setContentView(shell);
        shell.setOnApplyWindowInsetsListener((view, insets) -> { view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom()); return insets; });
        shell.requestApplyInsets();
        text("MEDICOLEGAL CERTIFICATES", 11); text(title, 27);
        status = text("", 14); status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setPadding(dp(12), dp(10), dp(12), dp(10));
        status.setBackground(OwnerUi.background(this, OwnerUi.PALE_BLUE, 12, 0));
        content.removeView(status);
        LinearLayout.LayoutParams statusLayout = new LinearLayout.LayoutParams(-1, -2);
        statusLayout.setMargins(dp(20), 0, dp(20), dp(10)); shell.addView(status, 1, statusLayout);
        final TextView screenStatus = status;
        status.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { screenStatus.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE); }
            public void afterTextChanged(android.text.Editable value) { }
        });
        status.setVisibility(View.GONE); OwnerUi.gap(content, 12);
    }
    private TextView text(String value, int size) {
        TextView view = OwnerUi.text(body, value, size, size >= 18 ? OwnerUi.INK : OwnerUi.MUTED, size >= 18 || size <= 12);
        view.setPadding(0, dp(5), 0, dp(8)); return view;
    }
    private void section(String title, String description) {
        body = OwnerUi.card(content);
        text(title, 18);
        if (!description.isEmpty()) text(description, 14);
    }
    private Button button(String value, Runnable action) {
        return OwnerUi.button(body, value, false, action);
    }
    private Button primaryButton(String value, Runnable action) {
        return OwnerUi.button(body, value, true, action);
    }
    private EditText field(String title, String value, int limit, boolean multiline) {
        TextView label = text(title, 14); EditText edit = new EditText(this);
        edit.setId(View.generateViewId()); label.setLabelFor(edit.getId());
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        edit.setSingleLine(!multiline); if (multiline) edit.setMinLines(3);
        edit.setSaveEnabled(false); edit.setSaveFromParentEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)}); edit.setText(value); OwnerUi.styleField(edit); body.addView(edit); return edit;
    }
    private String value(EditText edit) { return edit.getText().toString().trim(); }
    private JSONObject json(Object... pairs) {
        JSONObject result = new JSONObject();
        try { for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i + 1]); }
        catch (Exception error) { throw new IllegalArgumentException(error); }
        return result;
    }
    private void clearSignatureEditor() {
        importOperation++;
        importingSignature = false; pickingSignature = false; saveUnconfirmed = false;
        pickerGeneration = -1; pickerSession = null; pickerAccount = null;
        if (modal != null) { AlertDialog previous = modal; modal = null; previous.dismiss(); }
        if (signaturePreview != null) signaturePreview.setImageDrawable(null);
        if (selectedSignature != null) { selectedSignature.recycle(); selectedSignature = null; }
        pendingSignature = null; signatureChanged = false; signatureStatus = null;
        signaturePreview = null; editingAccountId = null; savedSignatureStatus = null;
        profileSave = null; signatureChoose = null; signatureRemove = null; profileSuspend = null;
    }
    private boolean ownerReady() {
        if (!active || ownerSession.isEmpty() || !ownerSession.equals(client.session())) {
            lock(); status.setText("Your sign-in changed. Unlock owner controls online before saving."); return false;
        }
        return true;
    }
    private boolean signatureOrigin(int version, String accountId, String session) {
        return alive(version) && active && accountId != null && accountId.equals(editingAccountId)
            && session != null && session.equals(ownerSession) && session.equals(client.session());
    }
    private void updateSignatureControls() {
        boolean enabled = active && !busy && !importingSignature && !saveUnconfirmed;
        if (profileSave != null) { profileSave.setEnabled(enabled); profileSave.setText(busy ? "Saving profile…" : "Save profile & signature"); }
        if (signatureChoose != null) signatureChoose.setEnabled(enabled);
        if (signatureRemove != null) signatureRemove.setEnabled(enabled);
        if (profileSuspend != null) profileSuspend.setEnabled(enabled);
    }
    private void showSignatureStatus() {
        if (signatureStatus == null) return;
        signatureStatus.setText(signatureChanged
            ? pendingSignature == null || pendingSignature.isEmpty()
                ? "Signature removal selected — not saved. Tap Save profile & signature to apply it."
                : "New signature selected — not saved. Review the preview, then tap Save profile & signature."
            : savedSignatureStatus);
    }
    private void lock() {
        active = false; busy = false; catalogue = null; ownerSession = ""; lastSaveMessage = null;
        main.removeCallbacks(timeout); screen("MLC owner controls locked");
        section("Unlock this workspace", "");
        text("Connect to recheck your owner account before managing hospital authorizations.", 16);
        primaryButton("Unlock owner controls online", () -> load(query));
        button("Back to Owner Centre", this::finish);
    }
    private void load(String search) {
        if (busy) return;
        busy = true; active = false; catalogue = null; pendingSignature = null; query = search;
        screen("MLC hospital authorizations"); status.setText((lastSaveMessage == null ? "" : lastSaveMessage + "\n") + "Verifying owner access…"); int version = generation;
        worker.execute(() -> {
            try {
                String token = client.session();
                String path = "/v1/owner/mlc" + (search.isEmpty() ? "" : "?q=" + URLEncoder.encode(search, "UTF-8"));
                AccountClient.Result response = client.request(path, null, token);
                if (!token.equals(client.session())) throw new SecurityException("Account changed. Reopen owner controls.");
                runOnUiThread(() -> {
                    if (!alive(version)) return;
                    busy = false;
                    if (!token.equals(client.session())) { lock(); return; }
                    if (!response.ok()) {
                        status.setText((lastSaveMessage == null ? "" : lastSaveMessage + "\n")
                            + response.body.optString("error", "Owner access is required."));
                        button("Retry", () -> load(search)); button("Back to Owner Centre", this::finish); return;
                    }
                    catalogue = response.body; ownerSession = token; active = true; onUserInteraction(); home();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (alive(version)) { busy = false; status.setText((lastSaveMessage == null ? "" : lastSaveMessage + "\n") + "Owner service unavailable. Connect to the internet and retry."); button("Retry", () -> load(search)); button("Back", this::finish); } });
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
        if (lastSaveMessage != null) status.setText(lastSaveMessage);
        section("Hospital, stamp & signature", "Assign each doctor one approved hospital and certificate profile. MLC access stays off until you approve it.");
        button("How MLC authorization works", this::authorizationHelp);
        section("Find a doctor", "Search verified members to review or update their MLC access.");
        EditText search = field("Find a doctor by name or email", query, 100, false);
        primaryButton("Search members", () -> load(value(search)));
        button("Add an approved hospital", this::hospitalForm);
        button("Refresh", () -> load(query));
        JSONArray accounts = catalogue.optJSONArray("accounts");
        body = content;
        text("Doctor assignments", 21);
        if (accounts == null || accounts.length() == 0) text("No eligible verified members match. Approve the member's account first.", 16);
        else for (int i = 0; i < accounts.length(); i++) {
            JSONObject account = accounts.optJSONObject(i); if (account == null) continue;
            String accountId = account.optString("id"); JSONObject profile = assigned(accountId);
            String label = account.optString("name") + "\n" + account.optString("email") + "\n";
            label += profile == null ? "MLC disabled • no hospital assigned" : (profile.optBoolean("enabled") ? "Enabled • " : "Suspended • ") + profile.optJSONObject("hospital").optString("name");
            if (profile != null) label += profile.optBoolean("signatureConfigured") ? "\nSignature saved" : "\nSignature pending";
            assignmentCard(label, profile != null && profile.optBoolean("enabled"), () -> edit(account, profile));
        }
        if (catalogue.optBoolean("hasMoreAccounts") || catalogue.optBoolean("hasMoreProfiles"))
            text("More results are available. Search by the doctor's exact name or email to narrow the list.", 14);
        OwnerUi.gap(content, 18);
        section("My certificates & access", "After saving a profile, refresh its owner authorization in MLC Centre before issuing a signed certificate.");
        button("Open my MLC Centre & refresh approval", () -> startActivity(new Intent(this, MlcActivity.class)));
        button("Lock owner controls", this::lock);
        button("Back to Owner Centre", this::finish);
    }
    private void assignmentCard(String label, boolean enabled, Runnable open) {
        Button card = button(label, open);
        card.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        card.setPadding(dp(18), dp(17), dp(18), dp(17));
        card.setLineSpacing(dp(5), 1); card.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        SpannableString styled = new SpannableString(label);
        int nameEnd = label.indexOf('\n'), emailEnd = nameEnd < 0 ? -1 : label.indexOf('\n', nameEnd + 1);
        if (nameEnd > 0) {
            styled.setSpan(new StyleSpan(Typeface.BOLD), 0, nameEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new RelativeSizeSpan(17f / 14f), 0, nameEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (emailEnd > nameEnd) {
            styled.setSpan(new RelativeSizeSpan(13f / 14f), nameEnd + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(OwnerUi.MUTED), nameEnd + 1, emailEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(enabled ? OwnerUi.TEAL : OwnerUi.AMBER), emailEnd + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        card.setText(styled);
        OwnerUi.clickable(card, OwnerUi.WHITE, 18, OwnerUi.BORDER, open);
    }
    private void authorizationHelp() {
        modal = new AlertDialog.Builder(this).setTitle("MLC authorization guide")
            .setMessage("1. Add an approved hospital, then select a verified doctor.\n\n"
                + "2. Review the doctor's hospital, proforma, stamp and authorized signature, then save and approve the profile. PMDC stays in the doctor's profile and is not printed in the stamp. Doctors can turn the approved stamp on or off for each certificate.\n\n"
                + "3. Ask the doctor to connect and tap Refresh owner authorization online in MLC Centre before issuing a signed PDF.\n\n"
                + "Offline approvals last up to 7 days. A suspension or change reaches the doctor at the next online check; an offline device keeps its previous approval until expiry.")
            .setPositiveButton("Got it", null).show();
        ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
    }
    private void edit(JSONObject account, JSONObject existing) {
        if (!ownerReady() || busy) return;
        pendingSignature = null; signatureChanged = false;
        screen("Doctor's locked MLC profile");
        editingAccountId = account.optString("id");
        lastSaveMessage = null;
        final int editorGeneration = generation;
        section("Selected doctor", "");
        text(account.optString("name"), 20); text(account.optString("email"), 14);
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
        section("1. Hospital & proforma", "This hospital and certificate layout will be locked to the doctor's profile.");
        text("Approved hospital (owner selection)", 14);
        Spinner hospital = new Spinner(this); hospital.setSaveEnabled(false);
        hospital.setContentDescription("Approved hospital"); hospital.setMinimumHeight(dp(54));
        hospital.setPadding(dp(8), dp(6), dp(8), dp(6));
        hospital.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item); hospital.setAdapter(adapter); hospital.setSelection(selected);
        LinearLayout hospitalChoice = OwnerUi.row(this);
        hospitalChoice.setBackground(OwnerUi.background(this, OwnerUi.BACKGROUND, 12, OwnerUi.BORDER));
        hospitalChoice.addView(hospital, new LinearLayout.LayoutParams(0, -2, 1));
        View dropdown = OwnerUi.icon(this, "chevron", OwnerUi.MUTED, OwnerUi.BACKGROUND); dropdown.setRotation(90);
        dropdown.setOnClickListener(view -> hospital.performClick()); hospitalChoice.addView(dropdown, new LinearLayout.LayoutParams(dp(40), dp(48))); body.addView(hospitalChoice);
        text("Locked proforma: Sindh provisional medicolegal certificate, version 1", 14);
        section("2. Doctor profile", "PMDC is kept in this profile and is excluded from the printed stamp.");
        JSONObject doctor = existing == null ? new JSONObject() : existing.optJSONObject("doctor");
        EditText name = field("Doctor's name on certificate", doctor.optString("name", account.optString("name")), 160, false);
        EditText designation = field("Designation", doctor.optString("designation"), 160, false);
        EditText pmdc = field("PMDC registration number (profile only)", doctor.optString("pmdc"), 80, false);
        section("3. Approved stamp", "Enter the name, designation and hospital details to print. The doctor can turn this stamp on or off for each certificate. Keep the PMDC number in the profile field above.");
        EditText stamp = field("Approved stamp text (one line per stamp line)", doctor.optString("stampText"), 500, true);
        section("4. Authorized signature", "Select the doctor's signature and review the full image before saving.");
        savedSignatureStatus = existing != null && existing.optBoolean("signatureConfigured")
            ? "Signature saved on the server. It is retained if the doctor and hospital identity stay the same."
            : "Signature pending. Unsigned draft PDFs only until an approved signature is saved.";
        signatureStatus = text(savedSignatureStatus, 15);
        signaturePreview = new ImageView(this); signaturePreview.setAdjustViewBounds(true);
        signaturePreview.setMaxHeight(dp(180)); signaturePreview.setPadding(dp(10), dp(10), dp(10), dp(10));
        signaturePreview.setBackground(OwnerUi.background(this, OwnerUi.BACKGROUND, 12, OwnerUi.BORDER)); signaturePreview.setVisibility(View.GONE);
        signaturePreview.setContentDescription("Selected signature preview, not saved yet"); body.addView(signaturePreview);
        signatureChoose = button("Choose authorized signature image", () -> {
            if (!ownerReady() || busy || importingSignature || !alive(editorGeneration)) return;
            pickingSignature = true; importingSignature = true;
            pickerGeneration = generation; pickerAccount = editingAccountId; pickerSession = ownerSession;
            signatureStatus.setText("Choose a PNG, JPG or WebP signature image. Your current saved signature is unchanged.");
            updateSignatureControls();
            try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/png", "image/jpeg", "image/webp"}), PICK_SIGNATURE); }
            catch (Exception e) {
                pickingSignature = false; importingSignature = false; pickerGeneration = -1;
                signatureStatus.setText("No image picker is available on this device."); updateSignatureControls();
            }
        });
        signatureRemove = button("Remove signature / leave pending", () -> {
            if (!ownerReady() || busy || importingSignature || !alive(editorGeneration)) return;
            if (selectedSignature != null) { signaturePreview.setImageDrawable(null); selectedSignature.recycle(); selectedSignature = null; }
            signaturePreview.setVisibility(View.GONE);
            pendingSignature = ""; signatureChanged = true; showSignatureStatus();
        });
        signatureRemove.setTextColor(OwnerUi.RED);
        text("Choose only the authorized doctor's signature. PNG, JPG and WebP up to 12 MB are resized and converted on this device. Review the full image before saving. A hospital or doctor identity change clears the previous signature unless you select its replacement.", 14);
        section("Review & approve", "Your changes take effect after you confirm the profile. Then refresh the doctor's MLC authorization online.");
        int revision = existing == null ? 0 : existing.optInt("revision");
        Button save = primaryButton("Save profile & signature", () -> {}); profileSave = save;
        save.setOnClickListener(v -> {
            if (!ownerReady() || busy || importingSignature || !alive(editorGeneration)) return;
            if (value(name).isEmpty() || value(designation).isEmpty() || value(pmdc).isEmpty() || value(stamp).isEmpty()) { status.setText("Enter the doctor name, designation, PMDC number and approved stamp text."); return; }
            JSONObject chosen = hospitals.optJSONObject(hospital.getSelectedItemPosition());
            JSONObject payload = json("accountId", account.optString("id"), "hospitalId", chosen.optString("id"), "doctorName", value(name), "designation", value(designation), "pmdc", value(pmdc), "stampText", value(stamp), "expectedRevision", revision);
            if (signatureChanged) try { payload.put("signaturePng", pendingSignature == null ? "" : pendingSignature); } catch (Exception ignored) {}
            String signatureSummary = signatureChanged
                ? pendingSignature == null || pendingSignature.isEmpty() ? "The signature will be removed. Only unsigned drafts will be available."
                    : "The selected signature will be uploaded and approved with this profile."
                : "The saved signature is retained only if the doctor and hospital identity stay the same.";
            modal = new AlertDialog.Builder(this).setTitle("Save and approve this profile?")
                .setMessage(value(name) + "\n" + chosen.optString("name") + "\n\n" + signatureSummary
                    + "\n\nThe doctor will issue only under this profile. After saving, refresh owner authorization in MLC Centre to receive the update.")
                .setNegativeButton("Cancel", null).setPositiveButton("Save & approve", (dialog, which) -> {
                    if (alive(editorGeneration)) mutate(save, "/v1/owner/mlc/assign", payload);
                }).show();
            ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
        });
        if (existing != null && existing.optBoolean("enabled")) {
            section("Suspend access", "Use this if the doctor should stop issuing new certificates under this authorization.");
            Button suspend = button("Suspend MLC access", () -> {}); profileSuspend = suspend;
            suspend.setTextColor(OwnerUi.RED);
            suspend.setOnClickListener(v -> {
                if (!ownerReady() || busy || importingSignature || !alive(editorGeneration)) return;
                modal = new AlertDialog.Builder(this).setTitle("Suspend this doctor's MLC access?")
                .setMessage("Online access stops immediately. An offline device's existing authorization expires within seven days. Encrypted patient records remain on the doctor's device.")
                .setNegativeButton("Cancel", null).setPositiveButton("Suspend", (dialog, which) -> {
                    if (alive(editorGeneration)) mutate(suspend, "/v1/owner/mlc/suspend", json("accountId", account.optString("id"), "expectedRevision", revision));
                }).show();
                ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
            });
        }
        body = content;
        button("Back to doctor assignments", this::home);
    }
    private void hospitalForm() {
        if (!active) { lock(); return; }
        screen("Add an approved hospital");
        section("Hospital identity", "");
        text("Only the owner can add hospital identities. Choose a proforma matching the hospital's approved form before assigning it to doctors. Existing hospital records are retained unchanged.", 16);
        EditText name = field("Official hospital name", "", 160, false);
        EditText district = field("District", "", 100, false);
        section("Certificate header", "Enter the hospital's approved heading and reference details.");
        EditText heading = field("Office / department heading", "OFFICE OF THE CASUALTY MEDICAL OFFICER", 160, false);
        EditText phone = field("Official phone (optional)", "", 40, false);
        EditText prefix = field("Certificate reference prefix", "", 40, false);
        section("Proforma & approval", "");
        text("Available proforma: Sindh provisional medicolegal certificate (the supplied form). Other layouts require a reviewed template update.", 15);
        Button save = primaryButton("Add hospital to approved catalogue", () -> {});
        save.setOnClickListener(v -> {
            if (value(name).isEmpty() || value(district).isEmpty() || value(heading).isEmpty() || value(prefix).isEmpty()) { status.setText("Complete the hospital name, district, office heading and certificate prefix."); return; }
            JSONObject payload = json("name", value(name), "district", value(district), "heading", value(heading), "phone", value(phone), "referencePrefix", value(prefix), "templateId", "sindh-provisional-v1");
            modal = new AlertDialog.Builder(this).setTitle("Add this approved hospital?").setMessage(value(name) + "\n" + value(district) + "\nSindh provisional proforma")
                .setNegativeButton("Cancel", null).setPositiveButton("Add hospital", (dialog, which) -> mutate(save, "/v1/owner/mlc/hospital", payload)).show();
            ScreenshotPolicy.protectPrivateWindow(this, modal.getWindow());
        });
        body = content;
        button("Back to assignments", this::home);
    }
    private void mutate(Button button, String path, JSONObject payload) {
        if (!ownerReady() || busy || importingSignature || saveUnconfirmed) return;
        busy = true; button.setEnabled(false); updateSignatureControls();
        status.setText("Saving owner authorization…");
        if (signatureStatus != null) signatureStatus.setText("Saving profile and signature to the owner service…");
        int version = generation; String token = ownerSession;
        worker.execute(() -> {
            try {
                if (!token.equals(client.session())) throw new SecurityException("Account changed before saving.");
                AccountClient.Result response = client.request(path, payload, token);
                if (!token.equals(client.session())) throw new SecurityException("Account changed during saving.");
                if (response.ok() && path.endsWith("/assign")) {
                    if (response.body.optInt("revision") != payload.optInt("expectedRevision") + 1
                            || !response.body.has("signatureConfigured")
                            || (payload.has("signaturePng") && response.body.optBoolean("signatureConfigured")
                                != !payload.optString("signaturePng").isEmpty()))
                        throw new IllegalStateException("The profile save could not be confirmed.");
                }
                runOnUiThread(() -> {
                    if (!alive(version)) return;
                    busy = false;
                    if (!token.equals(client.session())) { lock(); return; }
                    if (response.ok()) {
                        lastSaveMessage = path.endsWith("/assign")
                            ? response.body.optBoolean("signatureConfigured")
                                ? "Profile and signature saved on the server. Refresh owner authorization in MLC Centre to use the approved signature."
                                : "Profile saved on the server. Signature pending; unsigned draft PDFs remain available."
                            : response.body.optString("message", "Owner authorization saved.");
                        load(query);
                    }
                    else { String error = response.body.optString("error", "The change was not saved.");
                        status.setText(error); if (signatureStatus != null) signatureStatus.setText("Not saved: " + error);
                        updateSignatureControls(); button.setEnabled(true);
                        if (response.status == 409) button("Refresh the latest profile", () -> load(query));
                        if (response.status == 401 || response.status == 403) lock();
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (alive(version)) {
                    busy = false;
                    if (!token.equals(client.session())) { lock(); return; }
                    saveUnconfirmed = true; updateSignatureControls();
                    String error = "The save could not be confirmed. Refresh the profile before retrying.";
                    status.setText(error); if (signatureStatus != null) signatureStatus.setText(error);
                    button("Refresh current authorization", () -> load(query));
                } });
            }
        });
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_SIGNATURE) return;
        pickingSignature = false;
        final int version = pickerGeneration;
        final String accountId = pickerAccount, session = pickerSession;
        pickerGeneration = -1; pickerAccount = null; pickerSession = null;
        if (!signatureOrigin(version, accountId, session)) {
            if (alive(version)) { lock(); status.setText("The owner profile changed. Reopen it before selecting a signature."); }
            return;
        }
        if (result != RESULT_OK || data == null || data.getData() == null) {
            importingSignature = false; showSignatureStatus(); updateSignatureControls(); return;
        }
        final long operation = ++importOperation;
        final android.net.Uri uri = data.getData();
        signatureStatus.setText("Preparing the selected image for review. Please wait before saving.");
        worker.execute(() -> {
            try {
                final MlcSignatureImage.Result prepared;
                try (InputStream input = getContentResolver().openInputStream(uri)) { prepared = MlcSignatureImage.read(input); }
                runOnUiThread(() -> {
                    if (operation != importOperation || !signatureOrigin(version, accountId, session)) {
                        prepared.bitmap.recycle();
                        if (operation == importOperation && alive(version)) lock();
                        return;
                    }
                    reviewSignature(prepared, operation, version, accountId, session);
                });
            } catch (Exception e) {
                String error = e instanceof IllegalArgumentException ? e.getMessage() : "Could not read the signature image. Choose it again or select another PNG, JPG or WebP.";
                runOnUiThread(() -> {
                    if (operation != importOperation || !alive(version)) return;
                    importingSignature = false;
                    if (!signatureOrigin(version, accountId, session)) { lock(); return; }
                    signatureStatus.setText(error); updateSignatureControls();
                });
            }
        });
    }
    private void reviewSignature(MlcSignatureImage.Result prepared, long operation, int version, String accountId, String session) {
        ImageView image = new ImageView(this); image.setImageBitmap(prepared.bitmap); image.setAdjustViewBounds(true);
        image.setMaxHeight(dp(280)); image.setPadding(dp(12), dp(12), dp(12), dp(12)); image.setBackgroundColor(0xffe2e8ef);
        AlertDialog review = new AlertDialog.Builder(this).setTitle("Use this authorized signature?")
            .setMessage("Review the full image. It is not uploaded until you tap Save profile & signature.").setView(image)
            .setNegativeButton("Cancel", null).setPositiveButton("Use signature", (dialog, which) -> {
                if (operation != importOperation || !signatureOrigin(version, accountId, session)) {
                    if (alive(version)) lock(); return;
                }
                signaturePreview.setImageDrawable(null);
                if (selectedSignature != null) selectedSignature.recycle();
                selectedSignature = prepared.bitmap;
                pendingSignature = prepared.dataUrl; signatureChanged = true;
                signaturePreview.setImageBitmap(selectedSignature); signaturePreview.setVisibility(View.VISIBLE);
                showSignatureStatus();
            }).create();
        modal = review;
        review.setOnDismissListener(dialog -> {
            if (modal == review) modal = null;
            image.setImageDrawable(null);
            if (selectedSignature != prepared.bitmap) prepared.bitmap.recycle();
            if (operation == importOperation && alive(version)) {
                importingSignature = false;
                if (!signatureOrigin(version, accountId, session)) { lock(); return; }
                showSignatureStatus(); updateSignatureControls();
            }
        });
        review.show(); ScreenshotPolicy.protectPrivateWindow(this, review.getWindow());
    }
}
