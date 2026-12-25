package com.slashpromo.app;

import android.content.Context;
import android.content.Intent;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Search only the approved member's original Oxford PDF, never study cards or other books. */
final class OxfordEvidence {
    static final String CITATION="oxfordCitationPage", OWNER="oxfordCitationOwner";
    private static final BookEdition BOOK=BookEdition.OXFORD;
    private static final int LAST=OxfordClinicalIndex.PDF_PAGES;
    private static final Pattern SENTENCE=Pattern.compile("(?<=[.!?])\\s+(?=\\p{Lu}|[•–])|(?:\\r?\\n[ \\t]*){2,}");
    private OxfordEvidence(){}

    static int printedPage(int pdfPage){
        if(pdfPage<1||pdfPage>LAST)throw new IllegalArgumentException("Invalid Oxford page");
        return pdfPage-OxfordClinicalIndex.PRINT_OFFSET;
    }
    static String pageLabel(int pdfPage){
        int printed=printedPage(pdfPage);
        return "Oxford · "+(printed>0?"p. "+printed+" · ":"")+"PDF "+pdfPage;
    }

    private static String account(Context context,String session)throws Exception{
        if(session==null||session.isEmpty())throw new SecurityException();
        AccountClient client=new AccountClient(context);
        JSONObject ticket=new OxfordClinicalOffline(context,client,BookEdition.EXAM).approval(session);
        String id=ticket.getString("account");
        if(!id.matches("[a-f0-9]{32}")||!session.equals(client.session())
                ||!new ExamPolicy(ticket.getJSONObject("policy")).allowsDiscovery(BOOK.slug))
            throw new SecurityException();
        return id;
    }
    static File document(Context context,String account){
        if(account==null||!account.matches("[a-f0-9]{32}"))throw new SecurityException();
        return new File(new File(context.getNoBackupFilesDir(),BOOK.folder),account+"-eleventh-edition.pdf");
    }
    private static boolean present(File file){
        return file.isFile()&&file.length()>=1000000L&&file.length()<=192L*1024*1024;
    }
    static boolean available(Context context,String session){
        try{return present(document(context,account(context,session)));}
        catch(Exception unavailable){return false;}
    }
    static Intent open(Context context,String session,int page){
        if(page<1||page>LAST)return null;
        try{
            String id=account(context,session);
            if(present(document(context,id)))
                return new Intent(context,OxfordClinicalActivity.class).putExtra(CITATION,page).putExtra(OWNER,id);
        }catch(Exception unavailable){/* A citation never grants access. */}
        return null;
    }
    private static void check(BooleanSupplier live){
        if(Thread.currentThread().isInterrupted()||!live.getAsBoolean())throw new CancellationException();
    }

    static List<StudyEvidence.Answer> answer(Context context,String session,String question,
            BooleanSupplier live,IntConsumer progress)throws Exception{
        check(live);
        String id=account(context,session);
        File file=document(context,id);
        if(!present(file))throw new IOException("Save the original Oxford PDF first.");
        long modified=file.lastModified(),bytes=file.length();
        PDFBoxResourceLoader.init(context.getApplicationContext());
        List<StudyEvidence.Answer> hits;
        check(live);
        try(PDDocument pdf=PDDocument.load(file,MemoryUsageSetting.setupMainMemoryOnly(32L*1024*1024))){
            if(pdf.getNumberOfPages()!=LAST)throw new IOException("Invalid Oxford edition");
            hits=search(pdf,question,live,progress);
        }
        check(live);
        if(!id.equals(account(context,session))||bytes!=file.length()||modified!=file.lastModified())
            throw new SecurityException();
        progress.accept(100);
        return hits;
    }

    // The navigation index chooses which pages to read first. Its titles are
    // never used as evidence, since multiple subjects may share one page.
    static BitSet indexedPages(String question){
        BitSet pages=new BitSet(LAST+1);
        String focus=StudyEvidence.subject(question);
        if(focus.isEmpty())return pages;
        List<String> terms=Arrays.asList(focus.split(" "));
        for(OxfordClinicalIndex.Chapter chapter:OxfordClinicalIndex.CHAPTERS){
            for(int i=0;i<chapter.topics.size();i++){
                OxfordClinicalIndex.Topic topic=chapter.topics.get(i);
                if(!Arrays.asList(StudyEvidence.subject(topic.title).split(" ")).containsAll(terms))continue;
                int first=OxfordClinicalIndex.physicalIndex(topic.page)+1;
                int end=OxfordClinicalIndex.physicalIndex(chapter.topicEnd(i))+1;
                pages.set(first,end+1);
            }
        }
        return pages;
    }

    static List<StudyEvidence.Answer> search(PDDocument pdf,String question,
            BooleanSupplier live,IntConsumer progress)throws IOException{
        check(live);
        if(StudyEvidence.subject(question).isEmpty())return Collections.emptyList();
        BitSet preferred=indexedPages(question);
        List<StudyEvidence.Page> candidates=new ArrayList<>();
        if(!preferred.isEmpty()){
            scan(pdf,question,preferred,candidates,live,progress,0,25);
            check(live);
            if(!candidates.isEmpty())return StudyEvidence.answer(question,candidates);
        }
        // No directly supported answer on a topic page. Read the remaining
        // pages once, without materialising a second copy of the book.
        BitSet remaining=new BitSet(LAST+1);
        remaining.set(1,LAST+1);
        remaining.andNot(preferred);
        scan(pdf,question,remaining,candidates,live,progress,preferred.isEmpty()?0:25,99);
        check(live);
        return StudyEvidence.answer(question,candidates);
    }

    private static void scan(PDDocument pdf,String question,BitSet selected,
            List<StudyEvidence.Page> candidates,BooleanSupplier live,IntConsumer progress,
            int low,int high)throws IOException{
        check(live);
        final int count=selected.cardinality();
        if(count==0)return;
        final StringWriter buffer=new StringWriter();
        PDFTextStripper strip=new PDFTextStripper(){
            int done=0,percent=-1;
            @Override public void processPage(PDPage page)throws IOException{
                int number=getCurrentPageNo();
                if(!selected.get(number))return;
                if(Thread.currentThread().isInterrupted())throw new CancellationException();
                int next=low+(high-low)*done++/count;
                if(percent!=next){check(live);progress.accept(next);percent=next;}
                buffer.getBuffer().setLength(0);
                super.processPage(page);
                if(buffer.getBuffer().length()>0&&buffer.getBuffer().length()<=48000){
                    StudyEvidence.Page best=matchPage(question,number,buffer.toString());
                    if(best!=null)candidates.add(best);
                }
            }
        };
        strip.setStartPage(selected.nextSetBit(1));strip.setEndPage(selected.length()-1);
        strip.setSortByPosition(true);
        strip.writeText(pdf,buffer);
        check(live);
    }

    // Do not split a wrapped sentence at line breaks or decimals. Require a
    // contiguous original passage containing the subject and any requested intent.
    static StudyEvidence.Page matchPage(String query,int number,String text){
        if(number<1||number>LAST||text==null||text.length()<12)return null;
        List<StudyEvidence.Page> fragments=new ArrayList<>();
        Matcher boundaries=SENTENCE.matcher(text);
        int start=0;
        while(start<text.length()){
            boolean more=boundaries.find(start);
            String passage=text.substring(start,more?boundaries.start():text.length()).trim();
            start=more?boundaries.end():text.length();
            if(passage.length()<12||passage.length()>650||!passage.endsWith(".")&&!passage.endsWith("!"))continue;
            fragments.add(new StudyEvidence.Page(BOOK.slug,BOOK.title,number,"",passage,"",false));
        }
        List<StudyEvidence.Answer> hits=StudyEvidence.answer(query,fragments);
        return hits.isEmpty()?null:hits.get(0).source;
    }
}
