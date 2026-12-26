package com.slashpromo.app;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.text.InputFilter;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Edition-specific navigation over the privately installed index and original print. */
public final class DavidsonActivity extends BookApprovalActivity {
    private static final int PICK=415, LIMIT=35;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ArrayList<Bundle> history=new ArrayList<>();
    private Bundle view=route("home",0);
    private String account="", picker="", incomingQuery="";
    private Uri pending;
    private SQLiteDatabase db;
    private volatile int searchVersion;
    private DavidsonEndocrinology.Catalog endocrine,cardiology;
    private final ArrayList<DavidsonEndocrinology.Answer> endocrineAnswers=new ArrayList<>();
    // Text preparation must not hold up searches, approval checks or original-page navigation.
    final ThreadPoolExecutor endocrineWorker=new ThreadPoolExecutor(1,1,0L,TimeUnit.MILLISECONDS,new LinkedBlockingQueue<>());
    private Future<?> endocrineLoad;
    private Runnable textTimeout;

    private static Bundle route(String screen,int id){
        Bundle b=new Bundle();b.putString("screen",screen);b.putInt("id",id);return b;
    }
    @Override BookEdition book(){return BookEdition.DAVIDSON;}
    @Override boolean hasInstalledBook(String id){
        return id!=null && id.matches("[a-f0-9]{32}") && DavidsonOfflineState.isInstalled(DavidsonBook.directory(this,id));
    }
    @Override boolean showOfflineNotice(){return "home".equals(view.getString("screen"));}
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(getApplicationContext());
        if(saved==null)incomingQuery=getIntent().getStringExtra("query");
        else {
            incomingQuery=saved.getString("incomingQuery","");
            Bundle v=saved.getBundle("view");if(v!=null)view=v;
            ArrayList<Bundle> stack=saved.getParcelableArrayList("history");if(stack!=null)history.addAll(stack);
            account=saved.getString("account","");picker=saved.getString("picker","");pending=saved.getParcelable("pending");
        }
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putBundle("view",view);b.putParcelableArrayList("history",history);
        b.putString("incomingQuery",incomingQuery);b.putString("account",account);b.putString("picker",picker);b.putParcelable("pending",pending);
    }
    @Override void screen(String title){searchVersion++;handler.removeCallbacksAndMessages(null);super.screen(title);}
    @Override void clearContent(){
        cancelEndocrineLoad();
        super.clearContent();
        for(DavidsonEndocrinology.Answer answer:endocrineAnswers)answer.discard();
        endocrineAnswers.clear();
    }
    @Override protected void onStop(){searchVersion++;handler.removeCallbacksAndMessages(null);super.onStop();}
    @Override protected void onDestroy(){endocrineWorker.shutdownNow();if(db!=null)db.close();super.onDestroy();}
    private void cancelEndocrineLoad(){
        if(textTimeout!=null){handler.removeCallbacks(textTimeout);textTimeout=null;}
        if(endocrineLoad!=null){endocrineLoad.cancel(true);endocrineLoad=null;}
        endocrineWorker.purge();
    }
    @Override void clearBook(){
        if(db!=null){db.close();db=null;}
        account=picker="";pending=null;history.clear();view=route("home",0);
    }
    @Override void transferReady(StudyTransfer.Kind kind){
        if(kind==StudyTransfer.Kind.DAVIDSON && db!=null){db.close();db=null;}
    }
    @Override void approved(String id,String token){
        if (!requireExamAccess()) return;
        if(!id.equals(account)){clearBook();account=id;}
        if(!id.equals(picker)){pending=null;picker="";}
        if(pending!=null){installLocal(pending);return;}
        if(!DavidsonOfflineState.isInstalled(directory())){
            if(db!=null){db.close();db=null;}
        }else if(db==null){
            try{db=CmdtBook.open(directory());}catch(Exception e){db=null;}
        }
        // A page number is only a navigation request. Resolve it after the
        // reader verifies both the current section and the same installed account.
        Intent intent=getIntent();
        if(intent!=null && intent.hasExtra(DavidsonEvidence.CITATION)){
            int page=intent.getIntExtra(DavidsonEvidence.CITATION,0);
            String owner=intent.getStringExtra(DavidsonEvidence.OWNER);
            intent.removeExtra(DavidsonEvidence.CITATION);
            intent.removeExtra(DavidsonEvidence.OWNER);
            if(db!=null && id.equals(owner) && page>=1 && page<=DavidsonBook.PAGES){
                openPage(page,0,0,"");return;
            }
        }
        if(db!=null && incomingQuery!=null && !incomingQuery.trim().isEmpty()){
            String q=incomingQuery;incomingQuery="";
            Bundle b=route("search",0);b.putString("q",q.substring(0,Math.min(120,q.length())));go(b);return;
        }
        render();
    }
    private File directory(){return DavidsonBook.directory(this,account);}
    private void choose(){
        if (!requireExamAccess()) return;
        picker=account;
        Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(i,PICK);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=PICK)return;
        pending=result==RESULT_OK&&data!=null?data.getData():null;
        if(pending==null)picker="";else if(foreground)refresh();
    }
    private void installLocal(Uri uri){
        if (!requireExamAccess()) return;
        screen("Import Davidson’s");message("Checking the original pages and search index…");
        File dest=directory();int version=generation;
        worker.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                if(in==null)throw new java.io.IOException("Cannot open the selected file.");
                File stage=DavidsonBook.extract(in,dest);
                runOnUiThread(()->{
                    try{
                        if(!canRead(version))return;
                        pending=null;picker="";
                        if(db!=null){db.close();db=null;}
                        DavidsonBook.install(stage,dest);db=CmdtBook.open(dest);render();
                    }catch(Exception e){message("Import failed. Choose the Davidson’s 24th edition study ZIP.");}
                    finally{CmdtBook.discard(stage);}
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(version)){pending=null;picker="";render();message("Choose the Davidson’s 24th edition Slashview ZIP.");}});}
        });
    }
    private ArrayList<String[]> rows(String sql,String...args){return CmdtBook.rows(db,sql,args);}
    private void go(Bundle next){
        if (!requireExamAccess()) return;if(history.size()>=32)history.remove(0);history.add(new Bundle(view));view=next;render();}
    @Override public void onBackPressed(){
        if (!ExamAccess.approved(this)) { super.onBackPressed(); return; }
        if(approvedSession.isEmpty()||history.isEmpty()){super.onBackPressed();return;}
        view=history.remove(history.size()-1);render();
    }
    private void heading(String title){
        screen(title);ShortCaseLibraryUi.toolbar(this,history.isEmpty()?"Exam":"Back","",0,null);
        ShortCaseLibraryUi.title(body,title,24);
    }
    private void link(LinearLayout parent,String title,String subtitle,Runnable action){
        ShortCaseLibraryUi.row(parent,title,subtitle,0,0,"",action);
    }
    private void render(){
        if (!requireExamAccess()) return;
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){refresh();return;}
        if("downloads".equals(view.getString("screen"))){downloads();return;}
        String destination=view.getString("screen", "home");
        if("endo".equals(destination)||"cardio".equals(destination)
                ||"chapter".equals(destination)&&(view.getInt("id")==16||view.getInt("id")==20)){endocrinology();return;}
        if("endo-group".equals(destination)||"cardio-group".equals(destination)){endocrineGroup();return;}
        if("endo-topic".equals(destination)||"cardio-topic".equals(destination)){endocrineTopic();return;}
        if(db==null){
            heading(book().title);LinearLayout card=OwnerUi.card(body);
            OwnerUi.text(card,"Principles and Practice of Medicine · 24th edition",20,OwnerUi.INK,true);
            OwnerUi.text(card,"Download once to browse 35 chapters, search topics and page text, and read offline.",16,OwnerUi.MUTED,false);
            offlineStatus(card);
            OwnerUi.button(card,"Download for offline · "+downloadMegabytes()+" MB",true,this::downloadDavidson);
            OwnerUi.button(card,"Downloads & offline",false,()->go(route("downloads",0)));
            OwnerUi.button(card,"Import Davidson’s study ZIP",false,this::choose);organizedReading();return;
        }
        switch(view.getString("screen","home")){
            case "system":system();break;case "chapter":chapter();break;case "az":index();break;
            case "endo":endocrinology();break;case "endo-group":endocrineGroup();break;case "endo-topic":endocrineTopic();break;
            case "study":study();break;case "search":search();break;case "page":page();break;default:home();
        }
    }
    private void home(){
        heading(book().title);OwnerUi.text(body,book().subtitle,15,OwnerUi.MUTED,false);
        LinearLayout offlineCard=OwnerUi.card(body);offlineStatus(offlineCard);
        OwnerUi.button(offlineCard,"Refresh offline copy",false,this::downloadDavidson);
        OwnerUi.button(offlineCard,"Downloads & offline",false,()->go(route("downloads",0)));
        String key=account+".page";int page=getPreferences(0).getInt(key,0);
        if(page>=1&&page<=DavidsonBook.PAGES){
            String[] place=rows("SELECT c.title,p.label FROM pages p JOIN chapters c ON c.id=p.chapter WHERE p.id=?",""+page).get(0);
            ShortCaseLibraryUi.resume(body,place[0]+" · "+place[1],()->openPage(page,getPreferences(0).getInt(account+".column",0),0,""));
        }
        ShortCaseLibraryUi.searchAction(body,"Search the whole book",()->openSearch(-1,-1));
        OwnerUi.button(body,"A–Z topic index",false,()->go(route("az",0)));
        OwnerUi.button(body,"Printed alphabetical index",false,()->openPage(DavidsonBook.INDEX,0,0,""));
        organizedReading();
        ShortCaseLibraryUi.title(body,"Browse by system",21);LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(String[] r:rows("SELECT s.id,s.title,count(DISTINCT c.id),count(t.id) FROM systems s JOIN chapters c ON c.system=s.id JOIN topics t ON t.chapter=c.id GROUP BY s.id ORDER BY s.id"))
            link(list,r[1],r[2]+("1".equals(r[2])?" chapter":" chapters")+" · "+r[3]+" topics",()->go(route("system",Integer.parseInt(r[0]))));
    }
    private void organizedReading(){
        ShortCaseLibraryUi.title(body,"Organized reading",21);
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        link(list,"Cardiology","Main topics and subtopics · Text + Original pages · 386–478",()->go(route("cardio",16)));
        link(list,"Endocrinology","Main topics and subtopics · Text + Original pages · 648–701",()->go(route("endo",20)));
    }
    private long downloadMegabytes(){return (PrivateBookDownload.Part.DAVIDSON.bytes+500000)/1000000;}
    private void downloadDavidson(){
        if (!requireExamAccess()) return;
        if(!DavidsonOfflineState.isInstalled(directory()) && db!=null){db.close();db=null;}
        startTransfer(StudyTransfer.Kind.DAVIDSON);
    }
    private void offlineStatus(LinearLayout parent){
        boolean installed=DavidsonOfflineState.isInstalled(directory());
        long until=offlineValidUntil();
        boolean ready=installed && account.equals(offlineAccount()) && until>System.currentTimeMillis();
        OwnerUi.text(parent,ready?"Downloaded · 100% · Book saved on this device":
                installed?"Downloaded · Offline access needs renewal":"Download required for offline reading",
                16,ready?OwnerUi.TEAL:OwnerUi.INK,true);
        if(ready){
            ProgressBar complete=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            complete.setMax(100);complete.setProgress(100);complete.setContentDescription("Book download complete, 100 percent");
            parent.addView(complete,-1,dp(12));
            OwnerUi.text(parent,"Original pages and search are available offline. Topic text is prepared on this device when opened.",14,OwnerUi.MUTED,false);
            String date=java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date(until));
            OwnerUi.text(parent,"Offline approval valid until "+date+". Stay signed in on this device.",14,OwnerUi.MUTED,false);
        }else if(installed){
            OwnerUi.text(parent,"Your book is stored on this device. Connect and renew offline access before reading without internet.",14,OwnerUi.MUTED,false);
            OwnerUi.button(parent,"Renew offline access",true,this::renewOfflineAccess);
        }
        liveDownloadProgress(parent,installed);
    }
    private void liveDownloadProgress(LinearLayout parent,boolean installed){
        final int ticket=generation;final String owner=account;
        LinearLayout transfer=OwnerUi.column(this);parent.addView(transfer);
        TextView status=OwnerUi.text(transfer,"",15,OwnerUi.TEAL,true);
        status.setTag("davidson-download-status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setTag("davidson-download-progress");bar.setMax(100);transfer.addView(bar,-1,dp(12));
        TextView detail=OwnerUi.text(transfer,"",14,OwnerUi.MUTED,false);
        handler.post(new Runnable(){public void run(){
            if(!canRead(ticket)||!owner.equals(account))return;
            DownloadProgress progress=StudyTransfer.progress(DavidsonActivity.this,StudyTransfer.Kind.DAVIDSON,owner);
            boolean pending=StudyTransfer.pending(DavidsonActivity.this,StudyTransfer.Kind.DAVIDSON,owner);
            if(!installed && !pending && DavidsonOfflineState.isInstalled(directory())){
                approved(account,approvedSession);return;
            }
            boolean visible=progress.stage!=DownloadProgress.Stage.IDLE && (!installed||pending||progress.active());
            transfer.setVisibility(visible?View.VISIBLE:View.GONE);
            if(visible){
                boolean receiving=progress.stage==DownloadProgress.Stage.DOWNLOADING;
                boolean missing=progress.stage==DownloadProgress.Stage.READY&&!installed;
                status.setText(missing?"Downloaded files are unavailable. Please download again.":receiving?"Downloading Davidson’s Medicine":progress.stage==DownloadProgress.Stage.READY?"Download complete · 100%":progress.message);
                detail.setVisibility(receiving?View.VISIBLE:View.GONE);detail.setText(progress.detail());
                bar.setIndeterminate(!progress.determinate());bar.setProgress(Math.max(0,progress.percent()));
                bar.setVisibility(!missing&&(progress.active()||progress.stage==DownloadProgress.Stage.READY)?View.VISIBLE:View.GONE);
                bar.setContentDescription(progress.message);
            }
            if(pending||progress.active())handler.postDelayed(this,800);
        }});
    }
    private void downloads(){
        heading("Downloads & offline");
        LinearLayout card=OwnerUi.card(body);offlineStatus(card);
        boolean installed=DavidsonOfflineState.isInstalled(directory());
        OwnerUi.text(card,"Download Davidson once to read its original pages and search offline. Cardiology, Endocrinology, acute pancreatitis and chronic pancreatitis also include organized offline text views.",15,OwnerUi.MUTED,false);
        OwnerUi.text(card,"Download size: "+downloadMegabytes()+" MB. Existing downloads are reused; topics do not need separate copies.",15,OwnerUi.MUTED,false);
        if(installed){
            long saved=(DavidsonOfflineState.downloadedBytes(directory())+500000)/1000000;
            OwnerUi.text(card,"Stored on this device: "+saved+" MB",15,OwnerUi.MUTED,false);
            OwnerUi.button(card,"Read downloaded book",true,()->go(route("home",0)));
            OwnerUi.button(card,"Refresh offline copy",false,this::downloadDavidson);
        }else{
            OwnerUi.button(card,"Download for offline · "+downloadMegabytes()+" MB",true,this::downloadDavidson);
            OwnerUi.button(card,"Import Davidson’s study ZIP",false,this::choose);
        }
        if(StudyTransfer.pending(this,StudyTransfer.Kind.DAVIDSON,account)){
            OwnerUi.button(card,"View download progress",false,()->showDownloads(StudyTransfer.Kind.DAVIDSON));
        }
        ShortCaseLibraryUi.title(body,"Organized portions",21);
        for(int chapter:new int[]{16,20}){
            DavidsonEndocrinology.Catalog catalog=catalog(chapter);
            LinearLayout portion=OwnerUi.card(body);chapterStatus(portion,catalog,false);
            OwnerUi.button(portion,"Browse "+catalog.title,false,()->go(chapterRoute(catalog,"")));
        }
    }
    private void openSearch(int system,int chapter){
        Bundle b=route("search",0);b.putInt("system",system);b.putInt("chapter",chapter);go(b);
    }
    private void system(){
        int id=view.getInt("id");heading(rows("SELECT title FROM systems WHERE id=?",""+id).get(0)[0]);
        ShortCaseLibraryUi.searchAction(body,"Search this system",()->openSearch(id,-1));
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(String[] r:rows("SELECT c.id,c.title,p.label,count(t.id) FROM chapters c JOIN pages p ON p.id=c.first JOIN topics t ON t.chapter=c.id WHERE c.system=? GROUP BY c.id ORDER BY c.id",""+id))
            link(list,r[1],r[3]+" topics · "+r[2],()->go(route("chapter",Integer.parseInt(r[0]))));
    }
    private void chapter(){
        int id=view.getInt("id");if(id==16||id==20){endocrinology();return;}
        String[] ch=rows("SELECT title,first FROM chapters WHERE id=?",""+id).get(0);heading(ch[0]);
        ShortCaseLibraryUi.searchAction(body,"Search this chapter",()->openSearch(-1,id));
        OwnerUi.button(body,"Read from the beginning",false,()->openPage(Integer.parseInt(ch[1]),0,0,""));
        if(id==23 && view.getInt("offset")==0)pancreatitisLinks(body,"",false);
        showTopics(rows("SELECT t.title,t.context,p.label,t.page,t.col,t.y FROM topics t JOIN pages p ON p.id=t.page WHERE t.chapter=? ORDER BY t.page,t.id LIMIT 36 OFFSET ?",""+id,""+view.getInt("offset")));
    }
    private void index(){
        String letter=view.getString("letter","A");heading("A–Z topic index");
        OwnerUi.button(body,"Choose letter · "+letter,false,()->{
            String[] letters="ABCDEFGHIJKLMNOPQRSTUVWXYZ".split("(?!^)");
            showDialog(new AlertDialog.Builder(this).setTitle("Jump to letter").setItems(letters,(dlg,n)->{
                view.putString("letter",letters[n]);view.putInt("offset",0);render();
            }));
        });
        if(view.getInt("offset")==0)pancreatitisLinks(body,letter,true);
        showTopics(rows("SELECT t.title,c.title || CASE WHEN t.context='' THEN '' ELSE ' · '||t.context END,p.label,t.page,t.col,t.y FROM topics t JOIN pages p ON p.id=t.page JOIN chapters c ON c.id=t.chapter WHERE t.title LIKE ? ORDER BY t.title COLLATE NOCASE,t.page,t.id LIMIT 36 OFFSET ?",letter+"%",""+view.getInt("offset")));
    }
    private void showTopics(ArrayList<String[]> found){
        LinearLayout list=ShortCaseLibraryUi.rows(body);int offset=view.getInt("offset");
        for(String[] r:found.subList(0,Math.min(LIMIT,found.size())))if(DavidsonPancreatitis.key(r[0]).isEmpty())topicRow(list,r);
        if(found.isEmpty() && !"ACP".contains(view.getString("letter","")))OwnerUi.text(body,"No topics under this letter.",16,OwnerUi.MUTED,false);
        paginate(body,offset,found.size(),this::render);
    }
    private void topicRow(LinearLayout list,String[] r){
        if(!DavidsonPancreatitis.key(r[0]).isEmpty()){studyLink(list,DavidsonPancreatitis.key(r[0]),false);return;}
        DavidsonEndocrinology.Catalog catalog=matchingCatalog(r);
        DavidsonEndocrinology.Topic endocrineTopic=catalog==null?null:catalog.match(r[0],catalog.chapter,r[2],r[1]);
        if(endocrineTopic!=null){
            String section="";
            for(DavidsonEndocrinology.Section candidate:endocrineTopic.sections)
                if(DavidsonEndocrinology.normalize(candidate.title).equals(DavidsonEndocrinology.normalize(r[0]))
                        && Integer.parseInt(r[2])>=candidate.first&&Integer.parseInt(r[2])<=candidate.last){section=candidate.id;break;}
            final String target=section;
            link(list,r[0],r[1]+" · Text + Original · "+r[2],()->openEndocrineTopic(catalog,endocrineTopic.id,target));return;
        }
        link(list,r[0],(r[1].isEmpty()?"":r[1]+" · ")+r[2],()->openPage(Integer.parseInt(r[3]),Integer.parseInt(r[4]),Float.parseFloat(r[5]),r[0]));
    }
    private void paginate(LinearLayout list,int offset,int count,Runnable refresh){
        if(offset>0)OwnerUi.button(list,"Previous results",false,()->{view.putInt("offset",Math.max(0,offset-LIMIT));refresh.run();});
        if(count>LIMIT)OwnerUi.button(list,"More results",false,()->{view.putInt("offset",offset+LIMIT);refresh.run();});
    }
    private void search(){
        int chapter=view.getInt("chapter",-1),system=view.getInt("system",-1);
        heading(chapter>=0?"Search chapter":system>=0?"Search system":"Search the whole book");
        LinearLayout results=OwnerUi.column(this);String initial=view.getString("q","");
        EditText field=ShortCaseLibraryUi.filter(body,"Condition, abbreviation or phrase",initial,q->{view.putString("q",q);view.putInt("offset",0);results(results);});
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        LinearLayout modes=OwnerUi.row(this);body.addView(modes);
        boolean pages=view.getBoolean("pages");
        control(modes,"Topics",!pages,()->{view.putBoolean("pages",false);view.putInt("offset",0);render();});
        control(modes,"Page text",pages,()->{view.putBoolean("pages",true);view.putInt("offset",0);render();});
        body.addView(results);results(results);
    }
    private void results(LinearLayout list){
        if (!requireExamAccess()) return;
        int ticket=++searchVersion,version=generation,offset=view.getInt("offset");
        String q=view.getString("q","").trim();boolean pages=view.getBoolean("pages");
        String[] terms=DavidsonBook.expressions(q);
        handler.removeCallbacksAndMessages(null);list.removeAllViews();
        if(q.length()<2||terms.length==0){OwnerUi.text(list,"Enter at least two characters.",15,OwnerUi.MUTED,false);return;}
        int ch=view.getInt("chapter",-1),sys=view.getInt("system",-1);
        String scope=ch>=0?" AND c.id="+ch:sys>=0?" AND c.system="+sys:"";
        File dir=directory();
        handler.postDelayed(()->worker.execute(()->{
            if(ticket!=searchVersion)return;
            try(SQLiteDatabase search=CmdtBook.open(dir)){
                ArrayList<String[]> found=pages?CmdtBook.searchPages(search,terms,scope,offset):DavidsonBook.findTopics(search,terms,scope,q,offset);
                runOnUiThread(()->{
                    if(!canRead(version)||ticket!=searchVersion)return;
                    boolean extras=!pages && offset==0 && (ch<0||ch==23) && (sys<0||sys==10) && pancreatitisLinks(list,q,false);
                    java.util.HashSet<String> endocrineShown=new java.util.HashSet<>();
                    for(int chapter:new int[]{16,20}){
                        if(pages||offset!=0||ch>=0&&ch!=chapter)continue;
                        if(sys>=0&&rows("SELECT id FROM chapters WHERE id=? AND system=?",""+chapter,""+sys).isEmpty())continue;
                        DavidsonEndocrinology.Catalog catalog=catalog(chapter);
                        for(DavidsonEndocrinology.Topic topic:catalog.search(q,"")){
                            endocrineLink(list,catalog,topic,q);endocrineShown.add(chapter+":"+topic.id);extras=true;
                        }
                    }
                    if(found.isEmpty() && !extras)OwnerUi.text(list,pages?"No matching page text.":"No matching heading. Try Page text to search the original pages.",15,OwnerUi.MUTED,false);
                    for(String[] r:found.subList(0,Math.min(LIMIT,found.size()))){
                        if(pages)link(list,r[2]+" · "+r[1],r[3],()->openPage(Integer.parseInt(r[0]),0,0,""));
                        else if(DavidsonPancreatitis.key(r[0]).isEmpty()){
                            DavidsonEndocrinology.Catalog catalog=matchingCatalog(r);
                            DavidsonEndocrinology.Topic topic=catalog==null?null:catalog.match(r[0],catalog.chapter,r[2],r[1]);
                            String key=topic==null?"":catalog.chapter+":"+topic.id;
                            if(topic==null||!endocrineShown.contains(key))topicRow(list,r);
                            if(topic!=null)endocrineShown.add(key);
                        }
                    }
                    paginate(list,offset,found.size(),()->results(list));
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(version)&&ticket==searchVersion)message("Could not search the book. Please try again.");});}
        }),150);
    }
    private DavidsonEndocrinology.Catalog catalog(int chapter){
        try{
            if(chapter==16){if(cardiology==null)cardiology=DavidsonEndocrinology.loadCardiology(this);return cardiology;}
            if(endocrine==null)endocrine=DavidsonEndocrinology.load(this);return endocrine;
        }catch(Exception unavailable){throw new IllegalStateException("Organized chapter index unavailable",unavailable);}
    }
    private DavidsonEndocrinology.Catalog endocrine(){
        return catalog(view.getInt("id")==16?16:20);
    }
    private static Bundle chapterRoute(DavidsonEndocrinology.Catalog catalog,String suffix){
        return route((catalog.chapter==16?"cardio":"endo")+suffix,catalog.chapter);
    }
    private DavidsonEndocrinology.Catalog matchingCatalog(String[] row){
        if(db==null||row.length<6)return null;
        try{
            ArrayList<String[]> page=rows("SELECT chapter FROM pages WHERE id=?",row[3]);
            if(page.size()!=1)return null;
            int chapter=Integer.parseInt(page.get(0)[0]);
            return chapter==16||chapter==20?catalog(chapter):null;
        }catch(Exception unavailable){return null;}
    }
    private void openEndocrineTopic(String id){openEndocrineTopic(endocrine(),id,"");}
    private void openEndocrineTopic(DavidsonEndocrinology.Catalog catalog,String id,String section){
        Bundle next=chapterRoute(catalog,"-topic");next.putString("topic",id);
        if(!section.isEmpty())next.putString("section",section);go(next);
    }
    private void endocrineLink(LinearLayout parent,DavidsonEndocrinology.Catalog catalog,DavidsonEndocrinology.Topic topic,String query){
        DavidsonEndocrinology.Group group=catalog.group(topic.group);
        DavidsonEndocrinology.Section focus=null;String normalized=" "+DavidsonEndocrinology.normalize(query)+" ";
        for(DavidsonEndocrinology.Section section:topic.sections){
            String title=DavidsonEndocrinology.normalize(section.title);
            if(title.length()>2&&normalized.contains(" "+title+" ")){
                if(focus!=null){focus=null;break;}focus=section;
            }
        }
        final String target=focus==null?"":focus.id;
        link(parent,topic.title,catalog.title+" · "+group.title+(focus==null?"":" · "+focus.title)+" · Text + Original · "+pageRange(topic.start,topic.last),()->openEndocrineTopic(catalog,topic.id,target));
    }
    private static String pageRange(int first,int last){return first==last?""+first:first+"–"+last;}
    private static String recentKey(DavidsonEndocrinology.Catalog catalog){return catalog.chapter==16?".cardiology":".endocrine";}
    private void chapterStatus(LinearLayout parent,DavidsonEndocrinology.Catalog catalog,boolean controls){
        final int ticket=generation;final String owner=account;
        final boolean installed=DavidsonOfflineState.isInstalled(directory());
        TextView status=OwnerUi.text(parent,"",16,OwnerUi.TEAL,true);
        status.setTag("davidson-chapter-"+catalog.chapter+"-status");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setTag("davidson-chapter-"+catalog.chapter+"-progress");bar.setMax(100);parent.addView(bar,-1,dp(12));
        TextView detail=OwnerUi.text(parent,"",14,OwnerUi.MUTED,false);
        Runnable update=new Runnable(){public void run(){
            if(!canRead(ticket)||!owner.equals(account))return;
            DownloadProgress progress=StudyTransfer.progress(DavidsonActivity.this,StudyTransfer.Kind.DAVIDSON,owner);
            boolean pending=StudyTransfer.pending(DavidsonActivity.this,StudyTransfer.Kind.DAVIDSON,owner);
            if(!installed&&!pending&&DavidsonOfflineState.isInstalled(directory())){approved(owner,approvedSession);return;}
            if(installed){
                boolean ready=owner.equals(offlineAccount())&&offlineValidUntil()>System.currentTimeMillis();
                status.setText(catalog.title+" · Downloaded · 100%");
                bar.setVisibility(View.VISIBLE);bar.setIndeterminate(false);bar.setProgress(100);
                detail.setText(ready?"Original pages and text source are saved on this device. Topic text is prepared locally when opened. No separate download needed."
                        :"Pages are saved. Connect and renew offline access before reading without internet.");
            }else{
                boolean active=progress.active();
                String state;
                switch(progress.stage){
                    case DOWNLOADING:state=progress.percent()>=0?"Downloading · "+progress.percent()+"%":"Downloading";break;
                    case QUEUED:state="Waiting to download";break;
                    case CONNECTING:state="Connecting";break;
                    case VERIFYING:state="Verifying download";break;
                    case INSTALLING:state="Saving for offline reading";break;
                    case RETRYING:state="Waiting to resume";break;
                    case PAUSED:state="Download paused";break;
                    case ERROR:state="Download interrupted";break;
                    case SAVED:state="Download saved · Finish setup";break;
                    default:state="Not downloaded";
                }
                status.setText(catalog.title+" · "+state);
                bar.setVisibility(active?View.VISIBLE:View.GONE);bar.setIndeterminate(!progress.determinate());bar.setProgress(Math.max(0,progress.percent()));
                detail.setText("Included in the Davidson download · "+downloadMegabytes()+" MB"+
                        (active||progress.stage==DownloadProgress.Stage.PAUSED||progress.stage==DownloadProgress.Stage.ERROR?"\n"+progress.detail():". Download once to read offline."));
            }
            bar.setContentDescription(status.getText());
            if(pending||progress.active())handler.postDelayed(this,800);
        }};
        update.run();
        if(controls&&!installed){
            boolean pending=StudyTransfer.pending(this,StudyTransfer.Kind.DAVIDSON,account);
            OwnerUi.button(parent,pending?"View download progress":"Download for offline · "+downloadMegabytes()+" MB",true,
                    ()->{if(StudyTransfer.pending(this,StudyTransfer.Kind.DAVIDSON,account))showDownloads(StudyTransfer.Kind.DAVIDSON);else downloadDavidson();});
        }
    }
    private void endocrinology(){
        DavidsonEndocrinology.Catalog catalog=endocrine();
        heading(catalog.title);
        OwnerUi.text(body,"Davidson’s · Chapter "+catalog.chapter+" · Pages "+pageRange(catalog.first,catalog.last),15,OwnerUi.TEAL,true);
        LinearLayout info=OwnerUi.card(body);
        chapterStatus(info,catalog,true);
        OwnerUi.text(info,"Choose a main topic, then a condition or subtopic. Read its text, tables and figures alongside the original pages.",16,OwnerUi.INK,false);
        OwnerUi.button(info,"Downloads & offline",false,()->go(route("downloads",0)));
        DavidsonEndocrinology.Topic recent=endocrine().topic(getPreferences(0).getString(account+recentKey(catalog),""));
        if(recent!=null)ShortCaseLibraryUi.resume(body,recent.title,()->openEndocrineTopic(recent.id));
        if(db!=null)ShortCaseLibraryUi.searchAction(body,"Search "+catalog.title,()->openSearch(-1,catalog.chapter));
        ShortCaseLibraryUi.title(body,"Main topics",21);
        LinearLayout list=ShortCaseLibraryUi.rows(body);
        for(DavidsonEndocrinology.Group group:endocrine().groups()){
            int count=endocrine().groupTopics(group.id).size();
            ShortCaseLibraryUi.row(list,group.title,count+(count==1?" topic":" topics")+" · "+pageRange(group.start,group.last),
                    catalog.chapter==16?R.drawable.sc_heart:R.drawable.sc_thyroid,0xffe5f2ed,"",()->{
                if(count==1){openEndocrineTopic(endocrine().groupTopics(group.id).get(0).id);return;}
                Bundle next=chapterRoute(endocrine(),"-group");next.putString("group",group.id);go(next);
            });
        }
        if(db!=null)OwnerUi.button(body,"Original chapter index · Page "+catalog.indexPage,false,()->openEndocrinePage(catalog.indexPage,catalog.title));
    }
    private void endocrineGroup(){
        DavidsonEndocrinology.Group group=endocrine().group(view.getString("group",""));
        if(group==null){endocrinology();return;}
        heading(group.title);OwnerUi.text(body,"Davidson’s · "+endocrine().title+" · "+pageRange(group.start,group.last),15,OwnerUi.TEAL,true);
        chapterStatus(OwnerUi.card(body),endocrine(),false);
        LinearLayout results=OwnerUi.column(this);
        String query=view.getString("filter","");
        EditText filter=ShortCaseLibraryUi.filter(body,"Find a topic in this section",query,q->{
            view.putString("filter",q);endocrineGroupRows(results,group,q);
        });
        filter.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
        body.addView(results);endocrineGroupRows(results,group,query);
    }
    private void endocrineGroupRows(LinearLayout parent,DavidsonEndocrinology.Group group,String query){
        parent.removeAllViews();
        java.util.List<DavidsonEndocrinology.Topic> topics=query.trim().isEmpty()?endocrine().groupTopics(group.id):endocrine().search(query,group.id);
        if(topics.isEmpty()){OwnerUi.text(parent,"No matching topic in this section.",16,OwnerUi.MUTED,false);return;}
        LinearLayout list=ShortCaseLibraryUi.rows(parent);
        for(DavidsonEndocrinology.Topic topic:topics)
            link(list,topic.title,(topic.context.isEmpty()?"":topic.context+" · ")+pageRange(topic.start,topic.last),()->openEndocrineTopic(topic.id));
    }
    private void openEndocrinePage(int printed,String title){
        if (!requireExamAccess()) return;
        try{openPage(endocrine().physical(db,printed),0,0,title);}
        catch(Exception unavailable){message("This original page is unavailable. Open Downloads & offline to check your book.");}
    }
    private void endocrineTopic(){
        DavidsonEndocrinology.Topic topic=endocrine().topic(view.getString("topic",""));
        if(topic==null){endocrinology();return;}
        DavidsonEndocrinology.Group group=endocrine().group(topic.group);
        heading(topic.title);OwnerUi.text(body,endocrine().title+" · "+group.title,15,OwnerUi.TEAL,true);
        OwnerUi.text(body,"Davidson’s · 24th edition · Pages "+pageRange(topic.start,topic.last),14,OwnerUi.MUTED,false);
        getPreferences(0).edit().putString(account+recentKey(endocrine()),topic.id).apply();
        chapterStatus(OwnerUi.card(body),endocrine(),db==null);
        if(db==null){
            OwnerUi.text(body,"Download Davidson to read this topic’s text, tables and original pages offline.",15,OwnerUi.MUTED,false);
            return;
        }
        LinearLayout tabs=OwnerUi.row(this);body.addView(tabs);
        boolean original=view.getBoolean("original");
        control(tabs,"Text form",!original,()->{view.putBoolean("original",false);render();});
        control(tabs,"Original pages",original,()->{view.putBoolean("original",true);render();});
        if(original){
            OwnerUi.text(body,"Original pages include this topic and its referenced tables and figures. Open a page to zoom or switch columns.",15,OwnerUi.MUTED,false);
            for(int page=topic.first;page<=topic.last;page++){
                final int printed=page;OwnerUi.button(body,"Original · Page "+page,false,()->openEndocrinePage(printed,topic.title));
            }
        }else{
            OwnerUi.text(body,"Text from your downloaded Davidson. Select a heading; tables and figures keep their original layout.",15,OwnerUi.MUTED,false);
            final Runnable[] closeCurrent={null};
            String selected=view.getString("section","");
            if(selected.isEmpty()&&!topic.sections.isEmpty())selected=topic.sections.get(0).id;
            final String restore=selected;
            for(DavidsonEndocrinology.Section section:topic.sections){
                LinearLayout card=OwnerUi.card(body),answer=OwnerUi.column(this);
                final DavidsonEndocrinology.Answer[] loaded={null};
                final int[] attempt={0};
                Runnable close=()->{
                    cancelEndocrineLoad();
                    attempt[0]++;answer.setVisibility(View.GONE);answer.removeAllViews();
                    if(loaded[0]!=null){endocrineAnswers.remove(loaded[0]);loaded[0].discard();loaded[0]=null;}
                };
                Button toggle=OwnerUi.button(card,section.title,false,()->{
                    if(!requireExamAccess())return;
                    if(answer.getVisibility()==View.VISIBLE){close.run();view.remove("section");return;}
                    if(closeCurrent[0]!=null)closeCurrent[0].run();closeCurrent[0]=close;
                    answer.setVisibility(View.VISIBLE);view.putString("section",section.id);
                    int load=++attempt[0],ticket=generation;File source=directory();
                    TextView status=OwnerUi.text(answer,"Preparing text from downloaded book…",15,OwnerUi.TEAL,true);
                    status.setTag("davidson-text-status");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
                    ProgressBar progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
                    progress.setTag("davidson-text-progress");progress.setMax(100);progress.setIndeterminate(true);
                    answer.addView(progress,-1,dp(12));
                    OwnerUi.text(answer,"Book download complete · No internet needed",14,OwnerUi.MUTED,false);
                    LinearLayout preview=OwnerUi.column(this);answer.addView(preview);
                    OwnerUi.button(answer,"View original page",false,()->openEndocrinePage(section.first,topic.title));
                    Runnable failed=()->{
                        if(preview.getChildCount()>0){
                            progress.setVisibility(View.GONE);
                            status.setText("Text ready · Illustrations could not be prepared. Open the original page or retry.");
                            OwnerUi.button(answer,"Retry",false,()->{close.run();view.putString("section",section.id);render();});
                        }else endocrineReadError(answer,topic,section,
                                "This section could not be prepared. Your book is already downloaded. Open the original page or retry.",close);
                    };
                    textTimeout=()->{
                        if(!canRead(ticket)||attempt[0]!=load)return;
                        cancelEndocrineLoad();attempt[0]++;
                        if(preview.getChildCount()>0)failed.run();
                        else endocrineReadError(answer,topic,section,"Text preparation took too long. Your book is already downloaded. Open the original page or retry.",close);
                    };
                    handler.postDelayed(textTimeout,60_000L);
                    DavidsonEndocrinology.Catalog catalog=endocrine();
                    endocrineLoad=endocrineWorker.submit(()->{
                        try{
                            DavidsonEndocrinology.Answer result=catalog.read(source,section,new DavidsonEndocrinology.ReadProgress(){
                                public void update(String stage,int completed,int total){runOnUiThread(()->{
                                    if(!canRead(ticket)||attempt[0]!=load)return;
                                    int percent=total>0?(int)Math.min(99,100L*completed/total):0;
                                    status.setText(total>0?"Preparing text · "+percent+"% · "+stage:stage);
                                    progress.setIndeterminate(total<=0);progress.setProgress(percent);
                                    progress.setContentDescription(status.getText());
                                });}
                                public void textReady(java.util.List<DavidsonEndocrinology.Block> blocks){runOnUiThread(()->{
                                    if(!canRead(ticket)||attempt[0]!=load)return;
                                    preview.removeAllViews();
                                    for(DavidsonEndocrinology.Block block:blocks)if(!block.text.isEmpty()){
                                        TextView text=OwnerUi.text(preview,block.text,17,OwnerUi.INK,false);
                                        text.setTextIsSelectable(true);text.setLineSpacing(dp(3),1.1f);
                                    }
                                });}
                            });
                            runOnUiThread(()->{
                                if(!canRead(ticket)||attempt[0]!=load){result.discard();return;}
                                if(textTimeout!=null){handler.removeCallbacks(textTimeout);textTimeout=null;}
                                endocrineLoad=null;
                                loaded[0]=result;endocrineAnswers.add(result);answer.removeAllViews();
                                OwnerUi.text(answer,"Text ready · 100% · Available offline",14,OwnerUi.TEAL,true);
                                for(DavidsonEndocrinology.Block block:result.blocks){
                                    if(block.image!=null){
                                        ImageView image=new ImageView(this);image.setAdjustViewBounds(true);image.setImageBitmap(block.image);
                                        image.setContentDescription(section.title+" · Original source layout · Page "+block.page);
                                        image.setOnClickListener(v->openEndocrinePage(block.page,topic.title));answer.addView(image,-1,-2);
                                    }else if(!block.text.isEmpty()){
                                        TextView text=OwnerUi.text(answer,block.text,17,OwnerUi.INK,false);
                                        text.setTextIsSelectable(true);text.setLineSpacing(dp(3),1.1f);
                                    }
                                }
                                OwnerUi.button(answer,"View original page",false,()->openEndocrinePage(section.first,topic.title));
                            });
                        }catch(Exception unavailable){runOnUiThread(()->{
                            if(!canRead(ticket)||attempt[0]!=load)return;
                            if(textTimeout!=null){handler.removeCallbacks(textTimeout);textTimeout=null;}
                            endocrineLoad=null;
                            failed.run();
                        });}
                    });
                });
                answer.setVisibility(View.GONE);card.addView(answer);
                if(section.id.equals(restore))toggle.performClick();
            }
        }
        OwnerUi.button(body,"All topics in "+group.title,false,()->{
            Bundle next=chapterRoute(endocrine(),"-group");next.putString("group",group.id);go(next);
        });
        OwnerUi.button(body,"Downloads & offline",false,()->go(route("downloads",0)));
    }
    private void endocrineReadError(LinearLayout answer,DavidsonEndocrinology.Topic topic,
            DavidsonEndocrinology.Section section,String message,Runnable close){
        answer.removeAllViews();OwnerUi.text(answer,message,15,OwnerUi.MUTED,false);
        OwnerUi.button(answer,"View original page",false,()->openEndocrinePage(section.first,topic.title));
        OwnerUi.button(answer,"Retry",false,()->{close.run();view.putString("section",section.id);render();});
    }
    private void studyLink(LinearLayout list,String key,boolean alias){
        String title=DavidsonPancreatitis.title(key);
        link(list,alias?"Pancreatitis, "+key:title,"Gastroenterology · Original + text · "+DavidsonPancreatitis.first(key)+"–"+DavidsonPancreatitis.last(key),()->{
            Bundle b=route("study",0);b.putString("topic",key);go(b);
        });
    }
    private boolean pancreatitisLinks(LinearLayout list,String query,boolean letter){
        boolean added=false;
        for(String key:DavidsonPancreatitis.KEYS){
            boolean hit=letter?("P".equals(query)||DavidsonPancreatitis.title(key).startsWith(query)):
                (query.isEmpty()||DavidsonPancreatitis.matches(key,query));
            if(hit){studyLink(list,key,letter&&"P".equals(query));added=true;}
        }
        return added;
    }
    private void study(){
        String key=view.getString("topic","acute");heading(DavidsonPancreatitis.title(key));
        OwnerUi.text(body,"Davidson’s · 24th edition · Original book text",15,OwnerUi.TEAL,true);
        LinearLayout offlineCard=OwnerUi.card(body);offlineStatus(offlineCard);
        OwnerUi.button(offlineCard,"Refresh offline copy",false,this::downloadDavidson);
        OwnerUi.button(offlineCard,"Downloads & offline",false,()->go(route("downloads",0)));
        LinearLayout tabs=OwnerUi.row(this);body.addView(tabs);boolean original=view.getBoolean("original");
        control(tabs,"Text form",!original,()->{view.putBoolean("original",false);render();});
        control(tabs,"Original pages",original,()->{view.putBoolean("original",true);render();});
        if(original){
            for(int n=DavidsonPancreatitis.first(key);n<=DavidsonPancreatitis.last(key);n++){
                final int printed=n;OwnerUi.button(body,"Original · Page "+n,false,()->{
                    if(!requireExamAccess())return;
                    try{openPage(DavidsonPancreatitis.physical(db,printed),0,0,DavidsonPancreatitis.title(key));}
                    catch(Exception e){message("Original page unavailable. Re-import the verified Davidson book.");}
                });
            }
            return;
        }
        OwnerUi.text(body,"Choose a heading to read the wording from your downloaded book. Figures and tables retain their original layout.",15,OwnerUi.MUTED,false);
        try{
            org.json.JSONArray sections=DavidsonPancreatitis.sections(this,key);
            for(int i=0;i<sections.length();i++){
                final org.json.JSONObject section=sections.getJSONObject(i);
                LinearLayout card=OwnerUi.card(body),answer=OwnerUi.column(this);
                OwnerUi.button(card,section.getString("title"),false,()->{
                    if(!requireExamAccess())return;
                    if(answer.getVisibility()==View.VISIBLE){answer.setVisibility(View.GONE);return;}
                    answer.setVisibility(View.VISIBLE);
                    if(answer.getChildCount()>0)return;
                    TextView status=OwnerUi.text(answer,"Reading original text…",15,OwnerUi.MUTED,false);
                    int ticket=generation;File dir=directory();
                    worker.execute(()->{
                        if(!canRead(ticket))return;
                        try{
                            DavidsonPancreatitis.Answer result=DavidsonPancreatitis.read(dir,section);
                            runOnUiThread(()->{
                                if(!canRead(ticket)){result.discard();return;}
                                answer.removeAllViews();
                                if(!result.text.isEmpty()){
                                    TextView text=OwnerUi.text(answer,result.text,17,OwnerUi.INK,false);
                                    text.setTextIsSelectable(true);text.setLineSpacing(dp(3),1.1f);
                                }
                                for(Bitmap bitmap:result.images){
                                    ImageView image=new ImageView(this);image.setAdjustViewBounds(true);image.setImageBitmap(bitmap);
                                    image.setContentDescription(section.optString("title"));answer.addView(image,-1,-2);
                                }
                                OwnerUi.button(answer,"View original page",false,()->{
                                    if(!requireExamAccess())return;
                                    try{int printed=section.getJSONArray("regions").getJSONArray(0).getInt(0);
                                        openPage(DavidsonPancreatitis.physical(db,printed),0,0,DavidsonPancreatitis.title(key));}
                                    catch(Exception e){message("Original page unavailable.");}
                                });
                            });
                        }catch(Exception e){runOnUiThread(()->{if(canRead(ticket)){
                            answer.removeAllViews();OwnerUi.text(answer,"Could not read this section. Open Original pages or retry.",15,OwnerUi.MUTED,false);
                            OwnerUi.button(answer,"Retry",false,()->{answer.removeAllViews();answer.setVisibility(View.GONE);});
                        }});}
                    });
                });
                answer.setVisibility(View.GONE);card.addView(answer);
            }
        }catch(Exception e){message("Text sections could not be opened. Use Original pages.");}
    }
    private void openPage(int page,int col,float y,String title){
        Bundle b=route("page",page);b.putInt("col",col);b.putFloat("y",y);b.putString("title",title);go(b);
    }
    private void changePage(int n,int col){
        view=route("page",n);view.putInt("col",col);render();
    }
    private void control(LinearLayout bar,String text,boolean active,Runnable click){
        Button b=OwnerUi.button(bar,text,active,click);b.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
    }
    private String label(int page){return rows("SELECT label FROM pages WHERE id=?",""+page).get(0)[0];}
    private void page(){
        int n=view.getInt("id"),col=view.getInt("col");float y=view.getFloat("y");
        String[] entry=rows("SELECT p.label,c.title FROM pages p JOIN chapters c ON c.id=p.chapter WHERE p.id=?",""+n).get(0);
        String title=view.getString("title","");heading(title.isEmpty()?entry[1]:title);
        OwnerUi.text(body,entry[1]+" · "+entry[0]+" · PDF "+n+" / "+DavidsonBook.PAGES,15,OwnerUi.TEAL,true);
        if(entry[0].matches("85[0-4]")){
            int printed=Integer.parseInt(entry[0]);
            for(String key:DavidsonPancreatitis.KEYS)if(printed>=DavidsonPancreatitis.first(key)&&printed<=DavidsonPancreatitis.last(key))studyLink(body,key,false);
        }
        getPreferences(0).edit().putInt(account+".page",n).putInt(account+".column",col).apply();
        LinearLayout modes=OwnerUi.row(this);body.addView(modes);
        String[] labels={"Full page","Left column","Right column"};
        for(int i=0;i<labels.length;i++){final int side=i;control(modes,labels[i],col==i,()->{view.putInt("col",side);view.putFloat("y",0);render();});}
        LinearLayout nav=OwnerUi.row(this);body.addView(nav);
        if(n>1)control(nav,"Previous",false,()->changePage(n-1,col==0?0:2));
        control(nav,"Go to page",false,this::jump);
        if(n<DavidsonBook.PAGES)control(nav,"Next",false,()->changePage(n+1,col==0?0:1));
        File pdf=new File(directory(),"original.pdf");int screenId=generation;
        OwnerUi.button(body,"Read aloud",false,()->ReadAloud.study(this,pdf,n-1,
                DavidsonBook.PAGES,screenId,()->account.equals(approvedAccount),i->changePage(i+1,0)));
        Runnable enlarge=()->BookPageZoom.showPdf(this,pdf,n,1,DavidsonBook.PAGES,i->i-1,i->"Page "+label(i),i->{if(i!=n)changePage(i,col);});
        OwnerUi.button(body,"Enlarge page · Full screen",true,enlarge);
        ImageView paper=new ImageView(this);paper.setAdjustViewBounds(true);paper.setContentDescription(labels[col]+" · open full screen");
        paper.setOnClickListener(v->enlarge.run());body.addView(paper,-1,-2);
        int width=Math.max(850,Math.min(1600,getResources().getDisplayMetrics().widthPixels));
        worker.execute(()->{
            if(screenId!=generation)return;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer renderer=new PdfRenderer(fd);PdfRenderer.Page page=renderer.openPage(n-1)){
                float w=page.getWidth(),left=col==2?.48f*w:col==1?.048f*w:0;
                float viewport=col==0?w:.47f*w;
                float scale=width/viewport;int height=Math.round(page.getHeight()*scale);
                Bitmap bmp=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);bmp.eraseColor(Color.WHITE);
                Matrix transform=new Matrix();transform.setScale(scale,scale);transform.postTranslate(-left*scale,0);
                page.render(bmp,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                runOnUiThread(()->{
                    if(!canRead(screenId)){bmp.recycle();return;}
                    paper.setImageBitmap(bmp);
                    if(y>.04f)paper.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
                        public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                            if(b<=t)return;
                            paper.removeOnLayoutChangeListener(this);
                            if(body.getParent() instanceof ScrollView)((ScrollView)body.getParent()).scrollTo(0,Math.max(0,t+(int)((b-t)*y)-dp(24)));
                        }
                    });
                });
            }catch(Exception e){runOnUiThread(()->{if(canRead(screenId))message("This page could not be rendered.");});}
        });
    }
    private void jump(){
        if (!requireExamAccess()) return;
        EditText field=new EditText(this);field.setSingleLine(true);field.setHint("Printed page, for example 385 or ix");
        showDialog(new AlertDialog.Builder(this).setTitle("Go to page").setView(field)
            .setPositiveButton("Printed page",(d,w)->{
                ArrayList<String[]> hits=rows("SELECT id FROM pages WHERE label=? COLLATE NOCASE",field.getText().toString().trim());
                if(hits.isEmpty())message("Printed page not found.");else changePage(Integer.parseInt(hits.get(0)[0]),0);
            }).setNeutralButton("PDF page",(d,w)->{
                try{int n=Integer.parseInt(field.getText().toString().trim());if(n<1||n>DavidsonBook.PAGES)throw new NumberFormatException();changePage(n,0);}
                catch(NumberFormatException e){message("Enter a PDF page from 1 to "+DavidsonBook.PAGES+".");}
            }).setNegativeButton("Cancel",null));
    }
}
