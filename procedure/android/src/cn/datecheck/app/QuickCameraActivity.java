package cn.datecheck.app;

import android.app.Activity;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.*;
import android.util.Size;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Arrays;

import static android.view.ViewGroup.LayoutParams.*;

/** Single still capture or opt-in continuous preview. Camera lifecycle and callbacks are serialized on the UI thread. */
public final class QuickCameraActivity extends Activity implements TextureView.SurfaceTextureListener {
    private final Handler main=new Handler(Looper.getMainLooper());
    private TextureView view;
    private TextView hint,shutter;
    private boolean resumed;
    private Shot current;

    private LiveSession live;
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    TextView text(String title,int size){
        TextView t=new TextView(this);
        t.setText(title);t.setTextColor(Color.WHITE);t.setTextSize(size);t.setGravity(Gravity.CENTER);
        return t;
    }
    public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout root=new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);root.setBackgroundColor(0xff10221f);
        hint=text("正在打开相机…",16);
        hint.setPadding(dp(12),dp(16),dp(12),dp(16));
        root.addView(hint,MATCH_PARENT,WRAP_CONTENT);
        FrameLayout frame=new FrameLayout(this);
        view=new TextureView(this);
        frame.addView(view,MATCH_PARENT,MATCH_PARENT);
        view.setSurfaceTextureListener(this);
        View guide=new View(this){
            protected void onDraw(Canvas canvas){
                Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
                p.setColor(0xff8df5cf);p.setStrokeWidth(dp(3));p.setStrokeCap(Paint.Cap.ROUND);
                float r=Math.min(getWidth()*.42f,getHeight()*.75f);
                canvas.translate(getWidth()/2f,getHeight()/2f);
                for(int x:new int[]{-1,1})for(int y:new int[]{-1,1}){
                    float a=x*r,b=y*r*.42f;
                    canvas.drawLine(a,b,a-x*dp(22),b,p);
                    canvas.drawLine(a,b,a,b-y*dp(22),p);
                }
            }
        };
        frame.addView(guide,MATCH_PARENT,MATCH_PARENT);
        root.addView(frame,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        if(getIntent().getBooleanExtra("live",false)){
            try{
                live=new LiveSession(this,view,hint,root);
                setContentView(root);
            }catch(Exception e){setResult(RESULT_FIRST_USER);finish();}
            return;
        }
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER);
        bar.setPadding(0,dp(16),0,dp(16));
        TextView cancel=text("取消",16);cancel.setOnClickListener(v->finish());
        bar.addView(cancel,new LinearLayout.LayoutParams(0,dp(52),1));
        shutter=text("拍照",18);shutter.setTextColor(0xff005546);
        GradientDrawable circle=new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);circle.setColor(Color.WHITE);circle.setStroke(dp(5),0xff78d9bd);
        shutter.setBackground(circle);shutter.setContentDescription("拍照并核验");
        shutter.setOnClickListener(v->{if(current!=null)current.snap();});
        bar.addView(shutter,dp(82),dp(82));
        TextView help=text("拍后核验",14);help.setTextColor(0xffabdecf);
        bar.addView(help,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        root.addView(bar,MATCH_PARENT,WRAP_CONTENT);
        setContentView(root);
    }
    protected void onResume(){super.onResume();resumed=true;open();}
    protected void onPause(){resumed=false;release();super.onPause();}
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){open();}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){release();return true;}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){
        if(current!=null && current.preview!=null)current.transform();
    }
    public void onSurfaceTextureUpdated(SurfaceTexture t){if(live!=null)live.frame();}
    protected void onDestroy(){if(live!=null)live.close();super.onDestroy();}
    private void enable(boolean on,String message){
        if(live!=null){if(on)live.ready();else hint.setText(message);return;}
        shutter.setEnabled(on);shutter.setAlpha(on?1f:.45f);hint.setText(message);
    }
    private void release(){
        if(live!=null)live.pause();
        Shot old=current;current=null;
        if(old!=null)old.close();
    }
    private void open(){
        if(!resumed||!view.isAvailable()||current!=null||isFinishing())return;
        enable(false,"正在打开相机…");
        current=new Shot();current.start();
    }
    private static Size best(Size[] sizes,Size photo){
        // Match the still and preview aspect ratios. Keep JPEG size near the OCR input size.
        Size best=null;
        double lowest=Double.MAX_VALUE;
        for(Size s:sizes){
            int w=s.getWidth(),h=s.getHeight();
            double aspect=photo==null?4.0/3:photo.getWidth()/(double)photo.getHeight();
            double cost=Math.abs(w/(double)h-aspect)*2+Math.abs(Math.log(w/(photo==null?2048.0:1280.0)));
            if(photo!=null&&(w>1920||h>1080))cost+=10;
            if(cost<lowest){lowest=cost;best=s;}
        }
        return best;
    }

    private final class Shot extends CameraDevice.StateCallback {
        CameraDevice device;
        CameraCaptureSession session;
        Surface surface;
        ImageReader reader;
        Size preview;
        int sensor;
        boolean continuous,busy,ready;
        final Runnable timeout=this::fail;
        boolean active(){return current==this&&!isFinishing();}
        void fail(){
            if(!active())return;
            release();setResult(RESULT_FIRST_USER);finish();
        }
        void close(){
            main.removeCallbacks(timeout);
            if(session!=null)session.close();
            if(device!=null)device.close();
            if(reader!=null)reader.close();
            if(surface!=null)surface.release();
        }
        int rotation(){return 90*getWindowManager().getDefaultDisplay().getRotation();}
        void transform(){
            float w=view.getWidth(),h=view.getHeight();
            if(w<=0||h<=0)return;
            int turn=rotation();
            boolean swap=(sensor-turn)%180!=0;
            float bw=swap?preview.getHeight():preview.getWidth(),bh=swap?preview.getWidth():preview.getHeight();
            float scale=Math.max(w/bw,h/bh);
            Matrix m=new Matrix();
            m.setRotate(-turn,w/2,h/2);
            m.postScale(bw*scale/(turn%180==0?w:h),bh*scale/(turn%180==0?h:w),w/2,h/2);
            view.setTransform(m);
        }
        void start(){
            main.postDelayed(timeout,10000);
            try{
                CameraManager manager=getSystemService(CameraManager.class);
                for(String id:manager.getCameraIdList()){
                    CameraCharacteristics c=manager.getCameraCharacteristics(id);
                    if(!Integer.valueOf(CameraCharacteristics.LENS_FACING_BACK).equals(c.get(CameraCharacteristics.LENS_FACING)))continue;
                    StreamConfigurationMap map=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                    if(map==null)continue;
                    Size jpeg=best(map.getOutputSizes(ImageFormat.JPEG),null);
                    preview=best(map.getOutputSizes(SurfaceTexture.class),jpeg);
                    if(jpeg==null||preview==null)continue;
                    sensor=c.get(CameraCharacteristics.SENSOR_ORIENTATION);
                    int[] modes=c.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES);
                    if(modes!=null)for(int m:modes)if(m==CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)continuous=true;
                    transform();
                    SurfaceTexture buffer=view.getSurfaceTexture();
                    buffer.setDefaultBufferSize(preview.getWidth(),preview.getHeight());
                    surface=new Surface(buffer);
                    if(live==null){
                        reader=ImageReader.newInstance(jpeg.getWidth(),jpeg.getHeight(),ImageFormat.JPEG,2);
                        reader.setOnImageAvailableListener(this::receive,main);
                    }
                    manager.openCamera(id,this,main);
                    return;
                }
                fail();
            }catch(CameraAccessException|RuntimeException e){fail();}
        }
        public void onDisconnected(CameraDevice d){d.close();fail();}
        public void onError(CameraDevice d,int error){d.close();fail();}
        public void onOpened(CameraDevice d){
            if(!active()){d.close();return;}
            device=d;
            try{
                d.createCaptureSession(live==null?Arrays.asList(surface,reader.getSurface()):Arrays.asList(surface),new CameraCaptureSession.StateCallback(){
                    public void onConfigureFailed(CameraCaptureSession s){fail();}
                    public void onConfigured(CameraCaptureSession s){
                        if(!active()){s.close();return;}
                        session=s;
                        try{
                            CaptureRequest.Builder b=request(CameraDevice.TEMPLATE_PREVIEW,surface);
                            s.setRepeatingRequest(b.build(),new CameraCaptureSession.CaptureCallback(){
                                public void onCaptureCompleted(CameraCaptureSession session,CaptureRequest req,TotalCaptureResult result){
                                    if(!active()||ready)return;
                                    ready=true;main.removeCallbacks(timeout);
                                    enable(true,"将日期完整放入框内，避开反光");
                                }
                            },main);
                        }catch(CameraAccessException|RuntimeException e){fail();}
                    }
                },main);
            }catch(CameraAccessException|RuntimeException e){fail();}
        }
        CaptureRequest.Builder request(int type,Surface output)throws CameraAccessException{
            CaptureRequest.Builder b=device.createCaptureRequest(type);
            b.addTarget(output);
            if(continuous)b.set(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
            return b;
        }
        void snap(){
            if(!active()||!ready||busy)return;
            busy=true;enable(false,"正在拍摄…");
            main.postDelayed(timeout,9000);
            try{
                CaptureRequest.Builder shot=request(CameraDevice.TEMPLATE_STILL_CAPTURE,reader.getSurface());
                shot.set(CaptureRequest.JPEG_ORIENTATION,(sensor-rotation()+360)%360);
                shot.set(CaptureRequest.JPEG_QUALITY,(byte)95);
                session.stopRepeating();
                session.capture(shot.build(),new CameraCaptureSession.CaptureCallback(){
                    public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){fail();}
                },main);
            }catch(CameraAccessException|RuntimeException e){fail();}
        }
        void receive(ImageReader source){
            if(!active()||!busy)return;
            try(Image image=source.acquireNextImage()){
                if(image==null)return;
                ByteBuffer buffer=image.getPlanes()[0].getBuffer();
                byte[] bytes=new byte[buffer.remaining()];
                buffer.get(bytes);
                new Thread(()->write(bytes),"DateCheck-photo").start();
            }catch(RuntimeException e){fail();}
        }
        void write(byte[] bytes){
            File tmp=null;
            try{
                tmp=File.createTempFile("capture-",".jpg",getCacheDir());
                try(FileOutputStream out=new FileOutputStream(tmp)){out.write(bytes);}
                File done=tmp;
                main.post(()->{
                    if(!active()||!done.renameTo(PhotoProvider.file(QuickCameraActivity.this))){
                        done.delete();fail();return;
                    }
                    main.removeCallbacks(timeout);
                    setResult(RESULT_OK);finish();
                });
            }catch(IOException e){
                if(tmp!=null)tmp.delete();
                main.post(this::fail);
            }
        }
    }
}
