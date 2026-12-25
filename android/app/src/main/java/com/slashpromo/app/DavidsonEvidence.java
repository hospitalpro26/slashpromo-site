package com.slashpromo.app;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Ask reads only this account's approved, installed edition. No copied index or query history. */
final class DavidsonEvidence {
    static final String CITATION = "davidsonCitationPage";
    static final String OWNER = "davidsonCitationOwner";
    private static final BookEdition BOOK = BookEdition.DAVIDSON;
    private static final int MAX_PAGES = 96;
    private DavidsonEvidence() {}

    private static String account(Context context, String session) throws Exception {
        if (session == null || session.isEmpty()) throw new SecurityException();
        AccountClient client = new AccountClient(context);
        JSONObject ticket = new OxfordClinicalOffline(context, client, BookEdition.EXAM).approval(session);
        if (!new ExamPolicy(ticket.getJSONObject("policy")).allowsDiscovery(BOOK.slug)
                || !session.equals(client.session())) throw new SecurityException();
        return ticket.getString("account");
    }

    private static boolean present(File directory) {
        return new File(directory,"original.pdf").length() >= 16 && new File(directory,"study.db").length() >= 100;
    }

    static boolean available(Context context, String session) {
        try { return present(DavidsonBook.directory(context, account(context,session))); }
        catch (Exception unavailable) { return false; }
    }

    static Intent open(Context context, String session, int page) {
        if (page < 1 || page > DavidsonBook.PAGES) return null;
        try {
            String id = account(context,session);
            if (present(DavidsonBook.directory(context,id)))
                return new Intent(context,DavidsonActivity.class).putExtra(CITATION,page).putExtra(OWNER,id);
        } catch (Exception unavailable) { /* A citation never grants access. */ }
        return null;
    }

    private static void check(BooleanSupplier live) {
        if (Thread.currentThread().isInterrupted() || !live.getAsBoolean()) throw new CancellationException();
    }

    // Worker thread only. The caller's live predicate includes the foreground server
    // verification when online, the request identity and the current exam permission.
    static List<StudyEvidence.Answer> answer(Context context, String session, String question,
            BooleanSupplier live, IntConsumer progress) throws Exception {
        check(live);
        String id = account(context,session);
        File directory = DavidsonBook.directory(context,id);
        if (!DavidsonOfflineState.isInstalled(directory)) throw new IOException("Refresh your offline book.");
        check(live);
        List<StudyEvidence.Answer> result;
        try (SQLiteDatabase db = CmdtBook.open(directory)) {
            result = search(db,question,live,progress);
        }
        check(live);
        if (!id.equals(account(context,session)) || !present(directory)) throw new SecurityException();
        progress.accept(100);
        return result;
    }

    // Recognise two adjacent, distinct title lines only. Never infer that the
    // rest of a page, another column or another page belongs to that topic.
    private static final Pattern HEADING = Pattern.compile(
            "(?im)^[ \\t]*([\\p{L}][\\p{L}\\p{N} \\t'’()/–-]{1,85}):?[ \\t]*\\r?\\n[ \\t]*"
            + "(clinical features|clinical presentation|signs and symptoms|symptoms and signs|symptoms|"
            + "risk factors|investigations|management|causes|diagnosis|treatment|complications|"
            + "prevention|aetiology|etiology|pathophysiology|pathogenesis)[ \\t]*(?::[ \\t]*|(?=\\r?$))");
    private static final Pattern INTRO = Pattern.compile("(?:\\r?\\n)?[ \\t]*[^\\r\\n]{15,480}[.!](?=[ \\t]*(?:\\r?\\n|$))");

    private static void addPage(List<StudyEvidence.Page> pages, int number, String text, List<String> terms) {
        Matcher header = HEADING.matcher(text);
        int start = 0;
        while (header.find()) {
            // Keep bare pairs of headings out of the normal sentence matcher.
            if (header.start() > start)
                pages.add(new StudyEvidence.Page(BOOK.slug,BOOK.title,number,"",text.substring(start,header.start())));
            start = header.end();
            if (!terms.equals(StudyEvidence.terms(header.group()))
                    && !terms.equals(StudyEvidence.terms(header.group(1)))) continue;
            Matcher intro = INTRO.matcher(text).region(start,text.length());
            if (intro.lookingAt()) {
                String passage = text.substring(header.start(),intro.end());
                pages.add(new StudyEvidence.Page(BOOK.slug,BOOK.title,number,"",passage,header.group(2),true));
            }
        }
        if (start < text.length())
            pages.add(new StudyEvidence.Page(BOOK.slug,BOOK.title,number,"",text.substring(start)));
    }

    // Match individual quoted tokens across the entire FTS4 index before loading
    // any page bodies. Common words and the printed alphabetical index should not
    // crowd out a specific topic near the end of a long textbook.
    static List<StudyEvidence.Answer> search(SQLiteDatabase db, String question,
            BooleanSupplier live, IntConsumer progress) {
        check(live);
        List<String> terms = StudyEvidence.terms(question);
        if (terms.isEmpty()) return Collections.emptyList();
        double[] score = new double[DavidsonBook.PAGES + 1];
        int done = 0;
        for (String term : terms) {
            check(live);
            // StudyEvidence.terms supplies only alphanumeric tokens, including spelling
            // variants and expanded abbreviations. Never pass user syntax to MATCH.
            String expression = "\"" + term + "\"";
            try (Cursor cursor = db.rawQuery("SELECT docid,matchinfo(page_search,'x') FROM page_search "
                    + "WHERE page_search MATCH ?", new String[]{expression})) {
                double weight = Math.log(1.0 + DavidsonBook.PAGES / (1.0 + cursor.getCount()));
                while (cursor.moveToNext()) {
                    int page = cursor.getInt(0);
                    if (page < 1 || page > DavidsonBook.PAGES) continue;
                    // FTS4 x: first native-endian integer is hits in this row's body.
                    int hits = ByteBuffer.wrap(cursor.getBlob(1)).order(ByteOrder.nativeOrder()).getInt();
                    score[page] += weight * (1 + Math.min(6,hits) * .16);
                }
            }
            progress.accept(++done * 30 / terms.size());
        }
        List<Integer> ranked = new ArrayList<>();
        for (int i = 1; i < score.length; i++) {
            if (i >= DavidsonBook.INDEX) score[i] *= .1;
            if (score[i] > 0) ranked.add(i);
        }
        ranked.sort((a,b) -> Double.compare(score[b],score[a]));
        int count = Math.min(MAX_PAGES,ranked.size());
        List<StudyEvidence.Page> pages = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            if (i % 12 == 0) {
                check(live);
                progress.accept(30 + 45 * i / count);
            }
            int page = ranked.get(i);
            try (Cursor cursor = db.rawQuery("SELECT s.body FROM page_search s JOIN pages p ON p.id=s.docid "
                    + "JOIN chapters c ON c.id=p.chapter WHERE s.docid=? AND length(s.body) BETWEEN 12 AND 24000",
                    new String[]{Integer.toString(page)})) {
                if (!cursor.moveToFirst()) continue;
                // One page often discusses several conditions. Never attribute a
                // sentence to a topic solely because its chapter mentions that topic.
                addPage(pages,page,cursor.getString(0),terms);
            }
        }
        check(live);
        progress.accept(80);
        List<StudyEvidence.Answer> found = StudyEvidence.answer(question,pages);
        check(live);
        return found;
    }
}
