package com.slashpromo.app;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.text.Normalizer;
import java.util.*;
import org.json.JSONObject;
import static com.slashpromo.app.MedicalDictionary.Pack;

/** An index confined to the dictionary's single I/O thread. Packs are independent. */
final class EnglishLexicon {
    private final List<Pack> packs;
    private final Map<Pack,SQLiteDatabase> open = new LinkedHashMap<>(8,0.75f,true);
    EnglishLexicon(List<Pack> packs) { this.packs=packs; }

    static String key(String raw) {
        return Normalizer.normalize(raw.toLowerCase(Locale.ROOT),Normalizer.Form.NFKD)
            .replaceAll("\\p{M}+","").replace('’','\'').replace('‐','-').replace('‑','-')
            .replaceAll("[^a-z0-9' -]+"," ").trim().replaceAll(" +"," ");
    }
    private SQLiteDatabase db(Pack p) {
        SQLiteDatabase db=open.get(p);
        if(db==null){
            db=p.open(p.target);
            open.put(p,db);
        }
        return db;
    }
    void close(){
        for(SQLiteDatabase db:open.values())db.close();
        open.clear();
    }
    static boolean contains(Pack p,String key) {
        return p.first.compareTo(key)<=0 && p.last.compareTo(key)>=0;
    }
    static final class Entry {
        final String title;
        final JSONObject body;
        final List<String> bases;
        Entry(String title,String json,List<String> bases) throws Exception {
            this.title=title;
            this.body=new JSONObject(json);
            this.bases=bases;
        }
    }
    private List<String> forms(String k) {
        LinkedHashSet<String> words=new LinkedHashSet<>();
        if(k.endsWith("'s") && k.length()>2)words.add(k.substring(0,k.length()-2));
        for(Pack p:packs)if(p.installed()){
            try(Cursor c=db(p).rawQuery("SELECT base FROM forms WHERE spelling=? ORDER BY base LIMIT 4",new String[]{k})){
                while(c.moveToNext())words.add(c.getString(0));
            }
        }
        List<String> result=new ArrayList<>(words);
        // Common irregular verbs also have unrelated archaic base forms.
        String primary=null;
        switch(k){
            case "went": case "gone":primary="go";break;
            case "ran":case "running":primary="run";break;
            case "are":case "is":case "was":case "were":case "been":primary="be";break;
            case "has":case "had":primary="have";break;
            case "children":primary="child";break;
        }
        if(primary!=null && result.remove(primary))result.add(0,primary);
        return result;
    }
    Entry find(String raw) throws Exception {
        String k=key(raw);
        if(k.isEmpty())return null;
        List<String> bases=forms(k);
        switch(k){
            case "etc":bases.add(0,"et cetera");break;
            case "e g":bases.add(0,"for example");break;
            case "i e":bases.add(0,"that is");break;
        }
        List<String> candidates=new ArrayList<>();
        candidates.add(k);candidates.addAll(bases);
        if(k.contains("-"))candidates.add(k.replace('-',' '));
        // A plural may point to another spelling, e.g. nanometers to nanometres.
        if(k.endsWith("meters"))candidates.add(k.substring(0,k.length()-6)+"metre");
        if(k.endsWith("liters"))candidates.add(k.substring(0,k.length()-6)+"litre");

        for(String candidate:candidates)for(Pack p:packs)if(contains(p,candidate)&&p.installed()){
            try(Cursor c=db(p).rawQuery("SELECT title,body FROM entries WHERE id=(SELECT id FROM lookup WHERE term=?)",new String[]{candidate})) {
                if(c.moveToFirst()){
                    bases.remove(candidate);
                    return new Entry(c.getString(0),c.getString(1),bases);
                }
            }
        }
        return null;
    }

    List<String> suggest(String raw) {
        String k=key(raw);
        if(k.isEmpty())return Collections.emptyList();
        TreeMap<String,String> choices=new TreeMap<>();
        String upper=k+"\uffff";
        for(Pack p:packs)if(p.first.compareTo(upper)<0 && p.last.compareTo(k)>=0 && p.installed()){
            try(Cursor c=db(p).rawQuery("SELECT term,title FROM lookup l JOIN entries e ON l.id=e.id "+
                    "WHERE term>=? AND term<? ORDER BY term LIMIT 24",new String[]{k,upper})){
                while(c.moveToNext())choices.put(c.getString(0),c.getString(1));
            }
        }
        LinkedHashSet<String> result=new LinkedHashSet<>();
        if(choices.containsKey(k))result.add(choices.get(k));
        result.addAll(forms(k));
        for(String choice:choices.values()){
            if(result.size()>=24)break;
            result.add(choice);
        }
        return new ArrayList<>(result);
    }

    static String part(String p){
        switch(p){
            case "adj":return "Adjective";
            case "adv":return "Adverb";
            case "prep":return "Preposition";
            case "intj":return "Interjection";
            case "conj":return "Conjunction";
            case "pron":return "Pronoun";
            case "prep_phrase":return "Prepositional phrase";
            case "num":return "Numeral";
            case "det":return "Determiner";
            case "postp":return "Postposition";
            default:return p.isEmpty()?"Meaning":p.substring(0,1).toUpperCase(Locale.ROOT)+p.substring(1);
        }
    }
}
