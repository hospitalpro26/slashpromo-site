package com.slashpromo.app;

import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import org.json.JSONArray;
import org.json.JSONObject;

/** The exam grant covers all systems. MCQ access can be restricted separately. */
public final class TipsActivity extends BookApprovalActivity {
    static final String RESUME = "offlineStudy.toacsResume.";
    private ToacsCategory category;
    private String mode = "menu", stationId = "";
    private int question;
    private int readingY;
    private Runnable returnToExam;
    private ToacsCatalog catalog;
    private final TipsQuiz quiz = new TipsQuiz(this);
    void quizMode(String value, ToacsCategory selected) {
        mode=value; category=selected; stationId="";
    }
    void openQuizSource(int station, int page) {
        if (!allowed() || !ExamPolicy.allowed(this,"tips-mcqs")) return;
        try {
            JSONObject source = stations().getJSONObject(station-1);
            JSONArray pages = source.getJSONArray("originalPages");
            for (int i=0;i<pages.length();i++) {
                if (pages.getInt(i)==page) { original(source.put("originalStartPage",i)); return; }
            }
        } catch (Exception unavailable) { /* Original prints download separately. */ }
        message("Download the original station pack to view this page.");
    }
    private TipsOriginalReader original;
    private Bitmap scenarioBitmap, answerBitmap;
    private final Handler progress = new Handler(Looper.getMainLooper());

    @Override BookEdition book() { return BookEdition.TIPS; }
    @Override boolean showOfflineNotice() { return true; }
    @Override void clearBook() { clearContent(); }
    private SharedPreferences study() { return getSharedPreferences("LibraryActivity", MODE_PRIVATE); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this);
        Bundle input = saved == null ? getIntent().getExtras() : saved;
        if (input != null) {
            try {
                ToacsCategory selected = ToacsCategory.fromId(input.getString("tips.section", ""));
                if (selected.isTips()) category = selected;
            } catch (IllegalArgumentException ignored) { }
            stationId = input.getString("tips.station", "");
            question = input.getInt("tips.question", -1);
            mode = input.getString("tips.mode", category == null ? "menu" : stationId.isEmpty() ? "system"
                    : TipsStationView.supportsFullStation(category) ? "full" : "station");
            if (saved != null) readingY = saved.getInt("tips.readingY", 0);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("tips.section", category == null ? "" : category.id);
        state.putString("tips.station", stationId);
        state.putString("tips.mode", mode);
        state.putInt("tips.question", question);
        if ("full".equals(mode)) state.putInt("tips.readingY", readingY);
    }

    @Override void approved(String account, String token) {
        if(getIntent().hasExtra(QuizRevisionSource.INDEX)&&!account.equals(getIntent().getStringExtra(RevisionItem.ACCOUNT))){
            finish();return;
        }
        if (!requireExamAccess()) return;
        if (catalog == null) catalog = new ToacsCatalog(this);
        if (ClinicalRevisionSource.launched(this)) {
            String scope=getIntent().getStringExtra(ClinicalRevisionSource.SCOPE);
            category=ClinicalRevisionSource.stationCategory(scope,true);
            RecallReview.Focus focus=ClinicalRevisionSource.target(getIntent(),account,scope);
            if(category==null || focus==null || !ExamPolicy.allowed(this,"toacs-tips",account)){
                finish();return;
            }
            try {
                JSONArray items = stations();
                if ("full".equals(mode) && TipsStationView.supportsFullStation(category)) {
                    for (int i = 0; i < items.length(); i++) {
                        if (stationId.equals(items.getJSONObject(i).optString("id"))) {
                            fullStation(items, i, readingY, null);
                            return;
                        }
                    }
                }
                int[] target=RecallReview.find(items,focus.id());
                if(target!=null){station(target[0],target[1],focus);return;}
            } catch(Exception missing) { /* Keep the saved ID for a re-download. */ }
            downloads();
            message("Download or repair this system, then return to My Revision.");
            return;
        }
        if (("mcqs".equals(mode) || "quiz".equals(mode) || "fundus-quiz".equals(mode)) && !ExamPolicy.allowed(this,"tips-mcqs")) {
            systems();
            message("The owner has restricted MCQs for this account.");
            return;
        }
        if ("mcqs".equals(mode)) quiz.menu();
        else if ("fundus-quiz".equals(mode)) quiz.load(TipsQuizBank.Set.FUNDUS,false);
        else if ("quiz".equals(mode) && TipsQuizBank.Set.forCategory(category)!=null)
            quiz.load(TipsQuizBank.Set.forCategory(category),false);
        else if (category == null || "menu".equals(mode)) systems();
        else if ("download".equals(mode)) downloads();
        else if ("station".equals(mode) || ("full".equals(mode) && TipsStationView.supportsFullStation(category))) {
            try {
                JSONArray stations = stations();
                for (int i = 0; i < stations.length(); i++) {
                    if (stationId.equals(stations.getJSONObject(i).optString("id"))) {
                        if ("full".equals(mode)) fullStation(stations, i, readingY, null);
                        else station(i, question < 0 ? savedQuestion(stations.getJSONObject(i)) : question);
                        return;
                    }
                }
                system();
            } catch (Exception missing) { downloads(); }
        } else system();
    }

    private boolean allowed() {
        if (canRead(generation)) return true;
        refresh(); return false;
    }

    private static String stationCount(int count) {
        return count == 1 ? "1 station" : count + " stations";
    }

    private void systems() {
        if (!allowed()) return;
        mode = "menu"; category = null; stationId = "";
        screen(book().title);
        OwnerUi.text(body, "Download each system for offline exam practice and original pages.", 16, OwnerUi.INK, false);
        if (ExamPolicy.allowed(this,"tips-mcqs")) OwnerUi.button(body, "MCQs", true, quiz::menu);
        else OwnerUi.text(body, "MCQs are restricted for this account.", 15, OwnerUi.MUTED, false);
        OwnerUi.gap(body, 14);
        ToacsPackStore store = new ToacsPackStore(this);
        for (ToacsCategory item : ToacsCategory.values()) {
            if (!item.isTips()) continue;
            ToacsCatalog.Entry entry = catalog.entry(item);
            boolean installed = store.hasInstalledFiles(item);
            int count = installed ? store.installedStationCount(item) : entry == null ? item.bundledStationCount : entry.manifest.optInt("stationCount");
            TipsProtectedPack pack = TipsProtectedPack.forCategory(item);
            boolean update = installed && TipsProtectedPack.illustrated(item) && pack.updateAvailable(store.installedRevision(item));
            String status = update ? "Offline · update available"
                    : installed ? "Downloaded · available offline" : "Not downloaded";
            android.widget.LinearLayout card = OwnerUi.card(body);
            OwnerUi.text(card, item.tipsTitle(), 21, OwnerUi.INK, true);
            OwnerUi.text(card, stationCount(count) + " · " + status, 15, OwnerUi.MUTED, false);
            boolean full = TipsStationView.supportsFullStation(item);
            if (full) OwnerUi.text(card, item.modifiedStudyBook() ? "All stations, answers and study pages in one offline download."
                    : "All stations, answers and original pages in one offline download.",
                    14, OwnerUi.MUTED, false);
            Button open = OwnerUi.button(card, installed ? "Open " + item.tipsTitle()
                    : full ? "Download entire system for offline use" : "Download " + item.tipsTitle(), true, () -> {
                category = item; stationId = ""; if (installed) system(); else downloads();
            });
            if (full && !installed) {
                open.setSingleLine(false);
                open.setContentDescription("Download all " + item.tipsTitle() + " stations for offline use");
            }
            if (update) OwnerUi.button(card, pack.updateLabel(count), false, () -> {
                category = item; stationId = ""; downloads();
            });
        }
    }

    private JSONArray stations() throws Exception {
        try (InputStream in = new ToacsPackStore(this).openStations(category);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = in.read(buffer)) != -1) {
                if (out.size() + count > 4 * 1024 * 1024) throw new java.io.IOException("Station file too large");
                out.write(buffer, 0, count);
            }
            return new JSONArray(out.toString("UTF-8"));
        }
    }

    private RecallReview review() {
        return RecallReview.book(this,approvedAccount,"toacs-tips."+category.id, "toacs-tips");
    }

    private void reviewStation(JSONArray items, RecallReview.Focus focus) {
        int[] target=RecallReview.find(items,focus.id());
        if(target!=null)station(target[0],target[1],focus);
    }

    private void system() {
        if (!allowed()) return;
        ToacsPackStore store = new ToacsPackStore(this);
        if (!store.hasInstalledFiles(category)) { downloads(); return; }
        mode = "system"; stationId = "";
        screen(category.tipsTitle() + " · TOACS at Your Tips");
        TipsQuizBank.Set set=TipsQuizBank.Set.forCategory(category);
        if (set!=null && ExamPolicy.allowed(this,"tips-mcqs")) OwnerUi.button(body, "MCQs · " + category.tipsTitle(), true, () -> quiz.select(set));
        TipsProtectedPack pack = TipsProtectedPack.forCategory(category);
        boolean update = TipsProtectedPack.illustrated(category) && pack.updateAvailable(store.installedRevision(category));
        OwnerUi.button(body, update ? pack.updateLabel(store.installedStationCount(category))
                : "Manage this system’s download", update, this::downloads);
        try {
            JSONArray items = stations();
            boolean full = TipsStationView.supportsFullStation(category);
            OwnerUi.text(body, stationCount(items.length()) + (full
                    ? " · Available offline. Tap Reveal answer under each question."
                    : " · Answers stay hidden until revealed"), 16, OwnerUi.INK, false);
            review().menu(body,id->RecallReview.describe(items,id),focus->reviewStation(items,focus),this::showDialog);
            JSONObject first = items.getJSONObject(0);
            if (!TipsProtectedPack.illustrated(category) && first.has("originalIndexPdf")) {
                JSONObject index = new JSONObject().put("originalPdf", first.getString("originalIndexPdf"))
                        .put("originalPages", first.getJSONArray("originalIndexPages"))
                        .put("originalStartPage", first.optInt("originalIndexStartPage", 0));
                OwnerUi.button(body, category.modifiedStudyBook() ? "Station index and quick revision · includes answers"
                        : "Original station index · includes topic names", false, () -> original(index));
            }
            for (int i = 0; i < items.length(); i++) {
                int number = i; JSONObject item = items.getJSONObject(i);
                android.widget.LinearLayout card = OwnerUi.card(body);
                OwnerUi.text(card, category.modifiedStudyBook() ? item.getString("title") : "Station " + (i + 1), 21, OwnerUi.INK, true);
                OwnerUi.text(card, "image_pending".equals(item.optString("status")) ? "Pending clearer tracing" :
                        item.getJSONArray("questions").length() + " questions · Available offline", 14, OwnerUi.MUTED, false);
                if (full) {
                    Runnable read = () -> fullStation(items, number, 0, null);
                    card.setOnClickListener(v -> read.run());
                    OwnerUi.button(card, TipsStationView.FULL_STATION, true, read).setSingleLine(false);
                }
                if (category.id.equals(study().getString(RESUME + "section", ""))
                        && item.optString("id").equals(study().getString(RESUME + "id", "")))
                    OwnerUi.button(card, "Resume exam practice", !full, () -> station(number, savedQuestion(item)));
                OwnerUi.button(card, "Exam practice", !full, () -> station(number, 0));
                stationQuiz(card, number);
                if (TipsProtectedPack.illustrated(category)) {
                    if (item.has("studyPdf"))
                        OwnerUi.button(card, "Study pages · illustrated answers", false, () -> studyPages(item));
                } else {
                    OwnerUi.button(card, category.modifiedStudyBook() ? "Study pages · includes answers"
                            : "Original print · includes answers", false, () -> original(item));
                }
            }
        } catch (Exception corrupt) {
            message("This system could not be read. Use Manage this system’s download to repair it.");
        }
    }

    private void stationQuiz(LinearLayout parent, int number) {
        if (!category.modifiedStudyBook() || !ExamPolicy.allowed(this, "tips-mcqs", approvedAccount)) return;
        TipsQuizBank.Set bank = TipsQuizBank.Set.forCategory(category);
        if (bank != null) OwnerUi.button(parent, "Practise MCQs for Station " + (number + 1),
                false, () -> quiz.select(bank, number + 1));
    }

    private int savedQuestion(JSONObject item) {
        if (!category.id.equals(study().getString(RESUME + "section", ""))
                || !item.optString("id").equals(study().getString(RESUME + "id", ""))) return 0;
        int saved = study().getInt(RESUME + "question", 0);
        JSONObject prompt = item.optJSONArray("questions").optJSONObject(saved);
        return prompt != null && prompt.optString("question").equals(study().getString(RESUME + "prompt", "")) ? saved : 0;
    }

    private void station(int number, int start) {
        station(number,start,null);
    }

    private void loadScenario(JSONObject item) throws Exception {
        if (!item.has("scenarioImage")) return;
        try (InputStream in = new ToacsPackStore(this).openScenarioImage(category, item.getString("scenarioImage"))) {
            scenarioBitmap = BitmapFactory.decodeStream(in);
            if (scenarioBitmap == null) throw new java.io.IOException("Scenario image unavailable");
        }
    }

    // Reading shares the approved screen and its private assets, never the exam save/finish callbacks.
    private void fullStation(JSONArray items, int number, int offset, LinearLayout exam) {
        if (!allowed() || !TipsStationView.supportsFullStation(category)) return;
        JSONObject item = items.optJSONObject(number);
        if (item == null) return;
        mode = "full";
        stationId = item.optString("id");
        if (exam == null) {
            screen(category.tipsTitle() + " · Station " + (number + 1) + " of " + items.length());
            OwnerUi.button(body, "All stations", false, this::system);
            try { loadScenario(item); }
            catch (Exception missing) { message("Image unavailable. Open the original print or repair the download."); }
        }
        ScrollView scroll = (ScrollView) body.getParent();
        int examY = scroll.getScrollY();
        LinearLayout page = OwnerUi.column(this);
        if (exam != null) {
            exam.setVisibility(View.GONE);
            returnToExam = () -> {
                if (!allowed()) return;
                mode = "station";
                scroll.setOnScrollChangeListener(null);
                body.removeView(page);
                exam.setVisibility(View.VISIBLE);
                returnToExam = null;
                scroll.post(() -> scroll.scrollTo(0, examY));
            };
        }
        Runnable practice = exam != null ? returnToExam : () -> station(number, savedQuestion(item));
        String practiceLabel = exam != null ? "Return to exam practice" : "Exam practice";
        OwnerUi.button(page, practiceLabel, false, practice);
        TipsStationView reader = TipsStationView.fullStation(this, item, scenarioBitmap, () -> original(item),
                number > 0 ? () -> fullStation(items, number - 1, 0, null) : null,
                number + 1 < items.length() ? () -> fullStation(items, number + 1, 0, null) : null);
        if (category.hasBookDiagram()) bindDiagram(reader, item);
        page.addView(reader, -1, -2);
        if (exam == null) stationQuiz(page, number);
        OwnerUi.button(page, practiceLabel, false, practice);
        OwnerUi.button(page, "All stations", false, this::system);
        body.addView(page, -1, -2);
        readingY = offset;
        int view = generation;
        scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> {
            if (view == generation && "full".equals(mode)) readingY = y;
        });
        page.post(() -> {
            if (view == generation && "full".equals(mode)) scroll.scrollTo(0, offset);
        });
    }

    private void station(int number, int start, RecallReview.Focus focus) {
        if (!allowed()) return;
        try {
            JSONArray items = stations();
            if (number < 0 || number >= items.length()) return;
            JSONObject item = items.getJSONObject(number);
            mode = "station"; stationId = item.getString("id"); question = start;
            screen(category.tipsTitle() + " · Station " + (number + 1) + " of " + items.length());
            OwnerUi.button(body, "All stations", false, this::system);
            boolean illustrated = TipsProtectedPack.illustrated(category);
            boolean legacyPhotos = illustrated && !item.has("studyPdf");
            if (legacyPhotos)
                OwnerUi.button(body, "Update station content", false, this::downloads);
            if (!legacyPhotos) loadScenario(item);
            RecallReview review=review();
            if(focus!=null && (item.optJSONArray("questions").optJSONObject(start)==null
                    || !focus.id().equals(RecallReview.prompt(item,start)))){system();return;}
            TipsStationView reader = new TipsStationView(this, item, start, position -> {
                question = position;
                if(focus!=null)return;
                JSONObject prompt = item.optJSONArray("questions").optJSONObject(position);
                study().edit().putString(RESUME + "section", category.id).putString(RESUME + "id", stationId)
                        .putInt(RESUME + "question", position)
                        .putString(RESUME + "prompt", prompt == null ? "" : prompt.optString("question")).apply();
            }, illustrated ? null : () -> original(item), () -> {
                if (allowed()) { StudySharing.complete(this, "tips"); system(); }
            },
                    number > 0 ? () -> station(number - 1, 0) : null,
                    number + 1 < items.length() ? () -> station(number + 1, 0) : null,
                    scenarioBitmap,review,focus,next->reviewStation(items,next),this::system);
            if (illustrated && item.has("studyPdf")) {
                reader.addStudyPages(() -> studyPages(item));
                bindDiagram(reader, item);
            } else if (category.hasBookDiagram()) bindDiagram(reader, item);
            if (TipsStationView.supportsFullStation(category)) {
                LinearLayout exam = OwnerUi.column(this);
                OwnerUi.button(exam, TipsStationView.FULL_STATION, true,
                        () -> fullStation(items, number, 0, exam)).setSingleLine(false);
                exam.addView(reader, -1, -2);
                body.addView(exam, -1, -2);
            } else body.addView(reader);
        } catch (Exception corrupt) {
            mode = "system"; screen(category.tipsTitle());
            message("This station could not be opened. Your saved progress is kept.");
            OwnerUi.button(body, "Manage this system’s download", true, this::downloads);
        }
    }

    private void bindDiagram(TipsStationView reader, JSONObject item) {
        int view = generation;
        ToacsCategory selected = category;
        reader.setAnswerImageLoader(() -> {
            if (!canRead(view) || selected != category || !ExamPolicy.allowed(this, "toacs-tips")) return null;
            if (answerBitmap == null) {
                try (InputStream in = new ToacsPackStore(this).openScenarioImage(
                        selected, item.getString("answerImage"))) {
                    answerBitmap = BitmapFactory.decodeStream(in);
                } catch (Exception unavailable) { return null; }
            }
            return answerBitmap;
        });
    }

    private void studyPages(JSONObject item) {
        if (!allowed() || !TipsProtectedPack.illustrated(category)
                || !ExamPolicy.allowed(this, "toacs-tips")) return;
        try {
            int count = item.getInt("studyPageCount");
            if (count < 1 || count > 20) throw new java.io.IOException("Invalid study page count");
            int[] pages = new int[count];
            for (int i = 0; i < count; i++) pages[i] = i + 1;
            if (original != null) original.dismiss();
            original = new TipsOriginalReader(this,
                    new ToacsPackStore(this).originalPdfFile(category, item.getString("studyPdf")),
                    pages, 0, true);
            original.show();
        } catch (Exception missing) { message("Repair this system’s download to restore study pages."); }
    }

    private void original(JSONObject item) {
        if (!allowed() || TipsProtectedPack.illustrated(category)) return;
        try {
            JSONArray source = item.getJSONArray("originalPages");
            int[] pages = new int[source.length()];
            for (int i = 0; i < pages.length; i++) pages[i] = source.getInt(i);
            if (original != null) original.dismiss();
            original = new TipsOriginalReader(this,
                    new ToacsPackStore(this).originalPdfFile(category, item.getString("originalPdf")),
                    pages, item.optInt("originalStartPage", 0));
            original.show();
        } catch (Exception missing) { message("Repair this system’s download to restore the original pages."); }
    }

    private void protectedDownload(int view, TipsProtectedPack pack) {
        ToacsPackStore store = new ToacsPackStore(this);
        boolean installed = store.hasInstalledFiles(pack.category);
        boolean update = installed && pack.updateAvailable(store.installedRevision(pack.category));
        OwnerUi.text(body, pack.category == ToacsCategory.TIPS_ECG
                ? "28 ECG cases with original pages · Station 28 awaits a clearer tracing."
                : pack.category.modifiedStudyBook()
                ? "One download saves all " + stationCount(pack.category.bundledStationCount)
                        + ", model answers, viva questions and study pages. Download the 100 MCQs separately."
                : pack.category.isImagingBook()
                ? "One download saves all " + stationCount(pack.category.bundledStationCount)
                        + ", zoomable images, questions, answers and printable pages for offline use."
                : pack.category == ToacsCategory.TIPS_INSTRUMENTS
                ? "One download saves all 12 stations, questions, answers, zoomable diagrams and 35 PDF pages for offline use."
                : stationCount(pack.category.bundledStationCount)
                        + " with zoomable images, illustrated answers and study pages.",
                16, OwnerUi.INK, false);
        OwnerUi.text(body, "Keep this screen open while downloading. Exam approval is required to read offline.",
                15, OwnerUi.MUTED, false);
        String size;
        try {
            size = android.text.format.Formatter.formatShortFileSize(this, pack.metadata(this).getLong("archiveBytes"));
        } catch (Exception invalid) {
            if (installed) OwnerUi.button(body, "Open stations", true, this::system);
            message("Download information unavailable. Please check for an app update.");
            return;
        }
        if (update) OwnerUi.text(body, "Your current stations stay available offline until the update is verified.",
                15, OwnerUi.INK, false);
        TextView state = OwnerUi.text(body, update ? "Update size · " + size
                : installed ? "Available offline" : "Download size · " + size,
                16, OwnerUi.TEAL, true);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setVisibility(View.GONE);
        body.addView(bar);
        if (installed) OwnerUi.button(body, "Open stations", true, this::system);
        Button action = OwnerUi.button(body, installed ? "Refresh offline copy"
                : pack.category.hasBookDiagram()
                ? "Download entire system for offline use" : "Download and install", true, () -> {});
        if (pack.category.hasBookDiagram()) action.setSingleLine(false);
        action.setOnClickListener(v -> {
            if (!canRead(view) || !TipsAccess.approved(this)) { refresh(); return; }
            final String token = approvedSession, account = approvedAccount;
            action.setEnabled(false);
            bar.setProgress(0);
            bar.setVisibility(View.VISIBLE);
            state.setText("Checking access…");
            worker.execute(() -> {
                try {
                    pack.install(getApplicationContext(), token, client.deviceId(), percent ->
                        runOnUiThread(() -> {
                            if (!canRead(view)) return;
                            bar.setProgress(percent);
                            state.setText(percent == 100 ? "Verifying and installing…" : "Downloading · " + percent + "%");
                        }), () -> token.equals(client.session()) && ExamPolicy.allowed(this, "toacs-tips", account));
                    runOnUiThread(() -> {
                        if (!canRead(view)) return;
                        system();
                        if (installed) android.widget.Toast.makeText(this, "Offline copy refreshed", android.widget.Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception unavailable) {
                    runOnUiThread(() -> {
                        if (!canRead(view)) return;
                        if (unavailable instanceof SecurityException) { refresh(); return; }
                        action.setEnabled(true);
                        bar.setVisibility(View.GONE);
                        state.setText(installed ? "Refresh failed. Your existing offline copy is kept."
                                : "Could not install " + pack.category.tipsTitle() + ". Check your connection and retry.");
                    });
                }
            });
        });
    }

    private void downloads() {
        if (!allowed()) return;
        mode = "download";
        screen(category.tipsTitle() + " · Download");
        final int view = generation;
        ToacsCategory selected = category;
        TipsProtectedPack protectedPack = TipsProtectedPack.forCategory(selected);
        if (protectedPack != null) { protectedDownload(view, protectedPack); return; }
        ToacsCatalog.Entry entry = catalog.entry(selected);
        ToacsPackStore store = new ToacsPackStore(this);
        ToacsDownloadController transfers = new ToacsDownloadController(this);
        boolean full = TipsStationView.supportsFullStation(selected);
        OwnerUi.text(body, full
                ? "One download saves every station, question, answer, image and original page in this system. You can study offline while your exam approval is valid."
                : "Download this system separately. Exam practice and original print are included. Existing downloads and bookmarks are kept during an update.", 16, OwnerUi.INK, false);
        Button check = OwnerUi.button(body, "Check for new stations", false, () -> {
            checkCatalog(view);
        });
        if (entry == null) { message("Download metadata unavailable. Check for new stations."); return; }
        OwnerUi.text(body, entry.manifest.optInt("stationCount") + " stations · "
                + android.text.format.Formatter.formatShortFileSize(this, entry.bytes), 16, OwnerUi.INK, true);
        TextView state = OwnerUi.text(body, "", 16, OwnerUi.TEAL, true);
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100); body.addView(bar);
        Button read = OwnerUi.button(body, "Open stations", true, this::system);
        String downloadLabel = full ? "Download entire system for offline use" : "Download and install";
        Button start = OwnerUi.button(body, store.hasInstalledFiles(selected) ? "Refresh offline copy" : downloadLabel, true, () -> {});
        start.setOnClickListener(v -> {
            if (!allowed()) return;
            if (!TipsAccess.approved(this)) { message("Offline approval could not be saved. Reconnect and check approval before downloading."); return; }
            if (store.hasInstalledFiles(selected)) {
                if (!check.isEnabled()) return;
                start.setEnabled(false);
                check.setEnabled(false);
                state.setText("Checking for updated material…");
                worker.execute(() -> {
                    ToacsCatalog found = null;
                    try { found = ToacsCatalog.forRefresh(this, selected); }
                    catch (Exception ignored) { }
                    ToacsCatalog verified = found;
                    runOnUiThread(() -> {
                        if (!canRead(view) || selected != category || !TipsAccess.approved(this)) return;
                        check.setEnabled(true);
                        start.setEnabled(true);
                        if (verified == null) {
                            state.setText("Refresh failed. Your existing offline copy is kept.");
                            return;
                        }
                        catalog = verified;
                        ToacsCatalog.Entry latest = catalog.entry(selected);
                        if (BulkStudyService.start(this, Collections.singletonMap(selected, latest), true)) downloads();
                        else state.setText("Could not queue refresh. Your existing offline copy is kept.");
                    });
                });
                return;
            }
            if (BulkStudyService.start(this, Collections.singletonMap(selected, entry), true)) downloads();
            else message("Android could not queue this download. Please retry.");
        });
        if (full) start.setSingleLine(false);
        Button stop = OwnerUi.button(body, "Stop download", false, () -> {
            if (!allowed()) return;
            BulkStudyService.forget(this, selected, null);
            long id = new ToacsDownloadState(this).jobId(selected);
            if (id >= 0) transfers.discardJob(selected, id);
            downloads();
        });
        progress.post(new Runnable() { public void run() {
            if (!canRead(view)) return;
            boolean active = BulkStudyService.selected(TipsActivity.this, selected);
            boolean installed = store.hasInstalledFiles(selected);
            boolean current = store.matchesInstalled(selected, entry);
            ToacsDownloadController.Progress p = transfers.progress(selected);
            start.setText(installed ? "Refresh offline copy" : downloadLabel);
            read.setVisibility(installed ? View.VISIBLE : View.GONE);
            start.setEnabled(!active); stop.setVisibility(active ? View.VISIBLE : View.GONE);
            check.setEnabled(!active);
            bar.setVisibility(active ? View.VISIBLE : View.GONE);
            if (active && p.total > 0) {
                int percent = (int) Math.min(100, p.received * 100 / p.total);
                bar.setIndeterminate(false); bar.setProgress(percent);
                state.setText(percent == 100 ? "Verifying and installing…" : "Downloading · " + percent + "%");
            } else if (active) { bar.setIndeterminate(true); state.setText("Queued · Download continues in the background"); }
            else if (p.status == DownloadManager.STATUS_FAILED) state.setText("Download interrupted. Tap " + start.getText() + " to retry.");
            else state.setText(current ? "Downloaded · 100% · Available offline" : installed
                    ? "An update is available · Existing stations remain available offline" : "Not downloaded · Tap " + downloadLabel);
            if (active) progress.postDelayed(this, 600);
        }});
    }

    private void checkCatalog(int view) {
        message("Checking available systems and updates…");
        worker.execute(() -> {
            ToacsCatalog found = null;
            try {
                ToacsCatalog next = ToacsCatalog.fetchLatest();
                if (next.includesSupportedPacksFrom(new ToacsCatalog(this))) found = next;
            } catch (Exception ignored) { }
            final ToacsCatalog result = found;
            runOnUiThread(() -> {
                if (!canRead(view)) return;
                if (result == null) { message("Could not check for updates. Existing downloads remain available."); return; }
                catalog = result; downloads();
            });
        });
    }

    @Override void navigateUp() {
        if ("full".equals(mode) && returnToExam != null) { returnToExam.run(); return; }
        if(getIntent().hasExtra(QuizRevisionSource.INDEX)){finish();return;}
        if(ClinicalRevisionSource.launched(this)){finish();return;}
        if (approvedSession.isEmpty() || "menu".equals(mode)) { finish(); return; }
        if (("quiz".equals(mode)||"fundus-quiz".equals(mode)) && ExamPolicy.allowed(this,"tips-mcqs")) quiz.menu();
        else if ("station".equals(mode) || "full".equals(mode)) system(); else systems();
    }
    @Override public void onBackPressed() { navigateUp(); }
    @Override void clearContent() {
        returnToExam = null;
        progress.removeCallbacksAndMessages(null);
        if (original != null) { original.dismiss(); original = null; }
        super.clearContent();
        if (scenarioBitmap != null) { scenarioBitmap.recycle(); scenarioBitmap = null; }
        if (answerBitmap != null) { answerBitmap.recycle(); answerBitmap = null; }
    }
}
