package cn.datecheck.app;

import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

public class UpgradeTest {
    static void expect(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    public static void main(String[] args)throws Exception{
        byte[] seed=Files.readAllBytes(Paths.get("procedure/android/assets/catalog.json"));
        Path dir=Files.createTempDirectory(Paths.get(".build"),"migration-");
        Products a=new Products(dir,seed);
        expect(a.size()==40&&a.array("groups").length()==7,"seed");
        a.change(x->{
            x.put("defaultCut",1).put("photo",true).put("selected",0).put("extension","keep");
            x.getJSONArray("products").getJSONObject(0).put("cut",0).put("name","私人产品");
            x.getJSONArray("groups").getJSONObject(1).put("cut",3);
        });
        Products b=new Products(dir,new byte[0]);
        expect(b.size()==40&&b.defaultCut()==1&&b.option("photo")&&b.current().cut==0&&b.current().name.contains("私人产品"),"retained");
        expect(b.at(1).cut==3&&b.at(4).cut==1,"priority");
        byte[] snapshot=b.exportData();
        expect(new JSONObject(new String(snapshot,StandardCharsets.UTF_8)).getString("extension").equals("keep"),"unknown keys");
        try{b.change(x->x.put("defaultCut",15));throw new AssertionError();}catch(java.io.IOException ok){}
        expect(Arrays.equals(snapshot,b.exportData()),"failed write");
        Path file=dir.resolve("products.json");
        Files.write(file,"{products:[{name:'old',days:34}],selected:0}".getBytes(StandardCharsets.UTF_8));
        Products legacy=new Products(dir,seed);
        expect(!legacy.loadFailed()&&legacy.current().days==34&&legacy.size()==1,"migration");
        for(String raw:new String[]{"{broken","{schema:9,products:[]}"}){
            Files.write(file,raw.getBytes(StandardCharsets.UTF_8));
            Products bad=new Products(dir,seed);
            expect(bad.loadFailed(),"protect");
            try{bad.change(x->x.put("selected",0));throw new AssertionError();}catch(java.io.IOException ok){}
            expect(Arrays.equals(raw.getBytes(StandardCharsets.UTF_8),Files.readAllBytes(file)),"no overwrite");
        }
        expect(Rules.check("20280201","20280229",null,30,null,2).status.equals("PASS"),"leap");
        expect(Rules.check("20261221","20270124",null,35,null,1).status.equals("PASS"),"deduction");
        expect(new Inspection("20261221","20270123",null,35,2,null,false,false,false,35,1,false).state.equals("异常"),"label conflict");
        expect(new Inspection(null,"20270123",null,0,2,null,true,true,false,0,0,false).state.equals("待复核"),"missing date");
        expect(new Inspection("20270229",null,null,null,2,null,false,false,false,0,0,false).state.equals("异常"),"known issue");
        System.out.println("OK: catalog, preservation, upgrade, failure recovery and inspection");
    }
}
