package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;

final class CmdtMcqBank implements McqReviewState.Bank {
    static final int SET_SIZE=25;
    static final String PATH="/v1/cmdt-2026/mcqs/cardiovascular/v1";
    enum Subject {
        CARDIO("cardiovascular","Cardiovascular medicine","Cardiovascular","cardio",3,313,482),
        LUNG("pulmonology","Pulmonology","Pulmonology","pulmonology",2,240,312),
        HEME("hematology","Hematology","Hematology","hematology",4,483,561),
        GI("gastroenterology","Gastroenterology & hepatology","Gastroenterology & Hepatology","gastroenterology",5,562,715),
        OBGYN("breast-gynecology-obstetrics","Breast, gynecology & obstetrics","Breast, Gynecology & Obstetrics","breast-gynecology-obstetrics",6,716,803),
        RHEUM("rheumatology","Rheumatology, immunology & allergy","Rheumatology, Immunology & Allergy","rheumatology",7,804,860),
        RENAL("nephrology-urology","Nephrology & urology","Nephrology & Urology","renal",8,861,953),
        NEURO("neurology-psychiatry","Neurology & psychiatry","Neurology & Psychiatry","neuro",9,954,1074),
        ENDO("endocrinology-metabolism-nutrition","Endocrinology, metabolism & nutrition","Endocrinology, Metabolism & Nutrition","endo",10,1075,1229),
        ID("infectious-diseases","Infectious diseases","Infectious Diseases","infectious",11,1230,1507),
        EMERGENCY("emergencies-toxicology","Emergencies & toxicology","Emergencies & Toxicology","emergency",12,1508,1546),
        ONC("oncology-genetics","Oncology & genetics","Oncology & Genetics","oncology",13,1547,1618),
        ORTHO("orthopedics-sports","Orthopedics & sports medicine","Orthopedics & Sports Medicine","orthopedics",14,1619,1654),
        SEX("sexual-health-addiction","Sexual health & addiction medicine","Sexual Health & Addiction Medicine","sexual-health",15,1655,1704),
        GENERAL("general-medicine-prevention","General medicine & prevention","General Medicine & Prevention","general",0,1,99),
        SENSE("skin-eyes-ent","Skin, eyes, ear, nose & throat","Skin, Eyes, Ear, Nose & Throat","skin-eyes-ent",1,100,239);
        static Subject fromRoute(String slug){
            for(Subject subject:values())if(subject.slug.equals(slug))return subject;
            return CARDIO;
        }
        final String slug, title, label, prefs, path;
        final int system, first, last;
        Subject(String slug,String title,String label,String prefs,int system,int first,int last){
            this.slug=slug;this.title=title;this.label=label;this.prefs=prefs;
            this.system=system;this.first=first;this.last=last;
            path="/v1/cmdt-2026/mcqs/"+slug+"/v1";
        }
    }
    private final JSONArray sets;
    CmdtMcqBank(JSONObject bank) throws JSONException {
        this(bank,Subject.CARDIO);
    }
    private CmdtMcqBank(JSONObject bank,Subject subject) throws JSONException {
        sets=bank.getJSONArray("sets");
        if(bank.getInt("version")!=1 || !subject.title.equals(bank.getString("system")) || sets.length()!=12)
            throw new JSONException("Unexpected question bank");
        HashSet<String> stems=new HashSet<>();
        for(int s=0;s<sets.length();s++){
            JSONObject set=sets.getJSONObject(s), refs=set.getJSONObject("sources");
            JSONArray items=set.getJSONArray("items");
            if(set.getString("title").trim().isEmpty()||items.length()!=25)throw new JSONException("Incomplete set");
            for(int n=0;n<items.length();n++){
                JSONObject q=items.getJSONObject(n);
                JSONArray choices=q.getJSONArray("options");
                int correct=q.getInt("answer"), page=q.getInt("page");
                String stem=q.getString("stem").trim(), ref=q.getString("source");
                if(q.getInt("id")!=s*25+n+1 || correct<0 || correct>3 || choices.length()!=4 || stem.isEmpty()
                        || !stems.add(stem) || q.getString("why").trim().isEmpty() || page<subject.first || page>subject.last)
                    throw new JSONException("Incomplete question");
                HashSet<String> unique=new HashSet<>();
                for(int i=0;i<4;i++){
                    String option=choices.getString(i).trim();
                    if(option.isEmpty()||!unique.add(option))throw new JSONException("Invalid choices");
                }
                if(!ref.isEmpty()){
                    JSONArray source=refs.getJSONArray(ref);
                    if(source.length()!=2||source.getString(0).trim().isEmpty())throw new JSONException("Invalid reference");
                    URI uri;
                    try{uri=URI.create(source.getString(1));}catch(IllegalArgumentException bad){throw new JSONException("Invalid reference URL");}
                    if(!"https".equals(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)throw new JSONException("Invalid reference URL");
                }
            }
        }
    }
    JSONObject set(int which){return sets.optJSONObject(which);}
    JSONObject question(int at){return set(at/25).optJSONArray("items").optJSONObject(at%25);}
    @Override public int count(){return sets.length()*SET_SIZE;}
    @Override public int groupCount(){return sets.length();}
    @Override public int group(int question){return question/SET_SIZE;}
    @Override public int answer(int question){return question(question).optInt("answer",-1);}
    @Override public int optionCount(int question){return question(question).optJSONArray("options").length();}
    private static AtomicFile file(Context c,String account,Subject subject) throws IOException {
        if(!account.matches("[a-f0-9]{32}"))throw new IOException("Account required");
        File dir=new File(c.getNoBackupFilesDir(),"cmdt-question-banks");
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Storage unavailable");
        return new AtomicFile(new File(dir,account+"-"+subject.slug+"-v1.json"));
    }
    static CmdtMcqBank install(Context c,String account,JSONObject data) throws IOException,JSONException {
        return install(c,account,Subject.CARDIO,data);
    }
    static CmdtMcqBank install(Context c,String account,Subject subject,JSONObject data) throws IOException,JSONException {
        CmdtMcqBank bank=new CmdtMcqBank(data,subject);
        AtomicFile destination=file(c,account,subject);
        FileOutputStream out=destination.startWrite();
        try{out.write(data.toString().getBytes(StandardCharsets.UTF_8));destination.finishWrite(out);}
        catch(IOException failure){destination.failWrite(out);throw failure;}
        return bank;
    }
    static CmdtMcqBank load(Context c,String account){
        return load(c,account,Subject.CARDIO);
    }
    static CmdtMcqBank load(Context c,String account,Subject subject){
        try{return new CmdtMcqBank(new JSONObject(new String(file(c,account,subject).readFully(),StandardCharsets.UTF_8)),subject);}
        catch(IOException|JSONException unavailable){return null;}
    }
}
