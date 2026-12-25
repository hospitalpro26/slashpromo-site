package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.*;
import android.widget.*;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static com.slashpromo.app.OwnerUi.*;
import static com.slashpromo.app.MedicalDictionary.*;

/** Standalone clinical reference, separate from the Exam Preparation access flow. */
public final class MedicalDictionaryActivity extends Activity {
    private static final StudyTransfer.Kind JOB=StudyTransfer.Kind.DICTIONARY;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final ArrayDeque<Hit> history=new ArrayDeque<>();
    private final Runnable refresh=this::refreshTransfer;
    private final Runnable search=this::results;
    private SharedPreferences prefs;
    private List<Pack> packs;
    private Pack medicine;
    private String specialty="";
    private Index index;
    private DictionaryRequests requests;
    private LinearLayout bar, body, results;
    private ScrollView scroll;
    private TextView status;
    private ProgressBar progress;
    private String page="", query="", letter="", filter="", list="All";
    private int generation, offset, browseY;
    private boolean monitoring, resumed;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScreenshotPolicy.apply(this,getWindow());
        prefs=getSharedPreferences("medical_dictionary_device",MODE_PRIVATE);
        reloadCatalog();
        requests=new DictionaryRequests(this);
        LinearLayout root=column(this);
        root.setBackgroundColor(BACKGROUND);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());
            return i;
        });
        bar=row(this);
        bar.setPadding(d(5),d(4),d(8),d(4));
        root.addView(bar,new LinearLayout.LayoutParams(-1,-2));
        scroll=new ScrollView(this);
        scroll.setFillViewport(true);
        body=column(this);
        body.setPadding(d(15),d(8),d(15),d(34));
        scroll.addView(body);
        root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        setContentView(root);
        if(state!=null) {
            query=state.getString("q",""); letter=state.getString("letter","");
            filter=state.getString("filter",""); list=state.getString("list","All");
            specialty=state.getString("specialty","");
            offset=state.getInt("offset");
        }
        if(state==null) {
            String incoming=getIntent().getStringExtra("query");
            if(incoming!=null) query=incoming.trim().substring(0, Math.min(incoming.trim().length(),120));
        }
        if(available()==0 || pending() || state!=null && state.getBoolean("downloads")) downloads();
        else browse();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("q",query); out.putString("letter",letter);
        out.putString("filter",filter); out.putString("list",list);
        out.putString("specialty",specialty);
        out.putInt("offset",offset); out.putBoolean("downloads","downloads".equals(page));
        super.onSaveInstanceState(out);
    }
    @Override protected void onResume() {
        super.onResume();
        resumed=true;
        if("downloads".equals(page))downloads();
        else if("browse".equals(page) && monitoring)refreshTransfer();
    }
    @Override protected void onPause() {
        resumed=false;
        main.removeCallbacks(refresh);
        super.onPause();
    }
    @Override protected void onDestroy() {
        generation++;
        main.removeCallbacksAndMessages(null);
        io.execute(index::close);
        io.shutdown();
        super.onDestroy();
    }
    @Override public void onBackPressed() {
        if("detail".equals(page)) {
            if(!history.isEmpty())history.pop();
            if(!history.isEmpty()) { show(history.peek()); return; }
            browse();
        } else if("downloads".equals(page) && available()>0)browse();
        else finish();
    }

    private int d(int n){ return dp(this,n); }
    private static String count(int value){ return String.format(Locale.US,"%,d",value); }
    private static String mb(long n){ return String.format(Locale.US,"%.1f MB",n/1_000_000d); }
    private int available(){ int n=0; for(Pack p:packs)if(p.available())n+=p.readable().count;return n; }
    private boolean pending(){return StudyTransfer.pending(this,JOB,"");}
    private void keyboardOff(){
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(scroll.getWindowToken(),0);
    }
    private void reset(String screen,String title) {
        generation++;
        main.removeCallbacks(refresh);
        main.removeCallbacks(search);
        keyboardOff();
        page=screen;
        body.removeAllViews(); bar.removeAllViews();
        bar.addView(iconButton(this,"back","Back",this::onBackPressed),d(48),d(48));
        TextView name=text(this,title,18,NAVY,true);
        name.setPadding(d(8),0,d(5),0);
        bar.addView(name,new LinearLayout.LayoutParams(0,-2,1));
        scroll.scrollTo(0,0);
    }
    private TextView chip(LinearLayout parent,String name,boolean chosen,Runnable tap) {
        TextView v=text(this,name,14,chosen?WHITE:INK,true);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(d(43));v.setMinHeight(d(44));v.setPadding(d(13),d(7),d(13),d(7));
        clickable(v,chosen?TEAL:WHITE,12,chosen?0:BORDER,tap);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.rightMargin=d(5);
        parent.addView(v,lp);return v;
    }
    private void strip(String[] labels,String active,java.util.function.Consumer<String> onTap) {
        HorizontalScrollView listView=new HorizontalScrollView(this);
        listView.setHorizontalScrollBarEnabled(false);
        LinearLayout line=row(this);
        for(String s:labels) {
            TextView option=chip(line,s,active.equals(s),()->onTap.accept(s));
            if(active.equals(s))listView.post(()->listView.scrollTo(Math.max(0,option.getLeft()-d(64)),0));
        }
        listView.addView(line);body.addView(listView,new LinearLayout.LayoutParams(-1,-2));gap(body,9);
    }
    private void caption(LinearLayout box,String s) {
        gap(box,6);text(box,s,14,MUTED,false);
    }
    private void sources() {
        new AlertDialog.Builder(this).setTitle("About the dictionary")
            .setMessage("For learning and terminology lookup. Entries vary in depth and may include older terms. Follow current local guidance for diagnosis and treatment. US resources may refer to US services and emergency numbers.\n\n"+
                "National Library of Medicine (NLM) · MeSH 2026, selected headings and scope notes.\n\nSource: MedlinePlus, National Library of Medicine. English topic summaries and MedlinePlus Genetics, December 2026 snapshot.\n\n"+
                "NCI Thesaurus™ · National Cancer Institute, Enterprise Vocabulary Services. December 2026. Selected definitions and names, regrouped with aliases and cross-references. CC BY 4.0 · https://creativecommons.org/licenses/by/4.0/\n\n"+
                "Internal Medicine · Study sources show where terms were found, including question options. A mention does not establish an indication or confirm an answer. Definitions use the references credited in each entry. US emergency numbers in these profiles have been localised. Symptoms overlap and may be absent.\n\nSlashview is independent. NLM and NCI do not endorse this app. Saved and recently viewed terms stay on this device.")
            .setPositiveButton("Close",null).show();
    }

    private void reloadCatalog(){
        if(index!=null)io.execute(index::close);
        packs=catalog(this);
        for(Pack p:packs)if(p.internal())medicine=p;
        if(!specialty.isEmpty()&&!medicine.readable().specialties.containsKey(specialty))specialty="";
        index=new Index(packs);
    }
    private void downloads() {
        reloadCatalog();
        reset("downloads","Medical Dictionary");
        int total=0, installed=0;
        long bytes=0,size=0;
        for(Pack p:packs) {
            total+=p.count;
            if(p.available())installed+=p.readable().count;
            if(!p.installed()) {bytes+=p.bytes;size+=p.size;}
        }
        monitoring=pending();
        LinearLayout top=card(body);
        label(top,installed==0?"OFFLINE REFERENCE":"OFFLINE LIBRARY");
        gap(top,6);
        text(top,count(total)+" entries",26,NAVY,true);
        caption(top,installed==0?"Download all categories or choose just the ones you need. Search works without internet once saved."
                :count(installed)+" available offline on this device");
        if(installed>0)button(top,"Open dictionary",true,this::browse);
        if(monitoring) {
            status=text(top,"Waiting for Android…",15,TEAL,true);
            progress=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);top.addView(progress,new LinearLayout.LayoutParams(-1,d(16)));
            button(top,"Stop download",false,()->{StudyTransfer.cancel(this,JOB,"");downloads();});
            refreshTransfer();
        } else {
            DownloadProgress last=StudyTransfer.progress(this,JOB,"");
            if(last.stage==DownloadProgress.Stage.ERROR || last.stage==DownloadProgress.Stage.PAUSED)
                caption(top,"Download stopped. Your existing copies are safe. Check storage and connection, then retry.");
            else if(last.stage==DownloadProgress.Stage.READY && installed>0)caption(top,last.detail());
            if(installed>0){
                button(top,"Refresh all offline copies",false,()->start(DictionaryRefresh.REFRESH+"all"));
                caption(top,"Checks installed categories and downloads only changed copies. Saved terms stay on this device.");
            }
            if(bytes>0){
                button(top,(installed==0?"Download all":"Download remaining")+" · "+mb(bytes),installed==0,()->start("all"));
                caption(top,"Needs "+mb(size)+" of free space after installation.");
            }
        }
        caption(top,"NLM MeSH 2026 · MedlinePlus · NCI Thesaurus™");
        sharingButton(top);
        button(top,"Sources & clinical limitations",false,this::sources);
        label(body,"CATEGORIES");gap(body,9);
        for(Pack p:packs) {
            LinearLayout box=card(body);
            text(box,p.title,17,NAVY,true);
            if(p.internal())caption(box,"Search diseases, symptoms, medicines and investigations. One download works offline.");
            caption(box,count(p.count)+" entries"+"  ·  "+(p.installed()?mb(p.size)+" on device":mb(p.bytes)+" download"));
            if(p.available()) {
                if(p.upgradeAvailable()) {
                    caption(box,count(p.readable().count)+" entries still available offline");
                }
                button(box,"Available offline  ·  Browse",false,()->{
                    resetFilters();filter=p.key;browse();
                });
                if(!monitoring){
                    button(box,"Refresh offline copy",p.upgradeAvailable(),()->start(DictionaryRefresh.REFRESH+p.key));
                    button(box,"Remove offline copy",false,()->remove(p));
                }
            } else if(!monitoring) button(box,p.internal()?"Download Internal Medicine":"Download",p.internal(),()->start(p.key));
        }
    }
    private void start(String selection) {
        PersistableBundle job=new PersistableBundle();
        job.putString("selection",selection);
        try {
            if(StudyTransfer.enqueue(this,JOB,"",job)) { downloads(); return; }
        }catch(RuntimeException unavailable){ /* Android may restrict background tasks. */ }
        Toast.makeText(this,"Unable to queue the download. Reopen Slashview and try again.",Toast.LENGTH_LONG).show();
    }
    private void refreshTransfer() {
        if(!resumed || !monitoring)return;
        if("browse".equals(page)){
            if(pending())main.postDelayed(refresh,750);
            else{monitoring=false;reloadCatalog();browse();}
            return;
        }
        if(!"downloads".equals(page))return;
        if(!pending()) {
            main.post(()->{if(resumed && "downloads".equals(page))downloads();});
            return;
        }
        DownloadProgress p=StudyTransfer.progress(this,JOB,"");
        status.setText(p.detail());
        progress.setIndeterminate(!p.determinate());
        if(p.determinate())progress.setProgress(p.percent());
        main.postDelayed(refresh,450);
    }
    private void remove(Pack p) {
        new AlertDialog.Builder(this).setTitle("Remove "+p.title+"?")
                .setMessage("Only this download will be removed. Your saved term list will remain on this device.")
                .setNegativeButton("Keep",null).setPositiveButton("Remove",(dialog,button)->{
                    if(pending())return;
                    io.execute(()->{
                        index.close();
                        boolean ok=p.removeFiles();
                        main.post(()->{
                            if(isFinishing()||isDestroyed())return;
                            if(!ok)Toast.makeText(this,"Unable to remove this download.",Toast.LENGTH_SHORT).show();
                            resetFilters();
                            if("downloads".equals(page))downloads();
                        });
                    });
                }).show();
    }
    private void resetFilters(){
        letter="";query="";filter="";specialty="";list="All";offset=browseY=0;
    }
    private void chooseCategory() {
        ArrayList<String> titles=new ArrayList<>(),keys=new ArrayList<>();
        titles.add("All categories");keys.add("");
        for(Pack p:packs)if(p.available()){titles.add(p.title);keys.add(p.key);}
        new AlertDialog.Builder(this).setTitle("Browse offline categories")
            .setSingleChoiceItems(titles.toArray(new String[0]),keys.indexOf(filter),(dialog,i)->{
                dialog.dismiss();specialty="";filter=keys.get(i);offset=browseY=0;list="All";browse();
            }).show();
    }
    private void chooseSpecialty(){
        ArrayList<String> names=new ArrayList<>(),labels=new ArrayList<>();
        names.add("");labels.add("All categories & specialties  ·  "+medicine.readable().count);
        for(Map.Entry<String,Integer> group:medicine.readable().specialties.entrySet()){
            names.add(group.getKey());
            labels.add(group.getKey()+"  ·  "+group.getValue());
        }
        new AlertDialog.Builder(this).setTitle("Internal Medicine")
            .setSingleChoiceItems(labels.toArray(new String[0]),names.indexOf(specialty),(dialog,i)->{
                dialog.dismiss();
                specialty=names.get(i);offset=browseY=0;letter="";browse();
            }).show();
    }
    private void browse() {
        if(monitoring && !pending()){monitoring=false;reloadCatalog();}
        if(available()==0){downloads();return;}
        reset("browse","Medical Dictionary");
        history.clear();
        chip(bar,"Downloads",false,this::downloads);
        boolean profiles=INTERNAL.equals(filter);
        if(profiles){
            String name=specialty.isEmpty()?"All categories & specialties":specialty;
            int n=medicine.readable().specialties.getOrDefault(specialty,medicine.readable().count);
            button(body,name+"  ·  "+n+"  ▾",false,this::chooseSpecialty);
            caption(body,"Symptom matches are study examples, not a diagnosis.");
        }else if(list.equals("All") && filter.isEmpty()){
            boolean local=medicine.available();
            button(body,(local?"":"Download ")+"Internal Medicine  ·  "+medicine.readable().count+
                    (local?" entries":"  ·  "+mb(medicine.bytes)),false,()->{
                if(!medicine.available()){start(INTERNAL);return;}
                filter=INTERNAL;specialty=letter="";offset=browseY=0;browse();
            });
        }
        if(monitoring){
            button(body,"View download progress",false,this::downloads);
            main.postDelayed(refresh,750);
        }else if(list.equals("All") && !filter.isEmpty()){
            button(body,"Refresh offline copy",profiles && medicine.upgradeAvailable(),
                    ()->start(DictionaryRefresh.REFRESH+filter));
        }else if(medicine.upgradeAvailable() && list.equals("All")){
            button(body,"Update Internal Medicine  ·  "+mb(medicine.bytes),true,()->start(DictionaryRefresh.REFRESH+INTERNAL));
        }
        if(!profiles)text(body,count(available())+" entries offline",14,TEAL,true);
        EditText field=new EditText(this);
        styleField(field);
        field.setHint(profiles?"Disease, drug, symptom or test":"Term or symptom");
        field.setSingleLine(true);field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        field.setText(query);field.setSelection(query.length());
        field.setOnEditorActionListener((v,i,e)->{
            if(i==EditorInfo.IME_ACTION_SEARCH || e!=null && e.getKeyCode()==android.view.KeyEvent.KEYCODE_ENTER){
                if(e==null || e.getAction()==android.view.KeyEvent.ACTION_DOWN)submitSearch();
                return true;
            }
            return false;
        });
        LinearLayout searchRow=row(this);
        LinearLayout.LayoutParams width=new LinearLayout.LayoutParams(0,-2,1);
        width.setMargins(0,d(6),d(7),d(9));
        searchRow.addView(field,width);
        chip(searchRow,"Search",true,this::submitSearch);
        body.addView(searchRow);
        if(requests.enabled() && list.equals("All") && filter.isEmpty()) {
            TextView sharing=text(body,"Missing-term sharing is on  ·  Manage",13,TEAL,true);
            sharing.setPadding(0,0,0,d(9));
            clickable(sharing,BACKGROUND,8,0,()->sharing(null));
        }
        strip(new String[]{"All","Saved","Recent"},list,s->{
            resetFilters();list=s;browse();
        });
        field.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(Editable s){
                generation++;query=s.toString();offset=browseY=0;
                main.removeCallbacks(search);main.postDelayed(search,190);
            }
        });
        if(list.equals("All")) {
            String category="All categories";
            for(Pack p:packs)if(p.key.equals(filter))category=p.title;
            LinearLayout filters=row(this);
            body.addView(filters);
            chip(filters,category+"  ▾",false,this::chooseCategory);
            gap(body,9);
            String[] alphabet=new String[27];alphabet[0]="A–Z";
            for(int i=1;i<27;i++)alphabet[i]=String.valueOf((char)('A'+i-1));
            strip(alphabet,letter.isEmpty()||!query.trim().isEmpty()?"A–Z":letter,s->{
                query="";letter=s.equals("A–Z")?"":s;offset=browseY=0;browse();
            });
        } else if(list.equals("Recent")) {
            button(body,"Clear recent terms",false,()->{
                prefs.edit().remove("Recent").apply();offset=0;results();
            });
        }
        results=column(this);body.addView(results);
        button(body,"Sources & clinical limitations",false,this::sources);
        results();
    }

    private List<String> ids(String key){
        String values=prefs.getString(key,"");
        return values.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(values.split(" ")));
    }
    private void mark(String key,String id,boolean include){
        List<String> saved=ids(key);
        saved.remove(id);
        if(include)saved.add(0,id);
        if("Recent".equals(key) && saved.size()>25)saved=saved.subList(0,25);
        prefs.edit().putString(key,TextUtils.join(" ",saved)).apply();
    }
    private boolean fullDictionary(){
        for(Pack p:packs)if(!p.internal() && !p.installed())return false;
        return true;
    }

    private void sharingButton(LinearLayout box) {
        boolean on=requests.enabled();
        button(box,"Share missing terms · "+(on?"On":"Off"),false,()->sharing(null));
    }

    private void sharing(String term) {
        String session=new AccountClient(this).session();
        if(session.isEmpty()){
            new AlertDialog.Builder(this).setTitle("Sign in to suggest terms")
                .setMessage("Search stays private without an account. You can still use every downloaded category.")
                .setNegativeButton("Close",null).setPositiveButton("Sign in",(dialog,which)->
                    startActivity(new android.content.Intent(this,AccountPreviewActivity.class))).show();
            return;
        }
        boolean on=requests.matches(session);
        String intro=on?"Missing-term sharing is on for this sign-in on this phone.":
            "Optional and off by default. Turning this on applies only to this sign-in on this phone.";
        String note=intro+"\n\nWhen you press Search and the full dictionary has no result, Slashview will automatically send the short term for review. Successful searches and typing stay private."+
            "\n\nThe service verifies your account. The owner sees the term, report count and most recent day, without a member name. Never enter a name, patient detail or personal information."+
            "\n\nOffline suggestions retry for up to 7 days. Turning this off clears pending suggestions. Already shared counts remain grouped for 90 days after the latest report. Change this anytime in Dictionary downloads.";
        if(!on && term!=null)note+="\n\nInclude this term too?\n“"+term+"”";
        new AlertDialog.Builder(this).setTitle("Share missing dictionary terms?")
            .setMessage(note).setNegativeButton(on?"Keep on":"Keep off",null)
            .setPositiveButton(on?"Turn off":term==null?"Turn on":"Turn on & share",(dialog,which)->{
                if(!session.equals(new AccountClient(this).session()))return;
                if(on)DictionaryRequests.stop(this);
                else if(!requests.start(session))return;
                if("downloads".equals(page))downloads();
                else if(!on && term!=null && term.equals(DictionaryRequests.clean(query)))submitSearch();
                else browse();
            }).show();
    }

    private void submitSearch(){
        keyboardOff();main.removeCallbacks(search);
        offset=browseY=0;
        results(true);
    }

    private void missing(LinearLayout box,boolean submitted,String raw,String mode,String category,String session){
        if(!"All".equals(mode)||!category.isEmpty()||raw.trim().isEmpty())return;
        if(!fullDictionary()){
            caption(box,"Some categories are missing. Download the full reference dictionary before sharing missing terms.");
            button(box,"Manage downloads",false,this::downloads);
            return;
        }
        String term=DictionaryRequests.clean(raw);
        if(term.isEmpty()){
            caption(box,"Only short medical terms can be suggested. Leave out personal details and numbers.");
            return;
        }
        if(!requests.enabled()){
            button(box,"Suggest missing terms · Off",false,()->sharing(term));
            return;
        }
        if(!DictionaryRequests.eligible(submitted,true,mode,category,raw)){
            caption(box,"Press Search to share this missing term. Never include patient details.");
            return;
        }
        String key=requests.queue(term,session,System.currentTimeMillis());
        if(key.isEmpty()){
            caption(box,"No new report queued. Repeated terms are limited to one per day on this phone.");
            return;
        }
        DictionaryRequests.later(this);
        TextView notice=text(box,"Queued for the owner · "+term,15,TEAL,true);
        LinearLayout actions=column(this);
        box.addView(actions);
        button(actions,"Undo sharing · 15 seconds",false,()->{
            boolean cancelled=requests.undo(key,System.currentTimeMillis());
            notice.setText(cancelled?"Sharing cancelled for this term.":"The undo period has ended.");
            actions.setVisibility(View.GONE);
        });
        main.postDelayed(()->actions.setVisibility(View.GONE),DictionaryRequests.GRACE);
    }

    private void results() {results(false);}
    private void results(boolean submitted) {
        if(!"browse".equals(page))return;
        final int token=++generation, first=offset;
        final String q=query, category=filter, initial=letter, mode=list, system=specialty;
        final int limit=first+PAGE;
        final String session=submitted && fullDictionary() && requests.enabled()?new AccountClient(this).session():"";
        results.removeAllViews();
        text(results,"Looking up terms…",15,MUTED,false);
        io.execute(()->{
            try {
                List<Hit> rows;
                if(mode.equals("All"))rows=index.search(q,category,initial,limit+1,system);
                else {
                    rows=new ArrayList<>(index.resolve(ids(mode)));
                    String term=normalize(q);
                    rows.removeIf(h->!normalize(h.title).contains(term));
                }
                main.post(()->{
                    if(token!=generation || isDestroyed())return;
                    results.removeAllViews();
                    if(first>0 && rows.size()<=first){offset=0;results();return;}
                    if(rows.isEmpty()) {
                        LinearLayout box=card(results);
                        text(box,mode.equals("All")?"No offline matches":"No matching "+mode.toLowerCase(Locale.ROOT)+" terms",18,NAVY,true);
                        caption(box,mode.equals("Saved")?"Tap Save on an entry to keep it here.":"Try another spelling or check your downloaded categories.");
                        missing(box,submitted,q,mode,category,session);
                        button(box,"Browse all offline terms",false,()->{resetFilters();browse();});
                    } else {
                        label(results,(first+1)+"–"+Math.min(rows.size(),limit)+"    /    "+(q.trim().isEmpty()?mode.toUpperCase(Locale.ROOT):"MATCHES"));
                        gap(results,7);
                        if(first>0)button(results,"Previous results",false,()->{offset-=PAGE;scroll.scrollTo(0,0);results();});
                        for(int i=first;i<Math.min(limit,rows.size());i++)entry(results,rows.get(i));
                        if(rows.size()>limit)button(results,"Next results",false,()->{offset+=PAGE;scroll.scrollTo(0,0);results();});
                    }
                    int y=browseY;browseY=0;
                    if(y>0)scroll.post(()->{if(token==generation)scroll.scrollTo(0,y);});
                });
            }catch(RuntimeException e){failed(token);}
        });
    }
    private void failed(int token){
        main.post(()->{
            if(token!=generation||isDestroyed())return;
            history.clear();downloads();
            Toast.makeText(this,"Could not read a category. Remove its offline copy and download it again.",Toast.LENGTH_LONG).show();
        });
    }
    private void entry(LinearLayout parent,Hit hit) {
        LinearLayout box=column(this);
        box.setPadding(d(14),d(12),d(14),d(12));
        text(box,hit.title,16,NAVY,true);gap(box,3);
        String category=hit.specialty.isEmpty()?hit.pack.title:hit.specialty;
        text(box,(hit.rank==6?"Text match · ":"")+category,12,hit.pack.internal()?TEAL:MUTED,false);
        clickable(box,WHITE,12,BORDER,()->{
            if("browse".equals(page))browseY=scroll.getScrollY();
            history.push(hit);show(hit);
        });
        parent.addView(box);gap(parent,6);
    }
    private void show(Hit hit) {
        reset("detail","Medical Dictionary");
        int token=generation;
        text(body,"Opening entry…",16,TEAL,true);
        io.execute(()->{
            try{
                Definition item=index.read(hit);
                main.post(()->{if(token==generation&&!isDestroyed())render(item);});
            } catch(RuntimeException e){failed(token);}
        });
    }
    private void prose(LinearLayout box,String content) {
        TextView v=text(box,content,17,INK,false);
        v.setLineSpacing(d(5),1);
        WordLinks.bind(v,word->startActivity(new android.content.Intent(this,EnglishDictionaryActivity.class)
                .putExtra("word",word)));
    }
    private void profile(Definition item) {
        LinearLayout summary=card(body);
        label(summary,"COMMON SYMPTOMS & SIGNS");gap(summary,8);
        prose(summary,item.notes);
        caption(summary,"Presentations vary. A symptom alone cannot confirm a diagnosis.");
        LinearLayout detail=card(body);
        label(detail,"CLINICAL OVERVIEW");gap(detail,6);
        caption(detail,"Tap a word for its meaning. Hold to select text.");
        StringBuilder paragraph=new StringBuilder();
        for(String line:item.guide.split("\n")){
            if(line.isEmpty())continue;
            if(!line.startsWith("•") && line.endsWith("?")){
                if(paragraph.length()>0){gap(detail,8);prose(detail,paragraph.toString());paragraph.setLength(0);}
                gap(detail,14);text(detail,line,17,NAVY,true);
            }else{
                if(paragraph.length()>0)paragraph.append(line.startsWith("•")?"\n":"\n\n");
                paragraph.append(line);
            }
        }
        if(paragraph.length()>0){gap(detail,8);prose(detail,paragraph.toString());}
        String[] credit=item.credit.split("\n(?=https://)",2);
        caption(detail,credit[0]);
        if(credit.length==2 && (credit[1].startsWith("https://medlineplus.gov/") ||
                credit[1].startsWith("https://meshb.nlm.nih.gov/"))){
            button(detail,"Open reference online",false,()->{
                try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(credit[1])));}
                catch(android.content.ActivityNotFoundException absent){
                    Toast.makeText(this,"No browser available",Toast.LENGTH_SHORT).show();
                }
            });
        }
    }
    private void render(Definition item) {
        body.removeAllViews();
        Hit hit=item.hit;
        mark("Recent",hit.id,true);
        boolean saved=ids("Saved").contains(hit.id);
        TextView toggle=chip(bar,saved?"Saved":"Save",saved,()->{
            mark("Saved",hit.id,!saved);
            bar.removeViewAt(bar.getChildCount()-1);
            int y=scroll.getScrollY();
            render(item);scroll.post(()->scroll.scrollTo(0,y));
        });
        toggle.setContentDescription(saved?"Remove from saved terms":"Save this term");
        text(body,hit.pack.internal()?item.source:hit.pack.title,14,TEAL,true);gap(body,5);
        text(body,hit.title,25,NAVY,true);
        if(!item.aliases.isEmpty())caption(body,"Also indexed under "+item.aliases);
        gap(body,12);
        if(hit.pack.internal() && hit.id.startsWith("IM"))profile(item);
        else if(hit.pack.internal()){
            LinearLayout meaning=card(body);
            label(meaning,"MEANING");gap(meaning,8);
            prose(meaning,item.notes);
            if(!item.guide.isEmpty()){
                gap(meaning,12);label(meaning,"CLINICAL NOTES");gap(meaning,6);
                prose(meaning,item.guide);
            }
            caption(meaning,item.credit);
        }
        else {
            LinearLayout card=card(body);
            boolean full=item.source.startsWith("Source: MedlinePlus");
            label(card,full?"OVERVIEW":"DEFINITION");gap(card,9);
            if(full)caption(card,"US reference · Follow local guidance and use local emergency numbers.");
            caption(card,"Tap an English word for its meaning. Hold to select text.");
            gap(card,8);
            prose(card,item.notes);
            caption(card,item.source);
            if(!item.guide.isEmpty()){
                LinearLayout overview=card(body);
                label(overview,"FURTHER READING");gap(overview,6);
                caption(overview,"US reference · Follow local guidance and use local emergency numbers.");
                gap(overview,9);prose(overview,item.guide);caption(overview,item.credit);
            }
        }
        if(!item.related.isEmpty()){
            label(body,"RELATED TERMS");gap(body,8);
            for(Hit related:item.related)entry(body,related);
        }
        caption(body,"Study reference only. Check current clinical guidance before applying any information to patient care.");
        button(body,"Sources & clinical limitations",false,this::sources);
        button(body,"Return to search",true,this::browse);
    }
}
