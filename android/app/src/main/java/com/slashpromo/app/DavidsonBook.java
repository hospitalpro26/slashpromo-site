package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

final class DavidsonBook {
    static final int PAGES=1428, INDEX=1388;
    static final String PDF_HASH="be9776b7ad7a2758e2a86d9dae905bd1d78e35865dee3dd530bad8b8e3a864f1";
    static final String DB_HASH="e573eae9051bcdb05a9dc028c3ef2297ed96bfa0d56dff8babb13365586ee969";
    static File directory(Context c,String account){
        if(!account.matches("[a-f0-9]{32}"))throw new IllegalStateException("Book approval required");
        return new File(new File(c.getNoBackupFilesDir(),BookEdition.DAVIDSON.folder),account+"-24");
    }
    static File extract(InputStream in, File dest)throws Exception{
        return CmdtBook.extract(in,dest,PDF_HASH,DB_HASH,"Davidson’s 24th edition");
    }
    /** Swap only a verified staged book; retain the previous download if the swap fails. */
    static synchronized void install(File stage,File dest)throws Exception{
        if(DavidsonOfflineState.isInstalled(dest)){CmdtBook.discard(stage);return;}
        replace(stage,dest);
    }
    static synchronized void replace(File stage,File dest)throws Exception{
        File backup=new File(dest.getParentFile(),dest.getName()+"-repair-"+java.util.UUID.randomUUID());
        boolean previous=dest.exists();
        if(previous)android.system.Os.rename(dest.getPath(),backup.getPath());
        try{android.system.Os.rename(stage.getPath(),dest.getPath());}
        catch(Exception failed){
            if(previous)android.system.Os.rename(backup.getPath(),dest.getPath());
            throw failed;
        }
        if(previous)CmdtBook.discard(backup);
    }
    static String[] expressions(String query){
        String q=query.trim().toLowerCase(Locale.ROOT);
        String alternate=q.replace("anemia","anaemia").replace("edema","oedema")
                .replace("celiac","coeliac").replace("ischemi","ischaemi").replace("esophag","oesophag")
                .replace("pediatr","paediatr").replace("leukemi","leukaemi").replace("hypoglycemi","hypoglycaemi")
                .replace("hyperglycemi","hyperglycaemi").replace("hemorr","haemorr").replace("hematol","haematol")
                .replace("hematur","haematur").replace("hemol","haemol").replace("fetal","foetal");
        switch(q){
            case "af":alternate="atrial fibrillation";break;
            case "ckd":alternate="chronic kidney disease";break;
            case "chf":alternate="heart failure";break;
            case "ra":alternate="rheumatoid arthritis";break;
            case "sle":alternate="systemic lupus erythematosus";break;
            case "ms":alternate="multiple sclerosis";break;
            case "gbs":alternate="guillain barre";break;
            default:if(alternate.equals(q))return CmdtBook.expressions(q);
        }
        String first=CmdtBook.terms(q),second=CmdtBook.terms(alternate);
        if(first.isEmpty())return new String[0];
        return first.equals(second)?new String[]{first}:new String[]{first,second};
    }
    static ArrayList<String[]> findTopics(SQLiteDatabase db,String[] terms,String scope,String query,int offset){
        String select="SELECT docid FROM topic_search WHERE title MATCH ?";
        String hits=terms.length==1?select:select+" UNION "+select;
        String sql="WITH hits(id) AS ("+hits+") SELECT t.title,c.title || CASE WHEN t.context='' THEN '' ELSE ' · '||t.context END,"+
            "p.label,t.page,t.col,t.y FROM hits JOIN topics t ON t.id=hits.id JOIN chapters c ON c.id=t.chapter JOIN pages p ON p.id=t.page WHERE 1=1"+scope+
            " ORDER BY (t.title=? COLLATE NOCASE) DESC,(instr(lower(t.title),lower(?))>0) DESC,t.title COLLATE NOCASE,t.id LIMIT 36 OFFSET ?";
        ArrayList<String> args=new ArrayList<>(Arrays.asList(terms));args.add(query);args.add(query);args.add(""+offset);
        return CmdtBook.rows(db,sql,args.toArray(new String[0]));
    }
    private DavidsonBook(){}
}
