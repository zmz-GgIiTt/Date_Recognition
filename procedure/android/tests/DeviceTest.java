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
    public void onStart(){
        Bundle result=new Bundle();
        StringBuilder log=new StringBuilder();
        int ok=0,wrong=0;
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
            }
            String[] labels=new String(read(test,"truth.txt"),StandardCharsets.UTF_8).trim().split(" ");
            try(DateOcr ocr=new DateOcr(read(a,"det.onnx"),read(a,"rec.onnx"),a.open("chars.txt"))){
                for(int i=1;i<=labels.length;i++){
                    try(InputStream in=test.open("image"+i+".png")){
                        Bitmap b=BitmapFactory.decodeStream(in);
                        int w=b.getWidth(),h=b.getHeight();
                        int[] px=new int[w*h];b.getPixels(px,0,w,0,0,w,h);b.recycle();
                        long t=android.os.SystemClock.elapsedRealtime();
                        DateOcr.Reading r=ocr.recognize(px,w,h);
                        String[] target=labels[i-1].split("-");
                        boolean match=("202612"+target[0]).equals(r.pd)&&("2027"+target[1]).equals(r.bb)&&r.issue==null;
                        if(match)ok++;else if(r.complete())wrong++;
                        log.append(i+" "+r.pd+" "+r.bb+" "+(match?"OK":"CHECK")+" "+(android.os.SystemClock.elapsedRealtime()-t)+"ms\n");
                    }
                }
                log.append("correct="+ok+" wrong="+wrong);
            }
        }catch(Throwable ex){log.append(android.util.Log.getStackTraceString(ex));}
        result.putString("stream","\n"+log.toString()+"\n");
        finish(ok==23&&wrong==0?-1:0,result);
    }
}
