package com.slashpromo.app;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.net.ssl.HttpsURLConnection;

/** No query, authorization, member ID or book is accepted by the weights downloader. */
final class DavidsonModel {
    static final long SIZE = 546660344L;
    static final String HASH = "e608953f169aeb1bd7b9155fec2559825e08453fc209b84eda3a781ed0452fd2";
    private static final String URL_TEXT = "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/"
            +"Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task";
    private DavidsonModel() {}
    static File weights(Context c) { return new File(c.getNoBackupFilesDir(),"study-qwen25-v1.task"); }
    static File partial(Context c) { return new File(c.getNoBackupFilesDir(),"study-qwen25-v1.part"); }
    static boolean installed(Context c) { return weights(c).length()==SIZE; }
    static boolean compatible(Context c) {
        ActivityManager am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        if(am==null||am.isLowRamDevice()||Build.VERSION.SDK_INT<26||!android.os.Process.is64Bit())return false;
        return Build.SUPPORTED_ABIS.length>0&&Build.SUPPORTED_ABIS[0].equals("arm64-v8a");
    }
    static boolean enoughMemory(Context c) {
        ActivityManager am=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        am.getMemoryInfo(info);
        return !info.lowMemory && info.availMem-info.threshold>1600000000L;
    }
    static synchronized boolean remove(Context c) {
        File w=weights(c), p=partial(c);
        return (!w.exists()||w.delete())&&(!p.exists()||p.delete());
    }
    static boolean permitted(URL url) {
        String host=url.getHost().toLowerCase(Locale.ROOT);
        return "https".equals(url.getProtocol()) && url.getUserInfo()==null
                && (url.getPort()==-1||url.getPort()==443)
                && (host.equals("huggingface.co")||host.endsWith(".huggingface.co")||host.endsWith(".hf.co"));
    }
    private static HttpsURLConnection connect(long offset) throws IOException {
        URL url=new URL(URL_TEXT);
        for(int i=0;i<6&&permitted(url);i++) {
            HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);c.setReadTimeout(25000);c.setUseCaches(false);
            c.setRequestProperty("Accept-Encoding","identity");
            if(offset>0)c.setRequestProperty("Range","bytes="+offset+"-");
            try {
                int code=c.getResponseCode();
                if(code==200||code==206)return c;
                if(code!=301&&code!=302&&code!=303&&code!=307&&code!=308)throw new IOException();
                String location=c.getHeaderField("Location");
                if(location==null)throw new IOException();
                url=new URL(url,location);
            } catch(IOException|RuntimeException e) {c.disconnect();throw e;}
            c.disconnect();
        }
        throw new IOException();
    }
    static void active(BooleanSupplier live) {
        if(Thread.currentThread().isInterrupted()||!live.getAsBoolean())throw new CancellationException();
    }
    static boolean verify(File file,long bytes,String digest,BooleanSupplier live) throws Exception {
        if(file.length()!=bytes)return false;
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] b=new byte[131072];
        try(InputStream in=new FileInputStream(file)){
            long total=0;
            for(int n;(n=in.read(b))!=-1;){
                if(total%4194304==0)active(live);
                total+=n;sha.update(b,0,n);
            }
            if(total!=bytes)return false;
        }
        StringBuilder value=new StringBuilder();
        for(byte v:sha.digest())value.append(String.format(Locale.ROOT,"%02x",v&255));
        return digest.equals(value.toString());
    }
    static synchronized void download(Context c,BooleanSupplier live,IntConsumer progress)throws Exception {
        active(live);
        if(installed(c))return;
        File part=partial(c);
        long offset=part.length();
        if(offset>SIZE){if(!part.delete())throw new IOException();offset=0;}
        if(offset<SIZE){
            HttpsURLConnection connection=connect(offset);
            try {
                if(connection.getResponseCode()==200) offset=0;
                else if(!("bytes "+offset+"-"+(SIZE-1)+"/"+SIZE).equals(connection.getHeaderField("Content-Range")))throw new IOException();
                if(c.getNoBackupFilesDir().getUsableSpace()<SIZE-offset+150000000L)throw new IOException();
                long len=connection.getContentLengthLong();
                if(len>0&&len!=SIZE-offset)throw new IOException();
                active(live);
                try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(part,offset>0)){
                    byte[] b=new byte[131072];int percent=-1;
                    for(int n;(n=in.read(b))!=-1;){
                        if(Thread.currentThread().isInterrupted())throw new CancellationException();
                        if(offset+n>SIZE)throw new IOException();
                        out.write(b,0,n);offset+=n;
                        int next=(int)(offset*100/SIZE);
                        if(next!=percent){active(live);progress.accept(next);percent=next;}
                    }
                    out.getFD().sync();
                }
            } finally {connection.disconnect();}
        }
        active(live);
        if(part.length()!=SIZE)throw new IOException();
        if(!verify(part,SIZE,HASH,live)){part.delete();throw new IOException();}
        active(live);
        if(!part.renameTo(weights(c)))throw new IOException();
    }
}
