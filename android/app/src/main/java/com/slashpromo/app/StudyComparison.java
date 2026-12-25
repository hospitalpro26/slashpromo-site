package com.slashpromo.app;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compares wording of the two best authorized excerpts. No generated medical conclusions. */
final class StudyComparison {
    private StudyComparison() {}

    // Keep quantities, instructions and qualifications attached to their complete source.
    private static final Pattern DIRECT = Pattern.compile(
            "(?iu)[\\p{N}<>≤≥±%/µμ]|\\b(?:no|none|not|never|neither|nor|without|except|unless|rarely|"
            + "few|little|unlikely|negative|absen\\w*|lack\\w*|fail\\w*|contraindicat\\w*|avoid\\w*|"
            + "exclud\\w*|deni\\w*|cannot|\\w+n['’]t|withhold\\w*|stop\\w*|only|but|"
            + "rather|however|if|when|although|before|after|must|should|may|might|could|"
            + "dos\\w*|prescri\\w*|administ\\w*|infusion\\w*|inject\\w*|mg|mcg|ml|kg|"
            + "units?|daily|twice|hourly|weekly|(?:milli|micro)?grams?|millili\\w*)\\b");
    private static final Pattern WORD=Pattern.compile("\\p{L}+(?:[-’']\\p{L}+)*");
    private static final Set<String> SKIP=new HashSet<>(Arrays.asList((
            "the with for and from this that these those have been their also often into during are was were "
            + "most more than such usually common commonly include includes including require requires "
            + "required need needs vary varies described describes mentioned mentions discuss discusses "
            + "reviewed assess check consider suggests suggest cause causes present presents found show shows "
            + "other first main important management diagnosis treatment therapy symptoms signs features "
            + "chapter section table example cases disease patients patient oxford davidson handbook").split(" ")));

    static String overview(String question,List<StudyEvidence.Answer> davidson,List<StudyEvidence.Answer> oxford) {
        if(!valid(davidson,"davidson-24")||!valid(oxford,"oxford-clinical"))
            return "Comparison unavailable. Check both sources.";
        if(davidson.isEmpty()&&oxford.isEmpty())return "No clear match in either book. Try a shorter question.";
        if(davidson.isEmpty()||oxford.isEmpty())
            return "Only "+(davidson.isEmpty()?"Oxford":"Davidson")+" returned a clear passage. Try another term to compare both.";
        String left=davidson.get(0).quote,right=oxford.get(0).quote;
        if(DIRECT.matcher(left).find()||DIRECT.matcher(right).find()||question==null||DIRECT.matcher(question).find())
            return "Compare the full passages below. Check the exact wording and qualifications on each cited page.";
        Set<String> skip=new HashSet<>(SKIP);
        skip.addAll(Arrays.asList(PhaseOneSearch.normalize(question).split(" ")));
        skip.addAll(StudyEvidence.terms(question));
        Map<String,String> a=phrases(left,skip),b=phrases(right,skip);
        StringBuilder out=new StringBuilder();
        for(String term:a.keySet())if(b.containsKey(term)){
            out.append("Both excerpts mention “").append(a.get(term)).append("”.\n");
            break;
        }
        distinct(out,"Davidson",a,right);
        distinct(out,"Oxford",b,left);
        if(out.length()==0)return "Read the two excerpts below in the context of their cited pages.";
        return out.append("Compare the full wording on each page.").toString();
    }

    private static boolean valid(List<StudyEvidence.Answer> hits,String expected) {
        if(hits==null)return false;
        for(StudyEvidence.Answer hit:hits)
            if(hit==null||hit.source==null||!expected.equals(hit.source.bookId)||hit.source.page<1
                    ||hit.quote==null||hit.quote.trim().isEmpty()||hit.source.text==null
                    ||!hit.source.text.contains(hit.quote))return false;
        return true;
    }

    private static void distinct(StringBuilder out,String label,Map<String,String> terms,String other){
        String all=" "+other.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}’'-]+"," ")+" ";
        for(Map.Entry<String,String> entry:terms.entrySet()){
            if(all.contains(" "+entry.getKey()+" "))continue;
            out.append(label).append(" wording · “").append(entry.getValue()).append("”\n");
            return;
        }
    }

    // Retain only complete, short spans between punctuation and function words.
    // Never join separated words into a new phrase, or shorten a long one.
    private static Map<String,String> phrases(String text,Set<String> skip) {
        Map<String,String> terms=new LinkedHashMap<>();
        Matcher words=WORD.matcher(text);
        int start=-1,end=0;
        while(words.find()){
            String word=PhaseOneSearch.normalize(words.group());
            boolean discard=word.length()<4||skip.contains(word);
            if(start>=0&&(discard||!text.substring(end,words.start()).matches("[ \\t]+"))){
                add(terms,text.substring(start,end));start=-1;
            }
            if(!discard&&start<0)start=words.start();
            end=words.end();
        }
        if(start>=0)add(terms,text.substring(start,end));
        return terms;
    }

    private static void add(Map<String,String> terms,String span){
        if(span.length()>40||span.length()<6||span.split("[ \\t]+").length>4)return;
        terms.putIfAbsent(span.toLowerCase(Locale.ROOT).replaceAll("[ \\t]+"," "),span);
    }
}
