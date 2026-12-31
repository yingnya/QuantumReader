package com.quantstrato.linkdirect;
import org.json.JSONObject;
import java.util.*;
public class BenchTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static class Fixture implements Bench.Clock,Bench.Ui,Bench.Transport{
  long ms=1000;String status="",logs="";List<JSONObject> out=new ArrayList<>();Bench bench=new Bench(this,this,this);
  public long now(){return ms;}public void state(String s){status=s;}public void log(String s){logs+=s+"\n";}public void send(JSONObject j){out.add(j);}
  JSONObject last(){return out.get(out.size()-1);}
  JSONObject msg(String t,int id)throws Exception{return new JSONObject().put("t",t).put("id",id);}
 }
 public static void main(String[] args)throws Exception{
  Fixture d=new Fixture();d.bench.start("down",800,50);int id=d.last().getInt("id");d.bench.receive(d.msg("bench_ready",id));
  check(d.last().getString("data").length()==800);
  d.ms+=3100;d.bench.tick();check(d.last().getInt("i")==0);
  d.bench.receive(d.msg("bench_ack",id+1).put("i",0));check(d.last().getInt("i")==0);
  for(int i=0;i<50;i++){check(d.last().getInt("i")==i);check(d.last().getString("data").equals(Bench.payload(i,800)));d.ms+=50;d.bench.receive(d.msg("bench_ack",id).put("i",i));}
  check(!d.bench.active());check(d.last().getString("t").equals("bench_done")&&d.last().getInt("bytes")==40000&&d.last().getInt("retries")==1);check(d.status.contains("40000 B"));
  Fixture u=new Fixture();u.bench.start("up",256,20);id=u.last().getInt("id");u.bench.receive(u.msg("bench_ready",id));
  u.bench.receive(u.msg("bench_data",id).put("i",0).put("data","bad"));
  for(int i=0;i<20;i++){u.ms+=50;JSONObject m=u.msg("bench_data",id).put("i",i).put("data",Bench.payload(i,256));u.bench.receive(m);check(u.last().getInt("i")==i);if(i==3){u.bench.receive(m);check(u.last().getInt("i")==i);}}
  check(u.bench.active());u.bench.receive(u.msg("bench_done",id).put("bytes",5120).put("ms",1100).put("retries",1).put("errors",0));
  check(!u.bench.active());check(u.status.contains("5120 B")&&u.status.contains("重传 1")&&u.status.contains("校验错误 1")&&u.status.contains("重复 1"));
  Fixture x=new Fixture();x.bench.start("down",512,20);x.ms+=9000;x.bench.tick();check(!x.bench.active()&&x.last().getString("t").equals("bench_cancel"));
  Fixture y=new Fixture();y.bench.start("down",512,20);id=y.last().getInt("id");y.bench.receive(y.msg("bench_ready",id));for(int i=0;i<3;i++){y.ms+=3100;y.bench.tick();}check(!y.bench.active()&&y.last().getString("t").equals("bench_cancel"));
  System.out.println("PASS: downlink 40KB, uplink 5KB, repeated packet/ACK, invalid data, timeout, retry cap, no fake result");
 }
}
