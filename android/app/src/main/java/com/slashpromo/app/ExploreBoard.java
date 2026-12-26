package com.slashpromo.app;

import android.app.DatePickerDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.util.Calendar;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.slashpromo.app.OwnerUi.*;

final class ExploreBoard {
    private final ExploreActivity a;
    private final String section;
    private final boolean market;
    private final String[] kinds;
    private int offset,kind;
    private boolean mine;
    private String query="",city="",image,deadline;
    private ImageView preview;

    ExploreBoard(ExploreActivity a,String section){
        this.a=a;this.section=section;
        market=section.equals("market");
        kinds=ExploreActivity.choices(a.hub.optJSONObject("kinds").optJSONArray(section),"All categories");
    }
    private static String value(EditText field){return field.getText().toString().trim();}
    void list(){
        a.page(mine?"My posts":market?"Marketplace":"Jobs & residency",mine?this::browse:a::home);
        LinearLayout top=a.card("");
        OwnerUi.button(top,market?"Sell an item":"Post a vacancy",true,this::create);
        a.button(top,mine?"Browse all":"My posts",()->{mine=!mine;reset();});
        EditText q=a.input(top,market?"Search items":"Search vacancies",80);
        q.setSingleLine();q.setText(query);
        EditText location=a.input(top,"City",45);location.setSingleLine();location.setText(city);
        Spinner category=a.pick(top,"Category",kinds);category.setSelection(kind);
        a.button(top,"Search",()->{
            query=value(q);city=value(location);kind=category.getSelectedItemPosition();offset=0;list();
        });
        if(!query.isEmpty()||!city.isEmpty()||kind!=0)a.button(top,"Clear filters",this::reset);
        a.text(top,market?"Check the item and meet in a public place before paying. Slashview does not handle payments.":"Check with the employer. Never send fees or identity documents through chat.");
        a.call("post.list",a.obj("section",section,"mine",mine,"offset",offset,"q",query,"city",city,"kind",kind==0?"":kinds[kind]),r->{
            JSONArray rows=r.optJSONArray("rows");
            if(rows==null||rows.length()==0)a.text(a.card("No matching posts"),"Try another search or submit a post for review.");
            for(int i=0;rows!=null&&i<Math.min(8,rows.length());i++){
                JSONObject p=rows.optJSONObject(i);LinearLayout item=render(a,p);
                String status=p.optString("status");
                if(p.optString("author").equals(a.user.optString("id"))){
                    if(market&&status.equals("active"))a.button(item,"Mark sold",()->close(p,true));
                    if(status.equals("active")||status.equals("pending"))a.button(item,"Close post",()->close(p,false));
                }else{
                    if(a.hub.optJSONObject("access").optBoolean("chat")&&p.optInt("contactable")==1)
                        OwnerUi.button(item,market?"Message seller":"Ask about role",true,()->new ExploreChat(a).open("inbox",p.optString("author"),this::list));
                    a.button(item,"Report",()->report(p));
                }
            }
            if(offset>0)a.button(a.body,"Previous",()->{offset-=8;list();});
            if(rows!=null&&rows.length()>8)a.button(a.body,"Next",()->{offset+=8;list();});
        });
    }
    private void browse(){mine=false;reset();}
    private void reset(){query="";city="";kind=offset=0;list();}
    static LinearLayout render(ExploreActivity a,JSONObject p){
        LinearLayout item=a.card(p.optString("title"));
        if(p.optInt("featured")==1)OwnerUi.text(item,"Featured",13,TEAL,true);
        a.text(item,p.optString("category")+" · "+p.optString("city"));
        if(!p.isNull("photo")){
            ImageView img=new ImageView(a);
            img.setContentDescription("Listing photo");
            img.setAdjustViewBounds(true);img.setMaxHeight(dp(a,280));
            if(display(img,p.optString("photo")))item.addView(img,-1,-2);
            else a.text(item,"Photo unavailable. Do not approve this listing.");
        }
        boolean goods=p.optString("section").equals("market");
        String sub=goods?String.format(Locale.US,"Rs %,d · %s",p.optLong("price"),p.optString("quality")):"Apply by "+p.optString("deadline");
        OwnerUi.text(item,sub,16,TEAL,true);gap(item,8);a.text(item,p.optString("details"));gap(item,8);
        String status=p.optString("status");
        if(!goods&&status.equals("active")&&p.optString("deadline").compareTo(a.hub.optString("today"))<0)status="expired";
        OwnerUi.text(item,p.optString("name")+" · "+status,13,MUTED,false);
        return item;
    }
    private void report(JSONObject p){
        a.page("Report post",this::list);
        LinearLayout card=a.card(p.optString("title"));
        Spinner reason=a.pick(card,"Reason",ExploreActivity.choices(a.hub.optJSONArray("reasons"),"Choose a reason"));
        OwnerUi.button(card,"Send to owner",true,()->{
            if(reason.getSelectedItemPosition()==0){a.toast("Choose a reason.");return;}
            a.call("post.report",a.obj("section",section,"id",p.optString("id"),"reason",reason.getSelectedItem().toString()),r->{a.toast("Sent for review.");list();});
        });
    }
    private void close(JSONObject p,boolean sold){
        a.confirm(sold?"Mark sold?":"Close this post?",p.optString("title"),()->
            a.call("post.close",a.obj("id",p.optString("id"),"section",section,"sold",sold),r->list()));
    }
    private void create(){
        a.page(market?"Sell an item":"Post a vacancy",this::list);
        image=null;deadline=null;
        LinearLayout form=a.card(market?"Item details":"Vacancy details");
        EditText title=a.input(form,market?"Item name":"Job title and institution",85);
        EditText place=a.input(form,"City",45);place.setSingleLine();
        Spinner category=a.pick(form,"Category",ExploreActivity.choices(a.hub.optJSONObject("kinds").optJSONArray(section),"Select a category"));
        final EditText price;
        final Spinner quality;
        if(market){
            quality=a.pick(form,"Condition",ExploreActivity.choices(a.hub.optJSONArray("quality"),"Select condition"));
            price=a.input(form,"Price in whole PKR",8);price.setInputType(InputType.TYPE_CLASS_NUMBER);
            preview=new ImageView(a);preview.setContentDescription("Your item photo");
            preview.setAdjustViewBounds(true);preview.setMaxHeight(dp(a,200));form.addView(preview,-1,-2);
            a.button(form,"Choose item photo (optional)",()->a.choosePhoto(this));
            a.button(form,"Remove photo",()->{image=null;preview.setImageDrawable(null);});
        }else{
            price=null;quality=null;
            Button date=a.button(form,"Select application deadline",()->{});
            date.setOnClickListener(v->{
                Calendar now=Calendar.getInstance();
                DatePickerDialog d=new DatePickerDialog(a,(picker,y,m,day)->{
                    deadline=String.format(Locale.US,"%04d-%02d-%02d",y,m+1,day);date.setText("Apply by "+deadline);
                },now.get(Calendar.YEAR),now.get(Calendar.MONTH),now.get(Calendar.DAY_OF_MONTH));
                d.getDatePicker().setMinDate(now.getTimeInMillis());d.show();
            });
        }
        EditText details=a.input(form,market?"Describe the item and any defects":"Qualifications and application process",1000);details.setMinLines(3);
        a.text(form,"Members can respond privately. Leave out links, phone numbers, patient information and private documents.");
        CheckBox check=new CheckBox(a);check.setTextColor(INK);check.setSaveEnabled(false);
        check.setText(market?"I own the lawful item and photo. No medicines, regulated goods, counterfeits or copied books.":"I am authorised to post this vacancy. No application fees.");
        form.addView(check);
        OwnerUi.button(form,"Submit for review",true,()->{
            if(!check.isChecked()||category.getSelectedItemPosition()==0||value(title).length()<4||value(place).length()<2||value(details).length()<10){
                a.toast("Enter all details and confirm the posting rules.");return;}
            JSONObject data=a.obj("section",section,"title",value(title),"city",value(place),"category",category.getSelectedItem().toString(),"consent",true,"details",value(details));
            try{
                if(market){
                    if(quality.getSelectedItemPosition()==0||value(price).isEmpty()){a.toast("Choose the condition and enter the price.");return;}
                    data.put("quality",quality.getSelectedItem().toString()).put("price",Integer.parseInt(value(price))).put("photo",image);
                }else{
                    if(deadline==null){a.toast("Select the application deadline.");return;}
                    data.put("deadline",deadline);
                }
            }catch(Exception e){a.toast("Check the posting details.");return;}
            a.call("post.add",data,r->{image=null;mine=true;a.toast("Submitted for owner approval.");reset();});
        });
    }
    static String photo(Context c,Uri uri)throws IOException {
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        try(InputStream in=c.getContentResolver().openInputStream(uri)){
            if(in==null)return null;
            byte[] buf=new byte[8192];int n;
            while((n=in.read(buf))!=-1){if(raw.size()+n>10000000)return null;raw.write(buf,0,n);}
        }
        Bitmap img=bounded(raw.toByteArray());
        if(img==null)return null;
        try{
            for(int q:new int[]{84,65,46,30}){
                raw.reset();
                if(img.compress(Bitmap.CompressFormat.JPEG,q,raw)&&raw.size()<89000)
                    return "data:image/jpeg;base64,"+Base64.encodeToString(raw.toByteArray(),Base64.NO_WRAP);
            }
        }finally{img.recycle();}
        return null;
    }
    private static Bitmap bounded(byte[] bytes){
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
        int max=Math.max(o.outWidth,o.outHeight);
        if(max<1||max>16384)return null;
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(max/o.inSampleSize>900)o.inSampleSize*=2;
        return BitmapFactory.decodeByteArray(bytes,0,bytes.length,o);
    }
    private static boolean display(ImageView view,String data){
        if(!data.startsWith("data:image/jpeg;base64,")||data.length()>120000)return false;
        try{Bitmap b=bounded(Base64.decode(data.substring(23),Base64.DEFAULT));if(b==null)return false;view.setImageBitmap(b);return true;}
        catch(IllegalArgumentException e){return false;}
    }
    void attach(String data){if(display(preview,data))image=data;else a.toast("Select a valid photo.");}
}
