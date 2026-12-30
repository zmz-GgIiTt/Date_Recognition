package cn.datecheck.app;

import java.io.*;
import java.nio.file.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;

public class OcrTest {
    // Transcribed directly from the 23 embedded images. Not used by the APK.
    static final String[] labels="26-0129 26-0129 26-0124 26-0129 25-0128 26-0129 26-0129 26-0129 25-0123 25-0128 25-0123 25-0128 23-0126 23-0131 23-0205 23-0205 23-0205 22-0204 22-0204 16-0119 16-0119 15-0128 07-0110".split(" ");
    static final String[] times="00:40 23:25:11 21:52:37 19:01:37 18:20:02 16:12:42 - 12:44:48 16:02:57 - - - 15:12:25 - - - - - - - - - -".split(" ");
    public static void main(String[] args) throws Exception {
        Path assets=Paths.get("procedure/android/assets");
        int ok=0,wrong=0;
        try(DateOcr engine=new DateOcr(Files.readAllBytes(assets.resolve("det.onnx")),Files.readAllBytes(assets.resolve("rec.onnx")),Files.newInputStream(assets.resolve("chars.txt")))) {
            for (int n=0;n<(args.length>0?args.length:23);n++){
                int i=args.length>0?Integer.parseInt(args[n]):n+1;
                BufferedImage img=ImageIO.read(new File("procedure/results/workbook-audit/originals/image"+i+".png"));
                int w=img.getWidth(),h=img.getHeight();
                long start=System.nanoTime();
                DateOcr.Reading r=engine.recognize(img.getRGB(0,0,w,h,null,0,w),w,h);
                String[] ab=labels[i-1].split("-");
                boolean pass=("202612"+ab[0]).equals(r.pd)&&("2027"+ab[1]).equals(r.bb)&&r.check(PrintFormat.AUTO)==null
                    &&times[i-1].equals(r.time==null?"-":r.time);
                if(pass)ok++;else if(r.complete())wrong++;
                System.out.println(i+" "+r.pd+" "+r.time+" "+r.bb+" "+(pass?"OK":"CHECK")+" "+((System.nanoTime()-start)/1000000)+"ms "+r.issue);
            }
        }
        System.out.println("Correct "+ok+" Wrong "+wrong);
        if(ok!=(args.length>0?args.length:labels.length)) throw new AssertionError("wrong or incomplete pair");
    }
}
