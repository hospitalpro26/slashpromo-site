package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A focused owner workspace. Every administrative request still requires server authorization. */
public final class OwnerCentreActivity extends Activity {
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private AccountClient client;
    private LinearLayout body, memberList, policyCard;
    private TextView status, memberResultCount;
    private MessageCentre messages;
    private JSONObject counts;
    private JSONArray recent = new JSONArray();
    private String page = "overview", memberFilter = "All", memberQuery = "", ownerSession = "";
    private boolean ownerVerified, loading, mutating, policyLoading, memberNeedsRefresh;
    private Boolean screenshotsAllowed;
    private int generation;
    private long lastUpdated;
    private View refresh;
    private AlertDialog confirmation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        client = new AccountClient(this);
        if (state != null) {
            String saved = state.getString("owner.page", "overview");
            if (saved.equals("members") || saved.equals("settings") || saved.equals("capture") || saved.equals("registration") || saved.equals("smart-monitor")) page = saved;
        }
        refreshOwner();
    }

    @Override protected void onResume() {
        super.onResume();
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        if (client != null && !ownerVerified && !loading) refreshOwner();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("owner.page", page);
        super.onSaveInstanceState(state);
    }

    @Override protected void onStop() {
        generation++;
        loading = false;
        clearOwnerData();
        if (messages != null) { messages.close(); messages = null; }
        if (confirmation != null) { confirmation.dismiss(); confirmation = null; }
        if (body != null) body.removeAllViews();
        super.onStop();
    }

    @Override protected void onDestroy() {
        generation++;
        if (messages != null) messages.close();
        if (confirmation != null) confirmation.dismiss();
        worker.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (mutating) {
            android.widget.Toast.makeText(this, "Please wait for the change to finish.", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        if (messages != null && messages.onBackPressed()) return;
        if (page.equals("capture") && ownerVerified) { showPage("settings"); return; }
        if (!page.equals("overview") && ownerVerified) showPage("overview");
        else finish();
    }

    private int dp(int value) { return OwnerUi.dp(this, value); }

    private boolean alive(int version) {
        return !isFinishing() && !isDestroyed() && version == generation;
    }

    private void clearOwnerData() {
        ownerVerified = false;
        ownerSession = "";
        counts = null;
        recent = new JSONArray();
        screenshotsAllowed = null;
        mutating = false;
        policyLoading = false;
        memberNeedsRefresh = false;
        memberList = null;
        policyCard = null;
    }

    private boolean ownerReady() {
        if (!ownerVerified || ownerSession.isEmpty() || !ownerSession.equals(client.session())) {
            accessUnavailable("Your sign-in changed. Recheck owner access to continue.");
            return false;
        }
        return true;
    }

    private void accessUnavailable(String explanation) {
        clearOwnerData();
        memberQuery = "";
        loading = false;
        shell("Owner Centre", "Your private app workspace");
        LinearLayout card = OwnerUi.card(body);
        OwnerUi.text(card, "Owner access required", 21, OwnerUi.INK, true);
        OwnerUi.gap(card, 10);
        OwnerUi.text(card, explanation, 15, OwnerUi.MUTED, false);
        OwnerUi.button(card, "Recheck owner access", true, this::refreshOwner).setTag("owner-retry");
        OwnerUi.button(card, "Back to account", false, this::finish);
    }

    private void shell(String title, String subtitle) {
        generation++;
        policyLoading = false;
        if (messages != null) { messages.close(); messages = null; }
        if (confirmation != null) { confirmation.dismiss(); confirmation = null; }
        memberList = null;
        policyCard = null;
        LinearLayout root = OwnerUi.column(this);
        root.setBackgroundColor(OwnerUi.BACKGROUND);
        root.setSaveFromParentEnabled(false);
        LinearLayout toolbar = OwnerUi.row(this);
        toolbar.setBackgroundColor(OwnerUi.WHITE);
        toolbar.setPadding(dp(8), dp(4), dp(8), dp(4));
        View back = OwnerUi.iconButton(this, "back", page.equals("overview") ? "Back to account" : "Back", this::onBackPressed);
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout brand = OwnerUi.column(this);
        OwnerUi.text(brand, "Slashview", 17, OwnerUi.INK, true);
        TextView brandHint = OwnerUi.text(brand, "OWNER WORKSPACE", 9, OwnerUi.MUTED, true);
        brandHint.setLetterSpacing(0.12f);
        toolbar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        refresh = OwnerUi.iconButton(this, "refresh", "Refresh owner workspace", () -> {
            if (!loading && !mutating) {
                if (messages != null) messages.refresh();
                else refreshOwner();
            }
        });
        refresh.setEnabled(!loading && !mutating);
        toolbar.addView(refresh, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        body = OwnerUi.column(this);
        body.setPadding(dp(20), dp(24), dp(20), dp(28));
        body.setSaveFromParentEnabled(false);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        OwnerUi.text(body, title, 28, OwnerUi.INK, true);
        OwnerUi.gap(body, 7);
        OwnerUi.text(body, subtitle, 14, OwnerUi.MUTED, false);
        OwnerUi.gap(body, 20);
        status = OwnerUi.text(this, "", 14, OwnerUi.INK, false);
        status.setBackgroundColor(OwnerUi.PALE_AMBER);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        status.setVisibility(View.GONE);
        root.addView(status, 1, new LinearLayout.LayoutParams(-1, -2));
        final TextView pageStatus = status;
        pageStatus.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                pageStatus.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
                pageStatus.setPadding(dp(20), dp(12), dp(20), dp(12));
            }
            public void afterTextChanged(Editable s) { }
        });
        setContentView(root);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
    }

    private void refreshOwner() {
        if (loading || mutating) return;
        loading = true;
        clearOwnerData();
        shell("Owner Centre", "Your private app workspace");
        LinearLayout loadingCard = OwnerUi.card(body);
        OwnerUi.text(loadingCard, "Checking owner access…", 20, OwnerUi.INK, true);
        OwnerUi.gap(loadingCard, 10);
        OwnerUi.text(loadingCard, "Loading the latest member activity and controls.", 14, OwnerUi.MUTED, false);
        final int version = generation;
        final String token = client.session();
        worker.execute(() -> {
            AccountClient.Result response = null;
            try {
                if (!token.isEmpty() && token.equals(client.session())) response = client.request("/v1/owner/summary", null, token);
            } catch (Exception ignored) { }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!alive(version)) return;
                loading = false;
                if (!token.equals(client.session())) {
                    accessUnavailable("Your sign-in changed. Recheck owner access to continue.");
                } else if (token.isEmpty()) {
                    accessUnavailable("Sign in to your owner account from the account screen.");
                } else if (result == null) {
                    accessUnavailable("Could not connect. Check your internet connection, then try again.");
                } else if (!result.ok() || result.body.optJSONObject("counts") == null || result.body.optJSONArray("recent") == null) {
                    if (result.status == 401) client.clearSession();
                    accessUnavailable(result.status == 401 ? "Your session ended. Sign in again from the account screen."
                            : result.status == 403 ? "This account does not currently have owner access."
                            : "The member overview could not be loaded. Please retry.");
                } else {
                    ownerSession = token;
                    ownerVerified = true;
                    counts = result.body.optJSONObject("counts");
                    recent = result.body.optJSONArray("recent");
                    lastUpdated = System.currentTimeMillis();
                    showPage(page);
                }
            });
        });
    }

    private void showPage(String next) {
        if (!ownerReady()) return;
        page = next;
        switch (next) {
            case "members": showMembers(); break;
            case "messages":
            case "notifications":
                boolean notifications = next.equals("notifications");
                shell(notifications ? "Notifications" : "Messages", notifications
                        ? "Keep your members informed." : "Member conversations, together in one inbox.");
                messages = new MessageCentre(this, body, status, client, worker, notifications, true, this::accessUnavailable);
                messages.open();
                break;
            case "settings": showSettings(); break;
            case "capture":
                shell("Member screenshots", "Allow individual members to capture ordinary study screens. Changes also affect screen recording.");
                new ScreenshotDirectory();
                break;
            case "smart-monitor": showSmartMonitorPolicy(); break;
            case "registration": showRegistration(); break;
            default: page = "overview"; showOverview();
        }
    }

    private void openControl(String destination, String seenKey) {
        if (!ownerReady()) return;
        if (seenKey != null) getSharedPreferences("owner_controls", MODE_PRIVATE).edit().putBoolean(seenKey, true).apply();
        if (destination.equals("mlc")) startActivity(new Intent(this, MlcOwnerActivity.class));
        else if (destination.equals("dictionary-requests")) startActivity(new Intent(this, OwnerDictionaryActivity.class));
        else if (destination.equals("insights") || destination.equals("directory"))
            startActivity(new Intent(this, OwnerInsightsActivity.class).putExtra("directory", destination.equals("directory")));
        else if (destination.equals("short-cases")) startActivity(new Intent(this, ShortCaseOwnerActivity.class));
        else if (destination.equals("long-cases")) startActivity(new Intent(this, LongCaseOwnerActivity.class));
        else if (destination.equals("exam-preparation")) startActivity(new Intent(this, ExamOwnerActivity.class));
        else if (destination.equals("toacs-tips")) startActivity(new Intent(this, TipsOwnerActivity.class));
        else if (destination.equals("davidson-24")) startActivity(new Intent(this, DavidsonOwnerActivity.class));
        else if (destination.equals("cmdt-2026")) startActivity(new Intent(this, CmdtOwnerActivity.class));
        else if (destination.equals("oxford-clinical")) startActivity(new Intent(this, OxfordClinicalOwnerActivity.class));
        else showPage(destination);
    }

    private void showOverview() {
        shell("Owner Centre", "Manage your members, communication and app.");
        int pending = counts.optInt("pending");
        LinearLayout attention = OwnerUi.column(this);
        attention.setPadding(dp(20), dp(18), dp(20), dp(18));
        OwnerUi.clickable(attention, OwnerUi.NAVY, 20, 0, () -> {
            memberFilter = "Pending";
            memberQuery = "";
            showPage("members");
        });
        attention.setTag("owner-pending");
        LinearLayout attentionTop = OwnerUi.row(this);
        TextView eyebrow = OwnerUi.text(this, "MEMBER ACTIVITY", 10, 0xffb9d8e7, true);
        eyebrow.setLetterSpacing(0.12f);
        attentionTop.addView(eyebrow, new LinearLayout.LayoutParams(0, -2, 1));
        attentionTop.addView(OwnerUi.badge(this, "OWNER", 0xffc3f2e2, 0xff234960));
        attention.addView(attentionTop);
        OwnerUi.gap(attention, 14);
        OwnerUi.text(attention, pending == 0 ? "No pending registrations" : pending + " pending registration" + (pending == 1 ? "" : "s"), 22, OwnerUi.WHITE, true);
        OwnerUi.gap(attention, 8);
        OwnerUi.text(attention, "Review recent requests and approve new members.", 13, 0xffd0dfea, false);
        OwnerUi.gap(attention, 16);
        OwnerUi.text(attention, "Review registrations  →", 14, 0xffa7eed8, true);
        body.addView(attention, new LinearLayout.LayoutParams(-1, -2));
        OwnerUi.gap(body, 12);
        boolean compact = getResources().getConfiguration().fontScale > 1.2f || getResources().getConfiguration().screenWidthDp < 360;
        LinearLayout metrics = compact ? OwnerUi.column(this) : OwnerUi.row(this);
        metric(metrics, "Registered", counts.optInt("total"), !compact, 0);
        metric(metrics, "Free trials", counts.optInt("trial"), !compact, 1);
        metric(metrics, "Paid", counts.optInt("paid"), !compact, 2);
        body.addView(metrics, new LinearLayout.LayoutParams(-1, -2));
        OwnerUi.gap(body, 24);
        OwnerUi.text(body, "Your workspaces", 18, OwnerUi.INK, true);
        OwnerUi.gap(body, 12);
        destination(body, "insights", "Analytics & Insights", "All members, app activity and study progress", "members", OwnerUi.BLUE, OwnerUi.PALE_BLUE, "member_insights", false);
        destination(body, "dictionary-requests", "Dictionary requests", "Missing terms", "messages", OwnerUi.TEAL, OwnerUi.MINT, "dictionary_requests_v1", false);
        if (compact) {
            destination(body, "members", "Members", "Registrations & authorized devices", "members", OwnerUi.TEAL, OwnerUi.MINT, null, false);
            destination(body, "mlc", "MLC authorizations", "Doctors, hospitals, stamps & signatures", "mlc", OwnerUi.BLUE, OwnerUi.PALE_BLUE, "mlc_hospital_authorizations", false);
            destination(body, "messages", "Messages", "Support inbox & member conversations", "messages", OwnerUi.BLUE, OwnerUi.PALE_BLUE, null, false);
            destination(body, "notifications", "Notifications", "Updates for one member or everyone", "notifications", OwnerUi.AMBER, OwnerUi.PALE_AMBER, "member_notifications", false);
        } else {
            LinearLayout first = OwnerUi.row(this);
            first.setGravity(Gravity.TOP);
            destination(first, "members", "Members", "Registrations & devices", "members", OwnerUi.TEAL, OwnerUi.MINT, null, true);
            destination(first, "mlc", "MLC access", "Hospitals & signatures", "mlc", OwnerUi.BLUE, OwnerUi.PALE_BLUE, "mlc_hospital_authorizations", true);
            body.addView(first, new LinearLayout.LayoutParams(-1, -2));
            LinearLayout second = OwnerUi.row(this);
            second.setGravity(Gravity.TOP);
            destination(second, "messages", "Messages", "Your support inbox", "messages", OwnerUi.BLUE, OwnerUi.PALE_BLUE, null, true);
            destination(second, "notifications", "Notifications", "Member announcements", "notifications", OwnerUi.AMBER, OwnerUi.PALE_AMBER, "member_notifications", true);
            body.addView(second, new LinearLayout.LayoutParams(-1, -2));
        }
        destination(body, "registration", "Registration", "Email and Google sign-up options", "members", OwnerUi.TEAL, OwnerUi.MINT, "registration_options", false);
        destination(body, "exam-preparation", "Exam Preparation access", "Mandatory registration, one-time passwords and approvals", "shield", OwnerUi.TEAL, OwnerUi.MINT, null, false);
        destination(body, "toacs-tips", "TOACS at Your Tips", "One-time codes and approvals for all systems", "book", OwnerUi.TEAL, OwnerUi.MINT, null, false);
        destination(body, "short-cases", "Short Cases", "Book codes and approvals", "book", OwnerUi.TEAL, OwnerUi.MINT, "short_cases_book", false);
        destination(body, "long-cases", "Long Cases", "Separate book codes and approvals", "book", OwnerUi.TEAL, OwnerUi.MINT, "long_cases_book", false);
        destination(body, "davidson-24", "Davidson’s Medicine", "Personal codes and book approvals", "book", OwnerUi.TEAL, OwnerUi.MINT, "davidson_24_book", false);
        destination(body, "cmdt-2026", "CMDT 2026", "Personal codes and book approvals", "book", OwnerUi.TEAL, OwnerUi.MINT, "cmdt_2026_book", false);
        destination(body, "oxford-clinical", "Oxford Clinical Medicine", "Personal codes and book approvals", "book", OwnerUi.TEAL, OwnerUi.MINT, "oxford_clinical_book", false);
        destination(body, "smart-monitor", "Smart Monitor (Beta)", "Enable the offline research demo", "shield", OwnerUi.TEAL, OwnerUi.MINT, "smart_monitor_beta", false);
        destination(body, "settings", "App privacy", "Screenshots · Defaults & member exceptions", "shield", OwnerUi.TEAL, OwnerUi.MINT, "screenshot_members", false);
        OwnerUi.gap(body, 8);
        OwnerUi.text(body, "Updated " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(lastUpdated)), 12, OwnerUi.MUTED, false);
    }

    private void metric(LinearLayout parent, String name, int value, boolean horizontal, int position) {
        LinearLayout card = horizontal ? OwnerUi.column(this) : OwnerUi.row(this);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackground(OwnerUi.background(this, OwnerUi.WHITE, 15, OwnerUi.BORDER));
        TextView number = OwnerUi.text(this, String.valueOf(value), 25, OwnerUi.INK, true);
        TextView label = OwnerUi.text(this, name, 12, OwnerUi.MUTED, false);
        if (horizontal) { card.addView(number); OwnerUi.gap(card, 6); card.addView(label); }
        else { card.addView(label, new LinearLayout.LayoutParams(0, -2, 1)); card.addView(number); }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(horizontal ? 0 : -1, -2, horizontal ? 1 : 0);
        if (horizontal && position > 0) params.setMarginStart(dp(8));
        if (!horizontal) params.bottomMargin = dp(8);
        parent.addView(card, params);
    }

    private void destination(LinearLayout parent, String key, String title, String description,
                             String iconName, int accent, int fill, String seenKey, boolean tile) {
        LinearLayout card = tile ? OwnerUi.column(this) : OwnerUi.row(this);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setMinimumHeight(dp(tile ? 148 : 88));
        OwnerUi.clickable(card, OwnerUi.WHITE, 17, OwnerUi.BORDER, () -> openControl(key, seenKey));
        card.setTag("owner-" + key);
        boolean isNew = seenKey != null && !getSharedPreferences("owner_controls", MODE_PRIVATE).getBoolean(seenKey, false);
        LinearLayout iconRow = OwnerUi.row(this);
        iconRow.addView(OwnerUi.icon(this, iconName, accent, fill), new LinearLayout.LayoutParams(dp(38), dp(38)));
        if (tile) {
            View space = new View(this); iconRow.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
            if (isNew) iconRow.addView(OwnerUi.badge(this, "NEW", OwnerUi.TEAL, OwnerUi.MINT));
            card.addView(iconRow, new LinearLayout.LayoutParams(-1, -2));
            OwnerUi.gap(card, 14);
            OwnerUi.text(card, title, 17, OwnerUi.INK, true);
            OwnerUi.gap(card, 6);
            OwnerUi.text(card, description, 12, OwnerUi.MUTED, false);
        } else {
            card.addView(iconRow);
            LinearLayout wording = OwnerUi.column(this);
            LinearLayout.LayoutParams wordingParams = new LinearLayout.LayoutParams(0, -2, 1);
            wordingParams.setMarginStart(dp(13));
            OwnerUi.text(wording, title, 16, OwnerUi.INK, true);
            OwnerUi.gap(wording, 5);
            OwnerUi.text(wording, description, 12, OwnerUi.MUTED, false);
            card.addView(wording, wordingParams);
            if (isNew) card.addView(OwnerUi.badge(this, "NEW", OwnerUi.TEAL, OwnerUi.MINT));
            else card.addView(OwnerUi.icon(this, "chevron", OwnerUi.MUTED, OwnerUi.WHITE), new LinearLayout.LayoutParams(dp(22), dp(28)));
        }
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(tile ? 0 : -1, -2, tile ? 1 : 0);
        params.bottomMargin = dp(12);
        if (tile && parent.getChildCount() > 0) params.setMarginStart(dp(12));
        parent.addView(card, params);
    }

    private void showMembers() {
        shell("Members", "Review registrations and manage authorized devices.");
        LinearLayout searchCard = OwnerUi.card(body);
        OwnerUi.text(searchCard, "Recent members", 18, OwnerUi.INK, true);
        OwnerUi.gap(searchCard, 6);
        OwnerUi.text(searchCard, "The latest " + recent.length() + " registrations. Search and filters apply to this list.", 13, OwnerUi.MUTED, false);
        if (counts.optInt("total") > recent.length()) {
            OwnerUi.gap(searchCard, 5);
            OwnerUi.text(searchCard, "This list shows up to 50 recent accounts. Find earlier registrations in Analytics & Insights.", 12, OwnerUi.MUTED, false);
            OwnerUi.button(searchCard, "View all members", false, () -> openControl("directory", "member_insights"));
        }
        EditText search = new EditText(this);
        search.setTag("owner-member-search");
        search.setHint("Search recent members by name");
        search.setContentDescription("Search recent members by name");
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) search.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        OwnerUi.styleField(search);
        search.setText(memberQuery);
        searchCard.addView(search);
        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout filters = OwnerUi.row(this);
        for (String filter : new String[]{"All", "Pending", "Approved", "Unverified"}) {
            Button chip = new Button(this);
            chip.setText(filter);
            chip.setAllCaps(false);
            chip.setTextSize(13);
            chip.setMinHeight(dp(48));
            chip.setMinimumHeight(dp(48));
            chip.setMinWidth(0);
            chip.setMinimumWidth(0);
            chip.setStateListAnimator(null);
            chip.setPadding(dp(14), dp(10), dp(14), dp(10));
            chip.setBackgroundTintList(null);
            boolean selected = filter.equals(memberFilter);
            chip.setSelected(selected);
            chip.setTextColor(selected ? OwnerUi.WHITE : OwnerUi.MUTED);
            OwnerUi.clickable(chip, selected ? OwnerUi.NAVY : OwnerUi.BACKGROUND, 11, 0, () -> {
                memberFilter = filter;
                for (int i = 0; i < filters.getChildCount(); i++) {
                    Button other = (Button) filters.getChildAt(i);
                    boolean active = other == chip;
                    other.setSelected(active);
                    other.setTextColor(active ? OwnerUi.WHITE : OwnerUi.MUTED);
                    other.setBackground(OwnerUi.background(this, active ? OwnerUi.NAVY : OwnerUi.BACKGROUND, 11, 0));
                }
                renderMembers();
            });
            chip.setTag("owner-filter-" + filter.toLowerCase(Locale.ROOT));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(dp(6));
            filters.addView(chip, params);
        }
        filterScroll.addView(filters);
        searchCard.addView(filterScroll);
        memberResultCount = OwnerUi.text(body, "", 12, OwnerUi.MUTED, false);
        OwnerUi.gap(body, 10);
        memberList = OwnerUi.column(this);
        body.addView(memberList, new LinearLayout.LayoutParams(-1, -2));
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { memberQuery = s.toString(); renderMembers(); }
            public void afterTextChanged(Editable s) { }
        });
        renderMembers();
    }

    private void renderMembers() {
        if (memberList == null) return;
        memberList.removeAllViews();
        String query = memberQuery.trim().toLowerCase(Locale.ROOT);
        int shown = 0;
        for (int i = 0; i < recent.length(); i++) {
            JSONObject member = recent.optJSONObject(i);
            if (member == null) continue;
            String state = member.optString("status");
            boolean verified = member.optInt("verified") == 1;
            boolean manual = member.optInt("manual_request") == 1;
            if (!member.optString("name").toLowerCase(Locale.ROOT).contains(query)) continue;
            if (memberFilter.equals("Pending") && !state.equals("pending")) continue;
            if (memberFilter.equals("Approved") && !state.equals("approved")) continue;
            if (memberFilter.equals("Unverified") && verified) continue;
            shown++;
            LinearLayout card = OwnerUi.card(memberList);
            String name = member.optString("name", "Member");
            OwnerUi.text(card, name, 17, OwnerUi.INK, true);
            OwnerUi.gap(card, 9);
            LinearLayout badges = OwnerUi.row(this);
            String displayState = member.optBoolean("self") ? "Your account" : state.equals("pending") ? "Pending" : state.equals("approved") ? "Approved" : state;
            badges.addView(OwnerUi.badge(this, displayState, state.equals("pending") ? OwnerUi.AMBER : OwnerUi.TEAL, state.equals("pending") ? OwnerUi.PALE_AMBER : OwnerUi.MINT));
            if (!verified) {
                TextView unverified = OwnerUi.badge(this, manual ? "Manual registration" : "Email unverified", OwnerUi.MUTED, OwnerUi.BACKGROUND);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2); params.setMarginStart(dp(8));
                badges.addView(unverified, params);
            }
            card.addView(badges);
            if (!member.isNull("trial_until") && !member.optString("trial_until").isEmpty()) {
                OwnerUi.gap(card, 10); OwnerUi.text(card, "Trial ends  " + displayDate(member.optString("trial_until")), 13, OwnerUi.MUTED, false);
            }
            if (!member.isNull("paid_until") && !member.optString("paid_until").isEmpty()) {
                OwnerUi.gap(card, 6); OwnerUi.text(card, "Paid until  " + displayDate(member.optString("paid_until")), 13, OwnerUi.MUTED, false);
            }
            if (!verified && !manual && state.equals("pending")) {
                OwnerUi.gap(card, 10); OwnerUi.text(card, "Waiting for email verification before approval.", 13, OwnerUi.MUTED, false);
            } else if ((verified || manual) && !member.optBoolean("self") && (state.equals("pending") || state.equals("approved"))) {
                boolean approve = state.equals("pending");
                Button action = OwnerUi.button(card, approve ? "Approve & start trial" : "Reset authorized devices", approve, () -> confirmMember(member, approve));
                action.setTag("owner-" + (approve ? "approve-" : "reset-") + member.optString("id"));
                action.setEnabled(!mutating && !memberNeedsRefresh);
            }
        }
        memberResultCount.setText(shown + (shown == 1 ? " recent member" : " recent members") + " shown");
        if (shown == 0) {
            LinearLayout empty = OwnerUi.card(memberList);
            OwnerUi.text(empty, "No matches in recent members", 18, OwnerUi.INK, true);
            OwnerUi.gap(empty, 8);
            OwnerUi.text(empty, "Try another name or choose a different filter.", 14, OwnerUi.MUTED, false);
        }
    }

    private static String displayDate(String date) {
        try {
            java.text.SimpleDateFormat source = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            source.setLenient(false);
            Date value = source.parse(date.length() >= 10 ? date.substring(0, 10) : date);
            return DateFormat.getDateInstance(DateFormat.MEDIUM).format(value);
        } catch (Exception ignored) { return date; }
    }

    private void confirmMember(JSONObject member, boolean approve) {
        if (!ownerReady() || mutating || memberNeedsRefresh) return;
        String name = member.optString("name");
        final int version = generation;
        confirmation = new AlertDialog.Builder(this)
                .setTitle(approve ? "Approve member?" : "Reset authorized devices?")
                .setMessage(approve ? "Start a three-month trial for " + name + "?"
                        : "Sign " + name + " out on all devices and free their device slots?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(approve ? "Approve member" : "Reset devices", (dialog, which) -> {
                    if (alive(version)) updateMember(member.optString("id"), approve);
                }).create();
        confirmation.show();
        ScreenshotPolicy.protectPrivateWindow(this, confirmation.getWindow());
    }

    private void updateMember(String id, boolean approve) {
        if (!ownerReady() || mutating || memberNeedsRefresh) return;
        mutating = true;
        refresh.setEnabled(false);
        status.setText(approve ? "Approving member…" : "Resetting authorized devices…");
        renderMembers();
        final int version = generation;
        final String token = ownerSession;
        worker.execute(() -> {
            AccountClient.Result response = null;
            try { if (token.equals(client.session())) response = client.request(approve ? "/v1/owner/approve" : "/v1/owner/devices/reset", json("id", id), token); }
            catch (Exception ignored) { }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!alive(version)) return;
                mutating = false;
                if (!token.equals(client.session())) { accessUnavailable("Your sign-in changed. Recheck owner access to continue."); return; }
                if (result != null && (result.status == 401 || result.status == 403)) { accessUnavailable("Owner access could not be confirmed. Recheck your account."); return; }
                if (result != null && result.ok()) {
                    android.widget.Toast.makeText(this, approve ? "Member approved" : "Authorized devices reset", android.widget.Toast.LENGTH_SHORT).show();
                    refreshOwner();
                } else {
                    status.setText(result == null ? "The result could not be confirmed. Refresh members before trying again."
                            : result.body.optString("error", "The change could not be completed. Refresh and try again."));
                    refresh.setEnabled(true);
                    // A lost response may have followed a successful mutation. Re-read before another change.
                    memberNeedsRefresh = result == null;
                    renderMembers();
                }
            });
        });
    }

    private void showSettings() {
        shell("App privacy", "Choose how screenshots work in the study app.");
        policyCard = OwnerUi.card(body);
        OwnerUi.text(policyCard, "Screenshots & screen recording", 20, OwnerUi.INK, true);
        OwnerUi.gap(policyCard, 10);
        OwnerUi.text(policyCard, "Checking the current setting…", 14, OwnerUi.MUTED, false);
        LinearLayout access = OwnerUi.card(body);
        OwnerUi.text(access, "Member exceptions", 18, OwnerUi.INK, true);
        OwnerUi.gap(access, 7);
        OwnerUi.text(access, "Let specific members take screenshots while the global default is off. Remove an exception to follow the default again.", 14, OwnerUi.MUTED, false);
        OwnerUi.button(access, "Manage member screenshots", false, () -> {
            if (!mutating) showPage("capture");
        }).setTag("owner-capture-members");
        LinearLayout note = OwnerUi.card(body);
        OwnerUi.text(note, "Private areas stay protected", 16, OwnerUi.INK, true);
        OwnerUi.gap(note, 8);
        OwnerUi.text(note, "Owner screens, sign-in, personal space and MLC records stay protected. Updated devices keep the last synced setting offline. Changes take effect when they next connect.", 14, OwnerUi.MUTED, false);
        requestPolicy(null);
    }

    private void renderPolicy() {
        if (policyCard == null) return;
        policyCard.removeAllViews();
        OwnerUi.text(policyCard, "Screenshots & screen recording", 20, OwnerUi.INK, true);
        OwnerUi.gap(policyCard, 12);
        if (screenshotsAllowed == null) {
            OwnerUi.text(policyCard, "Current setting unavailable", 16, OwnerUi.MUTED, true);
            OwnerUi.button(policyCard, "Retry setting", false, () -> requestPolicy(null));
            return;
        }
        policyCard.addView(OwnerUi.badge(this, screenshotsAllowed ? "ALLOWED" : "BLOCKED", screenshotsAllowed ? OwnerUi.TEAL : OwnerUi.AMBER, screenshotsAllowed ? OwnerUi.MINT : OwnerUi.PALE_AMBER));
        OwnerUi.gap(policyCard, 12);
        OwnerUi.text(policyCard, screenshotsAllowed ? "Default is on for ordinary study screens." : "Default is off. Members with an exception can still capture study screens.", 14, OwnerUi.MUTED, false);
        Button change = OwnerUi.button(policyCard, screenshotsAllowed ? "Block screenshots" : "Allow screenshots", true, () -> {
            if (!ownerReady() || mutating || screenshotsAllowed == null) return;
            final boolean next = !screenshotsAllowed;
            final int version = generation;
            confirmation = new AlertDialog.Builder(this)
                    .setTitle(next ? "Allow screenshots?" : "Block screenshots?")
                    .setMessage("This changes the default for screenshots and screen recording at the next online sync. Individual exceptions stay in place. Private screens stay protected.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(next ? "Allow screenshots" : "Block screenshots", (dialog, which) -> {
                        if (alive(version)) requestPolicy(next);
                    }).create();
            confirmation.show();
            ScreenshotPolicy.protectPrivateWindow(this, confirmation.getWindow());
        });
        change.setTag("owner-policy-change");
        change.setEnabled(!mutating);
    }

    /** Search the entire approved directory, independently of the recent-members preview. */
    private final class ScreenshotDirectory {
        private final java.util.ArrayDeque<String> pages=new java.util.ArrayDeque<>();
        private final LinearLayout results;
        private final EditText field;
        private final Button search, filter;
        private final String session=ownerSession;
        private final int screen=generation;
        private String query="", after="";
        private boolean only, busy, global;

        ScreenshotDirectory(){
            LinearLayout panel=OwnerUi.card(body);
            OwnerUi.label(panel,"APPROVED MEMBERS");
            field=new EditText(OwnerCentreActivity.this);
            OwnerUi.styleField(field);
            field.setTag("capture-query");
            field.setHint("Search by name or email");
            field.setContentDescription("Search approved members by name or email");
            field.setSingleLine(true);
            field.setSaveEnabled(false);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(120)});
            field.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
            panel.addView(field);
            field.setOnEditorActionListener((view,action,event)->{ submit(false);return true; });
            search=OwnerUi.button(panel,"Search members",true,()->submit(false));
            search.setTag("capture-search");
            filter=OwnerUi.button(panel,"Show exceptions only",false,()->submit(true));
            filter.setTag("capture-filter");
            results=OwnerUi.column(OwnerCentreActivity.this);
            body.addView(results,new LinearLayout.LayoutParams(-1,-2));
            load("");
        }
        private void submit(boolean toggle){
            if(busy || !alive(screen))return;
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(),0);
            if(toggle)only=!only;
            filter.setText(only?"Show all approved members":"Show exceptions only");
            query=field.getText().toString().trim();
            after="";pages.clear();load("");
        }
        private void lock(boolean saving){
            busy=true;mutating=saving;
            refresh.setEnabled(false);search.setEnabled(false);filter.setEnabled(false);field.setEnabled(false);
            results.removeAllViews();
            OwnerUi.text(results,saving?"Saving this member’s permission…":"Checking permissions…",15,OwnerUi.MUTED,false);
        }
        private void run(String route,JSONObject data,boolean saving,java.util.function.Consumer<JSONObject> complete){
            if(busy || !alive(screen) || !ownerReady())return;
            lock(saving);
            worker.execute(()->{
                AccountClient.Result response=null;
                try{if(session.equals(client.session()))response=client.request(route,data,session);}
                catch(Exception unavailable){ /* Confirmed results only. */ }
                AccountClient.Result result=response;
                runOnUiThread(()->{
                    if(!alive(screen))return;
                    busy=false;mutating=false;
                    if(!session.equals(client.session()) || (result!=null && (result.status==401||result.status==403))){
                        accessUnavailable("Recheck your owner sign-in to manage screenshots.");return;
                    }
                    refresh.setEnabled(true);search.setEnabled(true);filter.setEnabled(true);field.setEnabled(true);
                    results.removeAllViews();
                    complete.accept(result!=null&&result.ok()?result.body:null);
                });
            });
        }
        private void retry(String message){
            LinearLayout panel=OwnerUi.card(results);
            OwnerUi.text(panel,message,15,OwnerUi.MUTED,false);
            OwnerUi.button(panel,"Reload permissions",false,()->load("")).setTag("capture-retry");
        }
        private void load(String notice){
            status.setText(notice);
            JSONObject data=json("query",query);
            try{data.put("allowedOnly",only).put("after",after);}catch(Exception e){throw new IllegalStateException(e);}
            run(ScreenshotPolicy.DIRECTORY,data,false,response->{
                JSONArray members=response==null?null:response.optJSONArray("members");
                if(members==null || !(response.opt("allowScreenshots") instanceof Boolean)){
                    retry("Could not load member permissions. Check your connection and retry.");return;
                }
                global=response.optBoolean("allowScreenshots");
                String next=response.optString("next","");
                OwnerUi.text(results,global?"Default is ON. Exceptions will also allow capture when you turn it off."
                        :"Default is OFF. Only members with an exception can capture study screens.",14,OwnerUi.MUTED,false);
                OwnerUi.gap(results,12);
                if(!pages.isEmpty())OwnerUi.button(results,"Previous page",false,()->{
                    if(!busy){after=pages.pop();load("");}
                });
                if(members.length()==0)OwnerUi.text(OwnerUi.card(results),only?"No matching exceptions.":"No matching approved members.",15,OwnerUi.MUTED,false);
                for(int i=0;i<members.length();i++){
                    JSONObject item=members.optJSONObject(i);
                    if(item!=null && item.optString("id").matches("[0-9a-f]{32}") && item.opt("allowed") instanceof Boolean)row(item);
                }
                if(next.matches("[a-f0-9]{32}"))OwnerUi.button(results,"Next page",false,()->{
                    if(!busy){pages.push(after);after=next;load("");}
                }).setTag("capture-next");
                if(!notice.isEmpty())status.setText(notice);
            });
        }
        private void row(JSONObject item){
            boolean allowed=item.optBoolean("allowed");
            LinearLayout panel=OwnerUi.card(results);
            OwnerUi.text(panel,item.optString("name","Member")+(item.optBoolean("self")?"  ·  You":""),17,OwnerUi.NAVY,true);
            OwnerUi.gap(panel,4);
            OwnerUi.text(panel,item.optString("email"),14,OwnerUi.MUTED,false);
            OwnerUi.gap(panel,9);
            panel.addView(OwnerUi.badge(OwnerCentreActivity.this,allowed?"ALLOWED BY OWNER":global?"DEFAULT · ALLOWED":"DEFAULT · BLOCKED",
                    allowed||global?OwnerUi.TEAL:OwnerUi.AMBER,allowed||global?OwnerUi.MINT:OwnerUi.PALE_AMBER));
            OwnerUi.button(panel,allowed?"Remove exception":global?"Always allow screenshots":"Allow screenshots",!allowed,
                    ()->confirm(item,!allowed)).setTag("capture-"+item.optString("id"));
        }
        private void confirm(JSONObject item,boolean grant){
            if(busy || !alive(screen) || !ownerReady())return;
            String who=item.optString("name")+"\n"+item.optString("email");
            String detail=grant?"Allow screenshots and screen recording on this member’s ordinary study screens even when the global setting is off?"
                    :"Return this member to the global setting? "+(global?"Screenshots will still be allowed while the default is on.":"Screenshots will be blocked after sync.");
            confirmation=new AlertDialog.Builder(OwnerCentreActivity.this)
                    .setTitle(grant?"Allow this member?":"Remove exception?")
                    .setMessage(who+"\n\n"+detail+"\n\nApplies after the next online sync on their updated devices. Private screens stay protected.")
                    .setNegativeButton("Cancel",null)
                    .setPositiveButton(grant?"Allow screenshots":"Remove exception",(dialog,which)->save(item,grant)).create();
            ScreenshotPolicy.protectPrivateWindow(OwnerCentreActivity.this,confirmation.getWindow());
            confirmation.show();
        }
        private void save(JSONObject item,boolean grant){
            String id=item.optString("id");
            JSONObject data=json("id",id);
            try{data.put("allowed",grant);}catch(Exception e){throw new IllegalStateException(e);}
            run(ScreenshotPolicy.CHANGE,data,true,response->{
                if(response==null || !id.equals(response.optString("id")) || !(response.opt("allowed") instanceof Boolean)
                        || response.optBoolean("allowed")!=grant){
                    retry("Could not confirm the change. Reload to check this member’s permission.");return;
                }
                if(response.optBoolean("self"))ScreenshotPolicy.saveMember(OwnerCentreActivity.this,grant);
                load(grant?"Screenshot exception saved.":"Exception removed. The global setting applies.");
            });
        }
    }

    private void showSmartMonitorPolicy() {
        shell("Smart Monitor (Beta)", "Control access to the simulated research dashboard.");
        LinearLayout card = OwnerUi.card(body);
        android.widget.Switch toggle = monitorSwitch(card, "Enable the demo for active members", "owner-smart-monitor-switch");
        android.widget.Switch lab = monitorSwitch(card, "Signal Quality Lab", "owner-signal-lab-switch");
        OwnerUi.text(card, "Lets members simulate a signal interruption and review the gap in both graphs.", 14, OwnerUi.MUTED, false);
        OwnerUi.text(card, "Members verify access online first. An offline device can keep access for up to 24 hours after its last check.", 14, OwnerUi.MUTED, false);
        loadSmartMonitorPolicy(toggle, lab, null);
    }

    private android.widget.Switch monitorSwitch(LinearLayout card, String label, String tag) {
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText(label);
        toggle.setTag(tag);
        toggle.setMinHeight(dp(56));
        toggle.setEnabled(false);
        card.addView(toggle);
        return toggle;
    }

    private void loadSmartMonitorPolicy(android.widget.Switch toggle, android.widget.Switch lab, JSONObject change) {
        if (!ownerReady() || mutating || policyLoading) return;
        final int version = generation;
        final String token = ownerSession;
        policyLoading = true;
        mutating = change != null;
        toggle.setEnabled(false);
        lab.setEnabled(false);
        refresh.setEnabled(false);
        status.setText(change == null ? "Checking demo access…" : "Saving demo access…");
        worker.execute(() -> {
            AccountClient.Result response = null;
            try {
                if (token.equals(client.session())) response = client.request("/v1/owner/smart-monitor",
                        change, token);
            } catch (Exception unavailable) { }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!alive(version)) return;
                mutating = false;
                policyLoading = false;
                refresh.setEnabled(true);
                if (!token.equals(client.session()) || (result != null && (result.status == 401 || result.status == 403))) {
                    accessUnavailable("Recheck your owner access.");
                    return;
                }
                if (result == null || !result.ok() || !(result.body.opt("enabled") instanceof Boolean)) {
                    toggle.setVisibility(View.INVISIBLE);
                    lab.setVisibility(View.INVISIBLE);
                    status.setText("Could not confirm demo access. Tap Refresh to check again.");
                    return;
                }
                boolean enabled = result.body.optBoolean("enabled");
                boolean labSupported = result.body.opt("labEnabled") instanceof Boolean;
                boolean labEnabled = Boolean.TRUE.equals(result.body.opt("labEnabled"));
                toggle.setOnCheckedChangeListener(null);
                lab.setOnCheckedChangeListener(null);
                lab.setChecked(labEnabled);
                lab.setEnabled(enabled && labSupported);
                toggle.setChecked(enabled);
                toggle.setEnabled(true);
                if (!enabled || (change != null && !labEnabled)) OxfordClinicalOffline.smartMonitor(this,client).revoke();
                status.setText(enabled ? "Demo access is on." : "Demo access is off.");
                toggle.setOnCheckedChangeListener((view, checked) -> loadSmartMonitorPolicy(toggle, lab, json("enabled", checked)));
                lab.setOnCheckedChangeListener((view, checked) -> loadSmartMonitorPolicy(toggle, lab, json("labEnabled", checked)));
            });
        });
    }

    private void showRegistration() {
        shell("Registration", "Choose how new members can create a Slashview account.");
        LinearLayout card = OwnerUi.card(body);
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText("Email and password registration");
        toggle.setTag("owner-registration-switch");
        toggle.setTextSize(17);
        toggle.setMinHeight(dp(56));
        toggle.setEnabled(false);
        card.addView(toggle);
        TextView detail = OwnerUi.text(card, "Loading registration settings…", 14, OwnerUi.MUTED, false);
        requestRegistration(null, toggle, detail);
    }

    private void requestRegistration(Boolean choice, android.widget.Switch toggle, TextView detail) {
        if (!ownerReady() || mutating || policyLoading) return;
        final int version = generation;
        final String token = ownerSession;
        policyLoading = true;
        mutating = choice != null;
        toggle.setEnabled(false);
        refresh.setEnabled(false);
        if (mutating) status.setText("Saving registration setting…");
        worker.execute(() -> {
            AccountClient.Result response = null;
            try {
                if (token.equals(client.session())) response = client.request("/v1/owner/registration-policy",
                        choice == null ? null : json("emailEnabled", choice), token);
            } catch (Exception unavailable) { }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!alive(version)) return;
                policyLoading = false;
                mutating = false;
                if (!token.equals(client.session()) || (result != null && (result.status == 401 || result.status == 403))) {
                    accessUnavailable("Recheck your owner account to manage registration.");
                    return;
                }
                refresh.setEnabled(true);
                if (result == null || !result.ok() || !(result.body.opt("emailEnabled") instanceof Boolean)) {
                    status.setText(result == null ? "Could not confirm the registration setting. Refresh to try again."
                            : result.body.optString("error", "Could not load the registration setting."));
                    detail.setText("Refresh to see the current setting.");
                    toggle.setVisibility(View.INVISIBLE);
                    if (choice != null) requestRegistration(null, toggle, detail);
                    return;
                }
                boolean on = result.body.optBoolean("emailEnabled");
                boolean google = result.body.optBoolean("googleEnabled");
                toggle.setOnCheckedChangeListener(null);
                toggle.setVisibility(View.VISIBLE);
                toggle.setChecked(on);
                toggle.setEnabled(!on || google);
                String methods = google ? (on ? "New members can register with email or continue with Google." : "New members register with Continue with Google.")
                        : (on ? "New members can register with email." : "New registrations are closed.");
                detail.setText(methods + (on ? " Manual registrations wait for your approval under Members." : ""));
                if (choice != null) status.setText("Registration setting saved.");
                toggle.setOnCheckedChangeListener((view, checked) -> requestRegistration(checked, toggle, detail));
            });
        });
    }

    private void requestPolicy(Boolean choice) {
        if (!ownerReady() || mutating || policyLoading) return;
        mutating = choice != null;
        policyLoading = true;
        refresh.setEnabled(false);
        if (choice != null) { status.setText("Saving screenshot setting…"); renderPolicy(); }
        final int version = generation;
        final String token = ownerSession;
        worker.execute(() -> {
            AccountClient.Result response = null;
            try { if (token.equals(client.session())) response = client.request(choice == null ? "/v1/screenshot-policy" : "/v1/owner/screenshot-policy", choice == null ? null : json("allowScreenshots", choice), choice == null ? "" : token); }
            catch (Exception ignored) { }
            final AccountClient.Result result = response;
            runOnUiThread(() -> {
                if (!alive(version)) return;
                mutating = false;
                policyLoading = false;
                if (!token.equals(client.session())) { accessUnavailable("Your sign-in changed. Recheck owner access to continue."); return; }
                if (result != null && (result.status == 401 || result.status == 403)) { accessUnavailable("Owner access could not be confirmed. Recheck your account."); return; }
                refresh.setEnabled(true);
                if (result != null && result.ok() && result.body.opt("allowScreenshots") instanceof Boolean) {
                    screenshotsAllowed = result.body.optBoolean("allowScreenshots");
                    ScreenshotPolicy.save(this, screenshotsAllowed);
                    status.setText(choice == null ? "" : "Screenshot setting saved.");
                } else status.setText(choice == null ? "Could not load the screenshot setting. Try again."
                        : "Could not confirm the change. The last confirmed setting is shown; refresh before trying again.");
                renderPolicy();
            });
        });
    }

    private static JSONObject json(String key, Object value) {
        JSONObject result = new JSONObject();
        try { result.put(key, value); }
        catch (Exception error) { throw new IllegalArgumentException(error); }
        return result;
    }
}
