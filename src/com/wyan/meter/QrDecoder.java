package com.wyan.meter;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.LuminanceSource;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.GlobalHistogramBinarizer;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.EnumMap;
import java.util.Map;

/**
 * QR decoding on 8-bit luminance. Meter stickers are often dim, glossy or photographed through a box door,
 * so after the plain ZXing passes this also tries a local-contrast normalisation, which recovers codes the
 * stock binarisers miss (verified on a printed photo of the water-meter sticker). Pure Java, no Android.
 */
public final class QrDecoder {
    private QrDecoder(){}
    private static final Map<DecodeHintType,Object> HINTS=new EnumMap<>(DecodeHintType.class);
    static{HINTS.put(DecodeHintType.TRY_HARDER,Boolean.TRUE);HINTS.put(DecodeHintType.CHARACTER_SET,"UTF-8");}

    /** Camera frame: decode a region that the user aimed at. thorough=false skips the slower normalisation. */
    public static String decode(byte[] y,int w,int h,boolean thorough){
        for(int pass=0;pass<3&&Math.min(w,h)>=120;pass++){
            String r=plain(y,w,h,false);if(r!=null)return r;
            r=plain(y,w,h,true);if(r!=null)return r;
            if(thorough){
                int side=Math.min(w,h);
                for(int radius:new int[]{Math.max(8,side/16),Math.max(8,side/8)}){
                    r=plain(normalise(y,w,h,radius),w,h,false);if(r!=null)return r;
                }
            }
            if(Math.min(w,h)<400)break;
            y=half(y,w,h);w/=2;h/=2;
        }
        return null;
    }

    /**
     * Whole photo from the gallery: the code may be small and anywhere, so after the whole frame try
     * overlapping tiles (each overlapping its neighbours by two thirds), nearest to the centre first,
     * each scaled so the shorter side is about 480 px.
     */
    public static String decodeImage(byte[] y,int w,int h){
        String r=decode(y,w,h,true);if(r!=null)return r;
        for(double size:new double[]{0.5,0.4,0.3}){
            int tw=(int)(w*size),th=(int)(h*size);
            if(Math.min(tw,th)<120)continue;
            int stepX=Math.max(1,tw/3),stepY=Math.max(1,th/3);
            java.util.List<int[]> tiles=new java.util.ArrayList<>();
            for(int y0=0;y0+th<=h;y0+=stepY)for(int x0=0;x0+tw<=w;x0+=stepX)tiles.add(new int[]{x0,y0});
            final int cx=(w-tw)/2,cy=(h-th)/2;
            tiles.sort((p,q)->Long.compare(dist(p,cx,cy),dist(q,cx,cy)));
            for(int[] t:tiles){
                byte[] tile=crop(y,w,t[0],t[1],tw,th);
                int sw=tw,sh=th;
                double k=Math.min(1.0,480.0/Math.min(tw,th));
                if(k<1){sw=(int)(tw*k);sh=(int)(th*k);tile=resize(tile,tw,th,sw,sh);}
                r=decode(tile,sw,sh,true);if(r!=null)return r;
            }
        }
        return null;
    }
    private static long dist(int[] p,int cx,int cy){long dx=p[0]-cx,dy=p[1]-cy;return dx*dx+dy*dy;}
    /** Box-filter downscale. */
    static byte[] resize(byte[] y,int w,int h,int tw,int th){
        byte[] o=new byte[tw*th];
        for(int j=0;j<th;j++){
            int ya=j*h/th,yb=Math.max(ya+1,(j+1)*h/th);
            for(int i=0;i<tw;i++){
                int xa=i*w/tw,xb=Math.max(xa+1,(i+1)*w/tw);long s=0;
                for(int yy=ya;yy<yb;yy++)for(int xx=xa;xx<xb;xx++)s+=y[yy*w+xx]&255;
                o[j*tw+i]=(byte)(s/((long)(yb-ya)*(xb-xa)));
            }
        }
        return o;
    }

    public static byte[] crop(byte[] y,int w,int x0,int y0,int cw,int ch){
        byte[] o=new byte[cw*ch];
        for(int j=0;j<ch;j++)System.arraycopy(y,(y0+j)*w+x0,o,j*cw,cw);
        return o;
    }

    private static String plain(byte[] y,int w,int h,boolean global){
        try{
            LuminanceSource s=new PlanarYUVLuminanceSource(y,w,h,0,0,w,h,false);
            BinaryBitmap b=new BinaryBitmap(global?new GlobalHistogramBinarizer(s):new HybridBinarizer(s));
            return new QRCodeReader().decode(b,HINTS).getText();
        }catch(ReaderException|IllegalArgumentException|ArrayIndexOutOfBoundsException e){return null;}
    }

    /** Subtract the local mean and divide by the local spread (square window of the given radius), then Otsu. */
    static byte[] normalise(byte[] y,int w,int h,int r){
        int W=w+1;
        long[] sum=new long[W*(h+1)],sq=new long[W*(h+1)];
        for(int j=0;j<h;j++){
            long rs=0,rq=0;
            for(int i=0;i<w;i++){
                int v=y[j*w+i]&255;rs+=v;rq+=(long)v*v;
                sum[(j+1)*W+i+1]=sum[j*W+i+1]+rs;sq[(j+1)*W+i+1]=sq[j*W+i+1]+rq;
            }
        }
        int[] n=new int[w*h];int[] hist=new int[256];
        for(int j=0;j<h;j++){
            int ya=Math.max(0,j-r),yb=Math.min(h,j+r+1);
            for(int i=0;i<w;i++){
                int xa=Math.max(0,i-r),xb=Math.min(w,i+r+1),c=(xb-xa)*(yb-ya);
                long s=sum[yb*W+xb]-sum[ya*W+xb]-sum[yb*W+xa]+sum[ya*W+xa];
                long q=sq[yb*W+xb]-sq[ya*W+xb]-sq[yb*W+xa]+sq[ya*W+xa];
                double mean=(double)s/c,sd=Math.sqrt(Math.max(1,(double)q/c-mean*mean));
                int v=(int)Math.max(0,Math.min(255,128+((y[j*w+i]&255)-mean)/sd*48));
                n[j*w+i]=v;hist[v]++;
            }
        }
        int t=otsu(hist,w*h);
        byte[] o=new byte[w*h];
        for(int k=0;k<o.length;k++)o[k]=(byte)(n[k]>t?255:0);
        return o;
    }
    static int otsu(int[] hist,int total){
        double sum=0;for(int i=0;i<256;i++)sum+=(double)i*hist[i];
        double sumB=0,best=-1;int wB=0,threshold=128;
        for(int i=0;i<256;i++){
            wB+=hist[i];if(wB==0)continue;
            int wF=total-wB;if(wF==0)break;
            sumB+=(double)i*hist[i];
            double mB=sumB/wB,mF=(sum-sumB)/wF,between=(double)wB*wF*(mB-mF)*(mB-mF);
            if(between>best){best=between;threshold=i;}
        }
        return threshold;
    }
    static byte[] half(byte[] y,int w,int h){
        int hw=w/2,hh=h/2;byte[] o=new byte[hw*hh];
        for(int j=0;j<hh;j++)for(int i=0;i<hw;i++){
            int a=2*j*w+2*i;
            o[j*hw+i]=(byte)(((y[a]&255)+(y[a+1]&255)+(y[a+w]&255)+(y[a+w+1]&255))/4);
        }
        return o;
    }
}
