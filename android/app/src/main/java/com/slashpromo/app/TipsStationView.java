package com.slashpromo.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

/** Exam practice reveals one prompt at a time. Full reading never calls progress or recall callbacks. */
final class TipsStationView extends LinearLayout {
    static final String FULL_STATION = "Full station · reveal each answer";
    private static final int INK = 0xff0a2637, RED = 0xffb42318, BLUE = 0xff144ba1;
    private final JSONObject station;
    private final boolean illustrated, instrument, bookDiagram, full, modified;
    private final JSONArray questions;
    private final LinearLayout scenarioArea;
    private final IntConsumer savePosition;
    private final Runnable finish;
    private final LinearLayout questionArea;
    private int position;
    private boolean opened;
    private final Runnable previousStation, nextStation;
    private final android.graphics.Bitmap scenarioImage;
    private Supplier<Bitmap> answerImageLoader;
    private final RecallReview review;
    private final RecallReview.Focus focus;
    private final java.util.function.Consumer<RecallReview.Focus> open;
    private final Runnable exit;

    TipsStationView(Context context, JSONObject station, int initial,
                    IntConsumer savePosition, Runnable original, Runnable finish) {
        this(context, station, initial, savePosition, original, finish, null, null, null);
    }

    TipsStationView(Context context, JSONObject station, int initial,
                    IntConsumer savePosition, Runnable original, Runnable finish,
                    Runnable previousStation, Runnable nextStation, android.graphics.Bitmap scenarioImage) {
        this(context,station,initial,savePosition,original,finish,previousStation,nextStation,scenarioImage,null,null,null,null);
    }

    TipsStationView(Context context, JSONObject station, int initial,
                    IntConsumer savePosition, Runnable original, Runnable finish,
                    Runnable previousStation, Runnable nextStation, android.graphics.Bitmap scenarioImage,
                    RecallReview review, RecallReview.Focus focus,
                    java.util.function.Consumer<RecallReview.Focus> open, Runnable exit) {
        this(context, station, initial, savePosition, original, finish, previousStation, nextStation,
                scenarioImage, review, focus, open, exit, false);
    }

    static boolean supportsFullStation(ToacsCategory category) {
        return category == ToacsCategory.TIPS_NEUROLOGY || category == ToacsCategory.TIPS_INFECTIOUS
                || category == ToacsCategory.TIPS_NEPHROLOGY || category == ToacsCategory.TIPS_EMERGENCIES
                || (category != null && (category.hasBookDiagram() || category.modifiedStudyBook()));
    }

    static TipsStationView fullStation(Context context, JSONObject station, Bitmap image,
                                       Runnable original, Runnable previous, Runnable next) {
        return new TipsStationView(context, station, 0, null, original, null, previous, next,
                image, null, null, null, null, true);
    }

    private TipsStationView(Context context, JSONObject station, int initial,
                    IntConsumer savePosition, Runnable original, Runnable finish,
                    Runnable previousStation, Runnable nextStation, Bitmap scenarioImage,
                    RecallReview review, RecallReview.Focus focus,
                    java.util.function.Consumer<RecallReview.Focus> open, Runnable exit, boolean full) {
        super(context);
        this.full = full;
        this.review=review;this.focus=focus;this.open=open;this.exit=exit;
        this.previousStation = previousStation; this.nextStation = nextStation;
        this.scenarioImage = scenarioImage;
        this.station = station;
        // Original systems keep their own print reader even if an optional field is present.
        String system = station.optString("system");
        this.modified = ToacsCategory.TIPS_GASTRO.tipsTitle().equals(system)
                || ToacsCategory.TIPS_RHEUM.tipsTitle().equals(system)
                || ToacsCategory.TIPS_ENDO.tipsTitle().equals(system)
                || ToacsCategory.TIPS_HEME.tipsTitle().equals(system);
        this.illustrated = station.has("studyPdf")
                && (ToacsCategory.TIPS_MISCELLANEOUS.tipsTitle().equals(system)
                    || ToacsCategory.TIPS_FUNDOSCOPY.tipsTitle().equals(system));
        this.bookDiagram = !illustrated && station.has("originalPdf") && station.has("answerImage");
        this.instrument = bookDiagram && ToacsCategory.TIPS_INSTRUMENTS.tipsTitle().equals(station.optString("system"));
        this.questions = station.optJSONArray("questions");
        this.savePosition = savePosition;
        this.finish = finish;
        setOrientation(VERTICAL);
        if (full) {
            text(this, FULL_STATION, 19, 0xff104c4d, true);
            if (original != null) action(this, modified ? "Study pages · includes answers" : "Original print · includes answers", original);
        } else {
            text(this, "EXAM PRACTICE", 13, 0xff104c4d, true);
            text(this, "Read the scenario, give your answer, then tap Reveal answer.", 15, INK, false);
        }
        scenarioArea = new LinearLayout(context);
        scenarioArea.setOrientation(VERTICAL);
        scenarioArea.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable paper = new GradientDrawable();
        if (illustrated) paper.setStroke(dp(1), 0xffc7b3e8);
        paper.setColor(illustrated ? 0xfff7f3ff : 0xfff8f1e6); paper.setCornerRadius(dp(12));
        scenarioArea.setBackground(paper);
        addView(scenarioArea, new LayoutParams(-1, -2));
        if (!full) {
            stationNavigation(this);
            if (original != null && !illustrated)
                action(this, modified ? "Study pages · includes answers" : "Original print · includes answers", original);
        }
        questionArea = new LinearLayout(context);
        questionArea.setOrientation(VERTICAL);
        addView(questionArea, new LayoutParams(-1, -2));
        if (full) showFullStation();
        else show(initial);
    }

    private void showFullStation() {
        text(scenarioArea, instrument ? "Instrument" : "Clinical scenario", 17, INK, true);
        String scenario = station.optString("scenario");
        text(scenarioArea, scenario, 18, INK, false);
        if (scenarioImage != null) {
            String caption = station.optString("scenarioImageCaption", "Clinical image from the original PDF");
            zoomImage(scenarioArea, scenarioImage, caption, "Tap the picture to enlarge.");
            text(scenarioArea, caption, 14, INK, false);
        }
        if (questions == null || questions.length() == 0) {
            text(questionArea, "This station has no questions. Please repair its download.", 17, INK, false);
            return;
        }
        for (int i = 0; i < questions.length(); i++) {
            JSONObject prompt = questions.optJSONObject(i);
            text(questionArea, "Question " + (i + 1) + " of " + questions.length(), 14, 0xff52656c, true);
            String additional = prompt.optString("scenario");
            if (!additional.trim().isEmpty() && !additional.equals(scenario))
                text(questionArea, additional, 18, INK, false);
            text(questionArea, prompt.optString("question"), 20, RED, true);
            answerToggle(prompt, i + 1);
        }
        // Supplementary findings, notes and updates can give away the diagnosis.
        LinearLayout notes = new LinearLayout(getContext());
        notes.setOrientation(VERTICAL);
        JSONArray findings = station.optJSONArray("findings");
        if (findings != null && findings.length() > 0) {
            text(notes, "Findings", 17, INK, true);
            for (int i = 0; i < findings.length(); i++) text(notes, findings.optString(i), 17, INK, false);
        }
        sourceNotes(notes);
        String source = station.optString("sourceNote").trim();
        if (!source.isEmpty()) text(notes, source, 14, 0xff52656c, false);
        learningNotes(notes);
        if (notes.getChildCount() > 0)
            expandable(questionArea, "Show notes and tips · may reveal answers", "Hide notes and tips", notes);
        stationNavigation(this);
    }

    private void answerToggle(JSONObject prompt, int number) {
        LinearLayout answer = new LinearLayout(getContext());
        answer.setOrientation(VERTICAL);
        answer.setVisibility(GONE);
        Button toggle = action(questionArea, "Reveal answer", () -> {});
        toggle.setContentDescription("Reveal answer for question " + number);
        questionArea.addView(answer, new LayoutParams(-1, -2));
        toggle.setOnClickListener(v -> {
            if (answer.getChildCount() == 0) {
                text(answer, "Answer from the PDF", 14, BLUE, true);
                text(answer, prompt.optString("answer"), 18, BLUE, false);
                if (bookDiagram && answerImageLoader != null
                        && Integer.valueOf(number).equals(station.opt("answerImageQuestion")))
                    showAnswerImage(answer);
                questionUpdate(answer, prompt);
            }
            boolean reveal = answer.getVisibility() != VISIBLE;
            answer.setVisibility(reveal ? VISIBLE : GONE);
            String label = reveal ? "Hide answer" : "Reveal answer";
            toggle.setText(label);
            toggle.setContentDescription(label + " for question " + number);
        });
    }

    void addStudyPages(Runnable showStudy) {
        if (!illustrated) return;
        Button button = action(this, "Study pages · illustrated answers", showStudy);
        removeView(button);
        addView(button, indexOfChild(questionArea));
    }

    void setAnswerImageLoader(Supplier<Bitmap> loader) { answerImageLoader = loader; }

    int position() { return position; }

    private void show(int requested) {
        boolean scrollToPrompt = opened || (focus==null && requested > 0);
        opened = true;
        questionArea.removeAllViews();
        if (questions == null || questions.length() == 0) {
            text(questionArea, "This station has no questions. Please repair its download.", 17, INK, false);
            return;
        }
        position = Math.max(0, Math.min(requested, questions.length() - 1));
        savePosition.accept(position);
        JSONObject question = questions.optJSONObject(position);
        scenarioArea.removeAllViews();
        text(scenarioArea, instrument ? "Instrument" : "Clinical scenario", 17, illustrated ? 0xff511791 : INK, true);
        String scenario = question.optString("scenario").trim();
        text(scenarioArea, scenario.isEmpty() ? station.optString("scenario") : scenario, 18, INK, false);
        if (scenarioImage != null && (illustrated || bookDiagram || modified)) {
            String caption = station.optString("scenarioImageCaption");
            zoomImage(scenarioArea, scenarioImage, caption, "Tap the picture to enlarge.");
            if (!caption.isEmpty()) text(scenarioArea, caption, 13, INK, false);
        } else if (scenarioImage != null) {
            android.widget.ImageView scan = new android.widget.ImageView(getContext());
            scan.setImageBitmap(scenarioImage); scan.setAdjustViewBounds(true);
            scan.setContentDescription(station.optString("scenarioImageCaption", "Clinical image from the original PDF"));
            scenarioArea.addView(scan, new LayoutParams(-1, -2));
            text(scenarioArea, station.optString("scenarioImageCaption"), 13, INK, false);
        }
        text(questionArea, "Question " + (position + 1) + " of " + questions.length(), 14, 0xff52656c, false);
        TextView prompt = text(questionArea, question.optString("question"), 20, illustrated ? 0xff511791 : RED, true);
        prompt.setContentDescription("Question " + (position + 1) + ". " + question.optString("question"));
        if (scrollToPrompt) prompt.post(() -> prompt.requestRectangleOnScreen(
                new android.graphics.Rect(0, 0, prompt.getWidth(), prompt.getHeight()), true));
        LinearLayout answer = new LinearLayout(getContext());
        answer.setOrientation(VERTICAL);
        answer.setVisibility(GONE);
        Button reveal = action(questionArea, "Reveal answer", () -> {});
        if(review!=null)review.controls(questionArea,RecallReview.prompt(station,position));
        questionArea.addView(answer, new LayoutParams(-1, -2));
        Button next = action(questionArea, position + 1 == questions.length() ? "Finish station" : "Next question", () -> {
            if (position + 1 == questions.length()) finish.run(); else show(position + 1);
        });
        if(focus!=null){
            questionArea.removeView(next);
            review.navigation(questionArea,focus,open,exit);
        }
        next.setEnabled(false);
        boolean[] built = {false};
        reveal.setOnClickListener(view -> {
            if (!built[0]) {
                built[0] = true;
                if (illustrated) {
                    LinearLayout solution = card(0xfff5f2ff);
                    text(solution, "Model answer", 15, 0xff511791, true);
                    text(solution, question.optString("answer"), 18, INK, false);
                    answer.addView(solution, new LayoutParams(-1, -2));
                } else {
                    text(answer, "Answer from the PDF", 14, BLUE, true);
                    text(answer, question.optString("answer"), 18, BLUE, false);
                }
                if ((illustrated || bookDiagram) && answerImageLoader != null
                        && Integer.valueOf(position + 1).equals(station.opt("answerImageQuestion"))) {
                    showAnswerImage(answer);
                }
                questionUpdate(answer, question);
                sourceNotes(answer);
                learningNotes(answer);
            }
            boolean visible = answer.getVisibility() != VISIBLE;
            answer.setVisibility(visible ? VISIBLE : GONE);
            reveal.setText(visible ? "Hide answer" : "Reveal answer");
            next.setEnabled(true);
        });
        if(focus!=null)return;
        if (position > 0) action(questionArea, "Previous question", () -> show(position - 1));
        action(questionArea, "Restart station", () -> show(0));
        stationNavigation(questionArea);
    }

    private void questionUpdate(LinearLayout answer, JSONObject question) {
        String update = question.optString("clinicalUpdate").trim();
        if (update.isEmpty()) return;
        LinearLayout note = card(0xfffff4dd);
        text(note, "Clinical update · separate from the PDF", 15, 0xff6c4600, true);
        text(note, update, 16, INK, false);
        references(note, question.optJSONArray("references"));
        answer.addView(note, new LayoutParams(-1, -2));
    }

    // Zoom in the protected activity, without creating a separate window or exporting a file.
    private void showAnswerImage(LinearLayout answer) {
        Bitmap image = answerImageLoader.get();
        if (image == null) {
            text(answer, "Diagram unavailable. Check your access or repair the download.", 15, RED, false);
            return;
        }
        String caption = station.optString("answerImageCaption");
        text(answer, caption, 15, INK, true);
        zoomImage(answer, image, caption, "Tap the diagram to enlarge.");
    }

    private void zoomImage(LinearLayout answer, Bitmap image, String caption, String instruction) {
        TextView hint = text(answer, instruction, 14, BLUE, false);
        ImageView diagram = new ImageView(getContext());
        diagram.setImageBitmap(image);
        diagram.setContentDescription(caption);
        diagram.setScaleType(ImageView.ScaleType.FIT_CENTER);
        HorizontalScrollView pan = new HorizontalScrollView(getContext()) {
            @Override protected void measureChildWithMargins(View child, int widthSpec, int widthUsed,
                                                              int heightSpec, int heightUsed) {
                int viewport = MeasureSpec.getSize(widthSpec);
                if (viewport == 0) viewport = image.getWidth();
                int width = child.isSelected() ? 2 * viewport : viewport;
                int height = Math.max(1, Math.round(width * (float) image.getHeight() / image.getWidth()));
                child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
            }
        };
        pan.addView(diagram, new android.widget.FrameLayout.LayoutParams(-2, -2));
        answer.addView(pan, new LayoutParams(-1, -2));
        diagram.setOnClickListener(v -> {
            boolean zoomed = !diagram.isSelected();
            diagram.setSelected(zoomed);
            hint.setText(zoomed ? "Swipe to pan. Tap to fit." : instruction);
            pan.requestLayout();
            if (!zoomed) pan.scrollTo(0, 0);
        });
    }

    private void stationNavigation(LinearLayout parent) {
        if (focus!=null || (previousStation == null && nextStation == null)) return;
        LinearLayout row = new LinearLayout(getContext());
        Button previous = action(row, "Previous station", () -> { if (previousStation != null) previousStation.run(); });
        Button next = action(row, "Next station", () -> { if (nextStation != null) nextStation.run(); });
        previous.setEnabled(previousStation != null); next.setEnabled(nextStation != null);
        previous.setLayoutParams(new LayoutParams(0, -2, 1)); next.setLayoutParams(new LayoutParams(0, -2, 1));
        parent.addView(row, new LayoutParams(-1, -2));
    }


    private void sourceNotes(LinearLayout answer) {
        String notes = station.optString("sourceNotes").trim();
        if (notes.isEmpty()) return;
        LinearLayout content = card(0xffedf3fb);
        text(content, illustrated ? "Source notes" : "Additional notes from the PDF", 15, BLUE, true);
        text(content, notes, 17, BLUE, false);
        if (full) answer.addView(content, new LayoutParams(-1, -2));
        else expandable(answer, illustrated ? "Show source notes" : "More from the original PDF",
                illustrated ? "Hide source notes" : "Hide original notes", content);
    }

    private void learningNotes(LinearLayout answer) {
        String update = station.optString("clinicalUpdate").trim();
        String mnemonic = station.optString("mnemonic").trim();
        JSONArray tips = station.optJSONArray("examTips");
        JSONArray references = station.optJSONArray("references");
        if (update.isEmpty() && mnemonic.isEmpty() && (tips == null || tips.length() == 0)
                && (!full || references == null || references.length() == 0)) return;
        if (!full && !update.isEmpty()) {
            TextView notice = text(answer,
                    "Clinical guidance has been updated. Review Clinical updates & exam tips before applying treatment.",
                    15, 0xff6c4600, true);
            notice.setPadding(dp(10), dp(10), dp(10), dp(10));
            notice.setBackgroundColor(0xfffff4dd);
        }
        LinearLayout content = card(0xffedf8f3);
        text(content, "Learning notes · separate from the PDF", 16, 0xff145c48, true);
        String reviewed = station.optString("reviewedDate").trim();
        if (!reviewed.isEmpty()) text(content, "Reviewed " + reviewed, 13, 0xff52656c, false);
        if (!update.isEmpty()) {
            text(content, "Clinical update", 17, 0xff145c48, true);
            text(content, update, 17, INK, false);
        }
        if (tips != null && tips.length() > 0) {
            text(content, "Exam tips", 17, 0xff145c48, true);
            for (int i = 0; i < tips.length(); i++) {
                String tip = tips.optString(i).trim();
                if (!tip.isEmpty()) text(content, "• " + tip, 17, INK, false);
            }
        }
        if (!mnemonic.isEmpty()) {
            text(content, "Memory aid", 17, 0xff145c48, true);
            text(content, mnemonic, 17, INK, false);
            text(content, "A recall aid; use the full clinical assessment and criteria.", 13, 0xff52656c, false);
        }
        if (references != null && references.length() > 0) {
            text(content, "Sources for the learning notes", 14, BLUE, true);
            references(content, references);
        }
        if (full) answer.addView(content, new LayoutParams(-1, -2));
        else expandable(answer, "Clinical updates & exam tips", "Hide clinical updates & exam tips", content);
    }

    private LinearLayout card(int color) {
        LinearLayout content = new LinearLayout(getContext());
        content.setOrientation(VERTICAL);
        content.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(color); fill.setCornerRadius(dp(10));
        content.setBackground(fill);
        return content;
    }

    private void expandable(LinearLayout parent, String show, String hide, LinearLayout content) {
        content.setVisibility(GONE);
        Button toggle = action(parent, show, () -> {});
        parent.addView(content, new LayoutParams(-1, -2));
        toggle.setOnClickListener(view -> {
            boolean visible = content.getVisibility() != VISIBLE;
            content.setVisibility(visible ? VISIBLE : GONE);
            toggle.setText(visible ? hide : show);
        });
    }

    private void references(LinearLayout parent, JSONArray references) {
        for (int i = 0; references != null && i < references.length(); i++) {
            TextView reference = text(parent, references.optString(i), 13, BLUE, false);
            android.text.util.Linkify.addLinks(reference, android.text.util.Linkify.WEB_URLS);
        }
    }

    private TextView text(LinearLayout parent, String value, int sp, int color, boolean bold) {
        TextView text = new TextView(getContext());
        text.setText(value); text.setTextSize(sp); text.setTextColor(color);
        if (full) text.setLineSpacing(dp(3), 1);
        text.setPadding(0, dp(8), 0, dp(8));
        if (bold) text.setTypeface(null, Typeface.BOLD);
        text.setTextIsSelectable(true);
        parent.addView(text, new LayoutParams(-1, -2));
        return text;
    }

    private Button action(LinearLayout parent, String title, Runnable run) {
        Button button = new Button(getContext());
        button.setText(title); button.setAllCaps(false); button.setMinHeight(dp(48));
        if (full) button.setSingleLine(false);
        button.setOnClickListener(view -> run.run());
        parent.addView(button, new LayoutParams(-1, -2));
        return button;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
