package com.quantstrato.linkdirect;

import static com.quantstrato.linkdirect.Protocol.*;

import android.bluetooth.*;
import android.content.*;
import android.os.*;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

final class DirectClient {
  interface Ui {
    void log(String s);

    void state(String s);

    default void onAuthenticated() {}

    default void onPong() {}

    default void onHeartbeat() {}

    default void onDisconnected() {}

    default void onSetupFailed(String reason) {}

    default void onBenchStopped() {}

    default void onCapacity(JSONObject m) {}

    default void onChannelReady() {}

    default void onProbeReady() {}

    default void onAuthRejected() {}

    default void onSpeed(double bytesPerSecond, String dir) {}

    default void onBookmarks(org.json.JSONArray items) {}

    default void onTransfer(String state, int done, int total, boolean active) {}
  }

  private final Context ctx;
  private final Ui ui;
  private final HapIdentity peer;
  private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
  private final BlockingQueue<Packet> rx = new LinkedBlockingQueue<>(100),
      events = new LinkedBlockingQueue<>();
  private final Parser parser = new Parser();
  private final Object io = new Object();
  private volatile BluetoothGatt gatt;
  private volatile BluetoothSocket socket;
  private volatile long generation;
  private volatile boolean linkReady;
  private volatile long lastClosed = 0;
  private volatile BluetoothGattCharacteristic wr, nt;
  private volatile boolean channel, paired, closed, connecting, discovery, authInProgress;
  private volatile int mtu = 23, writeResult = -1;
  private volatile CountDownLatch writeLatch;
  private int slice = 244, support = -1, authVersion = 0, encryptMethod = 0;
  private boolean usesGcm;
  private byte[] session;
  private String deviceAddr;
  private int sequence = 1, msgId = 1000, awaiting = 0, sent = 0, received = 0;
  private long pongDeadline, nextHeartbeat;
  private boolean heartbeat, modern;
  private SyncSession sync;

  private boolean syncing() {
    return sync != null && sync.active();
  }

  void synchronize(
      List<BookStore.Book> books,
      org.json.JSONArray marks,
      JSONObject job,
      int reserve,
      SyncSession.Ui listener) {
    worker.execute(
        () -> {
          if (!paired || !channel || syncing() || reader.active() || bench.active()) {
            listener.finished(false, "请等待连接检测或传输完成");
            return;
          }
          sync =
              new SyncSession(
                  this::sendJson,
                  SystemClock::elapsedRealtime,
                  listener,
                  books,
                  marks,
                  job,
                  reserve,
                  WatchCover::encode);
          try {
            sync.start(modern);
          } catch (Exception e) {
            sync.fail("同步启动失败，请检查书籍和连接");
          }
        });
  }

  private void syncMessage(JSONObject data) {
    try {
      sync.receive(data);
    } catch (Exception e) {
      ui.log("同步回执处理失败 " + e.getClass().getSimpleName() + " " + e.getMessage());
      sync.fail("同步失败，数据或回执异常");
    }
  }

  private void checkLink() throws Exception {
    if (syncing()) {
      try {
        sync.tick();
      } catch (Exception e) {
        sync.fail("传输中断，请重试");
      }
    }
    if (nextHeartbeat == 0
        || awaiting != 0
        || bench.active()
        || syncing()
        || reader.active()
        || SystemClock.elapsedRealtime() < nextHeartbeat) return;
    heartbeat = true;
    awaiting = ++msgId;
    pongDeadline = System.currentTimeMillis() + 8000;
    sendMessage("ping", awaiting);
  }

  private final Bench bench;
  private final ReaderTransfer reader;
  private volatile double lastSpeed;
  private final UUID SERVICE = uuid("FE86"),
      WRITE = uuid("FE01"),
      NOTIFY = uuid("FE02"),
      CCCD = uuid("2902");

  private UUID uuid(String shortId) {
    return UUID.fromString("0000" + shortId + "-0000-1000-8000-00805f9b34fb");
  }

  DirectClient(Context ctx, Ui ui, HapIdentity peer) {
    this.peer = peer;
    this.ctx = ctx.getApplicationContext();
    this.ui = ui;
    lastSpeed = this.ctx.getSharedPreferences("readerlink", 0).getFloat("downBps", 0);
    bench =
        new Bench(
            this::sendJson,
            android.os.SystemClock::elapsedRealtime,
            new Bench.Ui() {
              public void state(String s) {
                ui.state(s);
              }

              public void log(String s) {
                ui.log(s);
              }

              public void onStopped() {
                ui.onBenchStopped();
              }

              public void onResult(double bps, String dir) {
                if ("down".equals(dir)) {
                  lastSpeed = bps;
                  DirectClient.this
                      .ctx
                      .getSharedPreferences("readerlink", 0)
                      .edit()
                      .putFloat("downBps", (float) bps)
                      .apply();
                }
                ui.onSpeed(bps, dir);
              }
            });
    reader =
        new ReaderTransfer(
            this::sendJson,
            android.os.SystemClock::elapsedRealtime,
            new ReaderTransfer.Ui() {
              public void log(String s) {
                ui.log(s);
              }

              public void transfer(String state, int done, int total) {
                ui.state(state);
                ui.onTransfer(state, done, total, transferActive());
              }

              public void bookmarks(org.json.JSONArray a) {
                ui.onBookmarks(a);
              }

              public void capacity(JSONObject m) {
                if (m != null) modern = m.optInt("sync", 0) >= 1;
                ui.onCapacity(m);
              }
            });
    worker.scheduleWithFixedDelay(() -> drain(), 0, 15, TimeUnit.MILLISECONDS);
  }

  private boolean transferActive() {
    return reader.active();
  }

  boolean isChannel() {
    return channel;
  }

  boolean isPaired() {
    return paired;
  }

  void connect(BluetoothDevice dev) {
    if (peer == null) { ui.state("请先导入已签名 HAP 或配置手表指纹"); return; }
    if (closed) return;
    if (authInProgress || connecting) {
      ui.log("连接或认证正在进行，请等待");
      return;
    }
    if (channel) {
      ui.log("已有连接，请先断开再切换");
      return;
    }
    disconnect();
    deviceAddr = dev.getAddress();
    connecting = true;
    discovery = false;
    mtu = 23;
    parser.reset();
    rx.clear();
    ui.state("正在连接 BLE…");
    ui.log("只连接选定设备；不会解除绑定、发送账户设置或请求恢复出厂。");
    try {
      gatt = dev.connectGatt(ctx, false, callback, BluetoothDevice.TRANSPORT_LE);
      if (gatt == null) throw new IOException2("连接对象为空");
    } catch (Exception ex) {
      connecting = false;
      ui.state("连接失败 " + ex.getClass().getSimpleName());
    }
  }

  void connectBr(BluetoothDevice dev) {
    if (peer == null) { ui.state("请先导入已签名 HAP 或配置手表指纹"); return; }
    if (closed) return;
    if (authInProgress || connecting) {
      ui.log("连接或认证正在进行，请等待");
      return;
    }
    if (channel) {
      ui.log("RFCOMM/现有通道已经连接，请先断开");
      return;
    }
    if (dev.getBondState() != BluetoothDevice.BOND_BONDED) {
      ui.log("请选择列表中标记「已配对」的手表；不自动创建新配对");
      return;
    }
    disconnect();
    long epoch = generation;
    deviceAddr = dev.getAddress();
    connecting = true;
    mtu = 1035;
    parser.reset();
    rx.clear();
    ui.state("正在连接经典蓝牙 RFCOMM…");
    Thread th =
        new Thread(
            () -> {
              try {
                // Allow the previous socket and stopScan operation time to settle.
                Thread.sleep(700);
                for (int attempt = 1; attempt <= 2 && epoch == generation && !closed; attempt++) {
                  BluetoothSocket s = null;
                  boolean opened = false;
                  try {
                    ui.log("RFCOMM 连接尝试 " + attempt + "/2");
                    s =
                        dev.createRfcommSocketToServiceRecord(
                            UUID.fromString("82FF3820-8411-400C-B85A-55BDB32CF060"));
                    if (epoch != generation || closed) {
                      s.close();
                      return;
                    }
                    socket = s;
                    final BluetoothSocket pending = s;
                    new Handler(Looper.getMainLooper())
                        .postDelayed(
                            () -> {
                              if (epoch == generation
                                  && socket == pending
                                  && connecting
                                  && !channel)
                                try {
                                  pending.close();
                                } catch (Exception ignored) {
                                }
                            },
                            15000);
                    s.connect();
                    if (epoch != generation || closed) {
                      s.close();
                      return;
                    }
                    opened = true;
                    channel = true;
                    connecting = false;
                    linkReady = false;
                    ui.state("RFCOMM 通道已打开（尚未认证）");
                    ui.log("经典蓝牙通道已打开；准备只读探测");
                    ui.onChannelReady();
                    byte[] buf = new byte[1032];
                    java.io.InputStream in = s.getInputStream();
                    while (socket == s && channel && !closed) {
                      int n = in.read(buf);
                      if (n < 0) break;
                      if (n > 0) notifyBytes(Arrays.copyOf(buf, n));
                    }
                  } catch (Exception e) {
                    if (epoch == generation && !closed)
                      ui.log(
                          "RFCOMM "
                              + (opened ? "读取断开" : "连接失败")
                              + "："
                              + e.getClass().getSimpleName()
                              + " "
                              + safeProblem(e));
                  } finally {
                    if (s != null)
                      try {
                        s.close();
                      } catch (Exception ignored) {
                      }
                    if (epoch == generation) {
                      socket = null;
                      channel = false;
                      paired = false;
                      session = null;
                      linkReady = false;
                      rx.clear();
                      parser.reset();
                    }
                  }
                  if (opened || epoch != generation || closed) break;
                  if (attempt < 2) {
                    ui.log("等待 1.2 秒后只重试一次连接（不会重新绑定）");
                    Thread.sleep(1200);
                  }
                }
              } catch (InterruptedException ignored) {
              } finally {
                if (epoch == generation) {
                  connecting = false;
                  channel = false;
                  paired = false;
                  session = null;
                  linkReady = false;
                  ui.onDisconnected();
                }
              }
            },
            "Watch-RFCOMM");
    th.setDaemon(true);
    th.start();
  }

  private static String safeProblem(Exception e) {
    String s = e.getMessage();
    if (s == null) return "";
    return s.replaceAll("(?i)[0-9a-f]{12,}", "[已隐藏]")
        .substring(0, Math.min(120, s.replaceAll("(?i)[0-9a-f]{12,}", "[已隐藏]").length()));
  }

  private final BluetoothGattCallback callback =
      new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
          if (g != gatt) return;
          if (status == BluetoothGatt.GATT_SUCCESS
              && newState == BluetoothProfile.STATE_CONNECTED) {
            connecting = false;
            ui.log("BLE 连接成功");
            discovery = false;
            try {
              if (!g.requestMtu(247)) discover(g);
            } catch (Exception e) {
              discover(g);
            }
            new Handler(Looper.getMainLooper()).postDelayed(() -> discover(g), 1500);
          } else if (newState == BluetoothProfile.STATE_DISCONNECTED
              || status != BluetoothGatt.GATT_SUCCESS) {
            channel = false;
            paired = false;
            session = null;
            wr = null;
            nt = null;
            connecting = false;
            rx.clear();
            parser.reset();
            ui.onDisconnected();
            CountDownLatch latch = writeLatch;
            if (latch != null) latch.countDown();
            try {
              g.close();
            } catch (Exception ignored) {
            }
            if (g == gatt) gatt = null;
          }
        }

        @Override
        public void onMtuChanged(BluetoothGatt g, int value, int status) {
          if (g != gatt) return;
          if (status == BluetoothGatt.GATT_SUCCESS) mtu = value;
          ui.log("MTU " + mtu);
          discover(g);
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
          if (g != gatt) return;
          if (status != BluetoothGatt.GATT_SUCCESS) {
            ui.state("服务发现失败 " + status);
            return;
          }
          BluetoothGattService s = g.getService(SERVICE);
          if (s == null) {
            ui.state("没有 FE86 服务");
            ui.log("该手表 当前没有公开 BLE 华为通道。请不要尝试恢复出厂。");
            return;
          }
          wr = s.getCharacteristic(WRITE);
          nt = s.getCharacteristic(NOTIFY);
          if (wr == null || nt == null) {
            ui.state("FE86 缺少 FE01/FE02");
            return;
          }
          try {
            if (!g.setCharacteristicNotification(nt, true)) throw new IOException2("通知订阅失败");
            BluetoothGattDescriptor d = nt.getDescriptor(CCCD);
            if (d == null) throw new IOException2("无 CCCD");
            boolean notify =
                (nt.getProperties() & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
            d.setValue(
                notify
                    ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE);
            if (!g.writeDescriptor(d)) throw new IOException2("CCCD 写入失败");
          } catch (Exception e) {
            ui.state("订阅失败");
            ui.log(e.getMessage());
          }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
          if (g != gatt || !CCCD.equals(d.getUuid())) return;
          channel = status == BluetoothGatt.GATT_SUCCESS;
          ui.state(channel ? "FE86 通道已打开（尚未认证）" : "CCCD 失败 " + status);
          if (channel) ui.log("点击「探测协议」先读取参数；不会修改账号或发送配对完成设置。");
        }

        @Override
        public void onCharacteristicWrite(
            BluetoothGatt g, BluetoothGattCharacteristic c, int status) {
          if (g != gatt) return;
          CountDownLatch l = writeLatch;
          if (l != null) {
            writeResult = status;
            l.countDown();
          }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
          if (g == gatt && NOTIFY.equals(c.getUuid())) notifyBytes(c.getValue());
        }

        @Override
        public void onCharacteristicChanged(
            BluetoothGatt g, BluetoothGattCharacteristic c, byte[] value) {
          if (g == gatt && NOTIFY.equals(c.getUuid())) notifyBytes(value);
        }
      };

  private synchronized void discover(BluetoothGatt g) {
    if (g != gatt || discovery) return;
    discovery = true;
    try {
      if (!g.discoverServices()) ui.state("无法发现 BLE 服务");
    } catch (Exception e) {
      ui.state("无法发现 BLE 服务");
    }
  }

  private void notifyBytes(byte[] value) {
    if (value == null) return;
    try {
      for (Packet p : parser.feed(value)) {
        if (!rx.offer(p)) {
          ui.log("接收队列已满，断开");
          disconnect();
          break;
        }
      }
    } catch (Exception e) {
      ui.log("数据帧校验错误: " + e.getMessage());
    }
  }

  private void sendFrames(int s, int c, TLV t, boolean encrypted, boolean sliced) throws Exception {
    if (!channel || (socket == null && (gatt == null || wr == null)))
      throw new IOException2("通道未连接");
    byte[] body = (encrypted ? Protocol.encrypt(t, session, usesGcm) : t).encode();
    int limit = Math.max(20, mtu - 3);
    List<byte[]> frames =
        sliced
            ? Protocol.frames(s, c, body, Math.max(20, Math.min(limit, slice)))
            : Collections.singletonList(Protocol.frame(s, c, body));
    for (byte[] f : frames)
      for (int i = 0; i < f.length; i += limit)
        write(Arrays.copyOfRange(f, i, Math.min(i + limit, f.length)));
  }

  private void write(byte[] data) throws Exception {
    BluetoothSocket br = socket;
    if (br != null) {
      if (!channel) throw new IOException2("经典蓝牙断开");
      br.getOutputStream().write(data);
      br.getOutputStream().flush();
      return;
    }
    BluetoothGatt g = gatt;
    BluetoothGattCharacteristic c = wr;
    if (g == null || c == null || !channel) throw new IOException2("通道已断开");
    boolean response = (c.getProperties() & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0;
    int type =
        response
            ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;
    CountDownLatch latch = response ? new CountDownLatch(1) : null;
    writeResult = -1;
    writeLatch = latch;
    boolean ok;
    if (Build.VERSION.SDK_INT >= 33)
      ok = g.writeCharacteristic(c, data, type) == BluetoothStatusCodes.SUCCESS;
    else {
      c.setWriteType(type);
      c.setValue(data);
      ok = g.writeCharacteristic(c);
    }
    if (!ok) {
      writeLatch = null;
      throw new IOException2("GATT 写入失败");
    }
    if (response) {
      if (!latch.await(5, TimeUnit.SECONDS) || writeResult != BluetoothGatt.GATT_SUCCESS) {
        writeLatch = null;
        throw new IOException2("GATT 写入超时/错误 " + writeResult);
      }
      writeLatch = null;
    } else Thread.sleep(35);
  }

  private TLV request(
      int s, int c, TLV t, boolean encrypted, boolean sliced, int seconds, String label)
      throws Exception {
    ui.log(label);
    sendFrames(s, c, t, encrypted, sliced);
    long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
    while (channel && !closed && System.nanoTime() < until) {
      Packet p = rx.poll(200, TimeUnit.MILLISECONDS);
      if (p == null) continue;
      TLV a;
      try {
        a = p.tlv();
        if (a.num(0x7c, 0) == 1) a = Protocol.decrypt(a, session, usesGcm);
      } catch (Exception ex) {
        ui.log("忽略无法验证的帧 " + p.s + "/" + p.c);
        continue;
      }
      if (p.s == s && p.c == c) return a;
      if (paired) handle(p, a);
    }
    throw new IOException2(label + " 超时或断开");
  }

  private void linkParams() throws Exception {
    TLV l = request(1, 1, new TLV().e(1).e(2).e(3).e(4), false, false, 8, "读取 LinkParams（只读）");
    slice = l.num(2, 244);
    if (slice < 20) slice = 244;
    support = l.num(7, -1);
    byte[] v = l.val(5);
    authVersion = v != null && v.length >= 2 ? u(v[1]) : 0;
    encryptMethod = l.num(0x0c, 0);
    usesGcm = encryptMethod == 1 || support == 4;
    ui.log(
        "支持类型 "
            + support
            + "；认证版本 "
            + authVersion
            + "；"
            + (usesGcm ? "AES-GCM" : "AES-CBC")
            + "；切片 "
            + slice);
    ui.log("绑定状态码 " + l.num(9, -1) + "（只读，不会自动更改）");
    linkReady = true;
  }

  void probe() {
    worker.execute(
        () -> {
          if (!channel || paired || authInProgress) {
            ui.log("当前不能探测");
            return;
          }
          try {
            linkParams();
            ui.state("LinkParams 成功，准备身份认证");
            ui.onProbeReady();
          } catch (Exception e) {
            ui.onSetupFailed("协议探测失败，请重新连接");
            ui.log(e.getMessage());
          }
        });
  }

  void authenticate() {
    if (peer == null) { ui.state("请先导入已签名 HAP 或配置手表指纹"); return; }
    if (authInProgress || paired) return;
    authInProgress = true;
    worker.execute(
        () -> {
          boolean rejected = false;
          try {
            if (!channel) throw new IOException2("先连接经典蓝牙通道");
            ui.state("正在身份认证（不发送账号设置）");
            if (!linkReady) linkParams();
            else ui.log("沿用本次连接已读取的 LinkParams");
            if (support != 1 && support != 3 && support != 4)
              throw new IOException2("该手表不是支持的 HiChain 类型 " + support + "；已停止");
            byte[] device = identity();
            int mode = support == 4 ? 4 : 2;
            TLV n = new TLV().put(1, b(mode)).put(2, b(1)).put(5, device).put(3, b(1)).put(4, b(0));
            if (mode == 4) n.e(6).put(7, text(Build.MODEL));
            if (encryptMethod == 1) n.put(0x0d, b(1));
            TLV nr = request(1, 0x33, n, false, false, 10, "安全协商");
            int code = first(nr, 0x7f), a = first(nr, 1), v = first(nr, 2);
            int type = a == 1 ? 0x186a0 : -1;
            if (v >= 0) type = (byte) v;
            if (a == 4 && v >= 0) type ^= 4;
            if (code >= 0) type = (byte) code;
            ui.log("安全协商响应认证类型 " + type);
            if (!(type == 0x186a0 || (type ^ 1) == 4 || (type ^ 2) == 4))
              throw new IOException2("认证类型 " + type + " 非 HiChain；停止");
            byte[] token = loadToken();
            boolean saved = token != null;
            if (token == null) {
              TLV pr = request(1, 0x2c, new TLV().e(1), false, false, 10, "请求本人手表配对 PIN");
              byte[] pin = Protocol.pin(pr, authVersion, encryptMethod);
              if (pin.length == 0) throw new IOException2("空 PIN");
              ui.log("若手表显示普通配对确认可自行确认；若提示恢复出厂请拒绝并断开。");
              token =
                  Protocol.hichain(
                      1,
                      sha(text(hex(pin))),
                      device,
                      (t, sec, label) -> request(1, 0x28, t, false, true, sec, label),
                      ui::log);
              Arrays.fill(pin, (byte) 0);
            } else ui.log("使用本应用以前完成认证的本地凭据");
            try {
              session =
                  Protocol.hichain(
                      2,
                      token,
                      device,
                      (t, sec, label) -> request(1, 0x28, t, false, true, sec, label),
                      ui::log);
            } catch (Exception ex) {
              if (saved) {
                ui.log("已保存凭据可能被运动健康重连替换；若是身份或 HMAC 校验失败，请仅清除本 APP 凭据，重新连接认证。不会自动重配对。");
                String m = ex.getMessage();
                rejected =
                    m != null
                        && (m.contains("groupErrorMsg")
                            || m.contains("errorCode")
                            || m.contains("验证失败"));
              }
              throw ex;
            }
            // No Account Setup / Extended Account / synchronization commands are implemented.
            paired = true;
            saveToken(token);
            ui.state("HiChain 认证完成 · 不发送账号设置");
            ui.log("已完成认证");
          } catch (Exception e) {
            session = null;
            paired = false;
            linkReady = false;
            ui.state("认证未完成，已停止");
            ui.log(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
            ui.log("先点断开，等几秒重连；如为旧凭据拒绝，可明确清除本应用凭据。不要重置手表。");
          } finally {
            authInProgress = false;
            if (paired) ui.onAuthenticated();
            else if (rejected) ui.onAuthRejected();
            else ui.onSetupFailed("认证未完成，请重新连接");
          }
        });
  }

  private int first(TLV t, int tag) {
    byte[] a = t.val(tag);
    return a == null || a.length == 0 ? -1 : u(a[0]);
  }

  private byte[] identity() {
    SharedPreferences p = ctx.getSharedPreferences("pair", 0);
    String id = p.getString("id", null);
    if (id == null) {
      id = hex(rand(16));
      p.edit().putString("id", id).apply();
    }
    return text(id);
  }

  private javax.crypto.SecretKey key() throws Exception {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    String alias = "QuantumLinkDirect";
    if (ks.containsAlias(alias)) return (javax.crypto.SecretKey) ks.getKey(alias, null);
    KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
    gen.init(
        new KeyGenParameterSpec.Builder(
                alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
    return gen.generateKey();
  }

  private String tokenKey(String address) {
    // Deliberately do not read legacy device-only tokens; signing identity must be explicit.
    return peer.tokenKey(address);
  }

  private byte[] loadToken() throws Exception {
    try {
      String v = ctx.getSharedPreferences("pair", 0).getString(tokenKey(deviceAddr), null);
      if (v == null) return null;
      byte[] blob = Base64.decode(v, Base64.NO_WRAP);
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(
          Cipher.DECRYPT_MODE, key(), new GCMParameterSpec(128, Arrays.copyOfRange(blob, 0, 12)));
      return c.doFinal(Arrays.copyOfRange(blob, 12, blob.length));
    } catch (Exception e) {
      throw new IOException2("本地凭据读取失败；请明确清除本应用凭据后重试");
    }
  }

  private void saveToken(byte[] token) {
    try {
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(Cipher.ENCRYPT_MODE, key());
      byte[] blob = cat(c.getIV(), c.doFinal(token));
      ctx.getSharedPreferences("pair", 0)
          .edit()
          .putString(tokenKey(deviceAddr), Base64.encodeToString(blob, Base64.NO_WRAP))
          .apply();
    } catch (Exception e) {
      ui.log("凭据未保存；仅本次有效");
    }
  }

  void clearLocal(String address) {
    if (peer != null && address != null && !paired && !authInProgress && !connecting) {
      ctx.getSharedPreferences("pair", 0).edit().remove(tokenKey(address)).apply();
      ui.log("已清除本 APP 本地凭据，不修改手表；请断开再重新连接认证");
    } else ui.log("请先停止连接/认证，再选择已连接过的手表清除本地凭据");
  }

  void ping() {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("先完成认证");
            return;
          }
          if (awaiting != 0 || syncing()) return;
          try {
            heartbeat = false;
            awaiting = ++msgId;
            pongDeadline = System.currentTimeMillis() + 8000;
            sendMessage("ping", awaiting);
            ui.state("已发 Ping #" + awaiting + "，等待 Pong");
          } catch (Exception e) {
            ui.log("发送失败 " + e.getMessage());
            awaiting = 0;
            ui.onSetupFailed("无法发送连通性测试");
          }
        });
  }

  void startBench(String dir, int len, int n) {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("请先连接并完成认证");
            return;
          }
          if (syncing() || reader.active()) {
            ui.log("请先完成或取消传书");
            return;
          }
          try {
            bench.start(dir, len, n);
          } catch (Exception e) {
            ui.log("启动测速失败 " + e.getMessage());
            ui.onBenchStopped();
          }
        });
  }

  void cancelBench() {
    worker.execute(
        () -> {
          try {
            bench.cancel();
          } catch (Exception e) {
            ui.log("测速停止");
          }
        });
  }

  double lastSpeedBytesPerSec() {
    return lastSpeed;
  }

  void sendChapters(java.util.List<ReaderTransfer.Chapter> chapters) {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("请先完成认证");
            ui.onTransfer("尚未连接手表", 0, chapters == null ? 0 : chapters.size(), false);
            return;
          }
          if (bench.active()) {
            ui.onTransfer("请先完成测速", 0, chapters.size(), false);
            return;
          }
          try {
            reader.start(chapters);
          } catch (Exception e) {
            ui.log("传书失败 " + e.getMessage());
            ui.onTransfer("传书失败", 0, chapters == null ? 0 : chapters.size(), false);
          }
        });
  }

  void cancelReaderTransfer() {
    worker.execute(
        () -> {
          if (syncing()) {
            sync.fail("已取消同步");
            return;
          }
          try {
            reader.cancel("已取消传书");
          } catch (Exception ignored) {
            reader.disconnect();
          }
        });
  }

  void requestCapacity() {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("请先连接手表");
            return;
          }
          if (syncing() || bench.active()) {
            ui.log("同步或测速期间请勿查询容量");
            return;
          }
          try {
            reader.requestCapacity();
          } catch (Exception e) {
            ui.log("容量查询失败 " + e.getMessage());
            ui.onCapacity(null);
          }
        });
  }

  void requestBookmarks() {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("请先连接手表");
            return;
          }
          if (syncing() || bench.active()) {
            ui.log("同步或测速期间请勿同步");
            return;
          }
          try {
            reader.requestBookmarks();
          } catch (Exception e) {
            ui.log("书签查询失败 " + e.getMessage());
          }
        });
  }

  void syncBookmarks(org.json.JSONArray a) {
    worker.execute(
        () -> {
          if (!paired || !channel) {
            ui.log("请先连接手表");
            return;
          }
          if (syncing() || bench.active()) {
            ui.log("同步或测速期间请勿同步");
            return;
          }
          try {
            reader.syncBookmarks(a);
          } catch (Exception e) {
            ui.log("书签同步失败 " + e.getMessage());
          }
        });
  }

  private void logMessage(String direction, JSONObject message) {
    String type = message.optString("t", "");
    if (!type.startsWith("r_")) return;
    if (type.equals("r_data")
        || type.equals("r_ack")
        || type.equals("r_art")
        || type.equals("r_art_ack")) return;
    StringBuilder line = new StringBuilder(direction).append(" ").append(type);
    for (String key :
        new String[] {"id", "batch", "ch", "bytes", "h", "count", "parts", "reason", "committed", "stage", "code", "done", "total"}) {
      if (message.has(key)) line.append(" ").append(key).append("=").append(message.opt(key));
    }
    ui.log(line.toString());
  }

  private void sendJson(JSONObject j) throws Exception {
    byte[] data = text(j.toString());
    if (data.length > 1000) throw new IOException2("JSON 超过 1000B");
    sequence = sequence % 32766 + 1;
    sendFrames(0x34, 1, p2p(2, sequence, PHONE, peer.app, peer.fingerprint, data, 0), true, true);
    sent++;
    logMessage("发送", j);
  }

  private void sendMessage(String type, int id) throws Exception {
    sendJson(new JSONObject().put("t", type).put("id", id).put("from", "Android"));
    ui.log("TX " + sent + " " + type + " #" + id);
  }

  private void drain() {
    if (closed || !paired || !channel || authInProgress) {
      if (!channel) {
        bench.disconnect();
        reader.disconnect();
      }
      return;
    }
    try {
      Packet p;
      while ((p = rx.poll()) != null) {
        TLV t = p.tlv();
        if (t.num(0x7c, 0) != 1) continue;
        t = Protocol.decrypt(t, session, usesGcm);
        handle(p, t);
      }
      bench.tick();
      reader.tick();
      checkLink();
      if (awaiting != 0 && System.currentTimeMillis() > pongDeadline) {
        awaiting = 0;
        ui.onSetupFailed("手表应用未回应，请打开腕上连接页后重试");
      }
    } catch (Exception e) {
      ui.log("收包处理异常 " + e.getMessage());
    }
  }

  private void handle(Packet p, TLV t) throws Exception {
    if (p.s == 1 && p.c == 0x10) { // A read-only phone-info query, never account setup.
      if (t.fields.size() == 1 && t.num(0x7f, -1) == OK) return;
      TLV reply = new TLV();
      for (int tag : t.fields.keySet()) {
        switch (tag) {
          case 0:
          case 15:
            break;
          case 2:
          case 4:
          case 0x15:
            reply.e(tag);
            break;
          case 8:
            reply.put(tag, text(Build.VERSION.RELEASE));
            break;
          case 0x11:
            reply.put(tag, be(1600103320, 4));
            break;
          default:
            reply.put(tag, b(0));
        }
      }
      sendFrames(1, 0x10, reply, true, false);
      return;
    }
    if (p.s != 0x34 || p.c != 1) return;
    int kind = t.num(1, -1), seq = t.num(2, 0);
    String src = str(t.val(3)), dst = str(t.val(4));
    if (peer == null || !peer.app.equals(src) || !PHONE.equals(dst)) {
      ui.log("忽略非已配置手表应用 P2P");
      return;
    }
    if (kind == 3) {
      if (!bench.active() && !reader.active() && !syncing())
        ui.log("传输 ACK 0x" + Integer.toHexString(t.num(8, -1)));
      return;
    }
    if (kind != 1 && kind != 2) return;
    sendFrames(0x34, 1, p2p(3, seq, PHONE, peer.app, peer.fingerprint, null, kind == 1 ? 0xCD : 0xCF), true, false);
    if (kind == 2 && t.val(7) != null && t.val(7).length <= 1000) {
      JSONObject j = new JSONObject(str(t.val(7)));
      String type = j.optString("t");
      int id = j.optInt("id", 0);
      if (id <= 0) return;
      received++;
      if (type.startsWith("bench_")) {
        bench.receive(j);
        return;
      }
      if (type.startsWith("r_")) {
        logMessage("收到", j);
        if (syncing()) {
          syncMessage(j);
          if (!syncing()) sync = null;
        } else reader.receive(j);
        return;
      }
      ui.log("RX " + received + " " + type + " #" + id);
      if (type.equals("ping")) {
        sendMessage("pong", id);
        ui.state("收到手表 Ping 并已回复 Pong");
      } else if (type.equals("pong") && awaiting == id) {
        awaiting = 0;
        nextHeartbeat = SystemClock.elapsedRealtime() + 15000;
        if (!heartbeat) {
          ui.state("双向通信成功 ✓ Pong #" + id);
          ui.onPong();
        } else ui.onHeartbeat();
        heartbeat = false;
      }
    }
  }

  void disconnect() {
    boolean notify = channel || connecting;
    nextHeartbeat = 0;
    modern = false;
    generation++;
    connecting = false;
    linkReady = false;
    lastClosed = android.os.SystemClock.elapsedRealtime();
    BluetoothSocket br = socket;
    socket = null;
    if (br != null)
      try {
        br.close();
      } catch (Exception ignored) {
      }
    BluetoothGatt g = gatt;
    gatt = null;
    channel = false;
    paired = false;
    session = null;
    awaiting = 0;
    wr = null;
    nt = null;
    rx.clear();
    parser.reset();
    CountDownLatch l = writeLatch;
    if (l != null) l.countDown();
    if (g != null) {
      try {
        g.disconnect();
        g.close();
      } catch (Exception ignored) {
      }
    }
    if (notify) ui.onDisconnected();
  }

  void close() {
    closed = true;
    disconnect();
    worker.shutdownNow();
  }

  static class IOException2 extends Exception {
    IOException2(String s) {
      super(s);
    }
  }
}
