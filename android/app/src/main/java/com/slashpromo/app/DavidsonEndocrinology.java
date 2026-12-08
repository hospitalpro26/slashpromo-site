package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Chapter navigation and layout only. Source text and illustrations remain in the approved local book. */
final class DavidsonEndocrinology {
    static final int CHAPTER = 20, FIRST = 648, LAST = 701;
    static final String PDF_HASH = "be9776b7ad7a2758e2a86d9dae905bd1d78e35865dee3dd530bad8b8e3a864f1";
    private static final int MAX_METADATA_BYTES = 4_000_000, MAX_IMAGE_PIXELS = 2_000_000;
    private static final int MAX_ANSWER_IMAGE_PIXELS = 6_000_000;
    private static final ChapterSpec ENDOCRINOLOGY = new ChapterSpec(CHAPTER, "Endocrinology", FIRST, LAST, 647);
    private static final ChapterSpec CARDIOLOGY = new ChapterSpec(16, "Cardiology", 386, 478, 385);

    /** Approved chapter boundaries are code-owned; downloaded metadata cannot widen them. */
    private static final class ChapterSpec {
        final int chapter, first, last, indexPage;
        final String title;
        ChapterSpec(int chapter, String title, int first, int last, int indexPage) {
            this.chapter = chapter; this.title = title; this.first = first; this.last = last; this.indexPage = indexPage;
        }
        int printed(int value) throws IOException {
            if (value < first || value > last) throw new IOException("Source page outside " + title);
            return value;
        }
    }

    static Catalog load(Context context) throws Exception {
        return load(context, R.raw.davidson_endocrinology, ENDOCRINOLOGY);
    }

    static Catalog loadCardiology(Context context) throws Exception {
        return load(context, R.raw.davidson_cardiology, CARDIOLOGY);
    }

    private static Catalog load(Context context, int resource, ChapterSpec spec) throws Exception {
        try (InputStream in = context.getResources().openRawResource(resource)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) {
                if (out.size() + n > MAX_METADATA_BYTES) throw new IOException("Study index is too large");
                out.write(buffer, 0, n);
            }
            return new Catalog(new JSONObject(out.toString("UTF-8")), spec);
        }
    }

    static Catalog parse(JSONObject index) throws Exception { return new Catalog(index, ENDOCRINOLOGY); }
    static Catalog parseCardiology(JSONObject index) throws Exception { return new Catalog(index, CARDIOLOGY); }

    static final class Group {
        final String id, title;
        final int first, last, start;
        final List<String> topicIds;
        Group(JSONObject source, ChapterSpec spec) throws Exception {
            id = identifier(source.getString("id"));
            title = title(source.getString("title"));
            first = spec.printed(source.getInt("first"));
            last = spec.printed(source.getInt("last"));
            start = spec.printed(source.optInt("start", first));
            if (last < first || start < first || start > last) throw new IOException("Invalid main topic range");
            JSONArray ids = source.getJSONArray("topics");
            ArrayList<String> children = new ArrayList<>();
            for (int i = 0; i < ids.length(); i++) {
                String value = identifier(ids.getString(i));
                if (children.contains(value)) throw new IOException("Repeated topic in group");
                children.add(value);
            }
            if (children.isEmpty()) throw new IOException("Empty main topic");
            topicIds = Collections.unmodifiableList(children);
        }
    }

    static final class Topic {
        final String id, group, title, context;
        final int first, last, start;
        final List<Section> sections;
        final List<String> aliases;
        Topic(JSONObject source, ChapterSpec spec) throws Exception {
            id = identifier(source.getString("id"));
            group = identifier(source.getString("group"));
            title = title(source.getString("title"));
            context = source.optString("context", "");
            first = spec.printed(source.getInt("first"));
            last = spec.printed(source.getInt("last"));
            start = spec.printed(source.optInt("start", first));
            if (last < first || start < first || start > last) throw new IOException("Invalid subtopic range");
            ArrayList<String> alternatives = new ArrayList<>();
            JSONArray labels = source.optJSONArray("aliases");
            if (labels != null) for (int i = 0; i < labels.length(); i++) alternatives.add(title(labels.getString(i)));
            aliases = Collections.unmodifiableList(alternatives);
            JSONArray rows = source.getJSONArray("sections");
            ArrayList<Section> items = new ArrayList<>();
            Set<String> used = new LinkedHashSet<>();
            for (int i = 0; i < rows.length(); i++) {
                Section section = new Section(rows.getJSONObject(i), spec);
                if (!used.add(section.id) || section.first < first || section.last > last)
                    throw new IOException("Section lies outside its subtopic");
                items.add(section);
            }
            if (items.isEmpty()) throw new IOException("Subtopic has no source sections");
            sections = Collections.unmodifiableList(items);
        }
    }

    static final class Region {
        final int page, kind;
        final RectF rect;
        Region(JSONArray source, ChapterSpec spec) throws Exception {
            if (source.length() < 6) throw new IOException("Incomplete source region");
            page = spec.printed(source.getInt(0));
            float left = (float)source.getDouble(1), top = (float)source.getDouble(2);
            float right = (float)source.getDouble(3), bottom = (float)source.getDouble(4);
            kind = source.getInt(5);
            if (!Float.isFinite(left) || !Float.isFinite(top) || !Float.isFinite(right)
                    || !Float.isFinite(bottom) || left < 0 || top < 0 || right > 612 || bottom > 782
                    || left >= right || top >= bottom || (kind != 0 && kind != 1))
                throw new IOException("Invalid source region");
            rect = new RectF(left, top, right, bottom);
        }
    }

    static final class Section {
        final String id, title, cacheKey;
        final int first, last;
        final List<Region> regions;
        // Optional explicit table reading order, followed by the original-layout regions.
        final List<Region> textRegions;
        Section(JSONObject source, ChapterSpec spec) throws Exception {
            cacheKey = DavidsonTextCache.digest(source.toString());
            id = identifier(source.getString("id"));
            title = title(source.getString("title"));
            ArrayList<Region> list = regions(source.getJSONArray("regions"), spec);
            if (list.isEmpty()) throw new IOException("Section has no source regions");
            JSONArray text = source.optJSONArray("textRegions");
            ArrayList<Region> texts = text == null ? new ArrayList<>() : regions(text, spec);
            for (Region region : texts) if (region.kind != 0) throw new IOException("Invalid table text region");
            int start = spec.last, end = spec.first;
            for (Region region : list) { start = Math.min(start, region.page); end = Math.max(end, region.page); }
            for (Region region : texts) { start = Math.min(start, region.page); end = Math.max(end, region.page); }
            first = start; last = end;
            regions = Collections.unmodifiableList(list);
            textRegions = Collections.unmodifiableList(texts);
        }
    }

    interface ReadProgress {
        /** total == 0 means the source is opening; other updates count completed pages/illustrations. */
        void update(String stage, int completed, int total);
        /** Exact text without bitmaps, delivered before any illustration rendering. */
        default void textReady(List<Block> text) { }
    }

    static final class Block {
        final String text;
        final Bitmap image;
        final int page;
        Block(String text, Bitmap image, int page) { this.text = text; this.image = image; this.page = page; }
    }

    static final class Answer {
        final List<Block> blocks;
        Answer(List<Block> blocks) { this.blocks = Collections.unmodifiableList(blocks); }
        void discard() {
            for (Block block : blocks) if (block.image != null && !block.image.isRecycled()) block.image.recycle();
        }
    }

    static final class Catalog {
        final int chapter, first, last, indexPage;
        final String title;
        private final ChapterSpec spec;
        private final String metadataKey;
        private final List<Group> groups;
        private final List<Topic> topics;
        private final Map<String, Group> groupById = new LinkedHashMap<>();
        private final Map<String, Topic> topicById = new LinkedHashMap<>();
        private final Map<Integer, String> glyphs = new LinkedHashMap<>();
        private final Map<String, Map<Integer, String>> glyphsByFont = new LinkedHashMap<>();
        private final Set<String> excludedTextFonts = new LinkedHashSet<>();
        private final boolean sortTextByPosition;
        private final Set<Section> sections = new LinkedHashSet<>();

        Catalog(JSONObject source, ChapterSpec spec) throws Exception {
            this.spec = spec;
            chapter = spec.chapter; title = spec.title; first = spec.first; last = spec.last; indexPage = spec.indexPage;
            metadataKey = DavidsonTextCache.digest(source.toString());
            if (source.getInt("version") != 1 || source.getInt("chapter") != chapter
                    || !PDF_HASH.equals(source.optString("pdfSha256", PDF_HASH)))
                throw new IOException("This study index belongs to a different edition");
            if (source.has("first") && source.getInt("first") != first
                    || source.has("last") && source.getInt("last") != last
                    || source.has("indexPage") && source.getInt("indexPage") != indexPage)
                throw new IOException("Unexpected " + title + " chapter range");
            String textOrder = source.optString("textOrder", "position");
            if (!textOrder.equals("position") && !textOrder.equals("source"))
                throw new IOException("Unverified source text order");
            sortTextByPosition = textOrder.equals("position");
            JSONArray excludedFonts = source.optJSONArray("excludedTextFonts");
            if (excludedFonts != null) {
                if (excludedFonts.length() > 100) throw new IOException("Too many excluded source fonts");
                for (int i = 0; i < excludedFonts.length(); i++) {
                    String font = excludedFonts.getString(i);
                    if (font.isEmpty() || font.length() > 200 || !excludedTextFonts.add(font))
                        throw new IOException("Invalid excluded source font");
                }
            }
            glyphs.putAll(glyphMap(source.optJSONObject("glyphs")));
            JSONObject fontReplacements = source.optJSONObject("glyphsByFont");
            if (fontReplacements != null) {
                if (fontReplacements.length() > 1000) throw new IOException("Too many source fonts");
                java.util.Iterator<String> fonts = fontReplacements.keys();
                while (fonts.hasNext()) {
                    String font = fonts.next();
                    if (font.isEmpty() || font.length() > 200) throw new IOException("Invalid source font");
                    Map<Integer, String> replacements = glyphMap(fontReplacements.getJSONObject(font));
                    for (Map.Entry<Integer, String> entry : replacements.entrySet()) {
                        String fallback = glyphs.get(entry.getKey());
                        if (fallback != null && !fallback.equals(entry.getValue()))
                            throw new IOException("Ambiguous source glyph requires an exact font");
                    }
                    glyphsByFont.put(font, Collections.unmodifiableMap(replacements));
                }
            }
            JSONArray gs = source.getJSONArray("groups"), ts = source.getJSONArray("topics");
            if (gs.length() > 100 || ts.length() > 1000) throw new IOException("Study catalog is too large");
            ArrayList<Group> categories = new ArrayList<>();
            for (int i = 0; i < gs.length(); i++) {
                Group group = new Group(gs.getJSONObject(i), spec);
                if (groupById.put(group.id, group) != null) throw new IOException("Duplicate main topic ID");
                categories.add(group);
            }
            for (int i = 0; i < ts.length(); i++) {
                Topic topic = new Topic(ts.getJSONObject(i), spec);
                if (topicById.put(topic.id, topic) != null) throw new IOException("Duplicate subtopic ID");
                sections.addAll(topic.sections);
            }
            ArrayList<Topic> ordered = new ArrayList<>();
            Set<String> attached = new LinkedHashSet<>();
            for (Group group : categories) {
                for (String id : group.topicIds) {
                    Topic topic = topicById.get(id);
                    if (topic == null || !topic.group.equals(group.id) || !attached.add(id)
                            || topic.first < group.first || topic.last > group.last)
                        throw new IOException("Subtopic has an invalid parent");
                    ordered.add(topic);
                }
            }
            if (attached.size() != topicById.size() || categories.isEmpty())
                throw new IOException("Study catalog has unattached topics");
            groups = Collections.unmodifiableList(categories);
            topics = Collections.unmodifiableList(ordered);
        }

        List<Group> groups() { return groups; }
        Group group(String id) { return groupById.get(id); }
        Topic topic(String id) { return topicById.get(id); }
        List<Topic> groupTopics(String id) {
            Group group = group(id);
            if (group == null) return Collections.emptyList();
            ArrayList<Topic> result = new ArrayList<>();
            for (String child : group.topicIds) result.add(topicById.get(child));
            return Collections.unmodifiableList(result);
        }
        boolean containsPage(int printed) { return printed >= first && printed <= last; }
        int physical(SQLiteDatabase db, int printed) { return DavidsonEndocrinology.physical(db, printed, spec); }
        String readable(String raw) throws IOException { return DavidsonEndocrinology.readable(raw, glyphs); }

        List<Topic> search(String query, String groupId) {
            List<String> variants = variants(query);
            if (variants.isEmpty()) return Collections.emptyList();
            Map<Topic, Integer> ranked = new LinkedHashMap<>();
            for (Topic topic : topics) {
                if (groupId != null && !groupId.isEmpty() && !topic.group.equals(groupId)) continue;
                String title = normalize(topic.title), hay = searchable(topic);
                int score = 0;
                for (String variant : variants) {
                    if (!hasTerms(hay, variant)) continue;
                    int match = title.equals(variant) ? 100 : title.startsWith(variant) ? 80 : hasTerms(title, variant) ? 60 : 30;
                    score = Math.max(score, match);
                }
                if (score > 0) ranked.put(topic, score);
            }
            ArrayList<Topic> result = new ArrayList<>(ranked.keySet());
            // Stable sorting keeps Davidson's sequence for equally relevant results.
            Collections.sort(result, Comparator.comparingInt((Topic topic) -> ranked.get(topic)).reversed());
            return result;
        }

        /** A page and chapter are mandatory; generic headings never cross into another chapter. */
        Topic match(String title, int chapter, String printedLabel, String context) {
            if (chapter != this.chapter) return null;
            int page;
            try { page = Integer.parseInt(printedLabel); }
            catch (Exception invalid) { return null; }
            if (!containsPage(page)) return null;
            String needle = normalize(title), surrounding = normalize(context);
            if (needle.isEmpty()) return null;
            Topic best = null;
            int bestScore = 0;
            boolean ambiguous = false;
            for (Topic topic : topics) {
                if (page < topic.first || page > topic.last) continue;
                String candidate = normalize(topic.title);
                boolean exact = needle.equals(candidate);
                for (String alias : topic.aliases) exact |= needle.equals(normalize(alias));
                boolean parent = containsPhrase(surrounding, candidate);
                if (!exact && !parent) continue;
                if (!exact) {
                    boolean section = false;
                    for (Section item : topic.sections)
                        if (page >= item.first && page <= item.last && needle.equals(normalize(item.title))) section = true;
                    if (!section) continue;
                }
                int score = exact ? 100 : 50;
                if (page == topic.start) score += 10;
                if (parent) score += 20;
                Group group = group(topic.group);
                if (group != null && containsPhrase(surrounding, normalize(group.title))) score += 5;
                if (score > bestScore) { best = topic; bestScore = score; ambiguous = false; }
                else if (score == bestScore) ambiguous = true;
            }
            return ambiguous ? null : best;
        }

        private String searchable(Topic topic) {
            StringBuilder text = new StringBuilder(topic.title).append(' ').append(topic.context);
            Group group = group(topic.group);
            if (group != null) text.append(' ').append(group.title);
            for (String alias : topic.aliases) text.append(' ').append(alias);
            for (Section section : topic.sections) text.append(' ').append(section.title);
            return normalize(text.toString());
        }

        Answer read(File directory, Section section) throws Exception {
            return read(directory, section, (stage, completed, total) -> { });
        }

        Answer read(File directory, Section section, ReadProgress progress) throws Exception {
            if (!sections.contains(section)) throw new IOException("Source section belongs to a different study catalog");
            ArrayList<Block> blocks = new ArrayList<>();
            File source = new File(directory, "original.pdf");
            ArrayList<Region> ordered = new ArrayList<>(section.textRegions);
            ordered.addAll(section.regions);
            int images = 0;
            for (Region region : ordered) if (region.kind == 1) images++;
            int pixels = Math.min(MAX_IMAGE_PIXELS, MAX_ANSWER_IMAGE_PIXELS / Math.max(1, images));
            DavidsonPdfText.check();
            progress.update("Opening downloaded book", 0, 0);
            try (SQLiteDatabase db = CmdtBook.open(directory)) {
                // Validate every printed-page mapping even when an exact text cache is available.
                Map<Integer, Integer> pageIndices = new LinkedHashMap<>();
                Map<Integer, List<Region>> textByPage = new LinkedHashMap<>();
                ArrayList<Region> textRegions = new ArrayList<>();
                for (Region region : ordered) {
                    DavidsonPdfText.check();
                    if (!pageIndices.containsKey(region.page)) pageIndices.put(region.page, physical(db, region.page) - 1);
                    if (region.kind == 0) {
                        List<Region> pageRegions = textByPage.get(region.page);
                        if (pageRegions == null) { pageRegions = new ArrayList<>(); textByPage.put(region.page, pageRegions); }
                        pageRegions.add(region);
                        textRegions.add(region);
                    }
                }
                int total = textByPage.size() + images + 1; // Final unit assembles and validates the answer.
                int completed = 0;
                // Keep existing Endocrinology cache names, while isolating every additional chapter.
                String cacheSection = (chapter == CHAPTER ? "" : "chapter-" + chapter + "-") + section.id + "-" + section.cacheKey;
                DavidsonTextCache cache = new DavidsonTextCache(directory, metadataKey, cacheSection, pageIndices.toString());
                List<String> cached = cache.read(textRegions.size());
                Map<Region, String> extracted = new LinkedHashMap<>();
                if (cached != null) {
                    for (int i = 0; i < textRegions.size(); i++) extracted.put(textRegions.get(i), cached.get(i));
                    completed = textByPage.size();
                    progress.update("Opening saved text", completed, total);
                } else if (!textByPage.isEmpty()) {
                    try (PDDocument doc = DavidsonPdfText.open(source, directory)) {
                        for (Map.Entry<Integer, List<Region>> entry : textByPage.entrySet()) {
                            DavidsonPdfText.check();
                            int page = pageIndices.get(entry.getKey());
                            if (page >= doc.getNumberOfPages()) throw new IOException("Source page unavailable");
                            progress.update("Preparing text · page " + entry.getKey(), completed, total);
                            DavidsonPdfText extractor = new DavidsonPdfText(glyphsByFont, excludedTextFonts, sortTextByPosition);
                            List<Region> pageRegions = entry.getValue();
                            for (int i = 0; i < pageRegions.size(); i++) extractor.addRegion("region-" + i, pageRegions.get(i).rect);
                            extractor.extractRegions(doc.getPage(page));
                            for (int i = 0; i < pageRegions.size(); i++) {
                                DavidsonPdfText.check();
                                String content = extractor.getTextForRegion("region-" + i).trim();
                                if (content.isEmpty()) throw new IOException("This source region has no readable text");
                                readable(content); // Unknown source symbols must never be cached as usable text.
                                extracted.put(pageRegions.get(i), content);
                            }
                            progress.update("Prepared text · page " + entry.getKey(), ++completed, total);
                        }
                    }
                    ArrayList<String> raw = new ArrayList<>();
                    for (Region region : textRegions) raw.add(extracted.get(region));
                    DavidsonPdfText.check();
                    cache.write(raw);
                }
                DavidsonPdfText.check();
                ArrayList<Block> preview = new ArrayList<>();
                StringBuilder previewText = new StringBuilder();
                int previewPage = first;
                for (Region region : ordered) {
                    if (region.kind == 0) {
                        if (previewText.length() == 0) previewPage = region.page;
                        else previewText.append("\n\n");
                        previewText.append(extracted.get(region));
                    } else if (previewText.length() > 0) {
                        preview.add(new Block(readable(previewText.toString()), null, previewPage));
                        previewText.setLength(0);
                    }
                }
                if (previewText.length() > 0) preview.add(new Block(readable(previewText.toString()), null, previewPage));
                if (!preview.isEmpty()) progress.textReady(Collections.unmodifiableList(preview));
                DavidsonPdfText.check();
                // Open the platform renderer only after text extraction; the two PDF engines never
                // hold their largest working sets at the same time.
                try (ParcelFileDescriptor descriptor = images == 0 ? null : ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer renderer = descriptor == null ? null : new PdfRenderer(descriptor)) {
                    StringBuilder paragraphText = new StringBuilder();
                    int textPage = first;
                    for (Region region : ordered) {
                        DavidsonPdfText.check();
                        int page = pageIndices.get(region.page);
                        if (region.kind == 0) {
                            if (paragraphText.length() == 0) textPage = region.page;
                            else paragraphText.append("\n\n");
                            paragraphText.append(extracted.get(region));
                        } else {
                            if (paragraphText.length() > 0) {
                                blocks.add(new Block(readable(paragraphText.toString()), null, textPage));
                                paragraphText.setLength(0);
                            }
                            if (renderer == null || page >= renderer.getPageCount()) throw new IOException("Source image unavailable");
                            progress.update("Preparing illustration · page " + region.page, completed, total);
                            try (PdfRenderer.Page sheet = renderer.openPage(page)) {
                                float width = region.rect.width(), height = region.rect.height();
                                float scale = Math.min(2.5f, Math.min(1600f / width, (float)Math.sqrt(pixels / (width * height))));
                                int w = Math.max(1, (int)Math.floor(width * scale));
                                int h = Math.max(1, (int)Math.floor(height * scale));
                                Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                                blocks.add(new Block("", bitmap, region.page));
                                bitmap.eraseColor(Color.WHITE);
                                Matrix transform = new Matrix();
                                transform.setScale(scale, scale);
                                transform.postTranslate(-region.rect.left * scale, -region.rect.top * scale);
                                sheet.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                            }
                            DavidsonPdfText.check();
                            progress.update("Prepared illustration · page " + region.page, ++completed, total);
                        }
                    }
                    if (paragraphText.length() > 0) blocks.add(new Block(readable(paragraphText.toString()), null, textPage));
                    DavidsonPdfText.check();
                    progress.update("Text ready offline", total, total);
                    return new Answer(blocks);
                }
            } catch (Exception error) {
                new Answer(blocks).discard();
                throw error;
            } catch (OutOfMemoryError error) {
                new Answer(blocks).discard();
                throw new IOException("Open fewer source sections or use Original pages", error);
            }
        }

    }

    static int physical(SQLiteDatabase db, int printed) {
        return physical(db, printed, ENDOCRINOLOGY);
    }

    private static int physical(SQLiteDatabase db, int printed, ChapterSpec spec) {
        // The chapter's original contents page precedes the first content page.
        if (printed < spec.indexPage || printed > spec.last) throw new IllegalArgumentException("Outside " + spec.title);
        ArrayList<String[]> rows = CmdtBook.rows(db, "SELECT id FROM pages WHERE chapter=? AND label=?",
                String.valueOf(spec.chapter), String.valueOf(printed));
        if (rows.size() != 1) throw new IllegalStateException("Davidson " + spec.title + " page unavailable");
        int page = Integer.parseInt(rows.get(0)[0]);
        if (page < 1 || page > DavidsonBook.PAGES) throw new IllegalStateException("Invalid original page");
        return page;
    }

    private static ArrayList<Region> regions(JSONArray source, ChapterSpec spec) throws Exception {
        if (source.length() > 1000) throw new IOException("Too many source regions");
        ArrayList<Region> regions = new ArrayList<>();
        for (int i = 0; i < source.length(); i++) regions.add(new Region(source.getJSONArray(i), spec));
        return regions;
    }

    private static Map<Integer, String> glyphMap(JSONObject source) throws Exception {
        LinkedHashMap<Integer, String> result = new LinkedHashMap<>();
        if (source == null) return result;
        if (source.length() > 1000) throw new IOException("Too many source glyphs");
        java.util.Iterator<String> keys = source.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            int code;
            try { code = Integer.parseInt(key, 16); }
            catch (NumberFormatException invalid) { throw new IOException("Invalid source glyph", invalid); }
            String value = source.getString(key);
            if (code < 0xe000 || code > 0xf8ff || value.isEmpty() || value.length() > 12)
                throw new IOException("Invalid source glyph replacement");
            for (int offset = 0; offset < value.length();) {
                int replacement = value.codePointAt(offset); offset += Character.charCount(replacement);
                if (Character.getType(replacement) == Character.PRIVATE_USE)
                    throw new IOException("Source glyph replacement is not verified Unicode");
            }
            if (result.put(code, value) != null) throw new IOException("Duplicate source glyph");
        }
        return result;
    }

    static String readable(String raw, Map<Integer, String> glyphs) throws IOException {
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < raw.length();) {
            int code = raw.codePointAt(i); i += Character.charCount(code);
            if (Character.getType(code) == Character.PRIVATE_USE) {
                String replacement = glyphs.get(code);
                if (replacement == null) throw new IOException("An unverified source symbol requires Original pages");
                result.append(replacement);
            } else result.appendCodePoint(code);
        }
        return result.toString().replaceAll("(?<=\\p{L})-\\s*\\n(?=\\p{Ll})", "")
                .replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
    }

    static String normalize(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replace("’", "").replace("'", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    private static List<String> variants(String query) {
        String literal = normalize(query);
        if (literal.length() < 2) return Collections.emptyList();
        LinkedHashSet<String> result = new LinkedHashSet<>();
        result.add(literal);
        result.add(literal.replace("hypocalcemi", "hypocalcaemi").replace("hypercalcemi", "hypercalcaemi")
                .replace("hypoglycemi", "hypoglycaemi").replace("hyperglycemi", "hyperglycaemi")
                .replace("pheochromocyt", "phaeochromocyt").replaceAll("\\bhyperthyroid(?:ism)?\\b", "thyrotoxicosis"));
        return new ArrayList<>(result);
    }

    private static boolean hasTerms(String haystack, String query) {
        for (String word : query.split(" +")) if (!haystack.contains(word)) return false;
        return true;
    }

    private static boolean containsPhrase(String text, String phrase) {
        return !phrase.isEmpty() && (" " + text + " ").contains(" " + phrase + " ");
    }

    private static String identifier(String value) throws IOException {
        if (!value.matches("[a-z0-9][a-z0-9_-]{0,95}")) throw new IOException("Invalid study identifier");
        return value;
    }

    private static String title(String value) throws IOException {
        if (value.trim().isEmpty() || value.length() > 300) throw new IOException("Invalid study heading");
        return value;
    }

    private DavidsonEndocrinology() { }
}
