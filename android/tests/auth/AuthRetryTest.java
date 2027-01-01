package com.quantstrato.linkdirect;
public final class AuthRetryTest {
  static int n;
  static void check(boolean b,String label){if(!b)throw new AssertionError(label);System.out.println("PASS "+label);n++;}
  public static void main(String[] args){
    Exception group=new Exception("HiChain 组身份被拒绝（groupErrorMsg）");
    check(AuthRetry.stale(true,group),"cached group rejection");
    check(AuthRetry.stale(true,new Exception("手表令牌 验证失败；已停止")),"cached token verification failure");
    check(AuthRetry.stale(true,new Exception("返回 MAC 验证失败；已停止")),"cached return MAC failure");
    check(!AuthRetry.stale(false,group),"fresh PIN authentication rejection is not stale");
    check(!AuthRetry.stale(true,new Exception("请求超时")),"network timeout cannot clear token");
    check(!AuthRetry.stale(true,new Exception("HiChain errorCode=1")),"ambiguous error code cannot clear token");
    AuthRetry retry=new AuthRetry();
    retry.begin("watchA","peerA");
    check(!retry.take("watchB","peerA"),"different device");
    check(!retry.take("watchA","peerB"),"different HAP identity");
    check(retry.take("watchA","peerA"),"one matching retry");
    check(!retry.take("watchA","peerA"),"second refusal cannot loop");
    retry.cancel();
    check(!retry.take("watchA","peerA"),"cancel invalidates retry");
    retry.begin("watchA","peerA");
    check(retry.take("watchA","peerA"),"new user connection gets one attempt");
    System.out.println("PASS "+n+" guards");
  }
}
