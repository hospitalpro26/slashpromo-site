package com.slashpromo.app;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.system.Os;
import java.io.*;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class CmdtBook {
    static final String PDF_HASH="41ce37d14fc0f15d284c96d524020844d91d2c09c95211546ed52e1886e1a39c";
    static final String DB_HASH="40e97924916ea823e436842163cb279d3bc05e0435cff976bcafc9f98f5b3180";
    static final int PAGES=1967;
    private static final Pattern WORD=Pattern.compile("[\\p{L}\\p{N}]+");

    static File directory(Context context,String account) {
        if(!account.matches("[a-f0-9]{32}"))throw new IllegalStateException("Book approval required");
        return new File(new File(context.getNoBackupFilesDir(),BookEdition.CMDT.folder),account+"-65th");
    }
    static File extract(Context context,Uri uri,File dest) throws Exception {
        try(InputStream raw=context.getContentResolver().openInputStream(uri)){
            if(raw==null)throw new IOException("Cannot open the study file.");
            return extract(raw,dest);
        }
    }
    static File extract(InputStream raw,File dest) throws Exception {
        return extract(raw,dest,PDF_HASH,DB_HASH,"CMDT 2026");
    }
    static File extract(InputStream raw,File dest,String pdfHash,String dbHash,String edition) throws Exception {
        File parent=dest.getParentFile();
        if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Private storage unavailable.");
        File stage=new File(parent,"import-"+UUID.randomUUID());
        if(!stage.mkdir())throw new IOException("Cannot stage the book.");
        try {
            readArchive(raw,stage,pdfHash,dbHash,edition);
            return stage;
        }catch(Exception failure){discard(stage);throw failure;}
    }
    static void readArchive(InputStream raw,File stage,String pdfHash,String dbHash)throws Exception{
        readArchive(raw,stage,pdfHash,dbHash,"CMDT 2026");
    }
    private static void readArchive(InputStream raw,File stage,String pdfHash,String dbHash,String edition)throws Exception{
        HashSet<String> seen=new HashSet<>();
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
            ZipEntry entry;
            byte[] buffer=new byte[65536];
            while((entry=zip.getNextEntry())!=null){
                String name=entry.getName();
                boolean pdf="original.pdf".equals(name);
                if((!pdf&&!"study.db".equals(name))||entry.isDirectory()||!seen.add(name))
                    throw new IOException("Choose the "+edition+" Slashview ZIP.");
                long limit=pdf?110_000_000L:65_000_000L;
                MessageDigest hash=MessageDigest.getInstance("SHA-256");
                long total=0;
                try(FileOutputStream output=new FileOutputStream(new File(stage,name))){
                    for(int n;(n=zip.read(buffer))!=-1;){
                        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                        total+=n;if(total>limit)throw new IOException("Unexpected study file size.");
                        hash.update(buffer,0,n);output.write(buffer,0,n);
                    }
                    output.getFD().sync();
                }
                String actual=MlcCrypto.hex(hash.digest());
                if(!(pdf?pdfHash:dbHash).equals(actual))throw new IOException("This study file does not match "+edition+".");
            }
            if(seen.size()!=2)throw new IOException("The study file is incomplete.");
        }
    }
    static void install(File stage,File dest)throws Exception{
        if(!dest.isDirectory()){
            try{Os.rename(stage.getPath(),dest.getPath());return;}
            catch(android.system.ErrnoException e){if(!dest.isDirectory())throw e;}
        }
        discard(stage);
    }
    static void discard(File dir){
        DavidsonTextCache.discard(dir);
        new File(dir,"study.db").delete();
        for(String suffix:new String[]{"-journal","-wal","-shm"}){
            File sidecar=new File(dir,"study.db"+suffix);
            if(!sidecar.isDirectory())sidecar.delete();
        }
        new File(dir,"original.pdf").delete();dir.delete();
    }
    static SQLiteDatabase open(File dir){
        return SQLiteDatabase.openDatabase(new File(dir,"study.db").getPath(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }
    static String[] expressions(String input){
        String q=input.trim().toLowerCase(Locale.ROOT);
        String alt=q.replace("anaemia","anemia").replace("haem","hem").replace("oedema","edema")
                .replace("coeliac","celiac").replace("ischaem","ischem").replace("oesoph","esoph")
                .replace("paediatr","pediatr").replace("leukaem","leukem");
        switch(q){
            case "tb":alt="tuberculosis";break; case "copd":alt="chronic obstructive pulmonary disease";break;
            case "aki":alt="acute kidney injury";break; case "dka":alt="diabetic ketoacidosis";break;
            case "mi":alt="myocardial infarction";break; case "acs":alt="acute coronary syndrome";break;
            case "pe":alt="pulmonary embolism";break; case "uc":alt="ulcerative colitis";break;
            case "pbc":alt="primary biliary cholangitis";break;case "hcc":alt="hepatocellular carcinoma";break;
        }
        String original=terms(q),alternate=terms(alt);
        if(original.isEmpty())return new String[0];
        return original.equals(alternate)||alternate.isEmpty()?new String[]{original}:new String[]{original,alternate};
    }
    static ArrayList<String[]> searchTitles(SQLiteDatabase db,String[] terms,String scope,String query,int offset){
        String match="SELECT docid FROM topic_search WHERE title MATCH ?";
        String matches=terms.length==1?match:match+" UNION "+match;
        String sql="WITH hits(id) AS ("+matches+") SELECT t.id,t.title,c.title,p.label FROM hits JOIN topics t ON t.id=hits.id "+
                "JOIN chapters c ON c.id=t.chapter JOIN pages p ON p.id=t.page WHERE 1=1"+scope+
                " ORDER BY (t.title=? COLLATE NOCASE) DESC,t.title COLLATE NOCASE,t.id LIMIT 36 OFFSET ?";
        ArrayList<String> args=new ArrayList<>(java.util.Arrays.asList(terms));
        args.add(query.trim());args.add(String.valueOf(offset));
        return rows(db,sql,args.toArray(new String[0]));
    }
    static ArrayList<String[]> searchPages(SQLiteDatabase db,String[] terms,String scope,int offset){
        String match="SELECT docid,snippet(page_search,'','',' … ',0,14) FROM page_search WHERE page_search MATCH ?";
        String matches=terms.length==1?match:match+" UNION ALL "+match;
        String sql="WITH hits(id,excerpt) AS ("+matches+" LIMIT -1 OFFSET 0) SELECT p.id,p.label,c.title,min(hits.excerpt) "+
                "FROM hits JOIN pages p ON p.id=hits.id JOIN chapters c ON c.id=p.chapter WHERE 1=1"+scope+
                " GROUP BY p.id ORDER BY p.id LIMIT 36 OFFSET ?";
        ArrayList<String> args=new ArrayList<>(java.util.Arrays.asList(terms));args.add(String.valueOf(offset));
        return rows(db,sql,args.toArray(new String[0]));
    }
    static String terms(String text){
        Matcher matcher=WORD.matcher(text);ArrayList<String> terms=new ArrayList<>();
        while(matcher.find()&&terms.size()<10)terms.add(matcher.group()+"*");
        return android.text.TextUtils.join(" ",terms);
    }
    static ArrayList<String[]> rows(SQLiteDatabase db,String sql,String... args){
        ArrayList<String[]> result=new ArrayList<>();
        try(Cursor c=db.rawQuery(sql,args)){
            while(c.moveToNext()){
                String[] row=new String[c.getColumnCount()];
                for(int i=0;i<row.length;i++)row[i]=c.getString(i);
                result.add(row);
            }
        }
        return result;
    }
    private CmdtBook(){}
}
