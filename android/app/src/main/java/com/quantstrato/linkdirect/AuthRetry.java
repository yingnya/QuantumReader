package com.quantstrato.linkdirect;

/** Main-thread, one retry per connection attempt, only for an explicitly rejected saved token. */
final class AuthRetry {
  private String address, fingerprint;
  private boolean used;
  void begin(String address, String fingerprint) {
    this.address=address; this.fingerprint=fingerprint; used=false;
  }
  void cancel() { address=null; fingerprint=null; used=false; }
  boolean take(String address, String fingerprint) {
    if (used || this.address==null || this.fingerprint==null ||
        !this.address.equals(address) || !this.fingerprint.equals(fingerprint)) return false;
    used=true; return true;
  }
  static boolean stale(boolean saved, Exception error) {
    if (!saved || error==null || error.getMessage()==null) return false;
    String m=error.getMessage();
    return "HiChain 组身份被拒绝（groupErrorMsg）".equals(m) ||
        "手表令牌 验证失败；已停止".equals(m) ||
        "返回 MAC 验证失败；已停止".equals(m);
  }
}
