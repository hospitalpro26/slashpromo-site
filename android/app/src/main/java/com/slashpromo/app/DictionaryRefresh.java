package com.slashpromo.app;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.*;
import static com.slashpromo.app.MedicalDictionary.*;

/** Only explicit download and refresh actions make network requests. A catalog entry
 * is committed on this device only after the referenced database is verified. */
final class DictionaryRefresh {
    static final String REFRESH="refresh:";
    static final String CATALOG=BASE+"main/android/dictionary/refresh-v1.json";
    private static final int MAX_CATALOG=256*1024, MAX_ITEM=24*1024;
    private DictionaryRefresh(){}

    private static HttpURLConnection connect(String path) throws IOException {
        HttpURLConnection c=(HttpURLConnection)new URL(path).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestProperty("Cache-Control","no-cache");
        c.setRequestProperty("Accept-Encoding","identity");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        return c;
    }
    private static String read(InputStream in,int max) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buffer=new byte[4096];
        for(int n;(n=in.read(buffer))!=-1;){
            if(out.size()+n>max)throw new IOException("Dictionary catalog too large");
            out.write(buffer,0,n);
        }
        return out.toString("UTF-8");
    }
    private static JSONObject fetch() throws Exception {
        HttpURLConnection c=connect(CATALOG);
        try {
            if(c.getResponseCode()!=200)throw new IOException("Dictionary catalog unavailable");
            try(InputStream in=c.getInputStream()){return new JSONObject(read(in,MAX_CATALOG));}
        } finally {c.disconnect();}
    }

    // Never accept absolute URLs, paths, extra pack keys or fallback chains from the feed.
    private static Pack checked(JSONObject meta,Pack old,boolean english) throws Exception {
        meta.remove("previous");
        if(!old.key.equals(meta.getString("key")) || meta.toString().getBytes("UTF-8").length>MAX_ITEM)
            throw new IOException("Invalid dictionary source");
        Pack p=new Pack(meta,old.target.getParentFile(),old);
        String id=english?p.digest:p.compressed;
        if(!id.matches("[0-9a-f]{64}") || !p.file.equals(p.key+"-"+id.substring(0,12)+".db.gz")
                || p.bytes>64*1024*1024 || p.size>256*1024*1024 || p.count>1000000
                || p.title.isEmpty() || p.title.length()>160 || p.common!=old.common
                || (english ? p.first.isEmpty() || p.first.compareTo(p.last)>0 : !p.first.isEmpty())
                || p.count<old.count)
            throw new IOException("Incompatible dictionary edition");
        for(Pack known=old;known!=null;known=known.previous){
            if(!known.file.equals(p.file))continue;
            if(!known.digest.equals(p.digest) || !known.compressed.equals(p.compressed)
                    || known.bytes!=p.bytes || known.size!=p.size || known.count!=p.count
                    || !known.specialties.equals(p.specialties) || !known.first.equals(p.first)
                    || !known.last.equals(p.last))
                throw new IOException("Conflicting dictionary metadata");
            if(known!=old)throw new IOException("Older dictionary edition");
            break;
        }
        return p;
    }
    static List<Pack> latest(List<Pack> local,JSONObject manifest,boolean english) throws Exception {
        if(manifest.getInt("version")!=1)throw new IOException("Unknown dictionary format");
        JSONArray items=manifest.getJSONArray(english?"english":"medical");
        if(items.length()!=local.size())throw new IOException("Incomplete dictionary catalog");
        Map<String,JSONObject> byKey=new HashMap<>();
        for(int i=0;i<items.length();i++){
            JSONObject item=items.getJSONObject(i);
            if(byKey.put(item.getString("key"),item)!=null)throw new IOException("Duplicate dictionary pack");
        }
        List<Pack> result=new ArrayList<>();
        for(Pack p:local){
            JSONObject meta=byKey.get(p.key);
            if(meta==null)throw new IOException("Missing dictionary pack");
            result.add(checked(meta,p,english));
        }
        return result;
    }

    static File pointer(Pack p){return new File(p.target.getParentFile(),p.key+".active");}
    static Pack current(Pack bundled,boolean english){
        File file=pointer(bundled);
        if(!file.isFile())return bundled;
        Pack best=bundled;
        try(InputStream in=new FileInputStream(file)){
            JSONArray versions=new JSONArray(read(in,MAX_ITEM*2+16));
            if(versions.length()>2)return bundled;
            for(int i=0;i<versions.length();i++){
                try{
                    Pack candidate=checked(versions.getJSONObject(i),best,english);
                    if(!candidate.file.equals(best.file) && candidate.installed())best=candidate;
                }catch(Exception invalid){/* An app upgrade may already include this edition. */}
            }
        }catch(Exception invalid){/* An unreadable pointer must not block the bundled fallback. */}
        return best;
    }
    static void activate(Pack p,Transfer job) throws Exception {
        if(p.remote==null || !p.installed() || p.file.equals(p.previous.file))return;
        // Keep the previous working edition and all APK-pinned fallbacks. The pointer
        // switches atomically, so process death before this point leaves the old copy live.
        JSONArray versions=new JSONArray();
        if(p.previous.remote!=null)versions.put(p.previous.remote);
        versions.put(p.remote);
        File tmp=File.createTempFile("edition-",".part",p.target.getParentFile());
        try {
            try(FileOutputStream out=new FileOutputStream(tmp)){
                out.write(versions.toString().getBytes("UTF-8"));out.getFD().sync();
            }
            if(!job.active())throw new InterruptedIOException();
            if(!tmp.renameTo(pointer(p)))throw new IOException("Could not save dictionary edition");
            Pack older=p.previous.previous;
            if(older!=null && older.remote!=null)older.target.delete();
        } finally {if(tmp.exists())tmp.delete();}
    }

    static void validateSchema(SQLiteDatabase db,Pack p) throws IOException {
        String sql=p.first.isEmpty()
            ?"SELECT e.id,e.title,e.aliases,e.notes,e.source,e.guide,e.credit,e.related,l.id,l.title,l.term,l.names"
                +(p.internal()?",l.specialty,l.presentation":"")+" FROM entries e, lookup l LIMIT 1"
            :"SELECT e.id,e.title,e.body,l.id,l.term,f.spelling,f.base FROM entries e, lookup l LEFT JOIN forms f ON 0 LIMIT 1";
        try(Cursor result=db.rawQuery(sql,null)){
            if(!result.moveToFirst())throw new IOException("Incomplete dictionary schema");
        }
        try(Cursor result=db.rawQuery("PRAGMA quick_check(1)",null)){
            if(!result.moveToFirst() || !"ok".equals(result.getString(0)))throw new IOException("Invalid database");
        }
    }
    private static boolean intact(Pack p,Transfer job) throws Exception {
        if(!p.installed())return false;
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(p.target)){
            byte[] buffer=new byte[65536];
            for(int n;(n=in.read(buffer))!=-1;){
                if(!job.active())throw new InterruptedIOException();
                sha.update(buffer,0,n);
            }
        }
        return p.digest.equals(hex(sha));
    }

    static List<Pack> queue(List<Pack> local,List<Pack> candidates,String selection,Transfer job) throws Exception {
        boolean refresh=selection.startsWith(REFRESH);
        String key=refresh?selection.substring(REFRESH.length()):selection;
        List<Pack> queue=new ArrayList<>();
        for(int i=0;i<local.size();i++){
            Pack old=local.get(i), next=candidates.get(i);
            if(!("all".equals(key) || old.key.equals(key) || old.common && "common".equals(key)))continue;
            // An unreferenced file can survive a process death before pointer commit.
            // Only skip if the matching file is already the active edition.
            if(refresh ? old.available() && (!next.file.equals(old.file) || !intact(next,job)) : !old.installed())
                queue.add(next);
        }
        return queue;
    }
    static String download(List<Pack> local,String selection,Transfer job,boolean english) throws Exception {
        boolean refresh=selection.startsWith(REFRESH);
        if(!job.active())throw new InterruptedIOException();
        job.update(new DownloadProgress(DownloadProgress.Stage.CONNECTING,0,0,"Checking for dictionary updates…"));
        List<Pack> candidates;
        try {candidates=latest(local,fetch(),english);}
        catch(Exception unavailable){
            if(refresh)throw unavailable;
            // Fresh installations also work from the trusted bundled list during a catalog outage.
            candidates=local;
        }
        List<Pack> queue=queue(local,candidates,selection,job);
        long total=0,done=0;
        for(Pack p:queue)total+=p.bytes;
        for(Pack p:queue){
            if(!job.active())throw new InterruptedIOException();
            HttpURLConnection c=connect(p.url(english));
            try{
                if(c.getResponseCode()!=200)throw new IOException("Dictionary unavailable");
                try(InputStream in=c.getInputStream()){install(p,in,done,total,job);}
                activate(p,job);
            }finally{c.disconnect();}
            done+=p.bytes;
        }
        if(!refresh)return "Download complete";
        if(queue.isEmpty())return "Checked for updates. Already up to date.";
        return queue.size()==1?"Offline copy updated · "+queue.get(0).title:queue.size()+" offline copies updated";
    }
}
