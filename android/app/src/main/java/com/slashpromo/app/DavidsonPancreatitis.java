package com.slashpromo.app;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.RectF;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import com.tom_roush.pdfbox.io.MemoryUsageSetting;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripperByArea;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Locale;

/** Only navigation/layout metadata ships with the app. Text and figures stay in the approved local book. */
final class DavidsonPancreatitis {
    static final String[] KEYS={"acute","chronic"};
    static String title(String key){return "chronic".equals(key)?"Chronic pancreatitis":"Acute pancreatitis";}
    static String key(String title){
        if("Acute pancreatitis".equalsIgnoreCase(title)||"Pancreatitis, acute".equalsIgnoreCase(title))return "acute";
        if("Chronic pancreatitis".equalsIgnoreCase(title)||"Pancreatitis, chronic".equalsIgnoreCase(title))return "chronic";
        return "";
    }
    static int first(String key){return "chronic".equals(key)?852:850;}
    static int last(String key){return "chronic".equals(key)?854:852;}
    static boolean matches(String key,String query){
        String hay=(title(key)+" pancreas causes aetiology pathophysiology clinical features investigations diagnosis complications management treatment "+
                ("acute".equals(key)?"glasgow severity pseudocyst necrosis":"alcohol pain relief malabsorption intervention imaging")).toLowerCase(Locale.ROOT);
        String[] terms=query.trim().toLowerCase(Locale.ROOT).split("\\s+");
        if(query.trim().length()<2)return false;
        for(String term:terms)if(!hay.contains(term))return false;
        return true;
    }
    static int physical(SQLiteDatabase db,int printed){
        ArrayList<String[]> rows=CmdtBook.rows(db,"SELECT id FROM pages WHERE chapter=23 AND label=?",String.valueOf(printed));
        if(rows.size()!=1)throw new IllegalStateException("Davidson page unavailable");
        return Integer.parseInt(rows.get(0)[0]);
    }
    static JSONArray sections(Context context,String key)throws Exception{
        if(!"acute".equals(key)&&!"chronic".equals(key))throw new IllegalArgumentException("Unknown topic");
        try(InputStream in=context.getResources().openRawResource(R.raw.davidson_pancreatitis)){
            java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();byte[] b=new byte[8192];
            for(int n;(n=in.read(b))!=-1;)out.write(b,0,n);
            return new JSONObject(out.toString("UTF-8")).getJSONArray(key);
        }
    }
    static RectF rect(JSONArray r)throws Exception{return new RectF((float)r.getDouble(1),(float)r.getDouble(2),(float)r.getDouble(3),(float)r.getDouble(4));}
    static final class Answer {final String text;final ArrayList<Bitmap> images;
        Answer(String t,ArrayList<Bitmap> i){text=t;images=i;}
        void discard(){for(Bitmap b:images)b.recycle();}
    }
    static Answer read(File directory,JSONObject section)throws Exception{
        File pdf=new File(directory,"original.pdf");ArrayList<Bitmap> images=new ArrayList<>();StringBuilder text=new StringBuilder();
        try(SQLiteDatabase db=CmdtBook.open(directory)){
            JSONArray regions=section.getJSONArray("regions"),texts=section.optJSONArray("textRegions");
            if(texts==null)texts=regions;
            try(PDDocument doc=PDDocument.load(pdf,MemoryUsageSetting.setupTempFileOnly())){
                for(int i=0;i<texts.length();i++){
                    JSONArray r=texts.getJSONArray(i);if(r.optInt(5)==1)continue;
                    PDFTextStripperByArea reader=new PDFTextStripperByArea();reader.setSortByPosition(true);
                    reader.addRegion("section",rect(r));reader.extractRegions(doc.getPage(physical(db,r.getInt(0))-1));
                    String part=readable(reader.getTextForRegion("section"));
                    if(part.isEmpty())throw new java.io.IOException("No source text");
                    if(text.length()>0)text.append("\n\n");text.append(part);
                }
            }
            for(int i=0;i<regions.length();i++){
                JSONArray r=regions.getJSONArray(i);if(r.optInt(5)!=1)continue;
                RectF area=rect(r);float scale=2.5f;
                try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
                    PdfRenderer renderer=new PdfRenderer(fd);PdfRenderer.Page page=renderer.openPage(physical(db,r.getInt(0))-1)){
                    Bitmap bmp=Bitmap.createBitmap(Math.round(area.width()*scale),Math.round(area.height()*scale),Bitmap.Config.ARGB_8888);
                    images.add(bmp);bmp.eraseColor(Color.WHITE);Matrix matrix=new Matrix();matrix.setScale(scale,scale);matrix.postTranslate(-area.left*scale,-area.top*scale);
                    page.render(bmp,null,matrix,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                }
            }
            return new Answer(text.toString(),images);
        }catch(Exception e){for(Bitmap b:images)b.recycle();throw e;}
    }
    static String readable(String raw){
        // Verified embedded glyphs for the body/table fonts on printed pages 850–854.
        return raw.replace("\ue01e","fi").replace("\ue01f","fl").replace("\ue04a","•").replace("\ue04c","•")
                .replaceAll("(?<=\\p{L})-\\s*\\n(?=\\p{Ll})", "").trim();
    }
    private DavidsonPancreatitis(){}
}
