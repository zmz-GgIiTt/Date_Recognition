package cn.datecheck.app;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Diagrams in a shared 320 x 148 coordinate system. Examples use fictional product names. */
final class ManualFigure extends View {
    private static final int GREEN=0xff006958,INK=0xff163b35, JADE=0xff379880,
            EDGE=0xff98cbbb, PALE=0xffcceadd, WHITE=Color.WHITE, RED=0xffb3392f, ROSE=0xffffe8df;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final ManualPage page;

    ManualFigure(Context context,ManualPage page){
        super(context);
        this.page=page;
        setContentDescription(page.description);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    @Override protected void onMeasure(int w,int h){
        int width=MeasureSpec.getSize(w);
        setMeasuredDimension(width,resolveSize(Math.round(width*148/320f),h));
    }
    private void fill(int color){p.setStyle(Paint.Style.FILL);p.setColor(color);}
    private void box(Canvas c,float x,float y,float w,float h,float r,int color){
        fill(color);c.drawRoundRect(x,y,x+w,y+h,r,r,p);
    }
    private void dot(Canvas c,float x,float y,float r,int color){
        fill(color);c.drawCircle(x,y,r,p);
    }
    private void line(Canvas c,float x,float y,float xx,float yy,int color,float width){
        p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);c.drawLine(x,y,xx,yy,p);
    }
    private void type(Canvas c,String label,float x,float y,float size,int color){
        fill(color);p.setTextSize(size);p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        c.drawText(label,x,y-(p.ascent()+p.descent())/2,p);
    }
    private void card(Canvas c,float x,float y,float w,float h){
        box(c,x,y+3,w,h,11,PALE);box(c,x,y,w,h,11,WHITE);
    }
    private void arrow(Canvas c,float x,float y){
        line(c,x-7,y,x+6,y,GREEN,2);
        line(c,x+1,y-5,x+6,y,GREEN,2);line(c,x+1,y+5,x+6,y,GREEN,2);
    }
    private void frame(Canvas c,float x,float y,float w,float h,int color){
        for(int i:new int[]{-1,1})for(int j:new int[]{-1,1}){
            float a=x+i*w/2,b=y+j*h/2;
            line(c,a,b,a-10*i,b,color,2);line(c,a,b,a,b-10*j,color,2);
        }
    }
    private void cap(Canvas c,float x,float y,float radius){
        dot(c,x,y+4,radius,EDGE);dot(c,x,y,radius,WHITE);
        c.save();
        for(int i=0;i<60;i++){
            line(c,x,y-radius+2,x,y-radius+radius*.09f,EDGE,1);
            c.rotate(6,x,y);
        }
        c.restore();
        if(radius>40){
            type(c,"PD 20261221",x,y-radius*.19f,radius*.22f,INK);
            type(c,"BB 20270124",x,y+radius*.19f,radius*.22f,INK);
        }else{
            for(int j:new int[]{-1,1})for(int i=0;i<10;i++)dot(c,x+(i-4.5f)*3.5f,y+4*j,1,INK);
        }
    }
    @Override protected void onDraw(Canvas c){
        super.onDraw(c);
        c.save();c.scale(getWidth()/320f,getHeight()/148f);
        switch(page){
            case INTRO:
                dot(c,81,73,71,PALE);
                cap(c,81,71,64);
                frame(c,81,71,112,50,JADE);
                for(int i=0;i<2;i++){
                    int y=59+24*i,t=40+62*i;
                    dot(c,139,y,3,GREEN);
                    line(c,139,y,153,y,GREEN,1.5f);line(c,153,y,169,t,GREEN,1.5f);
                    line(c,169,t,179,t,GREEN,1.5f);
                    card(c,179,t-25,130,50);
                    type(c,i==0?"生产日期":"实印到期日",244,t-10,13,GREEN);
                    type(c,i==0?"2026-12-21":"2027-01-24",244,t+10,15,INK);
                }
                break;
            case PHOTO:
                cap(c,81,60,49);
                frame(c,81,60,118,68,GREEN);
                line(c,160,17,160,132,EDGE,1);
                box(c,202,68,77,41,9,EDGE);
                box(c,191,23,99,71,13,EDGE);
                box(c,191,20,99,70,13,WHITE);
                for(int x=198;x<286;x+=5)line(c,x,27,x,36,EDGE,2);
                type(c,"PD 20261221",241,52,12,INK);type(c,"BB 20270124",241,71,12,INK);
                frame(c,241,61,116,56,GREEN);
                type(c,"顶面 · 正对瓶盖",81,128,13,GREEN);
                type(c,"侧面 · 镜头平齐",241,128,13,GREEN);
                break;
            case RESULT:
                card(c,14,11,292,123);
                type(c,"示例    保质期 35 天    扣 2 天",124,32,13,GREEN);
                box(c,220,19,74,26,13,ROSE);type(c,"晚 1 天",257,32,13,RED);
                line(c,28,51,292,51,PALE,1);
                type(c,"实印到期日",84,75,13,INK);type(c,"应印到期日",236,75,13,INK);
                box(c,24,91,120,31,8,ROSE);box(c,176,91,120,31,8,PALE);
                type(c,"2027-01-24",84,106,16,RED);type(c,"2027-01-23",236,106,16,GREEN);
                type(c,"≠",160,106,20,RED);
                break;
            case LIVE:
                for(int i=0;i<3;i++){
                    int x=55+105*i;
                    box(c,x-43,15,86,82,13,INK);frame(c,x,56,65,53,0xff8af1c9);
                    if(i==1)cap(c,x,55,31);
                    if(i==2)type(c,"1 秒",x,56,15,WHITE);
                    if(i<2)arrow(c,x+52,56);
                    type(c,new String[]{"空框启动","放入一瓶","移开留空"}[i],x,119,14,GREEN);
                }
                break;
            case RULE:
                card(c,13,10,294,125);
                type(c,"保质期（天）",112,30,14,INK);
                type(c,"扣减（天）",254,30,14,INK);
                box(c,23,63,176,27,7,PALE);box(c,222,63,60,27,7,ROSE);
                for(int i=0;i<5;i++){
                    int x=i==4?252:45+44*i;
                    int n=new int[]{0,0,3,5,2}[i];
                    type(c,""+((n+9)%10),x,52,13,0xff89a29c);
                    type(c,""+n,x,76,20,i==4?RED:GREEN);
                    type(c,""+((n+1)%10),x,101,13,0xff89a29c);
                }
                line(c,209,76,217,76,INK,2);
                type(c,"2026-12-21   ＋   33 天   ＝   2027-01-23",160,120,13,INK);
                break;
            case LABEL:
                for(int i=0;i<2;i++){
                    int x=82+156*i;
                    card(c,x-71,13,142,119);
                    box(c,x-59,23,118,24,8,i==0?GREEN:0xffffe6b8);
                    type(c,i==0?"常用":"需确认条件",x,35,13,i==0?WHITE:0xff83510c);
                    type(c,i==0?"生产日期":"保质期",x,62,12,GREEN);
                    type(c,i==0?"2026-12-21":"6 个月",x,79,14,INK);
                    line(c,x-48,91,x+48,91,PALE,1);
                    type(c,"保质期到期日",x,103,12,GREEN);
                    type(c,"2027-01-24",x,120,14,INK);
                }
                break;
            case GROUP:
                card(c,12,15,132,114);
                type(c,"分组条件",78,35,14,INK);
                box(c,23,52,110,27,8,PALE);type(c,"产线 · 一线",78,65,13,GREEN);
                box(c,23,89,110,27,8,PALE);type(c,"保质期 · 35 天",78,102,13,GREEN);
                arrow(c,160,72);
                card(c,176,15,132,114);
                type(c,"匹配的产品",242,35,14,INK);
                for(int i=0;i<2;i++){
                    int y=65+37*i;
                    box(c,197,y-9,16,20,4,i==0?0xff8cd4b8:0xfff4b766);
                    box(c,200,y-14,10,6,2,GREEN);
                    type(c,i==0?"产品甲":"产品乙",252,y,14,INK);
                }
                break;
            case RECORD:
                card(c,12,12,296,120);
                for(int i=0;i<4;i++){
                    int x=52+72*i;
                    box(c,x-31,22,62,26,9,i==1?GREEN:0xffeff6f4);
                    type(c,new String[]{"全部","异常","待复核","通过"}[i],x,35,13,i==1?WHITE:GREEN);
                }
                type(c,"产品",54,64,12,GREEN);type(c,"日期对照",157,64,12,GREEN);
                type(c,"结论",266,64,12,GREEN);
                line(c,24,76,296,76,PALE,1);
                type(c,"产品甲",54,100,14,INK);
                type(c,"实印  2027-01-24",157,92,13,RED);
                type(c,"应印  2027-01-23",157,113,13,INK);
                box(c,234,88,64,26,9,ROSE);type(c,"晚 1 天",266,101,13,RED);
                break;
        }
        c.restore();
    }
}
