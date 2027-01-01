package com.quantstrato.linkdirect;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static com.quantstrato.linkdirect.Protocol.*;
public class HapIdentityTest {
 static void check(boolean b,String s){if(!b)throw new AssertionError(s);System.out.println("PASS "+s);}
 public static void main(String[] args)throws Exception{
  Path fixtures=Paths.get(args[0]);String expected=new String(Files.readAllBytes(fixtures.resolve("expected.txt")),"UTF-8");
  HapIdentity identity=null;
  for(String f:new String[]{"formal-sha256.hap","formal-sha384.hap","formal-sha512.hap"}){
    try(InputStream in=Files.newInputStream(fixtures.resolve(f))){identity=HapIdentity.read(in);}
    check(identity.app.equals("com.quantstrato.reader")&&identity.fingerprint.equals(expected),"independent EC signer "+f);
  }
  for(String f:new String[]{"wrong-package.hap","wrong-profile-cert.hap","tampered.hap"}){
    try(InputStream in=Files.newInputStream(fixtures.resolve(f))){HapIdentity.read(in);throw new AssertionError("accepted "+f);}
    catch(IOException e){check(true,"reject "+f);}
  }
  String key=identity.tokenKey("deviceA");
  check(!key.equals("token_deviceA"),"legacy device-only key never read");
  check(!key.equals(identity.tokenKey("deviceB")),"device isolation");
  check(HapIdentity.manual(expected).fingerprint.equals(expected),"manual validation roundtrip");
  try{HapIdentity.manual("");throw new AssertionError();}catch(IOException e){check(true,"empty/missing identity rejected");}
  TLV body=p2p(2,123,PHONE,identity.app,identity.fingerprint,text("hello"),0);
  check(str(body.val(4)).equals(identity.app)&&str(body.val(6)).equals(expected),"P2P actual dynamically selected package and public key");
  check(str(body.val(3)).equals(PHONE)&&str(body.val(5)).equals(PHONE_FP),"unchanged logical phone identity");
  if(args.length>=3){
    HapIdentity test=HapIdentity.read(new FileInputStream(args[1]));
    check(!test.fingerprint.equals(identity.fingerprint)&&!test.tokenKey("deviceA").equals(key),"different actual installed identity cannot reuse credentials");
    check(test.app.equals("com.quantstrato.textprobe"),"actual successful test HAP package");
    try{HapIdentity.read(new FileInputStream(args[2]));throw new AssertionError();}catch(IOException e){check(true,"unsigned release HAP rejected");}
  }
 }
}
