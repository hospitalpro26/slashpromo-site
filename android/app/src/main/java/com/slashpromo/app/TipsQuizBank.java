package com.slashpromo.app;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only metadata ships in the APK. The web and Android readers use the same protected bytes. */
final class TipsQuizBank {
    enum Set {
        NEURO(ToacsCategory.TIPS_NEUROLOGY, "neuro", 120, 54961, "c614d3e676e7c7cd7fa630988cdb807b10e36e1399524a01f7571cec2046cfcf"),
        ID(ToacsCategory.TIPS_INFECTIOUS, "id", 114, 54527, "171c62626c9e3f5302a834e7362aa97edd54b7dc022ab2ea01554c0c2d5bfbb5"),
        RENAL(ToacsCategory.TIPS_NEPHROLOGY, "renal", 100, 44671, "b9147f31590ae2e63bf862e5d60b5b03141d1c026b7cbd7bfadb7965b1a8a6df"),
        EMERGENCY(ToacsCategory.TIPS_EMERGENCIES, "emergency", 120, 55685, "fceb94df053d111e7bfdc5ab8598127e58a257724b99c7ce31963f739287eddb"),
        GASTRO(ToacsCategory.TIPS_GASTRO, "gastroenterology", 100, 54736, "3a28bc3c2859b87e4bbf3ecb4421b7f93f3d77a106719f2379d4a25b440d5566"),
        RHEUM(ToacsCategory.TIPS_RHEUM, "rheumatology", 100, 52198, "aa9577b2b9d94dcd870dbb50023165098c53123fd5b4d94dd8001aedb1349b3e"),
        ENDO(ToacsCategory.TIPS_ENDO, "endocrinology", 100, 58986, "6cd79e1958177f3994066e96cb5c51e8c2f03ef2c0ae17994c9249e87f199405"),
        HEME(ToacsCategory.TIPS_HEME, "hematology", 100, 57644, "f5e0e66452832db8a1060cced8225bd96518a2460d96a1bf84bcf7e33bb1bfc6"),
        // The fifth quiz group adds landmarks and macular findings to the four clinical stations.
        FUNDUS(ToacsCategory.TIPS_FUNDOSCOPY, "fundoscopy", 100, 1559045, "d75387b5599494d4b5cdca19852cc2d631d327339a03e40b2702acbecef3e4e2");
        String title() { return category.tipsTitle(); }
        String scopeLabel(int n) {
            if (this == FUNDUS) return n == 0 ? "All groups" : "Group " + n;
            return n == 0 ? "All stations" : "Station " + n;
        }
        String mode() { return this==FUNDUS ? "fundus-quiz" : "quiz"; }
        int stations() { return this==FUNDUS ? 5 : category.bundledStationCount; }
        int maxBytes() { return this==FUNDUS ? 4*1024*1024 : StudyRefresh.QUIZ_LIMIT; }
        final ToacsCategory category;
        final String slug, sha;
        final int count, bytes;
        Set(ToacsCategory category, String slug, int count, int bytes, String sha) {
            this.category=category; this.slug=slug; this.count=count; this.bytes=bytes; this.sha=sha;
        }
        static Set forCategory(ToacsCategory category) {
            if (category==null) return null;
            for (Set item : values()) if (category == item.category) return item;
            return null;
        }
        String key(String account) {
            if (!account.matches("[a-f0-9]{32}")) throw new SecurityException();
            return "tips.quiz." + account + "." + slug + "." + sha;
        }
        AtomicFile file(Context context, String account) {
            return new AtomicFile(new File(context.getNoBackupFilesDir(), key(account)));
        }
    }
    private static final Object LOCK = new Object();
    static final class Item {
        final String stem, explanation, topic, reference;
        final JSONObject image;
        final JSONArray points;
        final String[] options = new String[4];
        final int station, page, answer;
        Item(JSONObject row, int stations) throws Exception { this(row,stations,null); }
        Item(JSONObject row, int stations, JSONObject photos) throws Exception {
            reference=photos==null?"":row.getString("ref");
            image=photos!=null && row.has("image")?photos.getJSONObject(row.getString("image")):null;
            points=image==null?null:row.getJSONArray("points");
            if(image!=null) {
                int w=image.getInt("width"), h=image.getInt("height"), visible=image.getInt("visibleHeight");
                if(w<1||w>2048||h<1||h>2048||visible<1||visible>h||image.getString("data").isEmpty()
                        ||image.getString("credit").isEmpty()||points.length()<1||points.length()>2)
                    throw new IOException("Invalid clinical image");
                for(int n=0;n<points.length();n++) {
                    JSONObject point=points.getJSONObject(n);
                    int x=point.getInt("x"),y=point.getInt("y");
                    if(x<0||x>=w||y<0||y>=visible||point.getString("label").trim().isEmpty())
                        throw new IOException("Invalid arrow");
                }
            }
            stem=row.getString("q"); explanation=row.getString("e"); topic=row.getString("topic");
            station=row.getInt("s"); page=photos==null?row.getInt("p"):0; answer=row.getInt("a");
            JSONArray optionsJson=row.getJSONArray("o");
            if (optionsJson.length()!=4 || station<1 || station>stations || (photos==null && page<1) || answer<0 || answer>3
                    || stem.trim().isEmpty() || explanation.trim().isEmpty() || topic.trim().isEmpty())
                throw new IOException("Incomplete question");
            HashSet<String> seen=new HashSet<>();
            for (int i=0;i<4;i++) {
                options[i]=optionsJson.getString(i).trim();
                if (options[i].isEmpty() || !seen.add(options[i])) throw new IOException("Invalid option");
            }
        }
    }
    final Item[] items;
    TipsQuizBank(byte[] bytes, Set set) throws Exception {
        this(bytes,set,new StudyRefresh.Pin(set.bytes,set.sha));
    }
    private TipsQuizBank(byte[] bytes, Set set, StudyRefresh.Pin pin) throws Exception {
        pin.verify(bytes);
        String json=new String(bytes,StandardCharsets.UTF_8);
        JSONObject root=set==Set.FUNDUS?new JSONObject(json):null;
        if(root!=null&&root.getInt("version")!=1)throw new IOException("Unknown photo pack");
        JSONObject photos=root==null?null:root.getJSONObject("images");
        JSONArray rows=root==null?new JSONArray(json):root.getJSONArray("questions");
        if (rows.length()!=set.count || set.count<100) throw new IOException("Incomplete system");
        items=new Item[set.count];
        int illustrated=0;
        for (int i=0;i<items.length;i++) {
            items[i]=new Item(rows.getJSONObject(i),set.stations(),photos);
            if(items[i].image!=null) illustrated++;
        }
        if(set==Set.FUNDUS && illustrated!=52) throw new IOException("Incomplete photos");
    }
    interface Progress { void percent(int n); }
    static TipsQuizBank open(Context context, AccountClient client, String account, String token, Set set,
                             boolean download, Progress progress) throws Exception {
        OxfordClinicalOffline access=new OxfordClinicalOffline(context,client,BookEdition.TIPS);
        if (!token.equals(client.session()) || !ExamPolicy.allowed(context,"tips-mcqs",account))
            throw new SecurityException();
        AtomicFile file=set.file(context,account);
        byte[] plain;
        StudyRefresh.Pin pin=new StudyRefresh.Pin(set.bytes,set.sha);
        if (download) {
            pin=pin.latest("tips-"+set.slug+"-v1",set.maxBytes(),file.getBaseFile().isFile());
            if (!token.equals(client.session()) || !ExamPolicy.allowed(context,"tips-mcqs",account))
                throw new SecurityException();
            String device=client.deviceId();
            if (!token.matches("[a-f0-9]{64}") || !device.matches("[a-f0-9]{64}")) throw new SecurityException();
            URL url=new URL("https://app.slashview.workers.dev/material/tips-mcqs/"+set.slug);
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            try {
                c.setInstanceFollowRedirects(false); c.setUseCaches(false);
                c.setConnectTimeout(12000); c.setReadTimeout(30000);
                c.setRequestProperty("Accept-Encoding","identity");
                c.setRequestProperty("X-Slashview","web-1");
                c.setRequestProperty("X-Slashview-Exam","2");
                c.setRequestProperty("Cookie","__Host-svsession="+token+"; __Host-svdevice="+device);
                int status=c.getResponseCode();
                if (status==401 || status==403) throw new SecurityException();
                if (status!=200) throw new IOException("Unavailable");
                try (InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream(pin.bytes)) {
                    byte[] block=new byte[4096]; int n;
                    while ((n=in.read(block))!=-1) {
                        if (out.size()+n>pin.bytes || Thread.currentThread().isInterrupted()) throw new IOException();
                        out.write(block,0,n); progress.percent(out.size()*100/pin.bytes);
                    }
                    plain=out.toByteArray();
                }
            } finally { c.disconnect(); }
        } else {
            byte[] ciphertext;
            synchronized (LOCK) { ciphertext=MlcAuthorization.readBounded(file,set.maxBytes()+1024); }
            byte[] decrypted=access.protectTipsQuiz(ciphertext,account,token,false,set);
            try {
                pin=StudyRefresh.Pin.saved(decrypted,pin);
                plain=pin.content(decrypted);
            } finally { if (pin.revision!=1) MlcCrypto.wipe(decrypted); }
        }
        try {
            if (!token.equals(client.session()) || !ExamPolicy.allowed(context,"tips-mcqs",account)) throw new SecurityException();
            TipsQuizBank bank=new TipsQuizBank(plain,set,pin);
            if (download) {
                synchronized (LOCK) {
                    if (file.getBaseFile().isFile()) {
                        byte[] previous=null;
                        try {
                            previous=access.protectTipsQuiz(MlcAuthorization.readBounded(file,set.maxBytes()+1024),
                                    account,token,false,set);
                            pin.checkReplacement(previous);
                        } catch (java.security.GeneralSecurityException damaged) {
                            // A verified download can repair a damaged ciphertext. Session checks still apply.
                        } finally { MlcCrypto.wipe(previous); }
                    }
                    byte[] record=pin.record(plain);
                    try { MlcAuthorization.write(file,access.protectTipsQuiz(record,account,token,true,set)); }
                    finally { MlcCrypto.wipe(record); }
                }
            }
            return bank;
        } finally { MlcCrypto.wipe(plain); }
    }
}
