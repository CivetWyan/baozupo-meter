package com.wyan.meter;
import java.util.Arrays;
public class ProtocolTest {
 static byte[] hex(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);return b;}
 public static void main(String[] args){
  if(!Arrays.equals(Protocol.request(0xB8),hex("60d961a8d1")))throw new AssertionError("request");
  Protocol.Reading r=Protocol.decode(hex("219030742039c3202004e320224e3d2120bc1217"),0xB0);
  if(r.remaining!=9411||r.total!=159261)throw new AssertionError("reading");
  try{Protocol.decode(hex("219030742039c3202004e320224e3d2120bc1217"),0xB1);throw new AssertionError("accepted wrong transaction");}catch(IllegalArgumentException expected){}
  byte[] invalid=hex("219030742039c3202004e320224e3d2120bc1217");invalid[9]^=1;
  try{Protocol.decode(invalid,0xB0);throw new AssertionError("accepted corruption");}catch(IllegalArgumentException expected){}
  // Water meter: real WeChat captures 2026-11-06 (t=6e..71)
  String[][] w={{"6e","422d4140bfc3da","caa5c5d3cbc845cbcbcac9cbcbd901c21032e7"},{"6f","422c4140bfc2db","caa4c5d3cbc845cbcbcac9cbcbd901c2d9fa82"},
   {"70","42334140bfc1c4","cabbc5d3cbc845cbcbcac9cbcbd901c2ea8a84"},{"71","42324140bfc0c5","cabac5d3cbc845cbcbcac9cbcbd901c2fb9a8d"}};
  for(String[] s:w){int t=Integer.parseInt(s[0],16);
   if(!Arrays.equals(Protocol.WATER.request(t),hex(s[1])))throw new AssertionError("water request "+s[0]);
   Protocol.Reading x=Protocol.WATER.decode(hex(s[2]),t);
   if(x.remaining!=258||x.total!=4810)throw new AssertionError("water reading "+s[0]);
   try{Protocol.WATER.decode(hex(s[2]),t+1);throw new AssertionError("water wrong transaction");}catch(IllegalArgumentException expected){}
   byte[] bad=hex(s[2]);bad[8]^=1;
   try{Protocol.WATER.decode(bad,t);throw new AssertionError("water corruption");}catch(IllegalArgumentException expected){}
   try{Protocol.WATER.decode(hex(s[2]+"00"),t);throw new AssertionError("water length");}catch(IllegalArgumentException expected){}
  }
  if(!"24:03:24:00:12:34".equals(Protocol.macFromName("YUNM341200240324")))throw new AssertionError("name to mac");
  if(Protocol.macFromName("YUNM3412")!=null||Protocol.macFromName("ABCD800600240324")!=null)throw new AssertionError("bad name accepted");
  if(!"24:03:20:00:56:78".equals(Protocol.normaliseMac("240320 005678")))throw new AssertionError("normalise mac");
  if(!Protocol.macMatchesSn("24:03:20:00:56:78","ym00243k5678")||!Protocol.macMatchesSn("24:03:24:00:12:34","YM00243P1234"))throw new AssertionError("sn match");
  if(Protocol.macMatchesSn("24:03:24:00:12:34","YM00243K5678")||Protocol.snSuffix("12345")!=null)throw new AssertionError("sn mismatch accepted");
  if(!"24:03:20:00:56:78".equals(Protocol.guessMac(Protocol.WATER,"YM00243K5678"))||!"24:03:24:00:12:34".equals(Protocol.guessMac(Protocol.POWER,"YM00243P1234")))throw new AssertionError("guess");
  System.out.println("Protocol fixtures passed: power encoder/reading/transaction/checksum; water x4 encoder/reading/transaction/checksum/length");
 }
}
