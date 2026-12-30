package cn.datecheck.app;

import org.json.JSONObject;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Snapshot of a check. Never consult the current product catalog to render a past result. */
final class CheckRecord {
    final String rule, production, time, expiry, expected, order, label, print, period, notes;
    private static final String PREFIX="check-v1\n";
    private static final String[] LABELS={"生产日 ","实印到期日 ","应印到期日 ","日期标示　","企业喷码　","工单　","实物天数　","包装复核　"};

    CheckRecord(String rule,String pd,String time,String bb,String expected,String order,
                String label,String print,String period,String notes){
        this.rule=rule;
        this.production=date(pd);
        this.time=empty(time);
        this.expiry=date(bb);
        this.expected=date(expected);
        this.order=date(order);
        this.label=empty(label);
        this.print=empty(print);
        this.period=empty(period);
        this.notes=empty(notes);
    }
    private static String empty(String text){return text==null?"":text;}
    private static String date(String text){
        if(text==null||text.equals("未核对")||text.equals("未读到")||text.equals("—"))return "";
        if(text.matches("[0-9]{8}"))return text.substring(0,4)+"-"+text.substring(4,6)+"-"+text.substring(6);
        return text;
    }
    String encode()throws Exception{
        return PREFIX+new JSONObject().put("rule",rule).put("pd",production).put("time",time)
            .put("bb",expiry).put("expected",expected).put("order",order).put("label",label)
            .put("print",print).put("period",period).put("notes",notes);
    }
    // An unrecognized legacy format is shown verbatim in the detail view.
    static CheckRecord read(String text){
        if(text==null)return null;
        if(text.startsWith(PREFIX)){
            try{
                JSONObject v=new JSONObject(text.substring(PREFIX.length()));
                return new CheckRecord(v.getString("rule"),v.getString("pd"),v.getString("time"),v.getString("bb"),
                    v.getString("expected"),v.getString("order"),v.getString("label"),v.getString("print"),
                    v.getString("period"),v.getString("notes"));
            }catch(Exception invalid){return null;}
        }
        String[] rows=text.replace("\r\n","\n").split("\n",9);
        if(rows.length!=9)return null;
        for(int i=0;i<LABELS.length;i++){
            if(!rows[i+1].startsWith(LABELS[i]))return null;
            rows[i+1]=rows[i+1].substring(LABELS[i].length());
        }
        String[] stamp=rows[1].split(" ",2);
        return new CheckRecord(rows[0],stamp[0],stamp.length>1?stamp[1]:"",rows[2],rows[3],rows[6],
                rows[4],rows[5],rows[7].equals("未填")?"":rows[7]+" 天",rows[8].equals("无备注")?"":rows[8]);
    }
    static String delta(String actual,String reference){
        if(actual.isEmpty()||reference.isEmpty())return "—";
        LocalDate a=Rules.parse(actual.replace("-","")),b=Rules.parse(reference.replace("-",""));
        if(a==null||b==null)return "—";
        long diff=ChronoUnit.DAYS.between(b,a);
        return diff==0?"一致":(diff>0?"晚 ":"早 ")+Math.abs(diff)+" 天";
    }
    static boolean different(String diff){return !"—".equals(diff)&&!"一致".equals(diff);}
    String summary(String state){
        String diff=delta(expiry,expected);
        if(different(diff))return diff;
        if(different(delta(production,order)))return "工单不符";
        if("核验通过".equals(state))return order.isEmpty()?"到期一致":"日期一致";
        if("异常".equals(state))return "标示异常";
        if(production.isEmpty()||expiry.isEmpty())return "日期不全";
        if(expected.isEmpty()&&rule.startsWith("未选"))return "未选规则";
        return "需核对";
    }
}
