package com.slashpromo.app;

import java.net.URLEncoder;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/** Independent long-case approval: never reuses the Short Cases entitlement. */
final class LongCaseService {
    static final String ACCESS = "/v1/long-cases/access";
    static final String REQUEST = "/v1/long-cases/request";
    static final String RESPIRATORY = "/v1/long-cases/study/respiratory";
    static final String CARDIOVASCULAR = "/v1/long-cases/study/cardiovascular";
    private static final String STUDY_PREFIX="/v1/long-cases/study/";
    static boolean isStudySystem(String system){return system!=null&&java.util.Arrays.asList("respiratory","cardiovascular","gastroenterology","hepatobiliary","nephrology","rheumatology","neurology","endocrinology","hematology","dermatology","miscellaneous").contains(system);}
    static String studyPath(String system){if(!isStudySystem(system))throw new IllegalArgumentException("Invalid system");return STUDY_PREFIX+system;}
    static final String OWNER = "/v1/owner/long-cases";
    private static final Pattern OWNER_LIST=Pattern.compile(
        "/v1/owner/long-cases(?:\\?(?:q=[A-Za-z0-9%+_.~*\\-]{1,800}|status=pending)(?:&after=[a-f0-9]{32})?|\\?after=[a-f0-9]{32})?");
    static boolean isJsonPath(String path) {
        return ACCESS.equals(path) || REQUEST.equals(path) || (path!=null&&path.startsWith(STUDY_PREFIX)&&isStudySystem(path.substring(STUDY_PREFIX.length())))
            || (path != null && OWNER_LIST.matcher(path).matches())
            || (OWNER + "/issue").equals(path)
            || (OWNER + "/approve").equals(path)
            || (OWNER + "/revoke").equals(path);
    }
    static String listPath(boolean pendingOnly,String query,String after) {
        String filter="";
        if(!query.isEmpty()){
            try {filter="?q="+URLEncoder.encode(query,"UTF-8");}
            catch(java.io.UnsupportedEncodingException impossible){throw new AssertionError(impossible);}
        } else if(pendingOnly) filter="?status=pending";
        if(!after.isEmpty()) filter+=(filter.isEmpty()?"?":"&")+"after="+after;
        return OWNER+filter;
    }
    static JSONObject changes(Object... pairs) {
        JSONObject result=new JSONObject();
        try {for(int i=0;i<pairs.length;i+=2)result.put((String)pairs[i],pairs[i+1]);}
        catch(JSONException invalid){throw new IllegalArgumentException(invalid);}
        return result;
    }
}
