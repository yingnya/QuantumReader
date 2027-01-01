package com.quantstrato.linkdirect;
import java.util.*;
import java.io.*;
import org.json.JSONObject;
import static com.quantstrato.linkdirect.Protocol.*;
public class ProtocolTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception {
  byte[] sample=text("123456789");check(crc(sample,sample.length)==0x31c3);
  byte[] body=new TLV().put(1,rand(1000)).put(2,text("中文")).encode();
  for(int slice:new int[]{20,23,244,512}){
   Parser p=new Parser();List<Packet> packets=new ArrayList<>();
   for(byte[] f:frames(0x34,1,body,slice)){check(f.length<=slice);for(int i=0;i<f.length;i+=3)packets.addAll(p.feed(Arrays.copyOfRange(f,i,Math.min(i+3,f.length))));}
   check(packets.size()==1&&packets.get(0).s==0x34&&Arrays.equals(body,packets.get(0).body));
  }
  byte[] broken=frame(1,1,b(0));broken[6]^=1;try{new Parser().feed(broken);throw new AssertionError();}catch(IOException ok){}
  byte[] k=rand(32);TLV p=p2p(2,123,PHONE,"com.example.watch","fixturePublicFingerprint",text("{\"t\":\"ping\",\"id\":1}"),0);
  for(boolean g:new boolean[]{true,false})check(Arrays.equals(p.encode(),decrypt(encrypt(p,k,g),k,g).encode()));
  TLV ack=p2p(3,2,PHONE,"com.example.watch","fixturePublicFingerprint",null,0xcf);check(ack.num(8,0)==0xcf&&ack.val(5)==null);
  byte[] ikm=new byte[22];Arrays.fill(ikm,(byte)0x0b);check(hex(hkdf(ikm,unhex("000102030405060708090A0B0C"),new String(unhex("F0F1F2F3F4F5F6F7F8F9"),java.nio.charset.StandardCharsets.ISO_8859_1),42)).length()==84);
  // Known SHA256-HMAC test vector and round trip authentication exchange.
  check(hex(hmac(text("key"),text("The quick brown fox jumps over the lazy dog"))).equals("F7BC83F430538424B13298E6AA6FB143EF4D59A14946175997479DBC2D1A3CD8"));
  for(int op:new int[]{1,2}){byte[] key=rand(32),device=text("test-client-identity"),auth=rand(32),peer=rand(16),peerId=text("watch");
   class Watch implements Exchange{byte[] psk,own,salt,iso;int step=0;boolean fail;
    public TLV request(TLV t,int timeout,String label)throws Exception{
      JSONObject json=new JSONObject(str(t.val(1))).getJSONObject("payload");step++;
      if(step==1){own=unhex(json.getString("isoSalt"));psk=hmac(key,unhex(json.getString("seed")));salt=cat(own,peer);iso=hkdf(psk,salt,"hichain_iso_session_key",32);
       byte[] token=hmac(psk,cat(peer,own,device,peerId));if(fail)token[0]^=1;
       return response(new JSONObject().put("isoSalt",hex(peer)).put("peerAuthId",hex(peerId)).put("token",hex(token)));}
      if(step==2){check(MessageDigestEqual(hmac(psk,cat(own,peer,peerId,device)),unhex(json.getString("token"))));return response(new JSONObject().put("returnCodeMac",hex(hmac(psk,b(0,0,0,0)))));}
      if(step==3&&op==1){byte[] nonce=unhex(json.getString("nonce")),challenge=crypt(false,true,unhex(json.getString("encData")),iso,nonce,text("hichain_iso_exchange")),iv=rand(12);
       return response(new JSONObject().put("nonce",hex(iv)).put("encAuthToken",hex(crypt(true,true,auth,iso,iv,challenge))));}
      check(Arrays.equals(b(0,0,0,0),crypt(false,true,unhex(json.getString("encResult")),iso,unhex(json.getString("nonce")),text("hichain_iso_result"))));return new TLV().put(4,b(1));
    }
    TLV response(JSONObject p)throws Exception{return new TLV().put(4,b(0)).put(1,text(new JSONObject().put("payload",p).toString()));}
   }
   Watch w=new Watch();byte[] result=hichain(op,key,device,w,x->{});check(Arrays.equals(result,op==1?auth:hkdf(w.iso,w.salt,"hichain_return_key",32)));
   Watch bad=new Watch();bad.fail=true;try{hichain(op,key,device,bad,x->{});throw new AssertionError();}catch(IOException ok){check(bad.step==1);}
  }
  System.out.println("PASS CRC, TLV, slicing/reassembly, corrupted CRC, CBC/GCM, P2P ACK, HMAC, simulated HiChain op1/op2 and fail-closed authentication");
 }
 static boolean MessageDigestEqual(byte[] a,byte[] b){return java.security.MessageDigest.isEqual(a,b);}
}
