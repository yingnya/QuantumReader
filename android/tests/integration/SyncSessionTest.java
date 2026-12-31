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
  boolean done, ok, gotPoint, gotMark;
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

  public void state(String s, int n) {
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
      while ((!out.isEmpty() || !done) && guard++ < 1000) {
        if(out.isEmpty()){JSONObject response=exchange(peer,input,new JSONObject().put("t","advance"));now+=500;if(response.has("t"))task.receive(response);task.tick();continue;}
        JSONObject m = out.remove();
        if ("r_start".equals(m.getString("t"))) {sent.add(m.getInt("ch"));if(stored==3){if(m.getInt("bytes")!=9947||m.getInt("chars")!=3450||m.getInt("parts")!=40||m.getLong("h")!=143832721L)throw new AssertionError(m);}}
        JSONObject response = exchange(peer, input, m);
        if (loseReceipt && response.optString("t").equals("r_done")) {
          loseReceipt = false;
          now += 31000;
          task.tick();
        } else if (response.has("t")) task.receive(response);
      }
      if(stored==3)System.out.println("simulated elapsed="+now+"ms");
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
        if (sent.size() > 0 && report.optInt("count", 6) != (stored==3?3449:6)) throw new AssertionError(report);
      }
      System.out.println("PASS stored=" + stored + " missing=" + sent + " " + message);
    } finally {
      peer.destroy();
    }
  }

  static String exactLong(){
    String out="甲".repeat(3247)+"😀é"+"a".repeat(193)+"#' ;$-&";if(out.length()!=3450||ReaderTransfer.bytes(out)!=9947||ReaderTransfer.hash(out)!=143832721L)throw new AssertionError("bad test input");return out;
  }
  public static void main(String[] args) throws Exception {
    root = Files.createTempDirectory("reader-roundtrip").toFile();
    try {
      artwork =
          Base64.getUrlEncoder()
              .encodeToString(
                  Files.readAllBytes(
                      Paths.get("../Watch/entry/src/main/js/default/common/ui/bookmark.png")));
      // Supply a PNG within the wire size limits.
      List<BookStore.Chapter> chapters = new ArrayList<>();
      for (int n = 0; n < 250; n++) {
        String s = n==3?exactLong():"内容" + n + "😀";
        File file = new File(root, n + ".txt");
        Files.write(file.toPath(), s.getBytes("UTF-8"));
        chapters.add(new BookStore.Chapter(n, "章节" + n, s.length(), ReaderTransfer.bytes(s), file));
      }
      book = new BookStore.Book(new File(root, ID), "整本书名", chapters, "EPUB");
      new SyncSessionTest().run(3,2,-1,1,false,false,3);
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
