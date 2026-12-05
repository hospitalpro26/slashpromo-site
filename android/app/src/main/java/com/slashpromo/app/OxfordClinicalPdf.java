package com.slashpromo.app;

import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.pdmodel.PDPage;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import java.io.File;
import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Edition validation and bounded local page search. No network or textbook cache. */
final class OxfordClinicalPdf {
    static String page(PDDocument pdf,int printed)throws IOException{
        PDFTextStripper stripper=new PDFTextStripper();
        int physical=OxfordClinicalIndex.physicalIndex(printed)+1;
        stripper.setStartPage(physical);stripper.setEndPage(physical);stripper.setSortByPosition(true);
        return stripper.getText(pdf).trim();
    }
    static void verify(File source)throws IOException{
        try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
            if(pdf.getNumberOfPages()!=OxfordClinicalIndex.PDF_PAGES)throw new IOException("Select the matching 888-page Oxford Clinical Medicine 11th edition.");
            String title=OxfordClinicalIndex.normal(page(pdf,-8)).replaceAll("\\s+","");
            String edition=OxfordClinicalIndex.normal(page(pdf,-7));
            if(!title.contains("oxfordhandbookofclinicalmedicine")||!title.contains("eleventhedition")||!edition.contains("2024"))
                throw new IOException("This is not the matching 2024 eleventh edition.");
            for(int c=0;c<20;c++){
                OxfordClinicalIndex.Chapter ch=OxfordClinicalIndex.CHAPTERS[c];
                String actual=OxfordClinicalIndex.normal(page(pdf,ch.start)).replaceAll("[^a-z0-9]","");
                String name=OxfordClinicalIndex.normal(ch.title).replaceAll("[^a-z0-9]","");
                if(!actual.contains(name))throw new IOException("The PDF chapter layout differs at printed p. "+ch.start+".");
            }
            if(!OxfordClinicalIndex.normal(page(pdf,878)).contains("cardiac arrest"))throw new IOException("The final appendix does not match this edition.");
        }
    }
    static String readPage(File source,int printed)throws IOException{
        try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){return page(pdf,printed);}
    }
    static final class SearchResult{
        final List<Integer> pages=new ArrayList<>();int total;
    }
    static SearchResult search(File source,int first,int last,String term,BooleanSupplier cancelled)throws IOException{
        SearchResult result=new SearchResult();
        if(first>last||term.isEmpty())return result;
        try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
            final StringWriter buffer=new StringWriter();
            PDFTextStripper strip=new PDFTextStripper(){
                @Override protected void endPage(PDPage page)throws IOException{
                    super.endPage(page);
                    if(cancelled.getAsBoolean())throw new IOException("Search cancelled");
                    if(OxfordClinicalIndex.normal(buffer.toString()).contains(term)){
                        result.total++;
                        if(result.pages.size()<150)result.pages.add(getCurrentPageNo()-OxfordClinicalIndex.PRINT_OFFSET);
                    }
                    buffer.getBuffer().setLength(0);
                }
            };
            strip.setStartPage(OxfordClinicalIndex.physicalIndex(first)+1);
            strip.setEndPage(OxfordClinicalIndex.physicalIndex(last)+1);
            strip.setSortByPosition(true);strip.writeText(pdf,buffer);
        }
        return result;
    }
    private OxfordClinicalPdf(){}
}
