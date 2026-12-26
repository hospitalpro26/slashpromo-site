package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.Arrays;

public final class UpdateActivity extends Activity {
    static final class InvalidUpdate extends IOException { InvalidUpdate(String message){super(message);} }
    private static final String PREFIX="https://github.com/hospitalpro26/slashpromo-site/releases/download/";
    private static final java.util.concurrent.atomic.AtomicBoolean downloading=new java.util.concurrent.atomic.AtomicBoolean();
    // Main-thread ownership. A screen recreation reattaches without starting another request.
    private static volatile VisibleUpdate visible;

    private static boolean visibleRunning() {
        VisibleUpdate session = visible;
        return session != null && !session.finished;
    }
    private final Handler refresh=new Handler(Looper.getMainLooper());
    private boolean activeScreen;
    private boolean watching;

    private boolean transferExists() {
        return visible != null || downloading.get() || StudyTransfer.pending(this, StudyTransfer.Kind.UPDATE, "");
    }

    private void watchDownload() {
        watching = true;
        busy = true;
        download.setText("Download in progress");
        download.setEnabled(false);
        refresh.removeCallbacks(refreshDownload);
        refresh.post(refreshDownload);
    }

    private final Runnable refreshDownload = new Runnable() {
        @Override public void run() {
            if (!activeScreen || isDestroyed() || isFinishing()) return;
            VisibleUpdate session = visible;
            if (session != null) {
                if (session.finished) {
                    visible = null;
                    watching = false;
                    busy = false;
                    if (session.verified && savedApk(UpdateActivity.this).isFile()) {
                        ready(savedApk(UpdateActivity.this));
                    } else {
                        digest = session.digest;
                        remoteCode = session.version;
                        url = PREFIX + "android-" + remoteCode + "/slashpromo-release.apk";
                        boolean partial = partFile(UpdateActivity.this, remoteCode, digest).length() > 0;
                        download.setText(partial ? "Resume download" : "Retry download");
                        String problem = session.failure == null ? "Download unavailable" : safeError(session.failure);
                        show(problem + (partial ? ". Download progress saved." : "."), true);
                    }
                    return;
                }
                status.setText(session.message);
            } else if (transferExists()) {
                String detail = StudyTransfer.status(UpdateActivity.this, StudyTransfer.Kind.UPDATE, "");
                status.setText(detail.startsWith("Paused") ? "Finishing the previous transfer…" : detail);
            } else {
                watching = false;
                busy = false;
                check();
                return;
            }
            refresh.postDelayed(this, 500);
        }
    };

    private static File partFile(Context context, long version, String digest) {
        return new File(context.getFilesDir(), "updates/" + version + "-"
                + digest.toLowerCase(java.util.Locale.ROOT) + ".part");
    }
    static File savedApk(Context context){return new File(context.getFilesDir(),"updates/slashpromo-release.apk");}
    static SharedPreferences saved(Context context){return context.getSharedPreferences("verified_update",MODE_PRIVATE);}
    static void verify(Context context,File apk,String expected,long version)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");try(InputStream in=new FileInputStream(apk)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)sha.update(b,0,n);}
        StringBuilder hex=new StringBuilder();for(byte b:sha.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
        if(!hex.toString().equalsIgnoreCase(expected))throw new IOException("Checksum mismatch");
        PackageManager pm=context.getPackageManager();PackageInfo current=pm.getPackageInfo(context.getPackageName(),flags()),next=pm.getPackageArchiveInfo(apk.getPath(),flags());
        if(next==null)throw new IOException("APK metadata unreadable");
        if(!context.getPackageName().equals(next.packageName))throw new IOException("Package name mismatch");
        if(code(next)!=version||code(next)<=code(current))throw new IOException("Version mismatch");
        if(!Arrays.equals(signers(current),signers(next)))throw new IOException("Signing certificate mismatch");
    }
    private void ready(File apk){pendingInstall=apk;busy=false;download.setText("Install downloaded update");download.setEnabled(true);status.setText("Update downloaded and verified. Ready to install. Your download stays saved when you leave this screen.");}
    private TextView status; private Button download; private String url,digest; private long remoteCode; private boolean busy; private File pendingInstall; private boolean awaitingPermission;
    static long code(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.getLongVersionCode():p.versionCode;}
    static int flags(){return Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;}
    static android.content.pm.Signature[] signers(PackageInfo p){return Build.VERSION.SDK_INT>=28?p.signingInfo.getApkContentsSigners():p.signatures;}
    static HttpURLConnection connect(String address,boolean releaseAsset)throws Exception{
        return connect(address,releaseAsset,0);
    }
    static HttpURLConnection connect(String address,boolean releaseAsset,long offset)throws Exception{
        for(int i=0;i<6;i++){
            URL u=new URL(address);String host=u.getHost();
            if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||u.getPort()!=-1||
               !(releaseAsset?host.equals("github.com")||host.equals("release-assets.githubusercontent.com")||host.equals("objects.githubusercontent.com"):host.equals("api.github.com")))throw new IOException("Untrusted update address");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","Slashview-Android");
            c.setUseCaches(false);c.setRequestProperty("Cache-Control","no-cache");
            c.setRequestProperty("Accept-Encoding","identity");
            if(offset>0)c.setRequestProperty("Range","bytes="+offset+"-");
            int rc;
            try { rc=c.getResponseCode(); }
            catch (IOException unavailable) { c.disconnect(); throw unavailable; }
            if(rc>=300&&rc<400){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("Missing redirect");address=new URL(u,next).toString();continue;}
            if(rc!=200 && !(offset>0&&(rc==206||rc==416))){c.disconnect();throw new IOException("HTTP "+rc);}return c;
        }throw new IOException("Too many redirects");
    }
    static JSONObject latest()throws Exception{
        return ReleaseFeed.latest(UpdateActivity::readRelease);
    }
    static JSONObject latest(long installedVersion) throws Exception {
        return installedVersion > 0 ? ReleaseFeed.latest(UpdateActivity::readRelease, installedVersion) : latest();
    }
    private static JSONObject readRelease(String address)throws Exception{
        HttpURLConnection c=connect(address,ReleaseFeed.ASSET.equals(address));
        try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[4096];int n;
            while((n=in.read(b))!=-1){if(out.size()+n>1000000)throw new IOException("Response too large");out.write(b,0,n);}
            return new JSONObject(out.toString("UTF-8"));
        }finally{c.disconnect();}
    }
    static long releaseCode(JSONObject j)throws Exception{String tag=j.getString("tag_name");if(!tag.matches("android-[0-9]+"))throw new IOException("Unknown release tag");return Long.parseLong(tag.substring(8));}
    static boolean hasNewerVerifiedRelease(long currentVersion) throws Exception {
        JSONObject release = latest(currentVersion);
        if (release.optBoolean("draft") || release.optBoolean("prerelease")
                || releaseCode(release) <= currentVersion) return false;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            if ("slashpromo-release.apk".equals(asset.optString("name"))
                    && "uploaded".equals(asset.optString("state"))
                    && asset.optString("digest").matches("sha256:[a-f0-9]{64}")) return true;
        }
        return false;
    }

    @Override public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(32,32,32,32);setContentView(l);l.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(32+insets.getSystemWindowInsetLeft(),32+insets.getSystemWindowInsetTop(),32+insets.getSystemWindowInsetRight(),32+insets.getSystemWindowInsetBottom());return insets;});l.requestApplyInsets();TextView title=new TextView(this);title.setText("Slashview • App updates");title.setTextSize(25);l.addView(title);status=new TextView(this);status.setTextSize(17);l.addView(status);addAutomaticUpdateSwitch(l);Button check=new Button(this);check.setText("Check for updates");check.setOnClickListener(v->check(true));l.addView(check);download=new Button(this);download.setText("Download verified update");download.setEnabled(false);download.setOnClickListener(v->{if(pendingInstall!=null)install(pendingInstall);else fetch();});l.addView(download);Button browser=new Button(this);browser.setText("Open official download in browser");browser.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/hospitalpro26/slashpromo-site/releases/latest")));}catch(Exception e){status.setText("No browser available. Open the official GitHub release page in Chrome.");}});l.addView(browser);Button home=new Button(this);home.setText("Back");home.setOnClickListener(v->finish());l.addView(home);check();}
    private void addAutomaticUpdateSwitch(LinearLayout layout) {
        Switch automatic = new Switch(this);
        automatic.setText("Automatically download app updates on Wi-Fi");
        automatic.setChecked(AutomaticUpdateService.enabled(this));
        automatic.setEnabled("com.slashpromo.app".equals(getPackageName()));
        automatic.setOnCheckedChangeListener((view, enabled) -> {
            if (!AutomaticUpdateService.configure(this, enabled)) {
                if (enabled) automatic.setChecked(false);
                Toast.makeText(this, "Could not schedule automatic updates.", Toast.LENGTH_LONG).show();
            } else if (enabled && Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 8403);
            }
        });
        layout.addView(automatic);
    }

    private void check(){check(false);}
    private void check(boolean forceCheck){if(transferExists()){watchDownload();return;}if(busy||awaitingPermission)return;pendingInstall=null;awaitingPermission=false;busy=true;download.setEnabled(false);status.setText("Checking official release…");new Thread(()->{try{
        File retained=savedApk(this);
        long savedVersion=0;
        if(retained.isFile()){
            try{
                long candidate=saved(this).getLong("code",0);
                verify(this,retained,saved(this).getString("digest",""),candidate);
                savedVersion=candidate;
                if(!forceCheck){runOnUiThread(()->{if(!isDestroyed())ready(retained);});return;}
            }catch(Exception invalid){retained.delete();saved(this).edit().clear().commit();}
        }
        runOnUiThread(()->download.setText("Download verified update"));
        PackageInfo installed=getPackageManager().getPackageInfo(getPackageName(),flags());
        String installedText="Installed: "+installed.versionName+" (Build "+code(installed)+")";
        url=null;digest=null;remoteCode=0;
        JSONObject j;
        try{
            // A saved APK is still installable offline. An explicit check must also
            // look for a newer release rather than repeatedly offering the saved one.
            j=latest(Math.max(savedVersion,code(installed)));
        }catch(Exception failure){
            if(savedVersion==0)throw failure;
            runOnUiThread(()->{
                if(!isDestroyed()){
                    ready(retained);
                    status.append("\nCould not check for a newer release. Your verified download is available.");
                }
            });
            return;
        }
        long version=releaseCode(j);
        if(savedVersion>0&&version<=savedVersion){
            runOnUiThread(()->{if(!isDestroyed())ready(retained);});
            return;
        }
        if(j.optBoolean("draft")||j.optBoolean("prerelease"))throw new IOException("No verified APK in release");
        if(!getPackageName().equals("com.slashpromo.app"))throw new IOException("Updates are for the signed production app only");
        if(version<=code(installed)){show(installedText+(version<code(installed)?"\nThe published feed is older than this installation. Check again later.":"\nYou are up to date."),false);return;}
        JSONArray assets=j.getJSONArray("assets");for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);if(!a.optString("name").equals("slashpromo-release.apk"))continue;
            String link=a.getString("browser_download_url"),hash=a.optString("digest");if(!link.equals(PREFIX+j.getString("tag_name")+"/slashpromo-release.apk")||!hash.matches("sha256:[a-fA-F0-9]{64}"))throw new IOException("Release integrity information unavailable");
            url=link;digest=hash.substring(7);remoteCode=version;
            String prior=StudyTransfer.status(this,StudyTransfer.Kind.UPDATE,"");
            boolean partial=partFile(this,version,digest).length()>0;
            if(partial)runOnUiThread(()->download.setText("Resume download"));
            String hint=partial?"\nPartially downloaded. Resume from the saved file.":
                    prior.startsWith("Download could not")?"\n"+prior:"";
            show(installedText+hint+"\nAvailable: "+j.optString("name",j.getString("tag_name"))+"\n"+j.optString("body",""),true);return;}
        throw new IOException("No verified APK in release");
    }catch(Exception e){show("Update check failed: "+safeError(e)+". Your library is unchanged.",false);}}).start();}
    private static String safeError(Exception e){String m=e.getMessage();if(e instanceof ReleaseFeed.Unavailable)return "Update sources temporarily unavailable. Use the official browser download below";if(e instanceof java.net.SocketTimeoutException)return "Connection timed out";if(e instanceof java.net.UnknownHostException)return "Network host unavailable";if(m!=null&&(m.matches("HTTP [0-9]{3}")||Arrays.asList("Untrusted update address","Missing redirect","Too many redirects","Response too large","Unknown release tag","Updates are for the signed production app only","Release integrity information unavailable","No verified APK in release","APK too large","Checksum mismatch","Package or certificate mismatch","APK metadata unreadable","Package name mismatch","Version mismatch","Signing certificate mismatch").contains(m)))return m;return "Network or package processing error";}
    private void show(String message,boolean enabled){runOnUiThread(()->{if(isDestroyed())return;busy=false;status.setText(message);download.setEnabled(enabled);});}
    private static boolean storeDownload(Context context, String url, String digest, long version,
                                         boolean automatic, java.util.function.IntConsumer progress) throws Exception {
        if (!downloading.compareAndSet(false, true)) return false;
        File part = partFile(context, version, digest);
        try {
            if (savedApk(context).isFile() && ((automatic && version <= saved(context).getLong("code", 0))
                    || (version == saved(context).getLong("code", 0)
                    && digest.equalsIgnoreCase(saved(context).getString("digest", ""))))) {
                try {
                    verify(context, savedApk(context), saved(context).getString("digest", ""),
                            saved(context).getLong("code", 0));
                    // The visible worker can finish just as a background handoff is scheduled.
                    return !automatic;
                } catch (Exception invalid) {
                    // A verified replacement is written below.
                }
            }
            File directory = part.getParentFile();
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create update directory");
            long offset=part.length();
            if(offset>150L*1024*1024){part.delete();offset=0;}
            HttpURLConnection connection=connect(url,true,offset);
            if(connection.getResponseCode()==416){
                connection.disconnect();
                try {verify(context,part,digest,version);}
                catch(Exception incomplete){part.delete();throw new IOException("Partial update needs a fresh download",incomplete);}
                connection=null;
            }
            if(connection!=null){
                try {
                    boolean resume=connection.getResponseCode()==206;
                    if(resume && !validRange(connection.getHeaderField("Content-Range"),offset)){
                        part.delete();throw new IOException("Invalid update range");
                    }
                    long length=connection.getContentLengthLong();
                    try(InputStream input=connection.getInputStream()){
                        copyApk(input,part,resume,length,()->!Thread.currentThread().isInterrupted()
                                && (!automatic||AutomaticUpdateService.enabled(context)&&AutomaticUpdateService.onWifi(context)),progress);
                    }
                }finally{connection.disconnect();}
            }
            if (progress != null) progress.accept(-1);
            try{verify(context, part, digest, version);}
            catch(Exception invalid){part.delete();throw new InvalidUpdate(safeError(invalid));}
            if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
            if (automatic && (Thread.currentThread().isInterrupted() || !AutomaticUpdateService.enabled(context)))
                return false;
            if (!saved(context).edit().putString("digest", digest).putLong("code", version).commit())
                throw new IOException("Could not save update metadata");
            if (!part.renameTo(savedApk(context))) throw new IOException("Could not save update");
            return true;
        } finally {
            downloading.set(false);
        }
    }

    static boolean validRange(String value,long offset){
        if(value==null)return false;
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("bytes ([0-9]+)-([0-9]+)/([0-9]+)").matcher(value);
        if(!m.matches())return false;
        try{
            long end=Long.parseLong(m.group(2)),size=Long.parseLong(m.group(3));
            return offset==Long.parseLong(m.group(1)) && end>=offset && end==size-1 && size<=150L*1024*1024;
        }catch(NumberFormatException invalid){return false;}
    }
    static void copyApk(InputStream input,File part,boolean append,long length,
                        java.util.function.BooleanSupplier active,java.util.function.IntConsumer progress)throws IOException{
        long count=append?part.length():0,total=length>=0?count+length:-1;
        try(OutputStream output=new FileOutputStream(part,append)){
            byte[] buffer=new byte[65536];int last=-1;
            for(int n;(n=input.read(buffer))!=-1;){
                if(!active.getAsBoolean())throw new InterruptedIOException();
                count+=n;
                if(count>150L*1024*1024)throw new InvalidUpdate("APK too large");
                output.write(buffer,0,n);
                int percent=total>0?(int)Math.min(100,count*100/total):-1;
                if(progress!=null&&percent>=0&&percent!=last)progress.accept(percent);
                last=percent;
            }
            if(total>=0&&count!=total)throw new EOFException();
        }catch(InvalidUpdate invalid){part.delete();throw invalid;}
    }

    static boolean downloadAutomatically(Context context) throws Exception {
        if (!"com.slashpromo.app".equals(context.getPackageName())||visibleRunning()||StudyTransfer.pending(context,StudyTransfer.Kind.UPDATE,"")) return false;
        PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), flags());
        JSONObject release = latest(code(installed));
        long version = releaseCode(release);
        if (release.optBoolean("draft") || release.optBoolean("prerelease") || version <= code(installed))
            return false;
        String url = PREFIX + release.getString("tag_name") + "/slashpromo-release.apk";
        JSONArray assets = release.getJSONArray("assets");
        for (int index = 0; index < assets.length(); index++) {
            JSONObject asset = assets.getJSONObject(index);
            String hash = asset.optString("digest");
            if ("slashpromo-release.apk".equals(asset.optString("name"))
                    && "uploaded".equals(asset.optString("state"))
                    && url.equals(asset.optString("browser_download_url"))
                    && hash.matches("sha256:[a-fA-F0-9]{64}"))
                return storeDownload(context, url, hash.substring(7), version, true, null);
        }
        return false;
    }

    private void fetch() {
        if (busy || awaitingPermission || url == null) return;
        if (transferExists()) { watchDownload(); return; }
        pendingInstall = null;
        Context app = getApplicationContext();
        long version = remoteCode;
        String expected = digest;
        visible = new VisibleUpdate(version, expected,
                progress -> manualDownload(app, version, expected, progress), Thread::sleep);
        visible.start();
        watchDownload();
    }

    // While this screen is open a manual update does not depend on a background job.
    // Only give up the current connection once Android has accepted the handoff.
    private void continueInBackground() {
        VisibleUpdate session = visible;
        if (session == null || session.finished || session.verifying || isChangingConfigurations()) return;
        PersistableBundle metadata = new PersistableBundle();
        metadata.putLong("version", session.version);
        metadata.putString("digest", session.digest);
        try {
            if (StudyTransfer.enqueue(this, StudyTransfer.Kind.UPDATE, "", metadata)) {
                session.handOff();
                visible = null;
            }
        } catch (IllegalStateException | SecurityException unavailable) {
            // If Android declines a background job, keep the in-process download alive.
        }
    }

    // The old reader may still be closing a socket when Android starts the job.
    static synchronized boolean manualDownload(Context context,long version,String digest,java.util.function.IntConsumer progress)throws Exception{
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
        if(!"com.slashpromo.app".equals(context.getPackageName())||version<=0||digest==null||
                !digest.matches("[a-fA-F0-9]{64}"))throw new InvalidUpdate("Invalid release information");
        return storeDownload(context,PREFIX+"android-"+version+"/slashpromo-release.apk",digest,version,false,progress);
    }
    private void install(File apk){if(busy)return;busy=true;download.setEnabled(false);status.setText("Verifying saved update…");new Thread(()->{try{verify(this,apk,saved(this).getString("digest",""),saved(this).getLong("code",0));runOnUiThread(()->{busy=false;if(!isDestroyed()&&!isFinishing())launchInstaller(apk);});}catch(Exception e){show("Saved update could not be verified. Check for updates to download again.",false);}}).start();}
    private void launchInstaller(File apk){try{if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){pendingInstall=apk;awaitingPermission=true;status.setText("Allow Slashview to install updates in Android settings. Installation will resume when you return.");download.setEnabled(false);startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));return;}
        pendingInstall=apk;awaitingPermission=false;Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(Uri.parse("content://"+getPackageName()+".updates/slashpromo-release.apk"),"application/vnd.android.package-archive");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);download.setEnabled(true);
    }catch(Exception e){pendingInstall=apk;awaitingPermission=false;show("Android installer unavailable. Use the official browser download if needed.",true);}}
    @Override protected void onResume(){super.onResume();activeScreen=true;
        if(awaitingPermission){awaitingPermission=false;File apk=pendingInstall;if(apk!=null&&apk.isFile()){if(Build.VERSION.SDK_INT<26||getPackageManager().canRequestPackageInstalls())install(apk);else ready(apk);}return;}
        if(watching || transferExists()) watchDownload(); else if(!busy)check();
    }
    @Override protected void onPause(){activeScreen=false;refresh.removeCallbacks(refreshDownload);continueInBackground();super.onPause();}
}
