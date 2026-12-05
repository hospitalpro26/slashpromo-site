package com.slashpromo.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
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
import org.json.JSONObject;

/**
 * First-review collection: ABM Abdullah, Long Cases in Clinical Medicine (First Edition).
 * No copyrighted book bytes or medical answers are bundled in the APK.
 * A separately approved member imports their own PDF to the app-private library.
 */
public final class LongCaseBookActivity extends ShortCaseScreen {
    private static final int PICK_PDF=301;
    private static final String BOOK="Long Cases in Clinical Medicine";
    private static final String[] CASES={
        "Bronchial Asthma","Chronic Bronchitis","Chronic Obstructive Pulmonary Disease",
        "Chronic Bronchitis with Emphysema","Chronic Bronchitis with Cor Pulmonale",
        "Bronchiectasis","Pleural Effusion (Tubercular)","Lung Abscess",
        "Bronchial Carcinoma","Consolidation","Pneumothorax",
        "Collapse of the Lung","Superior Vena Cava Obstruction",
        "Diffuse Parenchymal Lung Disease","Cystic Fibrosis"
    };
    private static final int[] START={59,72,77,84,89,94,99,109,114,123,132,139,143,147,154};
    private static final int[] END={71,76,83,88,93,98,108,113,122,131,138,142,146,153,158};
    private String approvedAccount="";
    private LongCaseOffline offline;
    private int activeCase=-1;
    private int printedPage=59;
    private Bitmap displayed;
    private float zoom=1f;
    // The document picker can deliver its result before onStart, which refreshes approval.
    private Uri pendingSource;
    private String pickerAccount="";

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);offline=new LongCaseOffline(this,client);
        if(saved!=null)pickerAccount=saved.getString("longcase.pickerAccount","");
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putString("longcase.pickerAccount",pickerAccount);
    }
    @Override void refresh(){
        approvedAccount="";
        screen(BOOK);
        if(client.session().isEmpty()){pendingSource=null;pickerAccount="";signIn();return;}
        message("Checking your separate Long Cases approval…");
        final String token=client.session();
        call(LongCaseService.ACCESS,null,result->{
            if(result==null||!result.ok()){
                if(result==null||result.status>=500){
                    try{approvedAccount=offline.current(token);showCollections();message("Offline access · reconnect within 30 days to renew approval");return;}
                    catch(Exception ignored){}
                }
                if(result!=null&&result.status==403){offline.revoke();pendingSource=null;pickerAccount="";}
                message(result!=null&&result.status==403?"Owner approval is required.":"Could not verify approval; the book stays locked.");
                OwnerUi.button(body,"Retry access check",true,this::refresh);return;
            }
            String status=result.body.optString("status","locked");
            approvedAccount="approved".equals(status)?result.body.optString("accountId",""):"";
            if(!approvedAccount.matches("[a-f0-9]{32}"))approvedAccount="";
            if(!approvedAccount.isEmpty()){
                try{offline.accept(approvedAccount,result.body.optInt("revision"),token);}catch(Exception ignored){}
                showCollections();
            }
            else {offline.revoke();pendingSource=null;pickerAccount="";showCode(status);}
        });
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
        activeCase=-1;
        screen(BOOK);
        LinearLayout title=OwnerUi.card(body);
        OwnerUi.text(title,"System collections",23,OwnerUi.INK,true);
        OwnerUi.text(title,"ABM Abdullah · First Edition (2013)",14,OwnerUi.MUTED,false);
        OwnerUi.text(title,"Phase 1 review: Respiratory System only · 15 source cases",14,OwnerUi.TEAL,true);
        if(pendingSource!=null){
            Uri source=pendingSource;pendingSource=null;
            String requestedBy=pickerAccount;pickerAccount="";
            if(approvedAccount.equals(requestedBy)){importSource(source);return;}
            message("Account changed while selecting the PDF. Please select it again.");
        }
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
        if(!approvedAccount.matches("[a-f0-9]{32}")){refresh();return;}
        pickerAccount=approvedAccount;
        Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        startActivityForResult(intent,PICK_PDF);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=PICK_PDF)return;
        if(result!=RESULT_OK||data==null||data.getData()==null){pendingSource=null;pickerAccount="";return;}
        if(!pickerAccount.matches("[a-f0-9]{32}"))return;
        pendingSource=data.getData();
        // onStart will recheck access if the result arrived while stopped.
        // If already started, the in-flight access check consumes the pending URI.
        if(foreground&&!busy)refresh();
    }
    private void importSource(Uri uri){
        File target=document();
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
                    if(!current(version)){pending.delete();return;}
                    // Same-directory atomic replacement: keep the previous copy if the move fails.
                    if(android.os.Build.VERSION.SDK_INT>=26){
                        try{java.nio.file.Files.move(pending.toPath(),target.toPath(),
                            java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);}
                        catch(Exception moveError){pending.delete();message("Could not safely replace the previous PDF.");return;}
                    } else {
                        File backup=new File(target.getParentFile(),target.getName()+".previous");
                        if(target.exists() && (backup.exists()&&!backup.delete() || !target.renameTo(backup))){
                            pending.delete();message("Cannot preserve the previous PDF.");return;
                        }
                        if(!pending.renameTo(target)){
                            if(backup.exists())backup.renameTo(target);
                            pending.delete();message("Could not save the verified PDF.");return;
                        }
                        backup.delete();
                    }
                    showCollections();
                });
            }catch(Exception error){
                if(stage!=null)stage.delete();
                String msg=error.getMessage();
                runOnUiThread(()->{if(current(version)){message(msg==null?"PDF import failed":msg);OwnerUi.button(body,"Choose another PDF",true,this::pickSource);}});
            }
        });
    }
    private void showCases(){
        if(!document().isFile()){showCollections();return;}
        screen("Respiratory System");
        OwnerUi.text(body,"15 clinical long cases · printed pages 57–158",15,OwnerUi.MUTED,false);
        int saved=getPreferences(MODE_PRIVATE).getInt("longcase."+approvedAccount+".case",-1);
        if(saved>=0&&saved<CASES.length){final int index=saved;OwnerUi.button(body,"Resume · "+CASES[index],true,()->caseMenu(index));}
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
        activeCase=index;
        printedPage=START[index];
        getPreferences(MODE_PRIVATE).edit().putInt("longcase."+approvedAccount+".case",index).apply();
        screen(CASES[index]);
        LinearLayout card=OwnerUi.card(body);
        OwnerUi.text(card,"RESPIRATORY · CASE "+(index+1)+" / 15",14,OwnerUi.TEAL,true);
        OwnerUi.text(card,CASES[index],22,OwnerUi.INK,true);
        OwnerUi.text(card,"Original printed pages "+START[index]+"–"+END[index],14,OwnerUi.MUTED,false);
        OwnerUi.text(body,"Historical 2013 textbook. Verify diagnostic and treatment recommendations against current guidelines before patient care.",14,OwnerUi.MUTED,false);
        final int resume=getPreferences(MODE_PRIVATE).getInt("longcase."+approvedAccount+".page."+index,START[index]);
        OwnerUi.button(body,"Original print · page-by-page",true,()->originalPage(index,Math.max(START[index],Math.min(END[index],resume))));
        OwnerUi.button(body,"Enlarged print · readable text",false,()->enlargedPage(index,START[index]));
        OwnerUi.button(body,"Examiner question series · reveal answers",false,()->questionSeries(index));
        OwnerUi.button(body,"Search inside this case",false,()->searchPages(index));
        OwnerUi.button(body,"Back to Respiratory collection",false,this::showCases);
    }
    private void originalPage(int index,int page){
        if(page<START[index]||page>END[index])return;
        activeCase=index;printedPage=page;
        savePlace(index,page);
        File source=document();
        screen("Original print · "+CASES[index]);
        if(displayed!=null){displayed.recycle();displayed=null;}
        OwnerUi.text(body,"Printed p. "+page+" / "+END[index],16,OwnerUi.TEAL,true);
        LinearLayout controls=OwnerUi.row(this);body.addView(controls);
        OwnerUi.button(controls,"−",false,()->{zoom=Math.max(.8f,zoom/1.25f);originalPage(index,page);});
        OwnerUi.button(controls,"Enlarge text",false,()->enlargedPage(index,page));
        OwnerUi.button(controls,"+",false,()->{zoom=Math.min(3f,zoom*1.25f);originalPage(index,page);});
        int version=generation;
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
                    displayed=ready; 
                    navPages(index,page,false);
                });
            }catch(Exception ex){if(image!=null)image.recycle();runOnUiThread(()->{if(current(version))message("Cannot display original page");});}
        });
    }
    private void enlargedPage(int index,int page){
        if(page<START[index]||page>END[index])return;
        activeCase=index;printedPage=page;
        savePlace(index,page);
        File source=document();
        screen("Enlarged print · "+CASES[index]);
        if(displayed!=null){displayed.recycle();displayed=null;}
        message("Extracting enlarged text from the local original…");
        int version=generation;
        worker.execute(()->{
            try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                PDFTextStripper strip=new PDFTextStripper();strip.setStartPage(page+16);strip.setEndPage(page+16);
                String extracted=strip.getText(pdf);
                runOnUiThread(()->{if(!current(version))return;message("");
                    TextView pageText=OwnerUi.text(body,extracted,20,OwnerUi.INK,false);
                    pageText.setTextIsSelectable(true);pageText.setLineSpacing(dp(5),1.15f);
                    navPages(index,page,true);
                });
            }catch(Exception e){runOnUiThread(()->{if(current(version))message("Enlarged print unavailable for this page");});}
        });
    }
    private void savePlace(int index,int page){
        getPreferences(MODE_PRIVATE).edit()
          .putInt("longcase."+approvedAccount+".case",index)
          .putInt("longcase."+approvedAccount+".page."+index,page).apply();
    }
    private void navPages(int index,int page,boolean large){
        LinearLayout actions=OwnerUi.row(this);body.addView(actions);
        if(page>START[index])OwnerUi.button(actions,"← Previous",false,()->{if(large)enlargedPage(index,page-1);else originalPage(index,page-1);});
        OwnerUi.button(actions,"Questions",false,()->questionSeries(index));
        if(page<END[index])OwnerUi.button(actions,"Next →",false,()->{if(large)enlargedPage(index,page+1);else originalPage(index,page+1);});
        OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
    }
    private static final class Qa {
        final String question,answer;
        final int page;
        Qa(String q,String a,int p){question=q;answer=a;page=p;}
    }
    private ArrayList<Qa> extractQuestions(PDDocument pdf,int index) throws Exception {
        ArrayList<Qa> qs=new ArrayList<>();String question=null;StringBuilder answer=new StringBuilder();int source=0;boolean answerMode=false;
        PDFTextStripper strip=new PDFTextStripper();strip.setSortByPosition(true);
        for(int printed=START[index];printed<=END[index];printed++){
            strip.setStartPage(printed+16);strip.setEndPage(printed+16);
            String[] lines=strip.getText(pdf).split("\\R");
            for(String line:lines){
                String t=line.trim();
                if(t.matches("^Q\\.\\s*.*")){
                    if(question!=null && answer.length()>0)qs.add(new Qa(question,answer.toString().trim(),source));
                    question=t.replaceFirst("^Q\\.\\s*","").trim();answer.setLength(0);source=printed;answerMode=false;
                }else if(t.matches("^A\\.\\s*.*") && question!=null){
                    answerMode=true;answer.append(t.replaceFirst("^A\\.\\s*","")).append('\n');
                }else if(question!=null && !t.isEmpty()){
                    if(answerMode)answer.append(t).append('\n');
                    else question+=" "+t;
                }
            }
        }
        if(question!=null && answer.length()>0)qs.add(new Qa(question,answer.toString().trim(),source));
        return qs;
    }
    private void questionSeries(int index){
        File source=document();
        screen("Question series · "+CASES[index]);
        message("Extracting printed Q&A from your personal copy…");
        int version=generation;
        worker.execute(()->{
            try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                ArrayList<Qa> questions=extractQuestions(pdf,index);
                runOnUiThread(()->{if(!current(version))return;message("");
                    OwnerUi.text(body,questions.size()+" source questions · tap Reveal Answer",14,OwnerUi.TEAL,true);
                    if(questions.isEmpty())OwnerUi.text(body,"No printed Q&A found. Use Original print instead.",15,OwnerUi.MUTED,false);
                    int n=0;for(Qa qa:questions){
                        LinearLayout card=OwnerUi.card(body);
                        OwnerUi.text(card,"Q"+(++n)+" · Original p. "+qa.page,13,OwnerUi.TEAL,true);
                        OwnerUi.text(card,qa.question,17,OwnerUi.INK,true);
                        TextView ans=OwnerUi.text(card,qa.answer,16,OwnerUi.MUTED,false);
                        ans.setVisibility(View.GONE);ans.setTextIsSelectable(true);
                        OwnerUi.button(card,"Reveal / hide answer",false,()->ans.setVisibility(ans.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
                        OwnerUi.button(card,"See original page",false,()->originalPage(index,qa.page));
                    }
                    OwnerUi.button(body,"Back to case",false,()->caseMenu(index));
                });
            }catch(Exception e){runOnUiThread(()->{if(current(version))message("Could not extract questions. Open the original printed page instead.");});}
        });
    }
    private void searchPages(int index){
        screen(index<0?"Search Respiratory System":"Search · "+CASES[index]);
        EditText query=new EditText(this);query.setSingleLine(true);query.setHint("Search a word or medical phrase");
        OwnerUi.styleField(query);body.addView(query);
        OwnerUi.button(body,"Search original pages",true,()->{
            String term=query.getText().toString().trim().toLowerCase(Locale.ROOT);
            if(term.length()<2){query.setError("Enter at least two characters");return;}
            screen("Search results · "+term);
            message("Searching your personal PDF offline…");
            File source=document();
            int version=generation;
            worker.execute(()->{
                ArrayList<Integer> found=new ArrayList<>();
                try(PDDocument pdf=PDDocument.load(source,MemoryUsageSetting.setupTempFileOnly())){
                    PDFTextStripper strip=new PDFTextStripper();
                    int first=index<0?59:START[index],last=index<0?158:END[index];
                    for(int p=first;p<=last;p++){
                        strip.setStartPage(p+16);strip.setEndPage(p+16);
                        if(strip.getText(pdf).toLowerCase(Locale.ROOT).contains(term))found.add(p);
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
    @Override protected void onStop(){
        super.onStop();approvedAccount="";
        if(displayed!=null){displayed.recycle();displayed=null;}
    }
}
