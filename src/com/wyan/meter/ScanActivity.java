package com.wyan.meter;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.util.Size;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Scans the QR sticker on a meter and returns its device number ("sn") to the caller.
 * Only the viewfinder area of each camera frame is decoded; a photo from the gallery can be used instead.
 */
public class ScanActivity extends Activity implements TextureView.SurfaceTextureListener {
    private static final int REQ_CAMERA=31,PICK=32;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private TextureView texture;
    private Finder finder;
    private TextView hint;
    private Button torchButton;
    private HandlerThread thread;
    private Handler bg;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private CaptureRequest.Builder builder;
    private ImageReader reader;
    private Size size;
    private int sensor=90;
    private float viewPerImage=1;
    private boolean torch,hasFlash,resumed,opening;
    private volatile boolean delivered;
    private int frames;
    private long hintUntil;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.BLACK);
        FrameLayout frame=new FrameLayout(this);frame.setBackgroundColor(Color.BLACK);
        texture=new TextureView(this);texture.setSurfaceTextureListener(this);frame.addView(texture,new FrameLayout.LayoutParams(-1,-1));
        finder=new Finder(this);frame.addView(finder,new FrameLayout.LayoutParams(-1,-1));

        LinearLayout overlay=Ui.column(this);
        LinearLayout top=Ui.row(this);
        TextView back=Ui.text(this,"‹ 返回",17,Color.WHITE);back.setPadding(Ui.dp(this,4),Ui.dp(this,10),Ui.dp(this,16),Ui.dp(this,10));
        back.setOnClickListener(v->finish());top.addView(back);
        TextView title=Ui.bold(this,"扫描表上的二维码",17,Color.WHITE);title.setGravity(Gravity.CENTER);
        top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        View balance=new View(this);top.addView(balance,new LinearLayout.LayoutParams(Ui.dp(this,64),1));
        overlay.addView(top);
        View fill=new View(this);overlay.addView(fill,new LinearLayout.LayoutParams(-1,0,1));
        hint=Ui.text(this,"把电表或水表上的二维码放进框内，会自动识别",14,Color.WHITE);hint.setGravity(Gravity.CENTER);
        hint.setShadowLayer(6,0,0,Color.BLACK);
        overlay.addView(hint,new LinearLayout.LayoutParams(-1,-2));Ui.space(overlay,18);
        LinearLayout buttons=Ui.row(this);
        torchButton=Ui.button(this,"打开手电筒",false,v->toggleTorch());
        Button gallery=Ui.button(this,"从相册识别",false,v->pick());
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,Ui.dp(this,50),1);lp.rightMargin=Ui.dp(this,10);
        buttons.addView(torchButton,lp);buttons.addView(gallery,new LinearLayout.LayoutParams(0,Ui.dp(this,50),1));
        overlay.addView(buttons);
        overlay.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(Ui.dp(this,16),b.top+Ui.dp(this,4),Ui.dp(this,16),b.bottom+Ui.dp(this,18));return insets;
        });
        frame.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        setContentView(frame);
    }

    @Override protected void onResume(){
        super.onResume();resumed=true;
        thread=new HandlerThread("qr");thread.start();bg=new Handler(thread.getLooper());
        if(checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.CAMERA},REQ_CAMERA);return;
        }
        if(texture.isAvailable())open();
    }
    @Override protected void onPause(){
        resumed=false;close();
        if(thread!=null){thread.quitSafely();thread=null;bg=null;}
        super.onPause();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] r){
        super.onRequestPermissionsResult(code,p,r);
        if(code!=REQ_CAMERA)return;
        if(r.length>0&&r[0]==PackageManager.PERMISSION_GRANTED){if(resumed&&texture.isAvailable())open();}
        else{
            hint.setText("没有相机权限，无法扫码。可以用「从相册识别」，或在系统设置中允许相机。");
        }
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture s,int w,int h){if(resumed)open();}
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s,int w,int h){transform();}
    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s){return true;}
    @Override public void onSurfaceTextureUpdated(SurfaceTexture s){}

    private void open(){
        if(camera!=null||opening||bg==null||checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED)return;
        CameraManager cm=getSystemService(CameraManager.class);
        try{
            String id=null;CameraCharacteristics chars=null;
            for(String c:cm.getCameraIdList()){
                CameraCharacteristics ch=cm.getCameraCharacteristics(c);
                Integer facing=ch.get(CameraCharacteristics.LENS_FACING);
                if(facing!=null&&facing==CameraCharacteristics.LENS_FACING_BACK){id=c;chars=ch;break;}
            }
            if(id==null){hint.setText("没有找到后置相机，请用「从相册识别」");return;}
            Integer o=chars.get(CameraCharacteristics.SENSOR_ORIENTATION);sensor=o==null?90:o;
            Boolean flash=chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);hasFlash=flash!=null&&flash;
            torchButton.setEnabled(hasFlash);
            StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            size=choose(map.getOutputSizes(ImageFormat.YUV_420_888),map.getOutputSizes(SurfaceTexture.class));
            transform();
            reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,2);
            reader.setOnImageAvailableListener(this::onFrame,bg);
            opening=true;
            cm.openCamera(id,new CameraDevice.StateCallback(){
                @Override public void onOpened(CameraDevice d){opening=false;camera=d;startSession();}
                @Override public void onDisconnected(CameraDevice d){opening=false;d.close();if(camera==d)camera=null;}
                @Override public void onError(CameraDevice d,int error){
                    opening=false;d.close();if(camera==d)camera=null;
                    ui.post(()->hint.setText("相机打开失败（"+error+"），可以用「从相册识别」"));
                }
            },bg);
        }catch(CameraAccessException|SecurityException|IllegalArgumentException e){
            opening=false;Log.w("Meter","camera",e);hint.setText("无法打开相机，可以用「从相册识别」");
        }
    }
    /** Largest stream up to 1080p that both the preview and the analysis output support. */
    private static Size choose(Size[] yuv,Size[] preview){
        Size best=null;
        for(Size s:yuv){
            long area=(long)s.getWidth()*s.getHeight();
            if(area>1920L*1080||Math.min(s.getWidth(),s.getHeight())<480)continue;
            if(!Arrays.asList(preview).contains(s))continue;
            if(best==null||area>(long)best.getWidth()*best.getHeight())best=s;
        }
        return best!=null?best:yuv[0];
    }
    private void startSession(){
        try{
            SurfaceTexture st=texture.getSurfaceTexture();
            if(st==null||camera==null)return;
            st.setDefaultBufferSize(size.getWidth(),size.getHeight());
            Surface preview=new Surface(st);
            builder=camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            builder.addTarget(preview);builder.addTarget(reader.getSurface());
            builder.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            builder.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);
            camera.createCaptureSession(Arrays.asList(preview,reader.getSurface()),new CameraCaptureSession.StateCallback(){
                @Override public void onConfigured(CameraCaptureSession s){session=s;repeat();}
                @Override public void onConfigureFailed(CameraCaptureSession s){ui.post(()->hint.setText("相机预览启动失败，可以用「从相册识别」"));}
            },bg);
        }catch(CameraAccessException|IllegalStateException e){Log.w("Meter","session",e);}
    }
    private void repeat(){
        if(session==null||builder==null)return;
        try{
            builder.set(CaptureRequest.FLASH_MODE,torch?CaptureRequest.FLASH_MODE_TORCH:CaptureRequest.FLASH_MODE_OFF);
            session.setRepeatingRequest(builder.build(),null,bg);
        }catch(CameraAccessException|IllegalStateException e){Log.w("Meter","repeat",e);}
    }
    private void toggleTorch(){
        if(!hasFlash)return;
        torch=!torch;torchButton.setText(torch?"关闭手电筒":"打开手电筒");
        if(bg!=null)bg.post(this::repeat);
    }
    private void close(){
        try{if(session!=null)session.close();}catch(RuntimeException ignored){}
        session=null;
        if(camera!=null)camera.close();camera=null;
        if(reader!=null)reader.close();reader=null;
        opening=false;
    }

    /** Centre-crop the preview (no stretching) and remember how many view pixels one image pixel covers. */
    private void transform(){
        int vw=texture.getWidth(),vh=texture.getHeight();
        if(vw==0||vh==0||size==null)return;
        boolean swap=sensor==90||sensor==270;
        float bw=swap?size.getHeight():size.getWidth(),bh=swap?size.getWidth():size.getHeight();
        float viewRatio=(float)vw/vh,bufRatio=bw/bh;
        Matrix m=new Matrix();
        if(viewRatio>bufRatio){m.setScale(1f,viewRatio/bufRatio,vw/2f,vh/2f);viewPerImage=vw/bw;}
        else{m.setScale(bufRatio/viewRatio,1f,vw/2f,vh/2f);viewPerImage=vh/bh;}
        texture.setTransform(m);
    }

    private void onFrame(ImageReader r){
        Image img;
        try{img=r.acquireLatestImage();}catch(IllegalStateException e){return;}
        if(img==null)return;
        byte[] crop;int side;
        try{
            if(delivered)return;
            frames++;
            int w=img.getWidth(),h=img.getHeight();
            // Mostly the viewfinder (with a margin); every third frame the full centre square.
            float fside=finder.side()/viewPerImage*1.2f;
            side=frames%3==0?Math.min(w,h):(int)Math.min(Math.min(w,h),fside);
            side=Math.max(120,side)&~1;
            int x0=(w-side)/2,y0=(h-side)/2;
            Image.Plane p=img.getPlanes()[0];
            ByteBuffer buf=p.getBuffer();int rs=p.getRowStride(),ps=p.getPixelStride();
            crop=new byte[side*side];
            if(ps==1){
                for(int j=0;j<side;j++){buf.position((y0+j)*rs+x0);buf.get(crop,j*side,side);}
            }else{
                for(int j=0;j<side;j++)for(int i=0;i<side;i++)crop[j*side+i]=buf.get((y0+j)*rs+(x0+i)*ps);
            }
        }finally{img.close();}
        // Analysis runs on this background thread; frames arriving meanwhile are dropped by acquireLatestImage.
        String text=QrDecoder.decode(crop,side,side,frames%2==0);
        if(text!=null)ui.post(()->onText(text,false));
    }

    private void onText(String text,boolean fromPhoto){
        if(delivered)return;
        String sn=Protocol.snFromQr(text);
        if(sn==null){
            long now=System.currentTimeMillis();
            if(fromPhoto||now>hintUntil){
                hint.setText("识别到二维码，但不是云木电表 / 水表的码：\n"+(text.length()>60?text.substring(0,60)+"…":text));
                hintUntil=now+2500;
                ui.postDelayed(()->{if(!delivered&&System.currentTimeMillis()>=hintUntil)hint.setText("把电表或水表上的二维码放进框内，会自动识别");},2600);
            }
            return;
        }
        delivered=true;
        texture.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        setResult(RESULT_OK,new Intent().putExtra("sn",sn).putExtra("text",text));
        finish();
    }

    private void pick(){
        Intent i=Build.VERSION.SDK_INT>=33?new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
            :new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        try{startActivityForResult(i,PICK);}
        catch(RuntimeException e){Toast.makeText(this,"没有可用的相册",Toast.LENGTH_LONG).show();}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code!=PICK||result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        hint.setText("正在识别图片…");
        Context app=getApplicationContext();
        new Thread(()->{
            String text=null,error=null;
            try{text=decodePhoto(app,uri);}
            catch(Exception|OutOfMemoryError e){error=e.getClass().getSimpleName();}
            final String t=text,err=error;
            ui.post(()->{
                if(isFinishing())return;
                if(t!=null)onText(t,true);
                else hint.setText(err!=null?"图片读取失败（"+err+"）":"这张图片里没有识别到二维码。\n请换一张二维码更大、更清晰的照片，或直接对准实物扫码。");
            });
        },"qr-photo").start();
    }
    static String decodePhoto(Context c,Uri uri) throws java.io.IOException {
        Bitmap bm=ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.getContentResolver(),uri),(dec,info,src)->{
            int w=info.getSize().getWidth(),h=info.getSize().getHeight();
            double k=Math.min(1.0,2048.0/Math.max(w,h));
            if(k<1)dec.setTargetSize(Math.max(1,(int)(w*k)),Math.max(1,(int)(h*k)));
            dec.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
        int w=bm.getWidth(),h=bm.getHeight();
        int[] px=new int[w*h];bm.getPixels(px,0,w,0,0,w,h);bm.recycle();
        byte[] y=new byte[w*h];
        for(int i=0;i<px.length;i++){int p=px[i];y[i]=(byte)((((p>>16)&255)*299+((p>>8)&255)*587+(p&255)*114)/1000);}
        return QrDecoder.decodeImage(y,w,h);
    }

    /** Dimmed surround, corner marks and a sweeping line over the centred square the frames are cropped to. */
    static final class Finder extends View {
        private final Paint dim=new Paint(),corner=new Paint(Paint.ANTI_ALIAS_FLAG),sweep=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long start=System.currentTimeMillis();
        Finder(Context c){
            super(c);
            dim.setColor(0x8C000000);
            corner.setColor(Color.WHITE);corner.setStyle(Paint.Style.STROKE);corner.setStrokeWidth(Ui.dp(c,4));corner.setStrokeCap(Paint.Cap.ROUND);
            sweep.setColor(0xCC8FD19E);sweep.setStrokeWidth(Ui.dp(c,2));
        }
        float side(){return Math.min(getWidth(),getHeight())*0.68f;}
        @Override protected void onDraw(Canvas c){
            float s=side(),l=(getWidth()-s)/2,t=(getHeight()-s)/2,r=l+s,b=t+s;
            c.drawRect(0,0,getWidth(),t,dim);c.drawRect(0,b,getWidth(),getHeight(),dim);
            c.drawRect(0,t,l,b,dim);c.drawRect(r,t,getWidth(),b,dim);
            float k=Ui.dp(getContext(),26);
            c.drawLine(l,t,l+k,t,corner);c.drawLine(l,t,l,t+k,corner);
            c.drawLine(r,t,r-k,t,corner);c.drawLine(r,t,r,t+k,corner);
            c.drawLine(l,b,l+k,b,corner);c.drawLine(l,b,l,b-k,corner);
            c.drawLine(r,b,r-k,b,corner);c.drawLine(r,b,r,b-k,corner);
            float phase=((System.currentTimeMillis()-start)%2200)/2200f;
            float y=t+s*(0.08f+0.84f*phase);
            c.drawLine(l+Ui.dp(getContext(),14),y,r-Ui.dp(getContext(),14),y,sweep);
            postInvalidateOnAnimation();
        }
    }
}
