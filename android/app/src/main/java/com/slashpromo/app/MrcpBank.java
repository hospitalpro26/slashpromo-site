package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Only the digest and expected size are bundled. All choices are stable across sessions. */
final class MrcpBank {
    enum Edition {
        HAEM("haem", "Haematology", "/v1/mrcp2/haematology/v1", "haematology-v1", 183998,
                "dc100026410bd5bbf63c15de9ccf0e8a4217da0ce31cc3957bd64ef2459dbe52"),
        EMERG("emerg", "Poisoning & Clinical Emergencies", "/v1/mrcp2/emergencies/v1", "emergencies-v1", 181760,
                "489b0dd5c8cd50c740ba90a8d403068f7a361d377f99cb42be9171483e0a4462"),
        NEPH("neph", "Nephrology", "/v1/mrcp2/nephrology/v1", "nephrology-v1", 2057342,
                "4559057a05003c6a6a3ac967bb60de0c07704ef11fd1259b741ad0eab64e7f3e"),
        PULM("pulm", "Pulmonology", "/v1/mrcp2/pulmonology/v1", "pulmonology-v1", 2171626,
                "cc5fe610e336866e411e8f755617e0e716dede8383e80b5f39a59b019d76b8a9"),
        ENDO("endo", "Endocrinology", "/v1/mrcp2/endocrinology/v1", "endocrinology-v1", 1351243,
                "5e91664d59107c57da23a303841cd29423b352ea893c1ecc1085ca578a6d9f9e"),
        GASTRO("gastro", "Gastroenterology", "/v1/mrcp2/gastroenterology/v1", "gastroenterology-v1", 2284840,
                "29442298d59093aab0f21773416c21450666d71da5a19a81b43af6afebed5055"),
        HEP("hep", "Hepatology", "/v1/mrcp2/hepatology/v1", "hepatology-v1", 2742724,
                "174a4105c3f48ae67b821a5569eedb5814e8c2aab78f1a3791cfad2214a86743"),
        NEURO("neuro", "Neurology", "/v1/mrcp2/neurology/v1", "neurology-v1", 153613,
                "5c2e4ce80f5dba5e77450b7c573f67ec3e9c04b0ed0a6a5c252fe3176e197013"),
        CARDIO("cardio", "Cardiology", "/v1/mrcp2/cardiology/v1", "cardiology-v1", 165903,
                "d1a00e32eee163db1ec56b0d34af90fd675ab4e0a34d91df8511cb07c2d73e5d"),
        RHEUM("rheum", "Rheumatology", "/v1/mrcp2/rheumatology/v1", "rheumatology-v1", 171608,
                "b6159ceb5658d0207e719f4a03940e6ca0767aa7eb672261261eabfd03960392");

        final String id, title, route, purpose, sha;
        final int size;
        Edition(String id,String title,String route,String purpose,int size,String sha){
            this.id=id; this.title=title; this.route=route; this.purpose=purpose;
            this.size=size; this.sha=sha;
        }
        String preferences(String account){ return "mrcp2."+id+".v1."+account; }
        static Edition from(String value){
            for(Edition e:values()) if(e.id.equals(value))return e;
            return null;
        }
    }
    static final int COUNT = 300;
    private static final Object LOCK = new Object();
    final JSONObject sources;
    final int imageCount;
    /** The signed app pins the entire edition. No separate public image requests. */
    static final class Figure {
        final String modality,credit,source,licence;
        private final byte[] bytes;
        Figure(JSONArray row,boolean chart) throws Exception {
            modality=row.getString(0);
            credit=row.getString(1);
            source=row.getString(2);
            licence=row.getString(3);
            bytes=android.util.Base64.decode(row.getString(4),android.util.Base64.NO_WRAP);
            android.graphics.BitmapFactory.Options bounds=new android.graphics.BitmapFactory.Options();
            bounds.inJustDecodeBounds=true;
            android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
            if(bounds.outWidth<=0 || bounds.outHeight<=0 || bounds.outWidth>2048 || bounds.outHeight>2048
                    || (chart ? !credit.startsWith("Simulated teaching data.") || !source.isEmpty() || !licence.isEmpty()
                              : !source.startsWith("https://") || !licence.startsWith("https://creativecommons.org/licenses/by/")))
                throw new IOException("Invalid image or credit");
        }
        android.graphics.Bitmap bitmap(){
            return android.graphics.BitmapFactory.decodeByteArray(bytes,0,bytes.length);
        }
    }
    final List<Question> questions = new ArrayList<>();
    static final class Question {
        final String topic, section, ask, stem, why, refs;
        final int answer;
        final Figure figure;
        final String[] labels = new String[5], clues = new String[5];
        Question(JSONObject group, int n, JSONArray media, boolean chart) throws Exception {
            figure=media==null?null:new Figure(media,chart);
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
                labels[i]=choice.getString(0);
                clues[i]=i!=answer && group.optBoolean("explainAlternatives",false)
                        ? choice.getString(2) : choice.getString(3);
            }
        }
    }
    MrcpBank(byte[] data, Edition edition) throws Exception {
        this(data,edition,new StudyRefresh.Pin(edition.size,edition.sha));
    }
    private MrcpBank(byte[] data, Edition edition, StudyRefresh.Pin pin) throws Exception {
        pin.verify(data);
        JSONObject doc=new JSONObject(new String(data, StandardCharsets.UTF_8));
        if(!doc.getString("edition").equals(edition.id+"-v1"))throw new IOException("Unexpected edition");
        sources=doc.getJSONObject("sources");
        JSONArray groups=doc.getJSONArray("sets");
        JSONObject figures=doc.optJSONObject("figures");
        int attached=0;
        for(int i=0;i<groups.length();i++){
            for(int n=0;n<10;n++){
                String id=Integer.toString(questions.size()+1);
                JSONArray media=figures==null?null:figures.optJSONArray(id);
                if(media!=null)attached++;
                questions.add(new Question(groups.getJSONObject(i),n,media,edition==Edition.ENDO));
            }
        }
        imageCount=attached;
        if(imageCount!=((edition==Edition.NEPH || edition==Edition.PULM || edition==Edition.ENDO || edition==Edition.GASTRO || edition==Edition.HEP)?20:0) || figures!=null && imageCount!=figures.length())
            throw new IOException("Incomplete image set");
        if(questions.size()!=COUNT) throw new IOException("Incomplete question set");
    }
    static AtomicFile file(Context c,String id,Edition edition){
        if(!id.matches("[0-9a-f]{32}"))throw new SecurityException();
        return new AtomicFile(new File(c.getNoBackupFilesDir(),"mrcp2/"+id+"-"+edition.id+"-v1"));
    }
    static MrcpBank open(AtomicFile file,OxfordClinicalOffline access,String id,String token,Edition edition) throws Exception {
        synchronized(LOCK){
            byte[] plain=access.protectMrcp(MlcAuthorization.readBounded(file,StudyRefresh.MRCP_LIMIT+1024),id,token,false,edition);
            byte[] data=null;
            try{
                StudyRefresh.Pin pin=StudyRefresh.Pin.saved(plain,new StudyRefresh.Pin(edition.size,edition.sha));
                data=pin.content(plain);
                return new MrcpBank(data,edition,pin);
            }finally{MlcCrypto.wipe(data);MlcCrypto.wipe(plain);}
        }
    }
    interface Progress {void update(int percent);}
    static byte[] read(InputStream input,Progress progress,Edition edition) throws IOException {
        return read(input,progress,edition.size);
    }
    private static byte[] read(InputStream input,Progress progress,int length) throws IOException {
        byte[] bytes=new byte[length];
        int pos=0,last=-1;
        while(pos<length){
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            int got=input.read(bytes,pos,Math.min(16384,length-pos));
            if(got<=0)throw new EOFException();
            pos+=got;
            int percent=99*pos/length;
            if(percent>last){progress.update(percent);last=percent;}
        }
        if(input.read()!=-1)throw new IOException("Oversized content");
        return bytes;
    }
    static MrcpBank fetch(AccountClient client,OxfordClinicalOffline access,String id,String token,
                          AtomicFile file,Progress progress,Edition edition) throws Exception {
        StudyRefresh.Pin pin=new StudyRefresh.Pin(edition.size,edition.sha).latest("mrcp-"+edition.id+"-v1",
                StudyRefresh.MRCP_LIMIT,file!=null&&file.getBaseFile().isFile());
        HttpsURLConnection connection=client.mrcpConnection(token,edition);
        try{
            int status=connection.getResponseCode();
            if(status==401 || status==403)throw new SecurityException();
            if(status!=200)throw new IOException("Download unavailable");
            try(InputStream input=connection.getInputStream()){
                byte[] data=read(input,progress,pin.bytes);
                try{
                    MrcpBank checked=new MrcpBank(data,edition,pin);
                    if(file!=null){
                        synchronized(LOCK){
                            if(file.getBaseFile().isFile()){
                                byte[] previous=null;
                                try{
                                    previous=access.protectMrcp(MlcAuthorization.readBounded(file,StudyRefresh.MRCP_LIMIT+1024),id,token,false,edition);
                                    pin.checkReplacement(previous);
                                }catch(java.security.GeneralSecurityException damaged){
                                    // A verified download can repair a damaged ciphertext. Session checks still apply.
                                }finally{MlcCrypto.wipe(previous);}
                            }
                            byte[] record=pin.record(data);
                            try{MlcAuthorization.write(file,access.protectMrcp(record,id,token,true,edition));}
                            finally{MlcCrypto.wipe(record);}
                        }
                    }
                    return checked;
                }finally{MlcCrypto.wipe(data);}
            }
        }finally{connection.disconnect();}
    }
    static void remove(AtomicFile file){synchronized(LOCK){file.delete();}}
}
