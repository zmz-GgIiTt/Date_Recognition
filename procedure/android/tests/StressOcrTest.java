package cn.datecheck.app;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;

/** Deterministic robustness probe. Transformed inputs are not independent field photos. */
public class StressOcrTest {
    static BufferedImage variant(BufferedImage src,int index){
        int w=src.getWidth(),h=src.getHeight(),side=720;
        BufferedImage out=new BufferedImage(side,side,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(new Color(110,110,110));g.fillRect(0,0,side,side);
        g.translate(side/2,side/2);
        g.rotate(Math.toRadians(index%2==0?83:-12));
        double ratio=(index%3==0?.55:.80)*side/Math.max(w,h);
        g.scale(ratio,ratio);
        g.setComposite(AlphaComposite.SrcOver.derive(.50f));
        g.drawImage(src,-w/2,-h/2,null);
        g.dispose();
        return out;
    }
    public static void main(String[] args)throws Exception{
        Path root=Paths.get("procedure/android/assets");
        int ok=0,wrong=0;long total=0;
        try(DateOcr engine=new DateOcr(Files.readAllBytes(root.resolve("det.onnx")),Files.readAllBytes(root.resolve("rec.onnx")),Files.newInputStream(root.resolve("chars.txt")))){
            for(int n=0;n<(args.length==0?OcrTest.labels.length:args.length);n++){
                int i=args.length==0?n+1:Integer.parseInt(args[n]);
                BufferedImage img=variant(ImageIO.read(Paths.get("procedure/results/workbook-audit/originals/image"+i+".png").toFile()),i);
                int w=img.getWidth(),h=img.getHeight();
                int[] px=img.getRGB(0,0,w,h,null,0,w);
                long t=System.nanoTime();
                DateOcr.Reading r=engine.recognize(px,w,h,PrintFormat.AUTO);
                long ms=(System.nanoTime()-t)/1000000;total+=ms;
                String[] dates=OcrTest.labels[i-1].split("-");
                boolean pass=("202612"+dates[0]).equals(r.pd)&&("2027"+dates[1]).equals(r.bb)
                    &&OcrTest.times[i-1].equals(r.time==null?"-":r.time)&&r.check(PrintFormat.AUTO)==null;
                if(pass)ok++;
                else if(r.complete()&&r.check(PrintFormat.AUTO)==null)wrong++;
                System.out.println(i+" "+r.pd+" "+r.time+" "+r.bb+" "+(pass?"OK":"CHECK")+" "+ms+"ms "+r.issue);
            }
        }
        System.out.println("Correct "+ok+" unexpected complete readings "+wrong+" total "+total+"ms");
        if(wrong>0)throw new AssertionError("unexpected reading");
    }
}
