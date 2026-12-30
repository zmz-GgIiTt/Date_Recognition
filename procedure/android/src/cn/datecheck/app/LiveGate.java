package cn.datecheck.app;

import java.util.Arrays;

/** UI-thread state for a fixed camera. Empty-frame evidence is independent of OCR. */
final class LiveGate {
    enum Phase { SETUP, EMPTY, READING, LOCKED, PAUSED }
    Phase phase=Phase.SETUP;
    private int[] background,previous;
    private long entered=-1,left=-1,started,stable=-1;
    private boolean blocked;
    private final String[] window=new String[5];
    private String seenPd,seenBb,seenTime;
    private int count;
    private boolean conflict,enhancing,hasPair;
    int epoch;

    void calibrate(int[] pixels){
        background=pixels.clone();
        reset(Phase.EMPTY);
    }
    private void reset(Phase next){
        phase=next;
        epoch++;
        entered=left=stable=-1;
        previous=null;
        Arrays.fill(window,null);
        seenPd=seenBb=seenTime=null;
        count=0;conflict=enhancing=hasPair=false;
    }
    void pause(){
        if(phase==Phase.SETUP||phase==Phase.PAUSED)return;
        blocked=phase==Phase.LOCKED;
        reset(Phase.PAUSED);
    }
    void resume(){
        if(phase==Phase.PAUSED)reset(blocked?Phase.LOCKED:Phase.EMPTY);
    }
    void changeProduct(){
        if(phase!=Phase.SETUP){
            blocked=true;
            reset(phase==Phase.PAUSED?Phase.PAUSED:Phase.LOCKED);
        }
    }

    // Fraction of sample points whose colour changed materially, ignoring sensor noise.
    private static int changed(int[] a,int[] b,int threshold){
        int changed=0;
        for(int i=0;i<a.length;i++){
            int c=a[i],d=b[i];
            int r=Math.abs((c>>16&255)-(d>>16&255)),g=Math.abs((c>>8&255)-(d>>8&255));
            if(r+g+Math.abs((c&255)-(d&255))>threshold)changed++;
        }
        return changed*100/a.length;
    }

    boolean observe(long now,int[] pixels){
        if(phase==Phase.SETUP)return false;
        int diff=changed(pixels,background,90);
        if(diff<7){
            entered=stable=-1;
            previous=null;
            if(left<0)left=now;
            if(now-left>=520){
                if(phase==Phase.PAUSED)blocked=false;
                else if(phase!=Phase.EMPTY)reset(Phase.EMPTY);
            }
            return false;
        }
        left=-1;
        if(phase==Phase.LOCKED||phase==Phase.PAUSED)return false;
        if(diff<16){entered=stable=-1;return false;}
        if(phase==Phase.EMPTY){
            if(entered<0)entered=now;
            if(now-entered<180)return false;
            reset(Phase.READING);
            started=now;
        }
        if(previous==null||changed(previous,pixels,54)>15)stable=now;
        if(stable<0)stable=now;
        previous=pixels.clone();
        return now-stable>=100;
    }
    boolean valid(int ticket){return ticket==epoch&&phase==Phase.READING&&left<0&&stable>=0;}
    void allowEnhancement(){enhancing=true;}
    boolean extended(long now){return valid(epoch)&&now-started>=2400&&!conflict&&(enhancing||hasPair);}
    boolean expired(long now){
        long limit=conflict?2400:enhancing?6500:hasPair?3600:2400;
        return valid(epoch)&&now-started>=limit;
    }
    void lock(){reset(Phase.LOCKED);}
    // No synthetic pairs: each vote must come from a single complete frame.
    boolean vote(int ticket,String pd,String bb,boolean ambiguous){
        return vote(ticket,pd,bb,null,ambiguous,false);
    }
    boolean vote(int ticket,String pd,String bb,String time,boolean ambiguous,boolean oneDate){
        if(!valid(ticket))return false;
        if(time!=null&&seenTime!=null&&!time.equals(seenTime))conflict=true;
        if(time!=null)seenTime=time;
        if(ambiguous || (pd!=null&&seenPd!=null&&!pd.equals(seenPd)) ||
                (bb!=null&&seenBb!=null&&!bb.equals(seenBb)))conflict=true;
        if(pd!=null)seenPd=pd;
        if(bb!=null)seenBb=bb;
        String pair=pd!=null&&(oneDate||bb!=null)?pd+"/"+bb+"/"+time:null;
        window[count++%window.length]=pair;
        if(conflict||pair==null)return false;
        hasPair=true;
        int votes=0;
        for(String item:window)if(pair.equals(item))votes++;
        return votes>=3;
    }
    String reason(){return conflict?"多帧读数冲突，请单拍复核":"未稳定读全喷码，请单拍复核";}
}
