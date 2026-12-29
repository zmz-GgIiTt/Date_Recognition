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
        expect(a.size()==40&&a.array("groups").length()==0&&a.autoMask()==0,"no forced groups");
        expect(a.presets().size()==6&&a.presets().contains(35),"day presets");
        a.change(x->Products.dayRule(x,35,-1));
        expect(a.current().cut==2&&a.current().days==35&&a.selectedIndex()==-1,"day only");
        expect(Rules.check("20261221","20270123",null,a.current().days,null,a.current().cut).status.equals("PASS"),"verify without product");
        a.change(x->x.put("defaultCut",1));
        expect(a.current().cut==1,"inherited deduction");
        a.change(x->{Products.dayRule(x,1035,0);Products.toggleExtra(x,1035);x.put("autoMask",3);});
        Products reload=new Products(dir,new byte[0]);
        expect(reload.current().cut==0&&reload.current().days==1035&&reload.presets().contains(1035)&&reload.autoMask()==3,"persist choice");
        a.change(x->{Products.toggleExtra(x,1035);Products.productRule(x,0);});
        expect(!a.presets().contains(1035)&&a.selectedDays()==0,"switch back");
        try{a.change(x->Products.dayRule(x,2,3));throw new AssertionError();}catch(java.io.IOException ok){}
        expect(a.selectedIndex()==0,"invalid selection rollback");
        // Simulate upgrading from the original product-based release.
        JSONObject v2=new JSONObject(new String(seed,StandardCharsets.UTF_8)).put("schema",2);
        JSONArray gs=v2.getJSONArray("groups");
        gs.put(new JSONObject().put("name","组甲").put("days",30));
        gs.put(new JSONObject().put("name","组乙").put("days",35));
        for(int i=0;i<a.size();i++)if(a.at(i).days==35)v2.getJSONArray("products").getJSONObject(i).put("group",1);
        Files.write(dir.resolve("products.json"),v2.toString().getBytes(StandardCharsets.UTF_8));
        a=new Products(dir,seed);
        expect(a.size()==40&&a.group(1).getString("name").equals("组乙"),"v2 groups");
        a.change(x->{
            x.put("defaultCut",1).put("photo",true).put("selected",0).put("extension","keep");
            x.getJSONArray("products").getJSONObject(0).put("cut",0).put("name","私人产品");
            x.getJSONArray("groups").getJSONObject(1).put("cut",3);
        });
        Products b=new Products(dir,new byte[0]);
        expect(b.size()==40&&b.defaultCut()==1&&b.option("photo")&&b.current().cut==0&&b.current().name.contains("私人产品"),"retained");
        expect(b.at(1).cut==3&&b.at(4).cut==1,"priority");
        Map<String,List<Integer>> byDays=b.buckets(Products.LIFE);
        expect(byDays.get("35 天").size()==15&&b.variants(byDays.get("35 天")).size()==2,"mixed groups");
        expect(b.buckets(3).get("35 天 · 扣 0 天").size()==1,"combined criteria");
        b.change(x->{Products.groupRule(x,1);x.put("autoMask",15);});
        expect(b.current().days==35&&b.current().cut==3&&b.selectedIndex()==-1,"group ignores product override");
        b.change(x->x.getJSONArray("groups").getJSONObject(1).put("days",36));
        expect(b.current().days==36&&b.buckets(1).get("36 天").size()==15&&b.at(0).cut==0,"live grouping");
        boolean[] members=new boolean[b.size()];
        members[0]=true;
        b.change(x->b.updateMembers(x,0,members));
        expect(b.at(0).days==30&&b.at(0).cut==0&&b.buckets(1).get("30 天").size()==5,"join group");
        members[0]=false;
        b.change(x->b.updateMembers(x,0,members));
        expect(b.at(0).group==-1&&b.at(0).days==30&&b.at(0).cut==0,"leave group");
        b.change(x->b.dissolve(x,0));
        expect(b.selectedGroup()==0&&b.current().cut==3,"group index");
        b.change(x->b.dissolve(x,0));
        expect(b.selectedGroup()==-1&&b.selectedDays()==36&&b.current().cut==3&&b.at(0).cut==0,"dissolve");
        b.change(x->Products.productRule(x,0));
        expect(b.current().cut==0&&b.selectedDays()==0,"product overrides group");
        b.change(x->{
            Products.editField(x,null,"品牌");
            Products.saveValues(x,x.getJSONArray("products").getJSONObject(0),Map.of("品牌"," A ","产线","1"));
            Products.saveValues(x,x.getJSONArray("products").getJSONObject(1),Map.of("品牌","A","产线","2"));
            Products.setGrouping(x,List.of("品牌"));
        });
        expect(b.autoMask()==0&&b.grouping().equals(List.of("品牌")),"custom grouping only");
        expect(b.buckets(b.grouping()).get("品牌「A」").size()==2&&b.buckets(b.grouping()).get("品牌未填").size()==38,"blank and filled");
        expect(b.buckets(List.of("品牌","产线")).size()==3,"custom field intersection");
        expect(b.buckets(List.of("规格")).size()>1,"spec grouping");
        b.change(x->Products.editField(x,"品牌","客户"));
        expect(b.grouping().equals(List.of("客户"))&&b.value(b.at(0),"客户").equals("A"),"rename and retain");
        b.change(x->Products.setGrouping(x,List.of("保质期","客户","产线","起算方式")));
        Products resumed=new Products(dir,seed);
        expect(resumed.grouping().equals(b.grouping())&&resumed.value(resumed.at(1),"产线").equals("2"),"custom fields on restart");
        byte[] restoredData=b.exportData();
        b.change(x->Products.editField(x,"客户",null));
        expect(!b.grouping().contains("客户")&&b.value(b.at(0),"客户").isEmpty()&&b.value(b.at(0),"产线").equals("1"),"delete attribute");
        b.restore(new JSONObject(new String(restoredData,StandardCharsets.UTF_8)));
        expect(b.value(b.at(1),"客户").equals("A")&&b.grouping().contains("客户")&&b.current().cut==0,"restore custom fields");
        for(String invalid:new String[]{"","客户","规格","保质期","  "}){
            try{b.change(x->Products.editField(x,null,invalid));throw new AssertionError();}catch(java.io.IOException ok){}
        }
        try{b.change(x->Products.setGrouping(x,List.of("不存在")));throw new AssertionError();}catch(java.io.IOException ok){}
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
