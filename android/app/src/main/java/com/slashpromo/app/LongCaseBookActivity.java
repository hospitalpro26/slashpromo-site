package com.slashpromo.app;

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
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;

/**
 * First-review collection: ABM Abdullah, Long Cases in Clinical Medicine (First Edition).
 * No copyrighted book bytes or medical answers are bundled in the APK.
 * A separately approved member imports their own PDF to the app-private library.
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
        "Diffuse Parenchymal Lung Disease (DPLD)","Cystic Fibrosis"
    };
    private static final int[] START={59,72,77,84,89,94,99,109,114,123,132,139,143,147,154};
    private static final int[] END={71,76,83,88,93,98,108,113,122,131,138,142,146,153,157};
    private enum Location { HOME, CASES, CASE, ORIGINAL, ENLARGED, QUESTIONS, SEARCH, RESULTS }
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
            if (!foreground || approvedSession.isEmpty()) return;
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

    private int activeCase = -1;
    private int printedPage = START[0];
    private float zoom = 1f;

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
    }

    @Override void refresh() {
        accessTimer.removeCallbacks(verifyOpenReader);
        screen(BOOK);
        approvedAccount = "";
        approvedSession = "";
        String token = client.session();
        if (token.isEmpty()) { forgetAccess(); signIn(); return; }
        if (disconnected() && useCachedApproval(token)) return;
        message("Checking your Long Cases approval…");
        call(LongCaseService.ACCESS, null, result -> {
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

    private void forgetAccess() {
        accessTimer.removeCallbacks(verifyOpenReader);
        offline.revoke();
        approvedAccount = approvedSession = pickerAccount = navigationAccount = "";
        pendingSource = null;
        location = Location.HOME;
        activeCase = -1;
    }

    private void accessGranted(String account, String token) {
        approvedAccount = account;
        approvedSession = token;
        accessTimer.removeCallbacks(verifyOpenReader);
        accessTimer.postDelayed(verifyOpenReader, 60_000L);
        if (!account.equals(navigationAccount)) {
            location = Location.HOME;
            activeCase = -1;
            navigationAccount = account;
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
        if (!document().isFile()) { showCollections(); return; }
        if (activeCase >= 0 && activeCase < CASES.length) {
            switch (location) {
                case ORIGINAL: originalPage(activeCase, printedPage); return;
                case ENLARGED: enlargedPage(activeCase, printedPage); return;
                case QUESTIONS: questionSeries(activeCase); return;
                case CASE: caseMenu(activeCase); return;
                default: break;
            }
        }
        if (location == Location.SEARCH || location == Location.RESULTS) searchPages(activeCase);
        else if (location == Location.CASES) showCases();
        else showCollections();
    }
    private void showCode(String status){
        screen("Long Cases · Access");
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,"ABM Abdullah · First Edition",20,OwnerUi.INK,true);
        OwnerUi.text(card,"Separate owner approval required. Short Cases access does not unlock Long Cases.",14,OwnerUi.MUTED,false);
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
            call(LongCaseService.REQUEST,LongCaseService.changes("code",candidate),response->{
                if(response!=null&&response.ok())showCode(response.body.optString("status","pending"));
                else message(failure(response));
            });
        });
        if("revoked".equals(status))message("Your previous approval was revoked. Request a new code from the owner.");
    }

    private File document(){
        if(!approvedAccount.matches("[a-f0-9]{32}"))throw new IllegalStateException("Approval required");
        File dir=new File(getNoBackupFilesDir(),"long-cases-private-v1");
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IllegalStateException("Private storage unavailable");
        return new File(dir,approvedAccount+"-first-edition.pdf");
    }
    private void showCollections(){
        location = Location.HOME;
        activeCase=-1;
        screen(BOOK);
        LinearLayout title=OwnerUi.card(body);
        OwnerUi.text(title,"System collections",23,OwnerUi.INK,true);
        OwnerUi.text(title,"ABM Abdullah · First Edition (2013)",14,OwnerUi.MUTED,false);
        OwnerUi.text(title,"Phase 1 review: Respiratory System only · 15 source cases",14,OwnerUi.TEAL,true);
        if(!document().isFile()){
            OwnerUi.text(body,"Import your personal copy once. The PDF stays on this device; it is never uploaded to Slashview.",14,OwnerUi.MUTED,false);
            OwnerUi.button(body,"Import original Long Cases PDF",true,this::pickSource);
        } else {
            OwnerUi.button(body,"Respiratory System · 15 cases",true,this::showCases);
            OwnerUi.button(body,"Replace my personal PDF",false,this::pickSource);
        }
        OwnerUi.text(body,"Other systems will be added only after the first system is reviewed and approved.",14,OwnerUi.MUTED,false);
    }
    private void pickSource(){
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
        if(!document().isFile()){showCollections();return;}
        activeCase = -1;
        location = Location.CASES;
        screen("Respiratory System");
        OwnerUi.text(body,"15 clinical long cases · printed pages "+START[0]+"–"+END[END.length-1],15,OwnerUi.MUTED,false);
        int saved=getPreferences(MODE_PRIVATE).getInt("longcase."+approvedAccount+".case",-1);
        if(saved>=0&&saved<CASES.length){final int index=saved;OwnerUi.button(body,"Resume · "+CASES[index],true,()->resumeCase(index));}
        EditText filter=new EditText(this);filter.setSingleLine(true);filter.setHint("Find a respiratory case");
        OwnerUi.styleField(filter);body.addView(filter);
        LinearLayout results=OwnerUi.column(this);body.addView(results);
        Runnable render=()->{
            results.removeAllViews();
            String query=filter.getText().toString().toLowerCase(Locale.ROOT).trim();
            for(int i=0;i<CASES.length;i++){
                if(!CASES[i].toLowerCase(Locale.ROOT).contains(query))continue;
                final int k=i;
                OwnerUi.button(results,String.format(Locale.ROOT,"%02d  %s  •  p. %d",i+1,CASES[i],START[i]),false,()->caseMenu(k));
            }
        };
        filter.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int c,int n){}
            public void onTextChanged(CharSequence s,int a,int before,int count){render.run();}
            public void afterTextChanged(android.text.Editable e){}
        });
        render.run();
        OwnerUi.button(body,"Search all Respiratory pages",false,()->searchPages(-1));
    }
    private void caseMenu(int index){
        location = Location.CASE;
        activeCase=index;
        printedPage=START[index];
        getPreferences(MODE_PRIVATE).edit().putInt("longcase."+approvedAccount+".case",index).apply();
        screen(CASES[index]);
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,"RESPIRATORY · CASE "+(index+1)+" / 15",14,OwnerUi.TEAL,true);
        OwnerUi.text(card,CASES[index],22,OwnerUi.INK,true);
        OwnerUi.text(card,"Original printed pages "+START[index]+"–"+END[index],14,OwnerUi.MUTED,false);
        OwnerUi.text(body,"Historical 2013 textbook. Verify diagnostic and treatment recommendations against current guidelines before patient care.",14,OwnerUi.MUTED,false);
        final int resume=savedPage(index);
        OwnerUi.button(body,"Original print · page-by-page",true,()->originalPage(index,resume));
        OwnerUi.button(body,"Enlarged print · readable text",false,()->enlargedPage(index,resume));
        OwnerUi.button(body,"Examiner question series · reveal answers",false,()->questionSeries(index));
        OwnerUi.button(body,"Search inside this case",false,()->searchPages(index));
        OwnerUi.button(body,"Back to Respiratory collection",false,this::showCases);
    }
    private void originalPage(int index,int page){
        if(page<START[index]||page>END[index])return;
        activeCase=index;printedPage=page;
        location = Location.ORIGINAL;
        savePlace(index,page);
        screen("Original print · "+CASES[index]);
        OwnerUi.text(body,"Printed p. "+page+" / "+END[index],16,OwnerUi.TEAL,true);
        LinearLayout controls=OwnerUi.row(this);body.addView(controls);
        rowButton(controls,"−",false,()->{zoom=Math.max(1f,zoom/1.25f);originalPage(index,page);});
        rowButton(controls,"Enlarge text",false,()->enlargedPage(index,page));
        rowButton(controls,"+",false,()->{zoom=Math.min(3f,zoom*1.25f);originalPage(index,page);});
        int version=generation;
        File source=document();
        message("Rendering original page…");
        worker.execute(()->{
            Bitmap image=null;
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(source,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer pdf=new PdfRenderer(fd);PdfRenderer.Page sheet=pdf.openPage(page+15)){
                int width=1600;int height=Math.max(1,(int)((long)width*sheet.getHeight()/sheet.getWidth()));
                image=Bitmap.createBitmap(width,Math.min(height,3200),Bitmap.Config.ARGB_8888);
                image.eraseColor(Color.WHITE);sheet.render(image,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                final Bitmap ready=image;
                runOnUiThread(()->{if(!current(version)){ready.recycle();return;}message("");
                    ImageView view=new ImageView(this);view.setAdjustViewBounds(true);view.setImageBitmap(ready);
                    view.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    HorizontalScrollView horiz=new HorizontalScrollView(this);horiz.setFillViewport(true);
                    int scaled=Math.max(getResources().getDisplayMetrics().widthPixels-dp(32),
                        Math.round((getResources().getDisplayMetrics().widthPixels-dp(32))*zoom));
                    horiz.addView(view,new android.widget.FrameLayout.LayoutParams(scaled,-2));body.addView(horiz);
                    navPages(index,page,false);
                });
            }catch(Exception ex){if(image!=null)image.recycle();runOnUiThread(()->{if(current(version))message("Cannot display original page");});}
        });
    }
    private void enlargedPage(int index,int page){
        if(page<START[index]||page>END[index])return;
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
        activeCase = index;
        location = Location.QUESTIONS;
        savePlace(index,savedPage(index));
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
                    int n=0;for(LongCaseQuestions.Entry qa:questions){
                        LinearLayout card=OwnerUi.card(body);
                        OwnerUi.text(card,"Q"+(++n)+" · Original p. "+qa.page,13,OwnerUi.TEAL,true);
                        OwnerUi.text(card,qa.question,17,OwnerUi.RED,true);
                        TextView ans=OwnerUi.text(card,qa.answer,16,OwnerUi.BLUE,false);
                        ans.setVisibility(View.GONE);ans.setTextIsSelectable(true);
                        Button reveal = OwnerUi.button(card,"Reveal answer",false,() -> {});
                        reveal.setOnClickListener(view -> {
                            boolean hidden = ans.getVisibility() == View.GONE;
                            ans.setVisibility(hidden ? View.VISIBLE : View.GONE);
                            reveal.setText(hidden ? "Hide answer" : "Reveal answer");
                        });
                        OwnerUi.button(card,"See original page",false,()->originalPage(index,qa.page));
                    }
                    OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
                });
            }catch(Exception e){runOnUiThread(()->{if(current(version))message("Could not extract questions. Open the original printed page instead.");});}
        });
    }
    private static String searchText(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private void searchPages(int index){
        location = Location.SEARCH;
        activeCase = index;
        screen(index<0?"Search Respiratory System":"Search · "+CASES[index]);
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("Search a word or medical phrase");
        OwnerUi.styleField(query);body.addView(query);
        OwnerUi.button(body,"Search original pages",true,()->{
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
                    int first = index < 0 ? START[0] : START[index];
                    int last = index < 0 ? END[END.length-1] : END[index];
                    List<String> pages = LongCaseQuestions.pages(pdf, first, last);
                    for (int i = 0; i < pages.size(); i++) {
                        if (searchText(pages.get(i)).contains(term)) found.add(first + i);
                    }
                    runOnUiThread(()->{if(!current(version))return;message("");
                        OwnerUi.text(body,found.size()+" matching printed pages",16,OwnerUi.TEAL,true);
                        for(int p:found){
                            int mapped=index;
                            if(mapped<0){for(int j=0;j<CASES.length;j++)if(p>=START[j]&&p<=END[j]){mapped=j;break;}}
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
        if (approvedSession.isEmpty() || !approvedSession.equals(client.session())) {
            super.onBackPressed();
            return;
        }
        switch (location) {
            case CASES: showCollections(); break;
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
