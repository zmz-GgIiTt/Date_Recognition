package cn.datecheck.app;

import android.app.Instrumentation;
import android.os.Bundle;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Standalone test APK only. No test fixtures or test entry points in the release. */
public final class DeviceTest extends Instrumentation {
    public void onCreate(Bundle args){super.onCreate(args);start();}
    private byte[] read(AssetManager a,String file)throws IOException{
        return MainActivity.bytes(a.open(file),16000000);
    }
    private void historyTest()throws Exception{
        // Use a separate in-memory database. Never alter existing checks.
        try(History h=new History(getTargetContext(),null)){
            String detail=new CheckRecord("30 天","20261226","00:40","20270129","2027-01-24",
                null,"顺序正常","晚 5 天","","备注").encode();
            for(int i=0;i<31;i++)h.save("Sample"+i,i==0?"待复核":"异常",detail,null);
            if(h.counts("sample")[0]!=31||h.counts("2027-01-29")[1]!=30||
                h.counts("20261226")[2]!=1||h.counts("不匹配")[0]!=0)throw new AssertionError("search");
            try(android.database.Cursor first=h.rows("",0);android.database.Cursor last=h.rows("",1);
                android.database.Cursor review=h.rows("sample",0,2)){
                if(first.getCount()!=30||last.getCount()!=1||!last.moveToFirst()||review.getCount()!=1)
                    throw new AssertionError("paging");
                if(!CheckRecord.read(last.getString(4)).summary("异常").equals("晚 5 天"))throw new AssertionError("details");
                h.remove(last.getLong(0));
            }
            if(h.counts("")[0]!=30||h.counts("")[2]!=0)throw new AssertionError("delete");
        }
    }
    private void goldTest(AssetManager test,DateOcr ocr,StringBuilder log,String name,String time)throws Exception{
        if(!java.util.Arrays.asList(test.list("")).contains(name))return;
        PrintFormat format=time==null?PrintFormat.PD2:PrintFormat.PD3;
        File file=File.createTempFile("gold",".jpg",getTargetContext().getCacheDir());
        try{
            try(FileOutputStream out=new FileOutputStream(file)){out.write(read(test,name));}
            Bitmap image=MainActivity.decode(file);
            for(int width:new int[]{0,720,1024}){
                Bitmap b=image;
                if(width!=0){
                    Bitmap scaled=Bitmap.createScaledBitmap(image,width,Math.round((float)image.getHeight()*width/image.getWidth()),true);
                    int height=width*3/5;
                    b=Bitmap.createBitmap(scaled,0,(scaled.getHeight()-height)/2,width,height);
                    scaled.recycle();
                }
                int w=b.getWidth(),h=b.getHeight();
                int[] px=new int[w*h];b.getPixels(px,0,w,0,0,w,h);
                if(width!=0)b.recycle();
                int mode=0;
                for(int i=0;i<(width==0?1:3);i++){
                    long t=android.os.SystemClock.elapsedRealtime();
                    DateOcr.Reading r=width==0?ocr.recognize(px,w,h,PrintFormat.AUTO):ocr.preview(px,w,h,PrintFormat.AUTO,mode);
                    mode=r.previewMode;
                    log.append(name+" "+w+"x"+h+" "+r.pd+" "+r.time+" "+r.bb+" mode="+mode+" "+(android.os.SystemClock.elapsedRealtime()-t)+"ms\n");
                    if(!"20261225".equals(r.pd)||!"20270128".equals(r.bb)||r.check(format)!=null||
                            !java.util.Objects.equals(time,r.time))throw new AssertionError(name+" "+r.check(format));
                }
            }
            image.recycle();
        }finally{file.delete();}
    }
    private void extraPhotos(AssetManager test,DateOcr ocr,StringBuilder log)throws Exception{
        for(String name:test.list("")){
            if(!name.startsWith("sample-"))continue;
            File f=File.createTempFile("sample",".jpg",getTargetContext().getCacheDir());
            try{
                try(FileOutputStream out=new FileOutputStream(f)){out.write(read(test,name));}
                Bitmap b=MainActivity.decode(f);
                int w=b.getWidth(),h=b.getHeight();
                int[] px=new int[w*h];b.getPixels(px,0,w,0,0,w,h);b.recycle();
                long t=android.os.SystemClock.elapsedRealtime();
                DateOcr.Reading r=ocr.recognize(px,w,h);
                log.append(name+" "+r.pd+" "+r.time+" "+r.bb+" "+r.check(PrintFormat.AUTO)+" "+(android.os.SystemClock.elapsedRealtime()-t)+"ms\n");
            }finally{f.delete();}
        }
    }
    public void onStart(){
        Bundle result=new Bundle();
        StringBuilder log=new StringBuilder();
        int ok=0,wrong=0,previewOk=0,previewWrong=0,inTime=0;
        try {
            AssetManager a=getTargetContext().getAssets(), test=getContext().getAssets();
            Products p=new Products(getTargetContext().getFilesDir().toPath(),read(a,"catalog.json"));
            String[] names={"安","波","大","桂","柠","三","西","橙","芝","Fudi","nb","123"};
            StringBuilder letters=new StringBuilder();
            for(String name:names)letters.append(ProductOrder.initial(name));
            log.append("initials=").append(letters).append("\n");
            if(!"ABDGNSXCZFN#".contentEquals(letters))throw new AssertionError("name order");
            java.util.List<Integer> order=ProductOrder.sorted(p);
            if(new java.util.HashSet<>(order).size()!=p.size())throw new AssertionError("lost product");
            log.append("customFields=").append(p.customFields().size()).append(" grouping=").append(p.grouping()).append("\n");
            for(int j=0;j<p.array("collections").length();j++){
                Products.FilterGroup f=new Products.FilterGroup(p.array("collections").optJSONObject(j));
                log.append("criteria=").append(f.criteria.size()).append(" manualAdd=").append(f.include.size())
                   .append(" manualRemove=").append(f.exclude.size()).append(" members=").append(f.members(p,order).size()).append("\n");
            }
            for(String field:p.customFields())log.append("presets=").append(p.presetsFor(field).size()).append("\n");
            log.append("products=").append(p.size()).append(" groups=").append(p.array("groups").length())
               .append(" default=").append(p.defaultCut()).append(" thumbnails=").append(p.option("photo"));
            if(p.current()!=null)log.append(" selected=").append(p.current().name).append(" days=").append(p.current().days)
                .append(" cut=").append(p.current().cut);
            log.append(" autoMask=").append(p.autoMask()).append(" manualGroup=").append(p.selectedGroup());
            try(History h=new History(getTargetContext());android.database.Cursor c=h.rows("",0)){
                log.append(" records=").append(c.getCount()).append("\n");
                while(c.moveToNext())if(CheckRecord.read(c.getString(4))==null)throw new AssertionError("unparsed history");
            }
            historyTest();
            log.append("history tests passed\n");
            String[] times=new String(read(test,"times.txt"),StandardCharsets.UTF_8).trim().split(" ");
            String[] labels=new String(read(test,"truth.txt"),StandardCharsets.UTF_8).trim().split(" ");
            try(DateOcr ocr=new DateOcr(read(a,"det.onnx"),read(a,"rec.onnx"),a.open("chars.txt"))){
                goldTest(test,ocr,log,"gold.jpg",null);
                goldTest(test,ocr,log,"gold3.jpg","17:50:47");
                extraPhotos(test,ocr,log);
                for(int i=1;i<=labels.length;i++){
                    try(InputStream in=test.open("image"+i+".png")){
                        Bitmap b=BitmapFactory.decodeStream(in);
                        int w=b.getWidth(),h=b.getHeight();
                        int[] px=new int[w*h];b.getPixels(px,0,w,0,0,w,h);b.recycle();
                        long t=android.os.SystemClock.elapsedRealtime();
                        DateOcr.Reading r=ocr.recognize(px,w,h);
                        String[] target=labels[i-1].split("-");
                        boolean match=("202612"+target[0]).equals(r.pd)&&("2027"+target[1]).equals(r.bb)&&r.check(PrintFormat.AUTO)==null
                            &&times[i-1].equals(r.time==null?"-":r.time);
                        if(match)ok++;else if(r.complete())wrong++;
                        long previewStart=android.os.SystemClock.elapsedRealtime();
                        DateOcr.Reading live=ocr.preview(px,w,h,PrintFormat.AUTO,0);
                        if(live.complete()){
                            LiveGate gate=new LiveGate();
                            int[] sample={0xffffffff};
                            gate.calibrate(new int[]{0xff000000});
                            gate.observe(0,sample);gate.observe(200,sample);gate.observe(300,sample);
                            if(DateOcr.warmSurface(px,w,h))gate.allowEnhancement();
                            int nextMode=live.previewMode;
                            for(int vote=0;vote<3;vote++){
                                DateOcr.Reading again=vote==0?live:ocr.preview(px,w,h,PrintFormat.AUTO,nextMode);
                                nextMode=again.previewMode;
                                boolean locked=gate.vote(gate.epoch,again.pd,again.bb,again.time,again.check(PrintFormat.AUTO)!=null,false);
                                if(locked!=(vote==2))throw new AssertionError("preview consensus failed");
                            }
                            if(!gate.expired(300+android.os.SystemClock.elapsedRealtime()-previewStart))inTime++;
                            if(("202612"+target[0]).equals(live.pd)&&("2027"+target[1]).equals(live.bb)
                                    &&times[i-1].equals(live.time==null?"-":live.time))previewOk++;
                            else previewWrong++;
                        }
                        log.append("preview "+i+" "+live.pd+" "+live.time+" "+live.bb+" "+(android.os.SystemClock.elapsedRealtime()-previewStart)+"ms | ");
                        log.append(i+" "+r.pd+" "+r.time+" "+r.bb+" "+(match?"OK":"CHECK")+" "+(previewStart-t)+"ms\n");
                    }
                }
                log.append("correct="+ok+" wrong="+wrong+" previewOnly="+previewOk+" previewWrong="+previewWrong+" threeWithinBudget="+inTime);
            }
        }catch(Throwable ex){wrong++;log.append(android.util.Log.getStackTraceString(ex));}
        result.putString("stream","\n"+log.toString()+"\n");
        finish(ok==23&&wrong==0&&previewOk>=22&&previewWrong==0?-1:0,result);
    }
}
