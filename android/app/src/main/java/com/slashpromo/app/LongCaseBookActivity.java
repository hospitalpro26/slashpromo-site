package com.slashpromo.app;

import android.system.ErrnoException;
import android.system.Os;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import java.io.*;
import java.util.*;
import org.json.*;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

/**
 * First-review collection: ABM Abdullah, Long Cases in Clinical Medicine (First Edition).
 * No copyrighted book bytes or medical answers are bundled in the APK.
 * Members with Long Cases access can import their own PDF into the private library.
 */
public final class LongCaseBookActivity extends ShortCaseScreen {
    private static final int PICK_PDF=301;
    private static final String BOOK="Long Cases in Clinical Medicine";
    private static final String[] CASES={
        "Bronchial Asthma","Chronic Bronchitis","Chronic Obstructive Pulmonary Disease (COPD)",
        "Chronic Bronchitis with Emphysema","Chronic Bronchitis with Cor Pulmonale",
        "Bronchiectasis","Pleural Effusion (Tubercular)","Lung Abscess",
        "Bronchial Carcinoma","Consolidation","Pneumothorax",
        "Collapse of the Lung","Superior Vena Cava (SVC) Obstruction",
        "Diffuse Parenchymal Lung Disease (DPLD)","Cystic Fibrosis",
        "Mitral Stenosis",
        "Mitral Regurgitation",
        "Mixed Mitral Stenosis with Mitral Regurgitation",
        "Aortic Stenosis",
        "Aortic Regurgitation",
        "Mixed Aortic Stenosis and Regurgitation",
        "Congestive Cardiac Failure with Valvular Lesion",
        "Hypertension",
        "Subacute Bacterial Endocarditis",
        "Rheumatic Fever",
        "Eisenmenger’s Syndrome",
        "Tetralogy of Fallot",
        "Ventricular Septal Defect (VSD)",
        "Atrial Septal Defect (ASD)",
        "Patent Ductus Arteriosus (PDA)",
        "Coarctation of Aorta",
        "Hypertrophic Cardiomyopathy",
        "Chronic Duodenal Ulcer",
        "Chronic Duodenal Ulcer with Pyloric Stenosis",
        "Carcinoma of the Stomach",
        "Carcinoma Head of the Pancreas",
        "Inflammatory Bowel Disease",
        "Ileocecal Tuberculosis",
        "Carcinoma of Colon",
        "Obstructive Jaundice",
        "Acute Viral Hepatitis",
        "Chronic Liver Disease (Cirrhosis of Liver)",
        "Liver Abscess",
        "Primary Biliary Cirrhosis",
        "Hepatoma",
        "Secondaries in the Liver",
        "Hemochromatosis",
        "Budd-Chiari Syndrome",
        "Nephrotic Syndrome",
        "Post-Streptococcal Glomerulonephritis",
        "Polycystic Kidney Disease",
        "Chronic Kidney Disease (Diabetic Nephropathy)",
        "Hypertension with Chronic Kidney Disease",
        "Lupus Nephritis",
        "Pyrexia of Unknown Origin in Hemodialysis Patient",
        "Systemic Lupus Erythematosus",
        "Rheumatoid Arthritis",
        "Dermatomyositis",
        "Ankylosing Spondylitis",
        "Systemic Sclerosis",
        "Juvenile Idiopathic Arthritis",
        "Hemophilic Arthritis",
        "Parkinsonism",
        "Motor Neuron Disease",
        "Multiple Sclerosis",
        "Cerebrovascular Disease",
        "Friedreich’s Ataxia",
        "Peripheral Neuropathy",
        "Guillain-Barré Syndrome",
        "Chronic Inflammatory Demyelinating Polyneuropathy",
        "Myasthenia Gravis",
        "Spastic Paraplegia (Cord Compression)",
        "Transverse Myelitis",
        "Myopathy",
        "Wilson’s Disease",
        "Intracranial Space Occupying Lesion",
        "Hypothyroidism",
        "Graves’ Disease (with Thyrotoxicosis)",
        "Cushing’s Syndrome",
        "Addison’s Disease",
        "Hypopituitarism (due to Sheehan’s Syndrome)",
        "Acromegaly",
        "Diabetes Mellitus",
        "Obesity",
        "Short Stature",
        "Multiple Endocrine Neoplasia",
        "Chronic Myeloid Leukemia",
        "Chronic Lymphatic Leukemia",
        "Lymphoma",
        "Aplastic Anemia",
        "Hereditary Hemolytic Anemia",
        "Idiopathic Thrombocytopenic Purpura",
        "Henoch-Schönlein Purpura",
        "Hemophilia",
        "Anemia",
        "Exfoliative Dermatitis or Erythroderma",
        "Psoriasis",
        "Darier’s Disease or Keratosis Follicularis",
        "Post Kala-Azar Dermal Leishmaniasis",
        "Lepromatous Leprosy",
        "Pityriasis Rubra Pilaris",
        "Pemphigus Vulgaris",
        "Bullous Pemphigoid",
        "Lichen Planus",
        "Arsenicosis",
        "Leg Ulcer (Venous Ulcer)",
        "Leukocytoclastic Vasculitis (Small Vessel Vasculitis)",
        "Erythema Nodosum",
        "Kala-azar",
        "Pyrexia of Unknown Origin",
        "Takayasu’s Disease",
        "Pyrexia of Unknown Origin (HIV/AIDS)"
    };
    private static final int[] START={59,72,77,84,89,94,99,109,114,123,132,139,143,147,154,162,175,181,183,189,196,199,208,217,224,231,235,240,244,248,252,257,263,271,274,279,283,293,296,305,311,320,338,343,348,353,356,361,367,374,379,384,396,401,404,409,421,434,441,448,455,460,469,479,487,495,507,511,518,524,527,533,542,546,554,558,565,573,583,591,597,601,608,619,623,627,633,638,642,651,655,660,668,672,677,687,695,707,715,721,733,740,748,753,759,763,767,771,777,785,790,793};
    private static final int[] END={71,76,83,88,93,98,108,113,122,131,138,142,146,153,157,174,180,182,188,195,198,207,216,223,230,234,239,243,247,251,256,260,270,273,278,282,292,295,302,310,319,337,342,347,352,355,360,364,373,378,383,395,400,403,406,420,433,440,447,454,459,466,478,486,494,506,510,517,523,526,532,541,545,553,557,562,572,582,590,596,600,607,618,622,626,630,637,641,650,654,659,667,671,676,683,694,706,714,720,732,739,747,752,758,762,766,770,774,784,789,792,805};
    private static final int CARDIO_START=15;
    enum SystemGroup {
        RESPIRATORY("respiratory","Respiratory",0,CARDIO_START,R.drawable.sc_lung,LongCaseService.RESPIRATORY),
        CARDIOVASCULAR("cardiovascular","Cardiovascular",CARDIO_START,32,R.drawable.sc_heart,LongCaseService.CARDIOVASCULAR),
        GASTROENTEROLOGY("gastroenterology","Gastroenterology",32,39,R.drawable.sc_gut,LongCaseService.studyPath("gastroenterology")),
        HEPATOBILIARY("hepatobiliary","Hepatobiliary",39,48,R.drawable.sc_liver,LongCaseService.studyPath("hepatobiliary")),
        NEPHROLOGY("nephrology","Nephrology",48,55,R.drawable.sc_kidney,LongCaseService.studyPath("nephrology")),
        RHEUMATOLOGY("rheumatology","Rheumatology",55,62,R.drawable.sc_joint,LongCaseService.studyPath("rheumatology")),
        NEUROLOGY("neurology","Neurology",62,76,R.drawable.sc_neuron,LongCaseService.studyPath("neurology")),
        ENDOCRINOLOGY("endocrinology","Endocrinology",76,86,R.drawable.sc_thyroid,LongCaseService.studyPath("endocrinology")),
        HEMATOLOGY("hematology","Hematology",86,95,R.drawable.sc_blood,LongCaseService.studyPath("hematology")),
        DERMATOLOGY("dermatology","Dermatology",95,108,R.drawable.sc_skin,LongCaseService.studyPath("dermatology")),
        MISCELLANEOUS("miscellaneous","Miscellaneous",108,112,R.drawable.sc_clinical,LongCaseService.studyPath("miscellaneous"));
        final String id,label,path;final int first,end,icon;
        SystemGroup(String id,String label,int first,int end,int icon,String path){
            this.id=id;this.label=label;this.first=first;this.end=end;this.icon=icon;this.path=path;
        }
        int count(){return end-first;}
        boolean contains(int index){return index>=first&&index<end;}
        String display(){return this==RESPIRATORY||this==CARDIOVASCULAR||this==HEPATOBILIARY?label+" System":label;}
        static SystemGroup of(int index){for(SystemGroup group:values())if(group.contains(index))return group;throw new IllegalArgumentException("Invalid long case");}
        static SystemGroup fromId(String id){for(SystemGroup group:values())if(group.id.equals(id))return group;return RESPIRATORY;}
    }
    private SystemGroup system=SystemGroup.RESPIRATORY;
    private enum Location { HOME, CASES, CASE, ORIGINAL, ENLARGED, QUESTIONS, SEARCH, RESULTS, STUDY, STUDY_SEARCH, COLLECTION_SEARCH, DOWNLOADS }
    private Location location = Location.HOME;
    private String navigationAccount = "";
    private String approvedAccount = "";
    private String approvedSession = "";
    private String pickerAccount = "";
    private Uri pendingSource;
    private LongCaseOffline offline;
    private final Handler accessTimer = new Handler(Looper.getMainLooper());
    private final Runnable verifyOpenReader = new Runnable() {
        @Override public void run() {
            if (!foreground || approvedSession.isEmpty() || !requireExamAccess()) return;
            accessTimer.postDelayed(this, 60_000L);
            String token = approvedSession;
            if (!token.equals(client.session())) { refresh(); return; }
            if (disconnected()) {
                if (!approvedAccount.equals(cachedAccount(token))) refresh();
                return;
            }
            call(LongCaseService.ACCESS, null, result -> {
                if (result == null || result.status >= 500) {
                    if (!approvedAccount.equals(cachedAccount(token))) refresh();
                    return;
                }
                if (result.ok() && "approved".equals(result.body.optString("status"))
                        && approvedAccount.equals(result.body.optString("accountId"))) {
                    return;
                }
                clearExamState();
                showExamLock();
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

    private int activeCase = -1;
    private int printedPage = START[0];
    private boolean largeStudy;
    private int studyQuestion;
    private static final int MAX_QUESTIONS=60;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        PDFBoxResourceLoader.init(getApplicationContext());
        offline = new LongCaseOffline(this, client);
        if (saved != null) {
            pickerAccount = saved.getString("longcase.pickerAccount", "");
            pendingSource = saved.getParcelable("pendingSource");
            navigationAccount = saved.getString("navigationAccount", "");
            location = Location.valueOf(saved.getString("location", Location.HOME.name()));
            activeCase = saved.getInt("activeCase", -1);
            printedPage = saved.getInt("printedPage", START[0]);
            largeStudy = saved.getBoolean("largeStudy",false);
            studyQuestion = saved.getInt("studyQuestion",0);
            system=SystemGroup.fromId(saved.getString("system",saved.getBoolean("cardio",false)?"cardiovascular":"respiratory"));
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("longcase.pickerAccount", pickerAccount);
        state.putParcelable("pendingSource", pendingSource);
        state.putString("navigationAccount", navigationAccount);
        state.putString("location", location.name());
        state.putInt("activeCase", activeCase);
        state.putInt("printedPage", printedPage);
        state.putBoolean("largeStudy",largeStudy);
        state.putInt("studyQuestion",studyQuestion);
        state.putString("system",system.id);
    }

    @Override void refresh() {
        if (!requireExamAccess()) return;
        accessTimer.removeCallbacks(verifyOpenReader);
        screen(BOOK);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { clearExamState(); signIn(); return; }
        if (disconnected() && useCachedApproval(token)) return;
        message("Checking Long Cases access…");
        call(LongCaseService.ACCESS, null, result -> {
            if (result == null || !result.ok()) {
                if ((result == null || result.status >= 500) && useCachedApproval(token)) return;
                if (result != null && result.status == 403) { clearExamState(); showExamLock(); return; }
                message("Could not verify exam access. Reconnect and try again.");
                OwnerUi.button(body, "Retry access check", true, this::refresh);
                return;
            }
            String status = result.body.optString("status", "locked");
            String account = result.body.optString("accountId");
            if ("approved".equals(status) && ExamPolicy.allowed(this, "long-cases", account)) {
                accessGranted(account, token);
            } else {
                clearExamState();
                showExamLock();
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

    @Override void clearExamState() {
        StudySharing.section(this, "");
        accessTimer.removeCallbacks(verifyOpenReader);
        approvedAccount = approvedSession = pickerAccount = navigationAccount = "";
        system = SystemGroup.RESPIRATORY;
        pendingSource = null;
        location = Location.HOME;
        activeCase = -1;
        printedPage = START[0];
        largeStudy = false;
        studyQuestion = 0;
    }

    private boolean requireReaderAccess() {
        if (!foreground || isFinishing() || isDestroyed() || !requireExamAccess()) return false;
        if (approvedSession.isEmpty() || !approvedSession.equals(client.session()) || approvedAccount.isEmpty()) {
            refresh(); return false;
        }
        return true;
    }

    private void accessGranted(String account, String token) {
        if (!requireExamAccess()) return;
        approvedAccount = account;
        approvedSession = token;
        StudySharing.section(this, "long");
        accessTimer.removeCallbacks(verifyOpenReader);
        accessTimer.postDelayed(verifyOpenReader, 60_000L);
        if (!account.equals(navigationAccount)) {
            location = Location.HOME;
            activeCase = -1;
            navigationAccount = account;
            system=SystemGroup.RESPIRATORY;
        }
        if (!account.equals(pickerAccount)) {
            boolean discardedSelection = pendingSource != null;
            pickerAccount = "";
            pendingSource = null;
            if (discardedSelection) {
                showCollections();
                message("Account changed while selecting the PDF. Please select it again.");
                return;
            }
        }
        if (pendingSource != null) { importSource(pendingSource); return; }
        boolean personal=document().isFile();
        if(ClinicalRevisionSource.launched(this)){
            RecallReview.Focus focus=ClinicalRevisionSource.target(getIntent(),account,"long-cases");
            int[] entry=focus==null?null:recallEntry(focus.id());
            if(entry==null){finish();return;}
            if(entry[2]==1&&!personal){
                showCollections();
                message("Import your original PDF to review this question.");
            }else reviewQuestion(focus);
            return;
        }
        if (activeCase >= 0 && activeCase < CASES.length) {
            switch (location) {
                case STUDY: preparedCase(activeCase,largeStudy,studyQuestion); return;
                case ORIGINAL: if(personal) originalPage(activeCase,printedPage); else caseMenu(activeCase); return;
                case ENLARGED: if(personal) enlargedPage(activeCase,printedPage); else caseMenu(activeCase); return;
                case QUESTIONS: if(personal) questionSeries(activeCase); else caseMenu(activeCase); return;
                case CASE: caseMenu(activeCase); return;
                default: break;
            }
        }
        if (location == Location.COLLECTION_SEARCH) searchCollectionIndex();
        else if (location == Location.STUDY_SEARCH) searchStudy();
        else if (location == Location.DOWNLOADS) downloads();
        else if ((location == Location.SEARCH || location == Location.RESULTS) && personal) searchPages(activeCase);
        else if (location == Location.CASES) showCases();
        else showCollections();
    }
    private File document(){
        if(!approvedAccount.matches("[a-f0-9]{32}"))throw new IllegalStateException("Approval required");
        File dir=new File(getNoBackupFilesDir(),"long-cases-private-v1");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("Private storage unavailable");
        return new File(dir,approvedAccount+"-first-edition.pdf");
    }
    private void styledScreen(String title,String back){
        screen(title);
        ShortCaseLibraryUi.toolbar(this,back,"",0,null);
        ShortCaseLibraryUi.title(body,title,28);
        OwnerUi.gap(body,10);
    }
    private String studyKey(String suffix){return "longcase."+approvedAccount+".study."+suffix;}
    private void rememberStudyCase(int index){
        SystemGroup group=SystemGroup.of(index);
        getPreferences(MODE_PRIVATE).edit().putInt(studyKey("case"),index)
                .putInt(studyKey("case."+group.id),index).apply();
    }
    private RecallReview review() {
        return RecallReview.book(this,approvedAccount,"long-cases");
    }

    static int[] recallEntry(String id){
        try{
            String[] parts=id.split("\\.");
            if(parts.length!=3)return null;
            boolean source="pdf".equals(parts[0]);
            if(!source&&!"case".equals(parts[0]))return null;
            int c=Integer.parseInt(parts[1]), q=Integer.parseInt(parts[2]);
            if(c>=0&&c<CASES.length&&q>=0&&(source?q<10000:q<MAX_QUESTIONS)
                    && id.equals(parts[0]+"."+c+"."+q))return new int[]{c,q,source?1:0};
        }catch(NumberFormatException invalid){ /* Invalid stored identifier. */ }
        return null;
    }

    private int[] reviewEntry(String id){
        int[] entry=recallEntry(id);
        return entry!=null&&entry[2]==1&&!document().isFile()?null:entry;
    }

    static String recallTitle(int[] entry){
        return CASES[entry[0]]+(entry[2]==1?" · Original":"")+" · Q"+(entry[1]+1);
    }

    private void reviewQuestion(RecallReview.Focus focus){
        int[] entry=reviewEntry(focus.id());
        if(entry==null)return;
        if(entry[2]==1)questionSeries(entry[0],focus);
        else preparedCase(entry[0],false,entry[1],focus);
    }

    private void showCollections(){
        if (!requireReaderAccess()) return;
        location=Location.HOME;activeCase=-1;
        styledScreen(BOOK,"Exam");
        OwnerUi.text(body,SystemGroup.values().length+" systems · "+CASES.length+" clinical long cases · "+(CASES.length*6)+" practice questions",15,OwnerUi.MUTED,false);
        OwnerUi.gap(body,12);
        int last=getPreferences(MODE_PRIVATE).getInt(studyKey("case"),-1);
        if(last>=0&&last<CASES.length){
            final int index=last;
            ShortCaseLibraryUi.resume(body,CASES[index],()->preparedCase(index,false,getPreferences(MODE_PRIVATE).getInt(studyKey("question."+index),0)));
            OwnerUi.gap(body,12);
        }
        review().menu(body,id->{
            int[] entry=reviewEntry(id);
            return entry==null?null:recallTitle(entry);
        },this::reviewQuestion,this::showDialog);
        ShortCaseLibraryUi.searchAction(body,"Search all case titles",this::searchCollectionIndex);
        OwnerUi.gap(body,14);
        ShortCaseLibraryUi.title(body,"System collections",23);
        LinearLayout rows=ShortCaseLibraryUi.rows(body);
        for(SystemGroup group:SystemGroup.values()){
            ShortCaseLibraryUi.row(rows,group.display()+" · "+group.count()+" cases",(group.count()*6)+" practice questions · clinical presentations",
                group.icon,ShortCaseLibraryUi.tint(group.icon),String.format(Locale.ROOT,"%02d",group.ordinal()+1),()->{system=group;showCases();});
        }
        OwnerUi.gap(body,14);
        ShortCaseLibraryUi.title(body,"Study tools",22);
        LinearLayout tools=ShortCaseLibraryUi.rows(body);
        ShortCaseLibraryUi.row(tools,"Downloads","Download individual system collections for offline use",R.drawable.sc_collections,0xffe6f2fa,"",this::downloads);
        OwnerUi.gap(body,14);
        OwnerUi.text(body,"Prepared clinical practice · independently written; not the textbook's original questions or print.",14,OwnerUi.MUTED,false);
        OwnerUi.gap(body,8);
        OwnerUi.text(body,"Optional: original ABM Abdullah first-edition reference",14,OwnerUi.MUTED,true);
        OwnerUi.button(body,document().isFile()?"Replace my personal PDF":"Import original Long Cases PDF",false,this::pickSource);
        OwnerUi.text(body,"The personal PDF is optional and stays on this device. All eleven clinical systems are included.",13,OwnerUi.MUTED,false);
    }
    private void searchCollectionIndex(){
        if (!requireReaderAccess()) return;
        location=Location.COLLECTION_SEARCH;activeCase=-1;
        styledScreen("Search Long Cases","Long Cases");
        LinearLayout results=ShortCaseLibraryUi.rows(body);
        OwnerUi.text(results,"Enter a case name or system. Search within each system for question and answer text.",14,OwnerUi.MUTED,false);
        ShortCaseLibraryUi.filter(body,"Search all 112 case titles","",query->{
            if (!requireReaderAccess()) return;
            results.removeAllViews();
            String term=searchText(query);
            if(term.isEmpty()){
                OwnerUi.text(results,"Enter a case name or system. Search within each system for question and answer text.",14,OwnerUi.MUTED,false);
                return;
            }
            int matches=0;
            for(SystemGroup group:SystemGroup.values()){
                if(searchText(group.display()).contains(term)){
                    ShortCaseLibraryUi.row(results,group.display(),group.count()+" cases",group.icon,ShortCaseLibraryUi.tint(group.icon),"",()->{system=group;showCases();});
                    matches++;
                }
                for(int i=group.first;i<group.end;i++){
                    if(!searchText(CASES[i]).contains(term))continue;
                    final int index=i;
                    ShortCaseLibraryUi.row(results,CASES[index],group.display(),group.icon,ShortCaseLibraryUi.tint(group.icon),"",()->caseMenu(index));
                    matches++;
                }
            }
            if(matches==0)OwnerUi.text(results,"No matching cases",14,OwnerUi.MUTED,false);
        });
        OwnerUi.gap(body,10);
        // The filter helper adds its field to body; move the results below it.
        if(results.getParent()==body){body.removeView(results);body.addView(results);}
    }
    private void pickSource(){
        if (!requireReaderAccess()) return;
        if (approvedSession.isEmpty() || !approvedSession.equals(client.session())
                || !approvedAccount.matches("[a-f0-9]{32}")) { refresh(); return; }
        pickerAccount = approvedAccount;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        startActivityForResult(intent,PICK_PDF);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request != PICK_PDF) return;
        pendingSource = result == RESULT_OK && data != null ? data.getData() : null;
        if (pendingSource == null) { pickerAccount = ""; return; }
        // Android can deliver this result before or after onStart. Wait for this
        // foreground session's approval before reading or replacing any account's file.
        if (!pickerAccount.matches("[a-f0-9]{32}")) { pendingSource = null; return; }
        if (foreground) refresh();
    }

    private void importSource(Uri uri) {
        if (!requireReaderAccess()) return;
        File target = document();
        String token = approvedSession;
        screen("Importing your book");
        message("Verifying title, edition and 844 original PDF pages…");
        int version=generation;
        worker.execute(()->{
            File stage=null;
            try{
                stage=File.createTempFile("longcase-",".part",target.getParentFile());
                long count=0;
                try(InputStream in=getContentResolver().openInputStream(uri);FileOutputStream out=new FileOutputStream(stage)){
                    if(in==null)throw new IOException("Cannot open selected PDF");
                    byte[] buffer=new byte[65536];int n;
                    while((n=in.read(buffer))!=-1){
                        count+=n;
                        if(count>90L*1024*1024)throw new IOException("PDF is too large");
                        out.write(buffer,0,n);
                    }
                    out.getFD().sync();
                }
                if(count<1000000)throw new IOException("Selected file is not the complete book");
                try(PDDocument pdf=PDDocument.load(stage,MemoryUsageSetting.setupTempFileOnly())){
                    if(pdf.getNumberOfPages()!=844)throw new IOException("Expected the 844-page first-edition PDF");
                    PDFTextStripper extractor=new PDFTextStripper();
                    extractor.setStartPage(3);extractor.setEndPage(3);
                    String cover=extractor.getText(pdf).toLowerCase(Locale.ROOT);
                    extractor.setStartPage(75);extractor.setEndPage(75);
                    String respiratory=extractor.getText(pdf).toLowerCase(Locale.ROOT);
                    if(!cover.contains("long cases")||!respiratory.contains("bronchial asthma"))
                        throw new IOException("This is not the reviewed ABM Abdullah First Edition PDF");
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
                        message("Could not save the verified PDF.");
                        OwnerUi.button(body, "Choose another PDF", true, this::pickSource);
                        return;
                    }
                    showCollections();
                });
            }catch(Exception error){
                if(stage!=null)stage.delete();
                String msg=error.getMessage();
                runOnUiThread(()->{if(current(version)){pendingSource=null;pickerAccount="";message(msg==null?"PDF import failed":msg);OwnerUi.button(body,"Choose another PDF",true,this::pickSource);}});
            }
        });
    }
    private void showCases(){
        if (!requireReaderAccess()) return;
        activeCase=-1;location=Location.CASES;
        final SystemGroup group=system;
        styledScreen(group.display(),"Long Cases");
        OwnerUi.text(body,group.count()+" cases · presentation, examination and viva practice",15,OwnerUi.MUTED,false);
        OwnerUi.gap(body,10);
        int saved=getPreferences(MODE_PRIVATE).getInt(studyKey("case."+group.id),
            getPreferences(MODE_PRIVATE).getInt(studyKey("case"),-1));
        if(group.contains(saved)){
            int index=saved;
            ShortCaseLibraryUi.resume(body,CASES[index],()->preparedCase(index,false,getPreferences(MODE_PRIVATE).getInt(studyKey("question."+index),0)));
            OwnerUi.gap(body,12);
        }
        LinearLayout list=OwnerUi.column(this);
        final String[] filter={""};
        Runnable render=()->{
            if (!requireReaderAccess()) return;
            list.removeAllViews();
            LinearLayout rows=ShortCaseLibraryUi.rows(list);
            for(int i=group.first;i<group.end;i++){
                if(!searchText(CASES[i]).contains(searchText(filter[0])))continue;
                int index=i;
                ShortCaseLibraryUi.row(rows,String.format(Locale.ROOT,"%02d  %s",i-group.first+1,CASES[i]),"Open long case",group.icon,ShortCaseLibraryUi.tint(group.icon),"",()->caseMenu(index));
            }
            if(rows.getChildCount()==0)OwnerUi.text(list,"No matching cases",15,OwnerUi.MUTED,false);
        };
        ShortCaseLibraryUi.filter(body,"Find a "+group.label.toLowerCase(Locale.ROOT)+" case","",query->{filter[0]=query;render.run();});
        OwnerUi.gap(body,10);
        body.addView(list,-1,-2);render.run();
        OwnerUi.gap(body,10);
        ShortCaseLibraryUi.searchAction(body,"Search all case questions and answers",this::searchStudy);
        if(document().isFile())OwnerUi.button(body,"Search original printed pages",false,()->searchPages(-1));
    }
    private void caseMenu(int index){
        if (!requireReaderAccess()) return;
        system=SystemGroup.of(index);
        location=Location.CASE;activeCase=index;printedPage=START[index];
        rememberStudyCase(index);
        styledScreen(CASES[index],system.label);
        OwnerUi.text(body,"CASE "+(index-system.first+1)+" / "+system.count(),14,OwnerUi.TEAL,true);
        OwnerUi.gap(body,12);
        LinearLayout rows=ShortCaseLibraryUi.rows(body);
        ShortCaseLibraryUi.row(rows,"Read case and examiner questions","Presentation and six revealable answers",R.drawable.sc_clinical,0xffe4f4ed,"",()->preparedCase(index,false,0));
        ShortCaseLibraryUi.row(rows,"Enlarged study print","Larger type for reading and revision",R.drawable.sc_clinical,0xfffbefdd,"",()->preparedCase(index,true,0));
        ShortCaseLibraryUi.row(rows,"Resume question series","Continue from your last revealed question",R.drawable.sc_collections,0xffe6f2fa,"",()->preparedCase(index,false,getPreferences(MODE_PRIVATE).getInt(studyKey("question."+index),0)));
        OwnerUi.gap(body,14);
        OwnerUi.text(body,"Optional original reference · pp. "+START[index]+"–"+END[index],14,OwnerUi.MUTED,true);
        if(document().isFile()){
            final int resume=savedPage(index);
            OwnerUi.button(body,"Original print · page-by-page",false,()->originalPage(index,resume));
            OwnerUi.button(body,"Enlarged print · readable text",false,()->enlargedPage(index,resume));
            OwnerUi.button(body,"Original textbook question series",false,()->questionSeries(index));
            OwnerUi.button(body,"Search inside this case",false,()->searchPages(index));
            OwnerUi.text(body,"Historical 2013 textbook: check current clinical guidance before patient care.",13,OwnerUi.MUTED,false);
        }else OwnerUi.button(body,"Import personal original PDF (optional)",false,this::pickSource);
    }
    static JSONArray validateStudy(JSONObject pack,SystemGroup group)throws Exception{
        if(pack.optInt("schema")!=1||pack.optInt("revision")<1||!group.id.equals(pack.optString("system"))||!"original-practice".equals(pack.optString("kind")))
            throw new Exception("Unsupported study collection");
        JSONArray cases=pack.getJSONArray("cases");
        if(cases.length()!=group.count())throw new Exception("Incomplete study collection");
        for(int i=0;i<cases.length();i++){
            JSONObject item=cases.getJSONObject(i);
            if(item.optInt("id")!=i+1||!CASES[group.first+i].equals(item.optString("title"))||item.optString("scenario").trim().isEmpty())
                throw new Exception("Incorrect case order");
            JSONArray questions=item.getJSONArray("questions");
            if(questions.length()<1||questions.length()>MAX_QUESTIONS)throw new Exception("Invalid question count");
            for(int k=0;k<questions.length();k++){
                JSONObject qa=questions.getJSONObject(k);
                if(qa.optString("question").trim().isEmpty()||qa.optString("answer").trim().isEmpty())
                    throw new Exception("Incomplete question");
            }
        }
        return cases;
    }
    private JSONObject cachedStudy(SystemGroup group){
        if (!ExamPolicy.allowed(this, "long-cases", approvedAccount)) return null;
        try{
            JSONObject pack=offline.readStudy(approvedAccount,approvedSession,group.id);
            validateStudy(pack,group);return pack;
        }catch(Exception missing){return null;}
    }
    private interface StudyAction {void ready(JSONObject pack)throws Exception;}
    private void loadStudy(SystemGroup group,StudyAction action){
        if (!requireReaderAccess()) return;
        if(approvedSession.isEmpty()||!approvedSession.equals(client.session())){refresh();return;}
        if(disconnected()){
            JSONObject local=cachedStudy(group);
            if(local==null){message("No downloaded collection. Connect to the internet to read or download.");return;}
            try{action.ready(local);}catch(Exception e){message("Downloaded collection could not be opened.");}
            return;
        }
        final String account=approvedAccount,token=approvedSession;
        message("Opening protected "+group.label+" collection…");
        call(group.path,null,result->{
            if(!account.equals(approvedAccount)||!token.equals(client.session())){refresh();return;}
            if(result!=null&&result.status==403){ExamAccess.revoke(this);showExamLock();return;}
            try{
                JSONObject pack=result!=null&&result.ok()?result.body:null;
                if(pack==null&&(result==null||result.status>=500))pack=cachedStudy(group);
                if(pack==null){message("Study collection unavailable. Reconnect and retry.");return;}
                validateStudy(pack,group);
                message("");action.ready(pack);
            }catch(Exception failure){message("Study collection could not be opened.");}
        });
    }
    private void downloads(){
        if (!requireReaderAccess()) return;
        location=Location.DOWNLOADS;activeCase=-1;
        styledScreen("Downloads","Long Cases");
        for(SystemGroup group:SystemGroup.values()){
            LinearLayout card=OwnerUi.card(body);
            boolean saved=cachedStudy(group)!=null;
            OwnerUi.text(card,group.display()+" · "+(saved?"Downloaded":"Available to download"),18,OwnerUi.INK,true);
            OwnerUi.text(card,group.count()+" cases · "+(group.count()*6)+" original practice questions · separate from your app update.",14,OwnerUi.MUTED,false);
            boolean queued=StudyTransfer.pending(this,StudyTransfer.Kind.LONG,approvedAccount,group.name());
            OwnerUi.button(card,queued?"View "+group.label+" download":saved?"Refresh "+group.label+" collection":"Download "+group.label+" collection",true,
                    ()->downloadCase(StudyTransfer.Kind.LONG,group.name(),approvedAccount,this::downloads));
            if(saved)OwnerUi.button(card,"Open downloaded "+group.label,false,()->{system=group;showCases();});
        }
        OwnerUi.text(body,"Offline access requires a valid device-bound approval. Reconnect within 30 days to renew.",14,OwnerUi.MUTED,false);
    }
    private void preparedCase(int index,boolean large,int resume){
        preparedCase(index,large,resume,null);
    }

    private void preparedCase(int index,boolean large,int resume,RecallReview.Focus focus){
        if (!requireReaderAccess()) return;
        if(index<0||index>=CASES.length)return;
        final SystemGroup group=SystemGroup.of(index);system=group;
        location=Location.STUDY;activeCase=index;largeStudy=large;studyQuestion=resume;
        styledScreen(CASES[index],"Case");
        if(focus==null)rememberStudyCase(index);
        OwnerUi.button(body,large?"Standard text":"Enlarge text",false,()->preparedCase(index,!large,studyQuestion,focus));
        loadStudy(group,pack->{
            JSONObject item=validateStudy(pack,group).getJSONObject(index-group.first);
            OwnerUi.text(body,"Original Slashview practice · not a textbook reproduction",13,OwnerUi.MUTED,true);
            ShortCaseLibraryUi.title(body,"Clinical presentation",21);
            OwnerUi.text(body,item.getString("scenario"),large?21:17,OwnerUi.INK,false);
            OwnerUi.gap(body,12);
            ShortCaseLibraryUi.title(body,"Examiner question series",22);
            JSONArray qs=item.getJSONArray("questions");
            LinearLayout resumeCard=null;
            RecallReview review=review();
            if(focus!=null && resume>=qs.length())message("This question is no longer available.");
            for(int i=0;i<qs.length();i++){
                if(focus!=null && i!=resume)continue;
                int number=i;JSONObject qa=qs.getJSONObject(i);
                LinearLayout card=OwnerUi.card(body);
                if(i==resume)resumeCard=card;
                OwnerUi.text(card,"QUESTION "+(i+1)+" / "+qs.length(),13,OwnerUi.TEAL,true);
                OwnerUi.text(card,qa.getString("question"),large?22:17,OwnerUi.RED,true);
                TextView answer=OwnerUi.text(card,qa.getString("answer"),large?21:16,OwnerUi.BLUE,false);
                answer.setVisibility(View.GONE);answer.setTextIsSelectable(true);
                Button reveal=OwnerUi.button(card,"Reveal answer",false,()->{});
                review.controls(card,"case."+index+"."+number);
                reveal.setOnClickListener(v->{
                    if(!requireReaderAccess())return;
                    boolean hidden=answer.getVisibility()==View.GONE;
                    answer.setVisibility(hidden?View.VISIBLE:View.GONE);
                    reveal.setText(hidden?"Hide answer":"Reveal answer");
                    studyQuestion=number;
                    if(focus==null)getPreferences(MODE_PRIVATE).edit().putInt(studyKey("question."+index),number).apply();
                });
            }
            OwnerUi.text(body,"Clinical reference for further review: "+item.optString("reference"),13,OwnerUi.MUTED,false).setTextIsSelectable(true);
            OwnerUi.text(body,"Educational practice only. Verify treatment and local protocols before patient care.",13,OwnerUi.MUTED,false);
            if(focus!=null)review.navigation(body,focus,this::reviewQuestion,this::showCollections);
            else if(index+1<group.end)OwnerUi.button(body,"Next case",true,()->preparedCase(index+1,large,0));
            OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
            if(focus==null&&resume>0&&resumeCard!=null&&body.getParent() instanceof ScrollView){
                ScrollView scroll=(ScrollView)body.getParent();
                final View target=resumeCard;scroll.post(()->scroll.smoothScrollTo(0,target.getTop()));
            }
        });
    }
    private void searchStudy(){
        if (!requireReaderAccess()) return;
        location=Location.STUDY_SEARCH;activeCase=-1;
        final SystemGroup group=system;
        styledScreen("Search "+group.label,"Long Cases");
        loadStudy(group,pack->{
            JSONArray entries=validateStudy(pack,group);
            LinearLayout results=OwnerUi.column(this);
            java.util.function.Consumer<String> render=q->{
                if (!requireReaderAccess()) return;
                results.removeAllViews();
                String term=searchText(q);
                if(term.length()<2){OwnerUi.text(results,"Enter at least two characters.",14,OwnerUi.MUTED,false);return;}
                LinearLayout rows=ShortCaseLibraryUi.rows(results);
                for(int i=0;i<entries.length();i++){
                    JSONObject entry=entries.optJSONObject(i);
                    if(!searchText(entry.toString()).contains(term))continue;
                    int index=group.first+i;
                    ShortCaseLibraryUi.row(rows,CASES[index],"Matching case or question",group.icon,ShortCaseLibraryUi.tint(group.icon),"",()->preparedCase(index,false,0));
                }
                if(rows.getChildCount()==0)OwnerUi.text(results,"No matching cases.",15,OwnerUi.MUTED,false);
            };
            ShortCaseLibraryUi.filter(body,"Search a condition or phrase","",render);
            OwnerUi.gap(body,10);
            body.addView(results,-1,-2);render.accept("");
        });
    }
    private void originalPage(int index,int page){
        if (!requireReaderAccess()) return;
        if(page<START[index]||page>END[index])return;
        system=SystemGroup.of(index);
        activeCase=index;printedPage=page;
        location = Location.ORIGINAL;
        savePlace(index,page);
        screen("Original print · "+CASES[index]);
        OwnerUi.text(body,"Printed p. "+page+" / "+END[index],16,OwnerUi.TEAL,true);
        LinearLayout controls=OwnerUi.row(this);body.addView(controls);
        int version=generation;
        File source=document();
        Runnable enlarge=()->BookPageZoom.showPdf(this,source,page,START[index],END[index],
                n->n+LongCaseQuestions.offset(n)-1,n->"Printed p. "+n,n->originalPage(index,n));
        rowButton(controls,"Full screen",true,enlarge);
        rowButton(controls,"Enlarge text",false,()->enlargedPage(index,page));
        message("Rendering original page…");
        worker.execute(()->{
            Bitmap image=null;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page sheet=pdf.openPage(page+LongCaseQuestions.offset(page)-1)){
                int width=1600;int height=Math.max(1,(int)((long)width*sheet.getHeight()/sheet.getWidth()));
                image=Bitmap.createBitmap(width,Math.min(height,3200),Bitmap.Config.ARGB_8888);
                image.eraseColor(Color.WHITE);sheet.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                final Bitmap ready=image;
                runOnUiThread(()->{if(!current(version)){ready.recycle();return;}message("");
                    ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setImageBitmap(ready);
                    view.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    view.setContentDescription("Original page · Open full screen");view.setOnClickListener(v->enlarge.run());
                    body.addView(view,-1,-2);
                    navPages(index,page,false);
                });
            }catch(Exception ex){if(image!=null)image.recycle();runOnUiThread(()->{if(current(version))message("Cannot display original page");});}
        });
    }
    private void enlargedPage(int index,int page){
        if (!requireReaderAccess()) return;
        if(page<START[index]||page>END[index])return;
        system=SystemGroup.of(index);
        activeCase=index;printedPage=page;
        location = Location.ENLARGED;
        savePlace(index,page);
        screen("Enlarged print · "+CASES[index]);
        OwnerUi.text(body,"Printed p. "+page+" / "+END[index],16,OwnerUi.TEAL,true);
        message("Extracting enlarged text from the local original…");
        int version=generation;
        File source=document();
        worker.execute(()->{
            try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                String extracted = LongCaseQuestions.pages(pdf, page, page).get(0);
                runOnUiThread(()->{if(!current(version))return;message("");
                    TextView pageText=OwnerUi.text(body,extracted,20,OwnerUi.INK,false);
                    pageText.setTextIsSelectable(true);pageText.setLineSpacing(dp(5),1.15f);
                    navPages(index,page,true);
                });
            }catch(Exception e){runOnUiThread(()->{if(current(version))message("Enlarged print unavailable for this page");});}
        });
    }
    private int savedPage(int index) {
        int stored = getPreferences(MODE_PRIVATE).getInt("longcase."+approvedAccount+".page."+index,START[index]);
        return Math.max(START[index], Math.min(END[index], stored));
    }

    private void resumeCase(int index) {
        if (!requireReaderAccess()) return;
        String mode = getPreferences(MODE_PRIVATE).getString("longcase."+approvedAccount+".mode."+index, "");
        if (Location.ENLARGED.name().equals(mode)) enlargedPage(index, savedPage(index));
        else if (Location.ORIGINAL.name().equals(mode)) originalPage(index, savedPage(index));
        else if (Location.QUESTIONS.name().equals(mode)) questionSeries(index);
        else caseMenu(index);
    }

    private void savePlace(int index,int page){
        getPreferences(MODE_PRIVATE).edit()
          .putString("longcase."+approvedAccount+".mode."+index,location.name())
          .putInt("longcase."+approvedAccount+".case",index)
          .putInt("longcase."+approvedAccount+".page."+index,page).apply();
    }
    private void rowButton(LinearLayout row, String title, boolean primary, Runnable action) {
        Button button = OwnerUi.button(row, title, primary, action);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        params.topMargin = dp(8);
        button.setLayoutParams(params);
    }

    private void navPages(int index,int page,boolean large){
        LinearLayout actions=OwnerUi.row(this);body.addView(actions);
        if(page>START[index])rowButton(actions,"← Previous",false,()->{if(large)enlargedPage(index,page-1);else originalPage(index,page-1);});
        rowButton(actions,"Questions",false,()->questionSeries(index));
        if(page<END[index])rowButton(actions,"Next →",false,()->{if(large)enlargedPage(index,page+1);else originalPage(index,page+1);});
        OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
    }
    private void questionSeries(int index){
        questionSeries(index,null);
    }

    private void questionSeries(int index,RecallReview.Focus focus){
        if (!requireReaderAccess()) return;
        system=SystemGroup.of(index);
        activeCase = index;
        location = Location.QUESTIONS;
        if(focus==null)savePlace(index,savedPage(index));
        screen("Question series · "+CASES[index]);
        message("Extracting printed Q&A from your personal copy…");
        int version=generation;
        File source=document();
        worker.execute(()->{
            try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                List<LongCaseQuestions.Entry> questions = LongCaseQuestions.read(pdf,START[index],END[index]);
                runOnUiThread(()->{if(!current(version))return;message("");
                    OwnerUi.text(body,questions.size()+" source questions · tap Reveal Answer",14,OwnerUi.TEAL,true);
                    if(questions.isEmpty())OwnerUi.text(body,"No printed Q&A found. Use Original print instead.",15,OwnerUi.MUTED,false);
                    RecallReview review=review();
                    int n=0;for(LongCaseQuestions.Entry qa:questions){
                        String id="pdf."+index+"."+(n++);
                        if(focus!=null && !focus.id().equals(id))continue;
                        LinearLayout card=OwnerUi.card(body);
                        OwnerUi.text(card,"Q"+n+" · Original p. "+qa.page,13,OwnerUi.TEAL,true);
                        OwnerUi.text(card,qa.question,17,OwnerUi.RED,true);
                        TextView ans=OwnerUi.text(card,qa.answer,16,OwnerUi.BLUE,false);
                        ans.setVisibility(View.GONE);ans.setTextIsSelectable(true);
                        Button reveal = OwnerUi.button(card,"Reveal answer",false,() -> {});
                        reveal.setOnClickListener(view -> {
                            if (!requireReaderAccess()) return;
                            boolean hidden = ans.getVisibility() == View.GONE;
                            ans.setVisibility(hidden ? View.VISIBLE : View.GONE);
                            reveal.setText(hidden ? "Hide answer" : "Reveal answer");
                        });
                        review.controls(card,id);
                        OwnerUi.button(card,"See original page",false,()->originalPage(index,qa.page));
                    }
                    if(focus!=null)review.navigation(body,focus,this::reviewQuestion,this::showCollections);
                    OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
                });
            }catch(Exception e){runOnUiThread(()->{if(current(version))message("Could not extract questions. Open the original printed page instead.");});}
        });
    }
    private static String searchText(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private void searchPages(int index){
        if (!requireReaderAccess()) return;
        location = Location.SEARCH;
        activeCase = index;
        final SystemGroup group=index<0?system:SystemGroup.of(index);
        screen(index<0?"Search "+group.display():"Search · "+CASES[index]);
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("Search a word or medical phrase");
        OwnerUi.styleField(query);body.addView(query);
        OwnerUi.button(body,"Search original pages",true,()->{
            if (!requireReaderAccess()) return;
            String term = searchText(query.getText().toString());
            if(term.length()<2){query.setError("Enter at least two characters");return;}
            location = Location.RESULTS;
            screen("Search results · "+term);
            message("Searching your personal PDF offline…");
            int version=generation;
            File source=document();
            worker.execute(()->{
                ArrayList<Integer> found=new ArrayList<>();
                try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                    int first = index < 0 ? START[group.first] : START[index];
                    int last = index < 0 ? END[group.end-1] : END[index];
                    List<String> pages = LongCaseQuestions.pages(pdf, first, last);
                    for (int i = 0; i < pages.size(); i++) {
                        if (searchText(pages.get(i)).contains(term)) found.add(first + i);
                    }
                    runOnUiThread(()->{if(!current(version))return;message("");
                        OwnerUi.text(body,found.size()+" matching printed pages",16,OwnerUi.TEAL,true);
                        for(int p:found){
                            int mapped=index;
                            if(mapped<0){for(int j=group.first;j<group.end;j++)if(p>=START[j]&&p<=END[j]){mapped=j;break;}}
                            if(mapped<0)continue;
                            final int k=mapped;final int page=p;
                            OwnerUi.button(body,CASES[k]+" · p. "+p,false,()->originalPage(k,page));
                        }
                        OwnerUi.button(body,"Search again",false,()->searchPages(index));
                    });
                }catch(Exception e){runOnUiThread(()->{if(current(version))message("Offline search unavailable for this PDF");});}
            });
        });
    }
    @Override public void onBackPressed() {
        if(ClinicalRevisionSource.launched(this)){finish();return;}
        if (!requireExamAccess()) { super.onBackPressed(); return; }
        if (approvedSession.isEmpty() || !approvedSession.equals(client.session())) {
            super.onBackPressed();
            return;
        }
        switch (location) {
            case CASES: case DOWNLOADS: case STUDY_SEARCH: case COLLECTION_SEARCH: showCollections(); break;
            case STUDY: caseMenu(activeCase); break;
            case CASE: showCases(); break;
            case ORIGINAL: case ENLARGED: case QUESTIONS: case SEARCH:
                if (activeCase >= 0) caseMenu(activeCase);
                else showCases();
                break;
            case RESULTS: searchPages(activeCase); break;
            default: super.onBackPressed();
        }
    }

    @Override protected void onStop() {
        accessTimer.removeCallbacks(verifyOpenReader);
        approvedAccount = approvedSession = "";
        super.onStop();
    }
}
