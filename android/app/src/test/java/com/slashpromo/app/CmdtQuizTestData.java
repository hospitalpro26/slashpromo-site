package com.slashpromo.app;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Synthetic banks keep every test independent of private clinical material. */
final class CmdtQuizTestData {
    static JSONObject bank(CmdtMcqBank.Subject subject)throws JSONException {
        JSONArray sets=new JSONArray();
        for(int s=0;s<12;s++) {
            JSONArray questions=new JSONArray();
            for(int n=0;n<25;n++) {
                int id=s*25+n+1;
                questions.put(new JSONObject().put("id",id).put("stem",stem(subject,id))
                        .put("options",new JSONArray().put("One").put("Two").put("Three").put("Four"))
                        .put("answer",1).put("why","Synthetic explanation "+id)
                        .put("page",subject.first).put("source",""));
            }
            sets.put(new JSONObject().put("title","Synthetic set "+(s+1)).put("items",questions).put("sources",new JSONObject()));
        }
        return new JSONObject().put("system",subject.title).put("version",1).put("sets",sets);
    }
    static String stem(CmdtMcqBank.Subject subject,int id){return "Synthetic "+subject.label+" question "+id;}
    private CmdtQuizTestData(){}
}
