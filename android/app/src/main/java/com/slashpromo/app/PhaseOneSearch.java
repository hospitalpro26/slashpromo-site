package com.slashpromo.app;

import java.text.Normalizer;
import java.util.Locale;

/** Offline heading-first ranking. No text or query is logged or transmitted. */
final class PhaseOneSearch {
    private PhaseOneSearch() {}
    static String normalize(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value, Normalizer.Form.NFKD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim()
                .replace("haem", "hem").replace("oedema", "edema")
                .replace("ischaem", "ischem").replace("anaemia", "anemia")
                .replace("dyspnoea", "dyspnea").replace("diarrhoea", "diarrhea")
                .replace("tumour", "tumor").replace("coeliac", "celiac");
    }
    static int rank(String query, String heading, String body) {
        String q=normalize(query), h=normalize(heading);
        if(q.isEmpty()) return -1;
        if(h.equals(q))return 0;
        // Avoid matching short medical acronyms inside unrelated words.
        if(q.length()<=2){
            if(h.startsWith(q+" "))return 1;
            if(all(h,q))return 2;
            return all(normalize(body),q)?4:-1;
        }
        if(h.startsWith(q))return 1;
        if(h.contains(q))return 2;
        if(all(h,q))return 3;
        return all(h+" "+normalize(body),q)?4:-1;
    }
    private static boolean all(String text,String query){
        for(String word:query.split(" ")){
            if(word.length()<=2?!(" "+text+" ").contains(" "+word+" "):!text.contains(word))return false;
        }
        return true;
    }
}
