package com.quantstrato.linkdirect;
import org.json.*;
import java.util.*;
public class ReaderTransferTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static class F implements ReaderTransfer.Transport,ReaderTransfer.Clock,ReaderTransfer.Ui {
  List<JSONObject> out=new ArrayList<>();long now=1000;int done,total;String state="";JSONArray marks;JSONObject capacity;public void capacity(JSONObject x){capacity=x;}
  ReaderTransfer r=new ReaderTransfer(this,this,this);
  public void send(JSONObject m){out.add(m);}
  public long now(){return now;}
  public void log(String s){}
  public void transfer(String s,int d,int t){state=s;done=d;total=t;}
  public void bookmarks(JSONArray a){marks=a;}
  JSONObject last(){return out.get(out.size()-1);}
  JSONObject reply(String t,int id)throws Exception{return new JSONObject().put("t",t).put("id",id);}
 }
 public static void main(String[] args)throws Exception {
  StringBuilder b=new StringBuilder();for(int i=0;i<400;i++)b.append("第一段🙂\n\n第二段\\\" / ").append(i).append('\n');
  String txt=b.toString();ok(txt.length()<12000);
  F f=new F();ReaderTransfer.Chapter ch=new ReaderTransfer.Chapter("BOOK123456","测试书",7,"第八章",txt);
  String small="另一个章节\n\n正文";ReaderTransfer.Chapter next=new ReaderTransfer.Chapter("BOOK123456","测试书",8,"第九章",small);
  f.r.start(Arrays.asList(ch,next));int id=f.last().getInt("id");ok(f.last().getString("t").equals("r_have_req"));f.r.receive(f.reply("r_have",id).put("book",ch.book).put("ch",ch.ch).put("bytes",ReaderTransfer.bytes(txt)).put("h",ReaderTransfer.hash(txt)).put("committed",false));int n=f.last().getInt("parts");
  ok(f.last().getLong("h")==ReaderTransfer.hash(txt)&&f.last().getInt("chars")==txt.length()&&f.last().getInt("bytes")==ReaderTransfer.bytes(txt));
  f.r.receive(f.reply("r_ready",id));StringBuilder reconstructed=new StringBuilder();
  f.now+=3100;f.r.tick();ok(f.last().getInt("i")==0);
  for(int i=0;i<n;i++){
   JSONObject m=f.last();String s=m.getString("s");ok(m.getInt("i")==i&&ReaderTransfer.validUtf16(s)&&m.getLong("h")==ReaderTransfer.hash(s)&&ReaderTransfer.bytes(m.toString())<=900);
   reconstructed.append(s);f.r.receive(f.reply("r_ack",id).put("i",i));
  }
  ok(reconstructed.toString().equals(txt)&&f.last().getString("t").equals("r_end"));f.now+=8100;f.r.tick();ok(f.last().getString("t").equals("r_have_req"));
  f.r.receive(f.reply("r_have",id).put("book",ch.book).put("ch",ch.ch).put("bytes",ReaderTransfer.bytes(txt)).put("h",ReaderTransfer.hash(txt)).put("committed",true));ok(f.done==1);
  id=f.last().getInt("id");f.r.receive(f.reply("r_have",id).put("book",next.book).put("ch",next.ch).put("bytes",ReaderTransfer.bytes(small)).put("h",ReaderTransfer.hash(small)).put("committed",true));
  ok(f.done==2&&!f.r.active()&&f.state.contains("完成"));
  f.r.requestBookmarks();id=f.last().getInt("id");JSONArray marks=new JSONArray().put(new JSONObject().put("book","builtin").put("ch",310).put("p",33)).put(new JSONObject().put("book","builtin").put("ch",310).put("p",33));
  f.r.receive(f.reply("r_bookmarks",id).put("items",marks));ok(f.marks.length()==1);
  f.r.syncBookmarks(marks);ok(f.last().getJSONArray("items").length()==1);
  F fail=new F();fail.r.start(Collections.singletonList(ch));id=fail.last().getInt("id");fail.now+=3100;fail.r.tick();ok(fail.last().getString("t").equals("r_start"));fail.r.receive(fail.reply("r_ready",id));for(int i=0;i<3;i++){fail.now+=3100;fail.r.tick();}ok(!fail.r.active()&&fail.last().getString("t").equals("r_cancel"));
  ok(!ReaderTransfer.validUtf16("\ud800")&&!ReaderTransfer.validUtf16("\udc00"));
  // escape-heavy, UTF-8 edge cases, exact reconstruction, no split surrogate.
  String s=String.join("",Collections.nCopies(1000,"\n\"\\/🙂"));StringBuilder joined=new StringBuilder();for(String part:ReaderTransfer.split(s,1)){joined.append(part);ok(ReaderTransfer.validUtf16(part));}ok(s.contentEquals(joined));
  F mismatch=new F();mismatch.r.start(Collections.singletonList(ch));id=mismatch.last().getInt("id");mismatch.r.receive(mismatch.reply("r_have",id).put("book",ch.book).put("ch",ch.ch).put("bytes",ReaderTransfer.bytes(txt)).put("h",111).put("committed",true));ok(!mismatch.r.active());
  f.r.requestCapacity();id=f.last().getInt("id");f.r.receive(f.reply("r_status",id).put("usedBytes",123).put("capacityKnown",false));ok(f.capacity.getInt("usedBytes")==123);
  System.out.println("PASS: rolling31, UTF8+emoji+blank lines, 2 chapters, 512B/900B chunks, retry/end replay, bookmarks merge, timeout");
 }
}
