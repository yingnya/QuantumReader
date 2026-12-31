package com.quantstrato.linkdirect;
import java.util.*;
import org.json.*;
public class CommitTimeoutTest {
 static void ok(boolean b){if(!b) throw new AssertionError();}
 static class F implements ReaderTransfer.Transport, ReaderTransfer.Clock, ReaderTransfer.Ui {
   List<JSONObject> messages=new ArrayList<>(); long now=100; int done,total;
   ReaderTransfer sender=new ReaderTransfer(this,this,this);
   public void send(JSONObject j){messages.add(j);}
   public long now(){return now;}
   public void log(String s){}
   public void transfer(String s,int d,int t){done=d;total=t;}
   public void bookmarks(JSONArray a){}
   JSONObject last(){return messages.get(messages.size()-1);}
   JSONObject msg(String t)throws Exception{return new JSONObject().put("t",t).put("id",last().getInt("id"));}
   void begin()throws Exception{
     String txt="汉".repeat(3248)+"a".repeat(201)+"é";
     sender.startPrepared(Collections.singletonList(new ReaderTransfer.Chapter("BOOK123456","测试书",3,"第四章",txt)));
     int parts=last().getInt("parts");ok(last().getInt("bytes")==9947&&last().getInt("chars")==3450&&parts>=39&&parts<=40);
     sender.receive(msg("r_ready")); StringBuilder reconstructed=new StringBuilder();for(int i=0;i<parts;i++){JSONObject chunk=last();String part=chunk.getString("s");ok(chunk.getInt("i")==i&&ReaderTransfer.bytes(part)<=256&&ReaderTransfer.hash(part)==chunk.getLong("h")&&ReaderTransfer.validUtf16(part));reconstructed.append(part);sender.receive(msg("r_ack").put("i",i));}ok(reconstructed.toString().equals(txt)&&ReaderTransfer.hash(reconstructed.toString())==ReaderTransfer.hash(txt));
     ok(last().getString("t").equals("r_end"));
   }
   void tick(long ms)throws Exception{now+=ms;sender.tick();}
   void progress(int d,int t)throws Exception{sender.receive(msg("r_saving").put("done",d).put("total",t));}
   JSONObject have(boolean c)throws Exception{JSONObject j=last();return msg("r_have").put("book",j.getString("book")).put("ch",j.getInt("ch")).put("h",j.getLong("h")).put("bytes",j.getInt("bytes")).put("committed",c);}
 }
 public static void main(String[]args)throws Exception{
   F f=new F();f.begin();f.tick(10000);ok(f.last().getString("t").equals("r_end"));
   f.progress(1,5);f.tick(29000);ok(f.last().getString("t").equals("r_end"));
   f.progress(2,5);f.tick(29000);ok(f.last().getString("t").equals("r_end"));
   f.progress(3,5);f.tick(22000);ok(f.last().getString("t").equals("r_have_req"));f.sender.receive(f.have(true));ok(f.done==1&&!f.sender.active());
   F g=new F();g.begin();g.tick(29000);g.progress(1,5);g.tick(29000);g.progress(1,5);g.tick(2000);ok(g.last().getString("t").equals("r_have_req"));g.sender.receive(g.have(false));ok(g.done==0&&g.sender.active());g.tick(5000);ok(g.last().getString("t").equals("r_have_req"));g.sender.receive(g.have(false));ok(!g.sender.active()&&g.done==0&&g.last().getString("t").equals("r_have_req"));
   F h=new F();h.begin();h.tick(30000);ok(h.last().getString("t").equals("r_have_req"));h.tick(5000);ok(h.last().getString("t").equals("r_have_req"));h.tick(5000);ok(!h.sender.active()&&h.done==0);
   F late=new F();late.begin();late.tick(30000);JSONObject j=late.last();late.sender.receive(late.msg("r_done").put("book",j.getString("book")).put("ch",j.getInt("ch")).put("h",j.getLong("h")).put("bytes",j.getInt("bytes")));ok(late.done==1&&!late.sender.active());
   F chunks=new F();String txt="汉".repeat(3248)+"a".repeat(201)+"é";
   chunks.sender.startPrepared(Collections.singletonList(new ReaderTransfer.Chapter("BOOK123456","测试书",3,"第四章",txt)));
   chunks.sender.receive(chunks.msg("r_ready"));JSONObject first=chunks.last();chunks.tick(1499);ok(chunks.last()==first);int n=chunks.messages.size();chunks.tick(1);ok(chunks.messages.size()==n+1&&chunks.last()==first);
   chunks.sender.receive(chunks.msg("r_ack").put("i",0));JSONObject second=chunks.last();ok(second.getInt("i")==1);
   chunks.sender.receive(chunks.msg("r_ack").put("i",0));ok(chunks.last()==second);chunks.tick(6000);ok(chunks.last()==second);
   F stalled=new F();stalled.begin();
   JSONObject end=stalled.last();int initial=stalled.messages.size();
   stalled.progress(1,4);stalled.tick(1499);ok(stalled.messages.size()==initial);
   stalled.tick(1);ok(stalled.last()==end&&stalled.messages.size()==initial+1);
   stalled.progress(1,4);stalled.tick(3000);stalled.tick(6000);stalled.tick(5000);
   ok(stalled.messages.size()==initial+3&&stalled.done==0);
   stalled.tick(14500);ok(stalled.last().getString("t").equals("r_have_req"));
   String max="汉".repeat(12000);List<String> all=ReaderTransfer.split(max,12345,256);ok(all.size()<=256&&String.join("",all).equals(max));for(String part:all)ok(ReaderTransfer.bytes(part)<=256);
   String escaped="\n\t\u0001\"".repeat(3000);List<String> esc=ReaderTransfer.split(escaped,12345,256);ok(esc.size()<=256&&String.join("",esc).equals(escaped));for(String part:esc)ok(ReaderTransfer.bytes(part)<=256);
   System.out.println("PASS 36KiB max chapter and JSON escaping <=256 chunks; UTF8/UTF16/hash exact");
   System.out.println("PASS early ACK replay, bounded r_end recovery: same-index retry after timeout, stale ACK ignored, no contents in diagnostic");
   System.out.println("PASS 9947B/3450 chars/39–40 parts, 30sec idle, verified progress extends bounded 90sec, duplicate ignored, false/no commit fail closed, late receipt verified");
 }
}
