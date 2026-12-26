package com.slashpromo.app;

import android.app.DatePickerDialog;
import android.os.Build;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native MedConnect screens. Server entitlements are authoritative on every operation. */
final class ExploreMedicine {
    private static final ExecutorService LOCAL = Executors.newSingleThreadExecutor();
    private static final String CITY = "Sukkur, Sindh";
    private final ExploreActivity a;
    private JSONObject state;
    private String tab = "mine";
    private boolean notified;

    ExploreMedicine(ExploreActivity activity) { a = activity; }

    private static String cash(long paisa) {
        return String.format(Locale.US, "Rs %,.2f", BigDecimal.valueOf(paisa, 2));
    }

    private static String date(long millis) {
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH);
        fmt.setTimeZone(TimeZone.getTimeZone("Asia/Karachi"));
        return fmt.format(new Date(millis)) + " PKT";
    }

    private static String title(JSONObject record) {
        return record.optInt("qty") + " × " + record.optString("item") + " · " + record.optString("area");
    }

    private static JSONArray rows(JSONObject obj, String name) {
        JSONArray arr = obj.optJSONArray(name);
        return arr == null ? new JSONArray() : arr;
    }

    private void cost(LinearLayout box, JSONObject offer, int qty) {
        a.text(box, cash(offer.optLong("total")) + " · " + offer.optInt("eta") + " min");
        a.text(box, qty + " × " + cash(offer.optLong("unit")) + " + " + cash(offer.optLong("fee"))
                + " delivery · Cash on delivery");
    }

    private EditText field(LinearLayout box, String label, int max) {
        OwnerUi.gap(box, 8);
        OwnerUi.label(box, label);
        EditText field = a.input(box, label, max);
        field.setSaveEnabled(false);
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        if (Build.VERSION.SDK_INT >= 26) {
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
            field.setImeOptions(field.getImeOptions() | android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        }
        return field;
    }

    private EditText number(LinearLayout box, String label, boolean decimal, String initial) {
        EditText view = field(box, label, 10);
        view.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        view.setText(initial);
        return view;
    }

    private Spinner select(LinearLayout box, String label, JSONArray options, String initial) {
        String[] values = new String[options.length() + 1];
        values[0] = "Choose " + label.toLowerCase(Locale.ENGLISH);
        int selected = 0;
        for (int i = 0; i < options.length(); i++) {
            values[i + 1] = options.optString(i);
            if (values[i + 1].equals(initial)) selected = i + 1;
        }
        Spinner view = a.pick(box, label, values);
        view.setSelection(selected);
        return view;
    }

    private Spinner area(LinearLayout box, String initial) {
        return select(box, "Delivery area", rows(state, "areas"), initial);
    }

    private String selected(Spinner view) {
        if (view.getSelectedItemPosition() <= 0) throw new IllegalArgumentException("Please select an option.");
        return String.valueOf(view.getSelectedItem());
    }

    private String value(EditText field) {
        String result = field.getText().toString().trim();
        if (result.isEmpty()) {
            field.requestFocus();
            field.setError("Required");
            throw new IllegalArgumentException("Complete the required fields.");
        }
        return result;
    }

    private int integer(EditText field, int min, int max) {
        int n;
        try { n = Integer.parseInt(value(field)); } catch (NumberFormatException bad) { n = -1; }
        if (n < min || n > max) throw new IllegalArgumentException("Enter a whole number from " + min + " to " + max + ".");
        return n;
    }

    private long paisa(EditText field, long min, long max) {
        long n;
        try { n = new BigDecimal(value(field)).movePointRight(2).longValueExact(); }
        catch (NumberFormatException | ArithmeticException bad) { n = -1; }
        if (n < min || n > max) throw new IllegalArgumentException("Enter an amount from " + cash(min) + " to " + cash(max) + ".");
        return n;
    }

    private CheckBox check(LinearLayout box, String text) {
        CheckBox cb = new CheckBox(a);
        cb.setText(text);
        cb.setTextColor(OwnerUi.INK);
        cb.setSaveEnabled(false);
        cb.setPadding(OwnerUi.dp(a, 6), OwnerUi.dp(a, 8), 0, OwnerUi.dp(a, 8));
        box.addView(cb, new LinearLayout.LayoutParams(-1, -2));
        return cb;
    }

    private void action(LinearLayout box, String label, Runnable task) {
        a.button(box, label, () -> {
            try { task.run(); } catch (IllegalArgumentException bad) { a.toast(bad.getMessage()); }
        });
    }

    private void submit(LinearLayout box, String label, String op, String consent, Supplier<JSONObject> payload) {
        CheckBox cb = consent == null ? null : check(box, consent);
        action(box, label, () -> {
            if (cb != null && !cb.isChecked()) { a.toast("Please confirm before continuing."); return; }
            write(op, payload.get());
        });
    }

    private void write(String op, JSONObject payload) {
        a.call("med." + op, payload, result -> {
            a.toast("Updated.");
            load(tab);
        });
    }

    void open() { load("mine"); }

    private void load(String page) {
        tab = page;
        a.page("MedConnect", page.equals("mine") ? a::home : this::open);
        LinearLayout bar = OwnerUi.row(a);
        a.body.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        nav(bar, "My requests", "mine");
        nav(bar, "Pharmacy", "shop");
        if (a.user.optBoolean("owner")) nav(bar, "Owner review", "admin");
        Button refresh = a.button(a.body, "Refresh", () -> load(page));
        a.text(a.body, "For emergencies, seek urgent local help. MedConnect cannot provide emergency delivery or advice.");
        a.call("med.state", a.obj(), s -> {
            state = s;
            if (page.equals("admin")) {
                a.call("med.admin", a.obj(), this::admin);
                return;
            }
            if (page.equals("shop")) pharmacy();
            else customer();
            notified = false;
            if (s.optBoolean("live")) a.repeat(25000, () -> {
                if (!notified) a.poll("med.signal", a.obj("since", s.optLong("now")), signal -> {
                    boolean mine = signal.optInt("customer") != 0;
                    if (!mine && signal.optInt("store") == 0) return;
                    notified = true;
                    refresh.setText(mine ? "New request activity · Refresh" : "New pharmacy activity · Refresh");
                    a.toast(mine ? "Check My requests for updates." : "Check your pharmacy inbox.");
                });
            });
        });
    }

    private void nav(LinearLayout bar, String label, String target) {
        Button b = OwnerUi.button(bar, label, target.equals(tab), () -> load(target));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(OwnerUi.dp(a, 2), 0, OwnerUi.dp(a, 2), 0);
        b.setLayoutParams(lp);
        b.setPadding(3, 6, 3, 6);
    }

    private LinearLayout detail(String title) {
        String from = tab;
        a.page("MedConnect", () -> load(from));
        return a.card(title);
    }

    private void customer() {
        LinearLayout box = a.card("Medicine request · Sukkur");
        a.text(box, state.optBoolean("medicineLive")
                ? "Only reviewed, low-risk nonprescription products can match. Prescription and controlled medicines are excluded."
                : "Medicine orders are closed. You can still prepare a private draft on this phone.");
        a.button(box, "Open private draft", this::draft);
        if (state.optBoolean("live")) {
            a.button(box, "Request household supplies", this::supply);
        } else {
            a.text(box, "Supply requests require local clearance and a verified pharmacy.");
        }
        JSONArray orders = rows(state, "orders");
        for (int i = 0; i < orders.length(); i++) customerOrder(orders.optJSONObject(i));
    }

    private void local(boolean read, JSONObject draft, Consumer<JSONObject> done) {
        int screen = a.epoch;
        String member = a.user.optString("id");
        LOCAL.execute(() -> {
            try {
                ExploreDraft vault = new ExploreDraft(a.getApplicationContext(), member);
                if (!read) vault.save(draft);
                JSONObject result = read ? vault.read() : draft;
                a.runOnUiThread(() -> {
                    if (screen == a.epoch && !a.isDestroyed() && !a.isFinishing()
                            && a.user != null && member.equals(a.user.optString("id"))) done.accept(result);
                });
            } catch (Exception error) {
                a.runOnUiThread(() -> {
                    if (screen != a.epoch || a.isDestroyed() || a.isFinishing()) return;
                    a.toast("Cannot access the encrypted draft on this device.");
                    if (read) a.button(a.body, "Remove unreadable draft", this::removeDraft);
                });
            }
        });
    }

    private void removeDraft() {
        a.confirm("Remove private draft?", "This clears the saved medicine draft on this phone.",
                () -> local(false, null, ignored -> { a.toast("Draft removed."); open(); }));
    }

    private void draft() {
        LinearLayout box = detail("Private medicine draft");
        a.text(box, "One encrypted draft stays on this phone for this account. Leave out names, prescriptions and patient information.");
        local(true, null, previous -> {
            JSONObject d = previous == null ? a.obj() : previous;
            EditText medicine = field(box, "Exact medicine name", 80);
            medicine.setText(d.optString("medicine"));
            EditText strength = field(box, "Strength", 40);
            strength.setText(d.optString("strength"));
            EditText form = field(box, "Dosage form", 40);
            form.setText(d.optString("form"));
            EditText qty = number(box, "Packs (1–10)", false, d.optString("qty", "1"));
            Spinner area = area(box, d.optString("area"));
            Supplier<JSONObject> collect = () -> a.obj("medicine", value(medicine), "strength", value(strength),
                    "form", value(form), "qty", integer(qty, 1, 10), "area", selected(area));
            action(box, previous == null ? "Save on this phone" : "Replace private draft", () ->
                    local(false, collect.get(), saved -> { a.toast("Draft saved privately."); open(); }));
            if (state.optBoolean("medicineLive")) {
                a.text(box, "Checking sends a product identifier, quantity and area to Slashview. This can identify your medicine. Pharmacies receive details only after you confirm a match.");
                action(box, "Save and check exact match", () -> local(false, collect.get(), this::match));
            }
            if (previous != null) a.button(box, "Remove local draft", this::removeDraft);
        });
    }

    // Match the JSON and byte format used by the worker, including unescaped slashes.
    static String matchKey(JSONObject draft) {
        JSONArray parts = new JSONArray();
        for (String field : new String[]{"medicine", "strength", "form"})
            parts.put(draft.optString(field).trim().toLowerCase(Locale.ROOT));
        String canonical = parts.toString().replace("\\/", "/");
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder();
            for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 255));
            return out.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void match(JSONObject draft) {
        String key = matchKey(draft), area = draft.optString("area");
        int qty = draft.optInt("qty");
        a.call("med.match", a.obj("consent", true, "key", key, "qty", qty, "area", area), result -> {
            JSONObject hit = result.optJSONObject("match");
            if (hit == null) { a.toast("No eligible match. Draft saved privately."); return; }
            LinearLayout box = detail("Confirm exact match");
            a.text(box, qty + " × " + hit.optString("label") + " · " + area);
            a.text(box, "Maximum " + cash(hit.optLong("mrp_paisa")) + " per pack. Check name, strength, dosage form and pack size.");
            submit(box, "Request pharmacy quotes", "reserve",
                    "Share this exact product, quantity and area for one hour with verified local pharmacies. No substitutions.",
                    () -> a.obj("consent", true, "key", key, "qty", qty, "area", area,
                            "reference", hit.optString("reference"), "mrp", hit.optLong("mrp_paisa")));
        });
    }

    private void supply() {
        LinearLayout box = detail("Household supplies · Sukkur");
        Spinner item = select(box, "Non-drug supply", rows(state, "items"), null);
        EditText qty = number(box, "Quantity (1–10)", false, "1");
        Spinner area = area(box, null);
        submit(box, "Request quotes", "request", "Share this supply, quantity and area with verified local pharmacies for one hour.",
                () -> a.obj("item", selected(item), "area", selected(area), "qty", integer(qty, 1, 10), "consent", true));
    }

    private void customerOrder(JSONObject order) {
        LinearLayout box = a.card(title(order));
        String status = order.optString("state");
        boolean expired = status.equals("open") && order.optLong("expires") <= state.optLong("now");
        a.text(box, date(order.optLong("created")) + " · " + (expired ? "Expired" : status));
        if (expired) return;
        String id = order.optString("id");
        JSONArray offers = rows(state, "offers");
        boolean open = status.equals("open");
        if (open) a.text(box, "Closes " + date(order.optLong("expires")) + " · Lowest total first");
        int count = 0;
        for (int i = 0; i < offers.length(); i++) {
            JSONObject offer = offers.optJSONObject(i);
            if (!id.equals(offer.optString("request"))) continue;
            count++;
            if (open) {
                a.button(box, offer.optString("shop") + " · " + cash(offer.optLong("total"))
                        + " · " + offer.optInt("eta") + " min", () -> choose(order, offer));
            } else {
                a.text(box, "Order " + id + " · " + date(order.optLong("accepted")));
                a.text(box, offer.optString("shop"));
                cost(box, offer, order.optInt("qty"));
                if (!offer.isNull("phone")) a.text(box, "Store phone " + offer.optString("phone"));
            }
        }
        if (open && count == 0) a.text(box, "No current offers. Refresh to check.");
        if (status.equals("dispatched")) advance(box, id, "completed", "Confirm received");
        if (status.equals("completed")) {
            if (order.optInt("stars") > 0) a.text(box, "Rated " + order.optInt("stars") + "/5");
            else {
                Spinner stars = select(box, "Stars", new JSONArray().put(1).put(2).put(3).put(4).put(5), null);
                submit(box, "Rate delivery", "rate", null, () -> a.obj("id", id, "stars", Integer.parseInt(selected(stars))));
            }
        }
        if (!order.isNull("chosen")) support(box, id);
        if (open || status.equals("accepted") || status.equals("preparing"))
            advance(box, id, "cancelled", open ? "Cancel request" : "Cancel order");
    }

    private void choose(JSONObject order, JSONObject offer) {
        LinearLayout box = detail(offer.optString("shop"));
        a.text(box, title(order));
        cost(box, offer, order.optInt("qty"));
        a.text(box, "Valid until " + date(offer.optLong("expires")) + " · "
                + (offer.isNull("rating") ? "New pharmacy" : offer.optString("rating") + "/5"));
        EditText address = field(box, "Delivery address in " + order.optString("area"), 180);
        EditText phone = field(box, "Mobile number", 18);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        submit(box, "Choose and order · " + cash(offer.optLong("total")), "accept",
                "Share my address and phone with " + offer.optString("shop")
                        + " for delivery for up to 24 hours and pay the quoted total on arrival.",
                () -> a.obj("id", offer.optString("id"), "total", offer.optLong("total"),
                        "address", value(address), "phone", value(phone), "consent", true));
    }

    private void support(LinearLayout box, String id) {
        JSONArray reports = rows(state, "support");
        for (int i = 0; i < reports.length(); i++) {
            JSONObject report = reports.optJSONObject(i);
            if (!id.equals(report.optString("request"))) continue;
            a.text(box, report.optString("reason") + " · " + (report.isNull("resolved") ? "Sent for review" : "Closed"));
            return;
        }
        a.button(box, "Report a problem", () -> {
            LinearLayout form = detail("Order " + id);
            a.text(form, "The owner receives your name, pharmacy, order reference and reason. The report excludes the delivery address.");
            Spinner reason = select(form, "Reason", rows(state, "reasons"), null);
            submit(form, "Send to owner", "report", null, () -> a.obj("id", id, "reason", selected(reason)));
        });
    }

    private void advance(LinearLayout box, String id, String next, String label) {
        a.button(box, label, () -> a.confirm(label + "?", "Order reference " + id,
                () -> write("advance", a.obj("id", id, "state", next))));
    }

    private void pharmacy() {
        JSONObject store = state.optJSONObject("partner");
        String status = store == null ? "" : store.optString("status");
        boolean expired = store != null && store.optString("expiry").compareTo(state.optString("today")) < 0;
        if (store != null) {
            LinearLayout box = a.card(store.optString("shop"));
            a.text(box, store.optString("area") + " · " + (expired ? "Expired" : status)
                    + " · Licence ends " + store.optString("expiry"));
        }
        if (store == null || status.equals("rejected") || status.equals("revoked")) {
            application();
        } else if (!status.equals("verified") || expired || !state.optBoolean("live")) {
            a.text(a.body, "The pharmacy inbox opens after verification and local clearance. Contact the owner for renewal.");
        } else {
            a.call("med.inbox", a.obj(), this::inbox);
        }
    }

    private void application() {
        LinearLayout box = a.card("Apply as a pharmacy");
        a.text(box, "Sukkur, Sindh only. The owner reviews these business details privately before granting access.");
        EditText shop = field(box, "Registered pharmacy name", 100);
        EditText premises = field(box, "Licensed premises in Sukkur", 180);
        EditText licence = field(box, "Sindh drug sale licence number", 60);
        EditText expiry = field(box, "Licence expiry", 10);
        expiry.setFocusable(false);
        expiry.setOnClickListener(v -> {
            Calendar day = Calendar.getInstance(TimeZone.getTimeZone("Asia/Karachi"));
            day.add(Calendar.DAY_OF_MONTH, 1);
            new DatePickerDialog(a, (picker, y, m, d) ->
                    expiry.setText(String.format(Locale.ROOT, "%04d-%02d-%02d", y, m + 1, d)),
                    day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH)).show();
        });
        EditText pharmacist = field(box, "Authorized pharmacist", 100);
        EditText registration = field(box, "Pharmacist registration", 60);
        EditText phone = field(box, "Business mobile number", 18);
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        Spinner area = area(box, null);
        submit(box, "Submit for verification", "apply",
                "I am authorized to represent this pharmacy and consent to licence checks and sharing the business phone with confirmed customers.",
                () -> a.obj("shop", value(shop), "premises", value(premises), "licence", value(licence),
                        "expiry", value(expiry), "pharmacist", value(pharmacist), "registration", value(registration),
                        "phone", value(phone), "area", selected(area), "jurisdiction", CITY, "consent", true));
    }

    private void inbox(JSONObject data) {
        JSONArray orders = rows(data, "orders"), requests = rows(data, "requests");
        long total = 0;
        int count = 0;
        for (int i = 0; i < orders.length(); i++) {
            JSONObject order = orders.optJSONObject(i);
            if ("completed".equals(order.optString("state"))) { count++; total += order.optLong("total"); }
        }
        a.text(a.card("Delivery history"), "Latest " + orders.length() + " orders · " + count + " completed · " + cash(total) + " completed total");
        LinearLayout area = a.card("Area requests");
        if (requests.length() == 0) a.text(area, "No active requests in this area.");
        for (int i = 0; i < requests.length(); i++) {
            JSONObject request = requests.optJSONObject(i);
            if (!request.isNull("quoted")) a.text(area, title(request) + " · Offer submitted");
            else a.button(area, title(request) + " · Closes " + date(request.optLong("expires")), () -> quote(request));
        }
        for (int i = 0; i < orders.length(); i++) {
            JSONObject order = orders.optJSONObject(i);
            String id = order.optString("id"), status = order.optString("state");
            LinearLayout box = a.card(title(order));
            a.text(box, status + " · " + date(order.optLong("accepted")) + " · " + id);
            cost(box, order, order.optInt("qty"));
            if (!order.isNull("phone")) a.text(box, order.optString("address") + " · " + order.optString("phone"));
            if (status.equals("accepted")) {
                submit(box, "Start preparing", "advance",
                        "I verified the exact item, source, expiry, storage, delivery and applicable pharmacist checks. No substitutions.",
                        () -> a.obj("id", id, "state", "preparing", "consent", true));
            }
            if (status.equals("preparing")) advance(box, id, "dispatched", "Mark dispatched");
            if (status.equals("accepted") || status.equals("preparing")) advance(box, id, "cancelled", "Cancel order");
            support(box, id);
        }
    }

    private void quote(JSONObject request) {
        LinearLayout box = detail(title(request));
        a.text(box, "Closes " + date(request.optLong("expires")));
        boolean pack = !request.isNull("cap");
        long cap = pack ? request.optLong("cap") : 1000000L;
        if (pack) a.text(box, "Maximum " + cash(cap) + " per pack. Match the exact reviewed product and pack. No substitutions.");
        EditText unit = number(box, pack ? "Pack price in PKR" : "Unit price in PKR", true, "");
        EditText fee = number(box, "Delivery fee in PKR", true, "0");
        EditText eta = number(box, "Arrival in minutes (10–240)", false, "");
        CheckBox consent = check(box, "I confirm stock, pricing and delivery. No additional charges. This offer lasts up to 15 minutes.");
        action(box, "Review offer", () -> {
            if (!consent.isChecked()) { a.toast("Please confirm before continuing."); return; }
            long price = paisa(unit, 1, cap), charge = paisa(fee, 0, 100000);
            int minutes = integer(eta, 10, 240);
            a.confirm("Submit offer?", cash(price * request.optInt("qty") + charge) + " including delivery · " + minutes + " min",
                    () -> write("quote", a.obj("id", request.optString("id"), "unit", price, "fee", charge, "eta", minutes, "consent", true)));
        });
    }

    private void admin(JSONObject data) {
        boolean enabled = data.optBoolean("enabled");
        JSONObject stats = data.optJSONObject("stats");
        LinearLayout box = a.card("Sukkur pharmacy pilot · " + (enabled ? "Enabled" : "Closed"));
        if (stats != null) a.text(box, stats.optInt("requests") + " requests · " + stats.optInt("selected")
                + " selected · " + stats.optInt("completed") + " completed");
        a.text(box, "Medicine matching also requires separate server approval and current product reviews. This switch alone cannot release medicines.");
        EditText evidence = field(box, "Review reference or decision reason", 140);
        submit(box, enabled ? "Pause pilot" : "Enable pilot", "policy",
                enabled ? null : "I have documented local clearance for the enabled categories and cash delivery, and verified at least one pharmacy.",
                () -> a.obj("enabled", !enabled, "evidence", value(evidence), "consent", !enabled));

        JSONArray reports = rows(data, "reports");
        for (int i = 0; i < reports.length(); i++) {
            JSONObject report = reports.optJSONObject(i);
            LinearLayout issue = a.card(report.optString("reason"));
            a.text(issue, report.optString("name") + " · " + report.optString("shop") + " · " + report.optString("request"));
            a.button(issue, "Mark resolved", () -> a.confirm("Resolve report?", report.optString("reason"),
                    () -> write("resolve", a.obj("id", report.optString("id")))));
        }
        LinearLayout list = a.card("Licence review");
        a.text(list, "Verify original documents independently before approval.");
        JSONArray partners = rows(data, "partners");
        if (partners.length() == 0) a.text(list, "No applications yet.");
        for (int i = 0; i < partners.length(); i++) {
            JSONObject partner = partners.optJSONObject(i);
            a.button(list, partner.optString("shop") + " · " + partner.optString("status"), () -> review(partner));
        }
    }

    private void review(JSONObject partner) {
        String status = partner.optString("status"), id = partner.optString("id");
        LinearLayout box = detail(partner.optString("shop") + " · " + status);
        a.text(box, partner.optString("name") + " · " + partner.optString("premises") + " · "
                + partner.optString("area") + " · " + partner.optString("phone"));
        a.text(box, CITY + " · " + partner.optString("licence") + " · expires " + partner.optString("expiry"));
        a.text(box, partner.optString("pharmacist") + " · " + partner.optString("registration"));
        boolean pending = status.equals("pending");
        if (!pending && !status.equals("verified")) return;
        EditText evidence = field(box, "Review reference or decision reason", 140);
        if (pending) {
            submit(box, "Approve pharmacy", "review",
                    "I independently verified the licence, expiry, jurisdiction, pharmacist, premises and service area.",
                    () -> a.obj("id", id, "status", "verified", "consent", true, "evidence", value(evidence)));
        }
        String label = pending ? "Reject application" : "Revoke approval";
        action(box, label, () -> {
            String reason = value(evidence);
            a.confirm(label + "?", partner.optString("shop"),
                    () -> write("review", a.obj("id", id, "status", pending ? "rejected" : "revoked", "evidence", reason)));
        });
    }
}
