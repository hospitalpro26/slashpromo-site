package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.InputFilter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

public class OxfordClinicalOwnerActivity extends ShortCaseScreen {
    BookEdition book() { return BookEdition.OXFORD; }
    private boolean pendingOnly = true;
    private String query = "";

    @Override protected void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
    }

    @Override void refresh() { list(""); }

    private void list(String after) {
        screen(book().title+" access");
        message("Checking owner access…");
        call(book().list(pendingOnly, query, after), null, result -> {
            JSONArray accounts = result == null ? null : result.body.optJSONArray("accounts");
            if (result == null || !result.ok() || accounts == null) {
                message(failure(result));
                OwnerUi.button(body, "Refresh", true, this::refresh);
                return;
            }
            message("");
            buildList(accounts, result.body.isNull("next") ? "" : result.body.optString("next"), !after.isEmpty());
        });
    }

    private void buildList(JSONArray accounts, String next, boolean laterPage) {
        LinearLayout filters = OwnerUi.card(body);
        OwnerUi.text(filters, book().title, 20, OwnerUi.INK, true);
        OwnerUi.text(filters, book().subtitle, 14, OwnerUi.MUTED, false);
        OwnerUi.button(filters, pendingOnly ? "Find a member and issue a code" : "Review pending requests", true, () -> {
            pendingOnly = !pendingOnly; query = ""; refresh();
        });
        if (!pendingOnly) {
            EditText search = new EditText(this);
            search.setSingleLine(true); search.setHint("Member name or email");
            search.setSaveEnabled(false);
            search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
            search.setText(query);
            OwnerUi.styleField(search); filters.addView(search);
            Button apply = OwnerUi.button(filters, "Search members", false, () -> {
                query = search.getText().toString().trim(); refresh();
            });
            search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            search.setOnEditorActionListener((v, action, event) -> {
                if (action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) { apply.performClick(); return true; }
                return false;
            });
        }
        OwnerUi.text(body, pendingOnly ? "Pending requests" : "Members", 20, OwnerUi.INK, true);
        OwnerUi.gap(body, 10);
        if (accounts.length() == 0) OwnerUi.text(body, pendingOnly ? book()==BookEdition.EXAM ? "No pending exam requests." : "No pending book requests." : "No matching members.", 15, OwnerUi.MUTED, false);
        for (int i = 0; i < accounts.length(); i++) {
            JSONObject account = accounts.optJSONObject(i);
            if (account != null && account.optString("id").matches("[0-9a-f]{32}")) member(account);
        }
        if (next.matches("[a-f0-9]{32}")) OwnerUi.button(body, "Next members", false, () -> list(next));
        if (laterPage) OwnerUi.button(body, "Back to first page", false, this::refresh);
        OwnerUi.button(body, "Refresh list", false, this::refresh);
    }

    private void member(JSONObject account) {
        String name = account.optString("name"), email = account.optString("email"), status = account.optString("status");
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, name.isEmpty() ? email : name, 18, OwnerUi.INK, true);
        if (!name.isEmpty()) OwnerUi.text(card, email, 14, OwnerUi.MUTED, false);
        OwnerUi.gap(card, 8);
        OwnerUi.text(card, status.equals("locked") ? "No code issued" :
                status.isEmpty() ? "Unavailable" : status.substring(0, 1).toUpperCase(Locale.ROOT) + status.substring(1),
                14, OwnerUi.TEAL, true);
        switch (status) {
            case "locked": case "revoked":
                OwnerUi.button(card, "Issue personal code", true, () -> change(account, "issue")); break;
            case "issued":
                OwnerUi.button(card, "Replace code", false, () -> confirm(account, "issue",
                        "Replace the current code?", "The earlier code for " + email + " will expire.")); break;
            case "pending":
                OwnerUi.button(card, book()==BookEdition.EXAM ? "Approve Exam Preparation" : "Approve book access", true, () -> change(account, "approve")); break;
        }
        if (status.equals("approved") || status.equals("pending") || status.equals("issued")) {
            OwnerUi.button(card, status.equals("pending") ? "Decline request" : "Revoke access", false, () ->
                    confirm(account, "revoke", status.equals("pending") ? "Decline this request?" : book()==BookEdition.EXAM ? "Revoke Exam Preparation access?" : "Revoke book access?",
                            email + (book()==BookEdition.EXAM ? " will need a new exam password and your approval to open Exam Preparation." : " will need a newly issued code and your approval to read the book.")));
        }
    }

    private void confirm(JSONObject account, String action, String title, String explanation) {
        if (busy) return;
        showDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(explanation)
                .setNegativeButton("Cancel", null).setPositiveButton("Confirm", (d, w) -> change(account, action)));
    }

    private void change(JSONObject account, String action) {
        if (busy) return;
        String expected = action.equals("issue") ? "issued" : action.equals("approve") ? "approved" : "revoked";
        String target = account.optString("id");
        int revision = account.optInt("revision", -1);
        screen(book().title+" access");
        message("Saving…");
        call(book().owner + "/" + action, OxfordClinicalService.changes("accountId", target, "expectedRevision", revision),
                result -> {
            if (result == null || !result.ok() || !expected.equals(result.body.optString("status"))
                    || result.body.optInt("revision", -1) != revision + 1) {
                message(result == null || !result.ok() ? failure(result) : "The change could not be confirmed.");
                OwnerUi.button(body, "Refresh member status", true, this::refresh);
                return;
            }
            String code = result.body.optString("code");
            if (action.equals("issue") && code.matches("(?i)[a-f0-9]{4}(?:-[a-f0-9]{4}){7}")) {
                showCode(account.optString("email"), code); return;
            }
            if (action.equals("issue")) {
                message("A code was issued, but could not be displayed. Refresh the member and replace the code.");
                OwnerUi.button(body, "Refresh", true, this::refresh); return;
            }
            refresh();
        });
    }

    private void showCode(String email, String code) {
        screen(book()==BookEdition.EXAM ? "One-time exam password" : "Personal book code");
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, email, 17, OwnerUi.INK, true);
        OwnerUi.gap(card, 12);
        OwnerUi.text(card, code, 21, OwnerUi.INK, true);
        OwnerUi.gap(card, 8);
        OwnerUi.text(card, "Share this code privately with the member. Once entered, their request appears under Pending requests.", 15, OwnerUi.MUTED, false);
        OwnerUi.button(card, "Copy personal code", true, () -> {
            ClipboardManager clipboard = getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            ClipData clip = ClipData.newPlainText("Personal book code", code);
            if (Build.VERSION.SDK_INT >= 24) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
            message("Personal code copied.");
        });
        OwnerUi.button(card, "Done", false, this::refresh);
    }
}
