package com.quantstrato.linkdirect;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Bounded, application-level reader chapter transfer; runs on the transport worker only. */
public final class ReaderTransfer {
  public static final class Chapter {
    public final String book, title, ct, text;
    public final int ch;

    public Chapter(String book, String title, int ch, String ct, String text) {
      this.book = book;
      this.title = title;
      this.ch = ch;
      this.ct = ct;
      this.text = text;
    }
  }

  interface Transport {
    void send(JSONObject j) throws Exception;
  }

  interface Clock {
    long now();
  }

  interface Ui {
    void log(String s);

    void transfer(String state, int done, int total);

    void bookmarks(JSONArray a);

    default void capacity(JSONObject m) {}
  }

  private final Transport tx;
  private final Clock clock;
  private final Ui ui;
  private List<Chapter> queue = Collections.emptyList();
  private List<String> chunks = Collections.emptyList();
  private boolean prepared;
  private int totalBytes, committedBytes, acknowledgedBytes;
  private Chapter current;
  private int id,
      seq = 100000,
      at,
      pos,
      retries,
      totalRetries,
      bookmarksId,
      statusId,
      chapterRetries;
  private long statusDeadline, chapterStarted;
  private boolean haveSupported, legacyHave;
  private long commitStarted;
  private int savingDone, savingTotal, haveConfirmAttempts;
  private long packetStarted;
  private static final long BATCH_ACK_IDLE=9000L;
  // A matching duplicate lets PacketFiles run a lost one-shot timer without a second write.
  private static final long FIRST_REPLAY_MS = 1500;
  private long nextCommitReplay;
  private int commitReplays, retriesBeforeChapter;
  private static final long BATCH_COMMIT_IDLE=30000L, BATCH_COMMIT_LIMIT=90000L;
  private long deadline;
  private String stage = "idle";
  private JSONObject lastSent;
  private boolean active;

  ReaderTransfer(Transport tx, Clock clock, Ui ui) {
    this.tx = tx;
    this.clock = clock;
    this.ui = ui;
  }

  boolean active() {
    return active;
  }

  int percent() {
    if (totalBytes == 0) return 0;
    return Math.min(99, 100 * (committedBytes + acknowledgedBytes) / totalBytes);
  }

  static boolean validBook(String book) {
    return book != null && book.matches("[A-Za-z0-9]{8,24}");
  }

  static boolean validUtf16(String x) {
    if (x == null) return false;
    for (int i = 0; i < x.length(); i++) {
      char c = x.charAt(i);
      if (Character.isHighSurrogate(c)) {
        if (i + 1 >= x.length() || !Character.isLowSurrogate(x.charAt(++i))) return false;
      } else if (Character.isLowSurrogate(c)) return false;
    }
    return true;
  }

  static long hash(String s) {
    int h = 0;
    for (int i = 0; i < s.length(); i++) h = h * 31 + s.charAt(i);
    return h & 0xffffffffL;
  }

  static int bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8).length;
  }

  static String shortTitle(String s) {
    if (s == null) return "";
    int end = Math.min(100, s.length());
    if (end < s.length() && end > 0 && Character.isHighSurrogate(s.charAt(end - 1))) end--;
    return s.substring(0, end);
  }

  private int newId() {
    seq = seq >= 999999 ? 100000 : seq + 1;
    return seq;
  }

  private JSONObject j(String type) throws JSONException {
    return new JSONObject().put("t", type).put("id", id);
  }

  private JSONObject data(int i, String s) throws JSONException {
    return j("r_data").put("i", i).put("s", s).put("h", hash(s));
  }

  static List<String> split(String s, int id) throws JSONException {
    return split(s,id,512);
  }

  static List<String> split(String s,int id,int maxPayload) throws JSONException {
    List<String> out = new ArrayList<>();
    int off = 0;
    while (off < s.length()) {
      int old = off, end = off, used = 0;
      while (end < s.length()) {
        int c = s.codePointAt(end),
            n = Character.charCount(c),
            sz = c <= 0x7f ? 1 : c <= 0x7ff ? 2 : c <= 0xffff ? 3 : 4;
        if (used + sz > maxPayload && end > off) break;
        used += sz;
        end += n;
      }
      // JSON escaping (e.g. repeated newlines and quotes) may expand bytes; bound actual wire
      // packet.
      while (end > off) {
        String piece = s.substring(off, end);
        JSONObject m =
            new JSONObject()
                .put("t", "r_data")
                .put("id", id)
                .put("i", out.size())
                .put("s", piece)
                .put("h", hash(piece));
        if (bytes(m.toString()) <= 900) {
          out.add(piece);
          off = end;
          break;
        }
        end = s.offsetByCodePoints(end, -1);
      }
      if (off == old) throw new JSONException("cannot split");
    }
    if (out.size() > 256) throw new JSONException("too many chunks");
    return out;
  }

  private static void validate(Chapter c) throws Exception {
    if (c == null
        || !validBook(c.book)
        || c.ch < 0
        || c.ch > 1000000
        || !validUtf16(c.text)
        || c.text.isEmpty()
        || c.text.length() > 12000
        || !validUtf16(c.title)
        || !validUtf16(c.ct)) throw new IllegalArgumentException("章节不符合 Beta 12000 字元限制");
  }

  void start(List<Chapter> chapters) throws Exception {
    start(chapters, false);
  }

  void startPrepared(List<Chapter> chapters) throws Exception {
    start(chapters, true);
  }

  private void start(List<Chapter> chapters, boolean checked) throws Exception {
    if (active) {
      ui.log("有传书任务正在进行");
      return;
    }
    if (chapters == null || chapters.isEmpty() || chapters.size() > 20)
      throw new IllegalArgumentException("每批请选择 1–20 个章节");
    for (Chapter c : chapters) validate(c);
    totalBytes = committedBytes = 0;
    for (Chapter c : chapters) totalBytes += bytes(c.text);
    prepared = checked;
    queue = new ArrayList<>(chapters);
    at = 0;
    totalRetries = 0;
    active = true;
    try {
      beginChapter();
    } catch (Exception e) {
      active = false;
      throw e;
    }
  }

  private void beginChapter() throws Exception {
    acknowledgedBytes = 0;
    current = queue.get(at);
    chapterStarted = clock.now();
    retriesBeforeChapter = totalRetries;
    chapterRetries = 0;
    id = newId();
    pos = 0;
    retries = 0;
    chunks = split(current.text, id, prepared ? 256 : 512);
    if (!prepared && !legacyHave) {
      queryHave(false);
      return;
    }
    startChapter();
  }

  private void queryHave(boolean after) throws Exception {
    stage = after ? "have_done" : "have";
    status(after ? "核查手表持久化结果" : "检查是否已保存");
    send(
        j("r_have_req")
            .put("ct", shortTitle(current.ct))
            .put("book", current.book)
            .put("ch", current.ch)
            .put("h", hash(current.text))
            .put("bytes", bytes(current.text)),
        after && prepared ? 5000 : 3000);
  }

  private void startChapter() throws Exception {
    pos = 0;
    retries = 0;
    acknowledgedBytes = 0;
    JSONObject start =
        j("r_start")
            .put("book", current.book)
            .put("title", current.title.isEmpty() ? "未命名" : shortTitle(current.title))
            .put("ch", current.ch)
            .put("ct", shortTitle(current.ct))
            .put("parts", chunks.size())
            .put("chars", current.text.length())
            .put("bytes", bytes(current.text))
            .put("h", hash(current.text));
    if (bytes(start.toString()) > 900) throw new IllegalArgumentException("章节元数据过大");
    stage = "ready";
    status("等待手表准备 · " + shortTitle(current.ct));
    send(start, 5000);
  }

  private void send(JSONObject m, long timeout) throws Exception {
    lastSent = m;
    tx.send(m);
    deadline = clock.now() + timeout;
  }

  private void sendChunk() throws Exception {
    if (pos >= chunks.size()) {
      stage = "done";
      commitStarted = clock.now();
      commitReplays = 0;
      nextCommitReplay = commitStarted + FIRST_REPLAY_MS;
      savingDone = -1; savingTotal = -1; haveConfirmAttempts=0;
      ui.log("APP TX r_end id="+id+" ch="+current.ch+" parts="+pos+" bytes="+bytes(current.text)+" h="+hash(current.text));
      status("校验并保存 " + shortTitle(current.ct));
      send(j("r_end"), prepared ? BATCH_COMMIT_IDLE : 8000);
      return;
    }
    stage = "ack";
    status("发送 " + shortTitle(current.ct) + " · " + (pos + 1) + "/" + chunks.size() + " 分片");
    packetStarted=clock.now();
    ui.log("APP TX r_data id="+id+" ch="+current.ch+" i="+pos+" bytes="+bytes(chunks.get(pos))+" h="+hash(chunks.get(pos)));
    send(data(pos, chunks.get(pos)), prepared ? FIRST_REPLAY_MS : 3000);
  }

  private void status(String label) {
    ui.transfer(label, at, queue.size());
  }

  void receive(JSONObject m) throws Exception {
    String t = m.optString("t");
    if ("r_status".equals(t) && statusId != 0 && m.optInt("id", 0) == statusId) {
      statusId = 0;
      ui.capacity(m);
      return;
    }
    if ("r_bookmarks".equals(t) && m.optInt("id", 0) == bookmarksId) {
      JSONArray a = m.optJSONArray("items");
      JSONArray valid = validBookmarks(a);
      ui.bookmarks(valid);
      ui.log("收到手表书签 " + valid.length() + " 条");
      bookmarksId = 0;
      return;
    }
    if ("r_bookmarks_ack".equals(t) && m.optInt("id", 0) == bookmarksId) {
      ui.log("手表已确认书签 " + m.optInt("count", 0) + " 条");
      bookmarksId = 0;
      return;
    }
    if (!active || m.optInt("id", 0) != id) return;
    // Optional progress from segmented flash writes. It is never a commit receipt.
    if ("r_saving".equals(t) && prepared && "done".equals(stage)) {
      int d=m.optInt("done",-1), total=m.optInt("total",-1);
      if (total>=1 && total<=32 && d>=0 && d<=total && d>savingDone &&
          (savingTotal<0||savingTotal==total)) {
        savingDone=d; savingTotal=total;
        nextCommitReplay = clock.now() + FIRST_REPLAY_MS;
        deadline=Math.min(clock.now()+BATCH_COMMIT_IDLE,commitStarted+BATCH_COMMIT_LIMIT);
        String phase=m.optString("stage",""); if(!phase.matches("[A-Za-z0-9_:-]{1,48}"))phase="unknown";
        ui.log("APP RX r_saving id="+id+" ch="+current.ch+" step="+d+"/"+total+" stage="+phase+" elapsed="+(clock.now()-commitStarted)+"ms");
        status("手表正在校验保存 · "+d+"/"+total);
      }
      return;
    }
    if ("r_have".equals(t) && ("have".equals(stage) || "have_done".equals(stage))) {
      if (!current.book.equals(m.optString("book"))
          || current.ch != m.optInt("ch", -1)
          || hash(current.text) != m.optLong("h", -1)
          || bytes(current.text) != m.optInt("bytes", -1)
          || !(m.opt("committed") instanceof Boolean)) {
        cancel("持久化回执不匹配，停止");
        return;
      }
      haveSupported = true;
      legacyHave = false;
      if (m.optBoolean("committed")) {
        completeChapter("已确认持久保存");
        return;
      }
      if ("have_done".equals(stage)) {
        if(prepared){
          ui.log("APP RX r_have committed=false id="+id+" ch="+current.ch+" elapsed="+(clock.now()-commitStarted)+"ms");
          if(haveConfirmAttempts++==0){stage="have_wait";deadline=clock.now()+5000;status("等待手表确认保存，稍后再核查");return;}
          stopUnconfirmed("未确认持久化，停止本批次；下次同步重新核查");return;
        }
        if (chapterRetries++ >= 1) {
          cancel("未确认持久化，请重新发送");
          return;
        }
        totalRetries++;
        tx.send(j("r_cancel"));
        id = newId();
      }
      startChapter();
      return;
    }
    if ("r_error".equals(t) && "have".equals(stage) && !haveSupported) {
      legacyHave = true;
      startChapter();
      return;
    }
    if ("r_error".equals(t)) {
      active = false;
      stage = "idle";
      status("手表拒绝：" + shortTitle(m.optString("reason", "错误")));
      ui.log("已提交 " + at + "/" + queue.size() + " 章。未完成章可重试。");
      return;
    }
    if ("r_ready".equals(t) && "ready".equals(stage)) {
      retries = 0;
      sendChunk();
    } else if ("r_ack".equals(t) && "ack".equals(stage) && m.optInt("i", -1) == pos) {
      ui.log("APP RX r_ack id="+id+" ch="+current.ch+" i="+pos+" elapsed="+(clock.now()-packetStarted)+"ms retries="+retries);
      acknowledgedBytes += bytes(chunks.get(pos));
      pos++;
      retries = 0;
      sendChunk();
    } else if ("r_done".equals(t) && ("done".equals(stage) || "have_done".equals(stage) || "have_wait".equals(stage))) {
      if (!current.book.equals(m.optString("book"))
          || current.ch != m.optInt("ch", -1)
          || bytes(current.text) != m.optInt("bytes", -1)) {
        cancel("手表提交回执与章节不符，已停止");
        return;
      }
      if ((prepared || m.has("h")) && m.optLong("h", -1) != hash(current.text)) {
        ui.log(
            "回执校验失败 章节=" + current.ch + " 期望=" + hash(current.text) + " 收到=" + m.optLong("h", -1));
        cancel("手表提交哈希不符");
        return;
      }
      ui.log("APP RX r_done id="+id+" ch="+current.ch+" elapsed="+(clock.now()-commitStarted)+"ms");
      completeChapter("已提交");
    }
  }

  private void completeChapter(String label) throws Exception {
    committedBytes += bytes(current.text);
    acknowledgedBytes = 0;
    at++;
    long elapsed = Math.max(1, clock.now() - chapterStarted);
    ui.log(
        "章节完成 ch="
            + current.ch
            + " bytes="
            + bytes(current.text)
            + " ms="
            + elapsed
            + " bytesPerSecond="
            + (bytes(current.text) * 1000L / elapsed)
            + " chunks="
            + chunks.size()
            + " retries="
            + (totalRetries - retriesBeforeChapter));
    status("章节已保存");
    if (at == queue.size()) {
      active = false;
      stage = "idle";
      ui.transfer("完成 · " + at + " 章 · 重传 " + totalRetries, at, queue.size());
      queue = Collections.emptyList();
    } else beginChapter();
  }

  void requestCapacity() throws Exception {
    if (active) {
      ui.log("请先结束传书");
      return;
    }
    statusId = newId();
    tx.send(new JSONObject().put("t", "r_status_req").put("id", statusId));
    statusDeadline = clock.now() + 5000;
  }

  void tick() throws Exception {
    if (statusId != 0 && clock.now() >= statusDeadline) {
      statusId = 0;
      ui.capacity(null);
    }
    if (!active) return;
    long now = clock.now();
    if (now < deadline) {
      // A duplicate r_end resumes pending catalog start/verify or replays the durable receipt.
      // Keep the original confirmation deadlines even when commit_wait is repeated.
      if (prepared && "done".equals(stage) && now >= nextCommitReplay
          && now - commitStarted < 18000 && commitReplays < 3) {
        commitReplays++;
        totalRetries++;
        nextCommitReplay = now + 3000L * commitReplays;
        ui.log("恢复目录提交 id=" + id + " ch=" + current.ch + " step=" + savingDone
            + " attempt=" + commitReplays + " elapsed=" + (now - commitStarted) + "ms");
        tx.send(lastSent);
      }
      return;
    }
    if("have_wait".equals(stage)){retries=0;queryHave(true);return;}
    if ("done".equals(stage) && !legacyHave) {
      retries = 0;
      queryHave(true);
      return;
    }
    if ("have".equals(stage) && !haveSupported) {
      legacyHave = true;
      startChapter();
      return;
    }
    if ("have_done".equals(stage) && retries >= 1) {
      if(prepared)stopUnconfirmed("无法确认保存，重新同步前将核查");else cancel("无法确认保存，重新发送前将核查");
      return;
    }
    if (retries >= 2) {
      cancel("超时，已保存 " + at + " 章；剩余未提交");
      return;
    }
    retries++;
    totalRetries++;
    ui.log("等待 " + stage + " 超时，重传 " + retries + "/2，id="+id+" ch="+current.ch+" i="+pos);
    send(lastSent, stage.equals("done") ? 8000 : stage.equals("ready") || (prepared && stage.equals("have_done")) ? 5000 : (prepared && stage.equals("ack")) ? BATCH_ACK_IDLE : 3000);
  }

  private void stopUnconfirmed(String reason){
    if(!active)return;active=false;stage="idle";
    // SyncSession owns the batch reservation and issues r_abort once. Do not
    // cancel or retransmit a chapter whose durable commit is uncertain.
    status(reason);queue=Collections.emptyList();
  }

  void cancel(String reason) throws Exception {
    if (!active) return;
    active = false;
    stage = "idle";
    try {
      tx.send(j("r_cancel"));
    } finally {
      status(reason);
      queue = Collections.emptyList();
    }
  }

  void disconnect() {
    if (active) {
      active = false;
      stage = "idle";
      status("连接断开；未完成章未确认保存");
      queue = Collections.emptyList();
    }
    bookmarksId = 0;
    statusId = 0;
    haveSupported = false;
    legacyHave = false;
  }

  static JSONArray validBookmarks(JSONArray a) throws Exception {
    JSONArray out = new JSONArray();
    if (a == null) return out;
    if (a.length() > 10) throw new IllegalArgumentException("最多同步10条书签");
    Set<String> used = new HashSet<>();
    for (int k = 0; k < a.length(); k++) {
      JSONObject v = a.optJSONObject(k);
      if (v == null) continue;
      String b = v.optString("book");
      int c = v.optInt("ch", -1), p = v.optInt("p", -1);
      if ((!"builtin".equals(b) && !validBook(b)) || c < 0 || c > 1000000 || p < 0 || p > 1000000)
        continue;
      int version = v.optInt("v", 2) == 3 ? 3 : 2;
      if (used.add(b + "/" + c + "/" + p + "/" + version))
        out.put(new JSONObject().put("book", b).put("ch", c).put("p", p).put("v", version));
    }
    return out;
  }

  void requestBookmarks() throws Exception {
    if (active) {
      ui.log("请先结束传书");
      return;
    }
    bookmarksId = newId();
    tx.send(new JSONObject().put("t", "r_bookmarks_req").put("id", bookmarksId));
  }

  void syncBookmarks(JSONArray a) throws Exception {
    if (active) {
      ui.log("请先结束传书");
      return;
    }
    bookmarksId = newId();
    tx.send(
        new JSONObject()
            .put("t", "r_bookmarks_set")
            .put("id", bookmarksId)
            .put("items", validBookmarks(a)));
  }
}
