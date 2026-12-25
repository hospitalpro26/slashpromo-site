package com.slashpromo.app;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream;
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font;
import java.io.ByteArrayOutputStream;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=android.app.Application.class)
public class OxfordEvidenceTest {
    @Test public void realPdfFallbackFindsTheRightPageAndRetainsTheExactText()throws Exception{
        PDFBoxResourceLoader.init(RuntimeEnvironment.getApplication());
        String excerpt="The zelorium exercise includes a fictional example.";
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(PDDocument pdf=new PDDocument()){
            for(String line:new String[]{"An entirely separate passage comes first.",excerpt}){
                PDPage page=new PDPage();
                pdf.addPage(page);
                try(PDPageContentStream content=new PDPageContentStream(pdf,page)){
                    content.beginText();
                    content.setFont(PDType1Font.HELVETICA,12);
                    content.newLineAtOffset(50,700);
                    content.showText(line);
                    content.endText();
                }
            }
            pdf.save(bytes);
        }
        try(PDDocument pdf=PDDocument.load(bytes.toByteArray())){
            List<StudyEvidence.Answer> hits=OxfordEvidence.search(pdf,"zelorium",()->true,p->{});
            assertEquals(1,hits.size());
            assertEquals(2,hits.get(0).source.page);
            assertEquals(excerpt,hits.get(0).quote);
            assertTrue(OxfordEvidence.search(pdf,"unrelatednomatch",()->true,p->{}).isEmpty());
        }
    }

    @Test public void everyCitationRoundTripsThroughTheReader(){
        for(int page=1;page<=888;page++)
            assertEquals(page,OxfordClinicalIndex.physicalIndex(OxfordEvidence.printedPage(page))+1);
        assertEquals("Oxford · PDF 1",OxfordEvidence.pageLabel(1));
        assertEquals("Oxford · p. 300 · PDF 310",OxfordEvidence.pageLabel(310));
        assertEquals("Oxford · p. 878 · PDF 888",OxfordEvidence.pageLabel(888));
        assertThrows(IllegalArgumentException.class,()->OxfordEvidence.printedPage(0));
        assertThrows(IllegalArgumentException.class,()->OxfordEvidence.printedPage(889));
    }

    @Test public void indexExpandsAbbreviationsButNeverSuppliesEvidence(){
        BitSet wanted=OxfordEvidence.indexedPages("How is CKD treated?");
        assertTrue(wanted.get(310));
        assertEquals(wanted,OxfordEvidence.indexedPages("Management of chronic kidney disease"));
        assertFalse(wanted.get(888));
        assertTrue(OxfordEvidence.indexedPages("AnUnindexedTopic").isEmpty());
        assertNull(OxfordEvidence.matchPage("Management of CKD",310,
            "Management of another topic appears here. An unrelated paragraph."));
    }

    @Test public void preservesExactHeadingsAndDecimalNumbersOnTheSamePage(){
        String passage="Chronic kidney disease\nManagement\nThis example mentions the fictional value 0.5.";
        StudyEvidence.Page hit=OxfordEvidence.matchPage("How is CKD treated?",310,
            passage+" A separate topic is discussed elsewhere.");
        assertNotNull(hit);
        assertEquals(passage,hit.text);
        assertEquals("oxford-clinical",hit.bookId);
        assertEquals(310,hit.page);
        assertNull(OxfordEvidence.matchPage("How is CKD treated?",311,"Chronic kidney disease\nManagement"));
        assertNull(OxfordEvidence.matchPage("How is CKD treated?",312,"This example continues the preceding topic."));
        assertNull(OxfordEvidence.matchPage("How is CKD treated?",889,passage));
    }

    @Test public void missingIntentAndDifferentSubjectDoNotLeakIntoAnswer(){
        String text="An illustrative example mentions hypertension. Management of CKD is discussed here.";
        assertNull(OxfordEvidence.matchPage("Treatment of hypertension?",123,text));
        assertNull(OxfordEvidence.matchPage("Symptoms of CKD?",123,text));
        assertNull(OxfordEvidence.matchPage("What is the treatment?",123,text));
        assertEquals("Management of CKD is discussed here.",
                OxfordEvidence.matchPage("How is chronic kidney disease treated?",123,text).text);
    }

    @Test public void missingAccessOrCancellationStopsBeforeAnyRead(){
        assertFalse(OxfordEvidence.available(null,""));
        assertNull(OxfordEvidence.open(null,"",310));
        assertNull(OxfordEvidence.open(null,"session",0));
        assertNull(OxfordEvidence.open(null,"session",889));
        assertThrows(SecurityException.class,()->OxfordEvidence.document(null,"../other"));
        assertThrows(SecurityException.class,()->OxfordEvidence.answer(null,"","CKD",()->true,p->fail()));
        assertThrows(CancellationException.class,()->OxfordEvidence.answer(null,"token","CKD",()->false,p->fail()));
        assertThrows(CancellationException.class,()->OxfordEvidence.search(null,"CKD",()->false,p->fail()));
    }
}
