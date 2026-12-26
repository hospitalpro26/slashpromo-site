package com.slashpromo.app;

import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.DateFormat;
import java.util.Date;

/** Native owner tools. Each request is separately authorised by the membership service. */
final class ExploreOwner {
    private final ExploreActivity a;

    ExploreOwner(ExploreActivity activity) { a = activity; }

    void open() {
        if (!a.user.optBoolean("owner")) { a.home(); return; }
        a.page("Explore more settings", a::home);
        a.call("owner.dashboard", a.obj(), data -> {
            JSONObject stats = data.optJSONObject("stats");
            JSONObject flags = data.optJSONObject("flags");
            if (stats == null || flags == null) {
                a.button(a.body, "Refresh owner settings", this::open);
                return;
            }
            LinearLayout overview = a.card("Marketplace and jobs");
            a.text(overview, stats.optInt("members") + " members have opened Explore more.");
            OwnerUi.button(overview, "Pending approval · " + stats.optInt("pending"), true, () -> queue("pending", 0));
            a.button(overview, "Open reports · " + stats.optInt("reports"), () -> queue("reported", 0));
            a.button(overview, "Published posts · " + stats.optInt("live") + " unexpired", () -> queue("active", 0));

            LinearLayout reviews = a.card("Other reviews");
            a.text(reviews, "Open Review reports in chat or Owner review in MedConnect.");
            a.button(reviews, "Chat reports · " + stats.optInt("chats"),
                    () -> new ExploreChat(a).open("chat", null, this::open));
            a.button(reviews, "Pharmacy applications · " + stats.optInt("pharmacies"),
                    () -> new ExploreMedicine(a).open());

            LinearLayout access = a.card("Member access");
            a.button(access, "Manage individual members", () -> members("", 0));
            OwnerUi.gap(access, 14);
            a.text(access, "These settings apply to all members. The owner retains review access. Medicine orders require separate clearance.");
            controls(access, flags, null, this::open);

            JSONArray history = rows(data, "history");
            LinearLayout audit = a.card("Recent owner decisions");
            if (history.length() == 0) a.text(audit, "No decisions recorded yet.");
            DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
            for (int i = 0; i < history.length(); i++) {
                JSONObject item = history.optJSONObject(i);
                if (item == null) continue;
                String target = item.optString("target");
                String decision = item.optString("value").replace("=1", " on").replace("=0", " off");
                OwnerUi.gap(audit, 10);
                OwnerUi.text(audit, item.optString("name") + " · " + decision, 15, OwnerUi.INK, true);
                a.text(audit, dates.format(new Date(item.optLong("created"))) + " · " + ref(target));
            }
            a.button(a.body, "Refresh", this::open);
        });
    }

    private static JSONArray rows(JSONObject result, String key) {
        JSONArray rows = result.optJSONArray(key);
        return rows == null ? new JSONArray() : rows;
    }

    private static String ref(String id) { return id.substring(0, Math.min(8, id.length())); }

    private void members(String q, int offset) {
        a.page("Explore more members", this::open);
        a.call("owner.members", a.obj("q", q, "offset", offset), data -> {
            LinearLayout search = a.card("Find a member");
            a.text(search, "Only members who have opened Explore more appear here.");
            EditText query = a.input(search, "Name or member reference", 60);
            query.setSingleLine(true);
            query.setText(q);
            a.button(search, "Search", () -> members(query.getText().toString().trim(), 0));
            if (!q.isEmpty()) a.button(search, "Show all members", () -> members("", 0));
            JSONArray results = rows(data, "rows");
            if (results.length() == 0) a.text(a.body, "No matching members.");
            for (int i = 0; i < Math.min(results.length(), 30); i++) {
                JSONObject person = results.optJSONObject(i);
                if (person == null) continue;
                String id = person.optString("id");
                if (id.isEmpty()) continue;
                String title = person.optString("name") + " · " + ref(id);
                if (person.optInt("is_owner") == 1) {
                    a.text(a.card(title), "Owner");
                } else {
                    String suffix = person.optInt("suspended") == 1 ? " · Suspended" : "";
                    a.button(a.body, title + suffix, () -> member(id, () -> members(q, offset)));
                }
            }
            if (offset > 0) a.button(a.body, "Previous members", () -> members(q, offset - 30));
            if (results.length() > 30) a.button(a.body, "Next members", () -> members(q, offset + 30));
        });
    }

    private void member(String id, Runnable back) {
        a.page("Member permissions", back);
        // The service accepts a 60-character search. Require an exact full ID before editing.
        a.call("owner.members", a.obj("q", id.substring(0, Math.min(60, id.length())), "offset", 0), data -> {
            JSONArray people = rows(data, "rows");
            for (int i = 0; i < people.length(); i++) {
                JSONObject u = people.optJSONObject(i);
                if (u == null || !id.equals(u.optString("id")) || u.optInt("is_owner") != 0) continue;
                LinearLayout card = a.card(u.optString("name") + " · " + ref(id));
                a.text(card, "These permissions apply only to Explore more. Section closures still apply to all members.");
                controls(card, u, id, () -> member(id, back));
                return;
            }
            a.text(a.body, "Member unavailable. Return to the member list and refresh.");
        });
    }

    private void controls(LinearLayout card, JSONObject values, String member, Runnable refresh) {
        control(card, values, member, "chat", "Community and messages", refresh);
        control(card, values, member, "market", "Marketplace", refresh);
        control(card, values, member, "jobs", "Jobs and residency", refresh);
        control(card, values, member, "med", "MedConnect", refresh);
        if (member != null) control(card, values, member, "suspended", "Suspension", refresh);
    }

    private void control(LinearLayout card, JSONObject values, String member, String key, String title, Runnable refresh) {
        boolean current = member == null ? values.optBoolean(key) : values.optInt(key) == 1;
        String whom = member == null ? "all members" : values.optString("name") + " · " + ref(member);
        String label = title + (current ? " · On" : " · Off");
        String prompt = (current ? "Disable " : "Enable ") + title + " for " + whom + "?";
        if ("suspended".equals(key)) {
            label = current ? "Restore Explore more access" : "Suspend Explore more access";
            prompt = label + " for " + whom + "? Their library and study access stay unchanged.";
        }
        String message = prompt;
        a.button(card, label, () -> a.confirm("Change access?", message, () -> {
            JSONObject update = member == null
                    ? a.obj("key", key, "enabled", !current)
                    : a.obj("key", key, "member", member, "enabled", !current);
            a.call("owner.switch", update, result -> {
                a.toast("Access updated.");
                refresh.run();
            });
        }));
    }

    private void queue(String filter, int offset) {
        boolean pending = "pending".equals(filter);
        boolean reported = "reported".equals(filter);
        a.page(pending ? "Pending approval" : reported ? "Reported posts" : "Published posts", this::open);
        a.call("owner.queue", a.obj("filter", filter, "offset", offset), data -> {
            JSONArray posts = rows(data, "rows");
            if (posts.length() == 0 && offset > 0) { queue(filter, offset - 8); return; }
            if (posts.length() == 0) {
                a.text(a.card("Queue empty"), "No posts in this section.");
            } else {
                a.text(a.body, "Check each item, photo and employer. Reject regulated goods, copied materials, fees, private data and suspicious content.");
                OwnerUi.gap(a.body, 12);
            }
            Runnable refresh = () -> queue(filter, offset);
            for (int i = 0; i < Math.min(posts.length(), 8); i++) {
                JSONObject p = posts.optJSONObject(i);
                if (p == null || p.optString("id").isEmpty()) continue;
                LinearLayout card = ExploreBoard.render(a, p);
                if (!p.isNull("reasons")) OwnerUi.text(card, "Reported · " + p.optString("reasons"), 15, OwnerUi.RED, true);
                if (pending) {
                    review(card, p, "approve", "Approve and publish", refresh);
                    review(card, p, "reject", "Reject post", refresh);
                } else {
                    if ("active".equals(p.optString("status"))) {
                        if (!reported) {
                            boolean featured = p.optInt("featured") == 1;
                            review(card, p, featured ? "unfeature" : "feature",
                                    featured ? "Stop featuring" : "Feature post", refresh);
                        }
                        review(card, p, "remove", "Remove post", refresh);
                    }
                    if (reported) review(card, p, "dismiss", "Close reports", refresh);
                }
            }
            if (offset > 0) a.button(a.body, "Previous posts", () -> queue(filter, offset - 8));
            if (posts.length() > 8) a.button(a.body, "Next posts", () -> queue(filter, offset + 8));
            a.button(a.body, "Refresh", refresh);
        });
    }

    private void review(LinearLayout card, JSONObject post, String decision, String title, Runnable refresh) {
        boolean approve = "approve".equals(decision);
        String guidance = approve ? "Confirm you checked the content, photo and eligibility before publishing to members."
                : "dismiss".equals(decision) ? "Close all reports on this post and leave its status unchanged."
                : "remove".equals(decision) ? "Hide this post from members and close its reports." : title + "?";
        OwnerUi.button(card, title, approve, () -> a.confirm(title + "?", post.optString("title") + "\n\n" + guidance, () ->
                a.call("owner.review", a.obj("id", post.optString("id"), "decision", decision, "checked", approve), result -> {
                    a.toast("Review recorded.");
                    refresh.run();
                })));
    }
}
