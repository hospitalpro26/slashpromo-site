package com.slashpromo.app;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.function.IntConsumer;

/** One prompt at a time. Source answers and clinical updates stay hidden until requested. */
final class TipsStationView extends LinearLayout {
    private static final int INK = 0xff0a2637, RED = 0xffb42318, BLUE = 0xff144ba1;
    private final JSONArray questions;
    private final IntConsumer savePosition;
    private final Runnable finish;
    private final LinearLayout questionArea;
    private int position;
    private boolean opened;

    TipsStationView(Context context, JSONObject station, int initial,
                    IntConsumer savePosition, Runnable original, Runnable finish) {
        super(context);
        this.questions = station.optJSONArray("questions");
        this.savePosition = savePosition;
        this.finish = finish;
        setOrientation(VERTICAL);
        text(this, "EXAM PRACTICE", 13, 0xff104c4d, true);
        text(this, "Read the scenario, give your answer, then tap Reveal answer.", 15, INK, false);
        LinearLayout scenario = new LinearLayout(context);
        scenario.setOrientation(VERTICAL);
        scenario.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable paper = new GradientDrawable();
        paper.setColor(0xfff8f1e6); paper.setCornerRadius(dp(12));
        scenario.setBackground(paper);
        text(scenario, "Clinical scenario", 17, INK, true);
        text(scenario, station.optString("scenario"), 18, INK, false);
        addView(scenario, new LayoutParams(-1, -2));
        action(this, "Original print · includes answers", original);
        questionArea = new LinearLayout(context);
        questionArea.setOrientation(VERTICAL);
        addView(questionArea, new LayoutParams(-1, -2));
        show(initial);
    }

    int position() { return position; }

    private void show(int requested) {
        boolean scrollToPrompt = opened || requested > 0;
        opened = true;
        questionArea.removeAllViews();
        if (questions == null || questions.length() == 0) {
            text(questionArea, "This station has no questions. Please repair its download.", 17, INK, false);
            return;
        }
        position = Math.max(0, Math.min(requested, questions.length() - 1));
        savePosition.accept(position);
        JSONObject question = questions.optJSONObject(position);
        text(questionArea, "Question " + (position + 1) + " of " + questions.length(), 14, 0xff52656c, false);
        TextView prompt = text(questionArea, question.optString("question"), 20, RED, true);
        prompt.setContentDescription("Question " + (position + 1) + ". " + question.optString("question"));
        if (scrollToPrompt) prompt.post(() -> prompt.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, prompt.getWidth(), prompt.getHeight()), true));
        LinearLayout answer = new LinearLayout(getContext());
        answer.setOrientation(VERTICAL);
        answer.setVisibility(GONE);
        Button reveal = action(questionArea, "Reveal answer", () -> {});
        questionArea.addView(answer, new LayoutParams(-1, -2));
        Button next = action(questionArea, position + 1 == questions.length() ? "Finish station" : "Next question", () -> {
            if (position + 1 == questions.length()) finish.run(); else show(position + 1);
        });
        next.setEnabled(false);
        boolean[] built = {false};
        reveal.setOnClickListener(view -> {
            if (!built[0]) {
                built[0] = true;
                text(answer, "Answer from the PDF", 14, BLUE, true);
                text(answer, question.optString("answer"), 18, BLUE, false);
                String update = question.optString("clinicalUpdate").trim();
                if (!update.isEmpty()) {
                    LinearLayout note = new LinearLayout(getContext());
                    note.setOrientation(VERTICAL);
                    note.setPadding(dp(12), dp(10), dp(12), dp(10));
                    GradientDrawable fill = new GradientDrawable();
                    fill.setColor(0xfffff4dd); fill.setCornerRadius(dp(10));
                    note.setBackground(fill);
                    text(note, "Clinical update · separate from the PDF", 15, 0xff6c4600, true);
                    text(note, update, 16, INK, false);
                    JSONArray references = question.optJSONArray("references");
                    for (int i = 0; references != null && i < references.length(); i++) {
                        TextView reference = text(note, references.optString(i), 13, BLUE, false);
                        android.text.util.Linkify.addLinks(reference, android.text.util.Linkify.WEB_URLS);
                    }
                    answer.addView(note, new LayoutParams(-1, -2));
                }
            }
            boolean visible = answer.getVisibility() != VISIBLE;
            answer.setVisibility(visible ? VISIBLE : GONE);
            reveal.setText(visible ? "Hide answer" : "Reveal answer");
            next.setEnabled(true);
        });
        if (position > 0) action(questionArea, "Previous question", () -> show(position - 1));
        action(questionArea, "Restart station", () -> show(0));
    }

    private TextView text(LinearLayout parent, String value, int sp, int color, boolean bold) {
        TextView text = new TextView(getContext());
        text.setText(value); text.setTextSize(sp); text.setTextColor(color);
        text.setPadding(0, dp(8), 0, dp(8));
        if (bold) text.setTypeface(null, Typeface.BOLD);
        text.setTextIsSelectable(true);
        parent.addView(text, new LayoutParams(-1, -2));
        return text;
    }

    private Button action(LinearLayout parent, String title, Runnable run) {
        Button button = new Button(getContext());
        button.setText(title); button.setAllCaps(false); button.setMinHeight(dp(48));
        button.setOnClickListener(view -> run.run());
        parent.addView(button, new LayoutParams(-1, -2));
        return button;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
