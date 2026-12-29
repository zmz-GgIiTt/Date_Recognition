package cn.datecheck.app;

import org.json.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Stable slots: disabling/renaming a product never changes the selected product.
 * The factory catalog is a first-install seed only. Migrations keep unknown keys.
 */
final class Products {
    static final int SCHEMA=2;
    private final Path file;
    private JSONObject data;
    private String committed;
    private boolean failed;

    Products(Path dir, byte[] seed) {
        file=dir.resolve("products.json");
        try {
            Path legacy=dir.resolve("products.json.bak");
            boolean recover=Files.exists(legacy);
            boolean fresh=!recover && Files.notExists(file);
            byte[] raw=fresh?seed:Files.readAllBytes(recover?legacy:file);
            JSONObject parsed=new JSONObject(new String(raw,StandardCharsets.UTF_8));
            boolean migrate=parsed.optInt("schema",1)<SCHEMA;
            data=upgrade(parsed);
            validate(data);
            if(migrate||recover) backup(dir,raw);
            if(fresh||migrate||recover) write(data);
            if(recover)Files.move(legacy,dir.resolve("recovered-"+UUID.randomUUID()+".json"));
            committed=data.toString();
        }catch(Exception problem){
            failed=true;
            data=new JSONObject();
        }
    }
    private static void backup(Path dir,byte[] raw)throws IOException{
        Files.write(dir.resolve("before-"+UUID.randomUUID()+".json"),raw,StandardOpenOption.CREATE_NEW);
    }
    static JSONObject upgrade(JSONObject x)throws Exception{
        int v=x.has("schema")?x.getInt("schema"):1;
        if(v<1||v>SCHEMA)throw new IOException("不支持的档案版本");
        if(v==1){
            x.getJSONArray("products");
            if(!x.has("groups"))x.put("groups",new JSONArray());
            if(!x.has("defaultCut"))x.put("defaultCut",2);
            if(!x.has("selected"))x.put("selected",-1);
            x.put("schema",2);
        }
        return x;
    }
    static int cut(JSONObject root,JSONObject item){
        int direct=item.optInt("cut",-1);
        if(direct>=0)return direct;
        JSONObject group=root.optJSONArray("groups").optJSONObject(item.optInt("group",-1));
        return group!=null&&group.optInt("cut",-1)>=0?group.optInt("cut"):root.optInt("defaultCut",2);
    }
    static void validate(JSONObject root)throws Exception{
        JSONArray groups=root.getJSONArray("groups"),items=root.getJSONArray("products");
        int d=root.getInt("defaultCut"),selected=root.getInt("selected");
        if(d<0||d>9||selected< -1||selected>=items.length())throw new IOException("档案设置无效");
        for(JSONArray set:new JSONArray[]{groups,items}){
            Set<String> names=new HashSet<>();
            for(int i=0;i<set.length();i++){
                JSONObject p=set.getJSONObject(i);
                String name=p.getString("name").trim();
                int days=p.getInt("days"),g=p.optInt("group",-1),c=p.optInt("cut",-1);
                if(name.isEmpty()||!names.add((name+"|"+p.optString("spec","")).toLowerCase(Locale.ROOT)))
                    throw new IOException("名称为空或重复");
                if(g< -1||g>=groups.length()||c< -1||c>9||days<0||days>9999||
                   (days==0&&set==items&&p.optString("period","").isEmpty()))
                    throw new IOException("档案参数无效");
                if(set==items&&g>=0) days=groups.getJSONObject(g).getInt("days");
                if(days>0&&cut(root,p)>days)throw new IOException(name+" 的扣减超过保质期");
            }
        }
    }
    private void write(JSONObject next)throws Exception{
        Path tmp=file.resolveSibling("products.tmp");
        try(FileOutputStream out=new FileOutputStream(tmp.toFile())){
            out.write(next.toString().getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
        Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    interface Mutation {void run(JSONObject root)throws Exception;}
    void change(Mutation action)throws Exception{
        if(failed)throw new IOException("原档案读取失败，已禁止覆盖");
        JSONObject next=new JSONObject(committed);
        action.run(next);
        validate(next);
        write(next);
        data=next;
        committed=data.toString();
    }
    byte[] exportData()throws IOException{
        if(failed)throw new IOException("档案读取失败");
        return committed.getBytes(StandardCharsets.UTF_8);
    }
    void restore(JSONObject next)throws Exception{
        upgrade(next);validate(next);
        if(Files.exists(file))backup(file.getParent(),Files.readAllBytes(file));
        write(next);
        data=next;committed=data.toString();failed=false;
    }
    boolean loadFailed(){return failed;}
    JSONArray array(String k){JSONArray a=data.optJSONArray(k);return a==null?new JSONArray():a;}
    int size(){return array("products").length();}
    int selectedIndex(){return data.optInt("selected",-1);}
    int defaultCut(){return data.optInt("defaultCut",2);}
    boolean option(String k){return data.optBoolean(k,false);}
    JSONObject group(int id){return array("groups").optJSONObject(id);}
    Entry current(){return selectedIndex()<0?null:at(selectedIndex());}
    Entry at(int i){return new Entry(array("products").optJSONObject(i));}
    final class Entry {
        final JSONObject row;
        final int days,group,cut;
        final String name,period,source;
        Entry(JSONObject p){
            row=p;
            String spec=p.optString("spec","");
            name=p.optString("name")+(spec.isEmpty()?"":" · "+spec);
            group=p.optInt("group",-1);
            JSONObject g=group(group);
            days=(g==null?p:g).optInt("days");
            cut=cut(data,p);
            period=days>0?days+" 天":p.optString("period","按原标示");
            source=p.optInt("cut",-1)>=0?"产品":g!=null&&g.optInt("cut",-1)>=0?"分组":"软件";
        }
        String rule(){return period+(days>0?"  ·  "+source+"扣 "+cut+" 天":"  ·  不折算天数");}
    }
}
