package com.quantstrato.linkdirect;
import java.io.*;
import java.nio.file.*;
import static com.quantstrato.linkdirect.Protocol.*;
/** Optional private fixture test: pairs of HAP and independently derived identity text.
 * Does not log either package or fingerprint. Never place local real fixtures in public source. */
public class ActualHapIdentityTest {
 public static void main(String[] args)throws Exception{
  if(args.length<2||(args.length%2)!=0)throw new IllegalArgumentException("HAP and expected identity path pairs required");
  String previous=null;
  for(int i=0;i<args.length;i+=2){
   HapIdentity identity;
   try(InputStream in=Files.newInputStream(Paths.get(args[i]))){identity=HapIdentity.read(in);}
   String expected=new String(Files.readAllBytes(Paths.get(args[i+1])),"UTF-8").trim();
   if(!identity.fingerprint.equals(expected)||!HapIdentity.manual(expected).fingerprint.equals(expected))throw new AssertionError("identity mismatch");
   TLV p=p2p(2,123,PHONE,identity.app,identity.fingerprint,text("hello"),0);
   if(!str(p.val(4)).equals(identity.app)||!str(p.val(6)).equals(expected)||!str(p.val(3)).equals(PHONE)||!str(p.val(5)).equals(PHONE_FP))throw new AssertionError("wire identity mismatch");
   String token=identity.tokenKey("fixture-device");
   if(previous!=null&&previous.equals(token))throw new AssertionError("identity credentials not isolated");
   previous=token;
   System.out.println("PASS private signed HAP #"+(1+i/2)+": actual key, package, manual roundtrip, wire fields and identity isolation");
  }
 }
}
