package com.slashpromo.app;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read existing per-member recall flags, never private answers or personal PDF text. */
final class ClinicalRevisionSource {
    static final String ID="revision.clinical.id", SCOPE="revision.clinical.scope";
    private ClinicalRevisionSource() {}

    static String key(String collection,String id) { return "clinical/"+collection+"/"+id; }

    static boolean launched(Activity host) {
        Intent intent=host.getIntent();
        return intent!=null && intent.hasExtra(ID);
    }

    // The caller first completes normal account and section approval. Always bind a
    // shortcut to the original member, including on process recreation.
    static RecallReview.Focus target(Intent intent,String account,String scope) {
        if(intent==null || scope==null || account==null || account.isEmpty()
                || !account.equals(intent.getStringExtra(RevisionItem.ACCOUNT))
                || !scope.equals(intent.getStringExtra(SCOPE)))return null;
        String id=intent.getStringExtra(ID);
        return id==null || id.isEmpty() || id.length()>240 ? null :
                new RecallReview.Focus(Collections.singletonList(id),RecallReview.DASHBOARD,0);
    }

    static void collect(Context context,String account,ExamPolicy policy,List<RevisionItem> out) {
        if(policy==null || account==null || account.isEmpty())return;
        if(policy.allows("short-cases")){
            String scope="short-cases";
            for(Map.Entry<String,Integer> e:flags(context,account,scope).entrySet()){
                ShortCaseBookActivity.ReadingPlace place=ShortCaseBookActivity.ReadingPlace.recallPlace(e.getKey());
                if(place!=null)add(out,scope,scope,e,"ABM · Short cases",place.system.title,place.label(),
                        ShortCaseBookActivity.class);
            }
        }
        if(policy.allows("long-cases")){
            String scope="long-cases";
            for(Map.Entry<String,Integer> e:flags(context,account,scope).entrySet()){
                int[] entry=LongCaseBookActivity.recallEntry(e.getKey());
                if(entry==null)continue;
                String system=LongCaseBookActivity.SystemGroup.of(entry[0]).display();
                add(out,scope,scope,e,"ABM · Long cases",system,LongCaseBookActivity.recallTitle(entry),
                        LongCaseBookActivity.class);
            }
        }
        if(policy.allows("oxford-clinical")){
            String scope="oxford-clinical";
            OxfordTopicStudy study=new OxfordTopicStudy();
            for(Map.Entry<String,Integer> e:flags(context,account,scope).entrySet()){
                int[] entry=OxfordClinicalActivity.recallEntry(context,study,e.getKey());
                if(entry==null)continue;
                OxfordClinicalIndex.Chapter c=OxfordClinicalIndex.CHAPTERS[entry[0]];
                String title=c.topics.get(entry[1]).title+" · Question "+(entry[2]+1);
                add(out,scope,scope,e,"Oxford Handbook",c.title,title,OxfordClinicalActivity.class);
            }
        }
        for(ToacsCategory category:ToacsCategory.values()){
            if(!manual(category) || !policy.allows(category.examSection()))continue;
            String scope=scope(category);
            Map<String,Integer> saved=flags(context,account,scope);
            if(saved.isEmpty())continue;
            JSONArray stations=installed(context,category);
            String subject=category.isTips()?"TOACS at Your Tips":category.isLongCase()?"Clinical cases":"FCPS-II TOACS";
            int missing=0;
            for(Map.Entry<String,Integer> e:saved.entrySet()){
                String id=e.getKey(),title;
                int[] index=RecallReview.find(stations,id);
                if(index!=null){
                    title=(category.isLongCase()?"Case ":"Station ")+(index[0]+1)+" · Question "+(index[1]+1);
                    JSONObject card=stations.optJSONObject(index[0]);
                    JSONArray questions=card.optJSONArray("questions");
                    JSONObject q=questions==null?null:questions.optJSONObject(index[1]);
                    if(q!=null){
                        String prompt=q.optString("question").trim();
                        if(!prompt.isEmpty())title+=" · "+(prompt.length()>115?prompt.substring(0,112)+"…":prompt);
                    }
                }else{
                    // Uninstalling a pack retains flags. A reinstall must resolve
                    // by station ID, never by a guessed list position.
                    if(stations!=null||!id.matches("[A-Za-z0-9._-]+[.][0-9]{1,4}"))continue;
                    title="Saved prompt "+(++missing)+" · Download required";
                }
                add(out,category.examSection(),scope,e,subject,category.tipsTitle(),title,
                        category.isTips()?TipsActivity.class:LibraryActivity.class);
            }
        }
    }

    private static boolean manual(ToacsCategory category) {
        return !category.isHepatology() && !category.isTuberculosis() && category!=ToacsCategory.CRITERIA;
    }

    static ToacsCategory stationCategory(String scope,boolean tips) {
        for(ToacsCategory item:ToacsCategory.values())
            if(manual(item) && item.isTips()==tips && scope(item).equals(scope))return item;
        return null;
    }

    static String scope(ToacsCategory category){
        return (category.isTips()?"toacs-tips.":"station.")+category.id;
    }

    private static Map<String,Integer> flags(Context context,String account,String scope) {
        Map<String,Integer> result=new TreeMap<>();
        for(Map.Entry<String,?> e:RecallReview.preferences(context,account,scope).getAll().entrySet()){
            if(!e.getKey().startsWith("item.")||!(e.getValue() instanceof Integer))continue;
            int f=(Integer)e.getValue();
            if(f>0 && f<= (RecallReview.IMPORTANT|RecallReview.KNOWN))
                result.put(e.getKey().substring(5),f);
        }
        return result;
    }

    private static void add(List<RevisionItem> out,String section,String scope,Map.Entry<String,Integer> e,
                            String subject,String topic,String title,Class<? extends Activity> destination){
        int flags=e.getValue();
        int state=(flags&RecallReview.AGAIN)!=0?RevisionItem.REVISE:
                (flags&RecallReview.KNOWN)!=0?RevisionItem.RECALLED:RevisionItem.UNANSWERED;
        String id=e.getKey();
        out.add(new RevisionItem(key(scope,id),section,subject,topic,title,state,
                (flags&RecallReview.IMPORTANT)!=0,
                ctx->new Intent(ctx,destination).putExtra(SCOPE,scope).putExtra(ID,id)));
    }

    private static JSONArray installed(Context context,ToacsCategory category){
        try(InputStream in=new ToacsPackStore(context).openStations(category);
            ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
            byte[] buffer=new byte[8192];
            int count;
            while((count=in.read(buffer))!=-1){
                if(bytes.size()+count>4*1024*1024)return null;
                bytes.write(buffer,0,count);
            }
            return new JSONArray(bytes.toString("UTF-8"));
        }catch(Exception missing){return null;}
    }
}
