package com.slashpromo.app;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.slashpromo.app.OwnerUi.*;

/** Read-only. Each page requires fresh authorization, even after returning to the app. */
public final class OwnerInsightsActivity extends Activity {
    private static final String BASE = "/v1/owner/insights";
    private enum Page { OVERVIEW, DIRECTORY, MEMBER }
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ArrayList<String> cursors = new ArrayList<>();
    private AccountClient client;
    private LinearLayout body;
    private ScrollView scroll;
    private View refresh;
    private Page page;
    private String query = "", selected = "";
    private int days = 7, directoryScroll;
    private volatile int generation;
    private boolean foreground;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
        client = new AccountClient(this);
        page = getIntent().getBooleanExtra("directory", false) ? Page.DIRECTORY : Page.OVERVIEW;
        LinearLayout root = column(this);
        root.setSaveFromParentEnabled(false);
        root.setBackgroundColor(BACKGROUND);
        LinearLayout bar = row(this);
        bar.setBackgroundColor(WHITE);
        bar.setPadding(dp(6), dp(4), dp(6), dp(4));
        bar.addView(iconButton(this, "back", "Go back", this::onBackPressed), size(48));
        LinearLayout title = column(this);
        text(title, "Analytics & Insights", 17, INK, true);
        text(title, "SLASHVIEW   /   OWNER CENTRE", 10, MUTED, true).setLetterSpacing(0.08f);
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        refresh = iconButton(this, "refresh", "Refresh analytics", this::load);
        bar.addView(refresh, size(48));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        scroll.setSaveEnabled(false);
        body = column(this);
        body.setPadding(dp(16), dp(14), dp(16), dp(30));
        body.setSaveFromParentEnabled(false);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.requestApplyInsets();
    }

    @Override protected void onStart() {
        super.onStart();
        foreground = true;
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        ScreenshotPolicy.protectPrivateWindow(this, getWindow());
    }

    @Override protected void onStop() {
        foreground = false;
        generation++;
        body.removeAllViews();
        resetNavigation();
        super.onStop();
    }

    @Override protected void onDestroy() {
        generation++;
        worker.shutdownNow();
        super.onDestroy();
    }

    private void resetNavigation() {
        selected = query = "";
        cursors.clear();
        directoryScroll = 0;
        page = Page.OVERVIEW;
    }

    @Override public void onBackPressed() {
        if (page == Page.MEMBER) {
            selected = "";
            page = Page.DIRECTORY;
            load();
        } else if (page == Page.DIRECTORY && !getIntent().getBooleanExtra("directory", false)) {
            resetNavigation();
            load();
        } else finish();
    }

    static String endpoint(int days, String q, String after, String member) {
        if (!member.isEmpty()) return BASE + "/member?days=" + days + "&id=" + member;
        if (q == null) return BASE + "?days=" + days;
        try {
            return BASE + "/members?days=" + days + "&q=" + URLEncoder.encode(q, "UTF-8") + "&after=" + after;
        } catch (UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    private void load() {
        if (!foreground || isFinishing() || isDestroyed()) return;
        int request = ++generation;
        body.removeAllViews();
        scroll.scrollTo(0, 0);
        refresh.setEnabled(false);
        TextView status = text(card(body), "Checking owner access…", 16, INK, true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        String path = endpoint(days, page == Page.DIRECTORY ? query : null,
                cursors.isEmpty() ? "" : cursors.get(cursors.size()-1), selected);
        String token = client.session();
        worker.execute(() -> {
            AccountClient.Result result = null;
            try {
                if (request == generation && !token.isEmpty() && token.equals(client.session()))
                    result = client.request(path, null, token);
            } catch (Exception ignored) { }
            final AccountClient.Result response = result;
            runOnUiThread(() -> {
                if (request != generation || !foreground || isFinishing() || isDestroyed()) return;
                body.removeAllViews();
                refresh.setEnabled(true);
                if (token.isEmpty() || !token.equals(client.session()) ||
                        (response != null && (response.status == 401 || response.status == 403))) {
                    resetNavigation();
                    error("Owner access required", "Sign in with your owner account on an authorized device.");
                } else if (response == null || !response.ok() || !valid(response.body)) {
                    error("Could not load insights", response != null && response.status == 429
                            ? "Please wait a minute before refreshing." : "Check your connection and try again.");
                } else {
                    periodPicker();
                    if (page == Page.OVERVIEW) overview(response.body);
                    else if (page == Page.DIRECTORY) directory(response.body);
                    else profile(response.body);
                    text(body, "Refreshed " + date(new Date()) + " PKT", 12, MUTED, false);
                    if (page == Page.DIRECTORY && directoryScroll > 0) {
                        int y = directoryScroll;
                        scroll.post(() -> { if (request == generation) scroll.scrollTo(0, y); });
                    }
                }
            });
        });
    }

    private boolean valid(JSONObject data) {
        if (data == null) return false;
        if (page == Page.DIRECTORY) return data.optJSONArray("members") != null;
        if (data.optJSONArray("sections") == null) return false;
        if (page == Page.MEMBER) {
            JSONObject member = data.optJSONObject("member");
            return member != null && selected.equals(member.optString("id"));
        }
        return data.optInt("days") == days && data.has("total") && data.optJSONArray("daily") != null;
    }

    private void error(String title, String explanation) {
        LinearLayout box = panel(title, explanation);
        button(box, "Try again", true, this::load).setTag("insights-retry");
        button(box, "Back", false, this::onBackPressed);
    }

    private int dp(int value) { return OwnerUi.dp(this, value); }
    private LinearLayout.LayoutParams size(int value) { return new LinearLayout.LayoutParams(dp(value), dp(value)); }

    private LinearLayout panel(String title, String hint) {
        LinearLayout box = card(body);
        text(box, title, 18, INK, true);
        if (!hint.isEmpty()) note(box, hint);
        return box;
    }

    private static void note(LinearLayout box, String value) {
        gap(box, 7);
        text(box, value, 13, MUTED, false);
    }

    private void periodPicker() {
        HorizontalScrollView picker = new HorizontalScrollView(this);
        picker.setHorizontalScrollBarEnabled(false);
        LinearLayout choices = row(this);
        for (int period : new int[]{1, 7, 30, 90}) {
            boolean active = period == days;
            TextView chip = text(this, period == 1 ? "Today" : period + " days", 13, active ? WHITE : INK, true);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setGravity(Gravity.CENTER);
            chip.setMinimumHeight(dp(48));
            chip.setTag("period-" + period);
            chip.setSelected(active);
            clickable(chip, active ? TEAL : WHITE, 14, active ? 0 : BORDER, () -> {
                if (period != days) {
                    days = period;
                    directoryScroll = 0;
                    load();
                }
            });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMarginEnd(dp(6));
            choices.addView(chip, p);
            if (active) picker.post(() -> picker.scrollTo(Math.max(0, chip.getRight() - picker.getWidth()), 0));
        }
        picker.addView(choices);
        body.addView(picker, new LinearLayout.LayoutParams(-1, -2));
        gap(body, 12);
    }

    private static String value(JSONObject row, String key, String empty) {
        String s = row.isNull(key) ? "" : row.optString(key).trim();
        return s.isEmpty() ? empty : s;
    }

    private static String count(long n) { return NumberFormat.getInstance(Locale.UK).format(n); }

    private static String duration(long seconds) {
        if (seconds < 60) return seconds + " sec";
        long minutes = seconds / 60;
        if (minutes < 60) return minutes + " min";
        return count(minutes / 60) + " h " + (minutes % 60) + " min";
    }

    static String accuracy(long correct, long attempts) {
        return attempts < 1 ? "No answers yet" : Math.round(100.0 * correct / attempts) + "% correct";
    }

    private static String date(Date date) {
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy, h:mm a", Locale.UK);
        fmt.setTimeZone(TimeZone.getTimeZone("Asia/Karachi"));
        return fmt.format(date);
    }

    static String timestamp(JSONObject row, String key) {
        String iso = value(row, key, "");
        if (iso.length() < 19) return "No record";
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            fmt.setLenient(false);
            return date(fmt.parse(iso.substring(0, 19)));
        } catch (java.text.ParseException error) { return "No record"; }
    }

    private void pair(LinearLayout box, String key, String value) {
        gap(box, 10);
        boolean compact = getResources().getConfiguration().fontScale > 1.15f
                || getResources().getConfiguration().screenWidthDp < 360;
        LinearLayout line = compact ? column(this) : row(this);
        if (compact) {
            text(line, key, 13, MUTED, false);
            gap(line, 3);
            text(line, value, 15, INK, true);
        } else {
            line.addView(text(this, key, 14, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
            TextView amount = text(this, value, 14, INK, true);
            amount.setGravity(Gravity.END);
            line.addView(amount, new LinearLayout.LayoutParams(0, -2, 1.1f));
        }
        box.addView(line, new LinearLayout.LayoutParams(-1, -2));
    }

    private String range() { return days == 1 ? "Today" : "Last " + days + " days"; }

    private void overview(JSONObject data) {
        JSONArray daily = data.optJSONArray("daily");
        long added = 0;
        for (int i = 0; i < daily.length(); i++) {
            JSONObject day = daily.optJSONObject(i);
            if (day != null) added += day.optLong("newMembers");
        }
        LinearLayout hero = card(body);
        hero.setBackground(background(this, NAVY, 18, 0));
        text(hero, "ACTIVE IN THE LAST 5 MINUTES", 11, 0xffaae9dc, true).setLetterSpacing(0.08f);
        gap(hero, 6);
        text(hero, count(data.optLong("recent")), 35, WHITE, true);
        text(hero, count(data.optLong("total")) + " registered   ·   " + count(data.optLong("sharing"))
                + " sharing activity", 14, 0xffd6e7f3, false);
        gap(hero, 6);
        button(hero, "Browse all members   →", true, () -> {
            page = Page.DIRECTORY;
            load();
        }).setTag("insights-directory");

        LinearLayout activity = panel(range() + "  ·  PKT", "Activity includes only members who chose to share it. Screen time estimates how long the study screens were open. Offline activity appears after sync.");
        long active = data.optLong("active"), returning = data.optLong("returning");
        pair(activity, "New registrations", count(added));
        pair(activity, "Active members", count(active));
        if (days > 1) {
            pair(activity, "Active on one day", count(Math.max(0, active - returning)));
            pair(activity, "Active on 2+ days", count(returning));
        }
        usage(activity, data);
        if (active > 0) pair(activity, "Time per active member", duration(data.optLong("seconds") / active));
        if (days > 1) trend(activity, daily);

        LinearLayout learning = panel("Study progress", "Members sharing study details   ·   " + count(data.optLong("study")));
        study(learning, data);
        JSONArray sections = data.optJSONArray("sections");
        if (sections.length() > 0) {
            recommendations(sections);
            breakdown(sections, true);
        } else note(learning, "No sections shared in this period.");

        ranking(data.optJSONArray("builds"), "version", "App builds",
                "Top 20 by member count, using the latest build shared in the past 90 days.");
        ranking(data.optJSONArray("cities"), "city", "Registration cities",
                "Top 20 cities members entered at sign-up, across all registrations. No GPS data.");
    }

    private void usage(LinearLayout box, JSONObject row) {
        pair(box, "Study visits", count(row.optLong("opens")));
        pair(box, "Study screen time", duration(row.optLong("seconds")));
    }

    private void study(LinearLayout box, JSONObject row) {
        long attempts = row.optLong("attempts"), correct = row.optLong("correct");
        pair(box, "MCQ attempts", count(attempts));
        if (attempts > 0) pair(box, "Correct answers", count(correct) + "  ·  " + accuracy(correct, attempts));
        pair(box, "Station reviews", count(row.optLong("completed")));
        pair(box, "Successful downloads", count(row.optLong("downloads")));
        pair(box, "Failed downloads", count(row.optLong("failures")));
        note(box, "MCQ attempts include retries. Reviews count reaching the end of a tracked TOACS station or long case. Download counts cover observed MRCP and book transfers in the foreground.");
    }

    private void trend(LinearLayout box, JSONArray daily) {
        long peak = 0;
        StringBuilder details = new StringBuilder();
        for (int i = 0; i < daily.length(); i++) {
            JSONObject d = daily.optJSONObject(i);
            if (d == null) continue;
            peak = Math.max(peak, d.optLong("active"));
            details.append(d.optString("day")).append("   ·   ").append(count(d.optLong("active")))
                    .append(" active   ·   ").append(count(d.optLong("newMembers"))).append(" new\n")
                    .append(duration(d.optLong("seconds"))).append("   ·   ").append(count(d.optLong("attempts"))).append(" MCQs\n\n");
        }
        if (daily.length() == 0) return;
        if (peak > 0) {
            gap(box, 16);
            text(box, "Daily active members   ·   Peak " + count(peak), 14, INK, true);
            gap(box, 8);
            LinearLayout bars = row(this);
            bars.setGravity(Gravity.BOTTOM);
            for (int i = 0; i < daily.length(); i++) {
                JSONObject d = daily.optJSONObject(i);
                if (d == null) continue;
                long value = d.optLong("active");
                View bar = new View(this);
                bar.setContentDescription(d.optString("day") + ", " + count(value) + " active");
                bar.setBackground(background(this, value == 0 ? BORDER : TEAL, 4, 0));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(Math.max(2, Math.round(70f*value/peak))), 1);
                params.setMarginEnd(daily.length() > 30 ? 1 : dp(3));
                bars.addView(bar, params);
            }
            box.addView(bars, new LinearLayout.LayoutParams(-1, dp(70)));
            note(box, "Oldest to newest, ending today");
        }
        TextView table = text(this, details.toString().trim(), 13, INK, false);
        table.setVisibility(View.GONE);
        table.setPadding(0, dp(12), 0, 0);
        button(box, "Show daily figures", false, () -> {
            boolean open = table.getVisibility() == View.VISIBLE;
            table.setVisibility(open ? View.GONE : View.VISIBLE);
            ((TextView)box.findViewWithTag("daily-toggle")).setText(open ? "Show daily figures" : "Hide daily figures");
        }).setTag("daily-toggle");
        box.addView(table);
    }

    private void meter(LinearLayout box, long n, long max, int color) {
        if (max <= 0) return;
        gap(box, 6);
        LinearLayout track = row(this);
        track.setBackground(background(this, BACKGROUND, 4, 0));
        track.setWeightSum(1);
        View fill = new View(this);
        fill.setBackground(background(this, color, 4, 0));
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, Math.min(1f, (float)n/max)));
        box.addView(track, new LinearLayout.LayoutParams(-1, dp(6)));
    }

    private void ranking(JSONArray list, String field, String title, String hint) {
        LinearLayout box = panel(title, hint);
        if (list == null || list.length() == 0) {
            note(box, "No records available.");
            return;
        }
        long peak = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject entry = list.optJSONObject(i);
            if (entry == null) continue;
            long n = entry.optLong("members");
            peak = Math.max(peak, n);
            pair(box, value(entry, field, "Unknown"), count(n));
            meter(box, n, peak, BLUE);
        }
    }

    private static String section(JSONObject row) {
        String key = row.optString("section");
        if (key.startsWith("mrcp-")) {
            MrcpBank.Edition edition = MrcpBank.Edition.from(key.substring(5));
            if (edition != null) return "MRCP 2  ·  " + edition.title;
        }
        switch (key) {
            case "mrcp": return "MRCP Part 2";
            case "cmdt": return "CMDT";
            case "toacs": return "FCPS-II TOACS";
            case "tips": return "TOACS at Your Tips";
            case "short": return "Short Cases";
            case "long": return "Long Cases";
            case "davidson": return "Davidson’s Medicine";
            case "oxford": return "Oxford Clinical Medicine";
            case "tb": return "Tuberculosis";
            case "hepatology": return "Hepatology";
            case "criteria": return "Diagnostic Criteria";
            case "drugs": return "Drugs & Dosages";
            case "reader": return "Reader";
            case "exam": return "Exam Preparation";
            default: return "Other";
        }
    }

    private void recommendations(JSONArray sections) {
        JSONObject most = null, review = null, failed = null;
        double lowest = 1;
        for (int i = 0; i < sections.length(); i++) {
            JSONObject row = sections.optJSONObject(i);
            if (row == null) continue;
            if (row.optLong("seconds") > (most == null ? 0 : most.optLong("seconds"))) most = row;
            long attempts = row.optLong("attempts");
            if (attempts >= 20 && row.optLong("members") >= 3) {
                double rate = row.optDouble("correct", 0) / attempts;
                if (rate < lowest) { lowest = rate; review = row; }
            }
            if (row.optLong("failures") > (failed == null ? 0 : failed.optLong("failures"))) failed = row;
        }
        if (most == null && review == null && failed == null) return;
        LinearLayout box = panel("Where to look next", "");
        if (most != null) note(box, "Most time in " + section(most) + " · " + duration(most.optLong("seconds")) + ".");
        if (review != null) note(box, "Lowest accuracy among sections with 20+ answers and 3+ visitors was in "
                + section(review) + " · " + accuracy(review.optLong("correct"), review.optLong("attempts"))
                + " across " + count(review.optLong("attempts")) + " attempts. Review the explanations there.");
        if (failed != null) note(box, "Check downloads in " + section(failed) + " · "
                + count(failed.optLong("failures")) + " failed attempts.");
    }

    private void breakdown(JSONArray list, boolean group) {
        LinearLayout box = panel("Section activity", "Bars compare time in each section to the longest one. Time on screen is an estimate.");
        long max = 0;
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) continue;
            gap(box, 16);
            text(box, section(item), 15, INK, true);
            long seconds = item.optLong("seconds");
            max = Math.max(max, seconds);
            meter(box, seconds, max, TEAL);
            note(box, duration(seconds) + "   ·   " + count(item.optLong("opens")) + " opens"
                    + (group ? "   ·   " + count(item.optLong("members")) + " members" : ""));
            long attempts = item.optLong("attempts");
            if (attempts > 0) note(box, count(attempts) + " MCQ attempts   ·   " + accuracy(item.optLong("correct"), attempts));
            if (item.optLong("completed") > 0) note(box, count(item.optLong("completed")) + " station reviews");
            if (item.optLong("downloads") + item.optLong("failures") > 0)
                note(box, count(item.optLong("downloads")) + " downloads   ·   " + count(item.optLong("failures")) + " failed");
        }
    }


    private void search(String q) {
        InputMethodManager keyboard = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(body.getWindowToken(), 0);
        query = q.trim();
        cursors.clear();
        directoryScroll = 0;
        load();
    }

    private void directory(JSONObject result) {
        LinearLayout controls = panel("All members", "Search all registrations by name or city. Select a member to see shared details.");
        EditText field = new EditText(this);
        field.setTag("insights-search");
        field.setHint("Name or registration city");
        field.setContentDescription("Search all members by name or registration city");
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        field.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        styleField(field);
        field.setText(query);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            search(field.getText().toString());
            return true;
        });
        controls.addView(field);
        button(controls, "Search", true, () -> search(field.getText().toString())).setTag("insights-submit");
        if (!query.isEmpty()) button(controls, "Clear search", false, () -> search(""));
        JSONArray members = result.optJSONArray("members");
        if (members.length() == 0) note(controls, "No matching members found.");
        else note(controls, "Page " + (cursors.size()+1) + "   ·   " + members.length() + " shown   ·   Times in PKT");
        if (!cursors.isEmpty()) button(controls, "Previous page", false, () -> {
            cursors.remove(cursors.size()-1);
            directoryScroll = 0;
            load();
        }).setTag("insights-prev");
        for (int i = 0; i < members.length(); i++) {
            JSONObject person = members.optJSONObject(i);
            if (person == null) continue;
            String id = person.optString("id");
            if (!id.matches("[a-f0-9]{32}")) continue;
            LinearLayout box = card(body);
            box.setTag("insights-person-" + i);
            clickable(box, WHITE, 18, BORDER, () -> {
                selected = id;
                page = Page.MEMBER;
                directoryScroll = scroll.getScrollY();
                load();
            });
            LinearLayout name = row(this);
            name.addView(text(this, value(person, "name", "Member"), 17, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
            name.addView(icon(this, "chevron", TEAL, MINT), size(26));
            box.addView(name);
            note(box, value(person, "city", "City unavailable") + "   ·   " + value(person, "status", "Status unavailable"));
            String mode = person.optString("mode");
            if (shares(mode)) {
                note(box, "Last active   " + timestamp(person, "lastActive"));
                if (!person.isNull("lastSync"))
                    note(box, range() + "   ·   " + duration(person.optLong("seconds"))
                            + ("study".equals(mode) ? "   ·   " + count(person.optLong("attempts")) + " MCQ attempts" : ""));
            } else note(box, "Activity is private");
        }
        String next = result.optString("next");
        if (next.matches("[a-f0-9]{32}")) {
            button(body, "Next page", true, () -> {
                cursors.add(next);
                directoryScroll = 0;
                load();
            }).setTag("insights-next");
            gap(body, 12);
        }
    }

    private static boolean shares(String mode) {
        return "basic".equals(mode) || "study".equals(mode);
    }

    private void profile(JSONObject result) {
        JSONObject person = result.optJSONObject("member");
        String mode = person.optString("mode");
        LinearLayout info = panel(value(person, "name", "Member"), "");
        pair(info, "Account", value(person, "status", "Unknown"));
        pair(info, "Registered city", value(person, "city", "Not provided"));
        pair(info, "Registered (PKT)", timestamp(person, "registered"));
        if (!shares(mode)) {
            panel("Activity is private", "This member has no active sharing preference. Missing records do not mean the member is inactive.");
            return;
        }
        boolean detailed = "study".equals(mode);
        LinearLayout latest = panel("Latest activity", "Last 90 days in Pakistan time. Offline activity can reach the dashboard later.");
        pair(latest, "Last sign-in", timestamp(person, "lastLogin"));
        pair(latest, "Last active", timestamp(person, "lastActive"));
        pair(latest, "Last sync", timestamp(person, "lastSync"));
        pair(latest, "App build", value(person, "version", "No record"));
        note(latest, "A member who stays signed in can use the app without a new sign-in.");
        if (person.isNull("lastSync")) {
            panel("Waiting for activity", "No activity has synced in the past 90 days.");
            return;
        }
        LinearLayout report = panel(range(), detailed ? "Study details shared" : "Only basic activity shared");
        usage(report, person);
        if (detailed) {
            study(report, person);
            JSONArray items = result.optJSONArray("sections");
            if (items.length() > 0) breakdown(items, false);
            else note(report, "No sections shared in this period.");
        }
    }
}
