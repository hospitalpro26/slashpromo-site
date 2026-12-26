package com.slashpromo.app;

import android.app.AlertDialog;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Signed-in member rooms and direct messages. Conversation contents and drafts stay out of saved activity state. */
final class ExploreChat {
    private static final String[] ROOMS = {"general", "clinical", "jobs"};
    private static final String[] GROUPS = {"fcps", "mrcp", "imm", "toacs"};
    private static final String PRIVACY = "Messages are stored online. Reporting shares the selected message with the owner. Leave out patient details, contact information and book files.";
    private final ExploreActivity a;

    ExploreChat(ExploreActivity a) { this.a = a; }

    private String description(String key) {
        switch (key) {
            case "clinical": return "Use fictional teaching cases only.";
            case "jobs": return "Discuss applications and interviews.";
            case "fcps": return "Meet study partners and practise long cases.";
            case "mrcp": return "Compare revision plans and practice questions.";
            case "imm": return "Review core topics and quiz each other.";
            case "toacs": return "Practise timed stations and share feedback.";
            default: return "Meet members and share study tips.";
        }
    }

    private int dp(int value) { return OwnerUi.dp(a, value); }

    private TextView hint(LinearLayout parent, String text) {
        return OwnerUi.text(parent, text, 13, OwnerUi.MUTED, false);
    }

    private static String date(long millis) {
        return DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault()).format(new Date(millis));
    }

    private void show(AlertDialog dialog) {
        ScreenshotPolicy.protectPrivateWindow(a, dialog.getWindow());
        dialog.show();
    }

    private TextView chip(LinearLayout row, String title, boolean active, Runnable action) {
        TextView label = OwnerUi.text(a, title, 14, active ? OwnerUi.WHITE : OwnerUi.NAVY, true);
        label.setGravity(Gravity.CENTER);
        label.setMinHeight(dp(48));
        label.setPadding(dp(5), dp(6), dp(5), dp(6));
        OwnerUi.clickable(label, active ? OwnerUi.TEAL : OwnerUi.WHITE, 12, active ? 0 : OwnerUi.BORDER, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        if (row.getChildCount() > 0) params.leftMargin = dp(6);
        row.addView(label, params);
        return label;
    }

    private void tile(LinearLayout container, String title, String body, int unread, Runnable action) {
        LinearLayout card = OwnerUi.card(container);
        LinearLayout row = OwnerUi.row(a);
        card.addView(row);
        row.addView(OwnerUi.text(a, title, 17, OwnerUi.NAVY, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (unread > 0) row.addView(OwnerUi.badge(a, unread + " new", OwnerUi.TEAL, OwnerUi.MINT));
        row.addView(OwnerUi.icon(a, "chevron", OwnerUi.TEAL, OwnerUi.WHITE), new LinearLayout.LayoutParams(dp(32), dp(32)));
        if (!body.isEmpty()) hint(card, body);
        OwnerUi.clickable(card, OwnerUi.WHITE, 18, OwnerUi.BORDER, action);
    }

    private static JSONArray array(JSONObject source, String key) {
        JSONArray entries = source.optJSONArray(key);
        return entries != null ? entries : new JSONArray();
    }

    private static String badge(int n) { return n > 0 ? " (" + n + ")" : ""; }

    void open(String section, String peer) {
        open(section, peer, a::home);
    }

    void open(String section, String peer, Runnable back) {
        boolean direct = peer != null && !peer.isEmpty();
        String title = direct || section.equals("inbox") ? "Private messages"
                : section.equals("groups") ? "Study groups" : "Community chat";
        a.page(title, back);
        TextView wait = hint(a.body, "Opening conversations…");
        a.call("chat.list", a.obj(), data -> {
            wait.setVisibility(View.GONE);
            if (direct) {
                new Conversation(data, true, peer, back).open();
            } else {
                new Directory(section).open(data);
            }
        });
    }

    private final class Directory {
        private final String section;
        private final LinearLayout list = OwnerUi.column(a);
        private String previous = "";

        Directory(String section) { this.section = section; }

        void open(JSONObject data) {
            a.body.addView(list);
            render(data);
            a.repeat(10000, () -> a.poll("chat.list", a.obj(), this::render));
        }

        void render(JSONObject data) {
            String current = data.toString();
            if (previous.equals(current)) return;
            previous = current;
            list.removeAllViews();
            JSONObject rooms = data.optJSONObject("rooms");
            JSONObject counts = data.optJSONObject("counts");
            if (counts == null || rooms == null) return;
            boolean inbox = section.equals("inbox"), groups = section.equals("groups");
            int roomUnread = 0, groupUnread = 0;
            for (String key : ROOMS) roomUnread += counts.optInt("r:" + key);
            for (String key : GROUPS) groupUnread += counts.optInt("r:" + key);
            int directUnread = Math.max(0, data.optInt("unread") - roomUnread - groupUnread);
            LinearLayout nav = OwnerUi.row(a);
            list.addView(nav);
            chip(nav, "Rooms" + badge(roomUnread), !groups && !inbox, () -> ExploreChat.this.open("chat", null));
            chip(nav, "Groups" + badge(groupUnread), groups, () -> ExploreChat.this.open("groups", null));
            chip(nav, "Inbox" + badge(directUnread), inbox, () -> ExploreChat.this.open("inbox", null));
            OwnerUi.gap(list, 12);
            Runnable back = () -> ExploreChat.this.open(section, null);
            if (inbox) {
                JSONArray peers = array(data, "inbox");
                for (int i = 0; i < peers.length(); i++) {
                    JSONObject person = peers.optJSONObject(i);
                    String id = person.optString("id");
                    tile(list, person.optString("name"), "Private conversation", counts.optInt("u:" + id),
                            () -> new Conversation(data, true, id, back).open());
                }
                if (peers.length() == 0) {
                    LinearLayout empty = OwnerUi.card(list);
                    OwnerUi.text(empty, "No private messages yet", 16, OwnerUi.NAVY, true);
                    OwnerUi.gap(empty, 8);
                    hint(empty, "Start a conversation from a room, item or job listing.");
                }
            } else {
                for (String id : groups ? GROUPS : ROOMS) {
                    if (rooms.has(id)) tile(list, rooms.optString(id), description(id), counts.optInt("r:" + id),
                            () -> new Conversation(data, false, id, back).open());
                }
            }
            if (a.user.optBoolean("owner")) {
                OwnerUi.button(list, "Review reports" + badge(data.optInt("reports")), false,
                        () -> reports(rooms, back));
                OwnerUi.gap(list, 12);
            }
            JSONArray blocked = array(data, "blocked");
            if (blocked.length() > 0) {
                LinearLayout card = OwnerUi.card(list);
                OwnerUi.text(card, "Blocked members", 16, OwnerUi.NAVY, true);
                for (int i = 0; i < blocked.length(); i++) {
                    JSONObject member = blocked.optJSONObject(i);
                    String name = member.optString("name");
                    OwnerUi.button(card, "Unblock " + name, false, () ->
                        a.confirm("Unblock " + name + "?", "Allow messages between you again.", () ->
                            a.call("chat.unblock", a.obj("peer", member.optString("id")), result -> back.run())));
                }
            }
            hint(list, PRIVACY);
        }
    }

    private final class Conversation {
        private final JSONObject directory;
        private final boolean direct;
        private final String id;
        private final Runnable back;
        private final ArrayDeque<Long> pages = new ArrayDeque<>();
        private final LinearLayout log = OwnerUi.column(a);
        private final ScrollView viewport = new ScrollView(a);
        private EditText draft, options;
        private TextView title, mute, older, newer, latest;
        private Button addPoll;
        private boolean muted;
        private long before;
        private int revision;
        private String previous = "";

        Conversation(JSONObject directory, boolean direct, String id, Runnable back) {
            this.directory = directory;
            this.direct = direct;
            this.id = id;
            this.back = back;
        }

        JSONObject request(Object... fields) {
            Object[] params = new Object[fields.length + 2];
            params[0] = direct ? "peer" : "room";
            params[1] = id;
            System.arraycopy(fields, 0, params, 2, fields.length);
            return a.obj(params);
        }

        void open() {
            a.page(direct ? "Private messages" : directory.optJSONObject("rooms").optString(id), back);
            title = OwnerUi.text(a.body, "Connecting…", 16, OwnerUi.NAVY, true);
            OwnerUi.gap(a.body, 8);
            a.call("chat.read", request(), data -> {
                build();
                render(data, true);
                a.repeat(10000, () -> {
                    if (before != 0) return;
                    int started = revision;
                    a.poll("chat.read", request(), next -> {
                        if (revision == started) render(next, false);
                    });
                });
            });
        }

        void build() {
            LinearLayout tools = OwnerUi.row(a);
            a.body.addView(tools);
            mute = chip(tools, "Mute", false, () ->
                a.call("chat.mute", request("muted", !muted), ok -> refresh(false)));
            chip(tools, "Refresh", false, () -> refresh(false));
            if (direct) chip(tools, "Block", false, () -> block(id));
            OwnerUi.gap(a.body, 8);
            hint(a.body, direct ? "Only the two participants can open this thread." : "Visible to everyone with chat access.");
            OwnerUi.gap(a.body, 8);
            LinearLayout history = OwnerUi.row(a);
            a.body.addView(history);
            older = chip(history, "Older", false, () -> navigate(-1));
            newer = chip(history, "Newer", false, () -> navigate(1));
            latest = chip(history, "Latest", false, () -> navigate(0));
            OwnerUi.gap(a.body, 6);
            viewport.setSaveEnabled(false);
            viewport.addView(log);
            viewport.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return false;
            });
            int height = Math.max(dp(180), Math.min(dp(480), a.getResources().getDisplayMetrics().heightPixels * 4 / 10));
            a.body.addView(viewport, new LinearLayout.LayoutParams(-1, height));
            LinearLayout composer = OwnerUi.card(a.body);
            draft = field(composer, direct ? "Private message" : "Message or poll question", 1200);
            if (!direct) {
                options = field(composer, "Two to four options, one per line", 330);
                options.setVisibility(View.GONE);
                addPoll = OwnerUi.button(composer, "Add a poll", false, () -> {
                    boolean adding = options.getVisibility() != View.VISIBLE;
                    options.setVisibility(adding ? View.VISIBLE : View.GONE);
                    addPoll.setText(adding ? "Hide poll options" : "Add a poll");
                    if (adding) options.requestFocus();
                });
            }
            OwnerUi.button(composer, "Send", true, this::send);
            hint(a.body, PRIVACY);
        }

        EditText field(LinearLayout parent, String hint, int max) {
            EditText field = new EditText(a);
            field.setHint(hint);
            OwnerUi.styleField(field);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            field.setMinLines(2);
            field.setMaxLines(5);
            field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
            field.setSaveEnabled(false);
            parent.addView(field);
            return field;
        }

        long first;
        void navigate(int direction) {
            if (direction < 0) {
                pages.push(before);
                before = first;
            } else if (direction > 0 && !pages.isEmpty()) before = pages.pop();
            else { pages.clear(); before = 0; }
            refresh(true);
        }

        void refresh(boolean scroll) {
            int started = ++revision;
            a.call("chat.read", request("before", before), next -> {
                if (revision == started) render(next, scroll);
            });
        }

        void render(JSONObject data, boolean scroll) {
            muted = data.optBoolean("muted");
            mute.setText(muted ? "Unmute" : "Mute");
            title.setText((direct ? data.optString("title") + " · " : "") + (before > 0 ? "Older messages" : "Updates automatically"));
            JSONArray messages = array(data, "messages");
            first = messages.length() == 0 ? 0 : messages.optJSONObject(0).optLong("id");
            older.setVisibility(data.optBoolean("more") && first > 0 ? View.VISIBLE : View.GONE);
            newer.setVisibility(before > 0 ? View.VISIBLE : View.GONE);
            latest.setVisibility(before > 0 ? View.VISIBLE : View.GONE);
            String digest = messages.toString();
            if (!scroll && digest.equals(previous)) return;
            previous = digest;
            int position = viewport.getScrollY();
            boolean atEnd = log.getHeight() - position - viewport.getHeight() <= dp(40);
            log.removeAllViews();
            if (messages.length() == 0) {
                hint(log, direct ? "Start a private conversation." : description(id));
            }
            for (int i = 0; i < messages.length(); i++) message(messages.optJSONObject(i));
            viewport.post(() -> viewport.scrollTo(0, scroll || atEnd ? log.getHeight() : position));
        }

        void message(JSONObject m) {
            String sender = m.optString("sender");
            boolean own = sender.equals(a.user.optString("id"));
            long mid = m.optLong("id");
            LinearLayout bubble = OwnerUi.card(log);
            if (own) bubble.setBackground(OwnerUi.background(a, OwnerUi.MINT, 18, 0));
            TextView author = OwnerUi.text(bubble, (own ? "You" : m.optString("name")) + " · " + date(m.optLong("created")),
                    12, own ? OwnerUi.TEAL : OwnerUi.MUTED, true);
            author.setGravity(own ? Gravity.END : Gravity.START);
            OwnerUi.gap(bubble, 7);
            OwnerUi.text(bubble, m.optString("body"), 16, OwnerUi.NAVY, false);
            JSONArray choices = array(m, "choices"), tally = array(m, "tally");
            for (int i = 0; i < choices.length(); i++) {
                int choice = i;
                boolean selected = i == m.optInt("mine", -1);
                OwnerUi.button(bubble, (selected ? "✓ " : "") + choices.optString(i) + " · " + tally.optInt(i), selected,
                        () -> a.call("chat.vote", request("id", mid, "choice", choice), ok -> refresh(false)));
            }
            TextView menu = OwnerUi.text(bubble, "Message actions", 13, OwnerUi.BLUE, true);
            menu.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
            menu.setMinHeight(dp(48));
            menu.setOnClickListener(v -> actions(own, sender, mid));
        }

        void actions(boolean own, String sender, long mid) {
            List<String> labels = new ArrayList<>();
            List<Runnable> operations = new ArrayList<>();
            if (!own) {
                if (!direct) {
                    labels.add("Send a private message");
                    operations.add(() -> new Conversation(directory, true, sender, () -> new Conversation(directory, false, id, back).open()).open());
                }
                labels.add("Report message");
                operations.add(() -> report(mid));
                labels.add("Block member");
                operations.add(() -> block(sender));
            }
            if (own || (!direct && a.user.optBoolean("owner"))) {
                labels.add("Remove message");
                operations.add(() -> a.confirm("Remove message?", "This removes the message from the conversation.",
                        () -> a.call("chat.remove", request("id", mid), ok -> refresh(false))));
            }
            show(new AlertDialog.Builder(a).setTitle("Message actions")
                    .setItems(labels.toArray(new String[0]), (dialog, which) -> operations.get(which).run())
                    .setNegativeButton("Cancel", null).create());
        }

        void report(long mid) {
            JSONArray reasons = array(directory, "reasons");
            String[] labels = new String[reasons.length()];
            for (int i = 0; i < labels.length; i++) labels[i] = reasons.optString(i);
            show(new AlertDialog.Builder(a).setTitle("Report a message")
                    .setItems(labels, (dialog, which) -> a.confirm("Report this message?",
                            "Share this message, its sender and your reason with the owner.\n\n" + labels[which],
                            () -> a.call("chat.report", request("id", mid, "reason", labels[which]), ok -> a.toast("Sent for review."))))
                    .setNegativeButton("Cancel", null).create());
        }

        void block(String member) {
            a.confirm("Block this member?", "Hide their messages and prevent private contact in both directions.",
                    () -> a.call("chat.block", a.obj("peer", member), ok -> {
                        a.toast("Member blocked.");
                        if (direct) back.run();
                        else refresh(false);
                    }));
        }

        void send() {
            String text = draft.getText().toString();
            if (text.trim().isEmpty()) {
                draft.setError("Enter a message first.");
                return;
            }
            String raw = options == null ? "" : options.getText().toString();
            JSONObject post;
            if (options != null && options.getVisibility() == View.VISIBLE) {
                JSONArray values = new JSONArray();
                for (String line : raw.split("\\r?\\n")) if (!line.trim().isEmpty()) values.put(line.trim());
                if (values.length() < 2 || values.length() > 4) {
                    options.setError("Enter two to four options.");
                    return;
                }
                post = request("body", text, "choices", values);
            } else post = request("body", text);
            a.call("chat.send", post, ok -> {
                if (draft.getText().toString().equals(text)) draft.setText("");
                if (options != null && options.getText().toString().equals(raw)) {
                    options.setText("");
                    options.setVisibility(View.GONE);
                    addPoll.setText("Add a poll");
                }
                navigate(0);
            });
        }
    }

    private void reports(JSONObject rooms, Runnable back) {
        a.page("Chat reports", back);
        hint(a.body, "Only reported messages appear here. Review each report before removing a message.");
        OwnerUi.gap(a.body, 12);
        a.call("chat.reports", a.obj(), response -> {
            JSONArray reports = array(response, "reports");
            if (reports.length() == 0) hint(a.body, "No pending reports.");
            for (int i = 0; i < reports.length(); i++) {
                JSONObject item = reports.optJSONObject(i);
                LinearLayout card = a.card(item.optString("reason"));
                String source = item.isNull("room") ? "Reported private message" : rooms.optString(item.optString("room"));
                hint(card, source + " · " + item.optString("name") + " · " + date(item.optLong("created")));
                OwnerUi.gap(card, 8);
                a.text(card, item.optString("body"));
                if (!item.isNull("choices")) {
                    try {
                        JSONArray choices = new JSONArray(item.optString("choices"));
                        for (int j = 0; j < choices.length(); j++) hint(card, "• " + choices.optString(j));
                    } catch (org.json.JSONException ignored) { hint(card, "Poll unavailable."); }
                }
                long id = item.optLong("id");
                if (item.optInt("removed") == 0) OwnerUi.button(card, "Remove message", false,
                        () -> review(id, true, rooms, back));
                else hint(card, "Message already removed.");
                OwnerUi.button(card, "Close report", false, () -> review(id, false, rooms, back));
            }
        });
    }

    private void review(long id, boolean remove, JSONObject rooms, Runnable back) {
        a.confirm(remove ? "Remove this message?" : "Close reports?",
                remove ? "Remove this message for everyone and resolve all reports on it." : "Resolve all open reports for this message.",
                () -> a.call("chat.review", a.obj("id", id, "decision", remove ? "remove" : "dismiss"), ok -> reports(rooms, back)));
    }
}

