package cn.datecheck.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import static android.view.ViewGroup.LayoutParams.*;

/** Read-only guide with an index and direct return to the verification screen. */
public final class ManualActivity extends Activity {
    private static final int INK=0xff123630, TEAL=0xff006958, MINT=0xffdef3eb,
            TEXT=0xff405e58, WHITE=Color.WHITE;
    private final ManualPage[] pages=ManualPage.values();
    private LinearLayout body,progress;
    private ScrollView scroll;
    private TextView previous,next;
    private int index;

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        getWindow().setStatusBarColor(WHITE);
        getWindow().setNavigationBarColor(WHITE);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout root=layout(false);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(WHITE);
        LinearLayout header=layout(true);
        header.setPadding(dp(8),dp(3),dp(8),dp(3));
        TextView back=button("‹ 设置",false);
        back.setContentDescription("返回设置");
        back.setOnClickListener(v->finish());
        header.addView(back);
        TextView title=text("使用手册",18,INK,true);
        title.setGravity(Gravity.CENTER);
        header.addView(title,weight(1));
        TextView menu=button("目录",false);
        menu.setOnClickListener(v->showIndex());
        header.addView(menu);
        root.addView(header,MATCH_PARENT,WRAP_CONTENT);
        progress=layout(true);
        progress.setPadding(dp(16),dp(2),dp(16),dp(2));
        root.addView(progress,MATCH_PARENT,WRAP_CONTENT);
        scroll=new ScrollView(this);
        body=layout(false);
        scroll.addView(body,MATCH_PARENT,WRAP_CONTENT);
        scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
            int side=Math.max(dp(18),(r-l-dp(500))/2);
            body.setPadding(side,dp(15),side,dp(20));
        });
        root.addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        LinearLayout footer=layout(true);
        footer.setElevation(dp(6));footer.setBackgroundColor(WHITE);
        footer.setPadding(dp(18),dp(10),dp(18),dp(10));
        previous=button("",false);next=button("",true);
        previous.setOnClickListener(v->{if(index==0)verify();else show(index-1);});
        next.setOnClickListener(v->{if(index==pages.length-1)verify();else show(index+1);});
        footer.addView(previous,weight(1));footer.addView(next,weight(1.4f));
        root.addView(footer,MATCH_PARENT,WRAP_CONTENT);
        setContentView(root);
        show(state==null?0:state.getInt("page"));
        if(state!=null)scroll.post(()->scroll.scrollTo(0,state.getInt("offset")));
    }
    @Override protected void onSaveInstanceState(Bundle out){
        out.putInt("page",index);out.putInt("offset",scroll.getScrollY());
        super.onSaveInstanceState(out);
    }
    private void verify(){setResult(RESULT_OK);finish();}
    private void showIndex(){
        String[] names=new String[pages.length];
        for(int i=0;i<names.length;i++)names[i]=(i+1)+"    "+pages[i].title;
        new AlertDialog.Builder(this).setTitle("使用手册目录")
                .setSingleChoiceItems(names,index,(d,i)->{d.dismiss();show(i);})
                .setNegativeButton("关闭",null).show();
    }
    private void show(int page){
        index=page;
        ManualPage entry=pages[index];
        progress.removeAllViews();body.removeAllViews();
        for(int i=0;i<pages.length;i++){
            View part=new View(this);
            part.setBackground(round(i<=index?TEAL:0xffe0ece9,2));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(4),1);
            lp.setMargins(dp(2),0,dp(2),0);
            progress.addView(part,lp);
        }
        LinearLayout heading=layout(true);
        TextView title=text(entry.title,21,INK,true);
        title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        heading.addView(title,weight(1));
        heading.addView(text((index+1)+" / "+pages.length,14,TEAL,true));
        body.addView(heading,MATCH_PARENT,WRAP_CONTENT);
        ManualFigure figure=new ManualFigure(this,entry);
        figure.setBackground(round(0xffe8f5f0,18));
        append(body,figure,12);
        for(int i=0;i<entry.steps.length;i++){
            LinearLayout line=layout(true);line.setGravity(Gravity.TOP);
            TextView number=text(""+(i+1),14,TEAL,true);
            number.setGravity(Gravity.CENTER);number.setBackground(round(MINT,20));
            number.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int diameter=Math.max(dp(26),Math.round(number.getTextSize()*1.7f));
            line.addView(number,diameter,diameter);
            LinearLayout copy=layout(false);
            copy.setPadding(dp(11),0,0,0);
            copy.addView(text(entry.headings[i],16,INK,true));
            TextView step=text(entry.steps[i],15,TEXT,false);
            step.setLineSpacing(dp(2),1f);
            append(copy,step,3);line.addView(copy,weight(1));
            append(body,line,13);
        }
        TextView tip=text(entry.tip,14,0xff755322,false);
        tip.setLineSpacing(dp(2),1f);
        tip.setBackground(round(0xfffff5df,12));
        tip.setPadding(dp(13),dp(11),dp(13),dp(11));
        append(body,tip,13);
        previous.setText(index==0?"去核验":"‹ 上一页");
        next.setText(index==pages.length-1?"去核验":"下一页  ›");
        scroll.scrollTo(0,0);
    }

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout layout(boolean row){
        LinearLayout box=new LinearLayout(this);
        box.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    private LinearLayout.LayoutParams weight(float weight){
        return new LinearLayout.LayoutParams(0,WRAP_CONTENT,weight);
    }
    private void append(LinearLayout parent,View child,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        lp.topMargin=dp(top);parent.addView(child,lp);
    }
    private GradientDrawable round(int color,int radius){
        GradientDrawable bg=new GradientDrawable();
        bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;
    }
    private TextView text(String value,int size,int color,boolean bold){
        TextView v=new TextView(this);
        v.setText(value);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
        return v;
    }
    private TextView button(String label,boolean primary){
        TextView v=text(label,16,primary?WHITE:TEAL,true);
        v.setMinHeight(dp(48));v.setMinWidth(dp(74));v.setGravity(Gravity.CENTER);
        v.setPadding(dp(6),dp(4),dp(6),dp(4));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3043b09a),
                round(primary?TEAL:WHITE,14),null));
        v.setFocusable(true);return v;
    }
}
