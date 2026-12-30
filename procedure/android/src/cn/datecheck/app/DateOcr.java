package cn.datecheck.app;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.regex.*;

/** Mobile PP-OCR pipeline. Only image pixels enter the recognition stage. */
public final class DateOcr implements AutoCloseable {
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession detector, reader;
    private final List<String> alphabet = new ArrayList<>();
    private static final Pattern CODE = Pattern.compile("(?:(?:PD|BB|P|E):)?[0-9]{8}(?:(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?|[/;|][0-9]{8})?");
    private static final Pattern CLOCK=Pattern.compile("(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?");
    private static final int[] CHANNEL = {0,8,16}; // BGR, from ARGB pixels
    private static final float[] MEAN = {.485f,.456f,.406f};
    private static final float[] STD = {.229f,.224f,.225f};

    public DateOcr(byte[] det, byte[] rec, InputStream chars) throws Exception {
        alphabet.add("");
        try (BufferedReader br = new BufferedReader(new InputStreamReader(chars, "UTF-8"))) {
            for (String line; (line=br.readLine())!=null;) alphabet.add(line);
        }
        try (OrtSession.SessionOptions opt = new OrtSession.SessionOptions()) {
            opt.setIntraOpNumThreads(3);
            opt.setInterOpNumThreads(1);
            opt.setMemoryPatternOptimization(false);
            opt.setCPUArenaAllocator(false);
            detector = env.createSession(det, opt);
            try {
                reader = env.createSession(rec, opt);
            } catch (Exception ex) {
                detector.close();
                throw ex;
            }
        }
    }

    public void close() throws OrtException {
        try { detector.close(); } finally { reader.close(); }
    }

    static final class Reading {
        String pd, bb, issue, time;
        boolean missingMiddle;
        PrintFormat format=PrintFormat.AUTO;
        boolean readable(){return complete()||pd!=null&&format.single();}
        String check(PrintFormat expected){
            if(issue==null&&missingMiddle)return "日期之间可能还有一行时间，请拍清中间一行后复核";
            return issue!=null?issue:expected.review(format,time);
        }
        int previewMode;
        boolean complete() {return pd != null && bb != null;}
        int count() {return (pd == null ? 0 : 1) + (bb == null ? 0 : 1);}
        Reading conflict() {
            pd = bb = time = null;format=PrintFormat.AUTO;
            issue = "发现多组或不一致的喷码，请只拍一个瓶盖并重试";
            return this;
        }
    }

    private static final class Output {
        final FloatBuffer data;
        final long[] shape;
        Output(OnnxTensor tensor) {
            data = tensor.getFloatBuffer();
            shape = tensor.getInfo().getShape();
        }
    }

    private Output infer(OrtSession model, float[] input, int n, int h, int w) throws OrtException {
        try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), new long[]{n,3,h,w});
             OrtSession.Result result = model.run(Collections.singletonMap(model.getInputNames().iterator().next(),x))) {
            return new Output((OnnxTensor)result.get(0));
        }
    }

    private static final class Photo {
        final int[] px;
        final int w,h,stride;
        final boolean rotated;
        Photo(int[] p,int width,int height,boolean turn) {
            px=p; stride=width; w=turn?height:width; h=turn?width:height; rotated=turn;
        }
        int pixel(int x,int y) {
            return rotated?px[x*stride+stride-1-y]:px[y*stride+x];
        }
        int sample(double x,double y) {
            x=Math.max(0,Math.min(w-1,x)); y=Math.max(0,Math.min(h-1,y));
            int x0=(int)x,y0=(int)y,x1=Math.min(x0+1,w-1),y1=Math.min(y0+1,h-1);
            int a=pixel(x0,y0),b=pixel(x1,y0),c=pixel(x0,y1),d=pixel(x1,y1);
            double fx=x-x0,fy=y-y0;
            int out=0;
            for (int bit:CHANNEL) {
                double top=((a>>bit)&255)*(1-fx)+((b>>bit)&255)*fx;
                double bottom=((c>>bit)&255)*(1-fx)+((d>>bit)&255)*fx;
                out|=(int)(top*(1-fy)+bottom*fy+0.5)<<bit;
            }
            return out;
        }
    }

    private static final class Box {
        double x,y,w,h,u,v,score;
        boolean reverse;
        boolean aligned(Box b){
            // A nearly vertical axis can flip sign between rows. Compare the
            // actual reading directions after decoding each line.
            double dot=u*b.u+v*b.v;
            return (reverse==b.reverse?dot:-dot)>.90;
        }
        boolean adjacent(Box b) {
            double dx=x-b.x,dy=y-b.y,across=Math.abs(dx*v-dy*u);
            return aligned(b) && b.w>.55*w && b.w<1.8*w
                    && Math.abs(dx*u+dy*v)<.55*w && across>.32*h && across<3*h;
        }
    }

    private List<Box> detect(Photo im,int limit) throws OrtException {
        double scale=(double)limit/Math.max(im.w,im.h);
        int w=32*Math.max(1,(int)Math.round(im.w*scale/32));
        int h=32*Math.max(1,(int)Math.round(im.h*scale/32));
        float[] input=new float[3*w*h];
        for (int i=0;i<h;i++) {
            double y=(i+.5)*im.h/h-.5;
            for (int j=0;j<w;j++) {
                int rgb=im.sample((j+.5)*im.w/w-.5,y);
                for(int k=0;k<3;k++)
                    input[k*w*h+i*w+j]=(((rgb>>CHANNEL[k])&255)/255f-MEAN[k])/STD[k];
            }
        }
        Output result=infer(detector,input,1,h,w);
        int last=result.shape.length-1;
        return components(result.data,(int)result.shape[last],(int)result.shape[last-1],im);
    }

    // Connected DB heatmap regions. Fit the long axis from the second moments
    // and project the component onto it to recover rotated line crops.
    private List<Box> components(FloatBuffer map,int w,int h,Photo im) {
        List<Box> boxes=new ArrayList<>();
        int[] queue=new int[w*h];
        boolean[] seen=new boolean[w*h];
        for (int at=0;at<w*h;at++) {
            if (seen[at] || map.get(at)<.30f) continue;
            seen[at]=true; queue[0]=at;
            int n=1;
            double sx=0,sy=0,xx=0,xy=0,yy=0,score=0;
            for (int i=0;i<n;i++) {
                int p=queue[i],x=p%w,y=p/w;
                sx+=x; sy+=y; xx+=x*x; xy+=x*y; yy+=y*y; score+=map.get(p);
                for(int ny=Math.max(y-1,0);ny<=Math.min(h-1,y+1);ny++) {
                    for(int nx=Math.max(x-1,0);nx<=Math.min(w-1,x+1);nx++) {
                        int q=ny*w+nx;
                        if (!seen[q] && map.get(q)>=.30f) {
                            seen[q]=true;
                            queue[n++]=q;
                        }
                    }
                }
            }
            if(n<40 || score/n<.52) continue;
            double angle=.5*Math.atan2(2*(xy-sx*sy/n),xx-yy+(sy*sy-sx*sx)/n);
            double u=Math.cos(angle),v=Math.sin(angle);
            double lo=Double.MAX_VALUE,hi=-lo,bot=lo,top=-lo;
            for(int i=0;i<n;i++) {
                int x=queue[i]%w,y=queue[i]/w;
                double a=x*u+y*v,b=y*u-x*v;
                lo=Math.min(lo,a); hi=Math.max(hi,a); bot=Math.min(bot,b); top=Math.max(top,b);
            }
            double width=hi-lo,height=top-bot;
            if(width<15 || height<3) continue;
            double pad=1.5*width*height/(width+height);
            double ratio=(width+pad)/(height+pad);
            if (ratio<2.9 || ratio>20) continue;
            Box box=new Box();
            double dx=(double)im.w/w,dy=(double)im.h/h;
            box.x=((hi+lo)*u-(top+bot)*v)*dx*.5;
            box.y=((hi+lo)*v+(top+bot)*u)*dy*.5;
            double norm=Math.hypot(u*dx,v*dy);
            box.w=(width+pad)*norm;
            box.h=(height+pad)*Math.hypot(u*dy,v*dx);
            box.u=u*dx/norm; box.v=v*dy/norm;
            box.score=score/n;
            boxes.add(box);
        }
        boxes.sort((a,b)->Double.compare(b.score,a.score));
        return boxes;
    }

    private static int percentile(int[] histogram,int rank) {
        for(int i=0;i<256;i++) if ((rank-=histogram[i])<=0) return i;
        return 255;
    }
    private static int gray(int color) {
        return (77*((color>>16)&255)+150*((color>>8)&255)+29*(color&255))>>8;
    }

    private String read(Photo im,Box box) throws OrtException {
        int width=Math.min(960,(int)Math.round(48*box.w/box.h));
        int stride=Math.max(width,320),plane=stride*48;
        int[] pixels=new int[width*48],hist=new int[256];
        for(int i=0;i<48;i++) for(int j=0;j<width;j++) {
            double a=(j+.5-width*.5)*box.w/width,b=(i+.5-24)*box.h/48;
            int color=im.sample(box.x+a*box.u-b*box.v,box.y+a*box.v+b*box.u);
            pixels[i*width+j]=color;
            hist[gray(color)]++;
        }
        int low=percentile(hist,pixels.length*2/100);
        int delta=Math.max(1,percentile(hist,pixels.length*95/100)-low);
        float[] data=new float[2*3*plane];
        for(int i=0;i<48;i++) for(int j=0;j<width;j++) {
            int rgb=pixels[i*width+j];
            float enhanced=Math.min(1,Math.max(-1,2f*(gray(rgb)-low)/delta-1));
            for(int k=0;k<3;k++) {
                int p=k*plane+i*stride+j;
                data[p]=((rgb>>CHANNEL[k])&255)/127.5f-1;
                data[3*plane+p]=enhanced;
            }
        }
        String forward=decodeLines(data,stride);
        // A recognized prefix establishes the direction. Unlabelled numbers still
        // need a reverse check to avoid accepting an upside-down date or clock.
        if(forward!=null&&Character.isLetter(forward.charAt(0))){
            box.reverse=false;
            return forward;
        }
        for(int k=0;k<6;k++)for(int i=0;i<24;i++)for(int j=0;j<width;j++){
            int p=k*plane+i*stride+j,q=k*plane+(47-i)*stride+width-1-j;
            float value=data[p];data[p]=data[q];data[q]=value;
        }
        String reverse=decodeLines(data,stride);
        if(forward!=null&&reverse!=null&&!forward.equals(reverse))return "CONFLICT";
        box.reverse=reverse!=null;
        return reverse!=null?reverse:forward;
    }

    private String decodeLines(float[] data,int stride)throws OrtException{
        Output output=infer(reader,data,2,48,stride);
        int steps=(int)output.shape[1],classes=(int)output.shape[2];
        if(classes!=alphabet.size()) throw new IllegalStateException("Unexpected character dictionary");
        String matched=null;
        for(int row=0;row<2;row++) {
            StringBuilder line=new StringBuilder();
            int prev=0,count=0;
            float score=0,min=1;
            for(int t=0;t<steps;t++) {
                int base=(row*steps+t)*classes,best=0;
                float high=output.data.get(base);
                for(int k=1;k<classes;k++) {
                    float prob=output.data.get(base+k);
                    if(prob>high) {best=k;high=prob;}
                }
                if(best!=0 && best!=prev) {
                    line.append(alphabet.get(best));
                    score+=high; min=Math.min(min,high); count++;
                }
                prev=best;
            }
            String text=line.toString().trim().replaceFirst("^([0-9]{8})\\s+([0-9]{8})$","$1/$2")
                .replaceAll("\\s+","").toUpperCase(Locale.ROOT).replace('：',':');
            text=text.replaceAll("(?<=[0-9]{4})[-./](?=[0-9]{2}[-./][0-9]{2})","")
                    .replaceAll("(?<=[0-9]{6})[-./](?=[0-9]{2}(?:$|[/;|]))","");
            if(count==0||score/count<.90||min<.60)continue;
            // A lost dot in a faint colon may leave a period. Never alter the date digits.
            if(text.matches("(PD|BB)[.。][0-9]{8}"))text=text.substring(0,2)+":"+text.substring(3);
            if(text.matches("(PD|BB)[0-9]{8}"))text=text.substring(0,2)+":"+text.substring(2);
            if(text.startsWith("~"))continue;
            // A faint clock may lose its separators. Only use it between two dates.
            if(text.matches("[0-9]{2}[:.]?[0-9]{2}[:.]?[0-9]{2}")&&!CLOCK.matcher(text).matches()){
                String digits=text.replaceAll("[:.]","");
                String candidate=digits.substring(0,2)+":"+digits.substring(2,4)+":"+digits.substring(4);
                if(CLOCK.matcher(candidate).matches())text="~"+candidate;
            }
            if(!CLOCK.matcher(text).matches()&&!(text.startsWith("~")&&CLOCK.matcher(text.substring(1)).matches())&&!text.matches("[0-9]{8}RG")&&
               (!CODE.matcher(text).matches() || (text.contains(":")&&!Character.isDigit(text.charAt(0))&&!text.matches("(?:P|E|PD|BB):[0-9]{8}"))))continue;
            if(matched!=null&&!matched.equals(text)){
                if(!matched.replace("~","").equals(text.replace("~","")))return "CONFLICT";
                text=text.replace("~","");
            }
            matched=text;
        }
        return matched;
    }


    private static double below(Box first,Box other){
        return ((other.y-first.y)*first.u-(other.x-first.x)*first.v)*(first.reverse?-1:1);
    }
    private static boolean clockFits(Box first,Box clock,Box last){
        if(first==null||!first.aligned(clock))return false;
        double d=below(first,clock),offset=(clock.x-first.x)*first.u+(clock.y-first.y)*first.v;
        return Math.abs(offset)<.50*first.w&&d>.25*first.h&&d<2.1*first.h&&
               (last==null||below(first,last)>d+.25*first.h);
    }
    private Reading scan(Photo im,int limit,boolean wide) throws OrtException {
        Reading r=new Reading();
        List<Box> boxes=detect(im,limit);
        if(boxes.size()>12) return r.conflict();
        Box pd=null,bb=null,clock=null;
        String stamp=null;
        String family=null;
        ArrayList<Box> bare=new ArrayList<>();
        ArrayList<String> nums=new ArrayList<>();
        for(Box b:boxes) {
            String text=read(im,b);
            if(wide && b.w/b.h>4) {
                double old=b.w;
                b.w*=1.12;
                boolean originalDirection=b.reverse;
                String extra=read(im,b);
                if(text!=null)b.reverse=originalDirection;
                b.w=old;
                if(text==null) text=extra;
                else if(extra!=null&&!extra.equals(text)){
                    if(!extra.replace("~","").equals(text.replace("~","")))return r.conflict();
                    text=text.replace("~","");
                }
            }
            if(text==null)continue;
            if(text.equals("CONFLICT"))return r.conflict();
            if(text.startsWith("~")||CLOCK.matcher(text).matches()){
                if(clock!=null)return r.conflict();
                clock=b;stamp=text;continue;
            }
            if(text.endsWith("RG")){
                if(family!=null)return r.conflict();
                family="rg";r.pd=text.substring(0,8);r.format=PrintFormat.RG;continue;
            }
            if(text.matches("[0-9]{8}")){
                bare.add(b); nums.add(text);
                continue;
            }
            if(text.matches("[0-9]{8}[/;|][0-9]{8}")){
                if(family!=null)return r.conflict();
                family="same";r.format=PrintFormat.PAIR;
                r.pd=text.substring(0,8); r.bb=text.substring(9);
                continue;
            }
            boolean timed=Character.isDigit(text.charAt(0));
            String type=timed?"side":text.charAt(1)==':'?"short":"long";
            if(family!=null&&!family.equals(type))return r.conflict();
            family=type;
            r.format=timed?PrintFormat.STAMP:type.equals("short")?PrintFormat.PE:PrintFormat.PD2;
            if(timed||text.startsWith("P")){
                if(pd!=null)return r.conflict();
                pd=b; r.pd=timed?text.substring(0,8):text.substring(text.indexOf(':')+1);
                if(timed)r.time=text.substring(8);
            } else {
                if(bb!=null)return r.conflict();
                bb=b;r.bb=text.substring(text.indexOf(':')+1);
            }
        }
        if("side".equals(family)) {
            if(bare.size()>1||clock!=null)return r.conflict();
            if(bare.size()==1){
                bb=bare.get(0);r.format=PrintFormat.SIDE;
                double dx=bb.x-pd.x,dy=bb.y-pd.y,sign=pd.reverse?-1:1;
                double offset=(dx*pd.u+dy*pd.v)*sign+(pd.w-bb.w)/2;
                double gap=(dy*pd.u-dx*pd.v)*sign;
                if(Math.abs(offset)>.25*pd.w || gap<.4*pd.h || gap>1.95*pd.h || bb.w>.95*pd.w)return r.conflict();
                r.bb=nums.get(0);
            }
        } else if(family==null && bare.size()==1) {
            pd=bare.get(0);r.pd=nums.get(0);r.format=PrintFormat.DATE;
        } else if(family==null && bare.size()==2) {
            r.format=PrintFormat.PLAIN2;
            pd=bare.get(0);bb=bare.get(1);
            boolean firstAbove=((bb.y-pd.y)*pd.u-(bb.x-pd.x)*pd.v)*(pd.reverse?-1:1)>0;
            r.pd=nums.get(firstAbove?0:1);r.bb=nums.get(firstAbove?1:0);
            if(!firstAbove){Box swap=pd;pd=bb;bb=swap;}
        } else if(!bare.isEmpty())return r.conflict();
        if(pd!=null&&bb!=null&&!pd.adjacent(bb))return r.conflict();
        // The detector sometimes skips the narrow time row between two long
        // date lines. Sample the gap itself, never infer a time from the dates.
        // Vertical text can produce inflated box heights. Compare the separation
        // with line length too, before accepting a pair as a two-line code.
        if(pd!=null&&bb!=null&&(r.format==PrintFormat.PD2||r.format==PrintFormat.PLAIN2)){
            double gap=below(pd,bb);
            r.missingMiddle=r.format==PrintFormat.PD2
                    ?gap>.10*(pd.w+bb.w)&&gap>.52*(pd.h+bb.h)
                    :gap>.75*(pd.h+bb.h);
        }
        if(r.missingMiddle&&clock==null){
            Box middle=new Box();
            middle.x=(pd.x+bb.x)*.5;middle.y=(pd.y+bb.y)*.5;
            middle.u=pd.u;middle.v=pd.v;
            middle.w=(pd.w+bb.w)*(r.format==PrintFormat.PD2?.36:.46);
            middle.h=below(pd,bb)*.52;
            String candidate=read(im,middle);
            if("CONFLICT".equals(candidate))return r.conflict();
            if(candidate!=null&&(candidate.startsWith("~")||CLOCK.matcher(candidate).matches())){
                clock=middle;stamp=candidate;
            }
        }
        if(clock!=null&&pd!=null&&clockFits(pd,clock,bb)&&(!stamp.startsWith("~")||bb!=null)){
            r.time=stamp.replace("~","");
            r.missingMiddle=false;
            if(r.format==PrintFormat.PD2)r.format=PrintFormat.PD3;
            if(r.format==PrintFormat.PLAIN2)r.format=PrintFormat.PLAIN3;
            if(r.format==PrintFormat.DATE)r.format=PrintFormat.SPLIT;
        }
        return r;
    }

    // Separable Gaussian blur; high-pass for small print or histogram equalization for faint ink.
    private int[] enhance(int[] src,int w,int h,boolean faint) {
        int radius=faint?5:9;
        double sigma=faint?1.4:3.0;
        float[] kernel=new float[radius*2+1];
        double sum=0;
        for(int i=-radius;i<=radius;i++)sum+=(kernel[i+radius]=(float)Math.exp(-i*i/(2*sigma*sigma)));
        for(int i=0;i<kernel.length;i++)kernel[i]/=sum;
        int[] ch=new int[src.length],hist=new int[256];
        float[] tmp=new float[src.length];
        for(int i=0;i<src.length;i++)ch[i]=faint?(src[i]>>16)&255:gray(src[i]);
        for(int y=0;y<h;y++) for(int x=0;x<w;x++) {
            float f=0;
            for(int i=-radius;i<=radius;i++)f+=kernel[i+radius]*ch[y*w+Math.max(0,Math.min(w-1,x+i))];
            tmp[y*w+x]=f;
        }
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            float f=0;
            for(int i=-radius;i<=radius;i++)f+=kernel[i+radius]*tmp[Math.max(0,Math.min(h-1,y+i))*w+x];
            int p=y*w+x;
            int val=Math.round(f);
            ch[p]=faint?val:Math.min(255,Math.max(0,175+3*(ch[p]-val)));
            hist[ch[p]]++;
        }
        if(faint){
            int min=hist[percentile(hist,1)], total=0;
            for(int i=0;i<256;i++){
                total+=hist[i]; hist[i]=Math.max(0,Math.round(255f*(total-min)/Math.max(1,src.length-min)));
            }
        }
        for(int p=0;p<ch.length;p++)ch[p]=(faint?hist[ch[p]]:ch[p])*0x010101;
        return ch;
    }

    // Metallic yellow lids have a bright red channel, with gradual shading and fine glints.
    static boolean warmSurface(int[] px,int w,int h){
        return warmTint(px,w,h)!=0;
    }
    private static final int DARK_GOLD=1,BRIGHT_GOLD=2,PALE_GOLD=3;
    private static int warmTint(int[] px,int w,int h){
        int warm=0,total=0,red=0,chroma=0;
        for(int y=h/4;y<3*h/4;y+=Math.max(1,h/40))for(int x=w/4;x<3*w/4;x+=Math.max(1,w/40)){
            int c=px[y*w+x],r=c>>16&255,g=c>>8&255,b=c&255;
            if(r-g>6&&g-b>8&&r-b>26){warm++;red+=r;chroma+=r-b;}
            total++;
        }
        if(warm*3<=total)return 0;
        return chroma<50*warm?PALE_GOLD:red>170*warm?BRIGHT_GOLD:DARK_GOLD;
    }

    private static int mean(int[] sums,int stride,int h,int x,int y,int radius){
        int left=Math.max(0,x-radius),right=Math.min(stride-1,x+radius+1);
        int top=Math.max(0,y-radius),bottom=Math.min(h,y+radius+1);
        return (sums[bottom*stride+right]-sums[bottom*stride+left]
                -sums[top*stride+right]+sums[top*stride+left])/((right-left)*(bottom-top));
    }

    // Subtract local illumination after suppressing speckle. Radius tracks image size.
    private static int[] warmInk(int[] px,int w,int h,int tint){
        int stride=w+1,scale=Math.max(w,h);
        int[] sums=new int[stride*(h+1)],out=new int[w*h];
        for(int y=0;y<h;y++){
            int sum=0;
            for(int x=0;x<w;x++){
                int c=px[y*w+x],red=c>>16&255;
                sum+=tint==DARK_GOLD?red:3*red-(c&255);
                sums[(y+1)*stride+x+1]=sums[y*stride+x+1]+sum;
            }
        }
        int small=Math.max(1,scale/850);
        int large=tint==DARK_GOLD?Math.max(5,scale/90):Math.max(10,scale/72);
        int gain=tint==DARK_GOLD?10:tint==PALE_GOLD?9:6;
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int ink=mean(sums,stride,h,x,y,small)-mean(sums,stride,h,x,y,large);
            out[y*w+x]=Math.max(0,Math.min(255,210+ink*gain))*0x010101;
        }
        return out;
    }

    private static Reading prefer(Reading best,Reading next){
        if(next.issue!=null)return next;
        // A lone unlabelled date may be a clipped BB. Prefer explicitly labelled lines.
        if(best.format==PrintFormat.DATE&&next.format!=PrintFormat.DATE&&next.count()>0)return next;
        if(next.format==PrintFormat.DATE&&best.format!=PrintFormat.DATE&&best.count()>0)return best;
        if((next.pd!=null&&best.pd!=null&&!next.pd.equals(best.pd))||
           (next.bb!=null&&best.bb!=null&&!next.bb.equals(best.bb))||
           (next.time!=null&&best.time!=null&&!next.time.equals(best.time)))return best.conflict();
        if(next.complete()&&best.complete()&&best.time==null&&next.missingMiddle)return next;
        return next.count()>best.count()||next.count()==best.count()&&next.time!=null?next:best;
    }

    private static boolean finished(Reading r,PrintFormat expected){
        if(r.issue!=null)return true;
        if(!r.readable()||r.missingMiddle)return false;
        if(r.check(expected)==null)return true;
        // A complete but different layout is a review decision. Never retry until
        // a visible middle time is dropped just to fit a two-line template.
        return r.complete()&&(r.time!=null||!expected.timed());
    }

    // Each mode has two orientations, with the odd number denoting a quarter turn.
    private static final int GOLD_CLOCK=4,GOLD_RED=6,GOLD_COLOR=8;
    private Reading scanWarm(int[] pixels,int width,int height,PrintFormat expected,int preferred)throws OrtException{
        Reading best=new Reading();
        int tint=warmTint(pixels,width,height);
        if(tint==0)return best;
        // Pale metallic ink has little luminance contrast but changes saturation.
        // Use a red/blue difference first, retaining the original red-only fallback.
        boolean closeUp=Math.max(width,height)>=1200;
        boolean useClock=preferred==GOLD_CLOCK||preferred==GOLD_CLOCK+1;
        boolean useColor=preferred==GOLD_COLOR||preferred==GOLD_COLOR+1;
        int[] contrast=null;
        if(!useClock&&(tint!=DARK_GOLD||closeUp||useColor||expected==PrintFormat.PD3)){
            contrast=warmInk(pixels,width,height,tint==DARK_GOLD?BRIGHT_GOLD:tint);
            int limit=closeUp?672:tint==BRIGHT_GOLD?512:tint==PALE_GOLD?608:576;
            for(int pass=0;pass<2;pass++){
                boolean turn=(preferred==GOLD_COLOR+1)^(pass==1);
                Reading current=scan(new Photo(contrast,width,height,turn),limit,false);
                current.previewMode=GOLD_COLOR+(turn?1:0);
                best=prefer(best,current);
                if(finished(best,expected))return best;
            }
        }
        int[] ink=warmInk(pixels,width,height,DARK_GOLD);
        for(int pass=0;pass<2;pass++){
            boolean turn=(preferred==GOLD_RED+1||preferred==GOLD_CLOCK+1)^(pass==1);
            Photo photo=new Photo(ink,width,height,turn);
            Reading current=scan(photo,useClock?640:672,false);
            current.previewMode=(useClock?GOLD_CLOCK:GOLD_RED)+(turn?1:0);
            if(current.missingMiddle){
                // The narrow clock can disappear at a single detector scale.
                Reading retry=scan(photo,useClock?672:640,false);
                retry.previewMode=(useClock?GOLD_RED:GOLD_CLOCK)+(turn?1:0);
                best=prefer(best,prefer(current,retry));
                if(finished(best,expected))return best;
                if(contrast==null)contrast=warmInk(pixels,width,height,BRIGHT_GOLD);
                Reading detail=scan(new Photo(contrast,width,height,turn),576,false);
                detail.previewMode=GOLD_COLOR+(turn?1:0);
                best=prefer(best,detail);
                if(finished(best,expected))return best;
                continue;
            }
            if(current.count()>0&&!finished(current,expected)){
                current=prefer(current,scan(photo,736,false));
                current.previewMode=GOLD_RED+(turn?1:0);
            }
            best=prefer(best,current);
            if(finished(best,expected))return best;
        }
        return best;
    }

    // Only the processing mode is reused. All three votes still require fresh pixels.
    private enum Pass {
        QUICK(512),DETAIL(736),SHARP(640),TURN(512),TURN_SHARP(640),
        LARGE_SHARP(960),TURN_DETAIL(736),LARGE(1120),TURN_LARGE(1120),FAINT(736),TURN_FAINT(736);
        final int limit;
        Pass(int limit){this.limit=limit;}
        boolean rotated(){return this==TURN||this==TURN_SHARP||this==TURN_DETAIL||this==TURN_LARGE||this==TURN_FAINT;}
        boolean sharpen(){return this==SHARP||this==TURN_SHARP||this==LARGE_SHARP;}
        boolean faint(){return this==FAINT||this==TURN_FAINT;}
    }
    private static final int FIRST_PASS=10;
    private static final Pass[] STANDARD={Pass.QUICK,Pass.SHARP,Pass.TURN,Pass.DETAIL,Pass.TURN_SHARP,
        Pass.LARGE_SHARP,Pass.TURN_DETAIL,Pass.LARGE,Pass.TURN_LARGE,Pass.FAINT,Pass.TURN_FAINT};
    private static final Pass[] METALLIC={Pass.FAINT,Pass.QUICK,Pass.TURN,Pass.SHARP,Pass.TURN_SHARP,
        Pass.DETAIL,Pass.TURN_DETAIL,Pass.LARGE_SHARP,Pass.TURN_LARGE,Pass.LARGE,Pass.TURN_FAINT};

    Reading preview(int[] pixels,int width,int height,PrintFormat expected,int preferred) throws OrtException {
        return run(pixels,width,height,expected,preferred,true);
    }
    public Reading recognize(int[] pixels,int width,int height) throws OrtException {
        return recognize(pixels,width,height,PrintFormat.AUTO);
    }
    public Reading recognize(int[] pixels,int width,int height,PrintFormat expected) throws OrtException {
        return run(pixels,width,height,expected,0,false);
    }

    private Reading run(int[] pixels,int width,int height,PrintFormat expected,int preferred,boolean live)throws OrtException{
        // Stop retrying a single stale preview or a badly framed still. These are
        // retry budgets only: an in-flight ONNX call always finishes normally.
        long retryUntil=System.nanoTime()+(live?1250L:3200L)*1_000_000L;
        boolean warm=warmSurface(pixels,width,height);
        Reading best=new Reading();
        if(warm&&preferred<FIRST_PASS){
            best=scanWarm(pixels,width,height,expected,preferred);
            if(finished(best,expected))return best;
        }
        Pass[] order=warm?METALLIC:STANDARD;
        int[] sharp=null,faint=null;
        Pass first=preferred>=FIRST_PASS?Pass.values()[preferred-FIRST_PASS]:null;
        if(!live&&warm&&Math.max(width,height)>1200)
            first=(best.previewMode&1)==1?Pass.TURN_LARGE:Pass.LARGE;
        for(int i=-1;i<order.length;i++){
            Pass mode=i<0?first:order[i];
            if(mode==null||i>=0&&mode==first)continue;
            if(i>0&&System.nanoTime()>=retryUntil)break;
            // A fresh preview is more useful than repeated full-size searches on a stale frame.
            if(live&&(mode==Pass.LARGE||mode==Pass.TURN_LARGE||mode==Pass.TURN_FAINT))continue;
            if(mode.sharpen()&&sharp==null)sharp=enhance(pixels,width,height,false);
            if(mode.faint()&&faint==null)faint=enhance(pixels,width,height,true);
            int[] image=mode.sharpen()?sharp:mode.faint()?faint:pixels;
            Photo im=new Photo(image,width,height,mode.rotated());
            Reading current=scan(im,mode.limit,mode.faint());
            current.previewMode=FIRST_PASS+mode.ordinal();
            if(mode.faint()&&current.readable()){
                Reading check=scan(im,672,true);
                if(check.issue!=null||!Objects.equals(current.pd,check.pd)||!Objects.equals(current.bb,check.bb)||
                    current.time!=null&&check.time!=null&&!current.time.equals(check.time))return current.conflict();
            }
            boolean confirmedLayout=best.complete()&&current.complete()&&best.format==current.format;
            best=prefer(best,current);
            if((confirmedLayout&&!best.missingMiddle)||finished(best,expected))return best;
            if(i<0&&warm&&preferred>=FIRST_PASS){
                best=prefer(best,scanWarm(pixels,width,height,expected,0));
                if(finished(best,expected))return best;
            }
        }
        return best;
    }
}
