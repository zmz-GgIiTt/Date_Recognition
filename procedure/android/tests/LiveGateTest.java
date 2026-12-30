package cn.datecheck.app;

import java.util.Arrays;

/** Timed replay of synthetic colour probes and OCR responses. No camera or model required. */
public final class LiveGateTest {
    private final LiveGate gate=new LiveGate();
    private final int[] blank=new int[960],bottle=new int[960];
    private long time;
    private int days=35;
    private static final String PD="20261221",BB="20270123";
    private static void expect(boolean b,String label){if(!b)throw new AssertionError(label);}
    LiveGateTest(){
        Arrays.fill(blank,0xff303030);
        Arrays.fill(bottle,0xffdddddd);
        gate.calibrate(blank);
    }
    private boolean tick(int[] pixels){time+=100;return gate.observe(time,pixels);}
    private void gap(){
        for(int i=0;i<10;i++)expect(!tick(blank),"blank");
        expect(gate.phase==LiveGate.Phase.EMPTY,"ready");
    }
    private String show(String pd,String bb,int duration){
        String state="";
        for(int i=0;i<duration;i++){
            if(!tick(bottle))continue;
            boolean timeout=gate.expired(time);
            if(timeout||gate.vote(gate.epoch,pd,bb,false)){
                expect(state.isEmpty(),"duplicate");
                state=new Inspection(timeout?null:pd,timeout?null:bb,timeout?gate.reason():null,
                        days,2,null,false,false,false,0,0,false).state;
                gate.lock();
            }
        }
        return state;
    }
    private void test(){
        gap();
        for(int i=0;i<20;i++){
            expect(show(PD,BB,30).equals("核验通过"),"bottle "+i);
            gap();
        }
        expect(show(PD,BB,100).equals("核验通过"),"hold");
        for(int i=0;i<4;i++)tick(blank);
        expect(show(PD,BB,10).isEmpty(),"short blur");
        gap();
        expect(show(PD,null,30).equals("待复核"),"partial PD");gap();
        expect(show(null,BB,30).equals("待复核"),"partial BB");gap();
        for(String expected:new String[]{"核验通过","异常","待复核","核验通过"}){
            String expiry=expected.equals("异常")?"20270124":expected.equals("待复核")?null:BB;
            expect(expected.equals(show(PD,expiry,30)),"sequence "+expected);
            gap();
        }
        show(PD,BB,5);int old=gate.epoch;
        gate.pause();
        expect(show(PD,BB,30).isEmpty()&&!gate.vote(old,PD,BB,false),"pause");
        gate.resume();
        expect(show(PD,BB,30).equals("核验通过"),"resume");
        gate.pause();gate.resume();expect(show(PD,BB,30).isEmpty(),"paused lock");
        gap();
        show(PD,BB,5);old=gate.epoch;
        gate.changeProduct();days=30;
        expect(!gate.vote(old,PD,BB,false)&&show(PD,BB,30).isEmpty(),"discard on switch");
        gap();
        expect(show(PD,BB,30).equals("异常"),"new product has different life");gap();
        days=35;
        show(PD,BB,5);show(PD,"20270124",1);
        expect(show(PD,BB,30).equals("待复核"),"conflict");
        gap();
        show(PD,BB,5);
        expect(show(PD,BB,1).equals("核验通过"),"three votes");
        gap();
        for(int i=0;i<100;i++)expect(!tick(blank),"background");
    }
    public static void main(String[] args){
        new LiveGateTest().test();
        LiveGate gate=new LiveGate();
        int[] sample={0xffffffff};
        gate.calibrate(new int[]{0xff000000});
        gate.observe(0,sample);gate.observe(200,sample);gate.observe(300,sample);
        expect(gate.expired(2700),"normal timeout");
        gate.allowEnhancement();
        expect(!gate.expired(2700)&&gate.expired(6800),"bounded enhancement timeout");
        expect(!gate.vote(gate.epoch,PD,BB,"18:20:02",false,false),"first clock");
        expect(!gate.vote(gate.epoch,PD,BB,"18:20:03",false,false),"changed clock");
        expect(gate.expired(2700),"no wait on conflict");
        for(int i=0;i<3;i++)expect(!gate.vote(gate.epoch,PD,BB,"18:20:02",false,false),"clock conflict");
        System.out.println("OK: 20 bottles, holds, identical dates, partial reads, pauses, switch, conflict, blank frames");
    }
}
