package com.slashpromo.app;

import android.text.Html;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Book headings from the approved catalog or the member's authenticated chapter stream. */
final class ShortCaseTopics {
    private static final Pattern ANCHOR = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final Pattern HEADER = Pattern.compile("<section\\b([^>]{1,384})>(.{0,1024}?)<header\\b[^>]{0,128}>(.{0,1024}?)<h2\\b[^>]{0,128}>(.{1,512}?)</h2>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
    private static final Pattern ID = Pattern.compile("\\bid\\s*=\\s*[\"']([A-Za-z0-9_-]{1,100})[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGES = Pattern.compile("<small\\b[^>]*>(.*?)</small>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    static final class Topic {
        final ShortCaseChapter chapter;
        final String anchor, title, displayTitle, pages, titleKey, searchKey;
        Topic(ShortCaseChapter chapter, String anchor, String title, String pages) {
            this.chapter = chapter;
            this.anchor = anchor;
            this.title = title;
            this.pages = pages;
            displayTitle = collectionHeading(chapter, anchor, title);
            titleKey = normalize(displayTitle);
            searchKey = titleKey + " " + normalize(chapter.title);
        }

        private static String collectionHeading(ShortCaseChapter chapter, String anchor, String title) {
            if (chapter.section != ShortCaseChapter.Section.SYSTEM_WISE || !"Introduction".equalsIgnoreCase(title))
                return title;
            // A curated topic keeps its original chapter ID before its original topic anchor.
            int separator = anchor.lastIndexOf("-topic-");
            if (separator < 1) return title;
            ShortCaseChapter source = ShortCaseChapter.byId(anchor.substring(0, separator));
            return source == null || source.section == ShortCaseChapter.Section.SYSTEM_WISE
                    ? title : source.title + " · " + title;
        }
    }

    static String normalize(String text) {
        String value = Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT)
                .replaceAll("\\p{M}+", "").replaceAll("['’]", "")
                .replace("haem", "hem").replace("aemia", "emia").replace("oedem", "edem")
                .replace("oesoph", "esoph").replace("coeliac", "celiac")
                .replace("tumour", "tumor").replace("ischaem", "ischem");
        return value.replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static List<Topic> matches(List<Topic> topics, String input) {
        String key = normalize(input);
        if (key.isEmpty()) return topics;
        String[] terms = key.split(" ");
        List<Topic> exact = new ArrayList<>(), title = new ArrayList<>(), combined = new ArrayList<>();
        for (Topic topic : topics) {
            boolean inTitle = true, found = true;
            for (String term : terms) {
                if (!topic.searchKey.contains(term)) { found = false; break; }
                if (!topic.titleKey.contains(term)) inTitle = false;
            }
            if (found) {
                if (topic.titleKey.equals(key)) exact.add(topic);
                else if (inTitle) title.add(topic);
                else combined.add(topic);
            }
        }
        exact.addAll(title);
        exact.addAll(combined);
        return exact;
    }

    static List<Topic> fromCatalog(JSONObject body, ShortCaseChapter scope) throws JSONException {
        List<Topic> result = new ArrayList<>();
        JSONArray chapters = body.getJSONArray("chapters");
        for (int i = 0; i < chapters.length(); i++) {
            JSONObject entry = chapters.getJSONObject(i);
            ShortCaseChapter chapter = ShortCaseChapter.byId(entry.getString("id"));
            if (chapter == null || (scope != null && scope != chapter)) continue;
            JSONArray topics = entry.getJSONArray("topics");
            HashSet<String> seen = new HashSet<>();
            for (int j = 0; j < topics.length(); j++) {
                JSONObject item = topics.getJSONObject(j);
                String anchor = item.getString("anchor"), title = item.getString("title").trim();
                if (ANCHOR.matcher(anchor).matches() && !title.isEmpty() && seen.add(anchor))
                    result.add(new Topic(chapter, anchor, title, item.optString("pages", "")));
            }
        }
        return result;
    }

    private static String text(String html) {
        return Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT).toString().trim();
    }

    /** A bounded overlap keeps headings split across chunks; large inline images never enter a DOM. */
    static List<Topic> fromDownload(ShortCaseChapter chapter, InputStream input) throws IOException {
        List<Topic> result = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
        char[] buffer = new char[32768];
        StringBuilder window = new StringBuilder();
        int n;
        while ((n = reader.read(buffer)) != -1) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            window.append(buffer, 0, n);
            Matcher header = HEADER.matcher(window);
            while (header.find()) {
                Matcher cls = CLASS.matcher(header.group(1)), id = ID.matcher(header.group(1));
                if (!cls.find() || !(" " + cls.group(1).trim().replaceAll("\\s+", " ") + " ").contains(" topic ")
                        || !id.find() || !seen.add(id.group(1))) continue;
                String title = text(header.group(4));
                if (title.isEmpty()) continue;
                Matcher pages = PAGES.matcher(header.group(2));
                result.add(new Topic(chapter, id.group(1), title, pages.find() ? text(pages.group(1)) : ""));
            }
            if (window.length() > 4096) window.delete(0, window.length() - 4096);
        }
        return result;
    }

    private ShortCaseTopics() {}
}
