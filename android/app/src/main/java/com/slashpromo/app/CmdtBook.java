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
        File parent=dest.getParentFile();
        if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Private storage unavailable.");
        File stage=new File(parent,"import-"+UUID.randomUUID());
        if(!stage.mkdir())throw new IOException("Cannot stage the book.");
        try {
            try(InputStream raw=context.getContentResolver().openInputStream(uri)){
                if(raw==null)throw new IOException("Cannot open the study file.");
                readArchive(raw,stage,PDF_HASH,DB_HASH);
            }
            return stage;
        }catch(Exception failure){discard(stage);throw failure;}
    }
    static void readArchive(InputStream raw,File stage,String pdfHash,String dbHash)throws Exception{
        HashSet<String> seen=new HashSet<>();
        try(ZipInputStream zip=new ZipInputStream(new BufferedInputStream(raw))){
            ZipEntry entry;
            byte[] buffer=new byte[65536];
            while((entry=zip.getNextEntry())!=null){
                String name=entry.getName();
                boolean pdf="original.pdf".equals(name);
                if((!pdf&&!"study.db".equals(name))||entry.isDirectory()||!seen.add(name))
                    throw new IOException("Choose the CMDT 2026 Slashview ZIP.");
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
                if(!(pdf?pdfHash:dbHash).equals(actual))throw new IOException("This study file does not match the reviewed 2026 edition.");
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
        new File(dir,"study.db").delete();new File(dir,"original.pdf").delete();dir.delete();
    }
    static SQLiteDatabase open(File dir){
        return SQLiteDatabase.openDatabase(new File(dir,"study.db").getPath(),null,
                SQLiteDatabase.OPEN_READONLY|SQLiteDatabase.NO_LOCALIZED_COLLATORS);
    }
    static String expression(String input){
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
        return original.equals(alternate)||alternate.isEmpty()?original:"("+original+") OR ("+alternate+")";
    }
    private static String terms(String text){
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
