package com.quantstrato.linkdirect;
// AGPL-3.0. Based on HuaSideload 5c85523f8079c710295bce79bc31d24c619067e5
// (HuaweiProtocol.swift, HuaweiAuth.swift, HuaweiSession.swift, HuaweiFeatures.swift).
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import org.json.JSONObject;

public final class Protocol {
 public static final int OK=0x186A0;
 public static final String PHONE="com.quantstrato.linkdemo", WATCH="com.quantstrato.textprobe";
 public static final String PHONE_FP="CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E";
 public static final String WATCH_FP="com.quantstrato.textprobe_BKTK8qnc0wBq/6UBMgkO5JZ+cPPg+br9kYc+7iQRYBCdsxLst1mxLkc+r0RMKKPSJEIdZx9pg4y0pJAS2a5Ra4c=";
 static final String GROUP="7B0BC0CBCE474F6C238D9661C63400B797B166EA7849B3A370FC73A9A236E989";
 static final byte[] EMPTY=new byte[0];
 static final SecureRandom RNG=new SecureRandom();
 static byte[] b(int... v){byte[] a=new byte[v.length];for(int i=0;i<v.length;i++)a[i]=(byte)v[i];return a;}
 static byte[] text(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static String str(byte[] a){return a==null?"":new String(a,StandardCharsets.UTF_8);}
 static byte[] cat(byte[]... a){ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] x:a)out.write(x,0,x.length);return out.toByteArray();}
 static byte[] be(long v,int n){byte[] a=new byte[n];for(int i=n-1;i>=0;i--){a[i]=(byte)v;v>>>=8;}return a;}
 static String hex(byte[] a){StringBuilder s=new StringBuilder();for(byte x:a)s.append(String.format(Locale.ROOT,"%02X",x&255));return s.toString();}
 static byte[] unhex(String s){if(s.length()%2!=0||!s.matches("[0-9a-fA-F]+"))throw new IllegalArgumentException("invalid hex");byte[] a=new byte[s.length()/2];for(int i=0;i<a.length;i++)a[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);return a;}
 static byte[] rand(int n){byte[] a=new byte[n];RNG.nextBytes(a);return a;}
 static byte[] sha(byte[] a)throws Exception{return MessageDigest.getInstance("SHA-256").digest(a);}
 static byte[] hmac(byte[] k,byte[] a)throws Exception{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(k,"HmacSHA256"));return m.doFinal(a);}
 static byte[] hkdf(byte[] input,byte[] salt,String info,int n)throws Exception{byte[] k=hmac(salt,input);ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] prev=EMPTY;for(int i=1;out.size()<n;i++){prev=hmac(k,cat(prev,text(info),b(i)));out.write(prev);}return Arrays.copyOf(out.toByteArray(),n);}
 static byte[] crypt(boolean enc,boolean gcm,byte[] a,byte[] k,byte[] iv,byte[] aad)throws Exception{
  Cipher c=Cipher.getInstance(gcm?"AES/GCM/NoPadding":"AES/CBC/PKCS5Padding");
  c.init(enc?Cipher.ENCRYPT_MODE:Cipher.DECRYPT_MODE,new SecretKeySpec(k,"AES"),gcm?new GCMParameterSpec(128,iv):new IvParameterSpec(iv));
  if(gcm&&aad!=null&&aad.length>0)c.updateAAD(aad);return c.doFinal(a);
 }
 static int u(byte x){return x&255;}
 static int crc(byte[] a,int n){int c=0;for(int i=0;i<n;i++){c=((c>>>8)|(c<<8))&65535;c^=u(a[i]);c^=(c&255)>>>4;c^=(c<<12)&65535;c^=((c&255)<<5)&65535;}return c&65535;}
 static byte[] varint(int n){if(n<0)throw new IllegalArgumentException();int len=1;for(int v=n;v>=128;v>>>=7)len++;byte[] a=new byte[len];for(int i=len-1;i>=0;i--){a[i]=(byte)((n&127)|(i==len-1?0:128));n>>>=7;}return a;}
 public static final class TLV {
  final LinkedHashMap<Integer,byte[]> fields=new LinkedHashMap<>();
  TLV put(int t,byte[] v){fields.put(t,v);return this;}
  TLV e(int t){return put(t,EMPTY);}
  byte[] val(int t){return fields.get(t);}
  int num(int t,int d){byte[] a=val(t);if(a==null||a.length==0||a.length>4)return d;int v=0;for(byte x:a)v=(v<<8)|u(x);return v;}
  byte[] encode(){ByteArrayOutputStream out=new ByteArrayOutputStream();for(Map.Entry<Integer,byte[]> e:fields.entrySet()){byte[] v=e.getValue(),len=varint(v.length);out.write(e.getKey());out.write(len,0,len.length);out.write(v,0,v.length);}return out.toByteArray();}
  static TLV parse(byte[] a)throws Exception{TLV t=new TLV();int i=0;while(i<a.length){int tag=u(a[i++]);if(i==a.length&&tag==0)break;int n=0,k=0,v;do{if(i>=a.length||++k>4)throw new IOException("TLV length");v=u(a[i++]);n=(n<<7)|(v&127);}while((v&128)!=0);if(n>a.length-i||n<0)throw new IOException("TLV truncated");t.put(tag,Arrays.copyOfRange(a,i,i+n));i+=n;}return t;}
 }
 static byte[] frame(int s,int c,byte[] body){byte[] a=cat(b(0x5a),be(body.length+3,2),b(0,s,c),body);return cat(a,be(crc(a,a.length),2));}
 static List<byte[]> frames(int s,int c,byte[] body,int slice){
  List<byte[]> out=new ArrayList<>();int max=slice-7;if(max<4)throw new IllegalArgumentException("slice too short");
  if(body.length+2<=max){out.add(frame(s,c,body));return out;}
  byte[] all=cat(b(s,c),body);int off=0,seq=0;
  while(off<all.length){int n=Math.min(max,all.length-off);int flag=off==0?1:(off+n==all.length?3:2);
   byte[] a=cat(b(0x5a),be(n+2,2),b(flag,seq++&255),Arrays.copyOfRange(all,off,off+n));out.add(cat(a,be(crc(a,a.length),2)));off+=n;}
  return out;
 }
 static final class Packet {final int s,c;final byte[] body;Packet(int s,int c,byte[] b){this.s=s;this.c=c;this.body=b;} TLV tlv()throws Exception{return TLV.parse(body);}}
 static final class Parser {
  byte[] pending=EMPTY,slices=EMPTY;int seq=0;
  synchronized List<Packet> feed(byte[] b)throws Exception{
   pending=cat(pending,b);if(pending.length>65536)throw new IOException("receive buffer");
   List<Packet> out=new ArrayList<>();
   while(pending.length>=3){if(u(pending[0])!=0x5a){pending=EMPTY;slices=EMPTY;throw new IOException("frame magic");}
    int n=u(pending[1])*256+u(pending[2]);if(n<1||n>32767)throw new IOException("frame length");if(pending.length<n+5)break;
    byte[] f=Arrays.copyOfRange(pending,0,n+5);pending=Arrays.copyOfRange(pending,n+5,pending.length);
    if(crc(f,n+3)!=u(f[n+3])*256+u(f[n+4])){slices=EMPTY;throw new IOException("CRC mismatch");}
    int flag=u(f[3]),start=flag==0?4:5; if(flag>3||start>n+3)throw new IOException("slice flag");
    byte[] p=Arrays.copyOfRange(f,start,n+3);
    if(flag==1){slices=p;seq=(u(f[4])+1)&255;continue;}
    if(flag==2||flag==3){if(slices.length==0||u(f[4])!=seq)throw new IOException("slice sequence");seq=(seq+1)&255;slices=cat(slices,p);if(slices.length>32768)throw new IOException("sliced too long");if(flag==2)continue;p=slices;slices=EMPTY;}
    if(p.length<2)throw new IOException("short packet");out.add(new Packet(u(p[0]),u(p[1]),Arrays.copyOfRange(p,2,p.length)));
   }return out;
  }
  synchronized void reset(){pending=EMPTY;slices=EMPTY;}
 }
 static TLV encrypt(TLV t,byte[] key,boolean gcm)throws Exception{byte[] iv=rand(16);return new TLV().put(0x7c,b(1)).put(0x7d,iv).put(0x7e,crypt(true,gcm,t.encode(),key,iv,EMPTY));}
 static TLV decrypt(TLV t,byte[] key,boolean gcm)throws Exception{
  if(t.num(0x7c,0)!=1)return t;
  if(key==null)throw new IOException("encrypted packet before auth");
  return TLV.parse(crypt(false,gcm,t.val(0x7e),key,t.val(0x7d),EMPTY));
 }
 static TLV p2p(int kind,int seq,String src,String dst,byte[] data,int code) {
  TLV t=new TLV().put(1,b(kind)).put(2,be(seq,2)).put(3,text(src)).put(4,text(dst));
  if(kind==2)t.put(5,text(PHONE_FP)).put(6,text(WATCH_FP));
  if(data!=null&&data.length>0)t.put(7,data);if(kind==3)t.put(8,be(code,4));return t;
 }
 static byte[] pin(TLV t,int version,int method)throws Exception{
  String key=version==1||version==4?"70FB6C24035FDB552F38898AEEDE3F69":version==2?"93ACDEF76ACB09857DBF0AE5A6CD78":"9C2763A9CCE134766D4EE3FF61180553";
  // Exact second reference key (16 bytes)
  if(version==2)key="93ACDEF76ACB09857DBFE5261AABCD78";
  return crypt(false,method==1,t.val(1),unhex(key),t.val(2),EMPTY);
 }
 interface Exchange{TLV request(TLV t,int timeout,String step)throws Exception;}
 interface Log{void status(String s);}
 static TLV hc(int op,long id,byte[] device,int message,JSONObject payload,boolean dev)throws Exception{
  JSONObject v=new JSONObject().put("minVersion","1.0.0").put("currentVersion","2.0.16");
  JSONObject p=new JSONObject().put("version",v);
  Iterator<String> it=payload.keys();while(it.hasNext()){String k=it.next();p.put(k,payload.get(k));}
  JSONObject j=new JSONObject().put("authForm",0).put("payload",p).put("groupAndModuleVersion","2.0.1").put("message",op==2?message|16:message);
  if(op==1){String d=str(device);j.put("requestId",Long.toString(id)).put("groupId",GROUP).put("groupName","health_group_name").put("groupOp",2).put("groupType",256).put("peerDeviceId",d).put("connDeviceId",d).put("appId","com.huawei.health").put("ownerName","");}
  if(dev)j.put("isDeviceLevel",false);
  return new TLV().put(1,text(j.toString())).put(2,b(op)).put(3,be(id,8));
 }
 static JSONObject hcReply(TLV t)throws Exception{
  int code=t.num(0x7f,OK);if(code!=OK)throw new IOException("HiChain result "+Integer.toHexString(code));
  int type=t.num(4,-1);if(type<0)throw new IOException("HiChain missing type");if(type!=0)return null;
  String s=str(t.val(1));int start=s.indexOf('{');if(start<0)throw new IOException("missing HiChain JSON");JSONObject j=new JSONObject(s.substring(start));
  if(j.has("groupErrorMsg"))throw new IOException("HiChain 组身份被拒绝（groupErrorMsg）"); if(j.optInt("errorCode",0)!=0)throw new IOException("HiChain errorCode="+j.optInt("errorCode",0));
  JSONObject p=j.getJSONObject("payload");if(p.optInt("errorCode",0)!=0)throw new IOException("HiChain payload errorCode="+p.optInt("errorCode",0));return p;
 }
 static byte[] field(JSONObject p,String key)throws Exception{if(p==null)throw new IOException("unexpected finished");return unhex(p.getString(key));}
 static void eq(byte[] a,byte[] b,String label)throws Exception{if(!MessageDigest.isEqual(a,b))throw new IOException(label+" 验证失败；已停止");}
 static byte[] hichain(int op,byte[] key,byte[] device,Exchange exchange,Log log)throws Exception{
  long id=System.currentTimeMillis();byte[] seed=rand(32),self=rand(16);
  JSONObject p1=new JSONObject().put("isoSalt",hex(self)).put("peerAuthId",hex(device)).put("operationCode",op).put("seed",hex(seed)).put("peerUserType",0);
  if(op==2)p1.put("pkgName","com.huawei.devicegroupmanage").put("serviceType",GROUP).put("keyLength",32);
  JSONObject r=hcReply(exchange.request(hc(op,id,device,1,p1,op==2),op==1?60:10,"HiChain "+op+" /1"));
  byte[] peer=field(r,"isoSalt"),peerId=field(r,"peerAuthId"),token=field(r,"token");
  byte[] psk=hmac(key,seed);eq(hmac(psk,cat(peer,self,device,peerId)),token,"手表令牌");
  log.status("手表身份响应验证通过");
  byte[] own=hmac(psk,cat(self,peer,peerId,device));
  r=hcReply(exchange.request(hc(op,id,device,2,new JSONObject().put("peerAuthId",hex(device)).put("token",hex(own)),op==2),10,"HiChain "+op+" /2"));
  eq(hmac(psk,b(0,0,0,0)),field(r,"returnCodeMac"),"返回 MAC");
  byte[] salt=cat(self,peer),iso=hkdf(psk,salt,"hichain_iso_session_key",32),auth=null;
  if(op==1){byte[] nonce=rand(12),challenge=rand(16);byte[] enc=crypt(true,true,challenge,iso,nonce,text("hichain_iso_exchange"));
   r=hcReply(exchange.request(hc(op,id,device,3,new JSONObject().put("nonce",hex(nonce)).put("encData",hex(enc)),false),10,"HiChain 1 /3"));
   auth=crypt(false,true,field(r,"encAuthToken"),iso,field(r,"nonce"),challenge);
  }
  byte[] nonce=rand(12),finish=crypt(true,true,b(0,0,0,0),iso,nonce,text("hichain_iso_result"));
  r=hcReply(exchange.request(hc(op,id,device,op==1?4:3,new JSONObject().put("nonce",hex(nonce)).put("encResult",hex(finish)).put("operationCode",op),false),10,"HiChain "+op+" /完成"));
  if(r!=null)throw new IOException("HiChain 未确认完成");
  return auth!=null?auth:hkdf(iso,salt,"hichain_return_key",32);
 }
}
