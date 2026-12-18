package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.PersistableBundle;
import android.text.InputFilter;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

/** One exam password per Google-linked member, with per-section and MCQ permissions. */
public class ExamOwnerActivity extends ShortCaseScreen {
    private static final BookEdition EXAM = BookEdition.EXAM;
    private boolean pendingOnly, detail;
    private String query = "", cursor = "", ownerSession = "";

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
    }

    @Override void refresh() { list(cursor, ""); }

    @Override public void onBackPressed() {
        if (!detail) { super.onBackPressed(); return; }
        if (!busy) refresh();
    }

    private void list(String after, String notice) {
        detail = false;
        cursor = after;
        screen("Exam Preparation access");
        message("Checking owner access…");
        ownerSession = client.session();
        call(EXAM.list(pendingOnly, query, after), null, result -> {
            JSONArray accounts = result == null ? null : result.body.optJSONArray("accounts");
            if (result == null || !result.ok() || accounts == null) {
                message(failure(result));
                button(body, "Refresh", true, this::refresh);
                return;
            }
            message(notice);
            buildList(accounts, result.body.optString("next"));
        });
    }

    private void buildList(JSONArray accounts, String next) {
        LinearLayout filters = card(body);
        text(filters, "Exam Preparation", 20, INK, true);
        gap(filters, 6);
        text(filters, "Members sign in with Google and enter one personal password to unlock the sections you allow.", 14, MUTED, false);
        text(filters, "Changes apply on the next access check. Offline access can last up to 30 days on Android and 24 hours on the web. Copy and WhatsApp require an online check.", 14, MUTED, false);
        if (!pendingOnly) {
            EditText search = new EditText(this);
            search.setSingleLine(true);
            search.setHint("Member name or email");
            search.setSaveEnabled(false);
            search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
            search.setText(query);
            styleField(search);
            filters.addView(search);
            Button apply = button(filters, "Search members", true, () -> {
                query = search.getText().toString().trim();
                list("", "");
            });
            search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            search.setOnEditorActionListener((v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_SEARCH) return false;
                apply.performClick();
                return true;
            });
        }
        button(filters, pendingOnly ? "All members" : "Review earlier pending requests", false, () -> {
            pendingOnly = !pendingOnly;
            query = "";
            list("", "");
        });
        text(body, pendingOnly ? "Pending requests" : "Members", 20, INK, true);
        gap(body, 10);
        if (accounts.length() == 0) text(body, pendingOnly ? "No pending exam requests." : "No matching members.", 15, MUTED, false);
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject account = accounts.optJSONObject(i);
            if (account != null && account.optString("id").matches("[0-9a-f]{32}")) member(account);
        }
        if (next.matches("[a-f0-9]{32}")) button(body, "Next members", false, () -> list(next, ""));
        if (!cursor.isEmpty()) button(body, "Back to first page", false, () -> list("", ""));
        button(body, "Refresh list", false, this::refresh);
    }

    private void member(JSONObject account) {
        String name = account.optString("name"), email = account.optString("email"), status = account.optString("status");
        LinearLayout card = card(body);
        text(card, name.isEmpty() ? email : name, 18, INK, true);
        if (!name.isEmpty()) text(card, email, 14, MUTED, false);
        gap(card, 8);
        if (account.optBoolean("self")) {
            text(card, "Owner · All sections and sharing allowed", 14, TEAL, true);
            return;
        }
        boolean google = Boolean.TRUE.equals(account.opt("googleLinked"));
        text(card, google ? "Google linked" : "Google sign-in required before access", 14, google ? TEAL : AMBER, true);
        String label;
        switch (status) {
            case "locked": label = "No password issued"; break;
            case "issued": label = "Password issued"; break;
            case "approved": label = "Approved"; break;
            case "pending": label = "Earlier request pending"; break;
            case "revoked": label = "Access revoked"; break;
            default: label = "Status unavailable";
        }
        text(card, label, 14, INK, true);
        ExamMemberPolicy policy = ExamMemberPolicy.read(account.optJSONObject("policy"));
        if (policy == null) {
            text(card, "Section permissions unavailable. Refresh the list.", 14, RED, false);
        } else {
            gap(card, 8);
            text(card, policy.summary(), 14, MUTED, false);
            button(card, "Sections, treatment and sharing", false, () -> {
                if (!ready()) return;
                detail = true;
                screen("Sections, treatment and sharing");
                policy.show(this, email, payload -> savePolicy(account.optString("id"), payload));
            }).setTag("exam-sections-" + account.optString("id"));
        }
        if (google && policy != null) {
            switch (status) {
                case "locked": case "revoked":
                    button(card, "Issue one-time exam password", true, () -> change(account, "issue")); break;
                case "issued":
                    button(card, "Replace exam password", false, () -> confirm(account, "issue",
                            "Replace the current password?", "The earlier password for " + email + " will expire.")); break;
                case "pending":
                    button(card, "Approve Exam Preparation", true, () -> change(account, "approve")); break;
            }
        }
        if (status.equals("approved") || status.equals("pending") || status.equals("issued")) {
            button(card, status.equals("pending") ? "Decline request" : "Revoke exam access", false, () ->
                confirm(account, "revoke", status.equals("pending") ? "Decline this request?" : "Revoke Exam Preparation access?",
                        email + " will need a new exam password. The member’s section and sharing settings will be kept."));
        }
    }

    private boolean ready() {
        if (!foreground || busy) return false;
        if (!ownerSession.isEmpty() && ownerSession.equals(client.session())) return true;
        list("", "");
        return false;
    }

    private void savePolicy(String id, JSONObject payload) {
        if (!ready()) return;
        try { payload.put("accountId", id); }
        catch (org.json.JSONException invalid) { message("Could not prepare the change."); return; }
        screen("Sections, treatment and sharing");
        message("Saving permissions…");
        call(EXAM.owner + "/policy", payload, result -> {
            if (result == null || !result.ok() || !ExamMemberPolicy.confirmed(payload, result.body.optJSONObject("policy"))) {
                message(result != null && result.status == 409
                        ? "Permissions changed elsewhere. Refresh and review them before trying again."
                        : result == null || !result.ok() ? failure(result) : "Could not confirm the saved permissions.");
                button(body, "Refresh member status", true, this::refresh);
                return;
            }
            list(cursor, "Section and sharing permissions saved.");
        });
    }

    private void confirm(JSONObject account, String action, String title, String explanation) {
        if (!ready()) return;
        showDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(explanation)
                .setNegativeButton("Cancel", null).setPositiveButton("Confirm", (d, w) -> change(account, action)));
    }

    private void change(JSONObject account, String action) {
        if (!ready()) return;
        String expected = action.equals("issue") ? "issued" : action.equals("approve") ? "approved" : "revoked";
        String target = account.optString("id");
        int revision = account.optInt("revision", -1);
        detail = true;
        screen("Exam Preparation access");
        message("Saving…");
        call(EXAM.owner + "/" + action, OxfordClinicalService.changes("accountId", target, "expectedRevision", revision),
                result -> {
            if (result == null || !result.ok() || !expected.equals(result.body.optString("status"))
                    || result.body.optInt("revision", -1) != revision + 1) {
                message(result == null || !result.ok() ? failure(result) : "The change could not be confirmed.");
                button(body, "Refresh member status", true, this::refresh);
                return;
            }
            if (action.equals("issue")) {
                String code = result.body.optString("code");
                if (code.matches("(?i)[a-f0-9]{4}(?:-[a-f0-9]{4}){7}")) showCode(account.optString("email"), code);
                else {
                    message("A password was issued but could not be displayed. Refresh the member and replace the password.");
                    button(body, "Refresh", true, this::refresh);
                }
                return;
            }
            list(cursor, action.equals("approve") ? "Exam access approved." : "Exam access revoked.");
        });
    }

    private void showCode(String email, String code) {
        screen("One-time exam password");
        LinearLayout card = card(body);
        text(card, email, 17, INK, true);
        gap(card, 12);
        text(card, code, 21, INK, true);
        gap(card, 8);
        text(card, "Share this password privately with the member. Entering it once unlocks all allowed sections for their Google-linked account.", 15, MUTED, false);
        button(card, "Copy exam password", true, () -> {
            if (!ready()) return;
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            ClipData clip = ClipData.newPlainText("One-time exam password", code);
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
            clipboard.setPrimaryClip(clip);
            message("Exam password copied.");
        });
        button(card, "Done", false, this::refresh);
    }
}
