package cn.datecheck.app;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;

final class Inspection {
    final String state,label,print,expected;
    Inspection(String pd,String bb,String issue,Integer days,int cut,String order,boolean alternative,
               boolean confirmedPeriod,boolean missingConfirmed,int markedDays,int start,boolean unknownScope) {
        LocalDate a=Rules.parse(pd),b=Rules.parse(bb);
        List<String> bad=new ArrayList<>(),need=new ArrayList<>();
        if(issue!=null)need.add(issue);
        if(unknownScope)need.add("请在产品档案中确认能否省略生产日期");
        if(pd!=null&&a==null)bad.add("生产日期不存在");
        if(bb!=null&&b==null)bad.add("到期日不存在");
        if(a!=null&&b!=null&&b.isBefore(a))bad.add("到期日早于生产日");
        if(missingConfirmed)bad.add("现场确认缺少必填标示");
        if(bb==null)need.add("未读到保质期到期日，请查看包装指示位置");
        if(pd==null&&!alternative&&!unknownScope)need.add("未读到生产日期");
        if(alternative&&!confirmedPeriod&&pd==null)need.add("请核实包装上的保质期");
        if(markedDays>0&&a!=null&&b!=null){
            if(start==0)need.add("请核实起算方式");
            else if(ChronoUnit.DAYS.between(a,b)!=markedDays-(start==1?1:0))
                bad.add("实物标明的期限与日期间隔不符");
        }
        label=!bad.isEmpty()?String.join("，",bad):!need.isEmpty()?String.join("，",need)
                :pd==null?"标示项齐全，生产日期可省略":"日期齐全，日历及先后顺序正常";
        Rules.Result r=Rules.check(pd,bb,issue,days,order,cut);
        expected=r.expected;
        boolean mismatch=order!=null&&a!=null&&!order.equals(a.toString());
        boolean error=!bad.isEmpty()||"FAIL".equals(r.status)||mismatch;
        boolean ok=need.isEmpty()&&"PASS".equals(r.status);
        state=error?"异常":ok?"核验通过":"待复核";
        print=mismatch&&b==null?"生产日与工单不一致":pd==null&&alternative?"无生产日，未核算日期间隔":
                a==null||b==null?"日期不完整或无效，未核算":r.message;
    }
}
