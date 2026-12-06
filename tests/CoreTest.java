package com.wyan.meter;

import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Desktop checks for QR parsing, meter typing, daily usage maths and decoding of real sticker photos. */
public class CoreTest {
    static int failures=0;
    static void check(boolean ok,String what){if(!ok){failures++;System.out.println("FAIL "+what);}else System.out.println("ok   "+what);}
    static Usage.Row row(int day,long t0,long t1,long r0,long r1){return new Usage.Row(day,day*86400000L,day*86400000L+1,t0,t1,r0,r1);}

    public static void main(String[] a) throws Exception {
        // QR text -> device number
        check("YM00243P1234".equals(Protocol.snFromQr("https://www.iyunmu.cn/prepaidMeter/index?YM00243P1234=ABCD12")),"electricity sticker URL");
        check("YM00243K5678".equals(Protocol.snFromQr("https://www.iyunmu.cn/prepaidMeter/index?YM00243K5678=EFGH34")),"water sticker URL");
        check("YM00243K5678".equals(Protocol.snFromQr(" ym00243k5678 ")),"bare device number, lower case");
        check(Protocol.snFromQr("https://example.com/?id=12345")==null,"unrelated QR rejected");
        check(Protocol.snFromQr("YM0024XXXXZZ")==null,"device number without hex tail rejected");
        // address -> meter type
        check(Protocol.typeFromMac("24:03:24:00:12:34")==Protocol.POWER,"electricity address prefix");
        check(Protocol.typeFromMac("24:03:20:00:56:78")==Protocol.WATER,"water address prefix");
        check(Protocol.typeFromMac("AA:BB:CC:00:56:78")==null,"unknown prefix gives no type");

        // usage: consecutive days
        List<Usage.Row> rows=new ArrayList<>();
        rows.add(row(100,1000,1100,5000,4900));       // first day on record: 1.00 used since first reading
        rows.add(row(101,1150,1300,4850,4700));       // 2.00 used vs end of day 100
        rows.add(row(105,1350,1700,4650,14300));      // 4-day gap: 4.00 over 102..105, plus a 100.00 top-up
        Usage.Daily[] d=Usage.compute(rows,100,106);
        check(d[0].usage==100&&d[0].partial&&!d[0].estimated,"first day uses the day's own readings");
        check(d[1].usage==200&&!d[1].estimated&&d[1].hasReading(),"consecutive day is measured");
        check(d[2].usage==100&&d[3].usage==100&&d[4].usage==100&&d[5].usage==100,"gap of 4 days spread evenly");
        check(d[2].estimated&&d[5].estimated&&!d[2].hasReading()&&d[5].hasReading(),"gap days flagged as estimated");
        check(d[5].recharge==10000,"top-up detected from balance rise plus usage: "+d[5].recharge);
        check(d[6]==null,"no data after the last reading");
        Usage.Summary s=Usage.summarise(d);
        check(s.total==700&&s.days==6&&s.estimated==4&&s.measured==2&&s.max==200&&s.maxDay==101,"summary totals");

        // uneven split keeps the sum exact; gap crossing the start of the range
        rows.clear();rows.add(row(10,0,1000,0,0));rows.add(row(13,0,1010,0,0));
        d=Usage.compute(rows,12,13);
        check(d[0].usage==3&&d[1].usage==4&&d[0].estimated,"range starting inside a gap gets its share: "+d[0].usage+"+"+d[1].usage);
        d=Usage.compute(rows,10,13);
        check(d[1].usage+d[2].usage+d[3].usage==10,"remainder distributed without loss");
        // counter going backwards (meter replaced) never yields negative usage
        rows.clear();rows.add(row(1,0,500,0,0));rows.add(row(2,0,100,0,0));
        check(Usage.compute(rows,1,2)[1].usage==0,"counter reset clamps to zero");

        // real sticker photos (not published: they show real meter numbers)
        if(new File("tests/fixtures/power_meter_qr.jpg").exists()&&new File("tests/fixtures/water_meter_qr_print.jpg").exists()){
        String power=decodeFile("tests/fixtures/power_meter_qr.jpg",null,false);
        check(Protocol.snFromQr(power)!=null,"electricity photo, whole frame: "+power);
        String waterFinder=decodeFile("tests/fixtures/water_meter_qr_print.jpg",new double[]{0.30,0.35,0.70,0.80},false);
        check(Protocol.snFromQr(waterFinder)!=null,"water print, viewfinder crop: "+waterFinder);
        long t=System.currentTimeMillis();
        String waterGallery=decodeFile("tests/fixtures/water_meter_qr_print.jpg",null,true);
        check(Protocol.snFromQr(waterGallery)!=null&&Protocol.snFromQr(waterGallery).equals(Protocol.snFromQr(waterFinder)),"water print, whole photo from gallery ("+(System.currentTimeMillis()-t)+" ms): "+waterGallery);
        }else System.out.println("SKIP sticker photo checks: tests/fixtures/*.jpg not present");

        if(failures>0){System.out.println(failures+" FAILED");System.exit(1);}
        System.out.println("All core checks passed");
    }

    /** Mirrors the app: gallery images are scaled to at most 2048 px; camera frames are cropped to the viewfinder. */
    static String decodeFile(String path,double[] box,boolean gallery) throws Exception {
        BufferedImage src=ImageIO.read(new File(path));
        if(box!=null){
            int W=src.getWidth(),H=src.getHeight();
            src=src.getSubimage((int)(box[0]*W),(int)(box[1]*H),(int)((box[2]-box[0])*W),(int)((box[3]-box[1])*H));
        }
        double scale=Math.min(1.0,2048.0/Math.max(src.getWidth(),src.getHeight()));
        int w=(int)(src.getWidth()*scale),h=(int)(src.getHeight()*scale);
        BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        img.getGraphics().drawImage(src.getScaledInstance(w,h,Image.SCALE_AREA_AVERAGING),0,0,null);
        int[] px=img.getRGB(0,0,w,h,null,0,w);
        byte[] y=new byte[w*h];
        for(int i=0;i<px.length;i++){int p=px[i];y[i]=(byte)(((p>>16&255)*299+(p>>8&255)*587+(p&255)*114)/1000);}
        return gallery?QrDecoder.decodeImage(y,w,h):QrDecoder.decode(y,w,h,true);
    }
}
