package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Only the digest and expected size are bundled. All choices are stable across sessions. */
final class MrcpBank {
    static final String SHA = "dc100026410bd5bbf63c15de9ccf0e8a4217da0ce31cc3957bd64ef2459dbe52";
    static final int SIZE = 183998;
    static final int COUNT = 300;
    private static final Object LOCK = new Object();
    final JSONObject sources;
    final List<Question> questions = new ArrayList<>();
    static final class Question {
        final String topic, section, ask, stem, why, refs;
        final int answer;
        final String[] labels = new String[5], clues = new String[5];
        Question(JSONObject group, int n) throws JSONException {
            topic=group.getString("topic"); section=group.getString("name");
            refs=group.getString("refs");
            JSONArray rows=group.getJSONArray("rows"), row=rows.getJSONArray(n);
            ask=row.optString(5,group.getString("ask"));
            stem=row.getString(1); why=row.getString(2);
            String keys=row.getString(4);
            answer=keys.indexOf('0'+n);
            if(keys.length()!=5 || answer<0) throw new JSONException("Invalid key");
            for(int i=0;i<5;i++){
                JSONArray choice=rows.getJSONArray(keys.charAt(i)-'0');
                labels[i]=choice.getString(0); clues[i]=choice.getString(3);
            }
        }
    }
    MrcpBank(byte[] data) throws Exception {
        if(data.length!=SIZE || !MlcCrypto.hex(MessageDigest.getInstance("SHA-256").digest(data)).equals(SHA))
            throw new IOException("Incomplete or unexpected edition");
        JSONObject doc=new JSONObject(new String(data, StandardCharsets.UTF_8));
        sources=doc.getJSONObject("sources");
        JSONArray groups=doc.getJSONArray("sets");
        for(int i=0;i<groups.length();i++)
            for(int n=0;n<10;n++) questions.add(new Question(groups.getJSONObject(i),n));
        if(questions.size()!=COUNT) throw new IOException("Incomplete question set");
    }
    static AtomicFile file(Context c,String id){
        if(!id.matches("[0-9a-f]{32}"))throw new SecurityException();
        return new AtomicFile(new File(c.getNoBackupFilesDir(),"mrcp2/"+id+"-haem-v1"));
    }
    static MrcpBank open(AtomicFile file,OxfordClinicalOffline access,String id,String token) throws Exception {
        synchronized(LOCK){
            byte[] data=access.protectMrcp(MlcAuthorization.readBounded(file,SIZE+128),id,token,false);
            try{return new MrcpBank(data);}finally{MlcCrypto.wipe(data);}
        }
    }
    interface Progress {void update(int percent);}
    static byte[] read(InputStream input,Progress progress) throws IOException {
        byte[] bytes=new byte[SIZE];
        int pos=0,last=-1;
        while(pos<SIZE){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int got=input.read(bytes,pos,Math.min(16384,SIZE-pos));
            if(got<=0)throw new EOFException();
            pos+=got;
            int percent=99*pos/SIZE;
            if(percent>last){progress.update(percent);last=percent;}
        }
        if(input.read()!=-1)throw new IOException("Oversized content");
        return bytes;
    }
    static MrcpBank fetch(AccountClient client,OxfordClinicalOffline access,String id,String token,
                          AtomicFile file,Progress progress) throws Exception {
        HttpsURLConnection connection=client.mrcpConnection(token);
        try{
            int status=connection.getResponseCode();
            if(status==401 || status==403)throw new SecurityException();
            if(status!=200)throw new IOException("Download unavailable");
            try(InputStream input=connection.getInputStream()){
                byte[] data=read(input,progress);
                try{
                    MrcpBank checked=new MrcpBank(data);
                    if(file!=null){
                        synchronized(LOCK){
                            MlcAuthorization.write(file,access.protectMrcp(data,id,token,true));
                        }
                    }
                    return checked;
                }finally{MlcCrypto.wipe(data);}
            }
        }finally{connection.disconnect();}
    }
    static void remove(AtomicFile file){synchronized(LOCK){file.delete();}}
}
