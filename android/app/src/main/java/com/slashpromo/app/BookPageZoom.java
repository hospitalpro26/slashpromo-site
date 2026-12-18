package com.slashpromo.app;

import android.app.Dialog;
import android.graphics.*;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;

/** Full-window reader for protected original pages and Oxford study images. */
final class BookPageZoom extends View {
    private final ShortCaseScreen host;
    private final Dialog window;
    private final File pdf;
    private final int first, last, initial;
    private final IntUnaryOperator index;
    private final IntFunction<String> label;
    private final IntConsumer returnTo;
    private final ThreadPoolExecutor renderer = new ThreadPoolExecutor(1,1,0L,TimeUnit.SECONDS,new LinkedBlockingQueue<>());
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector pinch;
    private final GestureDetector gestures;
    private final Runnable renderDetail = this::queueDetail;
    private final TextView caption;
    private final Button previous, next;
    private Bitmap overview, detail;
    private int page, pageWidth, pageHeight;
    private int revision, position, shownPercent=-1;
    private String pageName;
    private boolean closed;
    private float zoom = 1.8f, left, top;
    private float detailLeft, detailTop, detailScale;
    private float lastFocusX, lastFocusY;

    private static boolean pageAllowed(ShortCaseScreen host) {
        return !(host instanceof CmdtActivity) || ((CmdtActivity)host).originalAllowed();
    }
    static void showPdf(ShortCaseScreen host, File pdf, int page, int first, int last,
                        IntUnaryOperator index, IntFunction<String> label, IntConsumer onClose) {
        if (!host.foreground || !host.requireExamAccess() || !pageAllowed(host)) return;
        new BookPageZoom(host,pdf,null,page,first,last,index,label,onClose);
    }
    static void showImage(ShortCaseScreen host, Bitmap image, String label) {
        if (!host.foreground || !host.requireExamAccess()) return;
        new BookPageZoom(host,null,image,0,0,0,i->0,i->label,i->{});
    }
    static void immersive(Window window) {
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private BookPageZoom(ShortCaseScreen host, File pdf, Bitmap excerpt, int initial, int first, int last,
                         IntUnaryOperator index, IntFunction<String> label, IntConsumer returnTo) {
        super(host);
        this.host=host;this.pdf=pdf;this.first=first;this.last=last;this.initial=initial;
        this.index=index;this.label=label;this.returnTo=returnTo;page=initial;pageName=label.apply(initial);
        setBackgroundColor(0xffe9ecec);
        setContentDescription("Book page. Pinch to zoom, drag to move, or double-tap to fit.");
        window=new Dialog(host,android.R.style.Theme_Material_Light_NoActionBar_Fullscreen);
        LinearLayout layout=OwnerUi.column(host);
        layout.setBackgroundColor(OwnerUi.WHITE);
        layout.addView(this,new LinearLayout.LayoutParams(-1,0,1));
        caption=OwnerUi.text(layout,"",13,OwnerUi.INK,true);
        caption.setGravity(Gravity.CENTER);caption.setSingleLine(true);
        LinearLayout controls=OwnerUi.row(host);layout.addView(controls,-1,-2);
        previous=control(controls,"‹","Previous page",()->load(page-1));
        control(controls,"−","Zoom out",()->scaleAt(zoom/1.4f,getWidth()/2f,getHeight()/2f));
        control(controls,"Fit","Fit whole page",()->scaleAt(fitZoom(),getWidth()/2f,getHeight()/2f));
        control(controls,"+","Zoom in",()->scaleAt(zoom*1.4f,getWidth()/2f,getHeight()/2f));
        next=control(controls,"›","Next page",()->load(page+1));
        control(controls,"×","Close full screen",this::closeToPage);
        if(first==last){previous.setVisibility(GONE);next.setVisibility(GONE);}
        pinch=new ScaleGestureDetector(host,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
            @Override public boolean onScaleBegin(ScaleGestureDetector d){
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();return true;
            }
            @Override public boolean onScale(ScaleGestureDetector d){
                left+=d.getFocusX()-lastFocusX;top+=d.getFocusY()-lastFocusY;
                lastFocusX=d.getFocusX();lastFocusY=d.getFocusY();
                scaleAt(zoom*d.getScaleFactor(),lastFocusX,lastFocusY);return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        gestures=new GestureDetector(host,new GestureDetector.SimpleOnGestureListener(){
            @Override public boolean onDown(MotionEvent e){return true;}
            @Override public boolean onSingleTapConfirmed(MotionEvent e){return performClick();}
            @Override public boolean onDoubleTap(MotionEvent e){
                scaleAt(zoom>fitZoom()+0.15f?fitZoom():2.2f,e.getX(),e.getY());return true;
            }
            @Override public boolean onScroll(MotionEvent a,MotionEvent b,float dx,float dy){
                if(b.getPointerCount()==1&&!pinch.isInProgress()){left-=dx;top-=dy;changed();}
                return true;
            }
        });
        window.setContentView(layout);
        // Apply the book screen's screenshot preference before showing its first frame.
        if(pdf==null)ScreenshotPolicy.protectPrivateWindow(host,window.getWindow());
        else ScreenshotPolicy.apply(host,window.getWindow());
        window.setOnCancelListener(d->returnAfterClose());
        window.setOnDismissListener(d->{
            closed=true;removeCallbacks(renderDetail);renderer.shutdownNow();
            overview=null;detail=null;
            if(host.bookZoomWindow==window)host.bookZoomWindow=null;
        });
        if(host.bookZoomWindow!=null)host.bookZoomWindow.dismiss();
        host.bookZoomWindow=window;
        immersive(window.getWindow());window.show();
        window.getWindow().setLayout(-1,-1);
        if(excerpt==null)load(page);
        else setOverview(excerpt,excerpt.getWidth(),excerpt.getHeight());
    }
    private Button control(LinearLayout bar,String text,String description,Runnable action){
        Button button=OwnerUi.button(bar,text,false,()->{if(host.requireExamAccess()&&pageAllowed(host))action.run();});
        button.setTextSize(17);button.setPadding(0,0,0,0);button.setMinWidth(0);button.setMinimumWidth(0);
        button.setContentDescription(description);
        button.setLayoutParams(new LinearLayout.LayoutParams(0,host.dp(48),1));return button;
    }
    private void returnAfterClose(){
        if(page!=initial && host.current(host.generation) && host.bookZoomWindow==window) returnTo.accept(page);
    }
    private void closeToPage(){returnAfterClose();window.dismiss();}
    private boolean live(int ticket){return !closed&&revision==ticket&&host.current(host.generation)&&host.bookZoomWindow==window&&window.isShowing()&&pageAllowed(host);}
    private void load(int number){
        if(!host.requireExamAccess()||!pageAllowed(host)||closed||number<first||number>last)return;
        page=number;int ticket=++revision,physical=index.applyAsInt(page);
        removeCallbacks(renderDetail);renderer.getQueue().clear();
        overview=null;detail=null;pageWidth=pageHeight=0;
        previous.setEnabled(page>first);next.setEnabled(page<last);
        pageName=label.apply(page);shownPercent=-1;caption.setText(pageName);invalidate();
        renderer.execute(()->{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer doc=new PdfRenderer(fd);PdfRenderer.Page sheet=doc.openPage(physical)){
                int w=sheet.getWidth(),h=sheet.getHeight();
                float ratio=Math.min(1200f/w,1600f/h);
                Bitmap bmp=Bitmap.createBitmap(Math.max(1,Math.round(w*ratio)),Math.max(1,Math.round(h*ratio)),Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);sheet.render(bmp,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                host.runOnUiThread(()->{if(live(ticket))setOverview(bmp,w,h);else bmp.recycle();});
            }catch(Exception error){host.runOnUiThread(()->{if(live(ticket))caption.setText("Could not open this page");});}
        });
    }
    private void setOverview(Bitmap bmp,int w,int h){
        overview=bmp;pageWidth=w;pageHeight=h;left=top=0;changed();
    }
    private float fitZoom(){
        if(pageWidth==0||getWidth()==0||getHeight()==0)return 1;
        return Math.min(1f,(float)getHeight()*pageWidth/(getWidth()*(float)pageHeight));
    }
    private float scale(){return pageWidth==0?1:zoom*getWidth()/pageWidth;}
    private void scaleAt(float requested,float x,float y){
        if(overview==null)return;
        float target=Math.max(fitZoom(),Math.min(6f,requested)),factor=target/zoom;
        left=x-(x-left)*factor;top=y-(y-top)*factor;zoom=target;changed();
    }
    private static float bound(float offset,float length,float viewport){
        return length<=viewport?(viewport-length)/2f:Math.max(viewport-length,Math.min(0,offset));
    }
    private void changed(){
        if(overview==null||getWidth()==0||getHeight()==0)return;
        zoom=Math.max(zoom,fitZoom());
        left=bound(left,pageWidth*scale(),getWidth());top=bound(top,pageHeight*scale(),getHeight());
        int percent=Math.round(zoom*100);
        if(shownPercent!=percent){caption.setText(pageName+"  ·  "+percent+"%");shownPercent=percent;}
        position++;removeCallbacks(renderDetail);
        if(pdf!=null)postDelayed(renderDetail,110);
        invalidate();
    }
    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){super.onSizeChanged(w,h,oldW,oldH);changed();}
    @Override public boolean onTouchEvent(MotionEvent e){
        if(!host.requireExamAccess()||!pageAllowed(host))return true;
        pinch.onTouchEvent(e);gestures.onTouchEvent(e);return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);if(overview==null)return;
        float current=scale();
        c.drawBitmap(overview,null,new RectF(left,top,left+pageWidth*current,top+pageHeight*current),paint);
        if(detail!=null){
            float ratio=current/detailScale;
            float x=left-detailLeft*ratio,y=top-detailTop*ratio;
            c.drawBitmap(detail,null,new RectF(x,y,x+detail.getWidth()*ratio,y+detail.getHeight()*ratio),paint);
        }
    }
    // Rasterize only the visible rectangle from the PDF at the current screen resolution.
    private void queueDetail(){
        if(closed||overview==null||!host.requireExamAccess()||!pageAllowed(host))return;
        int ticket=revision,frame=position,physical=index.applyAsInt(page);
        float factor=Math.min(1f,Math.min(2160f/Math.max(getWidth(),getHeight()),
                (float)Math.sqrt(2500000d/((double)getWidth()*getHeight()))));
        int w=Math.max(1,Math.round(getWidth()*factor)),h=Math.max(1,Math.round(getHeight()*factor));
        float s=scale()*factor,x=left*factor,y=top*factor;
        renderer.getQueue().clear();
        renderer.execute(()->{
            try(ParcelFileDescriptor fd=ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY);
                PdfRenderer doc=new PdfRenderer(fd);PdfRenderer.Page sheet=doc.openPage(physical)){
                Bitmap bmp=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.TRANSPARENT);
                Matrix transform=new Matrix();transform.setScale(s,s);transform.postTranslate(x,y);
                sheet.render(bmp,null,transform,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                host.runOnUiThread(()->{
                    if(!live(ticket)||frame!=position){bmp.recycle();return;}
                    detail=bmp;detailScale=s;detailLeft=x;detailTop=y;invalidate();
                });
            }catch(Exception ignored){/* The whole-page preview remains available. */}
        });
    }
}
