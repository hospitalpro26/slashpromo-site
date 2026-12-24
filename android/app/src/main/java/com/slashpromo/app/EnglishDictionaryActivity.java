package com.slashpromo.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.*;
import android.widget.*;
import org.json.*;
import java.util.*;
import java.io.*;
import java.util.concurrent.*;
import static com.slashpromo.app.OwnerUi.*;
import static com.slashpromo.app.MedicalDictionary.Pack;
import static com.slashpromo.app.DictionaryLanguages.urdu;

/** Standalone offline language reference. Lookups are local, including links from medical entries. */
public final class EnglishDictionaryActivity extends Activity {
    private static final StudyTransfer.Kind JOB=StudyTransfer.Kind.ENGLISH;
    private static final String HOME="English Dictionary", WORD="Meaning", DOWNLOAD="Downloads",
            SAVED="Saved", RECENT="Recent", GAMES="Word games", PLAY="Practice";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private final Runnable progress=this::refresh;
    private final Runnable suggest=this::suggestions;
    private final ArrayDeque<Page> trail=new ArrayDeque<>();
    private static final class Page {
        final String name, word;
        int y;
        Page(String name,String word){this.name=name;this.word=word;}
    }
    private Page current;
    private EnglishLexicon index;
    private WordPractice game;
    private final Map<String,List<String[]>> usage=new HashMap<>();
    private DictionaryLanguages languages;
    private SharedPreferences prefs;
    private List<Pack> packs;
    private LinearLayout bar,body,results;
    private ScrollView scroll;
    private int generation,total,installed;
    private long bytes,common,size;
    private String query="";
    private TextView status;
    private ProgressBar meter;
    private boolean resumed;
    private int d(int n){return dp(this,n);}
    private static String n(int count){return String.format(Locale.US,"%,d",count);}
    private static String mb(long bytes){return String.format(Locale.US,"%.1f MB",bytes/1_000_000d);}
    private boolean pending(){return StudyTransfer.pending(this,JOB,"");}
    private void toast(String value){Toast.makeText(this,value,Toast.LENGTH_SHORT).show();}

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        ScreenshotPolicy.apply(this,getWindow());
        prefs=getSharedPreferences("english_dictionary_device",MODE_PRIVATE);
        reloadCatalog();
        game=new WordPractice(getResources().openRawResource(R.raw.english_study));
        languages=new DictionaryLanguages(this,prefs);
        try(BufferedReader input=new BufferedReader(new InputStreamReader(
                getResources().openRawResource(R.raw.english_usage),"UTF-8"))){
            for(String line;(line=input.readLine())!=null;){
                String[] row=line.split("[|]");
                if(row.length==5)usage.computeIfAbsent(row[0],k->new ArrayList<>()).add(row);
            }
        }catch(IOException e){throw new IllegalStateException(e);}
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
        String word=getIntent().getStringExtra("word");
        current=word!=null?new Page(WORD,word):new Page(pending()?DOWNLOAD:HOME,"");
        if(state!=null){
            query=state.getString("query","");
            for(int i=0;i<state.getInt("pages");i++){
                Page p=new Page(state.getString("page"+i,HOME),state.getString("word"+i,""));
                p.y=state.getInt("scroll"+i);
                trail.addLast(p);
            }
            if(!trail.isEmpty())current=trail.pop();
            if(state.containsKey("order")){
                game.mode=state.getInt("mode");game.number=state.getInt("number");game.score=state.getInt("score");
                game.best=state.getInt("best");game.streak=state.getInt("streak");game.answered=state.getBoolean("answered");
                game.order=state.getIntArray("order");game.choices=state.getIntArray("choices");
            }
        }
        render();
    }
    @Override protected void onSaveInstanceState(Bundle state){
        super.onSaveInstanceState(state);
        current.y=scroll.getScrollY();
        ArrayList<Page> pages=new ArrayList<>(trail);pages.add(0,current);
        state.putString("query",query);state.putInt("pages",pages.size());
        for(int i=0;i<pages.size();i++){
            Page p=pages.get(i);state.putString("page"+i,p.name);state.putString("word"+i,p.word);
            state.putInt("scroll"+i,p.y);
        }
        if(game.order!=null){
            state.putIntArray("order",game.order);state.putIntArray("choices",game.choices);
            state.putBoolean("answered",game.answered);state.putInt("mode",game.mode);
            state.putInt("number",game.number);state.putInt("score",game.score);
            state.putInt("best",game.best);state.putInt("streak",game.streak);
        }
    }
    @Override protected void onResume(){
        super.onResume();resumed=true;
        if(current.name.equals(DOWNLOAD)||current.name.equals(HOME)){
            current.y=scroll.getScrollY();render();
        }
    }
    @Override protected void onPause(){
        resumed=false;main.removeCallbacks(progress);languages.pause();super.onPause();
    }
    @Override protected void onDestroy(){
        generation++;main.removeCallbacksAndMessages(null);
        languages.close();io.execute(index::close);io.shutdown();
        super.onDestroy();
    }
    @Override public void onBackPressed(){
        if(!trail.isEmpty()){current=trail.pop();render();}
        else if(current.name.equals(DOWNLOAD))home();
        else finish();
    }
    private void home(){trail.clear();query="";current=new Page(HOME,"");render();}
    private void show(String screen){push(new Page(screen,""));}
    private void open(String word){
        if(word.isEmpty())return;
        if(current.name.equals(WORD)&&word.equalsIgnoreCase(current.word)){scroll.smoothScrollTo(0,0);return;}
        push(new Page(WORD,word));
    }
    private void push(Page next){
        current.y=scroll.getScrollY();
        if(trail.size()>=40)trail.removeLast();
        trail.push(current);
        current=next;render();
    }
    private void hideKeyboard(){
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(scroll.getWindowToken(),0);
    }
    private void reloadCatalog(){
        if(index!=null)io.execute(index::close);
        packs=MedicalDictionary.catalog(this,true);
        index=new EnglishLexicon(packs);
    }
    private void count(){
        total=installed=0;common=bytes=size=0;
        for(Pack p:packs){
            total+=p.count;
            if(p.installed())installed+=p.count;
            else{bytes+=p.bytes;size+=p.size;if(p.common)common+=p.bytes;}
        }
    }
    private void restore(){
        int token=generation,y=current.y;
        scroll.post(()->{if(generation==token)scroll.scrollTo(0,y);});
    }
    private void render(){
        generation++;
        main.removeCallbacks(progress);main.removeCallbacks(suggest);
        if(current.name.equals(DOWNLOAD)||current.name.equals(HOME))reloadCatalog();
        hideKeyboard();count();
        bar.removeAllViews();body.removeAllViews();scroll.scrollTo(0,0);
        bar.addView(iconButton(this,"back","Back",this::onBackPressed),d(48),d(48));
        TextView title=text(this,current.name,18,NAVY,true);
        title.setPadding(d(6),0,d(4),0);
        bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(current.name.equals(HOME))chip(bar,"Offline",this::downloads);
        else if(!current.name.equals(PLAY))chip(bar,"Search",this::home);
        switch(current.name){
            case HOME:browse();break;
            case WORD:lookup();return;
            case DOWNLOAD:manage();break;
            case GAMES:games();break;
            case PLAY:play();break;
            default:shelf();
        }
        restore();
    }
    private void downloads(){show(DOWNLOAD);}
    private TextView chip(LinearLayout parent,String title,Runnable action){
        TextView v=text(this,title,14,TEAL,true);
        v.setGravity(Gravity.CENTER);v.setMinHeight(d(44));v.setPadding(d(12),d(6),d(12),d(6));
        clickable(v,WHITE,13,BORDER,action);
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-2,-2);
        params.setMarginEnd(d(5));parent.addView(v,params);return v;
    }
    private LinearLayout strip(LinearLayout parent){
        HorizontalScrollView scroller=new HorizontalScrollView(this);
        scroller.setHorizontalScrollBarEnabled(false);
        LinearLayout buttons=row(this);scroller.addView(buttons);
        parent.addView(scroller,new LinearLayout.LayoutParams(-1,-2));
        return buttons;
    }
    private void note(LinearLayout box,String s){gap(box,5);text(box,s,14,MUTED,false);}
    private void action(LinearLayout box,String title,Runnable tap){
        TextView v=text(box,title,16,TEAL,true);
        v.setGravity(Gravity.CENTER_VERTICAL);v.setMinHeight(d(46));
        v.setPadding(d(2),d(6),d(2),d(6));clickable(v,WHITE,9,0,tap);
    }
    private void prose(LinearLayout box,String s,int color){
        TextView v=text(box,s,17,color,false);
        v.setLineSpacing(d(5),1);WordLinks.bind(v,this::open);
    }
    private void browse(){
        label(body,"ENGLISH  /  اردو");
        EditText field=new EditText(this);
        styleField(field);field.setHint("Search a word or phrase");field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        field.setText(query);field.setSelection(query.length());body.addView(field);
        field.setOnEditorActionListener((v,id,key)->{
            if(!query.trim().isEmpty())open(query.trim());
            return true;
        });
        field.addTextChangedListener(new TextWatcher(){
            public void onTextChanged(CharSequence value,int start,int before,int count){
                query=value.toString();generation++;current.y=0;
                main.removeCallbacks(suggest);main.postDelayed(suggest,150);
            }
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e){}
        });
        LinearLayout nav=strip(body);
        chip(nav,"Games",()->show(GAMES));chip(nav,SAVED,()->show(SAVED));chip(nav,RECENT,()->show(RECENT));
        gap(body,12);results=column(this);body.addView(results);
        suggestions();
    }
    private void suggestions(){
        if(!current.name.equals(HOME))return;
        results.removeAllViews();count();
        if(query.trim().isEmpty()){
            LinearLayout box=card(results);
            label(box,installed==0?"OFFLINE DICTIONARY":"ON THIS DEVICE");
            gap(box,6);
            text(box,n(installed==0?total:installed)+" entries",25,NAVY,true);
            note(box,installed==0?"English definitions, Urdu equivalents where available and examples of usage. Tap any English word to look it up.":n(total)+" in the full dictionary  ·  Tap a word in any explanation.");
            if(pending())button(box,"View download progress",true,this::downloads);
            else{
                if(common>0)button(box,"Everyday English · "+mb(common),true,()->start("common"));
                if(bytes>0)button(box,(installed==0?"Download all":"Download remaining")+" · "+mb(bytes),common==0,()->start("all"));
                if(installed>0)button(box,"Refresh all offline copies",false,()->start(DictionaryRefresh.REFRESH+"all"));
                action(box,"Urdu translator & offline packs  ›",this::downloads);
            }
            LinearLayout day=card(results);label(day,"WORD OF THE DAY");
            lesson(day,game.daily(),true);
            button(day,"Play a word game",true,()->show(GAMES));
            button(results,"Sources & usage notes",false,this::about);
            return;
        }
        final String term=query.trim();
        final int token=generation;
        LinearLayout box=card(results);
        action(box,"Look up “"+term+"”  ›",()->open(term));
        if(installed==0){missing(box,term);return;}
        io.execute(()->{
            try{
                List<String> matches=index.suggest(term);
                main.post(()->{
                    if(generation!=token)return;
                    if(matches.isEmpty())missing(box,term);
                    else{
                        label(box,"OFFLINE MATCHES");
                        for(String title:matches)action(box,title,()->open(title));
                        if(installed<total)action(box,"Search more words with additional packs  ›",this::downloads);
                    }
                    restore();
                });
            }catch(RuntimeException e){failed(token);}
        });
    }
    private void missing(LinearLayout box,String term){
        if(installed==total){
            note(box,"No entry found. Try a base form, another spelling or a shorter phrase.");
        }else{
            note(box,installed==0?"Download the dictionary to look up this word offline.":"No match in the installed packs. More words are available to download.");
            if(pending()){button(box,"View download",true,this::downloads);return;}
            if(common>0)button(box,"Get everyday English · "+mb(common),true,()->start("common"));
            String k=EnglishLexicon.key(term);
            for(Pack p:packs)if(!p.common&&!p.installed()&&EnglishLexicon.contains(p,k)){
                button(box,"Get range "+p.title+" · "+mb(p.bytes),false,()->start(p.key));break;
            }
            button(box,"Download all remaining · "+mb(bytes),false,()->start("all"));
        }
    }
    private void failed(int token){
        main.post(()->{
            if(generation!=token)return;
            body.removeAllViews();
            LinearLayout b=card(body);
            note(b,"This entry could not be read. Reinstall the affected offline pack.");
            button(b,"Manage downloads",true,this::downloads);
        });
    }

    private void manage(){
        boolean active=pending();
        LinearLayout box=card(body);
        label(box,"OFFLINE ENGLISH");
        gap(box,7);text(box,n(installed)+" of "+n(total),23,NAVY,true);
        note(box,"Everyday English covers common and study words. The A–Z packs add the rest.");
        if(active){
            status=text(box,"Waiting for Android…",15,TEAL,true);
            meter=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
            meter.setMax(100);box.addView(meter,new LinearLayout.LayoutParams(-1,d(16)));
            button(box,"Stop download",false,()->{StudyTransfer.cancel(this,JOB,"");render();});
            refresh();
        }else{
            DownloadProgress last=StudyTransfer.progress(this,JOB,"");
            if(last.stage==DownloadProgress.Stage.PAUSED||last.stage==DownloadProgress.Stage.ERROR)
                note(box,"Download stopped. Your existing copies are safe. Check storage and connection, then retry.");
            else if(last.stage==DownloadProgress.Stage.READY && installed>0)note(box,last.detail());
            if(installed>0){
                button(box,"Refresh all offline copies",false,()->start(DictionaryRefresh.REFRESH+"all"));
                note(box,"Only changed packs are downloaded. Saved words and game scores stay on this device.");
            }
            if(bytes>0){
                if(common>0)button(box,"Everyday English · "+mb(common),true,()->start("common"));
                button(box,(installed==0?"Download all":"Download remaining")+" · "+mb(bytes),common==0,()->start("all"));
                note(box,"All remaining packs need "+mb(size)+" after installation.");
            }
        }
        if(installed>0){
            boolean back=!trail.isEmpty()&&trail.peek().name.equals(WORD);
            button(box,back?"Return to “"+trail.peek().word+"”":"Open dictionary",true,back?this::onBackPressed:this::home);
        }
        languages.panel(card(body));
        label(body,"INDIVIDUAL PACKS");gap(body,9);
        for(Pack p:packs){
            LinearLayout item=card(body);text(item,p.title,18,NAVY,true);
            note(item,n(p.count)+" entries  ·  "+(p.installed()?mb(p.size)+" on device":mb(p.bytes)+" download"));
            if(!active){
                if(p.installed()){
                    action(item,"Refresh offline copy",()->start(DictionaryRefresh.REFRESH+p.key));
                    action(item,"Remove offline copy",()->remove(p));
                }else action(item,"Download pack",()->start(p.key));
            }
        }
        button(body,"Sources & usage notes",false,this::about);
    }
    private void start(String selection){
        PersistableBundle info=new PersistableBundle();
        info.putString("selection",selection);
        try{
            if(StudyTransfer.enqueue(this,JOB,"",info)){
                if(current.name.equals(DOWNLOAD)){current.y=0;render();}else downloads();
                return;
            }
        }catch(RuntimeException e){/* Restricted Android scheduler. */}
        toast("Could not queue this download. Reopen Slashview and try again.");
    }
    private void refresh(){
        if(!resumed || !current.name.equals(DOWNLOAD))return;
        if(!pending()){
            int token=generation;
            main.post(()->{if(resumed&&token==generation){current.y=scroll.getScrollY();render();}});
            return;
        }
        DownloadProgress p=StudyTransfer.progress(this,JOB,"");
        status.setText(p.detail());meter.setIndeterminate(!p.determinate());
        if(p.determinate())meter.setProgress(p.percent());
        main.postDelayed(progress,450);
    }
    private void remove(Pack pack){
        new AlertDialog.Builder(this).setTitle("Remove "+pack.title+"?")
                .setMessage("Saved words and game scores will remain on this device.")
                .setNegativeButton("Keep",null).setPositiveButton("Remove",(dialog,which)->{
                    if(pending())return;
                    io.execute(()->{
                        index.close();
                        boolean ok=pack.removeFiles();
                        main.post(()->{
                            if(isDestroyed()||isFinishing())return;
                            if(!ok)toast("Could not remove this pack.");
                            if(current.name.equals(DOWNLOAD)){current.y=scroll.getScrollY();render();}
                        });
                    });
                }).show();
    }
    private List<String> list(String name){
        String value=prefs.getString(name,"");
        return value.isEmpty()?new ArrayList<>():new ArrayList<>(Arrays.asList(value.split("\n")));
    }
    private void remember(String name,String word,boolean keep){
        List<String> words=list(name);
        words.remove(word);
        if(keep)words.add(0,word);
        if(name.equals(RECENT)&&words.size()>60)words.remove(words.size()-1);
        prefs.edit().putString(name,TextUtils.join("\n",words)).apply();
    }
    private void shelf(){
        List<String> words=list(current.name);
        LinearLayout box=card(body);
        if(words.isEmpty())note(box,current.name.equals(SAVED)?"Tap Save on a word to revisit it here.":"Your recent words will appear here.");
        else {
            label(box,n(words.size())+" WORDS  /  ON THIS DEVICE");
            if(current.name.equals(RECENT))button(box,"Clear recent words",false,()->new AlertDialog.Builder(this)
                    .setTitle("Clear recent words on this device?").setNegativeButton("Keep",null)
                    .setPositiveButton("Clear",(d,b)->{prefs.edit().remove(RECENT).apply();render();}).show());
            for(String s:words)action(box,s,()->open(s));
        }
    }
    private void lookup(){
        String word=current.word;
        int token=generation;
        note(body,"Looking up “"+word+"”…");
        io.execute(()->{
            try{
                EnglishLexicon.Entry entry=index.find(word);
                main.post(()->{
                    if(generation!=token)return;
                    body.removeAllViews();
                    if(entry==null){
                        LinearLayout box=card(body);
                        text(box,word,24,NAVY,true);
                        String[] row=game.lesson(word);
                        if(row!=null)lesson(box,row,false);
                        List<String[]> extra=usage.get(EnglishLexicon.key(word));
                        if(extra!=null)showUses(box,extra);
                        if(extra==null && row==null){
                            missing(box,word);
                            if(word.contains("-"))related(box,"Try separately",Arrays.asList(word.split("-")));
                            translation(box,word,"Translate word with Google");
                        }else if(installed<total)action(box,"Get the full entry  ›",this::downloads);
                    }else{
                        try{definition(entry);}catch(JSONException ex){failed(token);return;}
                    }
                    restore();
                });
            }catch(Exception e){failed(token);}
        });
    }
    private void definition(EnglishLexicon.Entry entry)throws JSONException{
        String title=entry.title;
        JSONObject bodyData=entry.body;
        JSONArray groups=bodyData.getJSONArray("g");
        remember(RECENT,title,true);
        LinearLayout intro=card(body);
        String k=EnglishLexicon.key(title);
        label(intro,k.equals(EnglishLexicon.key(current.word))?"ENGLISH":"LOOKUP  /  "+current.word);
        gap(intro,5);text(intro,title,28,NAVY,true);
        Set<String> ipa=new LinkedHashSet<>(),urduDirect=new LinkedHashSet<>();
        for(int i=0;i<groups.length();i++){
            JSONObject group=groups.getJSONObject(i);
            ipa.addAll(strings(group.optJSONArray("i")));
            JSONArray translations=group.optJSONArray("u");
            if(translations!=null)for(int j=0;j<translations.length();j++)urduDirect.add(translations.getJSONArray(j).getString(0));
        }
        if(!ipa.isEmpty())note(intro,TextUtils.join("   ",ipa));
        gap(intro,9);
        LinearLayout tools=strip(intro);
        TextView save=chip(tools,list(SAVED).contains(title)?"Saved ✓":"Save",()->{});
        save.setOnClickListener(v->{
            boolean next=!list(SAVED).contains(title);
            remember(SAVED,title,next);save.setText(next?"Saved ✓":"Save");
        });
        chip(tools,"Listen UK",()->languages.pronounce(title,Locale.UK));
        chip(tools,"Listen US",()->languages.pronounce(title,Locale.US));
        if(!entry.bases.isEmpty())related(intro,"Other lookups",entry.bases);
        note(intro,"Tap any English word to see its meaning. Back returns to your place.");
        List<String[]> uses=usage.get(k);
        if(uses!=null){
            List<String> terms=new ArrayList<>();
            for(String[] use:uses)terms.add(use[2]);
            urdu(intro,TextUtils.join("  ·  ",terms));
        }else if(!urduDirect.isEmpty())urdu(intro,TextUtils.join("، ",urduDirect));
        List<String> reverse=strings(bodyData.optJSONArray("ur"));reverse.removeAll(urduDirect);
        if(!reverse.isEmpty()){
            LinearLayout related=column(this);
            intro.addView(related);
            Runnable reveal=()->{
                related.removeAllViews();
                note(related,"Urdu words with a related English gloss. Some apply only to other senses.");
                urdu(related,TextUtils.join("، ",reverse));
            };
            if(reverse.size()<=3 && uses==null && urduDirect.isEmpty())reveal.run();
            else action(related,"Other Urdu associations  ›",reveal);
        }
        translation(intro,title,"Translate word with Google");
        if(uses!=null)showUses(card(body),uses);
        String[] study=game.lesson(title);
        if(study!=null){
            LinearLayout box=card(body);label(box,"BILINGUAL PRACTICE");lesson(box,study,false);
        }
        JSONArray sample=bodyData.optJSONArray("sample");
        if(sample!=null){
            LinearLayout context=card(body);label(context,"IN CONTEXT");gap(context,7);
            prose(context,sample.getString(0),INK);
            if(sample.length()>3)urdu(context,sample.getString(3));
            else translation(context,sample.getString(0),"Translate with Google");
            for(int i=0;i<sample.length();i+=3){
                String id=sample.getString(i+2);
                link(context,"Tatoeba #"+id+" · "+sample.getString(i+1)+" · CC BY 2.0 FR","https://tatoeba.org/en/sentences/show/"+id);
            }
        }
        for(int i=0;i<groups.length();i++)group(groups.getJSONObject(i),title);
        LinearLayout credits=card(body);
        label(credits,"SOURCES  /  CC BY-SA 4.0");
        Set<String> titles=new LinkedHashSet<>();titles.add(title);
        for(int i=0;i<groups.length();i++)titles.add(groups.getJSONObject(i).optString("name",title));
        for(String t:titles)wiki(credits,t,"English");
        for(String u:reverse)wiki(credits,u,"Urdu");
        button(credits,"Sources & usage notes",false,this::about);
        button(body,"New search",true,this::home);
    }
    private void showUses(LinearLayout box,List<String[]> uses){
        label(box,"EVERYDAY USE");
        for(String[] use:uses){
            gap(box,12);
            prose(box,use[1],INK);
            urdu(box,use[2]);
            prose(box,use[3],MUTED);
            urdu(box,use[4]);
        }
    }
    private void group(JSONObject group,String title)throws JSONException{
        LinearLayout box=card(body);
        String name=group.optString("name",title);
        label(box,EnglishLexicon.part(group.getString("p")).toUpperCase(Locale.ROOT)+(name.equals(title)?"":"  /  "+name));
        JSONArray ur=group.optJSONArray("u");
        if(ur!=null)for(int j=0;j<ur.length();j++){
            JSONArray pair=ur.getJSONArray(j);
            if(pair.optString(1).isEmpty())continue;
            gap(box,6);prose(box,pair.getString(1),MUTED);urdu(box,pair.getString(0));
        }
        JSONArray senses=group.getJSONArray("s");
        for(int j=0;j<senses.length();j++){
            JSONArray sense=senses.getJSONArray(j);
            gap(box,10);
            String tags=sense.getString(1);
            if(senses.length()>1||!tags.isEmpty()){
                text(box,(senses.length()>1?(j+1)+"  ":"")+tags,14,TEAL,true);gap(box,4);
            }
            String definition=sense.getString(0);
            prose(box,definition,INK);
            JSONArray examples=sense.getJSONArray(2);
            StringBuilder translate=new StringBuilder(definition);
            for(int k=0;k<examples.length();k++){
                gap(box,7);String sentence=examples.getString(k);
                LinearLayout example=column(this);
                example.setPadding(d(10),d(7),d(8),d(7));
                example.setBackground(background(this,PALE_BLUE,10,0));box.addView(example);
                prose(example,sentence,NAVY);
                translate.append("\n").append(sentence);
            }
            translation(box,translate.toString(),"Translate with Google");
        }
        String[] keys={"f","y","a","d","r"};
        String[] labels={"Word forms","Synonyms","Antonyms","Derived words","Related words"};
        for(int j=0;j<keys.length;j++)related(box,labels[j],strings(group.optJSONArray(keys[j])));
        if(group.has("o")){
            gap(box,12);label(box,"WORD ORIGIN");gap(box,4);prose(box,group.getString("o"),MUTED);
        }
    }
    private List<String> strings(JSONArray array){
        ArrayList<String> out=new ArrayList<>();
        if(array!=null)for(int i=0;i<array.length();i++)out.add(array.optString(i));
        return out;
    }
    private void related(LinearLayout box,String title,List<String> terms){
        if(terms.isEmpty())return;
        gap(box,11);label(box,title.toUpperCase(Locale.ROOT));gap(box,7);
        LinearLayout line=strip(box);
        for(String term:terms)chip(line,term,()->open(term));
    }
    private void translation(LinearLayout parent,String value,String title){
        LinearLayout box=column(this);
        parent.addView(box,new LinearLayout.LayoutParams(-1,-2));
        TextView link=text(box,title,14,TEAL,true);
        link.setMinHeight(d(42));link.setGravity(Gravity.CENTER_VERTICAL);
        link.setOnClickListener(v->languages.translate(box,value,this::downloads));
    }
    private void wiki(LinearLayout box,String term,String language){
        link(box,"Wiktionary · "+term,"https://en.wiktionary.org/wiki/"+Uri.encode(term.replace(' ','_'))+"#"+language);
    }
    private void link(LinearLayout box,String title,String url){
        TextView v=text(box,title,13,BLUE,false);v.setMinHeight(d(39));v.setGravity(Gravity.CENTER_VERTICAL);
        v.setOnClickListener(view->{
            try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}
            catch(ActivityNotFoundException e){toast("A browser is required to open this source.");}
        });
    }
    private void about(){
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=column(this);box.setPadding(d(21),d(9),d(21),d(12));scroll.addView(box);
        note(box,"Entries include rare, historical and offensive expressions. Meanings, examples and Urdu coverage vary. Check the sense and source before relying on a translation. For language study only.");
        note(box,"Definitions, word relationships, pronunciations, usage examples and Urdu terms adapted from English Wiktionary contributors via Kaikki.org and Wiktextract by Tatu Ylönen. October 2026 snapshot. Entries were selected, normalised, abbreviated and combined. Related Urdu words come from reverse glosses and may cover a different sense.");
        link(box,"Wiktionary contributors · source","https://en.wiktionary.org/");
        link(box,"Kaikki.org · extracted data","https://kaikki.org/dictionary/");
        link(box,"Adapted dictionary · CC BY-SA 4.0","https://creativecommons.org/licenses/by-sa/4.0/");
        note(box,"Sentence pairs and examples credited to Tatoeba are separate works. Tap the author and sentence number on the entry to view the original online.");
        link(box,"Tatoeba · CC BY 2.0 France","https://creativecommons.org/licenses/by/2.0/fr/");
        note(box,"Games and bilingual lessons use original practice material. Lookups, saved words and scores stay on this device. Offline voice availability depends on your Android settings.");
        note(box,"Optional on-device machine translation is powered by Google Translate. Translations may be inaccurate. The English text is the reference.");
        link(box,"Google Translate","https://translate.google.com/");
        new AlertDialog.Builder(this).setTitle("Sources & usage notes").setView(scroll).setPositiveButton("Done",null).show();
    }

    private void lesson(LinearLayout box,String[] row,boolean title){
        if(title){gap(box,6);text(box,row[0],24,NAVY,true);if(installed>0)action(box,"Open entry  ›",()->open(row[0]));}
        urdu(box,row[1]);prose(box,row[2],INK);
        gap(box,8);prose(box,row[3],MUTED);urdu(box,row[4]);
    }
    private void games(){
        LinearLayout box=card(body);
        label(box,"OFFLINE PRACTICE");
        gap(box,6);text(box,game.deck.size()+" bilingual lessons",22,NAVY,true);
        note(box,"Ten questions per round. Try to beat your best score and streak.");
        for(int i=0;i<WordPractice.MODES.length;i++){
            int mode=i;
            button(box,WordPractice.MODES[i]+"  ·  "+prefs.getInt("best"+i,0)+"/10",i==0,()->{
                game.begin(mode);show(PLAY);
            });
        }
        note(box,"Best streak  ·  "+prefs.getInt("streak",0)+" in a row");
    }
    private void play(){
        int mode=game.mode;
        LinearLayout top=card(body);
        label(top,WordPractice.MODES[mode].toUpperCase(Locale.ROOT));
        if(game.number>=WordPractice.ROUND){
            text(top,game.score+" / "+WordPractice.ROUND,32,NAVY,true);
            note(top,"Best streak this round  ·  "+game.best);
            button(top,"Play again",true,()->{game.begin(mode);current.y=0;render();});
            button(top,"All games",false,this::onBackPressed);
            return;
        }
        note(top,"Question "+(game.number+1)+" of 10  ·  "+game.score+" correct  ·  Streak "+game.streak);
        gap(top,14);text(top,game.prompt(),21,NAVY,true);
        if(game.answered){
            gap(top,12);
            text(top,game.streak>0?"Correct":"Answer  ·  "+game.answer(game.current()),18,game.streak>0?TEAL:AMBER,true);
            button(top,game.number==9?"See results":"Next question",true,()->{
                game.number++;
                if(game.number<WordPractice.ROUND)game.prepare();
                else prefs.edit().putInt("best"+mode,Math.max(game.score,prefs.getInt("best"+mode,0))).apply();
                current.y=0;render();
            });
            lesson(card(body),game.current(),true);
        }else if(mode==5){
            EditText answer=new EditText(this);styleField(answer);answer.setHint("Type the English word");
            answer.setSingleLine(true);answer.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            answer.setImeOptions(EditorInfo.IME_ACTION_DONE);top.addView(answer);
            answer.setOnEditorActionListener((v,id,key)->{submit(answer.getText().toString());return true;});
            button(top,"Check spelling",true,()->submit(answer.getText().toString()));
        }else{
            for(int choice:game.choices){
                String s=game.answer(game.deck.get(choice));
                Button answer=button(top,s,false,()->submit(s));
                if(mode==1){answer.setTextSize(19);answer.setTextDirection(View.TEXT_DIRECTION_RTL);}
            }
        }
    }
    private void submit(String answer){
        if(game.answered)return;
        game.check(answer);
        if(game.best>prefs.getInt("streak",0))prefs.edit().putInt("streak",game.best).apply();
        current.y=0;render();
    }
}
