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
import java.util.*;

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
    private String orderPd, pd, bb, error;
    private Bitmap photo;
    private boolean processing, hasResult, passed, reviewed;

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
        pd=r.pd;bb=r.bb;reading=r;clock=r.time;
        render();
    }

    public void reset(String message) {
        clear();
        error = message;
        render();
    }

    private void clear() {
        processing = hasResult = false;
        pd = bb = error = null;
        photo = null;clock=null;reading=null;resetProof();
    }

    private void render() {
        passed=false;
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
        TextView heading = label(tab==0?"日期核验":tab==2?"核验记录":tabs[tab], 23, INK, true);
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
            hero.addView(new Artwork(activity, Artwork.Kind.CAP, TEAL, product==null?PrintFormat.AUTO:product.format()), dp(94), dp(94));
            TextView caption = label(error == null ? product==null?"拍清包装上的日期区域":"拍清"+(product.row.optString("location").isEmpty()?"包装":product.row.optString("location"))+"上的日期" : error, 17,
                    error == null ? INK : 0xff9a381f, true);
            caption.setGravity(Gravity.CENTER);
            add(hero, caption, 10);
            TextView help = label("GB 7718—2025  ·  一次拍一件，避开反光", 14, MUTED, false);
            help.setGravity(Gravity.CENTER);
            add(hero, help, 6);
            add(body, hero, 14);
        }
        if(!processing){
            TextView live=smallButton("连续识别  ·  免按快门",()->activity.pick(MainActivity.LIVE));
            add(body,live,12);
        }
        View camera = action(Artwork.Kind.CAMERA, passed ? "拍下一件" : hasResult ? "重新拍照" : "拍照识别", true, onCamera);
        View album = action(Artwork.Kind.GALLERY, "相册", false, onAlbum);
        dock.addView(camera, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1.65f));
        LinearLayout.LayoutParams lp = flex();
        lp.setMarginStart(dp(10));
        dock.addView(album, lp);
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private TextView segment(String title,boolean active,Runnable action){
        TextView b=smallButton(title,action);
        pad(b,2,5,2,5);
        clickable(b,12,active?TEAL:MINT,action);
        b.setTextColor(active?WHITE:TEAL);
        b.setEnabled(!processing);
        return b;
    }
    private void segments(String[] names,int active,java.util.function.IntConsumer select){
        LinearLayout line=row();
        for(int i=0;i<names.length;i++){
            final int index=i;
            LinearLayout.LayoutParams lp=flex();
            if(i>0)lp.setMarginStart(dp(6));
            line.addView(segment(names[i],i==active,()->select.accept(index)),lp);
        }
        add(body,line,12);
    }
    private void productsSection(Products.Entry product) {
        int selected=products.selectedIndex(),group=products.selectedGroup();
        int mode=selected>=0?0:products.selectedDays()>0?1:group>=0?2:-1;
        segments(new String[]{"按产品","按保质期","按分组"},mode,i->{
            if(i==1)chooseDays();else browse(i==0?0:!products.grouping().isEmpty()&&products.array("groups").length()==0&&products.array("collections").length()==0?2:1);
        });
        LinearLayout settings=card(WHITE);
        pad(settings,14,6,14,4);
        LinearLayout top=row(), select=column();
        pad(select,2,8,6,10);
        TextView name=label(product==null?"请选择核验规则":product.name,17,TEAL,true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        select.addView(name);
        add(select,label(product==null?"也可拍照后再选择":mode==1?product.source+"扣 "+product.cut+" 天":product.rule(),13,MUTED,false),3);
        if(mode==0&&product!=null)add(select,label("喷码 · "+product.format().label,13,MUTED,false),3);
        clickable(select,8,Color.TRANSPARENT,()->{if(mode==2)browse(1);else if(mode==0)browse(0);else chooseDays();});
        top.addView(select,flex());
        top.addView(smallButton(mode<0?"选天数":mode==1?"调整":"编辑",()->{
            if(mode<0||mode==1)chooseDays();else editor(mode==2?group:selected,mode==2);
        }));
        add(settings,top,0);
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
        PrintFormat expected=product==null?PrintFormat.AUTO:product.format();
        String issue=reading.check(expected);
        Inspection v=new Inspection(pd,bb,issue,days,product==null?products.defaultCut():product.cut,orderPd,scope==1||scope==2,
                verified,missing,markedDays,start,scope==3);
        boolean pass=v.state.equals("核验通过"),fail=v.state.equals("异常");
        passed=pass;
        int tint=pass?TEAL:fail?0xffaa2e27:0xff8b500b;
        LinearLayout summary=card(pass?MINT:fail?0xffffeae7:0xfffff1d9);
        pad(summary,16,14,16,14);
        summary.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        summary.addView(label(v.state,22,tint,true));
        add(summary,label("日期标示　"+v.label,15,tint,false),6);
        add(summary,label("企业喷码　"+v.print,15,tint,true),6);
        add(body,summary,14);
        LinearLayout result=panel();
        boolean optional=scope==1||scope==2;
        dateLine(result,"生产日期",optional&&pd==null?"可省略":pd);
        if(clock!=null||expected.timed()||reading.format.timed()){
            divider(result);dateLine(result,"生产时间",clock);
        }
        if(reading.format==PrintFormat.RG)add(result,label("喷码后缀  RG",14,MUTED,false),4);
        divider(result);dateLine(result,"实印到期日",bb);
        divider(result);dateLine(result,"应印到期日",v.expected==null?"—":v.expected);
        add(result,label(orderPd==null?"未填工单，生产日未核对":"工单生产日  "+orderPd,13,MUTED,false),6);
        add(result,label("只核对已检查项 · "+(checks.isEmpty()?"其他包装项目未核验":checks),13,MUTED,false),4);
        if(markedDays>0)add(result,label("实物保质期 "+markedDays+" 天  ·  "+(start==0?"起算待确认":start==1?"当日起算":"次日起算"),14,MUTED,false),8);
        add(result,smallButton("包装人工复核",()->review(product)),10);
        if(!reviewed && !fail && (pd==null||bb==null||issue!=null)){
            String prompt=optional&&bb!=null?"请核实包装上的保质期后保存复核结果。":"本次未自动保存。请重拍或完成人工复核。";
            add(result,label(prompt,14,WARN,false),8);
        }else if(!saved){
            try{
                String rule=(product==null?"未选核验规则":product.rule()+"\n"+product.mark())+"\n喷码格式 · "+expected.label;
                CheckRecord record=new CheckRecord(rule,pd,clock,bb,
                    v.expected,orderPd,v.label,v.print,markedDays==0?"":markedDays+" 天",checks);
                history.save(product==null?"未选核验规则":product.name,v.state,record.encode(),products.option("photo")?photo:null);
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
    private int tab,catalogTab,markedDays,historyPage,historyState;
    private boolean verified,missing,saved;
    private DateOcr.Reading reading;
    private String clock,filter="",checks="";
    private final String[] tabs={"核验","产品","记录","设置"};

    String order(){return orderPd;}
    void close(){history.close();}
    boolean back(){
        if(tab!=0){go(0);return true;}
        return false;
    }
    void restored(){clear();orderPd=null;go(0);}
    private void go(int i){
        tab=i;filter="";historyPage=0;historyState=0;
        render();
    }
    private void resetProof(){verified=missing=saved=reviewed=false;markedDays=0;checks="";}
    private void confirm(String title,String msg,Runnable run){
        new AlertDialog.Builder(activity).setTitle(title).setMessage(msg).setNegativeButton("取消",null)
            .setPositiveButton("确认",(d,w)->run.run()).show();
    }
    private boolean commit(Products.Mutation edit){
        try{products.change(edit);return true;}
        catch(Exception e){toast("未能保存 · "+e.getMessage());return false;}
    }
    private void browse(int mode){catalogTab=mode;go(1);}
    private void applyRule(Products.Mutation change){
        if(!commit(change))return;
        resetProof();go(0);
    }
    private void select(int index){applyRule(x->Products.productRule(x,index));}
    private void chooseGroup(int id){
        if(products.group(id).optInt("days")==0){toast("年、月组不按天核算，请选择具体产品");return;}
        applyRule(x->Products.groupRule(x,id));
    }
    private void chooseDays(){
        int[] days={products.current()==null||products.current().days==0?35:products.current().days};
        int[] cut={products.selectedDays()>0&&"指定".equals(products.current().source)?products.current().cut:-1};
        LinearLayout p=column();pad(p,18,8,18,8);
        LinearLayout choices=column();p.addView(choices);
        TextView edit=smallButton("",()->{}),deduct=smallButton("",()->{});
        CheckBox follow=check(p,"使用软件默认扣减（"+products.defaultCut()+" 天）",cut[0]<0);
        pair(p,edit,deduct);
        TextView favorite=smallButton("",()->{});
        add(p,favorite,10);
        TextView explanation=label("",14,MUTED,false);add(p,explanation,12);
        Runnable repaint=new Runnable(){
            public void run(){
                choices.removeAllViews();
                LinearLayout r=null;
                int i=0;
                for(int n:products.presets()){
                    if(i%3==0){r=row();add(choices,r,6);}
                    LinearLayout.LayoutParams lp=flex();
                    if(i%3!=0)lp.setMarginStart(dp(5));
                    r.addView(segment(n+" 天",days[0]==n,()->{days[0]=n;run();}),lp);
                    i++;
                }
                while(i++%3!=0)r.addView(new View(activity),flex());
                int c=cut[0]<0?products.defaultCut():cut[0];
                edit.setText("天数  "+days[0]+" 天");
                deduct.setText("扣减  "+c+" 天");
                favorite.setVisibility(View.VISIBLE);
                for(int n:Products.PRESETS)if(n==days[0])favorite.setVisibility(View.GONE);
                favorite.setText(products.presets().contains(days[0])?"移出常用天数":"＋ 添加到常用天数");
                explanation.setText("应印到期日 = 生产日 + "+days[0]+" 天 − "+c+" 天\n只按天数核验，不使用产品专属设置。");
            }
        };
        edit.setOnClickListener(v->wheel("保质期",days[0],true,n->{days[0]=n;repaint.run();}));
        deduct.setOnClickListener(v->wheel("扣减天数",cut[0]<0?products.defaultCut():cut[0],false,n->{
            follow.setChecked(false);cut[0]=n;repaint.run();
        }));
        favorite.setOnClickListener(v->{if(commit(x->Products.toggleExtra(x,days[0])))repaint.run();});
        follow.setOnCheckedChangeListener((v,on)->{cut[0]=on?-1:products.defaultCut();repaint.run();});
        repaint.run();
        ScrollView sc=new ScrollView(activity);sc.addView(p);
        AlertDialog d=new AlertDialog.Builder(activity).setTitle("按保质期核验").setView(sc)
                .setNegativeButton("取消",null).setPositiveButton("选用",null).create();
        d.show();
        d.getButton(-1).setOnClickListener(v->{
            if((cut[0]<0?products.defaultCut():cut[0])>days[0]){toast("扣减不能超过保质期");return;}
            d.dismiss();applyRule(x->Products.dayRule(x,days[0],cut[0]));
        });
    }
    private LinearLayout panel(){
        LinearLayout p=card(WHITE);pad(p,15,12,15,12);add(body,p,12);return p;
    }
    private void pair(LinearLayout into,View one,View two){
        LinearLayout r=row();r.addView(one,flex());
        LinearLayout.LayoutParams lp=flex();lp.setMarginStart(dp(8));r.addView(two,lp);add(into,r,8);
    }
    private void search(){
        LinearLayout row=row();
        EditText input=input(tab==1?"搜索名称、规格或属性":"产品、日期或结论");
        input.setText(filter);input.setTextSize(15);
        row.addView(input,flex());
        Runnable run=()->{filter=input.getText().toString().trim();historyPage=0;render();};
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((v,a,e)->{run.run();return true;});
        row.addView(smallButton("搜索",run));add(body,row,12);
    }
    private void fieldForm(String old,Collection<String> used,java.util.function.BiConsumer<String,List<String>> accept){
        LinearLayout form=column();pad(form,20,10,20,6);
        EditText input=input("例如 品牌、产线、包装材质");
        form.addView(label("属性名称",14,MUTED,true));
        input.setText(old==null?"":old);add(form,input,3);
        add(form,label("预设值（选填，每行一个）",14,MUTED,true),12);
        EditText options=input("例如\n一号线\n二号线");
        options.setSingleLine(false);options.setMinLines(3);options.setMaxLines(6);
        options.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        options.setGravity(Gravity.TOP);
        if(old!=null)options.setText(String.join("\n",products.presetsFor(old)));
        add(form,options,3);
        add(form,label("预设值可在编辑产品和分组时选择。移除预设值不会清空产品上已填的内容。",14,MUTED,false),8);
        ScrollView sc=new ScrollView(activity);sc.addView(form);
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle(old==null?"新增产品属性":"编辑产品属性")
            .setView(sc).setPositiveButton("确定",null).setNegativeButton("取消",null).create();
        dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            String next=input.getText().toString().trim();
            List<String> taken=new ArrayList<>(used);taken.remove(old);
            try{Products.checkField(next,taken);}
            catch(IOException invalid){input.setError(invalid.getMessage());return;}
            List<String> values=new ArrayList<>();
            for(String text:options.getText().toString().split("\n")){
                String val=text.trim();
                if(val.isEmpty())continue;
                if(values.contains(val)){options.setError("预设值重复 · "+val);return;}
                values.add(val);
            }
            dlg.dismiss();accept.accept(next,values);
        });
    }
    private void manageFields(){
        LinearLayout p=column();pad(p,18,6,18,10);
        ScrollView scroll=new ScrollView(activity);scroll.addView(p);
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle("管理属性").setView(scroll)
            .setNegativeButton("完成",null).create();
        Runnable reload=()->{dlg.dismiss();render();manageFields();};
        add(p,smallButton("＋ 新增属性",()->fieldForm(null,products.customFields(),(name,values)->{
            if(commit(x->{Products.editField(x,null,name);Products.saveChoices(x,name,values);}))reload.run();
        })),4);
        List<String> all=products.customFields();all.addAll(Products.BUILT_INS);
        for(String field:all){
            boolean custom=!Products.BUILT_INS.contains(field);
            Map<String,Integer> counts=products.counts(field);
            int filled=0;
            for(int n:counts.values())filled+=n;
            final int count=filled;
            LinearLayout section=column();pad(section,10,10,10,10);
            section.setBackground(shape(PAPER,12));
            LinearLayout heading=row();
            heading.addView(label(field,17,INK,true),flex());
            heading.addView(badge(custom?"自定义":"内置",custom?MINT:WHITE,TEAL));
            section.addView(heading);
            add(section,label(counts.size()+" 种值  ·  "+count+" 项已填  ·  "+(products.size()-count)+" 项未填",13,MUTED,false),4);
            Set<String> presets=new HashSet<>(products.presetsFor(field));
            for(Map.Entry<String,Integer> e:counts.entrySet()){
                LinearLayout line=row();
                line.addView(label(Products.displayValue(field,e.getKey()),15,INK,false),flex());
                line.addView(label((presets.contains(e.getKey())?"预设  ":"")+e.getValue()+" 项",13,TEAL,false));
                add(section,line,6);
            }
            if(custom){
                TextView edit=smallButton("编辑属性",()->fieldForm(field,products.customFields(),(name,values)->{
                    if(commit(x->{Products.editField(x,field,name);Products.saveChoices(x,name,values);}))reload.run();
                }));
                TextView remove=smallButton("删除",()->confirm("删除属性「"+field+"」？",
                    "将清除 "+count+" 项产品的该属性值和预设值。已用作分组条件时，请先在对应分组中移除此条件。",()->{
                        if(commit(x->Products.editField(x,field,null)))reload.run();
                    }));
                remove.setTextColor(0xffaa2e27);
                pair(section,edit,remove);
            }
            add(p,section,12);
        }
        dlg.show();
    }
    private void attributeInput(LinearLayout p,Map<String,EditText> inputs,String field,String value,Collection<String> presets){
        add(p,label(field,14,MUTED,true),8);
        AutoCompleteTextView input=new AutoCompleteTextView(activity);
        input.setSingleLine();input.setHint("填写"+field+"（选填）");input.setTextSize(16);
        input.setText(value,false);input.setThreshold(1);
        Set<String> options=new LinkedHashSet<>(presets);
        for(int i=0;i<products.size();i++){
            String text=products.value(products.at(i),field);
            if(!text.isEmpty())options.add(text);
        }
        if(!options.isEmpty()){
            input.setAdapter(new ArrayAdapter<>(activity,android.R.layout.simple_dropdown_item_1line,new ArrayList<>(options)));
            input.setOnClickListener(v->input.showDropDown());
        }
        inputs.put(field,input);
        add(p,input,0);
    }
    private void attributeForm(LinearLayout p,Products.Entry entry,Map<String,EditText> inputs,Map<String,List<String>> added){
        LinearLayout header=row();
        header.addView(label("自定义属性",15,INK,true),flex());
        LinearLayout fields=column();
        header.addView(smallButton("＋ 新增属性",()->fieldForm(null,inputs.keySet(),(name,values)->{
            added.put(name,values);
            attributeInput(fields,inputs,name,"",values);
            inputs.get(name).requestFocus();
        })));
        add(p,header,10);add(p,fields,0);
        for(String field:products.customFields())
            attributeInput(fields,inputs,field,entry==null?"":products.value(entry,field),products.presetsFor(field));
    }
    private void configureAuto(){
        List<String> fields=products.allFields(),selected=products.grouping();
        boolean[] on=new boolean[fields.size()];
        for(int i=0;i<on.length;i++)on[i]=selected.contains(fields.get(i));
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle("选择自动分组属性")
            .setMultiChoiceItems(fields.toArray(new String[0]),on,(d,i,b)->on[i]=b)
            .setPositiveButton("应用",null).setNegativeButton("取消",null)
            .setNeutralButton(selected.isEmpty()?null:"关闭自动分组",(d,w)->{
                if(commit(root->Products.setGrouping(root,Collections.emptyList())))render();
            }).create();
        dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            List<String> chosen=new ArrayList<>();
            for(int i=0;i<on.length;i++)if(on[i])chosen.add(fields.get(i));
            if(chosen.isEmpty()){toast("请至少选择一个属性");return;}
            if(commit(root->Products.setGrouping(root,chosen))){dlg.dismiss();render();}
        });
    }
    private void autoGroups(){
        List<String> chosen=products.grouping();
        pair(body,smallButton(chosen.isEmpty()?"选择分组属性":"修改分组属性",this::configureAuto),
            smallButton("管理属性",this::manageFields));
        add(body,label(chosen.isEmpty()?"选择一项或多项产品属性，按相同的值自动归类。":"当前条件 · "+String.join("、",chosen),14,MUTED,false),10);
        if(!products.customFields().isEmpty()&&!chosen.isEmpty())
            add(body,label("缺少属性值的产品标记为未填。仅展示已启用产品。",13,MUTED,false),4);
        List<Integer> order=ProductOrder.sorted(products);
        for(Map.Entry<String,List<Integer>> bucket:products.buckets(chosen).entrySet()){
            LinearLayout p=panel();
            List<Integer> list=bucket.getValue();
            list.sort(Comparator.comparingInt(order::indexOf));
            p.addView(label(bucket.getKey(),17,INK,true));
            ruleButtons(p,bucket.getKey(),list);
        }
    }
    private void ruleButtons(LinearLayout p,String title,List<Integer> list){
        java.util.Map<String,Products.Entry> rules=products.variants(list);
        String[] titles=new String[list.size()];
        for(int i=0;i<list.size();i++){
            Products.Entry item=products.at(list.get(i));
            titles[i]=item.name+"\n"+item.rule();
        }
        boolean noDays=list.stream().anyMatch(i->products.at(i).days==0);
        boolean single=rules.size()==1&&!noDays;
        String[] options=rules.keySet().toArray(new String[0]);
        if(!single||!title.equals(options[0]))add(p,label(single?"核验规则 · "+options[0]:rules.size()+" 种按天规则"+(noDays?" · 含年/月产品":""),
                13,MUTED,false),5);
        Runnable members=()->new AlertDialog.Builder(activity).setTitle("按产品核验")
                .setItems(titles,(d,i)->select(list.get(i))).setNegativeButton("取消",null).show();
        TextView view=smallButton("产品 "+list.size()+" 项",members);
        if(rules.isEmpty()){add(p,view,8);return;}
        java.util.function.IntConsumer use=i->{
            Products.Entry e=rules.get(options[i]);
            applyRule(x->Products.dayRule(x,e.days,e.cut));
        };
        Runnable choose=()->{
            if(single)use.accept(0);
            else new AlertDialog.Builder(activity).setTitle("选择保质期和扣减")
                    .setItems(options,(d,i)->use.accept(i)).setNegativeButton("取消",null).show();
        };
        clickable(p,16,WHITE,choose);
        pair(p,view,smallButton(single?"按此核验":"选择规则",choose));
    }

    private void filterValues(Products.FilterGroup draft,String field,Runnable refresh){
        Map<String,Integer> counts=products.counts(field);
        int missing=products.size();
        for(int n:counts.values())missing-=n;
        if(missing>0)counts.put("",missing);
        Set<String> selected=draft.criteria.getOrDefault(field,Collections.emptySet());
        for(String value:selected)counts.putIfAbsent(value,0);
        List<String> values=new ArrayList<>(counts.keySet());
        String[] names=new String[values.size()];
        boolean[] checked=new boolean[values.size()];
        for(int i=0;i<values.size();i++){
            String value=values.get(i);
            names[i]=Products.displayValue(field,value)+"  ·  "+counts.get(value)+" 项";
            checked[i]=selected.contains(value);
        }
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle("选择"+field+"的值")
            .setMultiChoiceItems(names,checked,(d,i,b)->checked[i]=b)
            .setNegativeButton("取消",null).setNeutralButton("移除条件",(d,w)->{
                draft.criteria.remove(field);refresh.run();
            }).setPositiveButton("确定",null).create();
        dlg.show();
        dlg.getButton(-1).setOnClickListener(v->{
            Set<String> chosen=new LinkedHashSet<>();
            for(int i=0;i<checked.length;i++)if(checked[i])chosen.add(values.get(i));
            if(chosen.isEmpty())draft.criteria.remove(field);else draft.criteria.put(field,chosen);
            dlg.dismiss();refresh.run();
        });
    }
    private void overrideMembers(Products.FilterGroup draft,List<Integer> order,Runnable refresh){
        List<Integer> ids=new ArrayList<>();
        for(int i:order)if(!products.at(i).row.optBoolean("disabled"))ids.add(i);
        ids.sort(Comparator.comparingInt(i->draft.contains(products,i)?0:1));
        if(ids.isEmpty()){toast("没有启用的产品");return;}
        boolean[] checked=new boolean[ids.size()];
        String[] names=new String[ids.size()];
        for(int j=0;j<ids.size();j++){
            int i=ids.get(j);
            Products.Entry e=products.at(i);
            checked[j]=draft.contains(products,i);
            String status=draft.exclude.contains(i)?"手动排除":draft.include.contains(i)?"手动加入":
                    draft.matches(products,i)?"符合条件":"未匹配";
            names[j]=e.name+"\n"+status+" · "+e.rule();
        }
        new AlertDialog.Builder(activity).setTitle("勾选加入，取消勾选移出")
            .setMultiChoiceItems(names,checked,(d,i,b)->checked[i]=b)
            .setNegativeButton("取消",null).setPositiveButton("完成",(d,w)->{
                for(int j=0;j<ids.size();j++){
                    int i=ids.get(j);
                    if(draft.contains(products,i)!=checked[j])draft.mark(products,i,checked[j]);
                }
                refresh.run();
            }).show();
    }
    private void filterEditor(int slot){
        Products.FilterGroup draft=new Products.FilterGroup(products.array("collections").optJSONObject(slot));
        List<Integer> order=ProductOrder.sorted(products);
        LinearLayout form=column();pad(form,16,6,16,12);
        EditText name=input("分组名称");name.setText(draft.name);form.addView(name);
        add(form,label("选择属性和值",16,INK,true),12);
        add(form,label("同一属性选中任一值即可，不同属性需同时满足。留空可手动选成员。",13,MUTED,false),4);
        LinearLayout filters=column();add(form,filters,4);
        TextView summary=label("",14,TEAL,true);add(form,summary,8);
        LinearLayout actions=column();add(form,actions,4);
        Runnable refresh=new Runnable(){
            public void run(){
                filters.removeAllViews();actions.removeAllViews();
                List<String> fields=products.customFields();fields.addAll(Products.BUILT_INS);
                for(String field:fields){
                    boolean on=draft.criteria.containsKey(field);
                    LinearLayout line=row();line.setMinimumHeight(dp(46));
                    CheckBox box=new CheckBox(activity);box.setChecked(on);box.setClickable(false);box.setFocusable(false);
                    line.addView(box);
                    LinearLayout info=column();
                    info.addView(label(field,15,on?TEAL:INK,on));
                    if(on){
                        List<String> vals=new ArrayList<>();
                        for(String v:draft.criteria.get(field))vals.add(Products.displayValue(field,v));
                        info.addView(label(String.join("、",vals),13,TEAL,false));
                    }
                    line.addView(info,flex());
                    line.addView(label(on?"改值  ›":"选值  ›",14,TEAL,false));
                    clickable(line,10,on?MINT:WHITE,()->filterValues(draft,field,this));
                    box.setOnClickListener(v->{
                        box.setChecked(on);
                        if(on){draft.criteria.remove(field);run();}
                        else filterValues(draft,field,this);
                    });
                    add(filters,line,2);
                }
                int matched=0;
                for(int i:order)if(!products.at(i).row.optBoolean("disabled")&&draft.matches(products,i))matched++;
                int total=draft.members(products,order).size();
                summary.setText("自动匹配 "+matched+" 项  ·  最终 "+total+" 项\n手动加入 "+draft.include.size()+" 项  ·  排除 "+draft.exclude.size()+" 项");
                add(actions,smallButton("查看并勾选成员（"+total+"）",()->overrideMembers(draft,order,this)),4);
                if(!draft.include.isEmpty()||!draft.exclude.isEmpty())
                    add(actions,smallButton("清除手动调整",()->{draft.include.clear();draft.exclude.clear();run();}),6);
            }
        };
        refresh.run();
        add(form,label("保存后自动更新，仅归类启用中的产品。手动排除会保留，产品的保质期与扣减不变。",13,MUTED,false),8);
        ScrollView sc=new ScrollView(activity);sc.addView(form);
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle(slot<0?"新增分组":"编辑分组").setView(sc)
            .setNegativeButton("取消",null).setPositiveButton("保存",null)
            .setNeutralButton("选成员",null).create();
        dlg.show();
        dlg.getButton(-3).setOnClickListener(v->overrideMembers(draft,order,refresh));
        dlg.getButton(-1).setOnClickListener(v->{
            draft.name=name.getText().toString().trim();
            if(draft.name.isEmpty()){name.setError("请输入分组名称");return;}
            if(commit(root->draft.save(root,slot))){dlg.dismiss();render();toast("分组已保存");}
        });
    }
    private void savedGroups(){
        List<Integer> order=ProductOrder.sorted(products);
        JSONArray list=products.array("collections");
        for(int i=0;i<list.length();i++){
            final int slot=i;
            Products.FilterGroup group=new Products.FilterGroup(list.optJSONObject(i));
            List<Integer> ids=group.members(products,order);
            LinearLayout p=panel();
            p.addView(label(group.name,17,INK,true));
            add(p,label(group.summary(),14,MUTED,false),4);
            if(ids.isEmpty())add(p,label("暂无匹配产品",14,MUTED,false),6);
            else ruleButtons(p,group.name,ids);
            pair(p,smallButton("编辑分组",()->filterEditor(slot)),smallButton("删除分组",()->confirm(
                "删除「"+group.name+"」？","只删除此分组，产品和核验规则均保留。",()->{
                    if(commit(x->x.getJSONArray("collections").remove(slot)))render();
                })));
        }
    }

    private void productList(){
        pair(body,smallButton("＋ 新增产品",()->editor(-1,false)),smallButton("管理属性",this::manageFields));
        search();
        List<Integer> visible=new ArrayList<>();
        String query=filter.toLowerCase(Locale.ROOT);
        for(int i:ProductOrder.sorted(products)){
            Products.Entry item=products.at(i);
            JSONObject group=products.group(item.group);
            String searchable=item.name+" "+products.details(item)+" "+item.row.optString("location")+" "+item.period
                +" "+(group==null?"":group.optString("name"));
            if(searchable.toLowerCase(Locale.ROOT).contains(query))visible.add(i);
        }
        add(body,label(visible.isEmpty()?"暂无匹配项":visible.size()+" 项产品  ·  名称首字母 A–Z",13,MUTED,false),12);
        if(visible.isEmpty())return;
        LinearLayout p=panel();pad(p,12,2,10,2);
        for(int i:visible){
            Products.Entry item=products.at(i);
            if(p.getChildCount()!=0)divider(p);
            LinearLayout r=row(),desc=column();pad(desc,1,12,5,12);
            boolean active=!item.row.optBoolean("disabled");
            desc.addView(label((!active?"已停用 · ":i==products.selectedIndex()?"✓ ":"")+item.name,16,active?INK:MUTED,true));
            add(desc,label(item.rule(),13,MUTED,false),4);
            String details=products.details(item);
            if(!details.isEmpty()){
                TextView summary=label(details,13,MUTED,false);
                summary.setMaxLines(2);summary.setEllipsize(TextUtils.TruncateAt.END);
                add(desc,summary,4);
            }
            if(active)clickable(desc,10,WHITE,()->select(i));
            r.addView(desc,flex());r.addView(smallButton("编辑",()->editor(i,false)));
            add(p,r,0);
        }
    }
    private void catalog(){
        if(products.loadFailed()){add(body,label("档案读取失败，原文件已保留。请在设置中恢复备份。",16,INK,true),18);return;}
        segments(new String[]{"产品列表","我的分组","自动分组"},catalogTab,this::browse);
        if(catalogTab==0){productList();return;}
        if(catalogTab==2){autoGroups();return;}
        add(body,smallButton("＋ 新增分组",()->filterEditor(-1)),10);
        add(body,label("按属性和值自动归类，也可手动增减成员。",14,MUTED,false),8);
        savedGroups();
        add(body,label("共享核验规则",16,INK,true),18);
        add(body,label("需要让多个产品使用相同的保质期时，可单独创建规则组。",13,MUTED,false),4);
        add(body,smallButton("＋ 新增规则组",()->editor(-1,true)),8);
        for(int g=0;g<products.array("groups").length();g++){
            JSONObject group=products.group(g);
            String name=group.optString("name");
            final int id=g;
            LinearLayout p=panel();
            int n=group.optInt("days"),c=group.optInt("cut",-1),members=0;
            for(int j=0;j<products.size();j++)if(products.at(j).group==id)members++;
            LinearLayout top=row(),info=column();
            info.addView(label((id==products.selectedGroup()?"✓ ":"")+name,17,TEAL,true));
            add(info,label((n==0?"不折算天数":n+" 天 · 扣 "+(c<0?products.defaultCut():c)+" 天")+" · "+members+" 项",13,MUTED,false),5);
            top.addView(info,flex());
            if(n>0){
                clickable(p,16,WHITE,()->chooseGroup(id));
                top.addView(smallButton("选用",()->chooseGroup(id)));
            }
            p.addView(top);
            LinearLayout tools=row();
            tools.addView(segment("编辑",false,()->editor(id,true)),flex());
            tools.addView(segment("选成员",false,()->move(id)),flex());
            tools.addView(segment("解散",false,()->removeGroup(id)),flex());
            add(p,tools,10);
        }
    }

    private void markByField(AlertDialog members,List<Integer> ids,boolean[] marked){
        List<String> fields=products.allFields();
        new AlertDialog.Builder(activity).setTitle("按属性追加勾选")
            .setItems(fields.toArray(new String[0]),(d,position)->{
                String field=fields.get(position);
                Map<String,List<Integer>> choices=new LinkedHashMap<>();
                for(int j=0;j<ids.size();j++){
                    String value=products.value(products.at(ids.get(j)),field);
                    if(!value.isEmpty())choices.computeIfAbsent(value,k->new ArrayList<>()).add(j);
                }
                if(choices.isEmpty()){toast("尚未填写此属性");return;}
                List<String> values=new ArrayList<>(choices.keySet());
                String[] labels=new String[values.size()];
                for(int j=0;j<labels.length;j++)labels[j]=Products.displayValue(field,values.get(j))+"  ·  "+choices.get(values.get(j)).size()+" 项";
                boolean[] checked=new boolean[labels.length];
                new AlertDialog.Builder(activity).setTitle("选择"+field)
                    .setMultiChoiceItems(labels,checked,(a,i,b)->checked[i]=b)
                    .setNegativeButton("取消",null).setPositiveButton("追加勾选",(a,w)->{
                        for(int k=0;k<checked.length;k++)if(checked[k])
                            for(int j:choices.get(values.get(k))){
                                marked[ids.get(j)]=true;
                                members.getListView().setItemChecked(j,true);
                            }
                    }).show();
            }).setNegativeButton("取消",null).show();
    }
    private void move(int group){
        if(products.group(group).optInt("days")==0){toast("年、月档案保留原期限");return;}
        boolean[] marked=new boolean[products.size()];
        java.util.List<Integer> ids=new java.util.ArrayList<>();
        java.util.List<String> names=new java.util.ArrayList<>();
        for(int i:ProductOrder.sorted(products)){
            Products.Entry e=products.at(i);
            if(e.days==0)continue;
            marked[i]=e.group==group;
            ids.add(i);
            String details=products.details(e);
            names.add(e.name+"\n"+e.rule()+(details.isEmpty()?"":"\n"+details));
        }
        if(ids.isEmpty()){toast("请先添加按天设置的产品");return;}
        boolean[] initial=new boolean[ids.size()];
        for(int i=0;i<initial.length;i++)initial[i]=marked[ids.get(i)];
        AlertDialog members=new AlertDialog.Builder(activity).setTitle("选择成员 · "+products.group(group).optString("name"))
            .setMultiChoiceItems(names.toArray(new String[0]),initial,(d,i,b)->marked[ids.get(i)]=b)
            .setNeutralButton("按属性勾选",null).setNegativeButton("取消",null).setPositiveButton("下一步",(d,w)->{
                StringBuilder changes=new StringBuilder();
                for(int i:ids){
                    Products.Entry e=products.at(i);
                    if(marked[i]!=(e.group==group))
                        changes.append(marked[i]?"移入  ":"移出  ").append(e.name).append("\n");
                }
                if(changes.length()==0){toast("成员未变动");return;}
                confirm("确认更改成员？","移入后使用组内 "+products.group(group).optInt("days")+" 天规则，保留产品自定义扣减。移出后保留当前生效天数和扣减。\n\n"+changes,()->{
                    if(commit(root->products.updateMembers(root,group,marked))){resetProof();render();}
                });
            }).show();
        members.getButton(-3).setOnClickListener(v->markByField(members,ids,marked));
    }
    private void removeGroup(int id){
        confirm("解散分组？","保留产品，并将本组当前生效的规则转为各产品的独立规则。",()->{
            if(commit(root->products.dissolve(root,id))){resetProof();render();}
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

    private RadioButton radio(RadioGroup parent,String title){
        RadioButton b=new RadioButton(activity);
        b.setId(View.generateViewId());
        b.setText(title);b.setTextColor(INK);b.setTextSize(15);
        b.setButtonTintList(ColorStateList.valueOf(TEAL));
        b.setMinHeight(dp(46));pad(b,4,5,0,5);
        parent.addView(b,MATCH_PARENT,WRAP_CONTENT);
        return b;
    }

    private java.util.function.IntSupplier dateMark(LinearLayout p,int scope){
        add(p,label("包装上印了什么？",17,INK,true),20);
        add(p,label("日期标示方式 · GB 7718—2025 第 4.7 条",13,MUTED,false),4);
        RadioGroup marks=new RadioGroup(activity);
        RadioButton normal=radio(marks,Products.DATE_MARKS[0]+"（常用）");
        RadioButton alternate=radio(marks,Products.DATE_MARKS[1]);
        add(p,marks,4);
        TextView hint=label("",14,TEAL,false);add(p,hint,4);
        LinearLayout detail=card(PAPER);pad(detail,10,10,10,10);
        detail.addView(label("省略生产日期的依据（满足一项即可）",14,INK,true));
        RadioGroup reasons=new RadioGroup(activity);
        RadioButton longer=radio(reasons,Products.LONG_LIFE);
        RadioButton smaller=radio(reasons,Products.SMALL_PACK);
        RadioButton pending=radio(reasons,"暂不确定，留待复核");
        detail.addView(reasons);
        add(detail,label("请按整个包装判断，不能只量瓶盖。\n6 个月不能直接换算成 180 天。",13,MUTED,false),4);
        add(p,detail,8);
        reasons.check((scope==1?longer:scope==2?smaller:pending).getId());
        marks.setOnCheckedChangeListener((g,id)->{
            boolean common=id==normal.getId();
            detail.setVisibility(common?View.GONE:View.VISIBLE);
            hint.setText(common?"示例　生产日期 2027-04-01\n　　　保质期到期日 2027-05-04"
                :"示例　保质期 6 个月\n　　　保质期到期日 2027-10-01");
        });
        marks.check((scope==0?normal:alternate).getId());
        return ()->normal.isChecked()?0:longer.isChecked()?1:smaller.isChecked()?2:3;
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
            EditText location=input("喷码位置（选填）");
            if(!group){p.addView(spec);location.setText(row.optString("location"));p.addView(location);}
            Map<String,EditText> inputs=new LinkedHashMap<>();
            Map<String,List<String>> added=new LinkedHashMap<>();
            if(!group)attributeForm(p,slot<0?null:products.at(slot),inputs,added);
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
            java.util.function.IntSupplier scope=group?null:dateMark(p,row.optInt("scope"));
            Spinner start=group?null:spinner(p,"实物同时标天数时的起算方式",Products.STARTS,row.optInt("start"));
            Spinner format=group?null:spinner(p,"喷码格式",PrintFormat.labels(),slot<0?0:products.at(slot).format().ordinal());
            if(!group)add(p,label("三行请拍全首行生产日期、中间时间和末行到期日。无前缀时按实物行序选择。",13,MUTED,false),4);
            CheckBox disabled=group?null:check(p,"停用产品",row.optBoolean("disabled"));

            ScrollView sc=new ScrollView(activity);sc.addView(p);
            AlertDialog dlg=new AlertDialog.Builder(activity).setTitle((slot<0?"新增":"编辑")+(group?"规则组":"产品"))
                .setView(sc).setPositiveButton("保存",null).setNegativeButton("取消",null)
                .setNeutralButton("保存并选用",null).create();
            dlg.show();
            View.OnClickListener save=v->{
                boolean use=v==dlg.getButton(-3);
                if(name.getText().toString().trim().isEmpty()){name.setError("请输入名称");return;}
                int g=group?-1:groupChoice.getSelectedItemPosition()-1;
                if(!group&&g>=0&&(products.group(g).optInt("days")==0)!=(days[0]==0)){
                    toast("年、月档案与天数分组不能混用");return;
                }
                if(group&&slot>=0&&days[0]!=row.optInt("days")&&row.optInt("days")==0){
                    toast("年、月组不能直接换算，请单独编辑产品");return;
                }
                if(use&&group&&days[0]==0){toast("年、月组不能按天选用");return;}
                if(use&&!group&&disabled.isChecked()){toast("请先启用产品");return;}
                Runnable apply=()->{
                    if(commit(root->{
                        JSONArray list=root.getJSONArray(type);int pos=slot<0?list.length():slot;
                        row.put("name",name.getText().toString().trim()).put("days",days[0]).put("cut",custom.isChecked()?cut[0]:-1);
                        if(!group){
                            Map<String,String> values=new LinkedHashMap<>();
                            for(Map.Entry<String,EditText> field:inputs.entrySet())
                                values.put(field.getKey(),field.getValue().getText().toString());
                            Products.saveValues(root,row,values);
                            for(String field:added.keySet())Products.saveChoices(root,field,added.get(field));
                            row.put("location",location.getText().toString().trim()).put("spec",spec.getText().toString().trim()).put("group",g).put("start",start.getSelectedItemPosition())
                                .put("scope",scope.getAsInt()).put("format",PrintFormat.values()[format.getSelectedItemPosition()].name()).put("plain",PrintFormat.values()[format.getSelectedItemPosition()].legacyPlain()).put("disabled",disabled.isChecked());
                            if(use)Products.productRule(root,pos);
                            else if(pos==products.selectedIndex()&&disabled.isChecked())root.put("selected",-1);
                        }
                        list.put(pos,row);
                        if(group&&use)Products.groupRule(root,pos);
                    })){
                        dlg.dismiss();resetProof();
                        if(use&&!hasResult)orderPd=null;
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
            dlg.getButton(-3).setOnClickListener(save);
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
    void openCheck(){go(0);}
    private void settings(){
        LinearLayout guide=row();
        pad(guide,15,14,12,14);
        clickable(guide,16,TEAL,activity::openManual);
        guide.addView(new Artwork(activity,Artwork.Kind.BOOK,WHITE),dp(30),dp(30));
        LinearLayout caption=column();pad(caption,12,0,6,0);
        caption.addView(label("使用手册",18,WHITE,true));
        add(caption,label("新手图解 · 拍照、核验与复核",14,MINT,false),3);
        guide.addView(caption,flex());
        guide.addView(new Artwork(activity,Artwork.Kind.ARROW,WHITE),dp(22),dp(22));
        add(body,guide,14);
        LinearLayout p=panel();
        p.addView(label("企业喷码规则",17,INK,true));
        add(p,label("产品自定义优先，其次分组，最后使用软件默认。扣减仅用于企业比对。",14,MUTED,false),6);
        add(p,smallButton("默认扣减　"+products.defaultCut()+" 天　›",()->wheel("软件默认扣减",products.defaultCut(),false,this::defaults)),12);
        add(p,smallButton("恢复为 2 天",()->defaults(2)),6);
        LinearLayout opts=panel();
        opts.addView(label("核验偏好",17,INK,true));
        check(opts,"拍照后直接核验",products.option("quickCapture")).setOnCheckedChangeListener((b,on)->{
            if(!commit(x->x.put("quickCapture",on)))render();
        });
        add(opts,label("开启后，按一次快门就开始核验。关闭后使用系统相机，可先确认照片。",14,MUTED,false),2);
        divider(opts);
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

    private static final int BAD=0xffac3426,WARN=0xff935000;
    private int statusColor(String s){return "异常".equals(s)?BAD:"核验通过".equals(s)?TEAL:WARN;}
    private int statusFill(String s){return "异常".equals(s)?0xffffebe8:"核验通过".equals(s)?MINT:0xfffff1d9;}
    private LinearLayout.LayoutParams weight(float w){return new LinearLayout.LayoutParams(0,WRAP_CONTENT,w);}
    private TextView compact(String text,int size,int color,boolean bold,int gravity){
        TextView t=label(text,size,color,bold);
        t.setGravity(gravity);
        t.setMaxLines(1);
        t.setAutoSizeTextTypeUniformWithConfiguration(10,size,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        return t;
    }
    private void historyFilters(int[] counts){
        String[] labels={"全部","异常","待复核","通过"};
        LinearLayout line=row();
        for(int i=0;i<labels.length;i++){
            final int key=i;
            boolean active=historyState==i;
            int ink=i==0?TEAL:statusColor(History.STATES[i]);
            LinearLayout box=column();
            box.setGravity(Gravity.CENTER);
            box.addView(compact(String.valueOf(counts[i]),18,active?WHITE:ink,true,Gravity.CENTER),MATCH_PARENT,dp(24));
            box.addView(compact(labels[i],12,active?WHITE:MUTED,true,Gravity.CENTER),MATCH_PARENT,dp(18));
            pad(box,3,6,3,6);
            clickable(box,12,active?ink:WHITE,()->{historyState=key;historyPage=0;render();});
            box.setSelected(active);
            box.setContentDescription(labels[i]+" "+counts[i]+" 条");
            LinearLayout.LayoutParams lp=flex();if(i>0)lp.setMarginStart(dp(6));line.addView(box,lp);
        }
        add(body,line,12);
    }
    private void historyColumns(LinearLayout into,View left,View middle,View right){
        into.addView(left,weight(39));into.addView(middle,weight(39));into.addView(right,weight(22));
    }
    private void historyDate(LinearLayout into,String title,String date,boolean highlight){
        LinearLayout line=row();
        TextView key=label(title,12,MUTED,false);
        pad(key,0,0,4,0);line.addView(key);
        line.addView(compact(date.isEmpty()?"—":date,13,highlight?BAD:INK,highlight,Gravity.START|Gravity.CENTER_VERTICAL),
            new LinearLayout.LayoutParams(0,dp(21),1));
        into.addView(line,MATCH_PARENT,WRAP_CONTENT);
    }
    private void historyRow(LinearLayout table,long id,String stamp,String name,String state,String raw){
        CheckRecord item=CheckRecord.read(raw);
        LinearLayout line=row(),info=column(),dates=column(),result=column();
        pad(line,9,10,7,10);
        pad(info,0,0,7,0);
        TextView product=label(name,15,INK,true);product.setMaxLines(2);product.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(product);
        String when=stamp.length()>=16?stamp.substring(0,16):stamp;
        add(info,compact(when,12,MUTED,false,Gravity.START),5);
        if(item!=null){
            historyDate(dates,"生产",item.production,false);
            historyDate(dates,"实印",item.expiry,CheckRecord.different(CheckRecord.delta(item.expiry,item.expected)));
            historyDate(dates,"应印",item.expected,false);
        }else dates.addView(label("查看原记录",13,MUTED,false));
        result.setGravity(Gravity.CENTER);
        int ink=statusColor(state);
        TextView mark=compact("核验通过".equals(state)?"通过":state,14,ink,true,Gravity.CENTER);
        mark.setBackground(shape(statusFill(state),8));pad(mark,3,3,3,3);
        result.addView(mark,MATCH_PARENT,dp(29));
        if(item!=null){
            TextView reason=compact(item.summary(state),12,ink,false,Gravity.CENTER);
            add(result,reason,4);
        }
        historyColumns(line,info,dates,result);
        clickable(line,8,WHITE,()->recordDialog(id,stamp,name,state,item,raw));
        table.addView(line,MATCH_PARENT,WRAP_CONTENT);
    }
    private void compareRow(LinearLayout parent,String key,String a,String b,boolean header,boolean delta){
        LinearLayout line=row();line.setMinimumHeight(dp(38));
        if(header)line.setBackgroundColor(MINT);
        pad(line,6,5,6,5);
        line.addView(compact(key,13,header?TEAL:MUTED,true,Gravity.START),weight(22));
        for(String value:new String[]{a,b}){
            int ink=header?TEAL:delta?(CheckRecord.different(value)?BAD:"一致".equals(value)?TEAL:MUTED):INK;
            line.addView(compact(value.isEmpty()?"—":value,14,ink,header||delta,Gravity.CENTER),weight(39));
        }
        add(parent,line,0);
    }
    private void fact(LinearLayout parent,String title,String text){
        if(text==null||text.isEmpty())return;
        LinearLayout line=row();line.setGravity(Gravity.TOP);pad(line,6,9,6,9);
        line.addView(label(title,14,MUTED,false),weight(30));
        line.addView(label(text,14,INK,false),weight(70));
        divider(parent);add(parent,line,0);
    }
    private void recordDialog(long id,String stamp,String name,String state,CheckRecord rec,String raw){
        LinearLayout view=column();pad(view,16,10,16,8);
        LinearLayout top=row();
        top.addView(label(name,18,INK,true),flex());
        top.addView(badge(state,statusFill(state),statusColor(state)));
        view.addView(top);
        add(view,label("核验时间  "+stamp,13,MUTED,false),4);
        if(rec==null)add(view,label(raw==null?"无明细":raw,15,INK,false),14);
        else{
            LinearLayout comparison=column();add(view,comparison,14);
            compareRow(comparison,"项目","生产日期","到期日",true,false);
            compareRow(comparison,"实印",rec.production,rec.expiry,false,false);
            divider(comparison);
            compareRow(comparison,"对照",rec.order.isEmpty()?"未填工单":rec.order,rec.expected,false,false);
            divider(comparison);
            compareRow(comparison,"偏差",CheckRecord.delta(rec.production,rec.order),CheckRecord.delta(rec.expiry,rec.expected),false,true);
            fact(view,"核验规则",rec.rule);
            fact(view,"生产时间",rec.time);
            fact(view,"日期标示",rec.label.equals("日期齐全，日历及先后顺序正常")?"日期齐全，顺序正常":rec.label);
            fact(view,"企业喷码",rec.print);
            fact(view,"实物期限",rec.period);
            fact(view,"复核备注",rec.notes);
        }
        Bitmap pic=history.photo(id);
        if(pic!=null){
            ImageView image=new ImageView(activity);image.setImageBitmap(pic);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            view.addView(image,MATCH_PARENT,dp(160));
        }
        ScrollView sc=new ScrollView(activity);sc.addView(view);
        AlertDialog dlg=new AlertDialog.Builder(activity).setTitle("核验明细").setView(sc).setPositiveButton("关闭",null)
            .setNeutralButton("删除记录",(d,w)->confirm("删除此记录？","产品档案和其他记录不受影响。",()->{
                try{history.remove(id);render();}catch(Exception ex){toast("删除失败，请重试");}
            })).show();
        dlg.getButton(-3).setTextColor(BAD);
    }
    private void records(){
        search();
        try{
            int[] counts=history.counts(filter);
            historyFilters(counts);
            int total=counts[historyState],pages=(total+History.PAGE_SIZE-1)/History.PAGE_SIZE;
            if(total==0){
                add(body,label(filter.isEmpty()&&historyState==0?"暂无核验记录":"没有符合条件的记录",16,MUTED,false),24);return;
            }
            historyPage=Math.min(historyPage,pages-1);
            LinearLayout table=card(WHITE);table.setClipToOutline(true);
            LinearLayout header=row();header.setBackgroundColor(0xffdfede9);pad(header,9,10,7,10);
            historyColumns(header,compact("产品 / 核验时间",13,TEAL,true,Gravity.START),
                compact("日期对照",13,TEAL,true,Gravity.START),compact("结论",13,TEAL,true,Gravity.CENTER));
            table.addView(header,MATCH_PARENT,WRAP_CONTENT);
            try(android.database.Cursor c=history.rows(filter,historyPage,historyState)){
                while(c.moveToNext()){
                    if(c.getPosition()>0)divider(table);
                    historyRow(table,c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4));
                }
            }
            add(body,table,12);
            if(pages>1){
                LinearLayout pager=row();
                TextView prev=smallButton("上一页",()->{historyPage--;render();});
                TextView next=smallButton("下一页",()->{historyPage++;render();});
                prev.setEnabled(historyPage>0);next.setEnabled(historyPage+1<pages);
                if(!prev.isEnabled())prev.setAlpha(.4f);
                if(!next.isEnabled())next.setAlpha(.4f);
                pager.addView(prev);pager.addView(compact((historyPage+1)+" / "+pages,14,MUTED,false,Gravity.CENTER),flex());
                pager.addView(next);add(body,pager,10);
            }
        }catch(Exception e){android.util.Log.e("DateCheck","History query failed",e);toast("记录读取失败");}
    }
    private void review(Products.Entry item){
        LinearLayout p=column();pad(p,20,10,20,8);
        int scope=item==null?0:item.row.optInt("scope");
        boolean allowed=scope==1||scope==2;
        add(p,label(item==null?Products.DATE_MARKS[0]:item.mark(),15,TEAL,true),4);
        CheckBox period=allowed?check(p,"已在实物包装上核实保质期",verified):null;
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
            reviewed=true;verified=period!=null&&period.isChecked();missing=absent.isChecked();checks=notes.getText().toString();saved=false;dlg.dismiss();render();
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
