package com.wyan.meter;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fixed read operations reconstructed from captured traffic; no control operations. */
public final class Protocol {
    public static final String SERVICE = "49535343-fe7d-4ae5-8fa9-9fafd205e455";
    public static final String TX = "49535343-8841-43f4-a8d4-ecbe34729bb3";
    public static final String RX = "49535343-1e4d-4bd9-ba61-23c647249616";

    /** One meter: address, request framing and reply framing. Both share the same short-frame layout. */
    public static final class Meter {
        public final String id, name, unit;
        final int txKey, txTail, rxLength, rxLengthByte, defaultSequence;
        final int[] txBody;
        Meter(String id,String name,String unit,int txKey,int[] txBody,int txTail,int rxLength,int rxLengthByte,int defaultSequence){
            this.id=id;this.name=name;this.unit=unit;this.txKey=txKey;this.txBody=txBody;this.txTail=txTail;
            this.rxLength=rxLength;this.rxLengthByte=rxLengthByte;this.defaultSequence=defaultSequence;
        }
        /** Request: 01 t len body... checksum(sum+0x10) (t^tail), whole frame XOR txKey. */
        public byte[] request(int sequence){
            int t=sequence&255;
            int[] b=new int[txBody.length+5];
            b[0]=1;b[1]=t;b[2]=txBody.length;
            for(int i=0;i<txBody.length;i++)b[3+i]=txBody[i];
            int sum=0x10;for(int i=0;i<b.length-2;i++)sum+=b[i];
            b[b.length-2]=sum&255;b[b.length-1]=t^txTail;
            byte[] result=new byte[b.length];
            for(int i=0;i<b.length;i++)result[i]=(byte)(b[i]^txKey);
            return result;
        }
        public Reading decode(byte[] wire,int sequence){
            if(wire.length!=rxLength)throw new IllegalArgumentException("length");
            int key=(wire[0]&255)^1;
            int[] d=new int[rxLength];
            for(int i=0;i<rxLength;i++)d[i]=(wire[i]&255)^key;
            if(d[1]!=(sequence&255)||d[2]!=rxLengthByte)throw new IllegalArgumentException("transaction");
            int sum=0x10;for(int i=0;i<rxLength-2;i++)sum+=d[i];
            if((sum&255)!=d[rxLength-2])throw new IllegalArgumentException("checksum");
            long r=0,t=0;
            for(int i=7;i<11;i++)r=(r<<8)|d[i];
            for(int i=11;i<15;i++)t=(t<<8)|d[i];
            return new Reading(r,t);
        }
    }

    /** Yunmu electricity meter read profile (verified on YM00243P1234): values in 0.01 kWh. */
    public static final Meter POWER=new Meter("power","电量","度",0x61,new int[]{},0x08,20,0x10,0xC1);
    /** Yunmu water meter read profile (verified on YM00243K5678): values in 0.01 m³. */
    public static final Meter WATER=new Meter("water","水量","m³",0x43,new int[]{0x03,0xFC},0xF7,19,0x0E,0x72);
    public static final Meter[] METERS={POWER,WATER};

    /** Advertised name is "YUNM" + the six address bytes reversed, e.g. YUNM341200240324 = 24:03:24:00:12:34. */
    public static String macFromName(String name){
        if(name==null||!name.matches("(?i)YUNM[0-9a-f]{12}"))return null;
        String h=name.substring(4).toUpperCase(Locale.US);
        StringBuilder s=new StringBuilder();
        for(int i=5;i>=0;i--){if(s.length()>0)s.append(':');s.append(h,2*i,2*i+2);}
        return s.toString();
    }
    /** Normalise user input that is already an address (with or without separators). */
    public static String normaliseMac(String input){
        if(input==null)return null;
        String h=input.replaceAll("[\\s:-]","").toUpperCase(Locale.US);
        if(!h.matches("[0-9A-F]{12}"))return null;
        StringBuilder s=new StringBuilder();
        for(int i=0;i<6;i++){if(i>0)s.append(':');s.append(h,2*i,2*i+2);}
        return s.toString();
    }
    /** Device number such as YM00243K5678; its last four hex digits are the last two address bytes. */
    public static String snSuffix(String sn){
        if(sn==null)return null;
        String s=sn.trim().toUpperCase(Locale.US);
        if(!s.matches("YM[0-9A-Z]{6,14}"))return null;
        String tail=s.substring(s.length()-4);
        return tail.matches("[0-9A-F]{4}")?tail:null;
    }
    /**
     * Fallback when the meter is not heard advertising: every Yunmu meter seen so far uses
     * 24:03:24:00:xx:xx for electricity and 24:03:20:00:xx:xx for water (2026-11-06 scan of 30+ meters).
     */
    public static String guessMac(Meter m,String sn){
        String tail=snSuffix(sn);
        if(tail==null)return null;
        return "24:03:"+(m==POWER?"24":"20")+":00:"+tail.substring(0,2)+":"+tail.substring(2);
    }
    /** Meter type from its Bluetooth address, using the same observed prefixes as {@link #guessMac}; null if unknown. */
    public static Meter typeFromMac(String mac){
        if(mac==null)return null;
        String m=mac.toUpperCase(Locale.US);
        if(m.startsWith("24:03:24:"))return POWER;
        if(m.startsWith("24:03:20:"))return WATER;
        return null;
    }
    private static final Pattern SN_IN_TEXT=Pattern.compile("(?i)(?<![0-9A-Z])(YM[0-9A-Z]{8,12})(?![0-9A-Z])");
    /**
     * Device number from the sticker QR code, e.g. https://www.iyunmu.cn/prepaidMeter/index?YM00243P1234=ABCD12,
     * or from a bare device number. Returns null when the text holds no usable Yunmu device number.
     */
    public static String snFromQr(String text){
        if(text==null)return null;
        Matcher m=SN_IN_TEXT.matcher(text.trim());
        while(m.find()){
            String sn=m.group(1).toUpperCase(Locale.US);
            if(snSuffix(sn)!=null)return sn;
        }
        return null;
    }
    public static String kind(Meter m){return m==POWER?"电表":"水表";}
    public static boolean macMatchesSn(String mac,String sn){
        String tail=snSuffix(sn);
        return tail!=null&&mac!=null&&mac.replace(":","").endsWith(tail);
    }

    public static final class Reading {
        public final long remaining, total;
        Reading(long r,long t){remaining=r;total=t;}
    }
    /** Backwards-compatible electricity-meter helpers. */
    public static byte[] request(int sequence){return POWER.request(sequence);}
    public static Reading decode(byte[] wire,int sequence){return POWER.decode(wire,sequence);}
    public static String kwh(long hundredths){return String.format(Locale.US,"%.2f",hundredths/100.0);}
}
