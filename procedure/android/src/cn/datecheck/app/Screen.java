package cn.datecheck.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import android.widget.*;
import org.json.*;
import java.time.LocalDate;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Native, single-activity UI. All methods run on the main thread. */
public final class Screen {
    private static final int INK = 0xff152e2a, MUTED = 0xff506761, TEAL = 0xff006958;
    private static final int PAPER = 0xfff2f6f5, STROKE = 0xffdbe7e3, MINT = 0xffe1f4ed;
    private static final int WHITE = Color.WHITE;
    private final MainActivity activity;
    private final Runnable onCamera, onAlbum;
    private final Products products;
    private final ScrollView scroll;
    private final LinearLayout body, dock;
    private String orderPd, pd, bb, issue, error;
    private Bitmap photo;
    private boolean processing, hasResult;

    public Screen(MainActivity activity, Products catalog, Runnable onCamera, Runnable onAlbum) {
        this.activity = activity;
        this.onCamera = onCamera;
        this.onAlbum = onAlbum;
        products=catalog; history=new History(activity);
        Window window = activity.getWindow();
        window.setStatusBarColor(PAPER);
        window.setNavigationBarColor(WHITE);
        window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout root = column();
        root.setBackgroundColor(PAPER);
        root.setFitsSystemWindows(true);
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        body = column();
        pad(body, 18, 16, 18, 16);
        scroll.addView(body, MATCH_PARENT, WRAP_CONTENT);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        dock = row();
        dock.setBackgroundColor(WHITE);
        dock.setElevation(dp(4));
        pad(dock, 18, 12, 18, 14);
        root.addView(dock, MATCH_PARENT, WRAP_CONTENT);
        nav=row();nav.setBackgroundColor(WHITE);pad(nav,8,5,8,6);
        root.addView(nav,MATCH_PARENT,WRAP_CONTENT);
        activity.setContentView(root);
        render();
    }

    public void saveState(Bundle out) { out.putString("order_pd", orderPd);out.putBoolean("retry",processing); }

    public void restoreState(Bundle in) {
        if (in != null) {
            orderPd = in.getString("order_pd");
            render();
        }
    }

    public void busy() {
        clear();
        processing = true;
        render();
    }

    public void show(Bitmap photo, DateOcr.Reading r) {
        clear();
        hasResult = true;
        this.photo = photo;
        pd=r.pd;bb=r.bb;issue=r.issue;clock=r.time;needsTemplate=r.needsTemplate;
        render();
    }

    public void reset(String message) {
        clear();
        error = message;
        render();
    }

    private void clear() {
        processing = hasResult = false;
        pd = bb = issue = error = null;
        photo = null;clock=null;needsTemplate=false;resetProof();
    }

    private void render() {
        body.removeAllViews();
        dock.removeAllViews();
        dock.setVisibility(tab==0?View.VISIBLE:View.GONE);
        nav.removeAllViews();
        for(int i=0;i<tabs.length;i++){
            final int index=i;
            TextView link=smallButton(tabs[i],()->go(index));
            pad(link,2,2,2,2);clickable(link,16,i==tab?MINT:WHITE,()->go(index));
            link.setTextColor(i==tab?TEAL:MUTED);link.setEnabled(!processing);nav.addView(link,flex());
        }
        LinearLayout title = row();
        title.addView(new Artwork(activity, Artwork.Kind.MARK, TEAL), dp(32), dp(32));
        TextView heading = label(tab==0?"日期核验":tabs[tab], 23, INK, true);
        pad(heading, 10, 0, 0, 0);
        title.addView(heading, flex());
        title.addView(badge("本机识别", MINT, TEAL));
        add(body, title, 0);
        scroll.scrollTo(0,0);
        if(tab==1){catalog();return;}
        if(tab==2){records();return;}
        if(tab==3){settings();return;}
        Products.Entry product = products.current();
        productsSection(product);
        if (processing) {
            LinearLayout waiting = card(WHITE);
            waiting.setGravity(Gravity.CENTER);
            pad(waiting, 16, 48, 16, 48);
            ProgressBar loader = new ProgressBar(activity);
            loader.setIndeterminateTintList(ColorStateList.valueOf(TEAL));
            waiting.addView(loader, dp(40), dp(40));
            TextView prompt = label("正在识别瓶盖日期…", 17, INK, true);
            pad(prompt, 0, 14, 0, 0);
            waiting.addView(prompt);
            add(body, waiting, 14);
        } else if (hasResult) {
            resultSection(product);
        } else {
            LinearLayout hero = card(0xffe3f3ee);
            pad(hero, 16, 22, 16, 22);
            hero.setGravity(Gravity.CENTER);
            hero.addView(new Artwork(activity, Artwork.Kind.CAP, TEAL), dp(140), dp(140));
            TextView caption = label(error == null ? product==null?"拍清包装上的日期区域":"拍清"+product.row.optString("location","包装")+"上的日期" : error, 17,
                    error == null ? INK : 0xff9a381f, true);
            caption.setGravity(Gravity.CENTER);
            add(hero, caption, 10);
            TextView help = label("GB 7718—2025  ·  一次拍一件，避开反光", 14, MUTED, false);
            help.setGravity(Gravity.CENTER);
            add(hero, help, 6);
            add(body, hero, 14);
        }
        View camera = action(Artwork.Kind.CAMERA, hasResult ? "重新拍照" : "拍照识别", true, onCamera);
        View album = action(Artwork.Kind.GALLERY, "相册", false, onAlbum);
        dock.addView(camera, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.65f));
        LinearLayout.LayoutParams lp = flex();
        lp.setMarginStart(dp(10));
        dock.addView(album, lp);
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void productsSection(Products.Entry product) {
        LinearLayout settings = card(WHITE);
        pad(settings, 14, 6, 14, 4);
        LinearLayout top = row();
        LinearLayout select = column();
        pad(select, 2, 8, 6, 10);
        select.addView(label("当前产品", 13, MUTED, false));
        TextView name = label(product == null ? "选择或新增产品" : product.name, 18, TEAL, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        add(select, name, 3);
        if (product == null) {
            select.addView(label("可先拍照，再选产品核验", 12, MUTED, false));
        } else {
            add(select, label(product.rule() + "  ·  切换", 13, MUTED, false), 3);
        }
        clickable(select, 8, Color.TRANSPARENT, () -> chooseProduct());
        top.addView(select, flex());
        top.addView(smallButton(product == null ? "新增" : "编辑",
                () -> editor(product == null ? -1 : products.selectedIndex(),false)));
        add(settings, top, 0);
        divider(settings);
        LinearLayout order = row();
        order.setMinimumHeight(dp(50));
        pad(order, 2, 3, 0, 3);
        order.addView(label("工单生产日", 14, INK, false), flex());
        order.addView(label(orderPd == null ? "选填" : orderPd, 15, orderPd == null ? MUTED : TEAL, false));
        order.addView(new Artwork(activity, Artwork.Kind.ARROW, MUTED), dp(18), dp(18));
        clickable(order, 8, Color.TRANSPARENT, () -> chooseOrderDate());
        add(settings, order, 0);
        settings.setEnabled(!processing);select.setEnabled(!processing);top.getChildAt(1).setEnabled(!processing);order.setEnabled(!processing);add(body, settings, 16);
        if (products.loadFailed()) {
            add(body, label("产品档案读取失败，已保留原文件。仍可识别日期。", 14, 0xff9a381f, false), 8);
        }
    }


    private void resultSection(Products.Entry product) {
        Integer days=product==null?null:product.days;
        int scope=product==null?0:product.row.optInt("scope"),start=product==null?0:product.row.optInt("start");
        if(needsTemplate&&(product==null||!product.row.optBoolean("plain"))){
            add(body,label("这张照片使用了无前缀模板，当前产品未启用该模板。请核对后重拍。",16,0xff8b500b,true),14);
            return;
        }
        Inspection v=new Inspection(pd,bb,issue,days,product==null?2:product.cut,orderPd,scope==1||scope==2,
                verified,missing,markedDays,start,scope==3);
        boolean pass=v.state.equals("核验通过"),fail=v.state.equals("异常");
        int tint=pass?TEAL:fail?0xffaa2e27:0xff8b500b;
        LinearLayout summary=card(pass?MINT:fail?0xffffeae7:0xfffff1d9);
        pad(summary,16,14,16,14);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        summary.addView(label(v.state,22,tint,true));
        add(summary,label("日期标示　"+v.label,15,tint,false),6);
        add(summary,label("企业喷码　"+v.print,15,tint,true),6);
        add(body,summary,14);
        LinearLayout result=panel();
        dateLine(result,"生产日期",pd);
        if(clock!=null)result.addView(label("生产时间  "+clock,14,MUTED,false));
        divider(result);dateLine(result,"实印到期日",bb);
        divider(result);dateLine(result,"应印到期日",v.expected==null?"—":v.expected);
        add(result,label(orderPd==null?"未填工单，生产日未核对":"工单生产日  "+orderPd,13,MUTED,false),6);
        add(result,label("只核对已检查项 · "+(checks.isEmpty()?"其他包装项目未核验":checks),13,MUTED,false),4);
        if(markedDays>0)add(result,label("实物保质期 "+markedDays+" 天  ·  "+(start==0?"起算待确认":start==1?"当日起算":"次日起算"),14,MUTED,false),8);
        add(result,smallButton("包装人工复核",()->review(product)),10);
        String detail=(product==null?"未选产品":product.rule())+"\n生产日 "+(pd==null?"未读到":pd)+(clock==null?"":" "+clock)
            +"\n实印到期日 "+(bb==null?"未读到":bb)+"\n应印到期日 "+(v.expected==null?"—":v.expected)
            +"\n日期标示　"+v.label+"\n企业喷码　"+v.print+"\n工单　"+(orderPd==null?"未核对":orderPd)
            +"\n实物天数　"+(markedDays==0?"未填":markedDays)+"\n包装复核　"+(checks.isEmpty()?"无备注":checks);
        if(!saved){
            try{
                history.save(product==null?"未选择产品":product.name,v.state,detail,products.option("photo")?photo:null);
                saved=true;
                if(products.option("vibrate"))body.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                if(products.option("sound"))body.playSoundEffect(android.view.SoundEffectConstants.CLICK);
            }catch(Exception ex){add(result,label("记录未保存，请检查存储空间",14,0xffac3426,true),6);}
        }
        if (photo != null) {
            LinearLayout preview = card(WHITE);
            pad(preview, 12, 12, 12, 12);
            ImageView img = new ImageView(activity);
            img.setImageBitmap(photo);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            preview.addView(img, MATCH_PARENT, dp(160));
            TextView large = label("查看大图", 14, TEAL, true);
            large.setGravity(Gravity.CENTER);
            add(preview, large, 8);
            clickable(preview, 16, WHITE, () -> previewPhoto());
            add(body, preview, 14);
        }
    }

    private void dateLine(LinearLayout card, String key, String raw) {
        boolean missing = TextUtils.isEmpty(raw);
        String date = raw;
        if (!missing && raw.matches("[0-9]{8}")) {
            date = raw.substring(0, 4) + "-" + raw.substring(4, 6) + "-" + raw.substring(6);
        }
        LinearLayout line = row();
        line.setMinimumHeight(dp(48));
        line.addView(label(key, 14, MUTED, false), flex());
        TextView value = label(missing ? "未读清" : date, 17, missing ? 0xff8b500b : INK, true);
        value.setGravity(Gravity.END);
        line.addView(value, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.15f));
        add(card, line, 0);
    }

    private void previewPhoto() {
        Dialog dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        LinearLayout panel = column();
        panel.setFitsSystemWindows(true);
        panel.setBackgroundColor(0xff101716);
        pad(panel, 8, 8, 8, 10);
        ImageView view = new ImageView(activity);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImageBitmap(photo);
        panel.addView(view, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        add(panel, smallButton("关闭大图", dialog::dismiss), 8);
        dialog.setContentView(panel);
        dialog.show();
    }


    private final History history;
    private final LinearLayout nav;
    private int tab,markedDays,historyPage;
    private boolean verified,missing,showGroups,saved,needsTemplate;
    private String clock,filter="",checks="";
    private final String[] tabs={"核验","产品","记录","设置"};

    void close(){history.close();}
    boolean back(){
        if(tab!=0){go(0);return true;}
        return false;
    }
    void restored(){clear();orderPd=null;go(0);}
    private void go(int i){
        tab=i;filter="";historyPage=0;
        render();
    }
    private void resetProof(){verified=missing=saved=false;markedDays=0;checks="";}
    private void confirm(String title,String msg,Runnable run){
        new AlertDialog.Builder(activity).setTitle(title).setMessage(msg).setNegativeButton("取消",null)
            .setPositiveButton("确认",(d,w)->run.run()).show();
    }
    private boolean commit(Products.Mutation edit){
        try{products.change(edit);return true;}
        catch(Exception e){toast("未能保存 · "+e.getMessage());return false;}
    }
    private void select(int index){
        if(!commit(x->x.put("selected",index)))return;
        orderPd=null;resetProof();go(0);
    }
    private void chooseProduct(){showGroups=false;go(1);}
    private LinearLayout panel(){
        LinearLayout p=card(WHITE);pad(p,15,12,15,12);add(body,p,12);return p;
    }
    private void pair(LinearLayout into,View one,View two){
        LinearLayout r=row();r.addView(one,flex());
        LinearLayout.LayoutParams lp=flex();lp.setMarginStart(dp(8));r.addView(two,lp);add(into,r,8);
    }
    private void search(){
        LinearLayout row=row();
        EditText input=input(tab==1?"按名称、规格或分组查找":"产品、日期或结论");
        input.setText(filter);input.setTextSize(15);
        row.addView(input,flex());
        Runnable run=()->{filter=input.getText().toString().trim();historyPage=0;render();};
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((v,a,e)->{run.run();return true;});
        row.addView(smallButton("搜索",run));add(body,row,12);
    }
    private void catalog(){
        if(products.loadFailed()){add(body,label("档案读取失败，原文件已保留。请在设置中恢复备份。",16,INK,true),18);return;}
        pair(body,smallButton(showGroups?"返回产品":"管理分组",()->{showGroups=!showGroups;go(1);}),
            smallButton(showGroups?"＋ 新增分组":"＋ 新增产品",()->editor(-1,showGroups)));
        if(!showGroups)search();
        int count=0;
        for(int g=-1;g<products.array("groups").length();g++){
            JSONObject group=products.group(g);
            String name=group==null?"独立产品":group.optString("name");
            final int id=g;
            if(showGroups){
                if(g<0)continue;
                LinearLayout p=panel();
                p.addView(label(name,17,INK,true));
                int n=group.optInt("days"),c=group.optInt("cut",-1);
                p.addView(label((n==0?"不折算天数":n+" 天")+(c<0?"  ·  跟随软件":"  ·  扣 "+c+" 天"),14,MUTED,false));
                pair(p,smallButton("编辑",()->editor(id,true)),smallButton("移动产品",()->move(id)));
                add(p,smallButton("解散分组",()->removeGroup(id)),6);
                count++;continue;
            }
            LinearLayout p=null;
            for(int i=0;i<products.size();i++){
                final int index=i;
                Products.Entry item=products.at(i);
                if(item.group!=g||!(item.name+name).toLowerCase().contains(filter.toLowerCase()))continue;
                if(p==null){
                    add(body,label(name,14,MUTED,true),18);p=panel();pad(p,12,2,10,2);
                }else divider(p);
                LinearLayout r=row(),desc=column();pad(desc,1,12,5,12);
                boolean active=!item.row.optBoolean("disabled");
                desc.addView(label((!active?"已停用 · ":i==products.selectedIndex()?"✓ ":"")+item.name,16,active?INK:MUTED,true));
                add(desc,label(item.rule(),13,MUTED,false),4);
                if(active)clickable(desc,10,WHITE,()->select(index));
                r.addView(desc,flex());r.addView(smallButton("编辑",()->editor(index,false)));
                add(p,r,0);count++;
            }
        }
        if(count==0)add(body,label("暂无匹配项",16,MUTED,false),14);
    }

    private void move(int group){
        if(products.group(group).optInt("days")==0){toast("年、月档案保留原期限");return;}
        boolean[] marked=new boolean[products.size()];
        String[] names=new String[marked.length];
        for(int i=0;i<names.length;i++)names[i]=products.at(i).name;
        new AlertDialog.Builder(activity).setTitle("勾选要移入的产品").setMultiChoiceItems(names,marked,(d,i,b)->marked[i]=b)
            .setNegativeButton("取消",null).setPositiveButton("移入并使用组内天数",(d,w)->{
                if(commit(root->{
                    for(int i=0;i<marked.length;i++)if(marked[i]){
                        if(products.at(i).days==0)throw new IOException("请先确认年、月产品的按天规则");
                        root.getJSONArray("products").getJSONObject(i).put("group",group);
                    }
                })){resetProof();render();}
            }).show();
    }
    private void removeGroup(int id){
        confirm("解散分组？","保留产品，并将本组当前生效的规则转为各产品的独立规则。",()->{
            if(commit(root->{
                for(int j=0;j<products.size();j++){
                    JSONObject item=root.getJSONArray("products").getJSONObject(j);
                    Products.Entry e=products.at(j);
                    if(e.group==id)item.put("group",-1).put("days",e.days).put("cut",e.cut);
                    else if(e.group>id)item.put("group",e.group-1);
                }
                root.getJSONArray("groups").remove(id);
            })){resetProof();render();}
        });
    }
    private Spinner spinner(LinearLayout p,String title,String[] names,int initial){
        add(p,label(title,14,MUTED,true),12);
        Spinner s=new Spinner(activity);
        s.setAdapter(new ArrayAdapter<String>(activity,android.R.layout.simple_spinner_dropdown_item,names));
        s.setSelection(Math.max(0,Math.min(initial,names.length-1)));s.setMinimumHeight(dp(48));add(p,s,2);
        return s;
    }
    private CheckBox check(LinearLayout p,String label,boolean on){
        CheckBox box=new CheckBox(activity);box.setText(label);box.setTextColor(INK);box.setChecked(on);box.setMinHeight(dp(48));add(p,box,4);return box;
    }
    private void wheel(String title,int initial,boolean life,java.util.function.IntConsumer accept){
        LinearLayout form=column();pad(form,18,14,18,14);
        LinearLayout cols=row();cols.setGravity(Gravity.CENTER);
        String[] places=life?new String[]{"千位","百位","十位","个位"}:new String[]{"个位"};
        NumberPicker[] picks=new NumberPicker[places.length];
        TextView preview=label("",18,TEAL,true);preview.setGravity(Gravity.CENTER);
        java.util.function.IntSupplier val=()->{int n=0;for(NumberPicker picker:picks)n=n*10+picker.getValue();return n;};
        for(int i=0;i<picks.length;i++){
            LinearLayout col=column();col.setGravity(Gravity.CENTER);
            col.addView(label(places[i],14,MUTED,false));
            NumberPicker p=picks[i]=new NumberPicker(activity);
            p.setMinValue(0);p.setMaxValue(9);p.setWrapSelectorWheel(true);
            p.setValue(initial/(int)Math.pow(10,picks.length-1-i)%10);
            p.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            p.setContentDescription(places[i]);p.setOnValueChangedListener((v,b,a)->preview.setText(val.getAsInt()+" 天"));
            col.addView(p,MATCH_PARENT,WRAP_CONTENT);
            cols.addView(col,life?flex():new LinearLayout.LayoutParams(dp(96),WRAP_CONTENT));
        }
        cols.addView(label("天",17,INK,true));form.addView(cols);
        preview.setText(initial+" 天");add(form,preview,4);
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle(title).setView(form)
            .setNegativeButton("取消",null).setPositiveButton("确定",null).create();
        dialog.show();
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setLayout(MATCH_PARENT,WRAP_CONTENT);
        dialog.getButton(-1).setOnClickListener(v->{
            int n=val.getAsInt();
            if(life&&n==0){toast("保质期至少 1 天");return;}
            accept.accept(n);dialog.dismiss();
        });
    }

    private void editor(int slot,boolean group){
        try{
            String type=group?"groups":"products";
            JSONObject row=slot<0?new JSONObject():new JSONObject(products.array(type).getJSONObject(slot).toString());
            int[] days={slot<0?35:group?row.getInt("days"):products.at(slot).days};
            int[] cut={row.optInt("cut",-1)};
            LinearLayout p=column();pad(p,20,10,20,12);
            EditText name=input(group?"分组名称":"产品名称"),spec=input("规格（选填）");
            name.setText(row.optString("name"));p.addView(name);spec.setText(row.optString("spec"));
            if(!group)p.addView(spec);
            String[] groups=new String[products.array("groups").length()+1];groups[0]="独立设置";
            for(int i=1;i<groups.length;i++)groups[i]=products.group(i-1).optString("name");
            Spinner groupChoice=group?null:spinner(p,"规则分组",groups,row.optInt("group",-1)+1);
            TextView life=smallButton("",()->{});
            Runnable refresh=()->{
                int sel=group?-1:groupChoice.getSelectedItemPosition()-1;
                int n=sel<0?days[0]:products.group(sel).optInt("days");
                life.setEnabled(sel<0||n>0);
                life.setText((sel<0?"保质期":"组内 "+n+" 天 · 改为独立设置")+(sel>=0?"":n==0?" · 年/月原文":"   "+n+" 天"));
            };
            refresh.run();
            if(!group)groupChoice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
                public void onItemSelected(AdapterView<?> a,View b,int index,long id){refresh.run();}
                public void onNothingSelected(AdapterView<?> a){}
            });
            life.setOnClickListener(v->{
                int sel=group?-1:groupChoice.getSelectedItemPosition()-1;
                wheel(sel<0?"保质期":"独立保质期（将移出分组）",sel<0?Math.max(1,days[0]):products.group(sel).optInt("days"),true,n->{
                    days[0]=n;if(sel>=0)groupChoice.setSelection(0);refresh.run();
                });
            });
            add(p,life,10);
            CheckBox custom=check(p,"自定义扣减",cut[0]>=0);
            TextView amount=smallButton("",()->{});
            Runnable update=()->{
                if(custom.isChecked()&&cut[0]<0){
                    int sel=group?-1:groupChoice.getSelectedItemPosition()-1;
                    int inherited=sel<0?-1:products.group(sel).optInt("cut",-1);
                    cut[0]=inherited>=0?inherited:products.defaultCut();
                }
                amount.setText(custom.isChecked()?"扣减   "+cut[0]+" 天":group?"跟随软件设置":"跟随分组或软件设置");
                amount.setEnabled(custom.isChecked());
            };
            amount.setOnClickListener(v->wheel("扣减天数",cut[0],false,n->{cut[0]=n;update.run();}));
            custom.setOnCheckedChangeListener((v,on)->update.run());update.run();p.addView(amount,MATCH_PARENT,WRAP_CONTENT);
            Spinner scope=group?null:spinner(p,"日期标示方式",new String[]{"生产日＋到期日","保质期＋到期日（已确认 ≥6 个月）","保质期＋到期日（已确认 ≤20 cm²）","适用条件待确认"},row.optInt("scope"));
            Spinner start=group?null:spinner(p,"实物同时标天数时的起算方式",new String[]{"待确认","生产当天为第 1 天","生产次日为第 1 天"},row.optInt("start"));
            CheckBox plain=group?null:check(p,"无前缀，首行生产日、次行到期日",row.optBoolean("plain"));
            CheckBox disabled=group?null:check(p,"停用产品",row.optBoolean("disabled"));
            if(!group&&!row.optString("location").isEmpty())add(p,label("拍摄位置 · "+row.optString("location"),14,MUTED,false),6);
            ScrollView sc=new ScrollView(activity);sc.addView(p);
            AlertDialog dlg=new AlertDialog.Builder(activity).setTitle((slot<0?"新增":"编辑")+(group?"分组":"产品"))
                .setView(sc).setPositiveButton("保存",null).setNegativeButton("取消",null)
                .setNeutralButton(group?null:"保存并选用",null).create();
            dlg.show();
            View.OnClickListener save=v->{
                boolean use=!group&&v==dlg.getButton(-3);
                if(name.getText().toString().trim().isEmpty()){name.setError("请输入名称");return;}
                int g=group?-1:groupChoice.getSelectedItemPosition()-1;
                if(!group&&g>=0&&(products.group(g).optInt("days")==0)!=(days[0]==0)){
                    toast("年、月档案与天数分组不能混用");return;
                }
                if(group&&slot>=0&&days[0]!=row.optInt("days")&&row.optInt("days")==0){
                    toast("年、月组不能直接换算，请单独编辑产品");return;
                }
                if(use&&disabled.isChecked()){toast("请先启用产品");return;}
                Runnable apply=()->{
                    if(commit(root->{
                        JSONArray list=root.getJSONArray(type);int pos=slot<0?list.length():slot;
                        row.put("name",name.getText().toString().trim()).put("days",days[0]).put("cut",custom.isChecked()?cut[0]:-1);
                        if(!group){
                            row.put("spec",spec.getText().toString().trim()).put("group",g).put("start",start.getSelectedItemPosition())
                                .put("scope",scope.getSelectedItemPosition()).put("plain",plain.isChecked()).put("disabled",disabled.isChecked());
                            if(use)root.put("selected",pos);
                            else if(pos==products.selectedIndex()&&disabled.isChecked())root.put("selected",-1);
                        }
                        list.put(pos,row);
                    })){
                        dlg.dismiss();resetProof();
                        if(use||products.selectedIndex()<0)orderPd=null;
                        go(use?0:tab);toast("已保存");
                    }
                };
                if(group&&slot>=0){
                    StringBuilder affected=new StringBuilder();
                    for(int i=0;i<products.size();i++)if(products.at(i).group==slot)affected.append(products.at(i).name).append("\n");
                    confirm("确认更新分组？","以下组员保留各自的自定义扣减\n"+affected,apply);
                }else apply.run();
            };
            dlg.getButton(-1).setOnClickListener(save);
            if(!group)dlg.getButton(-3).setOnClickListener(save);
        }catch(Exception ex){toast("无法编辑档案");}
    }

    private void defaults(int n){
        StringBuilder affected=new StringBuilder();int count=0;
        for(int i=0;i<products.size();i++){
            Products.Entry e=products.at(i);
            if("软件".equals(e.source)&&e.days>0){
                if(e.days<n){toast(e.name+" 的保质期只有 "+e.days+" 天");return;}
                count++;affected.append(e.name).append("\n");
            }
        }
        confirm("默认扣减 "+products.defaultCut()+" → "+n+" 天","影响 "+count+" 项产品。历史记录不变。\n\n"+affected,
            ()->{if(commit(root->root.put("defaultCut",n))){saved=false;render();}});
    }
    private void settings(){
        LinearLayout p=panel();
        p.addView(label("企业喷码规则",17,INK,true));
        add(p,label("产品自定义优先，其次分组，最后使用软件默认。扣减仅用于企业比对。",14,MUTED,false),6);
        add(p,smallButton("默认扣减　"+products.defaultCut()+" 天　›",()->wheel("软件默认扣减",products.defaultCut(),false,this::defaults)),12);
        add(p,smallButton("恢复为 2 天",()->defaults(2)),6);
        LinearLayout opts=panel();
        opts.addView(label("核验偏好",17,INK,true));
        String[] keys={"sound","vibrate","photo"};
        String[] titles={"结果提示音","结果振动","保存照片缩略图到记录"};
        for(int i=0;i<keys.length;i++){
            String key=keys[i];
            check(opts,titles[i],products.option(key)).setOnCheckedChangeListener((b,on)->{if(!commit(x->x.put(key,on)))render();});
        }
        LinearLayout backup=panel();backup.addView(label("本机数据",17,INK,true));
        add(backup,label("同签名覆盖更新可保留本机数据。手动备份包含产品、分组和偏好，历史记录单独保存在本机。卸载前请先备份。",14,MUTED,false),6);
        pair(backup,smallButton("导出设置",()->activity.pick(MainActivity.EXPORT)),smallButton("恢复备份",()->activity.pick(MainActivity.IMPORT)));
        try{add(body,label("食品日期核验   "+activity.getPackageManager().getPackageInfo(activity.getPackageName(),0).versionName+
            "    ·    GB 7718—2025\n离线识别  /  PP-OCRv5  /  ONNX Runtime",13,MUTED,false),18);}catch(Exception ignored){}
    }

    private void records(){
        search();int count=0;
        try(android.database.Cursor c=history.rows(filter,historyPage)){
            while(c.moveToNext()){
                if(++count==31)break;
                long id=c.getLong(0);
                String when=c.getString(1),name=c.getString(2),state=c.getString(3),detail=c.getString(4);
                LinearLayout p=panel();p.addView(label(when+"    ·    "+state,14,"异常".equals(state)?0xffac3426:TEAL,true));
                add(p,label(name+"   ›",16,INK,true),5);
                clickable(p,16,WHITE,()->{
                    LinearLayout detailView=column();pad(detailView,20,12,20,12);
                    detailView.addView(label(when+"\n"+name+"\n"+detail,16,INK,false));
                    Bitmap pic=history.photo(id);
                    if(pic!=null){ImageView image=new ImageView(activity);image.setImageBitmap(pic);detailView.addView(image,MATCH_PARENT,dp(200));}
                    ScrollView sc=new ScrollView(activity);sc.addView(detailView);
                    new AlertDialog.Builder(activity).setTitle(state).setView(sc).setPositiveButton("关闭",null)
                        .setNeutralButton("删除",(d,w)->confirm("删除此记录？","不会删除产品档案",()->{history.remove(id);render();})).show();
                });
            }
        }catch(Exception e){toast("记录读取失败");}
        if(count==0)add(body,label("暂无匹配的核验记录",16,MUTED,false),28);
        if(historyPage>0)add(body,smallButton("上一页",()->{historyPage--;render();}),10);
        if(count>30)add(body,smallButton("下一页",()->{historyPage++;render();}),10);
    }
    private void review(Products.Entry item){
        LinearLayout p=column();pad(p,20,10,20,8);
        CheckBox period=check(p,"已核实包装保质期（允许省略生产日时）",verified);
        CheckBox absent=check(p,"已查看完整包装，确认缺少必填日期",missing);
        EditText printed=input("实物另印保质期天数时填写");
        printed.setInputType(InputType.TYPE_CLASS_NUMBER);
        if(markedDays>0)printed.setText(""+markedDays);p.addView(printed);
        add(p,label("请检查日期位置指引、独立区域、对比度、字高和附着情况。未检查的项目不作结论。",14,MUTED,false),12);
        EditText notes=input("填写实物检查结果（选填）");notes.setText(checks);p.addView(notes);
        ScrollView scroll=new ScrollView(activity);scroll.addView(p);
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle("包装人工复核").setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("保存复核",null).create();
        dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            String s=printed.getText().toString().trim();
            if(!s.isEmpty()&&!s.matches("[1-9][0-9]{0,3}")){printed.setError("请输入 1–9999 天");return;}
            markedDays=s.isEmpty()?0:Integer.parseInt(s);
            verified=period.isChecked();missing=absent.isChecked();checks=notes.getText().toString();saved=false;dlg.dismiss();render();
        });
    }
    private void chooseOrderDate() {
        LocalDate date = orderPd == null ? LocalDate.now() : LocalDate.parse(orderPd);
        DatePickerDialog picker = new DatePickerDialog(activity,
                (view, year, month, day) -> {
                    saved=false;orderPd = LocalDate.of(year, month + 1, day).toString();
                    render();
                }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        picker.setButton(DialogInterface.BUTTON_NEUTRAL, "清除", (dialog, which) -> {
            saved=false;orderPd = null;
            render();
        });
        picker.show();
    }

    private EditText input(String hint) {
        EditText edit = new EditText(activity);
        edit.setHint(hint);
        edit.setTextSize(17);
        edit.setTextColor(INK);
        edit.setHintTextColor(MUTED);
        edit.setSingleLine();
        edit.setSelectAllOnFocus(true);
        edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return edit;
    }

    private View action(Artwork.Kind icon, String text, boolean primary, Runnable run) {
        int tint = primary ? WHITE : TEAL;
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        button.setMinimumHeight(dp(54));
        button.addView(new Artwork(activity, icon, tint), dp(23), dp(23));
        TextView title = label(text, 16, tint, true);
        pad(title, 7, 5, 0, 5);
        button.addView(title);
        clickable(button, 14, primary ? TEAL : MINT, run);
        button.setContentDescription(text);
        button.setEnabled(!processing);
        button.setAlpha(processing ? .48f : 1);
        return button;
    }

    private TextView smallButton(String title, Runnable run) {
        TextView button = label(title, 15, TEAL, true);
        button.setMinimumHeight(dp(48));
        button.setGravity(Gravity.CENTER);
        pad(button, 14, 5, 14, 5);
        clickable(button, 12, MINT, run);
        return button;
    }

    private void clickable(View view, int radius, int bg, Runnable action) {
        int ink = bg == TEAL ? 0x45ffffff : 0x22006958;
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(ink),
                shape(bg, radius), shape(WHITE, radius)));
        view.setFocusable(true);
        view.setOnClickListener(v -> action.run());
    }

    private TextView badge(String title, int bg, int fg) {
        TextView text = label(title, 12, fg, true);
        pad(text, 10, 5, 10, 5);
        text.setBackground(shape(bg, 16));
        return text;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(activity);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private LinearLayout card(int bg) {
        LinearLayout panel = column();
        panel.setBackground(shape(bg, 18));
        return panel;
    }

    private LinearLayout row() {
        LinearLayout v = new LinearLayout(activity);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private void divider(LinearLayout parent) {
        View line = new View(activity);
        line.setBackgroundColor(STROKE);
        parent.addView(line, MATCH_PARENT, Math.max(1, dp(1) / 2));
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = dp(margin);
        parent.addView(child, p);
    }

    private LinearLayout.LayoutParams flex() {
        return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
    }

    private void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(l), dp(t), dp(r), dp(b));
    }

    private int dp(int n) {
        return Math.round(n * activity.getResources().getDisplayMetrics().density);
    }

    private void toast(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
