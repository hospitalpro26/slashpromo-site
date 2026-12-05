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
    private static final String PREFIX="https://github.com/hospitalpro26/slashpromo-site/releases/download/";
    private static final java.util.concurrent.atomic.AtomicBoolean downloading=new java.util.concurrent.atomic.AtomicBoolean();
    private final Handler refresh=new Handler(Looper.getMainLooper());
    private final Runnable refreshDownload=new Runnable(){public void run(){if(isDestroyed()||isFinishing())return;if(downloading.get()){status.setText("Downloading update in background…");download.setEnabled(false);refresh.postDelayed(this,1000);}else{busy=false;check();}}};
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
        for(int i=0;i<6;i++){
            URL u=new URL(address);String host=u.getHost();
            if(!"https".equals(u.getProtocol())||u.getUserInfo()!=null||u.getPort()!=-1||
               !(releaseAsset?host.equals("github.com")||host.equals("release-assets.githubusercontent.com")||host.equals("objects.githubusercontent.com"):host.equals("api.github.com")))throw new IOException("Untrusted update address");
            HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(12000);c.setReadTimeout(20000);c.setRequestProperty("User-Agent","Slashview-Android");
            c.setUseCaches(false);c.setRequestProperty("Cache-Control","no-cache");
            int rc=c.getResponseCode();if(rc>=300&&rc<400){String next=c.getHeaderField("Location");c.disconnect();if(next==null)throw new IOException("Missing redirect");address=new URL(u,next).toString();continue;}
            if(rc!=200){c.disconnect();throw new IOException("HTTP "+rc);}return c;
        }throw new IOException("Too many redirects");
    }
    static JSONObject latest()throws Exception{
        return ReleaseFeed.latest(UpdateActivity::readRelease);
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
        JSONObject release = latest();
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

    @Override public void onCreate(Bundle b){super.onCreate(b);LinearLayout l=new LinearLayout(this);l.setOrientation(1);l.setPadding(32,32,32,32);setContentView(l);l.setOnApplyWindowInsetsListener((view,insets)->{view.setPadding(32+insets.getSystemWindowInsetLeft(),32+insets.getSystemWindowInsetTop(),32+insets.getSystemWindowInsetRight(),32+insets.getSystemWindowInsetBottom());return insets;});l.requestApplyInsets();TextView title=new TextView(this);title.setText("Slashview • App updates");title.setTextSize(25);l.addView(title);status=new TextView(this);status.setTextSize(17);l.addView(status);addAutomaticUpdateSwitch(l);Button check=new Button(this);check.setText("Check for updates");check.setOnClickListener(v->check());l.addView(check);download=new Button(this);download.setText("Download verified update");download.setEnabled(false);download.setOnClickListener(v->{if(pendingInstall!=null)install(pendingInstall);else fetch();});l.addView(download);Button browser=new Button(this);browser.setText("Open official download in browser");browser.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/hospitalpro26/slashpromo-site/releases/latest")));}catch(Exception e){status.setText("No browser available. Open the official GitHub release page in Chrome.");}});l.addView(browser);Button home=new Button(this);home.setText("Back");home.setOnClickListener(v->finish());l.addView(home);check();}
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

    private void check(){if(downloading.get()){refresh.removeCallbacks(refreshDownload);refresh.post(refreshDownload);return;}if(busy||awaitingPermission)return;pendingInstall=null;awaitingPermission=false;busy=true;download.setEnabled(false);status.setText("Checking official release…");new Thread(()->{try{
        File retained=savedApk(this);if(retained.isFile()){
            try{verify(this,retained,saved(this).getString("digest",""),saved(this).getLong("code",0));runOnUiThread(()->{if(!isDestroyed())ready(retained);});return;}
            catch(Exception invalid){retained.delete();saved(this).edit().clear().commit();}
        }
        runOnUiThread(()->download.setText("Download verified update"));
        PackageInfo installed=getPackageManager().getPackageInfo(getPackageName(),flags());JSONObject j=latest();long version=releaseCode(j);String installedText="Installed: "+installed.versionName;url=null;digest=null;remoteCode=0;
        if(j.optBoolean("draft")||j.optBoolean("prerelease"))throw new IOException("No verified APK in release");
        if(!getPackageName().equals("com.slashpromo.app"))throw new IOException("Updates are for the signed production app only");
        if(version<=code(installed)){show(installedText+"\nYou are up to date.",false);return;}
        JSONArray assets=j.getJSONArray("assets");for(int i=0;i<assets.length();i++){JSONObject a=assets.getJSONObject(i);if(!a.optString("name").equals("slashpromo-release.apk"))continue;
            String link=a.getString("browser_download_url"),hash=a.optString("digest");if(!link.equals(PREFIX+j.getString("tag_name")+"/slashpromo-release.apk")||!hash.matches("sha256:[a-fA-F0-9]{64}"))throw new IOException("Release integrity information unavailable");
            url=link;digest=hash.substring(7);remoteCode=version;show(installedText+"\nAvailable: "+j.optString("name",j.getString("tag_name"))+"\n"+j.optString("body",""),true);return;}
        throw new IOException("No verified APK in release");
    }catch(Exception e){show("Update check failed: "+safeError(e)+". Your library is unchanged.",false);}}).start();}
    private static String safeError(Exception e){String m=e.getMessage();if(e instanceof ReleaseFeed.Unavailable)return "Update sources temporarily unavailable. Use the official browser download below";if(e instanceof java.net.SocketTimeoutException)return "Connection timed out";if(e instanceof java.net.UnknownHostException)return "Network host unavailable";if(m!=null&&(m.matches("HTTP [0-9]{3}")||Arrays.asList("Untrusted update address","Missing redirect","Too many redirects","Response too large","Unknown release tag","Updates are for the signed production app only","Release integrity information unavailable","No verified APK in release","APK too large","Checksum mismatch","Package or certificate mismatch","APK metadata unreadable","Package name mismatch","Version mismatch","Signing certificate mismatch").contains(m)))return m;return "Network or package processing error";}
    private void show(String message,boolean enabled){runOnUiThread(()->{if(isDestroyed())return;busy=false;status.setText(message);download.setEnabled(enabled);});}
    private static boolean storeDownload(Context context, String url, String digest, long version,
                                         boolean automatic, java.util.function.IntConsumer progress) throws Exception {
        if (!downloading.compareAndSet(false, true)) return false;
        File part = new File(context.getFilesDir(), "updates/slashpromo-release.apk.part");
        try {
            if (automatic && savedApk(context).isFile()) {
                try {
                    verify(context, savedApk(context), saved(context).getString("digest", ""),
                            saved(context).getLong("code", 0));
                    return false;
                } catch (Exception invalid) {
                    // A verified replacement is written below.
                }
            }
            File directory = part.getParentFile();
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create update directory");
            HttpURLConnection connection = connect(url, true);
            try (InputStream input = connection.getInputStream(); OutputStream output = new FileOutputStream(part)) {
                byte[] buffer = new byte[65536];
                long count = 0;
                long total = connection.getContentLengthLong();
                int last = -1;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    if (automatic && (Thread.currentThread().isInterrupted()
                            || !AutomaticUpdateService.enabled(context) || !AutomaticUpdateService.onWifi(context)))
                        throw new java.io.InterruptedIOException("Automatic download paused");
                    count += read;
                    if (count > 150L * 1024 * 1024) throw new IOException("APK too large");
                    output.write(buffer, 0, read);
                    int percent = total > 0 ? (int) Math.min(100, count * 100 / total) : -1;
                    if (progress != null && percent >= 0 && percent != last) progress.accept(percent);
                    last = percent;
                }
            } finally {
                connection.disconnect();
            }
            if (progress != null) progress.accept(-1);
            verify(context, part, digest, version);
            if (automatic && (Thread.currentThread().isInterrupted() || !AutomaticUpdateService.enabled(context)))
                return false;
            if (!saved(context).edit().putString("digest", digest).putLong("code", version).commit())
                throw new IOException("Could not save update metadata");
            if (!part.renameTo(savedApk(context))) throw new IOException("Could not save update");
            return true;
        } finally {
            part.delete();
            downloading.set(false);
        }
    }

    static boolean downloadAutomatically(Context context) throws Exception {
        if (!"com.slashpromo.app".equals(context.getPackageName())) return false;
        PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), flags());
        JSONObject release = latest();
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
        pendingInstall = null;
        busy = true;
        download.setEnabled(false);
        status.setText("Downloading and verifying update…");
        String address = url;
        String expectedDigest = digest;
        long version = remoteCode;
        new Thread(() -> {
            try {
                boolean stored = storeDownload(getApplicationContext(), address, expectedDigest, version, false,
                        percent -> runOnUiThread(() -> {
                            if (!isDestroyed() && !isFinishing()) status.setText(percent < 0
                                    ? "Verifying APK integrity and signature…" : "Downloading update: " + percent + "%");
                        }));
                if (stored) {
                    runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) ready(savedApk(this)); });
                } else {
                    runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) refresh.post(refreshDownload); });
                }
            } catch (Exception error) {
                show("Update failed: " + safeError(error) + ". Nothing installed.", true);
            }
        }, "Slashview manual update").start();
    }
    private void install(File apk){if(busy)return;busy=true;download.setEnabled(false);status.setText("Verifying saved update…");new Thread(()->{try{verify(this,apk,saved(this).getString("digest",""),saved(this).getLong("code",0));runOnUiThread(()->{busy=false;if(!isDestroyed()&&!isFinishing())launchInstaller(apk);});}catch(Exception e){show("Saved update could not be verified. Check for updates to download again.",false);}}).start();}
    private void launchInstaller(File apk){try{if(Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){pendingInstall=apk;awaitingPermission=true;status.setText("Allow Slashview to install updates in Android settings. Installation will resume when you return.");download.setEnabled(false);startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));return;}
        pendingInstall=apk;awaitingPermission=false;Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(Uri.parse("content://"+getPackageName()+".updates/slashpromo-release.apk"),"application/vnd.android.package-archive");i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(i);download.setEnabled(true);
    }catch(Exception e){pendingInstall=apk;awaitingPermission=false;show("Android installer unavailable. Use the official browser download if needed.",true);}}
    @Override protected void onResume(){super.onResume();
        if(awaitingPermission){awaitingPermission=false;File apk=pendingInstall;if(apk!=null&&apk.isFile()){if(Build.VERSION.SDK_INT<26||getPackageManager().canRequestPackageInstalls())install(apk);else ready(apk);}return;}
        if(downloading.get()){refresh.removeCallbacks(refreshDownload);refresh.post(refreshDownload);}else if(!busy)check();
    }
    @Override protected void onPause(){refresh.removeCallbacks(refreshDownload);super.onPause();}
}
