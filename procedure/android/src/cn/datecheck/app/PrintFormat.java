package cn.datecheck.app;

/** Stable identifiers for the workbook layouts, independent of the shelf-life rule. */
enum PrintFormat {
    AUTO("自动识别"),
    PD2("两行 · PD / BB"),
    PD3("三行 · PD / 时间 / BB"),
    PLAIN2("无前缀双行"),
    PLAIN3("三行 · 日期 / 时间 / 到期日"),
    PE("两行 · P / E"),
    SIDE("侧面 · 日期带时间 / 到期日"),
    STAMP("单行 · 日期带时间"),
    SPLIT("两行 · 日期 / 时间"),
    RG("单行 · 日期后带 RG"),
    DATE("单行 · 仅日期"),
    PAIR("单行 · 双日期");

    final String label;
    PrintFormat(String label){this.label=label;}
    boolean single(){return this==STAMP||this==SPLIT||this==RG||this==DATE;}
    boolean bare(){return this==PLAIN2||this==PLAIN3;}
    boolean legacyPlain(){return bare()||this==SIDE;}
    boolean timed(){return this==PD3||this==PLAIN3||this==SIDE||this==STAMP||this==SPLIT;}
    static String[] labels(){
        PrintFormat[] all=values();String[] names=new String[all.length];
        for(int i=0;i<all.length;i++)names[i]=all[i].label;
        return names;
    }
    String review(PrintFormat actual,String time){
        if(this==AUTO){
            if(actual.bare())return "无前缀喷码，请选择对应产品确认首行是生产日期";
            if(actual==DATE)return "单个日期用途未确认，请选择对应产品";
            return null;
        }
        if(timed()&&time==null)return "未读清生产时间，请拍全"+label;
        if(this!=actual)return "与所选喷码格式不符或未拍全，请核对"+label;
        if((this==PD3||this==PLAIN3||this==STAMP||this==SPLIT)&&time.length()!=8)
            return "生产时间应包含时、分、秒，请复核";
        return null;
    }
}
