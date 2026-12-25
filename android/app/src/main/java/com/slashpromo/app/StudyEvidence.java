package com.slashpromo.app;

import java.util.*;
import java.util.regex.Pattern;

/**
 * On-device passage retrieval. The caller supplies the authorized page snapshot
 * and rechecks each source at display/open. No persistent index, answer cache,
 * network or generated medical claims. All returned passages are source slices.
 */
final class StudyEvidence {
    private StudyEvidence() {}

    static final class Page {
        final String bookId, bookTitle, title, text;
        final int page;
        final String section;
        final boolean first;
        Page(String bookId, String bookTitle, int page, String title, String text) {
            this(bookId,bookTitle,page,title,text,null,false);
        }
        Page(String bookId, String bookTitle, int page, String title, String text, String section, boolean first) {
            this.section=section;this.first=first;
            this.bookId=bookId; this.bookTitle=bookTitle; this.page=page;
            this.title=title==null?"":title; this.text=text;
        }
    }
    static final class Answer {
        final Page source;
        final String quote;
        private final double score;
        private Answer(Page page, String quote, double score) {
            this.source=page; this.quote=quote; this.score=score;
        }
    }

    private static Set<String> words(String s) {
        return new HashSet<>(Arrays.asList(s.split(" ")));
    }
    private static final Set<String> STOP=words(
            "a an the as at by do does did can could would should will may might or and with without on in " +
            "are is were was be during has have had it their that this those these of for to from into " +
            "how which when why what who where my me i you your tell give please explain list describe " +
            "show outline summarize summarise discuss about most common main typical commonly key important " +
            "clinical presentation medical exam exams patient patients signs of called define definition " +
            "associated regarding according approach book page viva high yield briefly");
    // Each group has a stable matching token, independent of display spelling.
    private static final String[][] INTENTS={
        {"treatment","management","therapy","treat","treated","treating","manage","managed","managing","therapies","treatments"},
        {"diagnosis","diagnose","diagnosed","diagnosing","diagnostic","criteria"},
        {"investigations","investigation","investigate","tests","testing","test","workup"},
        {"symptoms","symptom","features","feature","manifestations","signs","presentation","presents","presenting","present"},
        {"causes","cause","etiology","aetiology","etiologies","caused"},
        {"complications","complication","sequelae"},
        {"dose","doses","dosage","dosing"},
        {"prevention","prevent","preventing","prophylaxis"},
        {"risk","risks"},
        {"mechanism","mechanisms","pathogenesis","pathophysiology"},
        {"contraindication","contraindications","contraindicated"},
        {"adverse","side"}
    };
    private static final Map<String,String> INTENT=new HashMap<>();
    private static final Map<String,String> ABBR=new LinkedHashMap<>();
    static {
        for(String[] group:INTENTS) for(String word:group) INTENT.put(word,group[0]);
        ABBR.put("tb","tuberculosis");
        ABBR.put("copd","chronic obstructive pulmonary disease");
        ABBR.put("ckd","chronic kidney disease");
        ABBR.put("aki","acute kidney injury");
        ABBR.put("dka","diabetic ketoacidosis");
        ABBR.put("htn","hypertension");
        ABBR.put("ecg","electrocardiogram");
        ABBR.put("dvt","deep vein thrombosis");
        ABBR.put("sle","systemic lupus erythematosus");
        ABBR.put("ards","acute respiratory distress syndrome");
        ABBR.put("chf","congestive heart failure");
        ABBR.put("tia","transient ischemic attack");
        ABBR.put("acs","acute coronary syndrome");
        ABBR.put("af","atrial fibrillation");
        ABBR.put("hiv","human immunodeficiency virus");
    }
    private static String normalized(String s) {
        return PhaseOneSearch.normalize(s).replace("aemia","emia");
    }
    private static String canonical(String normalized) {
        String s=" "+normalized+" ";
        for(Map.Entry<String,String> entry:ABBR.entrySet())
            if(s.contains(entry.getValue()))s=s.replace(" "+entry.getValue()+" "," "+entry.getKey()+" ");
        return s.trim();
    }
    private static final Pattern DEFINITION=Pattern.compile("(?i)^(?:definition\\b|.{1,80}\\bis defined as\\b)");
    private static final Pattern TOKEN=Pattern.compile("[\\p{L}\\p{N}]+");
    private static final Pattern SENTENCE=Pattern.compile("(?<=[.!?。])\\s+|[\\r\\n]+");
    private static final Set<String> NEGATIVE=words("not never no neither without except cannot negative");
    private static final class Query {
        final Set<String> focus=new LinkedHashSet<>(), intent=new LinkedHashSet<>();
        boolean negative;
        Query(String value) {
            if(value==null||value.length()>1000)return;
            for(String w:canonical(normalized(value)).split(" ")) {
                if(NEGATIVE.contains(w)){negative=true;continue;}
                if(INTENT.containsKey(w)){intent.add(INTENT.get(w));continue;}
                if(w.isEmpty()||STOP.contains(w)||w.equals("factor")||w.equals("factors")||w.equals("effects"))continue;
                if(w.length()==1&&!Character.isDigit(w.charAt(0))&&!"abc".contains(w))continue;
                focus.add(w);
            }
            // An intent, isolated number or letter alone cannot identify a subject.
            boolean topic=false;
            for(String w:focus) if(w.length()>=2&&w.matches(".*\\p{L}.*")) topic=true;
            if(!topic||focus.size()>12)focus.clear();
        }
    }

    static String subject(String question) {
        StringBuilder topic=new StringBuilder();
        for(String word:new Query(question).focus){if(topic.length()>0)topic.append(" ");topic.append(word);}
        return topic.toString();
    }

    /** Tokens only, never a raw FTS expression. Quote each token in the caller. */
    static List<String> terms(String question) {
        Query query=new Query(question);
        if(query.focus.isEmpty())return Collections.emptyList();
        Set<String> out=new LinkedHashSet<>(query.focus);
        for(String word:query.focus) {
            if(ABBR.containsKey(word))Collections.addAll(out,ABBR.get(word).split(" "));
            if(word.contains("emia"))out.add(word.replace("emia","aemia"));
            if(word.startsWith("hem"))out.add(word.replaceFirst("hem","haem"));
            if(word.contains("edema"))out.add(word.replace("edema","oedema"));
            if(word.contains("ischemi"))out.add(word.replace("ischemi","ischaemi"));
        }
        out.addAll(query.intent);
        List<String> safe=new ArrayList<>();
        for(String word:out)if(TOKEN.matcher(word).matches()&&safe.size()<12)safe.add(word);
        return safe;
    }

    private static final class Match {
        final int[] count;
        int length;
        boolean negative;
        final Set<String> intent=new HashSet<>();
        Match(String text,List<String> focus){
            count=new int[focus.size()];
            for(String word:canonical(normalized(text)).split(" ")){
                if(word.isEmpty())continue;
                length++;
                if(NEGATIVE.contains(word))negative=true;
                String purpose=INTENT.get(word);
                if(purpose!=null)intent.add(purpose);
                int n=focus.indexOf(word);
                if(n>=0)count[n]++;
            }
        }
    }

    static List<Answer> answer(String question,List<Page> pages) {
        Query q=new Query(question);
        if(pages==null||q.focus.isEmpty())return Collections.emptyList();
        List<String> focus=new ArrayList<>(q.focus);
        int[] documents=new int[focus.size()];
        int total=0;
        List<Match> headings=new ArrayList<>();
        List<Page> valid=new ArrayList<>();
        for(Page page:pages) {
            if(Thread.currentThread().isInterrupted())return Collections.emptyList();
            if(page==null||page.page<1||page.bookId==null||page.bookId.trim().isEmpty()||
                    page.bookTitle==null||page.bookTitle.trim().isEmpty()||page.text==null||page.text.trim().isEmpty())continue;
            Match title=new Match(page.section==null?page.title:page.title+" "+page.section,focus), body=new Match(page.text,focus);
            total++;
            boolean complete=true;
            for(int i=0;i<focus.size();i++) {
                if(title.count[i]+body.count[i]>0)documents[i]++;
                else complete=false;
            }
            if(complete){valid.add(page);headings.add(title);}
        }
        double[] idf=new double[documents.length];
        for(int i=0;i<idf.length;i++)idf[i]=Math.log(1+(total-documents[i]+.5)/(documents[i]+.5));
        List<Answer> candidates=new ArrayList<>();
        for(int p=0;p<valid.size();p++){
            if(Thread.currentThread().isInterrupted())return Collections.emptyList();
            Page page=valid.get(p);
            Match heading=headings.get(p);
            Match section=page.section==null?null:new Match(page.section,focus);
            String text=page.text;
            java.util.regex.Matcher breaks=SENTENCE.matcher(text);
            int start=0;
            Answer best=null;
            while(start<text.length()){
                int end=section==null&&breaks.find(start)?breaks.start():text.length();
                int next=end==text.length()?end:breaks.end();
                // Preserve a heading, list lead-in or short fragment with its first supporting sentence.
                String fragment=text.substring(start,end).trim();
                if(next<text.length()&&(fragment.endsWith(":")||fragment.length()<36&&!fragment.matches(".*[.!?]$"))){
                    end=breaks.find(next)?breaks.start():text.length();
                    next=end==text.length()?end:breaks.end();
                }
                String quote=text.substring(start,end).trim();
                start=next;
                // Do not cut a long sentence at a character boundary or quote an unanswered question.
                if(quote.length()<12||quote.length()>650||quote.endsWith("?")||quote.endsWith(":"))continue;
                Match passage=new Match(quote,focus);
                if(q.negative&&!passage.negative)continue;
                boolean relevant=true;
                for(String wanted:q.intent)
                    if(!heading.intent.contains(wanted)&&!passage.intent.contains(wanted))relevant=false;
                if(!relevant)continue;
                // For structured books, a chapter may mention multiple diseases.
                // A topic inferred only from the chapter requires a local heading
                // that explicitly names the requested information.
                boolean explicit=section!=null&&!q.intent.isEmpty()&&section.intent.containsAll(q.intent);
                if(section!=null){
                    for(String wanted:q.intent)
                        if(!section.intent.contains(wanted)&&!passage.intent.contains(wanted))relevant=false;
                    for(int i=0;i<focus.size();i++)
                        if(section.count[i]+passage.count[i]==0&&!explicit)relevant=false;
                    if(!relevant)continue;
                }
                double score=0;
                int present=0;
                for(int i=0;i<idf.length;i++){
                    int tf=passage.count[i];
                    if(tf==0&&heading.count[i]==0){relevant=false;break;}
                    if(tf>0)present++;
                    // BM25 with fixed passage length prior, plus a bounded title boost.
                    score+=idf[i]*(2.2*tf/(tf+1.2*(.25+.75*passage.length/36.0))+
                            (heading.count[i]>0?1.3:0));
                }
                if(!relevant)continue;
                if(present==0) {
                    // A subject in a page heading alone is not evidence. Require a
                    // definition, or the intent in the local passage or heading.
                    if(q.intent.isEmpty()&&!DEFINITION.matcher(quote).find()&&(section==null||!page.first))continue;
                    if(!q.intent.isEmpty()&&Collections.disjoint(passage.intent,q.intent)
                            &&!heading.intent.containsAll(q.intent))continue;
                }
                if(!q.intent.isEmpty()&&passage.intent.containsAll(q.intent))score+=1.5;
                score+=present/(double)focus.size();
                if(explicit&&page.first)score=score*1.8+3;
                if(best==null||score>best.score)best=new Answer(page,quote,score);
            }
            if(best!=null)candidates.add(best);
        }
        candidates.sort((a,b)->Double.compare(b.score,a.score));
        List<Answer> answers=new ArrayList<>();
        Set<String> seen=new HashSet<>(),locations=new HashSet<>();
        for(Answer candidate:candidates){
            if(candidate.score<candidates.get(0).score*.40)break;
            String id=candidate.source.bookId+"#"+candidate.source.page;
            if(locations.contains(id)||!seen.add(normalized(candidate.quote)))continue;
            locations.add(id);answers.add(candidate);
            if(answers.size()==4)break;
        }
        return answers;
    }
}
