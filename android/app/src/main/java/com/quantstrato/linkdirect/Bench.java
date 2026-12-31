package com.quantstrato.linkdirect;

import org.json.JSONObject;
import java.util.Arrays;
import java.util.Locale;

/** Application-level goodput benchmark. All methods run on the link's single worker. */
final class Bench {
 interface Transport { void send(JSONObject m) throws Exception; }
 interface Clock { long now(); }
 interface Ui { void state(String s); void log(String s); default void onStopped(){} default void onResult(double bytesPerSecond,String dir){} }
 private final Transport tx;private final Clock clock;private final Ui ui;
 private int id, len, n, next, retry, retries, errors, duplicates;
 private String dir;private long start, end, deadline, startedAt;
 private boolean active, ready, waitingDone;
 private int counter=1000000;
 Bench(Transport tx,Clock clock,Ui ui){this.tx=tx;this.clock=clock;this.ui=ui;}
 boolean active(){return active;}
 static String payload(int i,int len){char[] a=new char[len];Arrays.fill(a,(char)('A'+i%26));return new String(a);}
 static String rate(long bytes,long ms){double bps=1000.0*bytes/Math.max(1,ms);return String.format(Locale.ROOT,"%.2f KiB/s · %.1f kbit/s",bps/1024,bps*8/1000);}
 private JSONObject message(String type)throws Exception{return new JSONObject().put("t",type).put("id",id);}
 void start(String dir,int len,int n)throws Exception{
  if(active){ui.log("测速正在进行，请先完成或取消");return;}
  if((!"down".equals(dir)&&!"up".equals(dir))||!(len==256||len==512||len==800)||!(n==20||n==50))throw new IllegalArgumentException("invalid benchmark");
  this.dir=dir;this.len=len;this.n=n;id=(int)((System.currentTimeMillis()+(++counter))%2000000000L)+1;
  next=retry=retries=errors=duplicates=0;start=end=0;ready=waitingDone=false;active=true;
  startedAt=clock.now();deadline=startedAt+8000;
  ui.state(direction()+" · 等待手表就绪");
  try{tx.send(message("bench_start").put("dir",dir).put("len",len).put("n",n));}catch(Exception e){active=false;throw e;}
 }
 private String direction(){return "down".equals(dir)?"手机 → 手表":"手表 → 手机";}
 void receive(JSONObject j)throws Exception{
  if(!active||j.optInt("id",0)!=id)return;
  String t=j.optString("t");
  if("bench_cancel".equals(t)){active=false;ui.state(direction()+" · 对端停止");ui.onStopped();ui.log("测试未完成，已确认 "+(next*len)+"／"+(len*n)+" B");return;}
  if("bench_ready".equals(t)){
   if(ready||waitingDone)return;ready=true;
   if("down".equals(dir)){start=clock.now();sendChunk();}else{deadline=clock.now()+10000;ui.state(direction()+" · 等待数据");}
  }else if("bench_ack".equals(t)&&"down".equals(dir)&&ready&&!waitingDone){
   int i=j.optInt("i",-1);
   if(i!=next){if(i<next&&i>=0)duplicates++;else errors++;return;}
   next++;retry=0;progress();
   if(next==n){
    end=clock.now();long ms=Math.max(1,end-start);int bytes=n*len;
    tx.send(message("bench_done").put("bytes",bytes).put("ms",ms).put("retries",retries).put("errors",errors));
    active=false;result(bytes,ms,retries,errors,duplicates);
   }else sendChunk();
  }else if("bench_data".equals(t)&&"up".equals(dir)){
   int i=j.optInt("i",-1);String data=j.optString("data","");
   if(i<0||i>=n||data.length()!=len||!data.equals(payload(i,len))||i>next){errors++;ui.log("块校验/顺序错误；等待重传");return;}
   if(i<next){duplicates++;tx.send(message("bench_ack").put("i",i));deadline=clock.now()+10000;return;}
   ready=true;if(next==0)start=clock.now();next++;end=clock.now();
   tx.send(message("bench_ack").put("i",i));progress();deadline=clock.now()+10000;
   if(next==n){waitingDone=true;ui.state(direction()+" · "+(next*len)+" B 全部校验，等待手表报告");}
  }else if("bench_done".equals(t)&&"up".equals(dir)&&waitingDone){
   int bytes=j.optInt("bytes",-1),r=j.optInt("retries",-1),e=j.optInt("errors",-1);long ms=j.optLong("ms",-1);
   if(bytes!=len*n||ms<=0||ms>600000||r<0||e<0){errors++;ui.log("手表报告不合法，未声称成功");cancel();return;}
   active=false;result(bytes,ms,r,errors+e,duplicates);
   ui.log("手机接收窗口："+Math.max(1,end-start)+" ms；"+rate(bytes,Math.max(1,end-start))+"（首包到末包）");
  }
 }
 private void sendChunk()throws Exception{
  tx.send(message("bench_data").put("i",next).put("data",payload(next,len)));
  deadline=clock.now()+3000;
 }
 private void progress(){ui.state(direction()+" · "+next+"/"+n+" 块 · "+(next*len)+" B");}
 private void result(int bytes,long ms,int retries,int errors,int duplicates){
  String s=direction()+" · "+bytes+" B / "+ms+" ms\n"+rate(bytes,ms)+"\n重传 "+retries+" · 校验错误 "+errors+" · 重复 "+duplicates;
  ui.state(s);ui.log("测速完成: "+s.replace("\n"," | "));ui.onResult(1000.0*bytes/Math.max(1,ms),dir);
 }
 void tick()throws Exception{
  if(!active)return;long now=clock.now();
  if(now-startedAt>300000){ui.log("测速达到5分钟上限");cancel();return;}
  if(now<deadline)return;
  if(!ready){ui.log("手表未响应测速握手；确认 HAP 1.0.16 已打开");cancel();}
  else if("down".equals(dir)&&!waitingDone&&next<n&&retry<2){retry++;retries++;ui.log("第 "+(next+1)+" 块 ACK 超时，重传 "+retry);sendChunk();}
  else{ui.log("超时；已确认 "+next+"/"+n+" 块，不计为完成");cancel();}
 }
 void cancel()throws Exception{if(!active)return;active=false;try{tx.send(message("bench_cancel"));}finally{ui.state(direction()+" · 已停止："+(next*len)+" B");ui.onStopped();}}
 void disconnect(){if(active){active=false;ui.log("连接断开，测速未完成");}}
}
