package cn.datecheck.app;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;

public class LayoutOcrTest {
    static String field(String s){return s==null?"-":s;}
    public static void main(String[] args)throws Exception{
        Path root=Paths.get("procedure/android/assets");
        int ok=0;
        java.util.List<String> cases=Files.readAllLines(Paths.get(".build/layout032.tsv"));
        try(DateOcr engine=new DateOcr(Files.readAllBytes(root.resolve("det.onnx")),Files.readAllBytes(root.resolve("rec.onnx")),Files.newInputStream(root.resolve("chars.txt")))){
            for(String row:cases){
                String[] data=row.split("\t"),lines=data[5].split("\\|");
                PrintFormat expected=PrintFormat.valueOf(data[1]);
                int w=660,h=340;
                BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=img.createGraphics();
                g.setColor(Color.WHITE);g.fillRect(0,0,w,h);
                g.setColor(Color.DARK_GRAY);g.setFont(new Font("Consolas",Font.PLAIN,46));
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                for(int i=0;i<lines.length;i++){
                    int x=expected==PrintFormat.SIDE?115:(w-g.getFontMetrics().stringWidth(lines[i]))/2;
                    g.drawString(lines[i],x,185+(2*i-lines.length+1)*26);
                }
                g.dispose();
                DateOcr.Reading r=engine.recognize(img.getRGB(0,0,w,h,null,0,w),w,h,expected);
                if(expected==r.format&&data[2].equals(r.pd)&&data[3].equals(field(r.time))
                        &&data[4].equals(field(r.bb))&&r.check(expected)==null)ok++;
                else System.out.println("CHECK "+row+" got "+r.format+" "+r.pd+" "+r.time+" "+r.bb+" "+r.issue);
            }
        }
        System.out.println(ok+"/"+cases.size()+" rendered examples");
        if(ok!=cases.size()||ok==0)throw new AssertionError();
    }
}
