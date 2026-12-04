package com.slashpromo.app;

import android.app.Application;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class ShortCaseTopicsTest {
    @Test public void searchMatchesSpellingPunctuationAndTermsInAnyOrder() {
        ShortCaseTopics.Topic general = new ShortCaseTopics.Topic(ShortCaseChapter.RESPIRATORY, "topic-1", "Pulmonary oedema", "23");
        ShortCaseTopics.Topic detailed = new ShortCaseTopics.Topic(ShortCaseChapter.PLEURAL, "respiratory-topic-3", "Notes on pulmonary–oedema", "57");
        List<ShortCaseTopics.Topic> list = Arrays.asList(detailed, general);
        assertSame(general, ShortCaseTopics.matches(list, "PULMONARY Edema").get(0));
        assertEquals(2, ShortCaseTopics.matches(list, "édema  pulmonary").size());
        assertSame(detailed, ShortCaseTopics.matches(list, "pleural edema").get(0));
        assertTrue(ShortCaseTopics.matches(list, "optic").isEmpty());
        assertEquals("hemolytic anemia", ShortCaseTopics.normalize("Haemolytic anaemia"));
    }

    @Test public void scopedCatalogAcceptsOnlyKnownChaptersAndSafeUniqueTopicAnchors() throws Exception {
        JSONObject body = new JSONObject("{\"chapters\":[{\"id\":\"system-thyroid\",\"topics\":["
                + "{\"anchor\":\"endocrinology-topic-2\",\"title\":\"Thyroid case\",\"pages\":\"12–13\"},"
                + "{\"anchor\":\"endocrinology-topic-2\",\"title\":\"Duplicate\"},"
                + "{\"anchor\":\"../other\",\"title\":\"Invalid\"}]},"
                + "{\"id\":\"unknown\",\"topics\":[]},{\"id\":\"abdomen\",\"topics\":["
                + "{\"anchor\":\"topic-0\",\"title\":\"Abdominal case\"}]}]}");
        assertEquals(2, ShortCaseTopics.fromCatalog(body, null).size());
        List<ShortCaseTopics.Topic> scoped = ShortCaseTopics.fromCatalog(body, ShortCaseChapter.THYROID);
        assertEquals(1, scoped.size());
        assertEquals("endocrinology-topic-2", scoped.get(0).anchor);
        assertEquals("12–13", scoped.get(0).pages);
    }

    @Test public void repeatedIntroductionHeadingsKeepTheirSourceOnlineAndOffline() throws Exception {
        ShortCaseChapter collection = ShortCaseChapter.byId("system-examination-foundations");
        assertNotNull(collection);
        JSONObject catalog = new JSONObject("{\"chapters\":[{\"id\":\"system-examination-foundations\",\"topics\":["
                + "{\"anchor\":\"neurology-topic-0\",\"title\":\"Introduction\"},"
                + "{\"anchor\":\"respiratory-topic-0\",\"title\":\"Introduction\"}]}]}");
        List<ShortCaseTopics.Topic> matches = ShortCaseTopics.matches(
                ShortCaseTopics.fromCatalog(catalog, collection), "neurology introduction");
        assertEquals(1, matches.size());
        ShortCaseTopics.Topic online = matches.get(0);
        assertEquals("neurology-topic-0", online.anchor);
        assertEquals("Introduction", online.title);
        assertEquals("Neurology · Introduction", online.displayTitle);
        String html = "<section class='topic' id='neurology-topic-0'><header><h2>Introduction</h2></header></section>";
        ShortCaseTopics.Topic downloaded = ShortCaseTopics.fromDownload(collection,
                new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8))).get(0);
        assertEquals(online.displayTitle, downloaded.displayTitle);
        assertEquals(online.searchKey, downloaded.searchKey);
    }

    @Test public void readsExistingPrivateHtmlAcrossBoundariesAndSkipsPracticeTitlesAndAnswerText() throws Exception {
        String source = "x".repeat(32760)
                + "<section class=\"topic\" id=\"topic-0\"><nav class=\"bar\"><small>pp. 1–2</small></nav>"
                + "<header class=\"intro\"><p>Book</p><h2 class=\"study-heading\">One &amp; two</h2><h2>Quiz clue</h2></header>"
                + "<details><summary>Question</summary><div><h2>Private answer</h2></div></details>"
                + "<img src=\"data:image/webp;base64," + "Z".repeat(79000) + "\"></section>"
                + "<section id='some-source-topic-2' class='topic'><nav><small>e3</small></nav>"
                + "<header><h2>Second</h2></header></section><section class='front' id='front'><header><h2>Front</h2></header></section>";
        List<ShortCaseTopics.Topic> labels = ShortCaseTopics.fromDownload(ShortCaseChapter.EYE,
                new ByteArrayInputStream(source.getBytes(StandardCharsets.UTF_8)));
        assertEquals(2, labels.size());
        assertEquals("One & two", labels.get(0).title);
        assertEquals("pp. 1–2", labels.get(0).pages);
        assertEquals("some-source-topic-2", labels.get(1).anchor);
        assertEquals("e3", labels.get(1).pages);
    }
}
