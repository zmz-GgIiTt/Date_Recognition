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
    static final int SCHEMA=5;
    private final Path file;
    private JSONObject data;
    private String committed;
    private final Map<String,PrintFormat> factory=new HashMap<>();
    private static String key(JSONObject row){return row.optString("name")+"\n"+row.optString("spec");}
    private static PrintFormat parseFormat(JSONObject row){
        try{return PrintFormat.valueOf(row.getString("format"));}
        catch(Exception ignored){return row.optBoolean("plain")?PrintFormat.PLAIN2:PrintFormat.AUTO;}
    }
    private void fillFormats(JSONObject root)throws Exception{
        JSONArray items=root.getJSONArray("products");
        boolean legacy=false;
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            if(row.has("format"))continue;
            legacy=true;
            PrintFormat match=factory.get(key(row));
            if(match==null||match.legacyPlain()!=row.optBoolean("plain"))match=parseFormat(row);
            row.put("format",match.name());
        }
        // Expand both old filter options once so existing groups retain their members.
        JSONArray groups=root.optJSONArray("collections");
        if(!legacy||groups==null)return;
        for(int i=0;i<groups.length();i++){
            JSONObject criteria=groups.getJSONObject(i).getJSONObject("criteria");
            JSONArray values=criteria.optJSONArray("喷码格式");
            if(values==null)continue;
            Set<String> expanded=new LinkedHashSet<>(strings(values));
            boolean plain=expanded.remove("无前缀双行"),regular=expanded.remove("常规喷码");
            for(PrintFormat f:PrintFormat.values())if(f.legacyPlain()?plain:regular)expanded.add(f.label);
            criteria.put("喷码格式",new JSONArray(expanded));
        }
    }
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
            if(seed.length>0){
                JSONArray defaults=new JSONObject(new String(seed,StandardCharsets.UTF_8)).getJSONArray("products");
                for(int i=0;i<defaults.length();i++){
                    JSONObject row=defaults.getJSONObject(i);
                    factory.put(key(row),parseFormat(row));
                }
            }
            fillFormats(data);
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
        if(v<SCHEMA)x.put("schema",SCHEMA);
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
        int ruleGroup=root.optInt("ruleGroup",-1),ruleDays=root.optInt("ruleDays",0),ruleCut=root.optInt("ruleCut",-1);
        if(ruleGroup< -1||ruleGroup>=groups.length()||ruleDays<0||ruleDays>9999||ruleCut< -1||ruleCut>9||
                (ruleGroup>=0 && (groups.getJSONObject(ruleGroup).optInt("days")<=0||ruleDays!=0))||
                (selected>=0&&(ruleGroup>=0||ruleDays>0))||
                (ruleDays>0&&(ruleCut<0?d:ruleCut)>ruleDays))
            throw new IOException("请检查当前核验规则，扣减不能超过保质期");
        if(root.has("extras")){
            JSONArray extras=root.getJSONArray("extras");
            for(int i=0;i<extras.length();i++)
                if(extras.getInt(i)<1||extras.getInt(i)>9999)throw new IOException("常用天数无效");
        }
        if(root.has("autoMask")&&(root.getInt("autoMask")<0||root.getInt("autoMask")>=(1<<BUILT_INS.size())))
            throw new IOException("自动分组条件无效");
        validateFields(root,items);
        for(JSONArray set:new JSONArray[]{groups,items}){
            Set<String> names=new HashSet<>();
            for(int i=0;i<set.length();i++){
                JSONObject p=set.getJSONObject(i);
                if(set==items&&p.has("format")&&!parseFormat(p).name().equals(p.optString("format")))
                    throw new IOException("未知的喷码格式，请检查备份版本");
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
        upgrade(next);fillFormats(next);validate(next);
        if(Files.exists(file))backup(file.getParent(),Files.readAllBytes(file));
        write(next);
        data=next;committed=data.toString();failed=false;
    }
    boolean loadFailed(){return failed;}
    JSONArray array(String k){JSONArray a=data.optJSONArray(k);return a==null?new JSONArray():a;}
    int size(){return array("products").length();}
    int selectedIndex(){return data.optInt("selected",-1);}
    int defaultCut(){return data.optInt("defaultCut",2);}
    boolean option(String k){return data.optBoolean(k,"quickCapture".equals(k));}
    JSONObject group(int id){return array("groups").optJSONObject(id);}
    static final int[] PRESETS={30,35,40,45,60,90};
    static final int LIFE=1,CUT=2,LOCATION=4,FORMAT=8;
    int selectedGroup(){return data.optInt("ruleGroup",-1);}
    int selectedDays(){return data.optInt("ruleDays",0);}
    int autoMask(){return data.optInt("autoMask",0);}
    static void productRule(JSONObject x,int index)throws Exception{
        x.put("selected",index);
        x.remove("ruleGroup");x.remove("ruleDays");x.remove("ruleCut");
    }
    static void groupRule(JSONObject x,int id)throws Exception{
        productRule(x,-1);
        x.put("ruleGroup",id);
    }
    static void dayRule(JSONObject x,int days,int cut)throws Exception{
        if(days<1)throw new IOException("保质期至少 1 天");
        productRule(x,-1);
        x.put("ruleDays",days).put("ruleCut",cut);
    }
    SortedSet<Integer> presets(){
        SortedSet<Integer> days=new TreeSet<>();
        for(int n:PRESETS)days.add(n);
        JSONArray extras=array("extras");
        for(int i=0;i<extras.length();i++)days.add(extras.optInt(i));
        return days;
    }
    static void toggleExtra(JSONObject x,int n)throws Exception{
        for(int p:PRESETS)if(n==p)throw new IOException("已在常用天数中");
        JSONArray list=x.optJSONArray("extras");
        if(list==null)x.put("extras",list=new JSONArray());
        for(int i=0;i<list.length();i++)if(list.getInt(i)==n){list.remove(i);return;}
        list.put(n);
    }
    Entry current(){
        if(selectedIndex()>=0)return at(selectedIndex());
        if(selectedGroup()>=0)return new Entry(selectedGroup(),0,-1);
        return selectedDays()==0?null:new Entry(-1,selectedDays(),data.optInt("ruleCut",-1));
    }
    void updateMembers(JSONObject root,int id,boolean[] included)throws Exception{
        int n=group(id).optInt("days");
        if(n<=0||included.length!=size())throw new IOException("分组无效");
        for(int i=0;i<size();i++){
            Entry e=at(i);
            if(included[i]==(e.group==id))continue;
            JSONObject item=root.getJSONArray("products").getJSONObject(i);
            if(included[i]){
                if(e.days<=0)throw new IOException("请先确认年、月产品的按天规则");
                item.put("group",id).put("days",n);
            }else{
                item.put("group",-1).put("days",e.days).put("cut",e.cut);
            }
        }
    }
    void dissolve(JSONObject root,int id)throws Exception{
        for(int j=0;j<size();j++){
            JSONObject item=root.getJSONArray("products").getJSONObject(j);
            Entry e=at(j);
            if(e.group==id)item.put("group",-1).put("days",e.days).put("cut",e.cut);
            else if(e.group>id)item.put("group",e.group-1);
        }
        if(selectedGroup()==id)dayRule(root,current().days,current().cut);
        else if(selectedGroup()>id)groupRule(root,selectedGroup()-1);
        root.getJSONArray("groups").remove(id);
    }
    static final List<String> BUILT_INS=Collections.unmodifiableList(Arrays.asList(
        "保质期","扣减天数","喷码位置","喷码格式","规格","日期标示方式","起算方式"));
    // These values are also keys in previously saved filter groups. Only translate for display.
    private static final String[] SCOPES={"生产日＋到期日","保质期＋到期日（已确认 ≥6 个月）","保质期＋到期日（已确认 ≤20 cm²）","适用条件待确认"};
    static final String[] DATE_MARKS={"生产日期＋保质期到期日","保质期＋保质期到期日"};
    static final String LONG_LIFE="保质期达到 6 个月或更长";
    static final String SMALL_PACK="包装物或包装容器的最大表面面积不超过 20 平方厘米";
    static String displayValue(String field,String value){
        if(value.isEmpty())return "（未填）";
        if(!"日期标示方式".equals(field))return value;
        switch(Arrays.asList(SCOPES).indexOf(value)){
            case 0:return DATE_MARKS[0];
            case 1:return DATE_MARKS[1]+"（"+LONG_LIFE+"）";
            case 2:return DATE_MARKS[1]+"（"+SMALL_PACK+"）";
            case 3:return DATE_MARKS[1]+"（条件待确认）";
            default:return value;
        }
    }
    static final String[] STARTS={"待确认","生产当天为第 1 天","生产次日为第 1 天"};
    static List<String> strings(JSONArray a){
        List<String> names=new ArrayList<>();
        if(a!=null)for(int i=0;i<a.length();i++)names.add(a.optString(i));
        return names;
    }
    List<String> customFields(){return strings(array("customFields"));}
    List<String> allFields(){
        List<String> fields=new ArrayList<>(BUILT_INS);
        fields.addAll(customFields());
        return fields;
    }
    static List<String> builtIns(int mask){
        List<String> fields=new ArrayList<>();
        for(int i=0;i<BUILT_INS.size();i++)if((mask&(1<<i))!=0)fields.add(BUILT_INS.get(i));
        return fields;
    }
    List<String> grouping(){
        List<String> fields=builtIns(autoMask());
        fields.addAll(strings(array("groupFields")));
        return fields;
    }
    static void setGrouping(JSONObject x,List<String> fields)throws Exception{
        int mask=0;
        JSONArray custom=new JSONArray();
        for(String field:fields){
            int i=BUILT_INS.indexOf(field);
            if(i<0)custom.put(field);else mask|=1<<i;
        }
        x.put("autoMask",mask).put("groupFields",custom);
    }
    static void checkField(String name,Collection<String> existing)throws IOException{
        if(name.trim().isEmpty()||!name.equals(name.trim())||name.contains("\n"))throw new IOException("请输入属性名称");
        if(BUILT_INS.contains(name)||Arrays.asList("产品名称","名称","保质期天数","生效扣减天数","扣减").contains(name))
            throw new IOException("该名称已用于内置属性");
        for(String old:existing)if(old.equalsIgnoreCase(name))throw new IOException("属性名称重复");
    }
    private static void validateFields(JSONObject x,JSONArray items)throws Exception{
        List<String> defined=new ArrayList<>();
        for(String key:new String[]{"customFields","groupFields"}){
            if(!x.has(key))continue;
            JSONArray list=x.getJSONArray(key);
            Set<String> unique=new HashSet<>();
            for(int i=0;i<list.length();i++){
                if(!(list.get(i) instanceof String))throw new IOException("属性名称无效");
                String name=list.getString(i);
                if(key.equals("customFields")){checkField(name,defined);defined.add(name);}
                else if(!defined.contains(name)||!unique.add(name))throw new IOException("分组属性无效");
            }
        }
        validateCollections(x,items.length(),defined);
        for(int i=0;i<items.length();i++){
            JSONObject row=items.getJSONObject(i);
            if(!row.has("attributes"))continue;
            JSONObject values=row.getJSONObject("attributes");
            for(Iterator<String> it=values.keys();it.hasNext();){
                String name=it.next();
                if(!defined.contains(name)||!(values.get(name) instanceof String))throw new IOException("产品属性无效");
            }
        }
    }
    List<String> presetsFor(String field){
        JSONObject options=data.optJSONObject("fieldChoices");
        return strings(options==null?null:options.optJSONArray(field));
    }
    static void saveChoices(JSONObject root,String field,Collection<String> values)throws Exception{
        JSONObject options=root.optJSONObject("fieldChoices");
        if(options==null)root.put("fieldChoices",options=new JSONObject());
        options.put(field,new JSONArray(values));
    }
    // A preset can be offered even before it has been assigned to a product.
    Map<String,Integer> counts(String field){
        Map<String,Integer> counts=new LinkedHashMap<>();
        for(String v:presetsFor(field))counts.put(v,0);
        for(int i=0;i<size();i++){
            String v=value(at(i),field);
            if(!v.isEmpty())counts.put(v,counts.getOrDefault(v,0)+1);
        }
        return counts;
    }
    private static void validateChoices(JSONArray values,boolean allowEmpty)throws Exception{
        Set<String> seen=new HashSet<>();
        for(int i=0;i<values.length();i++){
            String v=values.getString(i);
            if(!(values.get(i) instanceof String)||!v.equals(v.trim())||(!allowEmpty&&v.isEmpty())||!seen.add(v))
                throw new IOException("属性值为空或重复");
        }
    }
    private static void validateCollections(JSONObject x,int total,List<String> defined)throws Exception{
        if(x.has("fieldChoices")){
            JSONObject options=x.getJSONObject("fieldChoices");
            for(Iterator<String> it=options.keys();it.hasNext();){
                String field=it.next();
                if(!defined.contains(field))throw new IOException("未知的预设属性");
                validateChoices(options.getJSONArray(field),false);
            }
        }
        if(!x.has("collections"))return;
        JSONArray groups=x.getJSONArray("collections");
        Set<String> names=new HashSet<>();
        JSONArray rules=x.getJSONArray("groups");
        for(int i=0;i<rules.length();i++)names.add(rules.getJSONObject(i).getString("name").trim().toLowerCase(Locale.ROOT));
        for(int i=0;i<groups.length();i++){
            JSONObject row=groups.getJSONObject(i);
            String name=row.getString("name").trim().toLowerCase(Locale.ROOT);
            if(name.isEmpty()||!names.add(name))throw new IOException("分组名称为空或重复");
            JSONObject criteria=row.getJSONObject("criteria");
            for(Iterator<String> it=criteria.keys();it.hasNext();){
                String k=it.next();
                if(!defined.contains(k)&&!BUILT_INS.contains(k))throw new IOException("未知的分组属性");
                JSONArray options=criteria.getJSONArray(k);
                if(options.length()==0)throw new IOException("请选择属性值");
                validateChoices(options,true);
            }
            Set<Integer> seen=new HashSet<>();
            for(String key:new String[]{"include","exclude"}){
                JSONArray ids=row.getJSONArray(key);
                for(int j=0;j<ids.length();j++){
                    int index=ids.getInt(j);
                    if(index<0||index>=total||!seen.add(index)||!(ids.get(j) instanceof Integer))
                        throw new IOException("分组成员无效");
                }
            }
        }
    }
    // Membership is independent of shared date rules. Stable product slots survive sorting and renaming.
    static final class FilterGroup {
        final Map<String,Set<String>> criteria=new LinkedHashMap<>();
        final Set<Integer> include=new LinkedHashSet<>(),exclude=new LinkedHashSet<>();
        String name="";
        FilterGroup(JSONObject row){
            if(row==null)return;
            name=row.optString("name");
            JSONObject spec=row.optJSONObject("criteria");
            for(Iterator<String> it=spec.keys();it.hasNext();){
                String k=it.next();
                criteria.put(k,new LinkedHashSet<>(strings(spec.optJSONArray(k))));
            }
            for(int i=0;i<row.optJSONArray("include").length();i++)include.add(row.optJSONArray("include").optInt(i));
            for(int i=0;i<row.optJSONArray("exclude").length();i++)exclude.add(row.optJSONArray("exclude").optInt(i));
        }
        boolean matches(Products p,int id){
            if(criteria.isEmpty())return false;
            Entry item=p.at(id);
            for(Map.Entry<String,Set<String>> filter:criteria.entrySet()){
                if(!filter.getValue().contains(p.value(item,filter.getKey())))return false;
            }
            return true;
        }
        boolean contains(Products p,int id){
            return !p.at(id).row.optBoolean("disabled")&&!exclude.contains(id)&&(include.contains(id)||matches(p,id));
        }
        List<Integer> members(Products p,List<Integer> order){
            List<Integer> ids=new ArrayList<>();
            for(int id:order)if(contains(p,id))ids.add(id);
            return ids;
        }
        void mark(Products p,int id,boolean checked){
            include.remove(id);exclude.remove(id);
            if(checked!=matches(p,id))(checked?include:exclude).add(id);
        }
        String summary(){
            List<String> lines=new ArrayList<>();
            for(Map.Entry<String,Set<String>> e:criteria.entrySet()){
                List<String> labels=new ArrayList<>();
                for(String v:e.getValue())labels.add(displayValue(e.getKey(),v));
                lines.add(e.getKey()+" · "+String.join("、",labels));
            }
            if(lines.isEmpty())lines.add("手动选择成员");
            if(!include.isEmpty()||!exclude.isEmpty())lines.add("手动加入 "+include.size()+" 项，排除 "+exclude.size()+" 项");
            return String.join("\n",lines);
        }
        void save(JSONObject root,int slot)throws Exception{
            JSONArray list=root.optJSONArray("collections");
            if(list==null)root.put("collections",list=new JSONArray());
            JSONObject spec=new JSONObject();
            for(Map.Entry<String,Set<String>> e:criteria.entrySet())spec.put(e.getKey(),new JSONArray(e.getValue()));
            JSONObject row=slot<0?new JSONObject():list.getJSONObject(slot);
            row.put("name",name.trim()).put("criteria",spec)
                .put("include",new JSONArray(include)).put("exclude",new JSONArray(exclude));
            if(slot<0)list.put(row);
        }
    }
    // Change definitions, stored values and selected criteria within one atomic settings write.
    static void editField(JSONObject x,String old,String name)throws Exception{
        List<String> fields=strings(x.optJSONArray("customFields"));
        if(old==null){
            checkField(name,fields);
            fields.add(name);
        }else{
            int index=fields.indexOf(old);
            if(index<0)throw new IOException("属性不存在");
            fields.remove(index);
            if(name!=null){checkField(name,fields);fields.add(index,name);}
            List<String> selected=strings(x.optJSONArray("groupFields"));
            int pos=selected.indexOf(old);
            if(pos>=0){
                if(name==null)selected.remove(pos);else selected.set(pos,name);
                x.put("groupFields",new JSONArray(selected));
            }
            JSONObject options=x.optJSONObject("fieldChoices");
            if(options!=null&&options.has(old)){
                Object presets=options.remove(old);
                if(name!=null)options.put(name,presets);
            }
            JSONArray groups=x.optJSONArray("collections");
            for(int i=0;groups!=null&&i<groups.length();i++){
                JSONObject group=groups.getJSONObject(i),criteria=group.getJSONObject("criteria");
                if(!criteria.has(old))continue;
                if(name==null)throw new IOException("请先移除分组「"+group.getString("name")+"」中的此条件");
                criteria.put(name,criteria.remove(old));
            }
            JSONArray rows=x.getJSONArray("products");
            for(int i=0;i<rows.length();i++){
                JSONObject values=rows.getJSONObject(i).optJSONObject("attributes");
                if(values==null||!values.has(old))continue;
                Object value=values.remove(old);
                if(name!=null)values.put(name,value);
            }
        }
        x.put("customFields",new JSONArray(fields));
    }
    static void saveValues(JSONObject x,JSONObject row,Map<String,String> input)throws Exception{
        JSONObject values=new JSONObject();
        List<String> fields=strings(x.optJSONArray("customFields"));
        for(Map.Entry<String,String> pair:input.entrySet()){
            String name=pair.getKey(),value=pair.getValue().trim();
            if(!fields.contains(name)){checkField(name,fields);fields.add(name);}
            if(!value.isEmpty())values.put(name,value);
        }
        row.put("attributes",values);
        x.put("customFields",new JSONArray(fields));
    }
    static String choice(String[] names,int index){
        return index>=0&&index<names.length?names[index]:"";
    }
    String value(Entry e,String field){
        switch(field){
            case "保质期":return e.period;
            case "扣减天数":return e.days>0?"扣 "+e.cut+" 天":"不按天核算";
            case "喷码位置":return e.row.optString("location","").trim();
            case "喷码格式":return e.format().label;
            case "规格":return e.row.optString("spec","").trim();
            case "日期标示方式":return choice(SCOPES,e.row.optInt("scope"));
            case "起算方式":return choice(STARTS,e.row.optInt("start"));
            default:
                JSONObject attrs=e.row.optJSONObject("attributes");
                return attrs==null?"":attrs.optString(field,"").trim();
        }
    }
    static String fieldLabel(String key,String value){
        if(value.isEmpty())return key+"未填";
        if(key.equals("保质期")||key.equals("扣减天数")||key.equals("喷码格式"))return value;
        return key+"「"+displayValue(key,value).replace("」","」」")+"」";
    }
    String details(Entry entry){
        List<String> parts=new ArrayList<>();
        for(String field:customFields()){
            String text=value(entry,field);
            if(!text.isEmpty())parts.add(field+" "+text);
        }
        return String.join(" · ",parts);
    }
    // Rebuild this index from effective values. It never mutates manual groups or product rules.
    Map<String,List<Integer>> buckets(int mask){return buckets(builtIns(mask));}
    Map<String,List<Integer>> buckets(List<String> fields){
        Map<String,List<Integer>> result=new LinkedHashMap<>();
        if(fields.isEmpty())return result;
        for(int i=0;i<size();i++){
            Entry e=at(i);
            if(e.row.optBoolean("disabled"))continue;
            List<String> parts=new ArrayList<>();
            for(String key:fields)parts.add(fieldLabel(key,value(e,key)));
            result.computeIfAbsent(String.join(" · ",parts),k->new ArrayList<>()).add(i);
        }
        if(fields.contains("保质期")){
            List<String> keys=new ArrayList<>(result.keySet());
            keys.sort(Comparator.comparingInt(k->{
                int days=at(result.get(k).get(0)).days;
                return days==0?Integer.MAX_VALUE:days;
            }));
            Map<String,List<Integer>> sorted=new LinkedHashMap<>();
            for(String key:keys)sorted.put(key,result.get(key));
            return sorted;
        }
        return result;
    }
    Map<String,Entry> variants(List<Integer> indices){
        Map<String,Entry> result=new TreeMap<>();
        for(int index:indices){
            Entry e=at(index);
            if(e.days>0)result.put(e.days+" 天 · 扣 "+e.cut+" 天",e);
        }
        return result;
    }
    Entry at(int i){return new Entry(array("products").optJSONObject(i));}
    final class Entry {
        final JSONObject row;
        final int days,group,cut;
        final String name,period,source;
        Entry(int id,int n,int override){
            group=id;
            JSONObject g=group(id);
            row=new JSONObject();
            days=g==null?n:g.optInt("days");
            int fixed=g==null?override:g.optInt("cut",-1);
            cut=fixed<0?defaultCut():fixed;
            source=fixed<0?"软件":g==null?"指定":"分组";
            period=days+" 天";
            name=g==null?"保质期 · "+period:"分组 · "+g.optString("name");
        }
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
        PrintFormat format(){return parseFormat(row);}
        String mark(){return displayValue("日期标示方式",value(this,"日期标示方式"));}
        String rule(){return period+(days>0?"  ·  "+source+"扣 "+cut+" 天":"  ·  不折算天数");}
    }
}
