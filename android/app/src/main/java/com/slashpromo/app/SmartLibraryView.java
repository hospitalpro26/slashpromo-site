package com.slashpromo.app;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;
import static com.slashpromo.app.HomeDashboard.*;

/** The local bookshelf shares its reader card, surfaces and navigation with the home screen. */
final class SmartLibraryView {
    final HomeDashboard dashboard;
    private final Activity context;
    private LinearLayout rows;

    SmartLibraryView(Activity context) {
        this.context = context;
        dashboard = new HomeDashboard(context);
    }

    void header(Runnable back, Runnable manage, Runnable backup) {
        LinearLayout bar = dashboard.toolbar();
        View previous = dashboard.glyph("back", INK, 23);
        dashboard.action(previous, "Back to home", WHITE, 24, 0, back);
        previous.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        bar.addView(previous, dashboard.dp(48), dashboard.dp(48));
        TextView title = heading("Smart library", 23);
        dashboard.pad(title, 4, 5, 4, 5);
        bar.addView(title, dashboard.weighted());
        addOptions(bar, "Library options", "Manage books", manage, "Backup & restore", backup);
    }

    private TextView heading(String label, int size) {
        TextView title = dashboard.text(label, size, INK, true);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        if (Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
        return title;
    }

    private void addOptions(LinearLayout parent, String description,
                            String firstLabel, Runnable first, String secondLabel, Runnable second) {
        View button = dashboard.glyph("more", MUTED, 23);
        dashboard.action(button, description, WHITE, 24, 0, () -> {
            PopupMenu menu = new PopupMenu(context, button, Gravity.END);
            menu.getMenu().add(firstLabel).setOnMenuItemClickListener(item -> { first.run(); return true; });
            menu.getMenu().add(secondLabel).setOnMenuItemClickListener(item -> { second.run(); return true; });
            menu.show();
        });
        button.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        parent.addView(button, dashboard.dp(48), dashboard.dp(48));
    }

    void search(Runnable open) {
        TextView button = dashboard.text("⌕  Search across books and notes", 15, TEAL, true);
        button.setGravity(Gravity.CENTER_VERTICAL);
        button.setMinimumHeight(dashboard.dp(52));
        dashboard.pad(button, 16, 10, 16, 10);
        dashboard.action(button, "Universal smart search", WHITE, 13, BORDER, open);
        dashboard.addBlock(button, 12);
    }

    void resume(String title, int page, int total, Runnable read) {
        dashboard.reader(title, page, total, read);
    }

    void shelf(String filter, int count, Runnable chooseFilter) {
        LinearLayout header = OwnerUi.row(context);
        boolean stacked = context.getResources().getConfiguration().fontScale > 1.25f
                || context.getResources().getConfiguration().screenWidthDp < 330 || filter.length() > 20;
        if (stacked) {
            header.setOrientation(LinearLayout.VERTICAL);
            header.setGravity(Gravity.START);
        }
        LinearLayout label = OwnerUi.row(context);
        label.addView(heading("Your books", 20));
        TextView total = dashboard.text(String.valueOf(count), 13, MUTED, true);
        total.setContentDescription(count + (count == 1 ? " book" : " books"));
        dashboard.pad(total, 7, 2, 7, 2);
        dashboard.surface(total, WHITE, 10, BORDER);
        LinearLayout.LayoutParams counter = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        counter.setMarginStart(dashboard.dp(7));
        label.addView(total, counter);
        header.addView(label, stacked ? new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) : dashboard.weighted());

        LinearLayout filterButton = OwnerUi.row(context);
        filterButton.setMinimumHeight(dashboard.dp(48));
        dashboard.action(filterButton, "Filter: " + filter, PAPER, 12, 0, chooseFilter);
        LinearLayout chip = OwnerUi.row(context);
        dashboard.pad(chip, 10, 7, 10, 7);
        dashboard.surface(chip, MINT, 15, 0);
        chip.addView(dashboard.glyph("filter", TEAL, 16), dashboard.dp(19), dashboard.dp(20));
        TextView selected = dashboard.text(filter, 14, TEAL, true);
        dashboard.pad(selected, 5, 0, 0, 0);
        chip.addView(selected);
        filterButton.addView(chip);
        header.addView(filterButton, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        dashboard.pad(header, 0, 0, 0, 4);
        dashboard.addBlock(header, dashboard.body.getChildCount() > 1 ? 13 : 0);
        rows = dashboard.group();
    }

    void book(String title, String subject, boolean favourite, String progress, int percent,
              Runnable read, Runnable toggleFavourite, Runnable assignSubject) {
        if (rows.getChildCount() > 0) dashboard.divider(rows);
        LinearLayout row = OwnerUi.row(context);
        LinearLayout open = OwnerUi.row(context);
        dashboard.pad(open, 12, 13, 0, 13);
        open.setMinimumHeight(dashboard.dp(72));
        String description = "Open " + title + ". " + progress;
        if (percent >= 0) description += ", " + percent + "%";
        if (!subject.isEmpty()) description += ". " + subject;
        if (favourite) description += ". Favourite";
        dashboard.action(open, description, WHITE, 12, 0, read);
        addCover(open, title);
        LinearLayout details = OwnerUi.column(context);
        dashboard.pad(details, 11, 0, 2, 0);
        open.addView(details, dashboard.weighted());
        LinearLayout titleLine = OwnerUi.row(context);
        TextView name = dashboard.text(title, 17, INK, true);
        name.setMaxLines(3);
        name.setEllipsize(TextUtils.TruncateAt.END);
        if (favourite) {
            titleLine.addView(dashboard.glyph("favourite", TEAL, 14), dashboard.dp(16), dashboard.dp(18));
            dashboard.pad(name, 4, 0, 0, 0);
        }
        titleLine.addView(name, dashboard.weighted());
        details.addView(titleLine);
        if (!subject.isEmpty()) {
            TextView folder = dashboard.text(subject, 13, TEAL, true);
            folder.setMaxLines(2);
            folder.setEllipsize(TextUtils.TruncateAt.END);
            dashboard.pad(folder, 0, 4, 0, 0);
            details.addView(folder);
        }
        TextView position = dashboard.text(progress, 13, MUTED, false);
        dashboard.pad(position, 0, 4, 0, 0);
        details.addView(position);
        if (percent >= 0) {
            LinearLayout meter = OwnerUi.row(context);
            dashboard.pad(meter, 0, 5, 0, 0);
            meter.addView(dashboard.shelfProgress(percent), new LinearLayout.LayoutParams(0, dashboard.dp(4), 1));
            TextView number = dashboard.text(percent + "%", 12, TEAL, true);
            dashboard.pad(number, 7, 0, 0, 0);
            meter.addView(number);
            details.addView(meter);
        }
        row.addView(open, dashboard.weighted());
        addOptions(row, "Options for " + title, favourite ? "Remove favourite" : "Add favourite",
                toggleFavourite, "Set subject folder", assignSubject);
        rows.addView(row);
    }

    private void addCover(LinearLayout row, String title) {
        // Give each local title a stable cover treatment, including books without cover art.
        int colour = Math.floorMod(title.hashCode(), 3);
        int ink = colour == 0 ? NAVY : colour == 1 ? TEAL : BLUE;
        int fill = colour == 0 ? 0xffeaf0f5 : colour == 1 ? MINT : 0xffedf2ff;
        View cover = dashboard.glyph("volume", ink, 23);
        dashboard.surface(cover, fill, 8, 0);
        row.addView(cover, dashboard.dp(34), dashboard.dp(45));
    }

    void empty(boolean filtered, Runnable action) {
        LinearLayout panel = OwnerUi.column(context);
        dashboard.pad(panel, 16, 18, 16, 12);
        panel.setGravity(Gravity.CENTER);
        panel.addView(dashboard.glyph("library", TEAL, 30), dashboard.dp(44), dashboard.dp(40));
        TextView message = dashboard.text(filtered ? "No books in this view." : "Your library is empty.", 16, INK, true);
        message.setGravity(Gravity.CENTER);
        dashboard.pad(message, 0, 5, 0, 8);
        panel.addView(message);
        String label = filtered ? "Show all books" : "Import a book";
        TextView button = dashboard.text(label, 15, TEAL, true);
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dashboard.dp(48));
        dashboard.pad(button, 16, 5, 16, 5);
        dashboard.action(button, label, MINT, 12, 0, action);
        panel.addView(button);
        rows.addView(panel);
    }

    void navigation(Runnable home, Runnable library, Runnable study) {
        dashboard.navigation(home, library, study, true);
    }
}
