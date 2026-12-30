package cn.datecheck.app;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

/** Fixed-position preview mode. No queued photos, and no changes to the home page rule. */
final class LiveSession {
    private final QuickCameraActivity activity;
    private final TextureView camera;
    private final TextView hint,product,result,control;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Products products;
    private Products.Entry item;
    private String order;
    private final History history;
    private final LiveGate gate=new LiveGate();
    private final int[] sample=new int[48*20];
    private Bitmap tiny,previewBuffer;
    private boolean busy,ready,closed;
    private int total,failed,reviews;
    private long last;
    private DateOcr ocr;
    private int lastTicket=-1,preferred;

    LiveSession(QuickCameraActivity a,TextureView camera,TextView hint,LinearLayout root)throws Exception{
        activity=a;this.camera=camera;this.hint=hint;
        products=new Products(a.getFilesDir().toPath(),asset("catalog.json"));
        item=products.current();
        if(item==null)throw new IllegalStateException("No active rule");
        order=a.getIntent().getStringExtra("order");
        history=new History(a);
        product=a.text("",15);
        product.setLines(2);product.setEllipsize(android.text.TextUtils.TruncateAt.END);
        product.setTextColor(0xffa2eacc);
        product.setPadding(16,12,16,0);
        product.setOnClickListener(v->choose());
        root.addView(product,0,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        result=a.text("",15);
        result.setLines(4);result.setEllipsize(android.text.TextUtils.TruncateAt.END);
        result.setPadding(12,16,12,16);
        result.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(result,MATCH_PARENT,WRAP_CONTENT);
        LinearLayout bar=new LinearLayout(a);
        TextView exit=a.text("结束",16);
        exit.setOnClickListener(v->a.finish());
        control=a.text("空框启动",16);
        control.setBackgroundColor(0xff9cede0);control.setTextColor(0xff103f37);
        control.setOnClickListener(v->toggle());
        TextView select=a.text("切换产品",16);
        select.setOnClickListener(v->choose());
        for(TextView b:new TextView[]{exit,control,select})bar.addView(b,new LinearLayout.LayoutParams(0,a.dp(56),1));
        root.addView(bar,MATCH_PARENT,WRAP_CONTENT);
        showRule();
        status();
        worker.execute(()->{
            try{prepareOcr();}catch(Exception|LinkageError|OutOfMemoryError ignored){
                // The first real frame retries initialization and reports failures.
            }
        });
    }
    private byte[] asset(String name)throws Exception{
        return MainActivity.bytes(activity.getAssets().open(name),16000000);
    }
    private void showRule(){
        product.setText(item.name+"\n"+item.rule()+(order==null?"":"  ·  工单 "+order));
        result.setBackgroundColor(0xff193731);
        result.setText("连续识别 · 试用\n固定手机，使用与瓶盖颜色不同的纯色背景");
    }
    private void choose(){
        if(closed)return;
        gate.pause();status();
        ArrayList<Products.Entry> available=new ArrayList<>();
        ArrayList<String> names=new ArrayList<>();
        for(int i:ProductOrder.sorted(products)){
            Products.Entry row=products.at(i);
            if(row.row.optBoolean("disabled"))continue;
            available.add(row);
            names.add(row.name+"\n"+row.rule());
        }
        new AlertDialog.Builder(activity).setTitle("仅切换本次连续识别的产品")
            .setItems(names.toArray(new String[0]),(d,i)->{
                item=available.get(i);order=null;
                gate.changeProduct();showRule();
                result.setText("已切换产品，已清空工单\n请移出上一瓶后再继续");
                status();
            }).setNegativeButton("取消",null).show();
    }
    private void toggle(){
        if(!ready||closed)return;
        if(gate.phase==LiveGate.Phase.SETUP){
            if(!sample())return;
            gate.calibrate(sample);
            result.setText("共 0 件   ·   日期横放在框内，保持清晰");
        }else if(gate.phase==LiveGate.Phase.PAUSED)gate.resume();
        else gate.pause();
        status();
    }
    private void status(){
        String prompt,action;
        switch(gate.phase){
            case SETUP: prompt="移开瓶子，保持空框，再点下方启动";action="空框启动";break;
            case PAUSED: prompt="已暂停 · 保持手机位置不变";action="继续";break;
            case LOCKED: prompt="移开瓶子，留空 1 秒";action="暂停";break;
            case READING: prompt=gate.extended(SystemClock.elapsedRealtime())?"正在复核浅色字迹，请保持不动":"正在识别，请保持不动";action="暂停";break;
            default: prompt="请放入一瓶，将日期横放在框内";action="暂停";
        }
        if(!prompt.contentEquals(hint.getText()))hint.setText(prompt);
        if(!action.contentEquals(control.getText()))control.setText(action);
        control.setEnabled(ready);
    }
    void ready(){ready=true;status();}
    void pause(){ready=false;gate.pause();status();}
    void close(){
        closed=true;pause();history.close();
        worker.execute(()->{try{if(ocr!=null)ocr.close();}catch(Exception ignored){}});
        worker.shutdown();
    }
    private boolean sample(){
        int w=camera.getWidth(),h=camera.getHeight();
        if(!camera.isAvailable()||w<=0||h<=0)return false;
        int height=Math.max(20,Math.round(64f*h/w));
        if(tiny==null||tiny.getHeight()!=height)tiny=Bitmap.createBitmap(64,height,Bitmap.Config.ARGB_8888);
        if(camera.getBitmap(tiny)==null)return false;
        tiny.getPixels(sample,0,48,8,(height-20)/2,48,20);
        return true;
    }

    // Called only for a new preview frame. The small background probe also runs during OCR.
    void frame(){
        long now=SystemClock.elapsedRealtime();
        if(closed||!ready||gate.phase==LiveGate.Phase.SETUP||now-last<100)return;
        last=now;
        try{
            if(!sample())return;
            boolean capture=gate.observe(now,sample);
            if(capture&&DateOcr.warmSurface(sample,48,20))gate.allowEnhancement();
            status();
            if(gate.expired(now)){
                complete(null,null);
                return;
            }
            if(!capture||busy)return;
            int w=Math.min(1024,Math.max(640,camera.getWidth()));
            int h=Math.max(1,Math.round((float)camera.getHeight()*w/camera.getWidth()));
            if(previewBuffer==null||previewBuffer.getWidth()!=w||previewBuffer.getHeight()!=h)
                previewBuffer=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            if(camera.getBitmap(previewBuffer)==null)return;
            int crop=Math.min(h,w*3/5);
            // The worker owns its strip. The UI can refill the preview buffer independently.
            Bitmap strip=h==crop?previewBuffer.copy(Bitmap.Config.ARGB_8888,false):
                Bitmap.createBitmap(previewBuffer,0,(h-crop)/2,w,crop);
            int ticket=gate.epoch;
            PrintFormat format=item.format();
            busy=true;
            worker.execute(()->read(strip,ticket,format));
        }catch(RuntimeException|OutOfMemoryError ex){error();}
    }
    private void prepareOcr()throws Exception{
        if(ocr==null)ocr=new DateOcr(asset("det.onnx"),asset("rec.onnx"),activity.getAssets().open("chars.txt"));
    }
    private void read(Bitmap strip,int ticket,PrintFormat format){
        try{
            prepareOcr();
            int w=strip.getWidth(),h=strip.getHeight();
            int[] pixels=new int[w*h];strip.getPixels(pixels,0,w,0,0,w,h);
            if(lastTicket!=ticket){lastTicket=ticket;preferred=0;}
            DateOcr.Reading r=ocr.preview(pixels,w,h,format,preferred);
            if(r.readable())preferred=r.previewMode;
            main.post(()->{
                busy=false;
                if(!closed&&ready){
                    boolean accepted=r.check(format)==null;
                    if(gate.vote(ticket,r.pd,accepted?r.bb:null,r.time,r.issue!=null,
                            accepted&&r.format.single()))complete(r,strip);
                }
                strip.recycle();
            });
        }catch(Exception|LinkageError|OutOfMemoryError e){
            strip.recycle();
            main.post(()->{busy=false;if(!closed&&gate.valid(ticket))error();});
        }
    }

    private void error(){
        gate.pause();status();
        result.setText("取景或识别失败，请继续重试或改用单拍");
    }
    private void complete(DateOcr.Reading reading,Bitmap frame){
        String reason=reading==null?gate.reason():null;
        gate.lock();status();
        String pd=reading==null?null:reading.pd,bb=reading==null?null:reading.bb;
        int scope=item.row.optInt("scope");
        Inspection v=new Inspection(pd,bb,reason,item.days,item.cut,order,scope==1||scope==2,
                false,false,0,item.row.optInt("start"),scope==3);
        boolean pass="核验通过".equals(v.state),bad="异常".equals(v.state);
        int color=pass?0xff006958:bad?0xffa22c22:0xff805109;
        String info=reason==null?"生产 "+pd+(reading.time==null?"":"  "+reading.time)+"\n"+
            (bb==null?"到期日未读到，请复核":("实印 "+bb+"  "+
            (v.expected==null?"":("应印 "+v.expected+"  "))+(!pass&&!bad&&scope==3?v.label:v.print))):reason;
        try{
            CheckRecord record=new CheckRecord(item.rule()+"\n"+item.mark()+"\n喷码格式 · "+item.format().label,pd,reading==null?null:reading.time,
                    bb,v.expected,order,reason==null?v.label:reason,v.print,"","连续识别");
            history.save(item.name,v.state,record.encode(),products.option("photo")?frame:null);
            total++;if(bad)failed++;else if(!pass)reviews++;
        }catch(Exception|OutOfMemoryError ex){
            gate.pause();status();
            result.setBackgroundColor(0xffa22c22);
            result.setText("记录未保存，请检查存储空间\n"+info);
            return;
        }
        result.setBackgroundColor(color);
        result.setText("第 "+total+" 件  "+v.state+"   ·   异常 "+failed+"   待复核 "+reviews+"\n"+info);
        if(products.option("vibrate"))result.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        if(products.option("sound"))result.playSoundEffect(SoundEffectConstants.CLICK);
    }
}
