package com.quantstrato.linkdirect;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import javax.net.ssl.HttpsURLConnection;

public final class GithubUpdateTest {
  static int passes;
  static String release(String tag) {
    return "{\"tag_name\":\""+tag+"\",\"draft\":false,\"prerelease\":false}";
  }
  static void assertState(GithubUpdate.Result result, GithubUpdate.State state, String name) {
    if (result.state != state) throw new AssertionError(name + ": " + result.state);
    System.out.println("PASS "+name);
    passes++;
  }
  static class FakeConnection extends HttpsURLConnection {
    final int code;
    final byte[] data;
    boolean disconnected;
    FakeConnection(int code, String body) throws Exception {
      super(new URL(GithubUpdate.API));
      this.code=code; this.data=body.getBytes(StandardCharsets.UTF_8);
    }
    public int getResponseCode() { return code; }
    public InputStream getInputStream() { return new ByteArrayInputStream(data); }
    public void disconnect() { disconnected=true; }
    public boolean usingProxy(){ return false; }
    public void connect(){}
    public String getCipherSuite(){return "";}
    public Certificate[] getLocalCertificates(){return null;}
    public Certificate[] getServerCertificates(){return null;}
  }
  public static void main(String[] args) throws Exception {
    String v="0.4.11";
    GithubUpdate.State newer=GithubUpdate.State.NEWER,current=GithubUpdate.State.CURRENT,unavailable=GithubUpdate.State.UNAVAILABLE;
    assertState(GithubUpdate.parse(release("v0.4.12"),v),newer,"newer");
    assertState(GithubUpdate.parse(release("v0.4.11"),v),current,"same");
    assertState(GithubUpdate.parse(release("v0.4.9"),v),current,"older not downgrade");
    assertState(GithubUpdate.parse(release("v0.10.0"),v),newer,"numeric minor");
    assertState(GithubUpdate.parse(release("v1.0.0"),v),newer,"numeric major");
    assertState(GithubUpdate.parse(release("v0.4.11+build.1"),v),current,"build metadata");
    assertState(GithubUpdate.parse(release("v0.4.12-beta.1"),v),unavailable,"prerelease tag");
    assertState(GithubUpdate.parse("{\"tag_name\":\"v0.4.12\",\"draft\":false,\"prerelease\":true}",v),unavailable,"prerelease flag");
    assertState(GithubUpdate.parse("{\"tag_name\":\"v0.4.12\",\"draft\":true,\"prerelease\":false}",v),unavailable,"draft");
    assertState(GithubUpdate.parse("bad",v),unavailable,"malformed");
    assertState(GithubUpdate.parse("{\"tag_name\":\"v0.4.99\"}",v),unavailable,"missing flags");
    assertState(GithubUpdate.parse(release("v9999999999999999.0.0"),v),unavailable,"oversized component");
    assertState(GithubUpdate.fetch(v,()->{throw new IOException("offline");}),unavailable,"offline");
    FakeConnection ok=new FakeConnection(200,release("v0.5.0"));
    assertState(GithubUpdate.fetch(v,()->ok),newer,"network response entry point");
    if(!ok.disconnected || ok.getConnectTimeout()!=8000 || ok.getReadTimeout()!=8000 || ok.getInstanceFollowRedirects())throw new AssertionError("connection bounds");
    for(int code:new int[]{301,403,404,429,500}){
      FakeConnection failure=new FakeConnection(code,release("v9.9.9"));
      assertState(GithubUpdate.fetch(v,()->failure),unavailable,"HTTP "+code);
      if(!failure.disconnected)throw new AssertionError("connection leak");
    }
    FakeConnection huge=new FakeConnection(200,new String(new char[GithubUpdate.MAX_BYTES+1]).replace('\0','x'));
    assertState(GithubUpdate.fetch(v,()->huge),unavailable,"response limit");
    String filename="QuantumReader-Android-v0.4.12.apk";
    String actual=GithubUpdate.REPO+"/releases/download/v0.4.12/"+filename;
    String withAsset=release("v0.4.12").replace("}",",\"assets\":[{\"name\":\""+filename+"\",\"browser_download_url\":\""+actual+"\"}]}");
    if(!GithubUpdate.parse(withAsset,v).apkUrl.equals(actual)) throw new AssertionError("asset matching");
    if(!GithubUpdate.parse(withAsset.replace("github.com/yingnya","evil.invalid/other"),v).apkUrl.isEmpty()) throw new AssertionError("external destination accepted");
    if(!GithubUpdate.parse(withAsset.replace(filename,"QuantumReader-Watch-1.0.46.hap"),v).apkUrl.isEmpty()) throw new AssertionError("watch asset accepted");
    if(!GithubUpdate.parse(withAsset.replace("download/v0.4.12/","download/v0.4.9/"),v).apkUrl.isEmpty()) throw new AssertionError("stale version accepted");
    passes+=4;
    System.out.println("PASS "+passes+" update tests");
  }
}
