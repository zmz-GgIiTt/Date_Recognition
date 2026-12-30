package cn.datecheck.app;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.media.ExifInterface;
import android.widget.Toast;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.JSONObject;

public final class MainActivity extends Activity {
    static final int CAMERA=11, ALBUM=12, EXPORT=13, IMPORT=14, QUICK=15, LIVE=16, MANUAL=17;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private DateOcr ocr;
    private Screen screen;
    private Products products;

    static byte[] bytes(InputStream input,int max)throws IOException{
        try(InputStream in=input; ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)throw new IOException("无法打开文件");
            byte[] buf=new byte[16384];int n;
            while((n=in.read(buf))!=-1){
                if(out.size()+n>max)throw new IOException("文件过大");
                out.write(buf,0,n);
            }
            return out.toByteArray();
        }
    }
    private byte[] asset(String name)throws IOException{return bytes(getAssets().open(name),16000000);}
    public void onCreate(Bundle b){
        super.onCreate(b);
        try{products=new Products(getFilesDir().toPath(),asset("catalog.json"));}
        catch(IOException e){throw new IllegalStateException(e);}
        screen=new Screen(this,products,()->pick(CAMERA),()->pick(ALBUM));
        screen.restoreState(b);
        if(b!=null && b.getBoolean("retry"))screen.reset("上次识别已中断，请重新选图");
    }
    protected void onSaveInstanceState(Bundle out){screen.saveState(out);super.onSaveInstanceState(out);}
    private File local(){return new File(getCacheDir(),"reading.img");}
    public void onBackPressed(){if(!screen.back())super.onBackPressed();}
    public void onRequestPermissionsResult(int request,String[] names,int[] grants){
        super.onRequestPermissionsResult(request,names,grants);
        if(request!=CAMERA&&request!=LIVE)return;
        if(grants.length>0 && grants[0]==android.content.pm.PackageManager.PERMISSION_GRANTED){
            pick(request);return;
        }
        new AlertDialog.Builder(this).setTitle("未开启相机权限")
            .setMessage("拍照需要相机权限。可以从相册选择照片，或到系统设置中授权。")
            .setNegativeButton("取消",null).setPositiveButton("从相册选择",(d,w)->pick(ALBUM))
            .setNeutralButton("去设置",(d,w)->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:"+getPackageName())));}
                catch(ActivityNotFoundException e){notice("请在系统设置中打开相机权限");}
            }).show();
    }
    void openManual(){
        startActivityForResult(new Intent(this,ManualActivity.class),MANUAL);
    }
    void pick(int type){
        if(type==CAMERA||type==ALBUM){
            // Load while the operator is framing the shot or picking a photo.
            worker.execute(()->{
                try{prepareOcr();}catch(Exception|LinkageError|OutOfMemoryError ignored){
                    // Retry on the same worker when an image is actually available.
                }
            });
        }
        if(type==CAMERA||type==LIVE){
            if(checkSelfPermission(android.Manifest.permission.CAMERA)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{android.Manifest.permission.CAMERA},type);
                return;
            }
            if(type==LIVE){
                if(products.current()==null){notice("请先选择产品、保质期或分组");return;}
                startActivityForResult(new Intent(this,QuickCameraActivity.class)
                    .putExtra("live",true).putExtra("order",screen.order()),LIVE);
                return;
            }
            if(products.option("quickCapture")){
                startActivityForResult(new Intent(this,QuickCameraActivity.class),QUICK);
                return;
            }
        }
        launchPicker(type);
    }
    private void launchPicker(int type){
        Intent i;
        try{
            if(type==CAMERA){
                File f=PhotoProvider.file(this);
                try(FileOutputStream clean=new FileOutputStream(f)){clean.getFD().sync();}
                i=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,PhotoProvider.URI);
                i.setClipData(ClipData.newRawUri("photo",PhotoProvider.URI));
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            }else{
                i=new Intent(type==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE).setType(type==ALBUM?"image/*":type==IMPORT?"*/*":"application/json");
                if(type==EXPORT)i.putExtra(Intent.EXTRA_TITLE,"DateCheck-settings.json");
            }
            startActivityForResult(i,type);
        }catch(Exception e){notice(type==CAMERA?"相机不可用，请从相册选取照片":"无法打开系统文件选择器");}
    }
    void notice(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    protected void onActivityResult(int request,int code,Intent result){
        super.onActivityResult(request,code,result);
        if(request==CAMERA)revokeUriPermission(PhotoProvider.URI,3);
        if(request==MANUAL){
            if(code==RESULT_OK)screen.openCheck();
            return;
        }
        if(request==LIVE){
            if(code==RESULT_FIRST_USER)notice("无法启动连续识别，请使用单拍或相册");
            return;
        }
        if(request==QUICK && code==RESULT_FIRST_USER){
            new AlertDialog.Builder(this).setTitle("无法使用快捷拍照")
                .setMessage("可以改用系统相机拍摄，或从相册选择照片。本次选择不会修改拍照设置。")
                .setNegativeButton("取消",null).setNeutralButton("相册",(d,w)->pick(ALBUM))
                .setPositiveButton("系统相机",(d,w)->launchPicker(CAMERA)).show();
            return;
        }
        if(request==QUICK)request=CAMERA;
        if(code!=RESULT_OK){
            if(request==CAMERA)PhotoProvider.file(this).delete();
            return;
        }
        Uri uri=request==CAMERA?Uri.fromFile(PhotoProvider.file(this)):result==null?null:result.getData();
        if(uri==null){notice("未收到文件");return;}
        if(request==CAMERA||request==ALBUM){process(uri);return;}
        try{
            if(request==EXPORT){
                byte[] buf=products.exportData();
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){out.write(buf);}
                notice("产品、分组及设置已备份");
            }else if(request==IMPORT){
                JSONObject obj=Products.upgrade(new JSONObject(new String(bytes(getContentResolver().openInputStream(uri),4000000),StandardCharsets.UTF_8)));
                Products.validate(obj);
                new AlertDialog.Builder(this).setTitle("恢复设置？").setMessage("用备份中的 "+obj.getJSONArray("products").length()+" 项产品、分组与偏好替换当前设置。历史记录不变。")
                    .setNegativeButton("取消",null).setPositiveButton("恢复",(d,w)->{
                        try{products.restore(obj);screen.restored();notice("已恢复");}
                        catch(Exception e){notice("恢复失败，原数据已保留");}
                    }).show();
            }
        }catch(Exception ex){notice("操作失败，请检查备份文件和存储权限");}
    }
    static Bitmap decode(File file)throws IOException{
        BitmapFactory.Options o=new BitmapFactory.Options();
        o.inJustDecodeBounds=true;BitmapFactory.decodeFile(file.getPath(),o);
        if(o.outWidth<=0||o.outHeight<=0)throw new IOException();
        o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>2100)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(file.getPath(),o);
        if(b==null)throw new IOException();
        Matrix m=new Matrix();
        try{
            int a=new ExifInterface(file.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION,1);
            if(a==3||a==4)m.setRotate(180);
            if(a==5||a==6)m.setRotate(90);
            if(a==7||a==8)m.setRotate(270);
            if(a==2||a==4||a==5||a==7)m.postScale(-1,1);
        }catch(IOException ignored){}
        if(!m.isIdentity())b=Bitmap.createBitmap(b,0,0,b.getWidth(),b.getHeight(),m,true);
        return b;
    }
    private void prepareOcr()throws Exception{
        if(ocr==null)ocr=new DateOcr(asset("det.onnx"),asset("rec.onnx"),getAssets().open("chars.txt"));
    }
    private void process(Uri uri){
        PrintFormat format=products.current()==null?PrintFormat.AUTO:products.current().format();
        screen.busy();
        worker.execute(()->{
            boolean camera=uri.equals(Uri.fromFile(PhotoProvider.file(this)));
            File source=camera?PhotoProvider.file(this):local();
            try{
                if(!camera){
                    try(InputStream in=getContentResolver().openInputStream(uri);OutputStream out=new FileOutputStream(source)){
                        byte[] buf=new byte[32768];int n,total=0;
                        while((n=in.read(buf))!=-1){
                            if((total+=n)>50000000)throw new IOException();
                            out.write(buf,0,n);
                        }
                    }
                }
                Bitmap b=decode(source);
                int w=b.getWidth(),h=b.getHeight();
                int[] px=new int[w*h];b.getPixels(px,0,w,0,0,w,h);
                prepareOcr();
                DateOcr.Reading r=ocr.recognize(px,w,h,format);
                runOnUiThread(()->{if(!isDestroyed())screen.show(b,r);});
            }catch(Exception|LinkageError|OutOfMemoryError e){
                android.util.Log.e("DateCheck","Processing failed",e);
                runOnUiThread(()->{if(!isDestroyed())screen.reset(e instanceof IOException?"照片无法读取，请重新选择":"本机识别失败，请重试或选择小图");});
            }finally{
                source.delete();
            }
        });
    }
    protected void onDestroy(){
        worker.execute(()->{try{if(ocr!=null)ocr.close();}catch(Exception ignored){}});
        worker.shutdown();screen.close();super.onDestroy();
    }
}
