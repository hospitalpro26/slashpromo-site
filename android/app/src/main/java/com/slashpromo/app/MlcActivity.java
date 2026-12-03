package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.OutputStream;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Private, device-local medicolegal workspace. Patient fields never enter AccountClient. */
public final class MlcActivity extends Activity {
    private static final int SAVE_PDF = 701;
    private static final long IDLE_MS = 5 * 60 * 1000L;
    private static final String INCORRECT_PASSWORD = "Incorrect MLC password. Try again.";
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable idle = () -> lockNow("Locked after five minutes of inactivity.");
    private final Runnable autosave = () -> saveEditor(false);
    private AccountClient client;
    private MlcAuthorization authorization;
    private volatile MlcVault vault;
    private JSONObject grant;
    private LinearLayout body;
    private TextView status;
    private Map<String, EditText> fields;
    private List<Map<String, EditText>> injuryFields;
    private LinearLayout injuryRows;
    private String editingId, resumeId, exportId;
    private boolean exportDraft, refreshing, saving, passwordBusy;
    private long passwordOperation;
    private EditText unlockPassword, unlockConfirmation;
    private volatile boolean stopped;
    private Uri exportDestination;
    private volatile int generation;
    private AlertDialog signingDialog;
    private EditText signingPassword;
    private volatile String saveWarning;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        client = new AccountClient(this);
        authorization = new MlcAuthorization(this, client);
        showLocked("Owner approval and a separate MLC password are required.");
        if (!client.session().isEmpty()) refreshAuthorization();
    }
    @Override public void onStart() { super.onStart(); stopped = false; }
    @Override public void onResume() {
        super.onResume();
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
    }
    @Override public void onUserInteraction() {
        super.onUserInteraction();
        if (vault != null && vault.isUnlocked()) {
            main.removeCallbacks(idle);
            main.postDelayed(idle, IDLE_MS);
        }
    }
    @Override public void onStop() {
        stopped = true;
        lockNow("MLC Centre locked. Enter your password to continue.");
        super.onStop();
    }
    @Override public void onDestroy() {
        main.removeCallbacksAndMessages(null);
        worker.shutdown();
        super.onDestroy();
    }
    @Override public void onSaveInstanceState(Bundle state) {
        // Views explicitly disable state saving; never put medical fields into an OS bundle.
        super.onSaveInstanceState(state);
    }
    @Override public void onBackPressed() {
        if (fields != null || vault != null) lockNow("Locked. Your previously saved drafts remain available.");
        else super.onBackPressed();
    }
    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private boolean alive(int version) { return !isFinishing() && !isDestroyed() && generation == version; }
    private void screen(String title) {
        clearUnlockInputs();
        generation++;
        main.removeCallbacks(autosave);
        fields = null; injuryFields = null; injuryRows = null; editingId = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xffeef3f9);
        body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(20), dp(20), dp(32));
        body.setSaveFromParentEnabled(false);
        scroll.addView(body); setContentView(scroll);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        scroll.requestApplyInsets();
        text("SLASHVIEW  /  PRIVATE MLC", 12, 0xff315d9b);
        text(title, 27, 0xff153359);
        status = text("", 14, 0xff52637a);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    }
    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value); view.setTextSize(size); view.setTextColor(color);
        view.setPadding(0, dp(6), 0, dp(8)); view.setSaveEnabled(false);
        body.addView(view); return view;
    }
    private void heading(String value) { text(value, 20, 0xff153359); }
    private Button button(String value, Runnable action) {
        Button b = new Button(this); b.setAllCaps(false); b.setText(value); b.setMinHeight(dp(48));
        b.setOnClickListener(v -> action.run()); body.addView(b); return b;
    }
    private EditText input(LinearLayout target, String title, String value, String key, boolean password) {
        TextView label = new TextView(this); label.setText(title); label.setTextSize(14);
        label.setTextColor(0xff284465); label.setPadding(0, dp(10), 0, 0); target.addView(label);
        EditText edit = new EditText(this); edit.setSaveEnabled(false); edit.setSaveFromParentEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | (password ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        edit.setSingleLine(!MlcForm.multiline(key));
        if (MlcForm.multiline(key)) {
            edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            edit.setMinLines(3); edit.setGravity(android.view.Gravity.TOP);
        }
        if (android.os.Build.VERSION.SDK_INT >= 26) edit.setImeOptions(edit.getImeOptions() | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(password ? 128 : MlcForm.limit(key))});
        edit.setText(value); edit.setMinHeight(dp(48)); target.addView(edit);
        if (!password && (MlcForm.date(key) || MlcForm.time(key))) {
            edit.setHint(MlcForm.date(key) ? "YYYY-MM-DD (tap to choose)" : "HH:MM, 24-hour time");
            edit.setFocusable(false); edit.setClickable(true);
            edit.setOnClickListener(v -> {
                Calendar c = Calendar.getInstance();
                if (MlcForm.date(key)) new DatePickerDialog(this, (picker, year, month, day) ->
                    edit.setText(String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day)),
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show();
                else new TimePickerDialog(this, (picker, hour, minute) ->
                    edit.setText(String.format(Locale.ROOT, "%02d:%02d", hour, minute)), c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show();
            });
            edit.setOnLongClickListener(v -> { edit.setText(""); return true; });
        }
        return edit;
    }
    private char[] copyPassword(EditText edit) {
        Editable value = edit.getText(); char[] copy = new char[value.length()];
        value.getChars(0, value.length(), copy, 0); return copy;
    }
    private char[] password(EditText edit) {
        char[] copy = copyPassword(edit); edit.setText(""); return copy;
    }
    private void clearUnlockInputs() {
        if (unlockPassword != null) { unlockPassword.setText(""); unlockPassword = null; }
        if (unlockConfirmation != null) { unlockConfirmation.setText(""); unlockConfirmation = null; }
    }
    private void watch(EditText edit) {
        edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (fields != null) { main.removeCallbacks(autosave); main.postDelayed(autosave, 1400); }
            }
            public void afterTextChanged(Editable value) {}
        });
    }
    private String readable(Exception error) {
        String message = error.getMessage();
        return error instanceof SecurityException || error instanceof IllegalArgumentException
            ? (message == null ? "MLC authorization is required." : message)
            : "Could not complete this operation. Your saved records remain on this device.";
    }
    private JSONObject currentGrant() throws Exception {
        JSONObject current = authorization.current();
        if (grant != null) {
            JSONObject a = grant.getJSONObject("profile"), b = current.getJSONObject("profile");
            if (!a.getString("accountId").equals(b.getString("accountId")) || a.getInt("revision") != b.getInt("revision"))
                throw new SecurityException("Your hospital authorization changed. Lock and refresh before continuing.");
        }
        return current;
    }
    private void showLocked(String message) {
        screen("🔒 MLC Certificates");
        status.setText(message);
        if (refreshing || passwordBusy) {
            text(refreshing ? "Checking your approved hospital and proforma. Please wait before entering your MLC password."
                : "Opening your encrypted MLC records. Please wait.", 16, 0xff405470);
            ProgressBar progress = new ProgressBar(this); body.addView(progress);
            button("Return to library", this::finish);
            return;
        }
        if (client.session().isEmpty()) {
            text("Sign in to your Slashview account, then ask the owner to approve your hospital and proforma.", 16, 0xff405470);
            button("Open my account", () -> startActivity(new Intent(this, AccountPreviewActivity.class)));
            button("Check approval after signing in", this::refreshAuthorization);
            button("Return to library", this::finish); return;
        }
        JSONObject cached;
        try { cached = authorization.current(); }
        catch (Exception e) {
            text("Connect once for Owner Panel approval. After approval you can work offline until the displayed authorization expiry. A restart requires an online check.", 16, 0xff405470);
            button("Connect & check owner approval", this::refreshAuthorization).setEnabled(!refreshing);
            button("Open my account", () -> startActivity(new Intent(this, AccountPreviewActivity.class)));
            button("Return to library", this::finish); return;
        }
        JSONObject profile = cached.optJSONObject("profile");
        text(profile.optJSONObject("doctor").optString("name"), 20, 0xff153359);
        text(profile.optJSONObject("hospital").optString("name") + "\nHospital and proforma locked by owner", 16, 0xff405470);
        final boolean existing;
        try { existing = new MlcVault(this, profile.optString("accountId")).exists(); }
        catch (Exception e) { status.setText(readable(e)); button("Refresh approval", this::refreshAuthorization); return; }
        text(existing ? "Enter your separate MLC password." : "Create a separate MLC password (12–128 characters). Keep it safe: there is no password recovery for encrypted local records.", 15, 0xff405470);
        EditText pass = input(body, "MLC password", "", "password", true);
        EditText confirm = existing ? null : input(body, "Confirm MLC password", "", "password", true);
        unlockPassword = pass; unlockConfirmation = confirm;
        final String displayedAccount = profile.optString("accountId"), displayedSession = client.session();
        final int displayedRevision = profile.optInt("revision"), passwordScreen = generation;
        Button unlock = button(existing ? "Unlock MLC Centre" : "Create private MLC vault", () -> {});
        unlock.setOnClickListener(v -> {
            if (refreshing || passwordBusy || stopped || !alive(passwordScreen)) return;
            char[] value = copyPassword(pass), repeated = confirm == null ? null : copyPassword(confirm);
            pass.setError(null); if (confirm != null) confirm.setError(null);
            if (value.length < 12 || value.length > 128) {
                Arrays.fill(value, '\0'); if (repeated != null) Arrays.fill(repeated, '\0');
                pass.setError("Use an MLC password of 12–128 characters."); pass.requestFocus();
                status.setText("Your password must contain at least 12 characters. Your entries have been kept.");
                return;
            }
            if (confirm != null && !Arrays.equals(value, repeated)) {
                Arrays.fill(value, '\0'); Arrays.fill(repeated, '\0');
                confirm.setError("The two passwords do not match."); confirm.requestFocus();
                status.setText("Enter the same password in both fields. Your entries have been kept.");
                return;
            }
            if (repeated != null) Arrays.fill(repeated, '\0');
            passwordBusy = true;
            final long operation = ++passwordOperation;
            showLocked("Opening encrypted MLC records…");
            final int version = generation;
            worker.execute(() -> {
                MlcVault opened = null;
                String failure = null;
                boolean created = false;
                try {
                    passwordGrant(displayedSession, displayedAccount, displayedRevision);
                    opened = new MlcVault(this, displayedAccount);
                    // Recheck disk state when this operation runs. A prior setup may have
                    // completed while its screen was backgrounded or replaced.
                    if (opened.exists()) {
                        if (!opened.unlock(value)) throw new SecurityException(INCORRECT_PASSWORD);
                    } else {
                        if (existing) throw new SecurityException("The existing MLC vault is unavailable. Reopen the MLC Centre to check it.");
                        opened.create(value); created = true;
                    }
                    passwordGrant(displayedSession, displayedAccount, displayedRevision);
                } catch (Exception e) {
                    if (opened != null) opened.lock();
                    opened = null; failure = readable(e);
                } finally { Arrays.fill(value, '\0'); }
                MlcVault ready = opened;
                String error = failure;
                boolean newlyCreated = created;
                runOnUiThread(() -> finishPassword(operation, version, displayedSession,
                    displayedAccount, displayedRevision, ready, error, newlyCreated));
            });
        });
        EditText submitField = confirm == null ? pass : confirm;
        submitField.setImeOptions((submitField.getImeOptions() & ~EditorInfo.IME_MASK_ACTION) | EditorInfo.IME_ACTION_DONE);
        submitField.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            unlock.performClick(); return true;
        });
        button("Refresh owner authorization online", this::refreshAuthorization).setEnabled(!refreshing);
        button("Return to library", this::finish);
        if (INCORRECT_PASSWORD.equals(message)) { pass.setError(INCORRECT_PASSWORD); pass.requestFocus(); }
    }
    private JSONObject passwordGrant(String expectedSession, String accountId, int revision) throws Exception {
        if (!expectedSession.equals(client.session()))
            throw new SecurityException("Your sign-in changed. Reopen MLC and check your approval.");
        JSONObject active = authorization.current(), profile = active.getJSONObject("profile");
        if (!accountId.equals(profile.optString("accountId")) || revision != profile.optInt("revision")
                || !expectedSession.equals(client.session()))
            throw new SecurityException("Your hospital authorization changed. Refresh before unlocking MLC.");
        return active;
    }
    /** Completion runs only on the UI thread, even if a lifecycle change replaced its screen. */
    private void finishPassword(long operation, int version, String expectedSession,
            String accountId, int revision, MlcVault ready,
            String error, boolean newlyCreated) {
        if (operation != passwordOperation) { if (ready != null) ready.lock(); return; }
        passwordBusy = false;
        if (isDestroyed() || isFinishing()) { if (ready != null) ready.lock(); return; }
        if (!alive(version) || stopped || vault != null || refreshing) {
            if (ready != null) ready.lock();
            // A completed first-time setup stays on disk. Rebuild from actual vault
            // existence instead of leaving the old Create-password screen behind.
            if (vault == null && !refreshing) showLocked(error != null ? error : newlyCreated
                ? "Your MLC password is set. Unlock the MLC Centre to continue."
                : "MLC Centre locked. Enter your password to continue.");
            return;
        }
        if (ready == null) { showLocked(error == null ? "Unable to open the MLC Centre. Try again." : error); return; }
        try {
            grant = passwordGrant(expectedSession, accountId, revision);
            vault = ready; onUserInteraction();
            if (exportDestination != null && exportId != null) writeExport();
            else if (resumeId != null) { String id = resumeId; resumeId = null; openRecord(id); }
            else showHome();
        } catch (Exception failure) {
            ready.lock(); vault = null; grant = null; showLocked(readable(failure));
        }
    }
    private void lockNow(String message) {
        if (client == null) return;
        if (signingPassword != null) { signingPassword.setText(""); signingPassword = null; }
        if (signingDialog != null) { signingDialog.dismiss(); signingDialog = null; }
        main.removeCallbacks(idle); main.removeCallbacks(autosave);
        MlcVault closing = vault; JSONObject previous = grant;
        JSONObject form = null; String id = editingId;
        if (fields != null) try { form = collect(); resumeId = id; } catch (Exception ignored) {}
        vault = null; grant = null; saving = false;
        JSONObject draft = form;
        if (closing != null && !worker.isShutdown()) worker.execute(() -> {
            try { if (draft != null && id != null && closing.isUnlocked()) closing.saveDraft(previous, draft, id); }
            catch (Exception ignored) { saveWarning = "The last unsaved changes could not be saved while locking. Reopen the draft to check its last saved contents."; }
            finally { closing.lock(); }
        });
        showLocked(message);
    }
    private void refreshAuthorization() {
        if (refreshing || passwordBusy) return;
        refreshing = true;
        lockNow("Checking Owner Panel authorization…");
        if (client.session().isEmpty()) {
            refreshing = false; showLocked("Sign in to check your Owner-approved MLC access."); return;
        }
        status.setText("Checking your approved hospital…");
        worker.execute(() -> {
            String result;
            try {
                String requestSession = client.session();
                AccountClient.Result response = client.request("/v1/mlc/profile", null, requestSession);
                if (!requestSession.equals(client.session())) throw new SecurityException("Account changed during authorization check.");
                if (response.ok()) {
                    authorization.accept(response.body, requestSession);
                    result = "Owner approval synchronized. Unlock your MLC Centre.";
                } else if (response.status == 401 || response.status == 403 || response.status == 404) {
                    authorization.revoke(); result = response.body.optString("error", "Ask the owner to enable your MLC hospital profile.");
                } else {
                    authorization.current(); result = "Online check unavailable. Your existing offline authorization is still valid.";
                }
            } catch (Exception e) {
                try { authorization.current(); result = "You are using your saved offline authorization."; }
                catch (Exception ignored) { result = "An online Owner Panel authorization check is needed before using MLC."; }
            }
            String message = result;
            runOnUiThread(() -> {
                refreshing = false;
                // A background/resume cycle can replace the pending screen before this
                // request finishes. Its result must still remove the pending state.
                if (!isDestroyed() && !isFinishing() && vault == null && !passwordBusy) showLocked(message);
            });
        });
    }
    private void showProfile() throws Exception {
        JSONObject profile = grant.getJSONObject("profile"), hospital = profile.getJSONObject("hospital"), doctor = profile.getJSONObject("doctor");
        text("🔒 " + hospital.getString("name") + "\n" + hospital.optString("district"), 19, 0xff153359);
        text(doctor.getString("name") + " • " + doctor.getString("designation") + "\nPMDC: " + doctor.optString("pmdc") + "\nProvisional medicolegal certificate", 15, 0xff405470);
    }
    private void showHome() {
        try {
            currentGrant(); screen("MLC Centre"); showProfile();
            if (saveWarning != null) { status.setText(saveWarning); saveWarning = null; }
            String expiry = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(new Date(grant.getLong("expiresAt")));
            text("Offline authorization until " + expiry + ". Refresh online after a device restart. Owner suspension takes effect on the next successful check, or when this authorization expires.", 14, 0xff52637a);
            if (grant.getJSONObject("profile").getJSONObject("doctor").optString("signaturePng").isEmpty())
                text("Signature pending. You can fill forms and download unsigned draft PDFs. The owner can add the signature later.", 16, 0xff875308);
            button("New MLC certificate", this::newCertificate);
            button("Saved drafts & issued certificates", this::showRecords);
            button("Refresh owner authorization online", this::refreshAuthorization);
            button("Lock MLC Centre", () -> lockNow("MLC Centre locked."));
            text("Patient details and PDFs stay on this device. Use the official hospital register number; offline devices cannot reserve a shared serial number. Exported PDFs are normal files in the location you choose.", 14, 0xff52637a);
        } catch (Exception e) { lockNow(readable(e)); }
    }
    private void newCertificate() {
        MlcVault local = vault; int version = generation; status.setText("Preparing a private draft…");
        worker.execute(() -> {
            try {
                JSONObject active = currentGrant(), form = MlcForm.empty();
                JSONObject record = local.saveDraft(active, form, null);
                runOnUiThread(() -> { if (alive(version) && local == vault) editForm(record); });
            } catch (Exception e) { report(version, e); }
        });
    }
    private void editForm(JSONObject record) {
        try {
            currentGrant(); JSONObject form = record.getJSONObject("form"); String id = record.getString("id");
            screen("New provisional MLC"); showProfile();
            text("Hospital, proforma, stamp and signature come from the owner-approved profile. Enter findings yourself; no medical opinion is filled automatically. Dates: long-press to clear.", 14, 0xff52637a);
            fields = new LinkedHashMap<>(); injuryFields = new ArrayList<>(); editingId = id;
            for (String[] field : MlcForm.FIELDS) {
                if (field[0].equals("certificateNumber")) heading("Certificate & police referral");
                if (field[0].equals("patientName")) heading("Patient details");
                if (field[0].equals("broughtBy")) heading("Incident & arrival");
                if (field[0].equals("history")) heading("History & investigations");
                EditText edit = input(body, field[1], form.optString(field[0]), field[0], false);
                fields.put(field[0], edit); watch(edit);
                if (field[0].equals("broughtBy")) edit.setHint("Self / Police / other (specify)");
            }
            heading("Description and assessment of injuries");
            text("Numbered in the order shown. Enter “reserved”, “not known” or another finding only when that reflects your assessment.", 14, 0xff52637a);
            injuryRows = new LinearLayout(this); injuryRows.setOrientation(LinearLayout.VERTICAL); body.addView(injuryRows);
            JSONArray injuries = form.optJSONArray("injuries");
            if (injuries == null || injuries.length() == 0) addInjury(new JSONObject());
            else for (int i = 0; i < injuries.length(); i++) addInjury(injuries.getJSONObject(i));
            button("+ Add another injury", () -> {
                if (injuryFields.size() >= 100) { status.setText("Maximum 100 injuries per certificate."); return; }
                addInjury(new JSONObject()); main.removeCallbacks(autosave); main.postDelayed(autosave, 500);
            });
            button("Save encrypted draft", () -> saveEditor(true));
            button("Review & download PDF", () -> {
                try { JSONObject snapshot = collect(); List<String> errors = MlcForm.errors(snapshot, false);
                    if (!errors.isEmpty()) { status.setText(android.text.TextUtils.join("\n", errors)); return; }
                    saveAndReview(snapshot);
                } catch (Exception e) { status.setText(readable(e)); }
            });
            button("Save & lock", () -> lockNow("Locked. Your previously saved drafts remain available."));
            status.setText("Drafts save automatically on this device.");
        } catch (Exception e) { lockNow(readable(e)); }
    }
    private void addInjury(JSONObject injury) {
        LinearLayout row = new LinearLayout(this); row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(12), dp(12), dp(12), dp(12)); row.setBackgroundColor(0xffffffff);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, -2); layout.setMargins(0, dp(10), 0, dp(8)); injuryRows.addView(row, layout);
        TextView title = new TextView(this); title.setText("Injury " + (injuryFields.size() + 1)); title.setTextSize(18); title.setTextColor(0xff153359); row.addView(title);
        Map<String, EditText> inputs = new LinkedHashMap<>();
        for (String[] field : MlcForm.INJURY_FIELDS) {
            EditText edit = input(row, field[1], injury.optString(field[0]), field[0], false); inputs.put(field[0], edit); watch(edit);
        }
        injuryFields.add(inputs);
        Button remove = new Button(this); remove.setAllCaps(false); remove.setText("Remove this injury"); row.addView(remove);
        remove.setOnClickListener(v -> {
            if (injuryFields.size() < 2) { status.setText("Keep at least one injury entry."); return; }
            new AlertDialog.Builder(this).setTitle("Remove this injury entry?")
                .setMessage("The remaining injury entries will be renumbered.").setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (dialog, which) -> {
                    injuryFields.remove(inputs); injuryRows.removeView(row);
                    for (int i = 0; i < injuryRows.getChildCount(); i++) ((TextView)((LinearLayout)injuryRows.getChildAt(i)).getChildAt(0)).setText("Injury " + (i + 1));
                    main.removeCallbacks(autosave); main.postDelayed(autosave, 300);
                }).show();
        });
    }
    private JSONObject collect() throws Exception {
        JSONObject form = new JSONObject();
        for (Map.Entry<String, EditText> field : fields.entrySet()) form.put(field.getKey(), field.getValue().getText().toString().trim());
        JSONArray injuries = new JSONArray();
        for (Map<String, EditText> inputs : injuryFields) {
            JSONObject injury = new JSONObject();
            for (Map.Entry<String, EditText> field : inputs.entrySet()) injury.put(field.getKey(), field.getValue().getText().toString().trim());
            injuries.put(injury);
        }
        return form.put("injuries", injuries);
    }
    private void saveEditor(boolean showMessage) {
        if (fields == null || vault == null) return;
        if (saving) { main.removeCallbacks(autosave); main.postDelayed(autosave, 500); return; }
        try {
            JSONObject form = collect(); String id = editingId; MlcVault local = vault; JSONObject active = currentGrant(); int version = generation;
            saving = true;
            worker.execute(() -> {
                String message;
                try { local.saveDraft(active, form, id); message = "Encrypted draft saved on this device."; }
                catch (Exception e) { message = readable(e); report(version, e); }
                String result = message;
                runOnUiThread(() -> { saving = false; if (alive(version)) status.setText(result); });
            });
        } catch (Exception e) { report(generation, e); }
    }
    private void saveAndReview(JSONObject form) throws Exception {
        main.removeCallbacks(autosave); MlcVault local = vault; JSONObject active = currentGrant(); String id = editingId; int version = generation;
        for (EditText edit : fields.values()) edit.setEnabled(false);
        for (Map<String, EditText> injury : injuryFields) for (EditText edit : injury.values()) edit.setEnabled(false);
        status.setText("Saving the certificate for review…");
        worker.execute(() -> {
            try { JSONObject record = local.saveDraft(active, form, id);
                runOnUiThread(() -> { if (alive(version) && local == vault) review(record); });
            } catch (Exception e) {
                report(version, e);
                runOnUiThread(() -> { if (alive(version) && fields != null) {
                    for (EditText edit : fields.values()) edit.setEnabled(true);
                    for (Map<String, EditText> injury : injuryFields) for (EditText edit : injury.values()) edit.setEnabled(true);
                } });
            }
        });
    }
    private void review(JSONObject record) {
        try {
            currentGrant(); screen("Review certificate"); showProfile();
            JSONObject form = record.getJSONObject("form"); String id = record.getString("id");
            text("Check every entry before issuing. Issued PDFs are retained as an unchanged encrypted copy on this device.", 15, 0xff52637a);
            for (String[] field : MlcForm.FIELDS) text(field[1] + "\n" + (form.optString(field[0]).isEmpty() ? "—" : form.optString(field[0])), 16, 0xff243f60);
            JSONArray injuries = form.getJSONArray("injuries");
            for (int i = 0; i < injuries.length(); i++) {
                heading("Injury " + (i + 1)); JSONObject injury = injuries.getJSONObject(i);
                for (String[] field : MlcForm.INJURY_FIELDS) text(field[1] + ": " + injury.optString(field[0], "—"), 16, 0xff243f60);
            }
            heading("Approved stamp");
            text(grant.getJSONObject("profile").getJSONObject("doctor").optString("stampText"), 18, 0xff24539b);
            List<String> errors = MlcForm.errors(form, true);
            boolean signature = !grant.getJSONObject("profile").getJSONObject("doctor").optString("signaturePng").isEmpty();
            if (!signature) text("Signature pending: only an unsigned draft can be downloaded.", 16, 0xff875308);
            if (!errors.isEmpty()) text("Before signed issuance:\n• " + android.text.TextUtils.join("\n• ", errors), 15, 0xff8b3b26);
            button("Download unsigned draft PDF", () -> prepareExport(id, true, form));
            button("Issue & download signed PDF", () -> confirmIssue(record)).setEnabled(signature && errors.isEmpty());
            button("Edit this draft", () -> editForm(record));
            button("Back to MLC Centre", this::showHome);
        } catch (Exception e) { lockNow(readable(e)); }
    }
    private void confirmIssue(JSONObject record) {
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(dp(20), dp(8), dp(20), 0);
        EditText pass = input(panel, "Confirm your MLC password to apply the approved stamp and signature", "", "password", true);
        signingPassword = pass;
        CheckBox checked = new CheckBox(this); checked.setText("I reviewed this certificate and authorize its issue under my approved hospital profile."); checked.setSaveEnabled(false); panel.addView(checked);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Issue this MLC certificate?").setView(panel)
            .setNegativeButton("Cancel", null).setPositiveButton("Issue", null).create();
        signingDialog = dialog;
        dialog.setOnShowListener(unused -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!checked.isChecked()) { checked.setError("Confirm your review first."); return; }
            char[] value = password(pass); dialog.dismiss(); MlcVault local = vault; int version = generation;
            status.setText("Authorizing and creating the signed PDF offline…");
            worker.execute(() -> {
                try {
                    JSONObject active = currentGrant(), form = record.getJSONObject("form");
                    List<String> errors = MlcForm.errors(form, true);
                    if (!errors.isEmpty()) throw new IllegalArgumentException(android.text.TextUtils.join("\n", errors));
                    if (!local.confirmPassword(value)) throw new SecurityException("Incorrect MLC password. Certificate not issued.");
                    byte[] pdf = MlcPdf.render(active.getJSONObject("profile"), form, false);
                    JSONObject issued;
                    try {
                        currentGrant();
                        if (stopped || !alive(version) || vault != local) throw new SecurityException("MLC locked before issuance. Unlock and review the draft again.");
                        issued = local.issue(active, form, record.getString("id"), pdf);
                    }
                    finally { Arrays.fill(pdf, (byte)0); }
                    String id = issued.getString("id");
                    runOnUiThread(() -> { if (alive(version) && local == vault) prepareExport(id, false, form); });
                } catch (Exception e) { report(version, e); }
                finally { Arrays.fill(value, '\0'); }
            });
        }));
        dialog.show();
        ScreenshotPolicy.protectPrivateWindow(this, dialog.getWindow());
    }
    private void prepareExport(String id, boolean draft, JSONObject form) {
        try {
            currentGrant(); exportId = id; exportDraft = draft; resumeId = null;
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf");
            intent.putExtra(Intent.EXTRA_TITLE, MlcForm.fileName(form, draft));
            status.setText(draft ? "Choose where to save the unsigned draft. Unlock MLC again when you return." : "Certificate issued and securely retained. Choose a PDF destination; unlock MLC again when you return.");
            startActivityForResult(intent, SAVE_PDF);
        } catch (Exception e) { exportId = null; status.setText(readable(e)); }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SAVE_PDF) return;
        if (result == RESULT_OK && data != null && data.getData() != null && exportId != null) {
            exportDestination = data.getData();
            if (vault != null && vault.isUnlocked()) writeExport();
            else showLocked("Destination selected. Unlock MLC to finish saving the PDF.");
        } else {
            exportId = null; exportDestination = null;
            if (vault != null && vault.isUnlocked()) showHome();
            else showLocked("Export cancelled. Your saved certificate remains on this device.");
        }
    }
    private void writeExport() {
        MlcVault local = vault; String id = exportId; Uri destination = exportDestination; boolean draft = exportDraft; int version = generation;
        status.setText("Saving PDF to your chosen location…");
        worker.execute(() -> {
            byte[] pdf = null;
            try {
                JSONObject active = currentGrant(), record = local.read(id);
                if (draft) {
                    if (!MlcVault.matchesProfile(record, active.getJSONObject("profile")))
                        throw new SecurityException("The hospital profile changed. Review this draft under the current approval first.");
                    pdf = MlcPdf.render(record.getJSONObject("profile"), record.getJSONObject("form"), true);
                } else pdf = local.pdf(id);
                currentGrant();
                if (stopped || !alive(version) || vault != local) throw new SecurityException("MLC locked before export. Unlock and retry the download.");
                try (OutputStream out = getContentResolver().openOutputStream(destination, "wt")) {
                    if (out == null) throw new java.io.IOException("Cannot open destination");
                    out.write(pdf); out.flush();
                }
                runOnUiThread(() -> {
                    exportDestination = null; exportId = null;
                    if (alive(version) && local == vault) { showHome(); status.setText(draft ? "Unsigned draft PDF saved." : "Signed certificate PDF saved."); }
                });
            } catch (Exception e) {
                String message = readable(e);
                runOnUiThread(() -> { exportDestination = null; exportId = null; if (alive(version)) status.setText("PDF was not saved. " + message + " Reopen the saved certificate to retry."); });
            } finally { if (pdf != null) Arrays.fill(pdf, (byte)0); }
        });
    }
    private void showRecords() {
        MlcVault local = vault; int version = generation; status.setText("Opening encrypted records…");
        worker.execute(() -> {
            try {
                currentGrant(); JSONArray records = local.list();
                runOnUiThread(() -> {
                    if (!alive(version) || local != vault) return;
                    screen("Saved MLC records");
                    text("Only this account's records on this device are shown. Issued PDFs cannot be edited.", 14, 0xff52637a);
                    if (records.length() == 0) text("No saved certificates yet.", 17, 0xff405470);
                    for (int i = 0; i < records.length(); i++) {
                        JSONObject record = records.optJSONObject(i); if (record == null) continue;
                        String id = record.optString("id");
                        button(record.optString("certificateNumber", "Draft") + " • " + record.optString("status") + "\n" + record.optString("patientName") + "\n" + record.optString("hospitalName"), () -> openRecord(id));
                    }
                    button("Back to MLC Centre", this::showHome);
                    button("Lock", () -> lockNow("MLC Centre locked."));
                });
            } catch (Exception e) { report(version, e); }
        });
    }
    private void openRecord(String id) {
        MlcVault local = vault; int version = generation;
        worker.execute(() -> {
            try {
                JSONObject active = currentGrant(), record = local.read(id);
                runOnUiThread(() -> {
                    if (!alive(version) || local != vault) return;
                    if (record.optString("status").equals("issued")) {
                        screen("Issued certificate");
                        JSONObject form = record.optJSONObject("form");
                        text("MLC " + form.optString("certificateNumber") + "\n" + form.optString("patientName"), 22, 0xff153359);
                        text("The original issued PDF is retained unchanged. A new hospital approval never rewrites an existing certificate.", 15, 0xff52637a);
                        button("Download original PDF again", () -> prepareExport(id, false, form));
                        button("Back to saved records", this::showRecords);
                    } else if (record.optInt("profileRevision") != active.optJSONObject("profile").optInt("revision")) {
                        screen("Draft from an earlier approval");
                        text("This encrypted draft is retained, but it cannot be issued using a changed hospital, stamp or signature. Create a new certificate under the current approved profile.", 17, 0xff405470);
                        JSONObject form = record.optJSONObject("form");
                        for (String[] field : MlcForm.FIELDS) text(field[1] + ": " + form.optString(field[0]), 15, 0xff405470);
                        JSONArray injuries = form.optJSONArray("injuries");
                        if (injuries != null) for (int i = 0; i < injuries.length(); i++) {
                            JSONObject injury = injuries.optJSONObject(i); if (injury == null) continue;
                            heading("Injury " + (i + 1));
                            for (String[] field : MlcForm.INJURY_FIELDS) text(field[1] + ": " + injury.optString(field[0]), 15, 0xff405470);
                        }
                        JSONObject approvedHospital = active.optJSONObject("profile").optJSONObject("hospital");
                        JSONObject originalHospital = record.optJSONObject("profile").optJSONObject("hospital");
                        if (approvedHospital.optString("id").equals(originalHospital.optString("id"))
                                && approvedHospital.optString("templateId").equals(originalHospital.optString("templateId"))
                                && approvedHospital.optInt("templateVersion") == originalHospital.optInt("templateVersion")) {
                            text("The hospital and proforma are unchanged. You may copy the entries into a new draft and review them with the latest approved stamp and signature.", 15, 0xff405470);
                            button("Copy to current profile for review", () -> new AlertDialog.Builder(this)
                                .setTitle("Create a new draft for review?")
                                .setMessage("The original draft is retained. Review all entries and the updated stamp and signature before issuing the new draft.")
                                .setNegativeButton("Cancel", null)
                                .setPositiveButton("Copy & review", (dialog, which) -> copyEarlierDraft(record)).show());
                        }
                        button("Back to saved records", this::showRecords);
                    } else editForm(record);
                });
            } catch (Exception e) { report(version, e); }
        });
    }
    private void report(int version, Exception error) {
        String message = readable(error);
        runOnUiThread(() -> {
            if (!alive(version)) return;
            try { authorization.current(); status.setText(message); }
            catch (Exception expired) { lockNow(readable(expired)); }
        });
    }
    private void copyEarlierDraft(JSONObject record) {
        MlcVault local = vault; int version = generation;
        worker.execute(() -> {
            try {
                JSONObject active = currentGrant(), approvedHospital = active.getJSONObject("profile").getJSONObject("hospital");
                JSONObject originalHospital = record.getJSONObject("profile").getJSONObject("hospital");
                if (!"draft".equals(record.optString("status")) || !approvedHospital.getString("id").equals(originalHospital.getString("id"))
                    || !approvedHospital.getString("templateId").equals(originalHospital.getString("templateId"))
                    || approvedHospital.getInt("templateVersion") != originalHospital.getInt("templateVersion"))
                    throw new SecurityException("A draft cannot be copied between hospitals or proformas.");
                JSONObject copied = local.saveDraft(active, record.getJSONObject("form"), null);
                runOnUiThread(() -> { if (alive(version) && local == vault) editForm(copied); });
            } catch (Exception error) { report(version, error); }
        });
    }
}
