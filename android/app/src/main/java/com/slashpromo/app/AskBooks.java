package com.slashpromo.app;

import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Source selection is explicit. Comparison never falls back to a different grant. */
enum AskBooks {
    DAVIDSON("Ask Davidson", "Davidson’s Medicine", "davidson-24"),
    OXFORD("Ask Oxford", "Oxford Handbook of Clinical Medicine", "oxford-clinical"),
    BOTH("Ask Both", "Davidson & Oxford", null);

    final String title, book, scope;
    AskBooks(String title,String book,String scope) {
        this.title=title; this.book=book; this.scope=scope;
    }
    String menuLabel(){
        return this==BOTH?"Ask Both · Compare Davidson & Oxford":title+" · Offline study";
    }
    String caption(){
        return this==BOTH?"Compare the wording of each source and open the original pages."
                :"Find cited passages, ask follow-ups or test your recall.";
    }
    boolean includes(AskBooks source){
        return source!=null&&source!=BOTH&&(this==BOTH||this==source);
    }
    boolean permitted(ExamPolicy policy){
        if(policy==null)return false;
        return this==BOTH?DAVIDSON.permitted(policy)&&OXFORD.permitted(policy):policy.allowsDiscovery(scope);
    }
    boolean accepts(List<StudyEvidence.Answer> answers){
        if(this==BOTH||answers==null)return false;
        for(StudyEvidence.Answer hit:answers){
            if(hit==null||hit.source==null||!scope.equals(hit.source.bookId)
                    ||hit.source.page<1||hit.source.page>(this==OXFORD?OxfordClinicalIndex.PDF_PAGES:DavidsonBook.PAGES)
                    ||hit.quote==null||hit.quote.trim().isEmpty())return false;
        }
        return true;
    }

    // Filter source names and comparison instructions, keeping medical qualifiers and numbers.
    String question(String raw,String priorSubject){
        if(raw==null||raw.length()>320)return "";
        String q=raw.trim().replaceAll("(?i)\\b(?:according to|as per|in|from|using)\\s+(?:the\\s+)?(?=davidson\\b|oxford\\b|both books\\b)","")
                .replaceAll("(?i)\\b(?:oxford(?: handbook(?: of clinical medicine)?)?|davidson(?:['’]s)?(?: medicine)?|both books)\\b"," ");
        if(this==BOTH)q=q.replaceAll("(?i)\\b(?:compare|contrast|comparison|between|versus|vs|differences?)\\b"," ");
        q=q.replaceAll("\\s+"," ").trim();
        if(priorSubject!=null&&!priorSubject.isEmpty()&&q.matches("(?i)(?:(?:what (?:about|are|is)|how (?:is|do you)|and|its|the|it|are|is|can|be|do|you)\\s+)*(?:causes?|symptoms?|features|signs|investigations|tests|diagnosis|diagnosed|treatment|treat|treated|management|managed|complications)(?: of (?:it|this)| it)?\\s*[?.!]?")){
            q=q.replaceAll("(?i)\\b(?:it|its|this)\\b|[?.!]"," ").trim()+" "+priorSubject;
        }
        return q.replaceAll("\\s+"," ").trim();
    }
    interface Reader {
        List<StudyEvidence.Answer> read(AskBooks source) throws Exception;
    }
    static final class Results {
        final List<StudyEvidence.Answer> davidson,oxford;
        Results(List<StudyEvidence.Answer> d,List<StudyEvidence.Answer> o){davidson=d;oxford=o;}
        boolean empty(){return davidson.isEmpty()&&oxford.isEmpty();}
    }
    // A failed read or authorization change invalidates the full transaction.
    // A successful read with no match is a legitimate empty result for that book.
    Results collect(BooleanSupplier live,Reader reader)throws Exception{
        List<StudyEvidence.Answer> d=Collections.emptyList(),o=Collections.emptyList();
        check(live);
        if(includes(DAVIDSON)){
            d=reader.read(DAVIDSON);
            check(live);
            if(!DAVIDSON.accepts(d))throw new SecurityException();
        }
        if(includes(OXFORD)){
            o=reader.read(OXFORD);
            check(live);
            if(!OXFORD.accepts(o))throw new SecurityException();
        }
        return new Results(d,o);
    }
    private static void check(BooleanSupplier live){
        if(Thread.currentThread().isInterrupted()||!live.getAsBoolean())throw new SecurityException();
    }
}
