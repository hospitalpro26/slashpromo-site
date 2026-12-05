package com.slashpromo.app;

import android.app.AlertDialog;
import android.system.ErrnoException;
import android.system.Os;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.text.InputFilter;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import java.io.*;
import java.util.*;
import org.json.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

/** Protected, local-only Oxford Clinical Medicine reader. Original PDF is never bundled or sent to a server. */
public final class OxfordClinicalActivity extends ShortCaseScreen {
    private static final String BOOK="Oxford Handbook of Clinical Medicine";
    private static final int PICK_PDF=304, PICK_STUDY=305;
    private static final OxfordClinicalIndex.Chapter[] CHAPTERS=OxfordClinicalIndex.CHAPTERS;
    private enum Location { HOME, CHAPTER, TOPIC, ORIGINAL, ENLARGED, RECALL, SEARCH, BOOKMARKS }
    private Location location=Location.HOME;
    private int chapter=0,topic=-1,printedPage=0;
    private float zoom=1f;
    private int fontSize=20;
    private boolean studyQuestions, pickingStudy;
    private int studyCard;
    private final OxfordTopicStudy study = new OxfordTopicStudy();
    private volatile int localJob;
    private String navigationAccount = "";
    private String approvedAccount = "";
    private String approvedSession = "";
    private String pickerAccount = "";
    private Uri pendingSource;
    private OxfordClinicalOffline offline;
    private final Handler accessTimer = new Handler(Looper.getMainLooper());
    private final Runnable verifyOpenReader = new Runnable() {
        @Override public void run() {
            if (!foreground || approvedSession.isEmpty()) return;
            accessTimer.postDelayed(this, 60_000L);
            String token = approvedSession;
            if (!token.equals(client.session())) { refresh(); return; }
            if (disconnected()) {
                if (!approvedAccount.equals(cachedAccount(token))) refresh();
                return;
            }
            call(OxfordClinicalService.ACCESS, null, result -> {
                if (result == null || result.status >= 500) {
                    if (!approvedAccount.equals(cachedAccount(token))) refresh();
                    return;
                }
                if (result.ok() && "approved".equals(result.body.optString("status"))
                        && approvedAccount.equals(result.body.optString("accountId"))) {
                    try { offline.accept(approvedAccount, result.body.optInt("revision"), token); }
                    catch (Exception unavailable) { /* The online approval is still valid. */ }
                    return;
                }
                forgetAccess();
                showCode(result.ok() ? result.body.optString("status", "locked") : "locked");
            });
        }
    };

    private String cachedAccount(String token) {
        try { return offline.current(token); }
        catch (Exception expired) { return ""; }
    }

    private boolean disconnected() {
        ConnectivityManager network = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        return network != null && network.getActiveNetwork() == null;
    }


    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        PDFBoxResourceLoader.init(getApplicationContext());
        offline=new OxfordClinicalOffline(this,client);
        if(saved!=null){
            pickerAccount=saved.getString("pickerAccount","");
            pickingStudy=saved.getBoolean("pickingStudy");
            studyQuestions=saved.getBoolean("studyQuestions");
            studyCard=saved.getInt("studyCard");
            pendingSource=saved.getParcelable("pendingSource");
            navigationAccount=saved.getString("navigationAccount","");
            try{location=Location.valueOf(saved.getString("location","HOME"));}catch(Exception ignored){location=Location.HOME;}
            chapter=saved.getInt("chapter",0);topic=saved.getInt("topic",-1);
            printedPage=saved.getInt("printedPage",0);
        }
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        state.putBoolean("pickingStudy",pickingStudy);state.putBoolean("studyQuestions",studyQuestions);
        state.putInt("studyCard",studyCard);state.putString("pickerAccount",pickerAccount);state.putParcelable("pendingSource",pendingSource);
        state.putString("navigationAccount",navigationAccount);state.putString("location",location.name());
        state.putInt("chapter",chapter);state.putInt("topic",topic);state.putInt("printedPage",printedPage);
    }
    @Override void screen(String title){localJob++;super.screen(title);}
    @Override void refresh() {
        accessTimer.removeCallbacks(verifyOpenReader);
        screen(BOOK);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { forgetAccess(); signIn(); return; }
        if (disconnected() && useCachedApproval(token)) return;
        message("Checking your Oxford Clinical Medicine approval…");
        call(OxfordClinicalService.ACCESS, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status >= 500) && useCachedApproval(token)) return;
                if (result != null && result.status == 403) forgetAccess();
                message(result != null && result.status == 403 ? "Owner approval is required." :
                        "Could not verify your approval. Reconnect and try again.");
                OwnerUi.button(body, "Retry access check", true, this::refresh);
                return;
            }
            String status = result.body.optString("status", "locked");
            String account = result.body.optString("accountId");
            if ("approved".equals(status) && account.matches("[a-f0-9]{32}")) {
                try { offline.accept(account, result.body.optInt("revision"), token); }
                catch (Exception unavailable) { /* The current online approval is still valid. */ }
                accessGranted(account, token);
            } else {
                forgetAccess();
                showCode(status);
            }
        });
    }

    private boolean useCachedApproval(String token) {
        String account = cachedAccount(token);
        if (account.isEmpty()) return false;
        accessGranted(account, token);
        if (location == Location.HOME && pendingSource == null && notice.getText().length() == 0)
            message("Offline access · reconnect within 30 days to renew approval");
        return true;
    }


    private void forgetAccess(){
        accessTimer.removeCallbacks(verifyOpenReader);offline.revoke();
        approvedAccount=approvedSession=pickerAccount=navigationAccount="";
        pendingSource=null;location=Location.HOME;chapter=0;topic=-1;printedPage=0;
    }
    private void accessGranted(String account,String token){
        approvedAccount=account;approvedSession=token;
        accessTimer.removeCallbacks(verifyOpenReader);accessTimer.postDelayed(verifyOpenReader,60_000L);
        if(!account.equals(navigationAccount)){
            navigationAccount=account;location=Location.HOME;chapter=0;topic=-1;printedPage=0;
        }
        if(!account.equals(pickerAccount)){
            boolean discarded=pendingSource!=null;pickerAccount="";pendingSource=null;
            if(discarded){showCollections();message("Account changed while selecting the PDF. Please select it again.");return;}
        }
        if(pendingSource!=null){importSource(pendingSource);return;}
        if(!validChapter(chapter))chapter=0;
        switch(location){
            case CHAPTER:showChapter(chapter);return;
            case TOPIC:if(validTopic(chapter,topic)){showStudy(chapter,topic,studyCard,studyQuestions);return;}break;
            case ORIGINAL:case ENLARGED:case RECALL:
                if(document().isFile()){readPage(printedPage,location);return;}break;
            case SEARCH:search();return;
            case BOOKMARKS:bookmarks();return;
            default:break;
        }
        showCollections();
    }
    private void showCode(String status){
        screen("Oxford Clinical Medicine · Access");
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,"Oxford Handbook · 11th Edition (2024)",20,OwnerUi.INK,true);
        OwnerUi.text(card,"Separate owner approval required. Short Cases and Long Cases approvals do not unlock this book.",14,OwnerUi.MUTED,false);
        if("pending".equals(status)){
            OwnerUi.text(body,"Awaiting owner approval",20,OwnerUi.INK,true);
            OwnerUi.text(body,"Your one-time code was accepted and cannot be used again. The owner must approve your account.",15,OwnerUi.MUTED,false);
            OwnerUi.button(body,"Check approval",true,this::refresh);return;
        }
        OwnerUi.text(body,"Enter your personal one-time code",18,OwnerUi.INK,true);
        EditText code=new EditText(this);code.setSingleLine(true);
        code.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setHint("XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX-XXXX");
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        code.setFilters(new InputFilter[]{new InputFilter.LengthFilter(39)});
        OwnerUi.styleField(code);body.addView(code);
        OwnerUi.button(body,"Request owner approval",true,()->{
            String candidate=code.getText().toString().replaceAll("[ -]","").trim();
            if(!candidate.matches("(?i)[a-f0-9]{32}")){code.setError("Enter the unique code issued to your account.");return;}
            call(OxfordClinicalService.REQUEST,OxfordClinicalService.changes("code",candidate),response->{
                if(response!=null&&response.ok())showCode(response.body.optString("status","pending"));
                else message(failure(response));
            });
        });
        if("revoked".equals(status))message("Your previous approval was revoked. Request a new code from the owner.");
    }

    private File document(){
        if(!approvedAccount.matches("[a-f0-9]{32}"))throw new IllegalStateException("Approval required");
        File dir=new File(getNoBackupFilesDir(),"oxford-clinical-private-v1");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("Private storage unavailable");
        return new File(dir,approvedAccount+"-eleventh-edition.pdf");
    }
    private void styledScreen(String title,String back){
        screen(title);
        ShortCaseLibraryUi.toolbar(this,back,"",0,null);
        ShortCaseLibraryUi.title(body,title,28);
        OwnerUi.gap(body,10);
    }
    private File studyFile() {
        return new File(document().getParentFile(), approvedAccount + "-topic-study.zip");
    }
    private void pickSource(){pickFile(false);}
    private void pickFile(boolean isStudy){
        if (approvedSession.isEmpty() || !approvedSession.equals(client.session())
                || !approvedAccount.matches("[a-f0-9]{32}")) { refresh(); return; }
        pickerAccount = approvedAccount;
        pickingStudy = isStudy;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(isStudy ? "*/*" : "application/pdf");
        startActivityForResult(intent,isStudy ? PICK_STUDY : PICK_PDF);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request != PICK_PDF && request != PICK_STUDY) return;
        pickingStudy = request == PICK_STUDY;
        pendingSource = result == RESULT_OK && data != null ? data.getData() : null;
        if (pendingSource == null) { pickerAccount = ""; return; }
        // Android can deliver this result before or after onStart. Wait for this
        // foreground session's approval before reading or replacing any account's file.
        if (!pickerAccount.matches("[a-f0-9]{32}")) { pendingSource = null; return; }
        if (foreground) refresh();
    }

    private void importSource(Uri uri) {
        boolean isStudy = pickingStudy;
        File target = isStudy ? studyFile() : document();
        String token = approvedSession;
        screen(isStudy ? "Importing topic study file" : "Importing your book");
        message(isStudy ? "Checking the private topic study file…" : "Verifying the 2024 eleventh edition and all 888 PDF pages…");
        int version=generation;
        worker.execute(()->{
            File stage=null;
            try{
                stage=File.createTempFile("oxford-",".part",target.getParentFile());
                long count=0;
                try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(stage)){
                    if(in==null)throw new IOException("Cannot open selected file");
                    byte[] buffer=new byte[65536];int n;
                    while((n=in.read(buffer))!=-1){
                        count+=n;
                        if(count>192L*1024*1024)throw new IOException("Selected file is too large");
                        out.write(buffer,0,n);
                    }
                    out.getFD().sync();
                }
                if(count<1000000)throw new IOException("Select the complete Oxford PDF or study file.");
                if (isStudy) {
                    if (!OxfordTopicStudy.PACK_HASH.equals(OxfordTopicStudy.digest(stage)))
                        throw new IOException("Select the Oxford Clinical Study 11 ZIP supplied for this edition.");
                } else {
                    OxfordClinicalPdf.verify(stage);
                }
                File pending=stage;
                runOnUiThread(()->{
                    if (!current(version)) { pending.delete(); return; }
                    if (!token.equals(client.session())) { pending.delete(); refresh(); return; }
                    pendingSource = null;
                    pickerAccount = "";
                    try {
                        // POSIX rename atomically replaces the destination on the same filesystem.
                        Os.rename(pending.getPath(), target.getPath());
                    } catch (ErrnoException moveError) {
                        pending.delete();
                        message("Could not save the verified file.");
                        OwnerUi.button(body, "Choose another file", true, ()->pickFile(isStudy));
                        return;
                    }
                    if (location == Location.TOPIC && validTopic(chapter, topic)) {
                        showStudy(chapter, topic, studyCard, studyQuestions);
                    } else showCollections();
                });
            }catch(Exception error){
                if(stage!=null)stage.delete();
                String msg=error.getMessage();
                runOnUiThread(()->{if(current(version)){pendingSource=null;pickerAccount="";message(msg==null?"File import failed":msg);OwnerUi.button(body,"Choose another file",true,()->pickFile(isStudy));}});
            }
        });
    }

    private boolean validChapter(int c){return c>=0&&c<CHAPTERS.length;}
    private boolean validTopic(int c,int t){return validChapter(c)&&t>=0&&t<CHAPTERS[c].topics.size();}
    private boolean canRead(int version){return current(version)&&!approvedSession.isEmpty()&&approvedSession.equals(client.session());}
    private android.content.SharedPreferences prefs(){return getPreferences(MODE_PRIVATE);}
    private String key(String field){return "oxford."+approvedAccount+"."+field;}
    private String topicKey(int c,int t){return key("reviewed."+c+"."+t);}
    private int icon(int c){return validChapter(c)?CHAPTERS[c].icon:R.drawable.sc_collections;}
    private String chapterName(int c){return validChapter(c)?CHAPTERS[c].title:"Front matter";}
    private String activeTitle(){return validTopic(chapter,topic)?CHAPTERS[chapter].topics.get(topic).title:chapterName(chapter);}
    private void showCollections(){
        location=Location.HOME;topic=-1;
        styledScreen("Oxford Clinical Medicine","Exam");
        OwnerUi.text(body,"11th edition · 2024 · 888 PDF pages",15,OwnerUi.MUTED,false);
        OwnerUi.text(body,"20 chapters · "+OxfordClinicalIndex.TOPIC_COUNT+" indexed entries",14,OwnerUi.TEAL,true);
        OwnerUi.gap(body,12);
        boolean pdf = document().isFile(), deck = studyFile().isFile();
        if (pdf || deck) {
            OwnerUi.text(body, deck ? "Your topic study file is ready offline." : "Topic study is available from your private PDF.",14,OwnerUi.TEAL,true);
            if (prefs().contains(key("page"))) {
                int last = prefs().getInt(key("page"),0);
                int c = OxfordClinicalIndex.chapterAt(last), t = prefs().getInt(key("topic"),-1);
                String label = validTopic(c,t) ? CHAPTERS[c].topics.get(t).title : chapterName(c);
                ShortCaseLibraryUi.resume(body,label+" · "+OxfordClinicalIndex.pageLabel(last),()->resume(last));
                OwnerUi.gap(body,12);
            }
        } else {
            LinearLayout card = OwnerUi.card(body);
            OwnerUi.text(card,"Set up offline study",20,OwnerUi.INK,true);
            OwnerUi.text(card,"Choose the Oxford topic study ZIP for notes and question cards, or import your matching 11th-edition PDF for study and Original print.",14,OwnerUi.MUTED,false);
        }
        if (!deck) OwnerUi.button(body,"Import topic study file",!pdf,()->pickFile(true));
        if (!pdf) OwnerUi.button(body,"Import Oxford Clinical Medicine PDF",false,this::pickSource);
        ShortCaseLibraryUi.searchAction(body,"Search topics or the entire book",this::search);
        OwnerUi.gap(body,8);
        ShortCaseLibraryUi.searchAction(body,"Saved pages and revision",this::bookmarks);
        OwnerUi.gap(body,14);
        ShortCaseLibraryUi.title(body,"System and topic collections",22);
        LinearLayout rows=ShortCaseLibraryUi.rows(body);
        for(int i=0;i<CHAPTERS.length;i++){
            final int c=i;OxfordClinicalIndex.Chapter group=CHAPTERS[i];
            ShortCaseLibraryUi.row(rows,group.title,group.topics.size()+" index entries · p. "+group.start+"–"+group.end,
                    group.icon,ShortCaseLibraryUi.tint(group.icon),i<20?String.format(Locale.ROOT,"%02d",i+1):"",()->showChapter(c));
        }
        OwnerUi.gap(body,12);
        OwnerUi.button(body,"Front matter and full contents",false,()->{chapter=-1;topic=-1;readPage(-9,Location.ORIGINAL);});
        if(document().isFile())OwnerUi.button(body,"Replace my personal PDF",false,this::pickSource);
        OwnerUi.text(body,"Study material follows the 2024 edition. Check current guidance before using it in patient care.",13,OwnerUi.MUTED,false);
    }
    private void showChapter(int c){
        if(!validChapter(c)){showCollections();return;}
        chapter=c;topic=-1;location=Location.CHAPTER;
        OxfordClinicalIndex.Chapter group=CHAPTERS[c];
        styledScreen(group.title,"Oxford");
        OwnerUi.text(body,group.topics.size()+" topics and index entries · Printed p. "+group.start+"–"+group.end,14,OwnerUi.MUTED,false);
        if(document().isFile()) OwnerUi.button(body,"Open original chapter",false,()->{topic=-1;readPage(group.start,Location.ORIGINAL);});
        OwnerUi.button(body,"Search within this chapter",false,()->searchChapter(c));
        int revised=0;
        for(int i=0;i<group.topics.size();i++)if(prefs().getBoolean(topicKey(c,i),false))revised++;
        OwnerUi.text(body,revised+" of "+group.topics.size()+" revised",14,OwnerUi.TEAL,true);
        final LinearLayout[] rows={null};
        ShortCaseLibraryUi.filter(body,"Find a topic in this chapter","",query->{if(rows[0]!=null)fillTopics(rows[0],c,query);});
        OwnerUi.gap(body,10);rows[0]=ShortCaseLibraryUi.rows(body);fillTopics(rows[0],c,"");
    }
    private void fillTopics(LinearLayout rows,int c,String query){
        rows.removeAllViews();OxfordClinicalIndex.Chapter group=CHAPTERS[c];String term=OxfordClinicalIndex.normal(query);
        int matches=0;
        for(int i=0;i<group.topics.size();i++){
            final int t=i;OxfordClinicalIndex.Topic item=group.topics.get(i);
            if(!OxfordClinicalIndex.normal(item.title).contains(term))continue;
            String reviewed=prefs().getBoolean(topicKey(c,t),false)?" · Revised":"";
            ShortCaseLibraryUi.row(rows,item.title,OxfordClinicalIndex.pageLabel(item.page)+reviewed,0,0,
                    String.format(Locale.ROOT,"%02d",i+1),()->topicMenu(c,t));matches++;
        }
        if(matches==0)OwnerUi.text(rows,"No matching topics",15,OwnerUi.MUTED,false);
    }
    private void topicMenu(int c,int t){
        showStudy(c,t,0,false);
    }

    private void showStudy(int c, int t, int index, boolean questions) {
        if (!validTopic(c,t)) { showChapter(c); return; }
        chapter = c; topic = t; location = Location.TOPIC;
        studyQuestions = questions; studyCard = index;
        OxfordClinicalIndex.Chapter group = CHAPTERS[c];
        OxfordClinicalIndex.Topic item = group.topics.get(t);
        printedPage = item.page;
        styledScreen(item.title,"Topics");
        OwnerUi.text(body,group.title+" · "+OxfordClinicalIndex.pageLabel(item.page),14,OwnerUi.MUTED,false);
        prefs().edit().putInt(key("page"),item.page).putInt(key("topic"),t)
                .putInt(key("studyCard"),index).putString(key("mode"),questions?"QUESTIONS":"NOTES").apply();
        if (item.title.equals("Medicine and...") || item.title.equals("Special populations")) {
            int children = item.title.equals("Special populations") ? 2 : 5;
            LinearLayout rows = ShortCaseLibraryUi.rows(body);
            for (int i=t+1;i<=t+children;i++) {
                final int child=i;
                ShortCaseLibraryUi.row(rows,group.topics.get(i).title,"Open topic",0,0,"",()->topicMenu(c,child));
            }
        } else if (c == 20) {
            OwnerUi.text(body,"Find an indexed topic by name or open the alphabetical pages in Original print.",15,OwnerUi.INK,false);
            OwnerUi.button(body,"Find a topic",true,this::search);
        } else if (studyFile().isFile() || document().isFile()) {
            showStudyCards(c,t,index,questions);
        } else {
            OwnerUi.text(body,"Choose the topic study ZIP or your matching Oxford PDF to open the notes and questions offline.",15,OwnerUi.INK,false);
            OwnerUi.button(body,"Import topic study file",true,()->pickFile(true));
        }
        if (document().isFile()) {
            LinearLayout rows=ShortCaseLibraryUi.rows(body);
            ShortCaseLibraryUi.row(rows,"Original print","Open printed page "+item.page,R.drawable.exam_book,0xffe4f4ed,"",()->readPage(item.page,Location.ORIGINAL));
            ShortCaseLibraryUi.row(rows,"Enlarged print","Read the full page as text",R.drawable.sc_collections,0xffe6f2fa,"",()->readPage(item.page,Location.ENLARGED));
        } else OwnerUi.button(body,"Import PDF for Original print",false,this::pickSource);
        boolean revised=prefs().getBoolean(topicKey(c,t),false);
        OwnerUi.button(body,revised?"Mark for revision again":"Mark topic revised",false,()->{
            prefs().edit().putBoolean(topicKey(c,t),!revised).apply();showStudy(c,t,studyCard,studyQuestions);
        });
        if(t>0)OwnerUi.button(body,"← Previous topic",false,()->topicMenu(c,t-1));
        if(t+1<group.topics.size())OwnerUi.button(body,"Next topic →",false,()->topicMenu(c,t+1));
    }

    private void showStudyCards(int c,int t,int requested,boolean questions) {
        String id=c+"-"+t, title=CHAPTERS[c].topics.get(t).title;
        List<OxfordTopicStudy.Section> sections;
        try { sections = study.sections(this,id); }
        catch (Exception invalid) { message("This topic’s study index could not be opened."); return; }
        studyCard = Math.max(0,Math.min(requested,sections.size()-1));
        final int at = studyCard;
        OxfordTopicStudy.Section section=sections.get(at);
        LinearLayout modes=OwnerUi.row(this);body.addView(modes);
        rowButton(modes,"Topic notes",!questions,()->showStudy(c,t,at,false));
        rowButton(modes,"Study questions",questions,()->showStudy(c,t,at,true));
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,(questions?"Question ":"Section ")+(at+1)+" of "+sections.size()+" · "+OxfordClinicalIndex.pageLabel(section.page),13,OwnerUi.MUTED,false);
        OwnerUi.text(card,questions?OxfordTopicStudy.question(title,section.label):section.label,
                20,questions?0xff992637:OwnerUi.INK,true);
        LinearLayout answer=OwnerUi.column(this);
        File pdf=document(), pack=studyFile();
        Runnable load=()->loadAnswer(answer,id,at,section,pack,pdf,questions);
        if (questions) {
            answer.setVisibility(View.GONE);
            Button toggle=OwnerUi.button(card,"Reveal answer",true,()->{});
            toggle.setOnClickListener(v->{
                boolean open=answer.getVisibility()!=View.VISIBLE;
                answer.setVisibility(open?View.VISIBLE:View.GONE);
                toggle.setText(open?"Hide answer":"Reveal answer");
                if(open && answer.getChildCount()==0)load.run();
            });
        }
        card.addView(answer);
        if(!questions)load.run();
        if(sections.size()>1){
            LinearLayout nav=OwnerUi.row(this);body.addView(nav);
            if(at>0)rowButton(nav,"← Previous",false,()->showStudy(c,t,at-1,questions));
            if(at+1<sections.size())rowButton(nav,"Next →",true,()->showStudy(c,t,at+1,questions));
            OwnerUi.button(body,"Choose a section",false,()->{
                String[] names=new String[sections.size()];
                for(int i=0;i<names.length;i++)names[i]=(i+1)+". "+sections.get(i).label;
                showDialog(new AlertDialog.Builder(this).setTitle(title).setItems(names,(dialog,i)->showStudy(c,t,i,questions)));
            });
        }
    }

    private void loadAnswer(LinearLayout answer,String id,int at,OxfordTopicStudy.Section section,
                            File pack,File pdf,boolean questions) {
        final int version=generation, job=localJob;
        OwnerUi.text(answer,"Opening section…",14,OwnerUi.MUTED,false);
        worker.execute(()->{
            if (job != localJob) return;
            try {
                OxfordTopicStudy.Answer result=study.read(id,at,section,pack,pdf);
                runOnUiThread(()->{
                    if(!canRead(version)){if(result.image!=null)result.image.recycle();return;}
                    answer.removeAllViews();
                    if(result.image!=null){
                        if(questions)OwnerUi.text(answer,"Source answer",15,0xff174f8f,true);
                        ImageView image=new ImageView(this);image.setAdjustViewBounds(true);
                        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        image.setContentDescription(section.label+" · "+OxfordClinicalIndex.pageLabel(section.page));
                        image.setImageBitmap(result.image);answer.addView(image,-1,-2);
                        OwnerUi.button(answer,"Enlarge excerpt",false,()->{
                            ScrollView vertical=new ScrollView(this);
                            HorizontalScrollView horizontal=new HorizontalScrollView(this);
                            ImageView zoomed=new ImageView(this);zoomed.setAdjustViewBounds(true);
                            zoomed.setImageBitmap(result.image);
                            horizontal.addView(zoomed,Math.max(dp(640),getResources().getDisplayMetrics().widthPixels),-2);
                            vertical.addView(horizontal);
                            showDialog(new AlertDialog.Builder(this).setTitle(section.label).setView(vertical).setPositiveButton("Close",null));
                        });
                    }else{
                        TextView note=OwnerUi.text(answer,result.text,18,questions?0xff174f8f:OwnerUi.INK,false);
                        note.setTextIsSelectable(true);note.setLineSpacing(dp(3),1.06f);
                    }
                });
            }catch(Exception failure){
                runOnUiThread(()->{if(canRead(version)){
                    answer.removeAllViews();
                    OwnerUi.text(answer,"This section needs the matching Oxford study file or PDF.",14,OwnerUi.MUTED,false);
                    OwnerUi.button(answer,"Import topic study file",false,()->pickFile(true));
                }});
            }
        });
    }

    private void resume(int page){
        chapter=OxfordClinicalIndex.chapterAt(page);topic=prefs().getInt(key("topic"),-1);
        if(!validTopic(chapter,topic)||CHAPTERS[chapter].topics.get(topic).page>page||CHAPTERS[chapter].topicEnd(topic)<page)topic=-1;
        String saved=prefs().getString(key("mode"),"ORIGINAL");
        if(validTopic(chapter,topic) && ("QUESTIONS".equals(saved)||"NOTES".equals(saved)||"RECALL".equals(saved))){
            showStudy(chapter,topic,prefs().getInt(key("studyCard"),0),!"NOTES".equals(saved));return;
        }
        Location mode=Location.ORIGINAL;
        try{mode=Location.valueOf(prefs().getString(key("mode"),"ORIGINAL"));}catch(Exception ignored){}
        readPage(page,mode==Location.ENLARGED||mode==Location.RECALL?mode:Location.ORIGINAL);
    }
    private void openResult(int page){chapter=OxfordClinicalIndex.chapterAt(page);topic=-1;readPage(page,Location.ORIGINAL);}
    private void readPage(int page,Location mode){
        if(mode==Location.RECALL && validTopic(chapter,topic)){showStudy(chapter,topic,0,true);return;}
        if(mode==Location.RECALL){readPage(page,Location.ENLARGED);return;}
        if(page< -9||page>OxfordClinicalIndex.LAST){showCollections();return;}
        if(!document().isFile()){showCollections();message("Import your own matching PDF to open this page.");return;}
        int next=OxfordClinicalIndex.chapterAt(page);
        if(next!=chapter||!validTopic(chapter,topic)||page<CHAPTERS[chapter].topics.get(topic).page||page>CHAPTERS[chapter].topicEnd(topic))topic=-1;
        chapter=next;printedPage=page;location=mode;
        prefs().edit().putInt(key("page"),page).putInt(key("topic"),topic).putString(key("mode"),mode.name()).apply();
        styledScreen(activeTitle(),"Topics");
        OwnerUi.text(body,OxfordClinicalIndex.pageLabel(page)+" · PDF "+(OxfordClinicalIndex.physicalIndex(page)+1)+" / 888",14,OwnerUi.TEAL,true);
        LinearLayout controls=OwnerUi.row(this);body.addView(controls);
        rowButton(controls,"Original",mode==Location.ORIGINAL,()->readPage(page,Location.ORIGINAL));
        rowButton(controls,"Text",mode==Location.ENLARGED,()->readPage(page,Location.ENLARGED));
        if(validTopic(chapter,topic))rowButton(controls,"Study questions",false,()->showStudy(chapter,topic,0,true));
        final String savedKey=key("bookmark."+page);
        boolean marked=prefs().getBoolean(savedKey,false);
        OwnerUi.button(body,marked?"Remove bookmark":"Bookmark this page",false,()->{prefs().edit().putBoolean(savedKey,!marked).apply();readPage(page,mode);});
        if(mode==Location.ORIGINAL){
            LinearLayout sizes=OwnerUi.row(this);body.addView(sizes);
            rowButton(sizes,"Zoom −",false,()->{zoom=Math.max(1f,zoom/1.25f);readPage(page,mode);});
            rowButton(sizes,"Zoom +",false,()->{zoom=Math.min(3f,zoom*1.25f);readPage(page,mode);});
        }else if(mode==Location.ENLARGED){
            LinearLayout sizes=OwnerUi.row(this);body.addView(sizes);
            rowButton(sizes,"A−",false,()->{fontSize=Math.max(16,fontSize-2);readPage(page,mode);});
            rowButton(sizes,"A+",false,()->{fontSize=Math.min(32,fontSize+2);readPage(page,mode);});
        }
        if(mode==Location.ENLARGED){
            OwnerUi.text(body,"Extracted text may change the layout of tables or medical symbols. Verify against Original print.",13,OwnerUi.MUTED,false);
        }
        int version=generation;
        File source=document();
        message(mode==Location.ORIGINAL?"Rendering the original page…":"Reading text from your local PDF…");
        worker.execute(()->{
            if(mode==Location.ORIGINAL){
                Bitmap image=null;
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page sheet=pdf.openPage(OxfordClinicalIndex.physicalIndex(page))){
                    int width=1500,height=Math.max(1,(int)((long)width*sheet.getHeight()/sheet.getWidth()));
                    image=Bitmap.createBitmap(width,Math.min(height,3200),Bitmap.Config.ARGB_8888);
                    image.eraseColor(Color.WHITE);sheet.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    final Bitmap ready=image;
                    runOnUiThread(()->{
                        if(!canRead(version)){ready.recycle();return;}message("");
                        ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setImageBitmap(ready);
                        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        HorizontalScrollView horizontal=new HorizontalScrollView(this);horizontal.setFillViewport(true);
                        int scaled=Math.max(1,Math.round((getResources().getDisplayMetrics().widthPixels-dp(32))*zoom));
                        horizontal.addView(view,new android.widget.FrameLayout.LayoutParams(scaled,-2));body.addView(horizontal);
                        navigation(page,mode);
                    });
                }catch(Exception error){if(image!=null)image.recycle();runOnUiThread(()->{if(canRead(version)){message("Cannot render original page.");navigation(page,mode);}});}
            }else{
                try{
                    String value=OxfordClinicalPdf.readPage(source,page);
                    runOnUiThread(()->{
                        if(!canRead(version))return;message("");
                        String display=value.trim().isEmpty()?"No extractable text on this page. Open Original print to view it.":value;
                        TextView answer=OwnerUi.text(body,display,fontSize,OwnerUi.INK,false);
                        answer.setTextIsSelectable(true);answer.setLineSpacing(dp(5),1.12f);
                        navigation(page,mode);
                    });
                }catch(Exception error){runOnUiThread(()->{if(canRead(version)){message("Enlarged text unavailable; try Original print.");navigation(page,mode);}});}
            }
        });
    }
    private void rowButton(LinearLayout row,String title,boolean primary,Runnable action){
        Button button=OwnerUi.button(row,title,primary,action);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1f);params.topMargin=dp(8);button.setLayoutParams(params);
    }
    private void navigation(int page,Location mode){
        LinearLayout actions=OwnerUi.row(this);body.addView(actions);
        if(page> -9)rowButton(actions,"← Previous",false,()->readPage(page-1,mode));
        rowButton(actions,"Go to page",false,this::goToPage);
        if(page<OxfordClinicalIndex.LAST)rowButton(actions,"Next →",false,()->readPage(page+1,mode));
        if(validTopic(chapter,topic)){
            final int c=chapter,t=topic;
            if(t+1<CHAPTERS[c].topics.size())OwnerUi.button(body,"Next topic →",false,()->topicMenu(c,t+1));
            OwnerUi.button(body,"Back to topic",false,()->topicMenu(c,t));
        }else if(validChapter(chapter))OwnerUi.button(body,"Back to chapter index",false,()->showChapter(chapter));
        OwnerUi.button(body,"All chapters",false,this::showCollections);
    }
    private void goToPage(){
        EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setHint("Printed page 0–878");
        showDialog(new AlertDialog.Builder(this).setTitle("Go to printed page").setView(field)
            .setNegativeButton("Cancel",null).setPositiveButton("Open",(d,w)->{
                try{int p=Integer.parseInt(field.getText().toString());if(p<0||p>878)throw new Exception();openResult(p);}
                catch(Exception invalid){message("Enter a printed page from 0 to 878.");}
            }));
    }
    private void search(){searchChapter(-1);}
    private void searchChapter(int scope){
        location=Location.SEARCH;topic=-1;
        styledScreen(scope<0?"Search Oxford":"Search "+chapterName(scope),"Oxford");
        OwnerUi.text(body,"Find a topic instantly, or search the text of your imported book offline.",14,OwnerUi.MUTED,false);
        final LinearLayout[] results={null};
        EditText query=ShortCaseLibraryUi.filter(body,"Search clinical topics","",value->{if(results[0]!=null)titleResults(results[0],scope,value);});
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
        OwnerUi.button(body,scope<0?"Search entire PDF text":"Search chapter PDF text",true,()->fullText(scope,query.getText().toString()));
        OwnerUi.gap(body,10);results[0]=ShortCaseLibraryUi.rows(body);
        OwnerUi.text(results[0],"Enter a topic, condition, abbreviation or keyword.",14,OwnerUi.MUTED,false);
    }
    private void titleResults(LinearLayout rows,int scope,String query){
        rows.removeAllViews();String term=OxfordClinicalIndex.normal(query);
        if(term.isEmpty()){OwnerUi.text(rows,"Enter a topic name.",14,OwnerUi.MUTED,false);return;}
        int matches=0;
        for(int i=0;i<CHAPTERS.length;i++){
            if(scope>=0&&scope!=i)continue;
            final int c=i;OxfordClinicalIndex.Chapter group=CHAPTERS[i];
            for(int k=0;k<group.topics.size();k++){
                final int t=k;OxfordClinicalIndex.Topic item=group.topics.get(k);
                if(!OxfordClinicalIndex.normal(item.title+" "+group.title).contains(term))continue;
                if(matches++>=120)continue;
                ShortCaseLibraryUi.row(rows,item.title,group.title+" · p. "+item.page,0,0,"",()->topicMenu(c,t));
            }
        }
        if(matches==0)OwnerUi.text(rows,"No matching titles. Try searching the full PDF text.",14,OwnerUi.MUTED,false);
        else if(matches>120)OwnerUi.text(rows,"Showing first 120 results. Refine your search.",14,OwnerUi.MUTED,false);
    }
    private void fullText(int scope,String query){
        String term=OxfordClinicalIndex.normal(query);
        if(term.length()<2){message("Enter at least two characters.");return;}
        if(!document().isFile()){message("Import your personal PDF first.");return;}
        location=Location.SEARCH;styledScreen("Search results","Search");
        OwnerUi.text(body,query,20,OwnerUi.INK,true);
        OwnerUi.button(body,"Back to search",false,()->searchChapter(scope));
        int version=generation,job=localJob;File source=document();
        int first=scope<0?-9:CHAPTERS[scope].start,last=scope<0?OxfordClinicalIndex.LAST:CHAPTERS[scope].end;
        message("Searching local PDF text…");
        worker.execute(()->{
            try{
                OxfordClinicalPdf.SearchResult result=OxfordClinicalPdf.search(source,first,last,term,()->job!=localJob||Thread.currentThread().isInterrupted());
                runOnUiThread(()->{
                    if(!canRead(version))return;message("");
                    OwnerUi.text(body,result.total+" matching pages"+(result.total>result.pages.size()?" · showing first "+result.pages.size():""),15,OwnerUi.MUTED,false);
                    LinearLayout rows=ShortCaseLibraryUi.rows(body);
                    for(int page:result.pages)ShortCaseLibraryUi.row(rows,OxfordClinicalIndex.pageLabel(page),chapterName(OxfordClinicalIndex.chapterAt(page)),0,0,"",()->openResult(page));
                });
            }catch(Exception error){runOnUiThread(()->{if(canRead(version))message("PDF text search unavailable. Try a topic search or Original print.");});}
        });
    }
    private void bookmarks(){
        location=Location.BOOKMARKS;styledScreen("Saved pages and revision","Oxford");
        int count=0;
        for(int c=0;c<CHAPTERS.length;c++)for(int t=0;t<CHAPTERS[c].topics.size();t++)if(prefs().getBoolean(topicKey(c,t),false))count++;
        OwnerUi.text(body,count+" indexed topics marked revised",17,OwnerUi.TEAL,true);
        LinearLayout rows=ShortCaseLibraryUi.rows(body);int saved=0;
        for(int p=-9;p<=OxfordClinicalIndex.LAST;p++)if(prefs().getBoolean(key("bookmark."+p),false)){
            final int page=p;ShortCaseLibraryUi.row(rows,OxfordClinicalIndex.pageLabel(p),chapterName(OxfordClinicalIndex.chapterAt(p)),0,0,"",()->openResult(page));saved++;
        }
        if(saved==0)OwnerUi.text(rows,"No bookmarked pages yet.",15,OwnerUi.MUTED,false);
    }
    @Override public void onBackPressed(){
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){super.onBackPressed();return;}
        switch(location){
            case ORIGINAL:case ENLARGED:case RECALL:
                if(validTopic(chapter,topic))showStudy(chapter,topic,studyCard,studyQuestions);else if(validChapter(chapter))showChapter(chapter);else showCollections();return;
            case TOPIC:showChapter(chapter);return;
            case CHAPTER:case SEARCH:case BOOKMARKS:showCollections();return;
            default:super.onBackPressed();
        }
    }
    @Override protected void onStop(){
        localJob++;accessTimer.removeCallbacks(verifyOpenReader);approvedAccount=approvedSession="";super.onStop();
    }
}
