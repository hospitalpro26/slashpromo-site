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

final class CmdtMcqBank {
    static final String PATH="/v1/cmdt-2026/mcqs/cardiovascular/v1";
    private final JSONArray sets;
    CmdtMcqBank(JSONObject bank) throws JSONException {
        sets=bank.getJSONArray("sets");
        if(bank.getInt("version")!=1 || !"Cardiovascular medicine".equals(bank.getString("system")) || sets.length()!=12)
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
                        || !stems.add(stem) || q.getString("why").trim().isEmpty() || page<313 || page>482)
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
    private static AtomicFile file(Context c,String account) throws IOException {
        if(!account.matches("[a-f0-9]{32}"))throw new IOException("Account required");
        File dir=new File(c.getNoBackupFilesDir(),"cmdt-question-banks");
        if(!dir.isDirectory()&&!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Storage unavailable");
        return new AtomicFile(new File(dir,account+"-cardiovascular-v1.json"));
    }
    static CmdtMcqBank install(Context c,String account,JSONObject data) throws IOException,JSONException {
        CmdtMcqBank bank=new CmdtMcqBank(data);
        AtomicFile destination=file(c,account);
        FileOutputStream out=destination.startWrite();
        try{out.write(data.toString().getBytes(StandardCharsets.UTF_8));destination.finishWrite(out);}
        catch(IOException failure){destination.failWrite(out);throw failure;}
        return bank;
    }
    static CmdtMcqBank load(Context c,String account){
        try{return new CmdtMcqBank(new JSONObject(new String(file(c,account).readFully(),StandardCharsets.UTF_8)));}
        catch(IOException|JSONException unavailable){return null;}
    }
}
