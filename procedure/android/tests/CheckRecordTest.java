package cn.datecheck.app;

public final class CheckRecordTest {
    private static void expect(boolean ok,String field){
        if(!ok)throw new AssertionError(field);
    }
    public static void main(String[] args)throws Exception{
        String old="30 天  ·  软件扣 1 天\n生产日 20261226 00:40\n实印到期日 20270129\n应印到期日 2027-01-24"+
            "\n日期标示　日期齐全，日历及先后顺序正常\n企业喷码　截止日晚 5 天\n工单　未核对\n实物天数　未填\n包装复核　无备注";
        CheckRecord a=CheckRecord.read(old);
        expect(a.production.equals("2026-12-26")&&a.time.equals("00:40")&&a.expiry.equals("2027-01-29"),"legacy");
        expect(a.summary("异常").equals("晚 5 天")&&a.period.isEmpty()&&a.order.isEmpty(),"legacy display");
        CheckRecord b=CheckRecord.read(old.replace("20261226 00:40","未读到").replace("20270129","未读到")
           .replace("2027-01-24","—").replace("无备注","换行\n企业喷码　保留"));
        expect(b.time.isEmpty()&&b.production.isEmpty()&&b.summary("待复核").equals("日期不全"),"incomplete");
        expect(CheckRecord.read(b.encode()).notes.equals("换行\n企业喷码　保留"),"notes");
        expect(CheckRecord.read(a.encode()).encode().equals(a.encode()),"round trip");
        expect(CheckRecord.read("未知格式")==null&&CheckRecord.read("check-v1\n{")==null,"fallback");
        expect(CheckRecord.delta("2028-02-28","2028-03-01").equals("早 2 天"),"leap");
        expect(CheckRecord.delta("2027-02-29","2027-02-28").equals("—"),"invalid");
        CheckRecord order=CheckRecord.read(old.replace("未核对","2026-12-27").replace("20270129","20270124"));
        expect(order.summary("异常").equals("工单不符"),"work order");
        System.out.println("OK: legacy, structured records, deltas and fallback");
    }
}
