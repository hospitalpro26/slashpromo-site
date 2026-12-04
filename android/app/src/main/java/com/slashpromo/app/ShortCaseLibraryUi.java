package com.slashpromo.app;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/** The book's navigation and reading controls share the typography and colors of its printed index. */
final class ShortCaseLibraryUi {
    static final int PAPER = 0xfffaf8f5, INK = 0xff15202d, MUTED = 0xff596065, RULE = 0xffdedbd6;
    private static final int TEAL = 0xff065c52;
    static int d(Context c, int n) { return OwnerUi.dp(c,n); }

    static boolean compact(Context context) {
        Configuration size = context.getResources().getConfiguration();
        return (size.screenWidthDp > 0 && size.screenWidthDp <= 360)
                || (size.screenHeightDp > 0 && size.screenHeightDp < 700);
    }

    static String group(ShortCaseChapter.Section section) {
        switch (section) {
            case SHORT_CASES: return "Clinical chapters";
            case INTERPRETATIONS: return "Interpretations";
            default: return "System collections";
        }
    }

    static ImageView icon(Context c, int image, int side) {
        ImageView v = new ImageView(c);
        v.setImageResource(image);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(d(c,side),d(c,side)));
        return v;
    }

    static void toolbar(ShortCaseScreen host, String back, String action, int image, Runnable act) {
        LinearLayout bar = (LinearLayout) host.root.getChildAt(0);
        bar.removeAllViews();
        bar.setBackgroundColor(PAPER);
        LinearLayout left=OwnerUi.row(host);
        left.setMinimumHeight(host.dp(48));
        left.addView(icon(host,R.drawable.sc_back,20));
        TextView label=OwnerUi.text(host,back,16,INK,true);
        label.setPadding(host.dp(8),0,0,0); left.addView(label);
        action(left, "Back to " + back, host::navigateUp);
        bar.addView(left);
        bar.addView(new View(host),new LinearLayout.LayoutParams(0,1,1));
        if (act != null) {
            LinearLayout right=OwnerUi.row(host);
            right.setMinimumHeight(host.dp(48));
            right.addView(icon(host,image,19));
            TextView title=OwnerUi.text(host,action,14,INK,false);
            title.setPadding(host.dp(6),0,0,0); right.addView(title);
            action(right,action,act); bar.addView(right);
        }
        bar.setPadding(host.dp(16),0,host.dp(16),0);
        host.root.setBackgroundColor(PAPER);
        boolean compact = compact(host);
        int side = host.dp(compact ? 12 : 16);
        host.body.setPadding(side,host.dp(compact ? 4 : 12),side,host.dp(compact ? 12 : 22));
        host.body.setFocusableInTouchMode(true);
    }

    static void offlineBadge(ShortCaseScreen host) {
        TextView status = OwnerUi.badge(host, "Offline", TEAL, 0xffe3f2ea);
        status.setContentDescription("Offline, showing downloaded material");
        if (host.getResources().getConfiguration().fontScale > 1.3f) {
            host.body.addView(status, -2, -2);
        } else {
            LinearLayout bar = (LinearLayout) host.root.getChildAt(0);
            LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-2, -2);
            layout.setMarginStart(host.dp(8));
            bar.addView(status, 1, layout);
        }
    }

    private static void action(View view,String label,Runnable task) {
        view.setFocusable(true); view.setClickable(true); view.setContentDescription(label);
        view.setOnClickListener(v->task.run());
    }

    static TextView title(LinearLayout parent,String text,int sp) {
        TextView v=OwnerUi.text(parent,text,sp,INK,true);
        v.setTypeface(Typeface.create("serif",Typeface.BOLD));
        if (compact(parent.getContext())) v.setLineSpacing(0, 1);
        else v.setIncludeFontPadding(true);
        if(Build.VERSION.SDK_INT>=28) v.setAccessibilityHeading(true);
        return v;
    }

    static void searchAction(LinearLayout parent,String label,Runnable open) {
        Context c=parent.getContext();
        LinearLayout row=OwnerUi.row(c);
        row.setMinimumHeight(d(c,49)); row.setPadding(d(c,14),0,d(c,10),0);
        row.addView(icon(c,R.drawable.sc_search,20));
        TextView text=OwnerUi.text(c,label,16,MUTED,false); text.setPadding(d(c,12),0,0,0);row.addView(text);
        OwnerUi.clickable(row,0xffffffff,12,RULE,open);row.setContentDescription(label);
        parent.addView(row,-1,-2);
    }

    static EditText filter(LinearLayout parent,String hint,String initial,Consumer<String> onChange) {
        Context c=parent.getContext();
        LinearLayout row=OwnerUi.row(c);row.setPadding(d(c,12),0,d(c,8),0);
        row.setBackground(OwnerUi.background(c,0xffffffff,12,RULE));row.addView(icon(c,R.drawable.sc_search,19));
        EditText input=new EditText(c);
        input.setSingleLine(true); input.setTextSize(16);input.setTextColor(INK);input.setHintTextColor(MUTED);
        input.setHint(hint); input.setContentDescription(hint);input.setSaveEnabled(false);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setBackgroundColor(0);input.setMinimumHeight(d(c,48));input.setPadding(d(c,10),0,0,0);
        input.setText(initial); input.setSelection(initial.length());row.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        parent.addView(row,-1,-2);
        input.addTextChangedListener(new TextWatcher() {
            public void afterTextChanged(Editable s){onChange.accept(s.toString());}
            public void beforeTextChanged(CharSequence s,int a,int b,int n){}
            public void onTextChanged(CharSequence s,int a,int b,int n){}
        });
        return input;
    }

    static LinearLayout rows(LinearLayout parent) {
        LinearLayout list=OwnerUi.column(parent.getContext());
        list.setBackground(OwnerUi.background(parent.getContext(),0xffffffff,13,RULE));
        list.setClipToOutline(true);parent.addView(list,-1,-2);return list;
    }

    static void row(LinearLayout list,String title,String sub,int image,int tint,String number,Runnable open) {
        Context c=list.getContext();
        if(list.getChildCount()>0){View line=new View(c);line.setBackgroundColor(RULE);list.addView(line,-1,d(c,1));}
        LinearLayout row=OwnerUi.row(c);
        boolean compact = compact(c);
        int vertical = d(c, compact ? 4 : 7);
        row.setMinimumHeight(d(c, compact ? 53 : sub.isEmpty() ? 52 : 69));
        row.setPadding(d(c,12),vertical,d(c,10),vertical);
        if(image!=0){
            ImageView tile=icon(c,image,compact ? 34 : sub.isEmpty() ? 36 : 43);
            int inset=d(c,7);tile.setPadding(inset,inset,inset,inset);
            tile.setBackground(OwnerUi.background(c,tint,9,0));row.addView(tile);
        }
        LinearLayout words=OwnerUi.column(c);words.setPadding(d(c,image==0?2:12),0,d(c,8),0);
        OwnerUi.text(words,title,compact ? 16 : 17,INK,true);
        if(!sub.isEmpty())OwnerUi.text(words,sub,compact ? 13 : 14,MUTED,false);
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(!number.isEmpty()){
            TextView n=OwnerUi.text(c,number,12,MUTED,false); n.setPadding(0,0,d(c,6),0);row.addView(n);
        }
        row.addView(icon(c,R.drawable.sc_chevron,16));
        String spoken=title+(number.isEmpty()?"":", collection "+number)+(sub.isEmpty()?"":", "+sub);
        OwnerUi.clickable(row,0xffffffff,0,0,open);row.setContentDescription(spoken);
        list.addView(row,-1,-2);
    }

    static void resume(LinearLayout parent,String name,Runnable read) {
        Context c=parent.getContext();FrameLayout card=new FrameLayout(c);
        OwnerUi.clickable(card,TEAL,15,0,read);card.setClipToOutline(true);
        card.setContentDescription("Continue reading, "+name);
        boolean compact = compact(c);
        ImageView hand=icon(c,R.drawable.sc_hand,110);
        card.addView(hand,new FrameLayout.LayoutParams(d(c,compact ? 88 : 119),d(c,compact ? 82 : 118),Gravity.RIGHT|Gravity.BOTTOM));
        LinearLayout copy=OwnerUi.column(c);copy.setPadding(d(c,compact ? 14 : 19),d(c,compact ? 8 : 17),d(c,compact ? 62 : 78),d(c,compact ? 8 : 16));
        OwnerUi.text(copy,"Continue reading",compact ? 13 : 15,0xffecfffa,true);
        TextView title=title(copy,name,compact ? 22 : 26);title.setTextColor(0xffffffff);
        card.addView(copy,new FrameLayout.LayoutParams(-1,-2,Gravity.CENTER_VERTICAL));
        TextView arrow=OwnerUi.text(c,"→",21,INK,true); arrow.setGravity(Gravity.CENTER);
        arrow.setBackground(OwnerUi.background(c,0xfffcfaf7,22,0));arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams ap=new FrameLayout.LayoutParams(d(c,compact ? 30 : 34),d(c,compact ? 30 : 34),Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        ap.rightMargin=d(c,11);card.addView(arrow,ap);
        card.setMinimumHeight(d(c,compact ? 82 : 111));parent.addView(card,-1,-2);
    }

    static int icon(ShortCaseChapter unit) {
        switch (unit) {
            case CARDIOVASCULAR: case CONGENITAL_HEART: case VALVULAR: case MYOCARDIAL_PERICARDIAL:
                return R.drawable.sc_heart;
            case ECG_FOUNDATIONS: case ECG_TRACINGS: case RHYTHM_CONDUCTION: case ECG_INTERPRETATION:
            case CSF_IMAGING: case BEDSIDE_INSTRUMENTS:
                return R.drawable.sc_interpretations;
            case ABDOMEN: case GASTROINTESTINAL: case ABDOMINAL_FINDINGS: return R.drawable.sc_gut;
            case HEPATOBILIARY: return R.drawable.sc_liver;
            case LYMPHATIC: return R.drawable.sc_lymph;
            case PERIPHERAL_VASCULAR: case AUTOIMMUNE_VASCULITIS: return R.drawable.sc_artery;
            case RESPIRATORY: case PLEURAL: case OBSTRUCTIVE_AIRWAYS: case LUNG_PARENCHYMA: case THORACIC_IMAGING:
                return R.drawable.sc_lung;
            case NEPHROLOGY: case RENAL_URINARY: return R.drawable.sc_kidney;
            case EYE: case RETINAL: case HEAD_NECK_SIGNS: return R.drawable.sc_eye;
            case ENDOCRINOLOGY: case THYROID: case PITUITARY_ADRENAL: case GENETIC_ENDOCRINE: return R.drawable.sc_thyroid;
            case HAEMATOLOGY: case ANAEMIA_MARROW: case DIABETES: case HAEMOSTASIS: return R.drawable.sc_blood;
            case RHEUMATOLOGY: case INFLAMMATORY_ARTHRITIS: case BONE_JOINT: return R.drawable.sc_joint;
            case DERMATOLOGY: case INFLAMMATORY_SKIN: case SKIN_INFECTIONS: case SKIN_HAIR: return R.drawable.sc_skin;
            case CRANIAL_NERVES: return R.drawable.sc_nerve;
            case NEUROLOGY: case NEUROMUSCULAR: case MOVEMENT_ATAXIA: case CENTRAL_NEUROLOGY: return R.drawable.sc_neuron;
            default: return unit.section == ShortCaseChapter.Section.INTERPRETATIONS
                    ? R.drawable.sc_interpretations : R.drawable.sc_clinical;
        }
    }

    static int tint(int icon) {
        if(icon==R.drawable.sc_liver||icon==R.drawable.sc_thyroid||icon==R.drawable.sc_interpretations||icon==R.drawable.sc_skin)return 0xfffbefdd;
        if(icon==R.drawable.sc_neuron||icon==R.drawable.sc_nerve||icon==R.drawable.sc_eye||icon==R.drawable.sc_collections)return 0xfff1eaf8;
        if(icon==R.drawable.sc_artery||icon==R.drawable.sc_blood||icon==R.drawable.sc_heart)return 0xfffbe9e7;
        if(icon==R.drawable.sc_lung)return 0xffe6f2fa;
        return 0xffe4f4ed;
    }

    private ShortCaseLibraryUi() {}
}
