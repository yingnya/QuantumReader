package com.quantstrato.linkdirect;

import java.util.*;
import org.json.*;

/** A single job on the existing serial link worker. All chapter numbers are zero-based. */
final class SyncSession {
  interface Ui {
    void progress(JSONObject point);

    void bookmarks(JSONArray items);

    void state(String message, int percent);

    default void starting(String message, int percent) {
      state(message, percent);
    }

    // Local presentation only; unknown total is signaled with -1.
    default void preparing(String message,int done,int total) {
      state(message,total>0?Math.min(100,done*100/total):0);
    }

    default void log(String message) {}

    void finished(boolean ok, String message);
  }

  interface Cover {
    String encode(BookStore.Book book);
  }

  private final ReaderTransfer.Transport transport;
  private final ReaderTransfer.Clock clock;
  private final ReaderTransfer sender;
  private final Ui ui;
  private final Cover cover;
  private final List<BookStore.Book> books;
  private final JSONArray localMarks;
  private final int reserve;
  private final JSONObject job;
  private final List<ReaderTransfer.Chapter> missing = new ArrayList<>();
  private final List<ReaderTransfer.Chapter> candidates = new ArrayList<>();
  private BookStore.Book book;
  private JSONObject pending;
  private String expected, artwork = "", note = "";
  private long deadline;
  private int retries, index, bytes, batch, coverOffset;
  private boolean active = true, sending, legacy, sendArtwork;
  private static final java.util.concurrent.atomic.AtomicInteger ids =
      new java.util.concurrent.atomic.AtomicInteger(
          (int) (System.currentTimeMillis() % 1000000000) + 1);

  SyncSession(
      ReaderTransfer.Transport transport,
      ReaderTransfer.Clock clock,
      Ui ui,
      List<BookStore.Book> books,
      JSONArray marks,
      JSONObject job,
      int reserve,
      Cover cover) {
    this.transport = transport;
    this.clock = clock;
    this.ui = ui;
    this.books = books;
    this.localMarks = marks;
    this.job = job;
    this.reserve = reserve;
    this.cover = cover;
    sender =
        new ReaderTransfer(
            this::sendChapter,
            clock,
            new ReaderTransfer.Ui() {
              public void log(String message) {
                ui.log(message);
              }

              public void bookmarks(JSONArray items) {}

              public void transfer(String message, int done, int total) {
                if (!active) return;
                int percent = sender.percent();
                String status = message + " · " + done + "/" + total;
                if (sender.active() && percent < 5) ui.starting(status, percent);
                else ui.state(status, percent);
                if (!sender.active()) {
                  if (done != total || total == 0) fail(message);
                  else if (legacy) finish(true, "旧版传输完成 · " + done + " 章");
                  else
                    try {
                      endBatch();
                    } catch (Exception ex) {
                      fail("无法确认同步结果");
                    }
                }
              }
            });
  }

  boolean active() {
    return active;
  }

  private JSONObject message(String type) throws JSONException {
    return new JSONObject().put("t", type).put("id", ids.incrementAndGet());
  }

  private void sendChapter(JSONObject m) throws Exception {
    if (!legacy && "r_start".equals(m.optString("t"))) {
      m.put("batch", batch);
      for (ReaderTransfer.Chapter c : missing)
        if (c.ch == m.getInt("ch")) m.put("count", c.text.codePointCount(0, c.text.length()));
    }
    transport.send(m);
  }

  private void request(JSONObject msg, String reply) throws Exception {
    pending = msg;
    expected = reply;
    retries = 0;
    deadline = clock.now() + 5000;
    transport.send(msg);
  }

  void start(boolean modern) throws Exception {
    if (!modern) {
      if (job == null) {
        fail("请更新手表端后再同步进度");
        return;
      }
      legacy = true;
      prepare(null);
      sending = true;
      sender.start(candidates);
      return;
    }
    ui.preparing("读取手表进度",0,-1);
    request(message("r_sync_req"), "r_sync_state");
  }

  private void prepare(JSONObject point) throws Exception {
    ui.preparing("读取待同步章节",0,-1);
    String key = job != null ? job.getString("book") : point != null ? point.getString("book") : "";
    for (BookStore.Book b : books)
      if (b.id.equals(key)) {
        book = b;
        break;
      }
    if (book == null) {
      if (job != null) throw new IllegalArgumentException("本机已移除该书");
      if (point != null) note = " · 手机缺少当前书籍";
      return;
    }
    int from = job != null ? job.getInt("from") : point.getInt("ch") + 1;
    int end = job != null ? job.getInt("end") : Math.min(book.chapters.size(), from + reserve);
    if (job == null && from >= end) return;
    if (from < 0 || end <= from || end > book.chapters.size() || end - from > BookStore.MAX_BATCH)
      throw new IllegalArgumentException("分片范围无效");
    int total=end-from;
    ui.preparing("读取待同步章节",0,total);
    long lastUpdate=clock.now();
    for (int i = from; i < end; i++) {
      BookStore.Chapter c = book.chapters.get(i);
      candidates.add(new ReaderTransfer.Chapter(book.id, book.title, i, c.title, c.text()));
      long now=clock.now();
      if(i+1==end || now-lastUpdate>=100){
        ui.preparing("读取待同步章节",i-from+1,total);
        lastUpdate=now;
      }
    }
  }

  private void checkNext() throws Exception {
    if (index == candidates.size()) {
      ui.preparing("准备发送分片",0,-1);
      bytes = 0;
      JSONArray numbers = new JSONArray();
      for (ReaderTransfer.Chapter c : missing) {
        bytes += ReaderTransfer.bytes(c.text);
        numbers.put(c.ch);
      }
      if (book != null && !candidates.isEmpty()) artwork = cover.encode(book);
      JSONObject start =
          message("r_batch")
              .put("book", book == null ? "" : book.id)
              .put("title", book == null ? "" : book.title)
              .put("chs", numbers)
              .put("bytes", bytes)
              .put("art", artwork.length())
              .put("artFormat", "rgb444")
              .put("hash", ReaderTransfer.hash(artwork));
      batch = start.getInt("id");
      request(start, "r_batch_ready");
      return;
    }
    ReaderTransfer.Chapter c = candidates.get(index);
    ui.preparing("核对手表已有章节",index,candidates.size());
    JSONObject check = message("r_have_req").put("book", c.book).put("ch", c.ch);
    if (job != null) check.put("ct", c.ct);
    request(
        check.put("bytes", ReaderTransfer.bytes(c.text)).put("h", ReaderTransfer.hash(c.text)),
        "r_have");
  }

  private void sendArt() throws Exception {
    ui.state("发送封面",0);
    int end = Math.min(artwork.length(), coverOffset + 512);
    request(
        message("r_art")
            .put("batch", batch)
            .put("off", coverOffset)
            .put("data", artwork.substring(coverOffset, end)),
        "r_art_ack");
  }

  private void sendMissing() throws Exception {
    if (missing.isEmpty()) {
      endBatch();
      return;
    }
    sending = true;
    sender.startPrepared(missing);
  }

  private void endBatch() throws Exception {
    sending = false;
    if (sendArtwork) {
      sendArtwork = false;
      sendArt();
      return;
    }
    ui.state("确认手表保存结果", 99);
    request(
        message("r_finish").put("batch", batch).put("count", missing.size()).put("bytes", bytes),
        "r_finished");
  }

  private static boolean contains(JSONArray data, JSONObject x) {
    for (int i = 0; i < data.length(); i++) {
      JSONObject y = data.optJSONObject(i);
      if (y != null
          && x.optString("book").equals(y.optString("book"))
          && x.optInt("ch") == y.optInt("ch")
          && x.optInt("p") == y.optInt("p")
          && x.optInt("v", 2) == y.optInt("v", 2)) return true;
    }
    return false;
  }

  void receive(JSONObject reply) throws Exception {
    if (!active) return;
    if (sending) {
      sender.receive(reply);
      return;
    }
    if (pending == null || reply.optInt("id", -1) != pending.getInt("id")) return;
    String type = reply.getString("t");
    if ("r_error".equals(type)) {
      fail("手表拒绝同步 · " + reply.optString("reason"));
      return;
    }
    if (!type.equals(expected)) return;
    JSONObject sent = pending;
    pending = null;
    switch (type) {
      case "r_sync_state":
        JSONObject point = reply.optJSONObject("point");
        if (!reply.has("point")
            || (!reply.isNull("point") && point == null)
            || (point != null
                && (!ReaderTransfer.validBook(point.optString("book"))
                    || point.optInt("ch", -1) < 0
                    || point.optInt("ch") > 1000000
                    || point.optInt("p", -1) < 0))) throw new JSONException("进度无效");
        ui.progress(point);
        prepare(point);
        ui.preparing("合并手表书签",0,-1);
        request(message("r_bookmarks_req"), "r_bookmarks");
        break;
      case "r_bookmarks":
        JSONArray remote = ReaderTransfer.validBookmarks(reply.getJSONArray("items"));
        ui.bookmarks(remote);
        JSONArray combined = ReaderTransfer.validBookmarks(localMarks);
        int union = remote.length();
        for (int i = 0; i < combined.length(); i++)
          if (!contains(remote, combined.getJSONObject(i))) union++;
        if (union > 10) note += " · 书签已满，保留两端原记录";
        request(message("r_bookmarks_set").put("items", combined), "r_bookmarks_ack");
        break;
      case "r_bookmarks_ack":
        if (reply.optInt("count", -1) < 0 || reply.getInt("count") > 10)
          throw new JSONException("书签回执无效");
        checkNext();
        break;
      case "r_have":
        if (!sent.getString("book").equals(reply.optString("book"))
            || reply.optInt("ch", -1) != sent.getInt("ch")
            || reply.optInt("bytes", -1) != sent.getInt("bytes")
            || reply.optLong("h", -1) != sent.getLong("h")
            || !(reply.opt("committed") instanceof Boolean)) throw new JSONException("章节回执不匹配");
        if (!reply.getBoolean("committed")) missing.add(candidates.get(index));
        index++;
        checkNext();
        break;
      case "r_batch_ready":
        if (!missing.isEmpty()) ui.starting("正在建立首批分片传输",0);
        sendArtwork = reply.optBoolean("needArt") && !artwork.isEmpty();
        sendMissing();
        break;
      case "r_art_ack":
        if (reply.optInt("batch", -1) != batch || reply.optInt("off", -1) != coverOffset)
          throw new JSONException("封面回执无效");
        coverOffset += sent.getString("data").length();
        if (coverOffset < artwork.length()) sendArt();
        else {
          if (!reply.optBoolean("saved")) note += " · 使用默认封面";
          endBatch();
        }
        break;
      case "r_finished":
        if (reply.optInt("batch", -1) != batch
            || reply.optInt("count", -1) != missing.size()
            || reply.optInt("bytes", -1) != bytes) throw new JSONException("同步结果不匹配");
        finish(true, "同步完成 · 新传 " + missing.size() + " 章 · " + bytes + " B" + note);
        break;
    }
  }

  void tick() throws Exception {
    if (!active) return;
    if (sending) {
      sender.tick();
      return;
    }
    if (pending == null || clock.now() < deadline) return;
    if (++retries > 2) {
      fail("手表响应超时，请重试");
      return;
    }
    ui.log("请求超时重试 " + pending.optString("t") + " 次数=" + retries);
    deadline = clock.now() + 5000;
    transport.send(pending);
  }

  void fail(String reason) {
    if (!active) return;
    active = false;
    try {
      if (sender.active()) sender.cancel(reason);
    } catch (Exception ignored) {
    }
    try {
      if (batch != 0) transport.send(message("r_abort").put("batch", batch));
    } catch (Exception ignored) {
    }
    ui.finished(false, reason);
  }

  private void finish(boolean ok, String reason) {
    active = false;
    ui.finished(ok, reason);
  }
}
