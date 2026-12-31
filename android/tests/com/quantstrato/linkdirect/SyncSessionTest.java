package com.quantstrato.linkdirect;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public class SyncSessionTest implements SyncSession.Ui {
  static final String ID = "ReaderTest01";
  static File root;
  static BookStore.Book book;
  static String artwork;
  boolean done, ok, gotPoint, gotMark, unknownPrep, finitePrep, sentState;
  int lastCheck;
  boolean firstPackets;
  public void starting(String message,int percent){
    if(percent<0||percent>=5)throw new AssertionError("invalid startup percentage");
    firstPackets=true;
    state(message,percent);
  }
  String message;
  long now = 100;
  List<Integer> sent = new ArrayList<>();
  Queue<JSONObject> out = new ArrayDeque<>();

  public void progress(JSONObject point) {
    gotPoint = ID.equals(point.optString("book"));
  }

  public void bookmarks(JSONArray a) {
    gotMark = a.length() == 1;
  }

  public void preparing(String s,int d,int total){
    if(total<0){if(d!=0)throw new AssertionError(s);unknownPrep=true;return;}
    if(total<1||d<0||d>total)throw new AssertionError(s);
    finitePrep=true;
    if(s.startsWith("核对")){if(d<lastCheck)throw new AssertionError("nonmonotonic prepare");lastCheck=d;}
  }

  public void state(String s, int n) {
    if(s.startsWith("分片初始化完成")||s.startsWith("发送"))sentState=true;
    if (n < 0 || n > 100) throw new AssertionError(s);
  }

  public void finished(boolean success, String s) {
    ok = success;
    done = true;
    message = s;
  }

  static JSONObject exchange(Process peer, BufferedReader reader, JSONObject m) throws Exception {
    if (ReaderTransfer.bytes(m.toString()) > 1000)
      throw new AssertionError("oversized " + m.optString("t"));
    peer.getOutputStream().write((m.toString() + "\n").getBytes("UTF-8"));
    peer.getOutputStream().flush();
    String line = reader.readLine();
    if (line == null) throw new AssertionError("peer terminated");
    return new JSONObject(line);
  }

  void run(
      int stored,
      int point,
      int hole,
      int reserve,
      boolean fail,
      boolean loseReceipt,
      int... expected)
      throws Exception {
    Process peer =
        new ProcessBuilder("node", "../Watch/tests/sync-peer.cjs")
            .redirectError(ProcessBuilder.Redirect.INHERIT)
            .start();
    try (BufferedReader input =
        new BufferedReader(new InputStreamReader(peer.getInputStream(), "UTF-8"))) {
      exchange(
          peer,
          input,
          new JSONObject()
              .put("t", "setup")
              .put("book", ID)
              .put("stored", stored)
              .put("hole", hole)
              .put("point", point)
              .put("fail", fail));
      JSONArray marks =
          new JSONArray().put(new JSONObject().put("book", ID).put("ch", 2).put("p", 1));
      JSONObject job =
          reserve == 0 ? new JSONObject().put("book", ID).put("from", 200).put("end", 203) : null;
      SyncSession task =
          new SyncSession(
              out::add,
              () -> now,
              this,
              Collections.singletonList(book),
              marks,
              job,
              reserve,
              b -> artwork);
      task.start(true);
      int guard = 0;
      while (!out.isEmpty() && guard++ < 500) {
        JSONObject m = out.remove();
        if ("r_start".equals(m.getString("t"))) sent.add(m.getInt("ch"));
        JSONObject response = exchange(peer, input, m);
        if (loseReceipt && response.optString("t").equals("r_done")) {
          loseReceipt = false;
          now += 31000;
          task.tick();
        } else if (response.has("t")) task.receive(response);
      }
      if ((!sent.isEmpty()&&!firstPackets)||!unknownPrep || !finitePrep || !sentState) throw new AssertionError("missing initialization states");
      if (!done
          || ok == fail
          || !gotPoint
          || !gotMark
          || !Arrays.equals(expected, sent.stream().mapToInt(x -> x).toArray()))
        throw new AssertionError(message + " " + sent + " expected " + Arrays.toString(expected));
      JSONObject report =
          exchange(peer, input, new JSONObject().put("t", "inspect").put("book", ID));
      if (!report.getBoolean("offline")
          || !report.getBoolean("completed")
          || !report.getString("result").equals(fail ? "同步失败" : "同步完成"))
        throw new AssertionError(report);
      if (!fail) {
        if (report.getInt("marks") != 2
            || !report.getBoolean("art")
            || report.getInt("total") != stored - (hole >= 0 ? 1 : 0) + sent.size())
          throw new AssertionError(report);
        if (sent.size() > 0 && report.optInt("count", 6) != 6) throw new AssertionError(report);
      }
      System.out.println("PASS stored=" + stored + " missing=" + sent + " " + message);
    } finally {
      peer.destroy();
    }
  }

  static void lostWatchTimers() throws Exception {
    Process peer = new ProcessBuilder("node", "../Watch/tests/sync-peer.cjs")
        .redirectError(ProcessBuilder.Redirect.INHERIT).start();
    try (BufferedReader input = new BufferedReader(new InputStreamReader(peer.getInputStream(), "UTF-8"))) {
      exchange(peer,input,new JSONObject().put("t","setup").put("book",ID).put("stored",0).put("point",0));
      String body="甲".repeat(71)+"a".repeat(155);
      exchange(peer,input,new JSONObject().put("t","r_batch").put("id",777)
          .put("book",ID).put("title","整本书名").put("chs",new JSONArray().put(0))
          .put("bytes",368).put("art",0).put("hash",0));
      SyncSessionTest f=new SyncSessionTest();
      ReaderTransfer sender=new ReaderTransfer(m->f.out.add(new JSONObject(m.toString())),()->f.now,
          new ReaderTransfer.Ui(){
            public void log(String msg){}
            public void bookmarks(JSONArray items){}
            public void transfer(String label,int done,int total){f.done=done==1;}
          });
      sender.startPrepared(Collections.singletonList(new ReaderTransfer.Chapter(ID,"整本书名",0,"首章",body)));
      for(int step=0;step<20 && sender.active();step++){
        if(f.out.isEmpty()){f.now+=1500;sender.tick();continue;}
        JSONObject m=f.out.remove();
        if(m.getString("t").equals("r_start"))m.put("batch",777);
        m.put("dropTimers",true);
        JSONObject reply=exchange(peer,input,m);
        if(reply.has("t"))sender.receive(reply);
      }
      if(!f.done||sender.active()||f.now>=15000)throw new AssertionError("lost timer recovery");
      JSONObject result=exchange(peer,input,new JSONObject().put("t","r_finish").put("id",888)
          .put("batch",777).put("bytes",368).put("count",1));
      if(!"r_finished".equals(result.optString("t")))throw new AssertionError(result);
      JSONObject report=exchange(peer,input,new JSONObject().put("t","inspect").put("book",ID));
      if(report.getInt("bodyWrites")!=2||report.getInt("catalogWrites")!=1)throw new AssertionError(report);
      System.out.println("PASS 368 B / 2 packets, lost read + catalog start + verify timers, exactly one catalog append");
    }finally{peer.destroy();}
  }

  public static void main(String[] args) throws Exception {
    lostWatchTimers();
    root = Files.createTempDirectory("reader-roundtrip").toFile();
    try {
      artwork = "12f".repeat(432);
      List<BookStore.Chapter> chapters = new ArrayList<>();
      for (int n = 0; n < 250; n++) {
        String s = "内容" + n + "😀";
        File file = new File(root, n + ".txt");
        Files.write(file.toPath(), s.getBytes("UTF-8"));
        chapters.add(new BookStore.Chapter(n, "章节" + n, s.length(), ReaderTransfer.bytes(s), file));
      }
      book = new BookStore.Book(new File(root, ID), "整本书名", chapters, "EPUB");
      new SyncSessionTest()
          .run(200, 199, -1, 10, false, true, 200, 201, 202, 203, 204, 205, 206, 207, 208, 209);
      new SyncSessionTest().run(220, 199, -1, 10, false, false);
      new SyncSessionTest().run(205, 199, -1, 10, false, false, 205, 206, 207, 208, 209);
      new SyncSessionTest().run(220, 199, 204, 10, false, false, 204);
      new SyncSessionTest().run(249, 248, -1, 4, false, false, 249);
      new SyncSessionTest().run(201, 100, -1, 0, false, false, 201, 202);
      new SyncSessionTest().run(200, 199, -1, 10, true, false, 200);
      SyncSessionTest f = new SyncSessionTest();
      SyncSession task =
          new SyncSession(
              f.out::add,
              () -> f.now,
              f,
              Collections.singletonList(book),
              new JSONArray(),
              null,
              10,
              b -> "");
      task.start(true);
      for (int i = 0; i < 3; i++) {
        f.now += 6000;
        task.tick();
      }
      if (!f.done || f.ok || task.active()) throw new AssertionError("timeout");
      System.out.println("PASS sync timeout");
    } finally {
      BookStore.wipe(root);
    }
  }
}
