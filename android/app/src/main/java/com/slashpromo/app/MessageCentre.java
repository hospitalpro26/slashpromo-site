package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.function.Consumer;

final class MessageCentre {
    private static final String API = "/v1/messages";
    private static final String[] SUBJECTS = {"Complaint", "Suggestion", "Feedback", "Renewal", "Other"};
    private final Activity activity;
    private final LinearLayout panel;
    private final TextView status;
    private final AccountClient client;
    private final ExecutorService worker;
    private final boolean notifications, ownerWorkspace;
    private final String session;
    private final Consumer<String> onAccessEnded;
    private boolean owner, sent, loading, mutationInFlight;
    private volatile boolean closed;
    private int version;
    private String page = "inbox";
    private String conversationId = "";
    private Runnable backAction;
    private EditText draftField, titleField;
    private AlertDialog modal;

    MessageCentre(Activity activity, LinearLayout parent, TextView status,
                  AccountClient client, ExecutorService worker, boolean notifications) {
        this(activity, parent, status, client, worker, notifications, false);
    }

    MessageCentre(Activity activity, LinearLayout parent, TextView status,
                  AccountClient client, ExecutorService worker, boolean notifications, boolean ownerWorkspace) {
        this(activity, parent, status, client, worker, notifications, ownerWorkspace, null);
    }

    MessageCentre(Activity activity, LinearLayout parent, TextView status,
                  AccountClient client, ExecutorService worker, boolean notifications, boolean ownerWorkspace,
                  Consumer<String> onAccessEnded) {
        this.activity = activity;
        this.status = status;
        this.client = client;
        this.worker = worker;
        this.notifications = notifications;
        this.ownerWorkspace = ownerWorkspace;
        this.session = client.session();
        this.onAccessEnded = onAccessEnded;
        panel = new LinearLayout(activity);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setSaveFromParentEnabled(false);
        parent.addView(panel);
        panel.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) { close(); }
        });
    }

    void close() {
        closed = true;
        version++;
        if (modal != null) { modal.dismiss(); modal = null; }
        draftField = null;
        titleField = null;
    }

    boolean onBackPressed() {
        if (page.equals("inbox") || closed || backAction == null) return false;
        if (loading && mutationInFlight) {
            status.setText("Sending… please wait for the delivery result.");
            return true;
        }
        if (modal != null && modal.isShowing()) return true;
        Runnable goBack = backAction;
        if (page.equals("compose") && ((draftField != null && draftField.length() > 0)
                || (titleField != null && titleField.length() > 0))) {
            modal = new AlertDialog.Builder(activity).setTitle("Discard this draft?")
                .setMessage("The text in this composer will be removed.")
                .setNegativeButton("Keep writing", (dialog, which) -> modal = null)
                .setPositiveButton("Discard", (dialog, which) -> {
                    modal = null;
                    cancelPendingView();
                    goBack.run();
                }).create();
            modal.show();
        } else {
            cancelPendingView();
            goBack.run();
        }
        return true;
    }

    private void cancelPendingView() {
        version++;
        loading = false;
        setBusy(panel, false);
    }

    void open() {
        if (closed) return;
        if (panel.getChildCount() == 0) {
            text(notifications ? "Loading notifications…" : "Loading conversations…");
            button("Retry", this::open);
        }
        inbox(0);
    }

    /** Toolbar refresh keeps a composition or recipient search intact. */
    void refresh() {
        if (closed || loading) return;
        if (page.equals("compose")) {
            status.setText("Your draft is open. Send it or use Back when you are finished.");
        } else if (page.equals("members")) {
            status.setText("Enter a name or email and tap Find member to update the results.");
        } else if (page.equals("conversation") && !conversationId.isEmpty()) {
            conversation(conversationId, 0);
        } else open();
    }

    private void clearPanel(String nextPage, Runnable back) {
        version++;
        page = nextPage;
        backAction = back;
        draftField = null;
        titleField = null;
        panel.removeAllViews();
        status.setText("");
    }

    private void inbox(long before) {
        String suffix = cursor(before);
        if (notifications) suffix += suffix.isEmpty() ? "?notifications=1" : "&notifications=1";
        if (sent) suffix += suffix.isEmpty() ? "?sent=1" : "&sent=1";
        request(API + suffix, null, data -> {
            clearPanel("inbox", null);
            if (notifications && !data.optBoolean("notificationsSupported")) {
                empty("Notifications are unavailable", "Try again when the service is available.");
                button("Retry", this::open);
                return;
            }
            owner = data.optBoolean("owner");
            if (ownerWorkspace && !owner) { accessEnded("Owner access is required. Return to Owner Centre and refresh."); return; }
            if (ownerWorkspace) {
                ownerActions();
                OwnerUi.gap(panel, 6);
                tabs();
            } else {
                text(sent ? "Sent" : "Inbox");
                button("Refresh", this::open);
                if (!notifications || owner) button(sent ? "View inbox" : "View sent", () -> { sent = !sent; open(); });
                if (owner || !notifications) {
                    String label = notifications ? "Notify one member" : owner ? "Message a member" : "New message";
                    button(label, () -> { if (owner) findMember(""); else compose("", "", "", "", false); });
                }
                if (owner) button(notifications ? "Notify all members" : "Broadcast to members",
                    () -> compose("", "", "All approved members", "", true));
            }
            JSONArray threads = data.optJSONArray("threads");
            if (threads == null || threads.length() == 0) {
                empty(before > 0 ? "No more items on this page" : sent ? "Nothing sent yet"
                    : notifications ? "No notifications yet" : "Your inbox is clear",
                    sent ? "Your sent updates will appear here."
                        : notifications ? "Send an announcement to one member or all approved members."
                        : "Member conversations will appear here when they contact you.");
            } else for (int i = 0; i < threads.length(); i++) {
                JSONObject thread = threads.optJSONObject(i);
                if (thread == null) continue;
                String member = thread.optString("member_name");
                int unread = thread.optInt("unread");
                String title = threadTitle(thread);
                if (ownerWorkspace) {
                    LinearLayout card = OwnerUi.card(panel);
                    OwnerUi.text(card, title, 17, OwnerUi.INK, true);
                    OwnerUi.gap(card, 7);
                    OwnerUi.text(card, member.isEmpty() ? "Member conversation" : member, 14, OwnerUi.MUTED, false);
                    OwnerUi.gap(card, 12);
                    TextView badge = OwnerUi.badge(activity, unread > 0 ? unread + " unread" : "Open conversation",
                        unread > 0 ? OwnerUi.TEAL : OwnerUi.BLUE, unread > 0 ? OwnerUi.MINT : OwnerUi.PALE_BLUE);
                    card.addView(badge, new LinearLayout.LayoutParams(-2, -2));
                    card.setTag("owner_thread_" + thread.optString("id"));
                    OwnerUi.clickable(card, OwnerUi.WHITE, 18, OwnerUi.BORDER,
                        () -> { if (!loading) conversation(thread.optString("id"), 0); });
                } else button(title + (owner ? " · " + member : "") + (unread > 0 ? " · " + unread + " unread" : ""),
                    () -> conversation(thread.optString("id"), 0));
            }
            long next = data.optLong("next");
            if (next > 0) button(notifications ? "Older notifications" : "Older conversations", () -> inbox(next));
        });
    }

    private void ownerActions() {
        LinearLayout card = OwnerUi.card(panel);
        OwnerUi.text(card, notifications ? "Send an announcement" : "Start a conversation", 19, OwnerUi.INK, true);
        OwnerUi.gap(card, 6);
        OwnerUi.text(card, notifications ? "Choose one member or everyone approved."
            : "Support a member or share a message with everyone.", 14, OwnerUi.MUTED, false);
        actionPair(card, notifications ? "One member" : "New message", () -> findMember(""),
            notifications ? "All members" : "Broadcast", () -> compose("", "", "All approved members", "", true));
    }

    private void tabs() {
        LinearLayout row = OwnerUi.row(activity);
        panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < 2; i++) {
            boolean targetSent = i == 1;
            LinearLayout cell = OwnerUi.column(activity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 0) params.setMarginEnd(OwnerUi.dp(activity, 8));
            row.addView(cell, params);
            Button tab = OwnerUi.button(cell, targetSent ? "Sent" : "Inbox", sent == targetSent,
                () -> { if (!loading && sent != targetSent) { sent = targetSent; open(); } });
            tab.setSelected(sent == targetSent);
            tab.setTag(targetSent ? "owner_message_tab_sent" : "owner_message_tab_inbox");
        }
        OwnerUi.gap(panel, 14);
        LinearLayout heading = OwnerUi.row(activity);
        panel.addView(heading, new LinearLayout.LayoutParams(-1, -2));
        TextView title = OwnerUi.text(activity, sent ? "Sent updates" : "Recent conversations", 17, OwnerUi.INK, true);
        heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        View refresh = OwnerUi.iconButton(activity, "refresh", "Refresh messages", () -> { if (!loading) open(); });
        heading.addView(refresh, new LinearLayout.LayoutParams(OwnerUi.dp(activity, 48), OwnerUi.dp(activity, 48)));
        OwnerUi.gap(panel, 8);
    }

    private void actionPair(LinearLayout parent, String first, Runnable firstAction, String second, Runnable secondAction) {
        LinearLayout row = OwnerUi.row(activity);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < 2; i++) {
            LinearLayout cell = OwnerUi.column(activity);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 0) params.setMarginEnd(OwnerUi.dp(activity, 8));
            row.addView(cell, params);
            Runnable action = i == 0 ? firstAction : secondAction;
            OwnerUi.button(cell, i == 0 ? first : second, i == 0, () -> { if (!loading) action.run(); });
        }
    }

    private void findMember(String query) {
        clearPanel("members", this::open);
        button("Back to inbox", this::onBackPressed);
        LinearLayout form = ownerWorkspace ? OwnerUi.card(panel) : panel;
        if (ownerWorkspace) {
            OwnerUi.text(form, "Choose a recipient", 21, OwnerUi.INK, true);
            OwnerUi.gap(form, 7);
            OwnerUi.text(form, "Search approved members by name or email.", 14, OwnerUi.MUTED, false);
        }
        EditText search = field(form, "Member name or email", false, 100);
        search.setText(query);
        LinearLayout results = new LinearLayout(activity);
        results.setOrientation(LinearLayout.VERTICAL);
        button(form, "Find member", true, () -> {
            String input = search.getText().toString().trim();
            if (input.length() < 2) { status.setText("Enter at least two characters."); return; }
            String encoded;
            try { encoded = URLEncoder.encode(input, "UTF-8"); }
            catch (java.io.UnsupportedEncodingException e) { throw new IllegalStateException(e); }
            request(API + "/members?q=" + encoded, null, data -> {
                results.removeAllViews();
                JSONArray members = data.optJSONArray("members");
                if (members == null || members.length() == 0) {
                    status.setText("No matching approved members. Try a different name or email.");
                    return;
                }
                if (ownerWorkspace) {
                    OwnerUi.text(results, "Select a member", 17, OwnerUi.INK, true);
                    OwnerUi.gap(results, 10);
                }
                for (int i = 0; i < members.length(); i++) {
                    JSONObject member = members.optJSONObject(i);
                    if (member == null) continue;
                    String name = member.optString("name") + " · " + member.optString("email");
                    button(results, name, false, () -> compose("", member.optString("id"), name, input, false));
                }
                if (members.length() >= 20 && ownerWorkspace)
                    OwnerUi.text(results, "Showing up to 20 results. Refine your search if needed.", 13, OwnerUi.MUTED, false);
            });
        });
        panel.addView(results);
    }

    private void conversation(String id, long before) {
        request(API + "/" + id + cursor(before), null, data -> {
            clearPanel("conversation", this::open);
            conversationId = id;
            button("Back to inbox", this::onBackPressed);
            String subject = threadTitle(data.optJSONObject("thread"));
            if (ownerWorkspace) {
                LinearLayout card = OwnerUi.card(panel);
                OwnerUi.label(card, notifications ? "NOTIFICATION" : "CONVERSATION");
                OwnerUi.gap(card, 7);
                OwnerUi.text(card, subject, 21, OwnerUi.INK, true);
            } else text(subject);
            button("Refresh conversation", () -> conversation(id, 0));
            long next = data.optLong("next");
            if (next > 0) button("Older messages", () -> conversation(id, next));
            JSONArray messages = data.optJSONArray("messages");
            long readThrough = 0;
            if (messages != null) for (int i = 0; i < messages.length(); i++) {
                JSONObject message = messages.optJSONObject(i);
                if (message == null) continue;
                boolean admin = message.optString("author").equals("admin");
                String author = admin ? "Admin" : "Member";
                String date = message.optString("created_at");
                if (date.length() >= 16) date = date.substring(0, 16).replace('T', ' ') + " UTC";
                if (ownerWorkspace) {
                    LinearLayout card = OwnerUi.card(panel);
                    card.setBackground(OwnerUi.background(activity, admin ? OwnerUi.PALE_BLUE : OwnerUi.WHITE, 18, OwnerUi.BORDER));
                    OwnerUi.text(card, author + " · " + date, 12, OwnerUi.MUTED, true);
                    OwnerUi.gap(card, 10);
                    OwnerUi.text(card, message.optString("body"), 16, OwnerUi.INK, false);
                } else text(author + " · " + date + "\n" + message.optString("body"));
                readThrough = Math.max(readThrough, message.optLong("sequence"));
            }
            button(panel, "Reply", true, () -> compose(id, "", subject, "", false));
            if (before == 0 && readThrough > 0) {
                final JSONObject receipt = payload("readThrough", readThrough);
                worker.execute(() -> {
                    try { if (!closed && session.equals(client.session()) && !session.isEmpty())
                        client.request(API + "/" + id, receipt, session); }
                    catch (Exception ignored) { /* The next visit retries the read receipt. */ }
                });
            }
        });
    }

    private static String threadTitle(JSONObject thread) {
        if (thread == null) return "Conversation";
        return thread.isNull("notification_title") ? thread.optString("subject", "Conversation")
            : thread.optString("notification_title");
    }

    private void compose(String thread, String recipient, String title, String query, boolean broadcast) {
        boolean reply = !thread.isEmpty();
        Runnable back = () -> {
            if (reply) conversation(thread, 0);
            else if (owner && !broadcast) findMember(query);
            else open();
        };
        clearPanel("compose", back);
        button("Cancel", this::onBackPressed);
        LinearLayout form = ownerWorkspace ? OwnerUi.card(panel) : panel;
        boolean notification = notifications && !reply;
        if (ownerWorkspace) {
            OwnerUi.text(form, reply ? "Write a reply" : notification ? "New notification" : "New message", 22, OwnerUi.INK, true);
            OwnerUi.gap(form, 18);
            OwnerUi.label(form, reply ? "CONVERSATION" : "TO");
            OwnerUi.gap(form, 6);
            OwnerUi.text(form, title.isEmpty() ? "Slashview support" : title, 15, OwnerUi.INK, true);
            OwnerUi.gap(form, 18);
        } else if (!title.isEmpty()) text(title);
        if (ownerWorkspace) OwnerUi.text(form, "Messages are stored by Slashview for support. Keep patient details, payment information and passwords out of messages.", 13, OwnerUi.MUTED, false);
        else text("Messages are stored by Slashview for support. Avoid sharing passwords, payment details or patient information.");
        EditText notificationTitle = notification ? field(form, "Notification title", false, 80) : null;
        titleField = notificationTitle;
        Spinner subject = new Spinner(activity);
        if (!reply && !notification) {
            ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, SUBJECTS);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            subject.setAdapter(adapter);
            subject.setContentDescription("Message subject");
            if (ownerWorkspace) {
                OwnerUi.gap(form, 18);
                OwnerUi.label(form, "SUBJECT");
                subject.setMinimumHeight(OwnerUi.dp(activity, 52));
                subject.setBackground(OwnerUi.background(activity, OwnerUi.BACKGROUND, 12, OwnerUi.BORDER));
            }
            form.addView(subject, new LinearLayout.LayoutParams(-1, -2));
        }
        EditText draft = field(form, "Message (up to 2,000 characters)", true, 2000);
        draftField = draft;
        String[] lastPayload = {"", ""};
        button(form, notification ? "Send notification" : "Send message", true, () -> {
            String body = draft.getText().toString().trim();
            if (body.isEmpty()) { status.setText("Enter a message."); draft.requestFocus(); return; }
            JSONObject message = payload("body", body);
            if (!reply) {
                put(message, "subject", notification ? "Other" : subject.getSelectedItem().toString());
                put(message, "recipient", recipient);
            }
            if (notification) {
                String headline = notificationTitle.getText().toString().trim();
                if (headline.isEmpty()) { status.setText("Enter a notification title."); notificationTitle.requestFocus(); return; }
                put(message, "notificationTitle", headline);
            }
            String snapshot = message.toString();
            if (!snapshot.equals(lastPayload[0])) { lastPayload[0] = snapshot; lastPayload[1] = UUID.randomUUID().toString(); }
            put(message, "id", lastPayload[1]);
            if (broadcast) {
                put(message, "confirmed", true);
                modal = new AlertDialog.Builder(activity).setTitle(notification ? "Notify all members?" : "Send broadcast?")
                    .setMessage("Each approved member will receive a private copy.")
                    .setNegativeButton("Cancel", (dialog, which) -> modal = null)
                    .setPositiveButton(notification ? "Send notification" : "Send broadcast", (dialog, which) -> {
                        modal = null;
                        request(API + "/broadcast", message, response -> {
                            clearPanel("success", this::open);
                            empty("Update sent", "Delivered to " + response.optInt("recipient_count") + " approved members.");
                            button("Back to inbox", this::open);
                        });
                    }).create();
                modal.show();
            } else request(reply ? API + "/" + thread : API, message,
                response -> conversation(response.optString("id"), 0));
        });
    }

    private boolean ready() {
        if (closed || activity.isFinishing() || activity.isDestroyed()) return false;
        if (session.isEmpty() || !session.equals(client.session())) {
            accessEnded("Your sign-in changed. Return to your account and reopen this workspace.");
            return false;
        }
        return true;
    }

    private void accessEnded(String message) {
        boolean notifyParent = ownerWorkspace && !closed && panel.isAttachedToWindow()
            && !activity.isFinishing() && !activity.isDestroyed();
        clearPanel("inbox", null);
        empty("Sign-in check required", message);
        status.setText(message);
        closed = true;
        loading = false;
        if (notifyParent && onAccessEnded != null) onAccessEnded.accept(message);
    }

    private void request(String path, JSONObject body, Consumer<JSONObject> success) {
        if (loading || !ready()) return;
        loading = true;
        mutationInFlight = body != null;
        int requestedVersion = version;
        status.setText(body == null ? "Loading…" : "Sending…");
        setBusy(panel, true);
        worker.execute(() -> {
            JSONObject result = null;
            String error = "";
            boolean denied = false;
            try {
                if (closed) return;
                if (!session.equals(client.session())) throw new SecurityException("Account changed");
                AccountClient.Result response = client.request(path, body, session);
                if (response.ok()) result = response.body;
                else if (response.status == 401) { error = "Your session ended. Sign in again."; denied = true; }
                else if (response.status == 403 && ownerWorkspace) { error = "Owner access is unavailable. Return to your account and refresh."; denied = true; }
                else error = response.body.optString("error", "Request failed. Please try again.");
            } catch (Exception e) {
                error = body == null ? "Could not load messages. Check your connection and try again."
                    : "Could not confirm delivery. Your draft is still here; retrying the same message will not duplicate it.";
            }
            final JSONObject data = result;
            final String message = error;
            final boolean accessDenied = denied;
            activity.runOnUiThread(() -> {
                if (closed || requestedVersion != version || activity.isDestroyed() || activity.isFinishing()
                        || !panel.isAttachedToWindow()) return;
                loading = false;
                mutationInFlight = false;
                setBusy(panel, false);
                if (!session.equals(client.session())) { accessEnded("Your sign-in changed. Reopen this workspace."); return; }
                if (accessDenied) { accessEnded(message); return; }
                status.setText(message);
                if (data != null) success.accept(data);
            });
        });
    }

    private void setBusy(View view, boolean busy) {
        if (view.isClickable() || view instanceof EditText || view instanceof Spinner) {
            view.setEnabled(!busy);
            view.setAlpha(busy ? 0.55f : 1f);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) setBusy(group.getChildAt(i), busy);
        }
    }

    private Button button(String label, Runnable action) { return button(panel, label, false, action); }

    private Button button(LinearLayout parent, String label, boolean primary, Runnable action) {
        Runnable guarded = () -> { if (!loading && ready()) action.run(); };
        if (ownerWorkspace) return OwnerUi.button(parent, label, primary, guarded);
        Button button = new Button(activity);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(view -> guarded.run());
        parent.addView(button);
        return button;
    }

    private void text(String value) {
        if (ownerWorkspace) { OwnerUi.text(panel, value, 15, OwnerUi.MUTED, false); OwnerUi.gap(panel, 8); return; }
        TextView view = new TextView(activity);
        view.setText(value);
        view.setTextSize(16);
        view.setPadding(0, 8, 0, 8);
        panel.addView(view);
    }

    private void empty(String title, String description) {
        if (!ownerWorkspace) { text(title + ". " + description); return; }
        LinearLayout card = OwnerUi.card(panel);
        OwnerUi.text(card, title, 18, OwnerUi.INK, true);
        OwnerUi.gap(card, 8);
        OwnerUi.text(card, description, 14, OwnerUi.MUTED, false);
    }

    private EditText field(LinearLayout parent, String hint, boolean multiline, int maximum) {
        EditText input = new EditText(activity);
        input.setHint(hint);
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setInputType(InputType.TYPE_CLASS_TEXT | (multiline ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maximum)});
        if (multiline) { input.setMinLines(ownerWorkspace ? 5 : 3); input.setGravity(android.view.Gravity.TOP); }
        if (ownerWorkspace) { OwnerUi.gap(parent, 12); OwnerUi.styleField(input); }
        parent.addView(input);
        return input;
    }

    private static String cursor(long before) { return before > 0 ? "?before=" + before : ""; }

    private static JSONObject payload(Object... fields) {
        JSONObject result = new JSONObject();
        for (int i = 0; i < fields.length; i += 2) put(result, (String) fields[i], fields[i + 1]);
        return result;
    }

    private static void put(JSONObject object, String key, Object value) {
        try { object.put(key, value); }
        catch (JSONException e) { throw new IllegalArgumentException(e); }
    }
}
