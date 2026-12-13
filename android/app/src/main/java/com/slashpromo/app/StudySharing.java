package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Button;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Optional activity sharing. Only the main thread owns counters and preferences.
 * The network thread receives an immutable batch and its originating session binding.
 * Private library preferences and pre-consent study history are never read.
 */
final class StudySharing {
    static final String BASE = "/v1/insights";
    private static final String OFF = "off", BASIC = "basic", STUDY = "study";
    private static final String APP = "app", ROW = "row.", FLIGHT = "flight";
    private static final long INTERVAL = 180_000L, DAY = 86_400_000L;
    private static final String[] FIELDS = {
        "seconds", "opens", "attempts", "correct", "completed", "downloads", "failures"
    };
    private static final Set<String> SECTIONS = new HashSet<>(Arrays.asList(
        "mrcp", "cmdt", "toacs", "tips", "short", "long", "davidson", "oxford",
        "tb", "hepatology", "criteria", "drugs", "reader", "exam",
        "mrcp-haem", "mrcp-emerg", "mrcp-neph", "mrcp-pulm", "mrcp-endo",
        "mrcp-gastro", "mrcp-hep", "mrcp-neuro", "mrcp-cardio", "mrcp-rheum"
    ));
    private final Context context;
    private final AccountClient client;
    private final SharedPreferences local, choices, sessions;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();
    private final Map<Activity,String> sections = new WeakHashMap<>();
    private final Map<String,Long> remainder = new HashMap<>();
    private final int build;
    private String observedBinding;
    private final SharedPreferences.OnSharedPreferenceChangeListener sessionListener =
        (p,k) -> {
            if (k != null && !"session".equals(k)) return;
            String key = binding();
            if (!key.equals(observedBinding)) {
                observedBinding = key;
                reset();
            }
        };
    private WeakReference<Activity> current = new WeakReference<>(null);
    private volatile int generation;
    private boolean opened, syncing, changing, checking;
    private long start = -1, nextSend, nextCheck;

    StudySharing(Context c) {
        context = c.getApplicationContext();
        client = new AccountClient(context);
        sessions = context.getSharedPreferences("slashview_account_v1", Context.MODE_PRIVATE);
        local = context.getSharedPreferences("slashview_sharing_v1", Context.MODE_PRIVATE);
        choices = context.getSharedPreferences("slashview_sharing_choices_v1", Context.MODE_PRIVATE);
        int version;
        try { version = context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionCode; }
        catch (Exception ignored) { version = 0; }
        build = version;
        observedBinding = binding();
        sessions.registerOnSharedPreferenceChangeListener(sessionListener);
        checkBinding();
    }

    private static StudySharing tracker(Context c) {
        Context app = c.getApplicationContext();
        return app instanceof SlashviewApplication ? ((SlashviewApplication) app).sharing : null;
    }
    static void section(Activity a, String section) {
        StudySharing t = tracker(a);
        if (t == null || !eligible(a) || !t.detailed()) return;
        String clean = SECTIONS.contains(section) ? section : "";
        if (clean.equals(t.selected(a))) return;
        boolean visible = t.current.get() == a;
        if (visible) t.accrue();
        if (clean.isEmpty()) t.sections.remove(a); else t.sections.put(a, clean);
        if (visible && !clean.isEmpty()) t.increment(clean,1,false);
    }
    static void answer(Activity a,String section,boolean correct) {
        event(a,section,2,correct);
    }
    static void complete(Activity a,String section) { event(a,section,4,false); }
    static void download(Context c,String section,boolean success) {
        event(c,section,success ? 5 : 6,false);
    }
    static void download(Context c,String section,boolean success,String accountId) {
        if (Looper.myLooper() != Looper.getMainLooper()) return;
        StudySharing t = tracker(c);
        if (t != null && !t.id().isEmpty() && t.id().equals(accountId))
            download(c,section,success);
    }
    private static void event(Context c,String section,int field,boolean correct) {
        if (Looper.myLooper() != Looper.getMainLooper()) return;
        StudySharing t = tracker(c);
        if (t == null || !t.detailed() || !SECTIONS.contains(section)) return;
        Activity a = t.current.get();
        if (!eligible(a) || (c instanceof Activity && c != a)) return;
        t.increment(section,field,correct);
    }
    private static boolean eligible(Activity a) {
        return a instanceof LibraryActivity || a instanceof MrcpActivity || a instanceof CmdtActivity
            || a instanceof TipsActivity || a instanceof OxfordClinicalActivity
            || a instanceof LongCaseBookActivity || a instanceof ShortCaseBookActivity
            || a instanceof DavidsonActivity || a instanceof DrugsDosagesActivity;
    }
    private String selected(Activity a) { return sections.getOrDefault(a,""); }

    private static String digest(String value) {
        if (value.isEmpty()) return "";
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte b: bytes) out.append(Integer.toHexString((b & 255) | 256).substring(1));
            return out.toString();
        } catch (Exception ignored) { return ""; }
    }
    // Bind to the encrypted session record, never copy a bearer token into preferences.
    private String binding() { return digest(sessions.getString("session","")); }
    private String id() { return local.getString("account",""); }
    private int revision() { return local.getInt("revision",-1); }
    private String mode() { return local.getString("mode",OFF); }
    private String withdrawal() { return "withdraw."+digest(id()); }
    private boolean pending() {
        return !id().isEmpty() && choices.getBoolean(withdrawal(),false);
    }
    private void reset() {
        generation++;
        sections.clear(); remainder.clear();
        start = -1; nextSend = 0; nextCheck = 0;
        syncing = changing = checking = opened = false;
        local.edit().clear().apply();
        updateSummary();
    }
    private boolean checkBinding() {
        String stored = local.getString("binding","");
        if (stored.isEmpty()) return false;
        if (stored.equals(binding())) return true;
        reset();
        return false;
    }
    private boolean enabled() {
        return checkBinding() && !pending() && (BASIC.equals(mode()) || STUDY.equals(mode()));
    }
    private boolean detailed() { return enabled() && STUDY.equals(mode()); }
    private boolean matches(String key,int version) {
        return generation == version && !key.isEmpty() && key.equals(binding());
    }

    void resumed(Activity a) {
        if (current.get() != null && current.get() != a) accrue();
        current = new WeakReference<>(a);
        start = -1;
        begin();
    }
    private void begin() {
        Activity a = current.get();
        if (!eligible(a) || !enabled()) return;
        start = SystemClock.elapsedRealtime();
        if (!opened) {
            opened = true;
            increment(APP,1,false);
        }
        if (detailed() && !selected(a).isEmpty()) increment(selected(a),1,false);
        if (start >= nextSend) sync();
    }
    void paused(Activity a) {
        if (current.get() != a) return;
        accrue();
        start = -1;
        current.clear();
    }
    void background() {
        if (opened) sync();
        opened = false;
    }
    /** Runs from the existing foreground minute timer. No background location or service. */
    void minute() {
        long now = SystemClock.elapsedRealtime();
        if (checkBinding() && pending() && now >= nextCheck) {
            change(OFF,null);
        } else if (enabled() && eligible(current.get()) && now >= nextSend) {
            accrue();
            sync();
        }
    }
    private void accrue() {
        Activity a = current.get();
        if (start < 0 || !eligible(a) || !enabled()) return;
        long now = SystemClock.elapsedRealtime(), end = System.currentTimeMillis();
        long elapsed = Math.max(0, Math.min(now - start, DAY));
        start = now;
        String section = selected(a);
        long midnight = Math.floorDiv(end + 5 * 3_600_000L, DAY) * DAY - 5 * 3_600_000L;
        if (end - elapsed < midnight) {
            duration(midnight - 1,midnight - (end - elapsed),section);
            elapsed = end - midnight;
        }
        duration(end,elapsed,section);
        local.edit().putLong("last",end).apply();
    }
    private void duration(long at,long ms,String section) {
        if (ms <= 0) return;
        String day = day(at);
        seconds(day,APP,ms);
        if (detailed() && !section.isEmpty()) seconds(day,section,ms);
    }
    private void seconds(String day,String section,long ms) {
        long total = remainder.getOrDefault(section,0L) + ms;
        remainder.put(section,total % 1000);
        if (total >= 1000) add(day,section,0,(int)(total / 1000),false);
    }
    private void increment(String section,int field,boolean correct) {
        long now = System.currentTimeMillis();
        add(day(now),section,field,1,correct);
        local.edit().putLong("last",now).apply();
    }
    private void add(String day,String section,int field,int delta,boolean correct) {
        String key = ROW + day + "/" + section;
        try {
            JSONObject row = new JSONObject(local.getString(key,"{}"));
            row.put("day",day).put("section",section);
            for (String f : FIELDS) if (!row.has(f)) row.put(f,0);
            if (row.getInt(FIELDS[field]) >= 86400) return;
            row.put(FIELDS[field],Math.min(86400,row.getInt(FIELDS[field])+delta));
            if (field == 2 && correct) row.put("correct",row.getInt("correct") + 1);
            local.edit().putString(key,row.toString()).apply();
        } catch (Exception invalid) { local.edit().remove(key).apply(); }
    }
    private static String format(long time,String pattern,String zone) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern,Locale.US);
        formatter.setTimeZone(TimeZone.getTimeZone(zone));
        return formatter.format(new Date(time));
    }
    static String day(long time) { return format(time,"yyyy-MM-dd","Asia/Karachi"); }
    private static String utc(long time) { return format(time,"yyyy-MM-dd'T'HH:mm:ss.SSS'Z'","UTC"); }

    // Freeze a batch and atomically move its counters out of the mutable buffer.
    // New study activity can accrue during the request. Retries reuse identical bytes and ID.
    private JSONObject flight() throws Exception {
        long now = System.currentTimeMillis();
        String oldest = day(now - 89 * DAY);
        if (local.contains(FLIGHT)) {
            JSONObject saved = new JSONObject(local.getString(FLIGHT,"{}"));
            JSONArray rows = saved.getJSONArray("rows");
            if ((rows.length() == 0 || rows.getJSONObject(0).getString("day").compareTo(oldest) >= 0)
                    && saved.getString("lastActive").compareTo(utc(now - 90 * DAY)) >= 0)
                return saved;
            local.edit().remove(FLIGHT).apply();
        }
        long last = local.getLong("last",0L);
        if (last == 0 || build < 1) return null;
        JSONArray rows = new JSONArray();
        SharedPreferences.Editor edit = local.edit();
        for (String key : new TreeSet<>(local.getAll().keySet())) {
            if (!key.startsWith(ROW)) continue;
            try {
                JSONObject row = new JSONObject(local.getString(key,"{}"));
                String section = row.getString("section");
                if (row.getString("day").compareTo(oldest) < 0 ||
                    !(APP.equals(section) || (STUDY.equals(mode()) && SECTIONS.contains(section)))) {
                    edit.remove(key);
                    continue;
                }
                if (rows.length() == 50) break;
                rows.put(row);
                edit.remove(key);
            } catch (Exception malformed) { edit.remove(key); }
        }
        JSONObject batch = new JSONObject().put("accountId",id()).put("revision",revision())
            .put("batch",UUID.randomUUID().toString().replace("-",""))
            .put("lastActive",utc(last)).put("version",build).put("rows",rows);
        edit.putString(FLIGHT,batch.toString()).apply();
        return batch;
    }
    private void sync() {
        if (syncing || changing || !enabled()) return;
        nextSend = SystemClock.elapsedRealtime() + INTERVAL;
        final JSONObject batch;
        try { batch = flight(); }
        catch (Exception invalid) { local.edit().remove(FLIGHT).apply(); return; }
        if (batch == null) return;
        syncing = true;
        String key = binding();
        int version = generation;
        network.execute(() -> {
            AccountClient.Result response = request(key,version,"/sync",batch);
            main.post(() -> {
                if (!matches(key,version)) return;
                syncing = false;
                if (response == null || pending()) return;
                if (response.ok() && response.body.optBoolean("ok")) {
                    local.edit().remove(FLIGHT).apply();
                    if (hasRows()) sync();
                } else if (response.status == 409) {
                    if (!accept(response.body,key,id())) reset();
                } else if (response.status == 401 || response.status == 403) reset();
                else if (response.status == 400 || response.status == 422) {
                    // Corrupt rows or an expired date must not permanently block future batches.
                    local.edit().remove(FLIGHT).apply();
                }
            });
        });
    }
    private boolean hasRows() {
        for (String key : local.getAll().keySet()) if (key.startsWith(ROW)) return true;
        return false;
    }
    private AccountClient.Result request(String key,int version,String suffix,JSONObject data) {
        try {
            String token = client.session();
            if (token.isEmpty() || !matches(key,version)) return null;
            return client.request(BASE + suffix,data,token);
        } catch (Exception offline) { return null; }
    }

    /** Called only with the existing authenticated /me response, off the UI thread. */
    void verified(String token, AccountClient.Result result) {
        String key = binding();
        if (key.isEmpty() || token.isEmpty() || !token.equals(client.session())) return;
        JSONObject account = result.body.optJSONObject("account");
        String expected = account == null ? "" : account.optString("id","");
        main.post(() -> {
            if (!key.equals(binding())) return;
            if (result.status == 401 || result.status == 403) { reset(); return; }
            if (result.ok() && !expected.isEmpty()) refresh(expected,null);
        });
    }
    private boolean accept(JSONObject answer,String key,String expected) {
        String account = answer.optString("accountId",""), value = answer.optString("mode","");
        int rev = answer.optInt("revision",-1);
        if (account.isEmpty() || rev < 0 || (!expected.isEmpty() && !account.equals(expected)) ||
            !(OFF.equals(value) || BASIC.equals(value) || STUDY.equals(value))) return false;
        if (!account.equals(id()) || rev != revision() || !value.equals(mode())
                || !key.equals(local.getString("binding",""))) {
            reset();
            local.edit().putString("binding",key).putString("account",account)
                .putString("mode",value).putInt("revision",rev).apply();
            begin();
        }
        if (OFF.equals(value)) choices.edit().remove(withdrawal()).apply();
        updateSummary();
        return true;
    }
    private void refresh(String expected, Activity screen) {
        String key = binding();
        if (key.isEmpty()) { if (screen != null) notice("Sign in to manage sharing."); return; }
        if (changing || checking) {
            if (screen != null && checkBinding()) settings(screen);
            else if (screen != null) notice("Checking sharing settings. Try again in a moment.");
            return;
        }
        checking = true;
        int version = generation;
        network.execute(() -> {
            AccountClient.Result result = request(key,version,"",null);
            main.post(() -> {
                if (!matches(key,version)) return;
                checking = false;
                if (result != null && result.ok()) accept(result.body,key,expected);
                if (result != null && (result.status == 401 || result.status == 403)) reset();
                if (pending()) change(OFF,null);
                if (screen != null && live(screen)) {
                    if (checkBinding()) settings(screen);
                    else notice("Connect and sign in to check activity sharing. Sharing is off on this phone.");
                }
            });
        });
    }
    private void change(String desired, Activity screen) {
        if (!checkBinding() || changing || (!OFF.equals(desired) && pending())) return;
        String key = binding(), account = id();
        final JSONObject payload;
        try { payload = new JSONObject().put("accountId",account).put("mode",desired).put("revision",revision()); }
        catch (Exception invalid) { return; }
        if (OFF.equals(desired)) {
            // Persist a withdrawal across restarts, sign-out and another member signing in.
            choices.edit().putBoolean(withdrawal(),true).apply();
            int prior = revision();
            reset();
            local.edit().putString("binding",key).putString("account",account).putInt("revision",prior)
                .putString("mode",OFF).apply();
        }
        changing = true;
        updateSummary();
        nextCheck = SystemClock.elapsedRealtime() + INTERVAL;
        int version = generation;
        network.execute(() -> {
            AccountClient.Result result = request(key,version,"/consent",payload);
            main.post(() -> {
                if (!matches(key,version)) return;
                changing = false;
                boolean valid = result != null && (result.ok() || result.status == 409)
                    && accept(result.body,key,account);
                updateSummary();
                if (screen != null && live(screen)) {
                    if (pending()) notice("Stopped on this phone. Keep this account signed in and reconnect to finish deletion.");
                    else if (!valid) notice("Could not confirm the change. Check your connection and try again.");
                    else if (result.status == 409) notice("Your setting changed on another device. Review it again.");
                    else notice(OFF.equals(mode()) ? "Sharing stopped. Shared activity deleted." :
                        "Activity sharing is on. You can change this under Membership.");
                }
            });
        });
    }

    private boolean live(Activity a) { return a != null && !a.isFinishing() && !a.isDestroyed() && current.get() == a; }
    private void notice(String text) { Toast.makeText(context,text,Toast.LENGTH_LONG).show(); }
    // Show only the setting bound to the current session. An unavailable preference
    // means this device cannot share, but another device may already be enrolled.
    static String summary(Context c) {
        StudySharing t = tracker(c);
        if (t == null || t.binding().isEmpty()) return "Sign in to see your sharing setting.";
        if (!t.binding().equals(t.local.getString("binding","")) || t.id().isEmpty())
            return "Unconfirmed · Sharing is paused on this phone. Connect to check your setting.";
        if (t.pending()) return "Off on this phone · Deletion pending. Stay signed in and reconnect to finish.";
        String status = STUDY.equals(t.mode()) ? "Study totals · The owner can see your app activity, section use, scores and download results."
            : BASIC.equals(t.mode()) ? "Basic activity · The owner can see sign-in and usage times, visits and your app version."
            : "Off · This phone does not share app activity or study totals.";
        return t.changing ? "Saving your choice… " + status : status;
    }

    private void updateSummary() {
        Activity a = current.get();
        if (a instanceof AccountPreviewActivity && live(a))
            ((AccountPreviewActivity) a).updateSharingSummary();
    }

    // Only a member tapping the control in Membership may open the settings.
    static void open(Activity a) {
        StudySharing t = tracker(a);
        if (t == null) return;
        if (t.checkBinding()) t.settings(a);
        else t.refresh("",a);
    }
    private void settings(Activity a) {
        if (!live(a) || !checkBinding()) return;
        if (a instanceof AccountPreviewActivity && !((AccountPreviewActivity)a).onMembershipScreen()) return;
        String key = binding();
        int version = generation;
        String currentMode = pending() ? "Off here · deletion pending" :
            STUDY.equals(mode()) ? "Study totals" : BASIC.equals(mode()) ? "Basic activity" : "Off";
        ScrollView scroll = new ScrollView(a);
        LinearLayout panel = new LinearLayout(a);
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(a.getResources().getDisplayMetrics().density * 20);
        panel.setPadding(pad,pad/2,pad,pad/2);
        scroll.addView(panel);
        TextView detail = new TextView(a);
        detail.setTextSize(15);
        detail.setText("Current setting · " + currentMode +
            "\n\nSharing is optional and off by default. Your choice applies across your account. It never affects membership or access to study tools." +
            "\n\nThe Slashview owner can see your name and registration city for account management even when sharing is off. If you opt in, shared activity is linked to your name to help improve Slashview." +
            "\n\nBasic activity\nLast sign-in, last use, last sync, app version, visits and time with study screens open." +
            "\n\nStudy totals\nBasic activity plus time and visits by section or specialty, questions attempted, correct answers, station reviews and selected download results." +
            "\n\nWe exclude GPS, personal file names and contents, notes, answer text, messages, MLC and Smart Monitor records." +
            "\n\nOffline totals sync when you reconnect. Shared activity is kept for up to 90 days. Changing levels clears previous shared activity. Stopping pauses sharing on this phone immediately and deletes shared records once the server confirms. Your study history stays on your device." +
            (pending() ? "\n\nStay signed in and reconnect so deletion can finish." : ""));
        panel.addView(detail);
        AlertDialog dialog = new AlertDialog.Builder(a).setTitle("Activity sharing")
            .setView(scroll).setNegativeButton("Close",null).create();
        if (!OFF.equals(mode()) || pending()) option(panel,dialog,
            pending() ? "Retry deletion" : "Stop sharing and delete shared activity",OFF,key,version);
        if (!pending()) {
            if (!BASIC.equals(mode())) option(panel,dialog,"Share basic activity",BASIC,key,version);
            if (!STUDY.equals(mode())) option(panel,dialog,"Share study totals",STUDY,key,version);
        }
        dialog.show();
    }
    private void option(LinearLayout panel,AlertDialog dialog,String label,String desired,String key,int version) {
        Activity a = (Activity)panel.getContext();
        Button b = new Button(a);
        b.setText(label); b.setAllCaps(false);
        b.setOnClickListener(v -> {
            dialog.dismiss();
            if (changing || !matches(key,version) || !live(a)) {
                notice("Settings changed. Open Activity sharing again.");
                return;
            }
            change(desired,a);
        });
        panel.addView(b);
    }
}
