package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;

final class ShortCaseSearchDialog {
    interface Open { void topic(ShortCaseTopics.Topic topic, boolean local); }

    private final AlertDialog dialog;
    private final EditText query;
    private final ListView list;
    private final int initialIndex, initialOffset;
    private boolean active = true;
    private Runnable onClose;
    private final TextView status;
    private final Rows rows = new Rows();
    private List<ShortCaseTopics.Topic> topics = Collections.emptyList();
    private boolean ready, local;
    private int unreadable;

    ShortCaseSearchDialog(ShortCaseScreen host, ShortCaseChapter scope, boolean inline, String initialQuery,
                          int index, int offset, Open open) {
        initialIndex = index;
        initialOffset = offset;
        LinearLayout panel = inline ? host.body : OwnerUi.column(host);
        if (!inline) {
            panel.setPadding(host.dp(16), host.dp(8), host.dp(16), 0);
            if (scope != null) OwnerUi.text(panel, scope.title, 14, OwnerUi.MUTED, true);
        }
        query = ShortCaseLibraryUi.filter(panel, scope == null ? "Find a topic in the book" : "Find a topic",
                initialQuery, unused -> {});
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        status = OwnerUi.text(panel, "Loading topics…", 14, OwnerUi.MUTED, false);
        status.setPadding(0, host.dp(5), 0, host.dp(5));
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        list = new ListView(host);
        list.setSaveEnabled(false);
        list.setContentDescription("Book topics");
        if (inline) list.setItemsCanFocus(true);
        list.setBackgroundColor(0xffffffff);
        list.setAdapter(rows);
        if (inline) {
            ScrollView scroll = (ScrollView) panel.getParent();
            scroll.removeView(panel);
            host.root.removeView(scroll);
            // A scrolling header also accommodates large accessibility fonts on smaller screens.
            list.setAdapter(null);
            list.addHeaderView(panel, null, false);
            list.setAdapter(rows);
            host.root.addView(list, new LinearLayout.LayoutParams(-1,0,1));
            dialog = null;
        } else {
            panel.addView(list, new LinearLayout.LayoutParams(-1, host.dp(280)));
            host.showDialog(new AlertDialog.Builder(host).setTitle("Search this chapter")
                    .setView(panel).setNegativeButton("Close", null));
            dialog = host.dialog;
        }
        list.setOnItemClickListener((parent, view, position, id) -> {
            int item = position - list.getHeaderViewsCount();
            if (item < 0 || item >= rows.getCount()) return;
            ShortCaseTopics.Topic topic = rows.getItem(item);
            if (dialog != null) dialog.dismiss();
            open.topic(topic, local);
        });
        query.addTextChangedListener(new TextWatcher() {
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { filter(); }
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void afterTextChanged(Editable text) {}
        });
    }

    String query() { return query.getText().toString(); }
    int first() { return list.getFirstVisiblePosition(); }
    int offset() { return list.getChildCount() == 0 ? 0 : list.getChildAt(0).getTop(); }
    boolean showing() { return active && (dialog == null || dialog.isShowing()); }
    void onClose(Runnable action) {
        onClose = action;
        if (dialog != null) dialog.setOnDismissListener(unused -> closePanel());
    }
    void closePanel() {
        active = false;
        ready = false;
        topics = Collections.emptyList();
        rows.values = Collections.emptyList();
        rows.notifyDataSetChanged();
        if (onClose != null) onClose.run();
    }
    void status(String value) { status.setText(value); }

    void loaded(List<ShortCaseTopics.Topic> values, boolean offline, int damaged) {
        topics = values;
        local = offline;
        unreadable = damaged;
        ready = true;
        filter();
        if (initialIndex > 0 || initialOffset != 0) list.post(() -> list.setSelectionFromTop(initialIndex, initialOffset));
    }

    private void filter() {
        if (!ready) return;
        rows.values = ShortCaseTopics.matches(topics, query.getText().toString());
        rows.notifyDataSetChanged();
        int count = rows.getCount();
        String label = count == 0 ? "No matching topics" : count + (count == 1 ? " topic" : " topics");
        if (local && topics.isEmpty() && unreadable == 0) label = "No downloaded topics available. Download a chapter while online.";
        else if (local) label += " · Downloaded on this device";
        if (unreadable > 0) label += " · " + unreadable + (unreadable == 1 ? " download needs updating" : " downloads need updating");
        status.setText(label);
    }

    private static final class Rows extends BaseAdapter {
        List<ShortCaseTopics.Topic> values = Collections.emptyList();
        @Override public int getCount() { return values.size(); }
        @Override public ShortCaseTopics.Topic getItem(int index) { return values.get(index); }
        @Override public long getItemId(int index) { return index; }
        @Override public View getView(int index, View reuse, ViewGroup parent) {
            Context context = parent.getContext();
            View row = reuse == null ? LayoutInflater.from(context).inflate(android.R.layout.simple_list_item_2, parent, false) : reuse;
            ShortCaseTopics.Topic item = getItem(index);
            TextView title = row.findViewById(android.R.id.text1);
            TextView detail = row.findViewById(android.R.id.text2);
            title.setText(item.displayTitle);
            String source = item.chapter.title + (item.chapter.section == ShortCaseChapter.Section.SYSTEM_WISE ? " · System-wise" : "");
            detail.setText(item.pages.isEmpty() ? source : source + " · " + item.pages);
            return row;
        }
    }
}
