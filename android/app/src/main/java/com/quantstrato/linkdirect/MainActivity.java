package com.quantstrato.linkdirect;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import org.json.*;

public final class MainActivity extends Activity {
  private static final int BG = 0xfffaf9ff,
      INK = 0xff1c1b22,
      BLUE = 0xff32486d,
      PALE = 0xffdbe4ff,
      NAV = 0xffeeedf4;
  private static final String[] TABS = {"书库", "分片", "同步", "书签"};
  private final Handler ui = new Handler(Looper.getMainLooper());
  private final java.util.concurrent.ExecutorService disk =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private final java.util.concurrent.ExecutorService updateWorker =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private TextView updateStatus;
  private GithubUpdate.Result updateResult;
  private boolean foreground, guideOpen;
  private static final String GUIDE_ACK = "importantHapGuideAcknowledgedV2";
  private boolean updateChecking, updateManual;
  private static final long AUTO_UPDATE_INTERVAL = 24L * 60L * 60L * 1000L;
  private long lastManualUpdate;
  private final LinkedHashMap<String, BluetoothDevice> devices = new LinkedHashMap<>();
  private final ArrayList<String> labels = new ArrayList<>();
  private final StringBuilder logText = new StringBuilder();
  private BluetoothAdapter adapter;
  private BluetoothLeScanner scanner;
  private ArrayAdapter<String> listAdapter;
  private Spinner selector;
  private DirectClient client;
  private BookStore bookStore;
  private BookStore.Book chosen;
  private List<BookStore.Book> books = Collections.emptyList();
  private LinearLayout library, chapterPage, connection, bookmarkPage, transferBar;
  private final ImageView[] icons = new ImageView[4];
  private ScrollView scroll;
  private TextView log,
      account,
      status,
      capacity,
      connectionChip,
      transferStatus,
      connectButton,
      speedSummary;
  private View fab;
  private TextView importLabel;
  private JSONArray marks = new JSONArray();
  private boolean scanning, closed, importing, autoConnect, connected, transferring, pendingConnect;
  private LinearLayout center, setup, pendingList;
  private TextView pointText, syncInfo, reserveText;
  private ProgressBar syncMeter;
  private LinearLayout mainPage, preparationPage;
  private TextView preparationStep, preparationTitle, preparationHint, elapsedText;
  private long preparationStart;
  private final Runnable showElapsed = new Runnable() {
    public void run() {
      if (closed || preparationPage.getVisibility() != View.VISIBLE) return;
      long seconds=(SystemClock.elapsedRealtime()-preparationStart)/1000;
      elapsedText.setText("已用 "+seconds+" 秒");
      ui.postDelayed(this,1000);
    }
  };
  private JSONArray jobs = new JSONArray();
  private boolean startup = true, runOnConnect, modern;
  private BluetoothDevice activeDevice;
  private HapIdentity watchIdentity;
  private boolean importingIdentity;
  private TextView watchIdentityLabel, identityToggle;
  private LinearLayout identityContent;
  private final AuthRetry authRetry = new AuthRetry();
  private double lastDown;
  private int session;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    adapter = ((BluetoothManager) getSystemService(BLUETOOTH_SERVICE)).getAdapter();
    bookStore = new BookStore(new File(getFilesDir(), "reader_books"));
    try {
      marks = new JSONArray(getPreferences(0).getString("bookmarks", "[]"));
    } catch (JSONException ignored) {
    }
    try {
      jobs = new JSONArray(getPreferences(0).getString("syncJobs", "[]"));
    } catch (JSONException ignored) {
    }
    try { watchIdentity = HapIdentity.manual(getPreferences(0).getString("watchFingerprintV2", "")); }
    catch (Exception ignored) { watchIdentity = null; }
    client = new DirectClient(this, new LinkEvents(session), watchIdentity);
    logText.append(getPreferences(0).getString("diagnosticLog", ""));
    buildShell();
    renderMarks();
    showTab("书库");
    refreshBooks();
    if (adapter != null && permitted()) loadBonded();
    if (!getPreferences(0).getBoolean(GUIDE_ACK,false)) showGuide();
    checkGithubUpdate(false);
  }

  private final class LinkEvents implements DirectClient.Ui {
    final int generation;

    LinkEvents(int generation) {
      this.generation = generation;
    }

    private void post(Runnable task) {
      ui.post(
          () -> {
            if (!closed && generation == session) task.run();
          });
    }

    public void log(String s) {
      post(() -> append(s));
    }

    public void state(String s) {
      post(() -> status.setText(s));
    }

    public void onDisconnected() {
      post(() -> endLink("已断开，请检查手表连接页和蓝牙"));
    }

    public void onSetupFailed(String reason) {
      post(() -> endLink(reason));
    }

    public void onChannelReady() {
      post(
          () -> {
            if (autoConnect && client.isChannel()) client.probe();
          });
    }

    public void onProbeReady() {
      post(
          () -> {
            if (autoConnect && client.isChannel()) client.authenticate();
          });
    }

    public void onAuthenticated() {
      post(
          () -> {
            if (client.isPaired()) client.ping();
          });
    }

    public void onPong() {
      post(
          () -> {
            if (!client.isChannel() || !client.isPaired()) return;
            connected = true;
            updateConnection();
            if (autoConnect) client.startBench("down", 512, 20);
            else status.setText("已连接");
          });
    }

    public void onBenchStopped() {
      post(
          () -> {
            if (autoConnect) {
              speedSummary.setText("测速未完成");
              client.requestCapacity();
            }
          });
    }

    public void onSpeed(double bps, String dir) {
      post(
          () -> {
            String speed = String.format(Locale.ROOT, "%.2f KiB/s", bps / 1024);
            if ("down".equals(dir)) {
              lastDown = bps;
              speedSummary.setText("下行 " + speed);
              if (autoConnect) client.startBench("up", 512, 20);
            } else {
              speedSummary.append("    上行 " + speed);
              if (autoConnect) client.requestCapacity();
            }
          });
    }

    public void onCapacity(JSONObject m) {
      post(
          () -> {
            if (!client.isPaired()) return;
            boolean boot = autoConnect && runOnConnect;
            boolean auto = autoConnect && getPreferences(0).getBoolean("autoSync", false);
            if (m != null) modern = m.optInt("sync", 0) >= 1;
            autoConnect = false;
            runOnConnect = false;
            updateConnection();
            if (boot || auto) runSync(jobs.length() == 0 || (auto && modern));
            status.setText("已连接，可发送章节和同步书签");
            if (m == null) {
              capacity.setText("手表未返回容量信息");
              return;
            }
            long used = m.optLong("usedBytes", -1),
                free = m.optLong("freeBytes", -1),
                total = m.optLong("totalBytes", -1);
            String space =
                m.optBoolean("capacityKnown") && free >= 0 && total >= 0
                    ? "可用 " + sizeLabel(free) + " / " + sizeLabel(total)
                    : "剩余容量未知";
            capacity.setText("已登记正文 " + (used >= 0 ? sizeLabel(used) : "未知") + " · " + space);
          });
    }

    public void onAuthRejected(String address) {
      post(() -> {
        BluetoothDevice device = activeDevice;
        boolean boot = runOnConnect;
        if (device == null || watchIdentity == null || address == null || !address.equals(device.getAddress()) ||
            !authRetry.take(address, watchIdentity.fingerprint) || !client.clearLocal(address)) {
          endLink("身份认证未通过，请重新连接");
          return;
        }
        append("已保存的本地凭据失效，正在重新连接认证（仅一次）");
        endLink("本地凭据失效，正在重试…", true);
        runOnConnect = boot;
        autoConnect = true;
        updateConnection();
        final int retrySession = session;
        ui.postDelayed(() -> {
          if (closed || session != retrySession || !autoConnect) return;
          startClassic(device, true);
        }, 1200);
      });
    }

    public void onBookmarks(JSONArray items) {
      post(
          () -> {
            mergeMarks(items);
            saveMarks();
            renderMarks();
          });
    }

    public void onHeartbeat() {
      post(() -> updateConnection());
    }
  }

  private String deviceName(BluetoothDevice device) {
    if (device != null && permitted()) {
      try {
        String name = device.getName();
        if (name != null && !name.trim().isEmpty()) return name;
        String address = device.getAddress();
        return "手表 " + address.substring(address.length() - 5);
      } catch (SecurityException ignored) {
      }
    }
    return "未选择设备";
  }

  private void updateConnection() {
    int i = selector.getSelectedItemPosition() - 1;
    BluetoothDevice display = activeDevice;
    if (display == null && i >= 0 && i < devices.size())
      display = new ArrayList<>(devices.values()).get(i);
    String name = deviceName(display);
    connectionChip.setText(name);
    connectionChip.setContentDescription(name + (connected ? "，已连接" : "，离线"));
    connectionChip.setBackground(rounded(0xffedf0fa, 20));
    GradientDrawable dot = rounded(connected ? 0xff23ad72 : 0xff9299a7, 6);
    dot.setBounds(0, 0, dp(10), dp(10));
    connectionChip.setCompoundDrawables(dot, null, null, null);
    connectionChip.setCompoundDrawablePadding(dp(7));
    connectButton.setText(connected ? "断开连接" : autoConnect ? "取消连接" : "自动连接");
    selector.setEnabled(!connected && !autoConnect);
  }

  private void endLink(String reason) { endLink(reason, false); }

  private void endLink(String reason, boolean preserveRetry) {
    if (!preserveRetry) authRetry.cancel();
    if (transferring) toast("传输中断，已保存章节可在重连后查重");
    if (transferring) syncInfo.setText("传输中断，任务已保留");
    if(syncMeter!=null&&transferring){syncMeter.setIndeterminate(false);syncMeter.setProgress(0);}
    closePreparationPage();
    activeDevice = null;
    runOnConnect = false;
    modern = false;
    session++;
    client.close();
    client = new DirectClient(this, new LinkEvents(session), watchIdentity);
    autoConnect = connected = transferring = false;
    transferBar.setVisibility(View.GONE);
    status.setText(reason);
    capacity.setText("");
    speedSummary.setText("");
    updateConnection();
  }

  private void startClassic() { startClassic(null, false); }

  private void startClassic(BluetoothDevice retryDevice, boolean retry) {
    if (!configured()) {
      if (retry) endLink("请先配置手表身份");
      showTab("同步");
      return;
    }
    if (adapter == null) {
      if (retry) endLink("手机没有蓝牙适配器");
      status.setText("手机没有蓝牙适配器");
      return;
    }
    if (!permitted()) {
      if (retry) { endLink("蓝牙权限已关闭，请重新连接"); return; }
      pendingConnect = true;
      request();
      return;
    }
    if (!adapter.isEnabled()) {
      if (retry) endLink("请先打开手机蓝牙");
      status.setText("请先打开手机蓝牙");
      return;
    }
    if (client.isChannel()) {
      endLink("已断开");
      return;
    }
    if (devices.isEmpty()) loadBonded();
    BluetoothDevice d = retry ? retryDevice : selected();
    if (d == null) {
      if (retry) endLink("请选择系统已配对的手表");
      status.setText("请选择系统已配对的手表");
      return;
    }
    if (d.getBondState() != BluetoothDevice.BOND_BONDED) {
      if (retry) endLink("请选择已配对的手表");
      status.setText("请选择已配对的手表");
      return;
    }
    stopScan();
    activeDevice = d;
    if (!retry) authRetry.begin(d.getAddress(), watchIdentity.fingerprint);
    getPreferences(0).edit().putString("watch", d.getAddress()).apply();
    updatePoint();
    autoConnect = true;
    connected = false;
    status.setText("正在连接手表…");
    updateConnection();
    client.connectBr(d);
  }

  private void buildShell() {
    getWindow().setStatusBarColor(BG);
    getWindow().setNavigationBarColor(NAV);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
    LinearLayout shell = panel();
    shell.setBackgroundColor(BG);
    LinearLayout header = row();
    header.setPadding(dp(22), dp(15), dp(20), dp(28));
    LinearLayout titles = panel();
    TextView title = bold("量子阅读器", 35, INK);
    title.setPadding(0, 0, 0, 0);
    titles.addView(title);
    header.addView(titles, weight());
    connectionChip = bold("", 13, BLUE);
    connectionChip.setMaxWidth(
        Math.max(dp(110), getResources().getDisplayMetrics().widthPixels - dp(228)));
    connectionChip.setMaxLines(2);
    connectionChip.setEllipsize(TextUtils.TruncateAt.END);
    connectionChip.setPadding(dp(13), 0, dp(13), 0);
    connectionChip.setGravity(Gravity.CENTER);
    connectionChip.setOnClickListener(v -> showTab("同步"));
    header.addView(connectionChip, new LinearLayout.LayoutParams(-2, dp(46)));
    shell.addView(header);
    FrameLayout stage = new FrameLayout(this);
    scroll = new ScrollView(this);
    scroll.setVerticalScrollBarEnabled(false);
    LinearLayout content = panel();
    content.setPadding(dp(20), dp(4), dp(20), dp(98));
    library = panel();
    chapterPage = panel();
    connection = panel();
    bookmarkPage = panel();
    for (LinearLayout page : new LinearLayout[] {library, chapterPage, connection, bookmarkPage})
      content.addView(page);
    scroll.addView(content);
    stage.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    LinearLayout action = row();
    action.setBackground(rounded(PALE, 17));
    action.setPadding(dp(17), 0, dp(20), 0);
    action.setElevation(dp(5));
    action.addView(icon(R.drawable.ic_plus, BLUE), dp(24), dp(24));
    importLabel = txt("导入书本", 15, BLUE);
    importLabel.setPadding(dp(12), 0, 0, 0);
    action.addView(importLabel);
    action.setOnClickListener(v -> pickBook());
    fab = action;
    FrameLayout.LayoutParams floating =
        new FrameLayout.LayoutParams(-2, dp(56), Gravity.END | Gravity.BOTTOM);
    floating.setMargins(0, 0, dp(16), dp(16));
    stage.addView(fab, floating);
    shell.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
    transferBar = row();
    transferBar.setPadding(dp(16), 0, dp(12), 0);
    transferBar.setBackgroundColor(PALE);
    transferStatus = txt("", 13, BLUE);
    transferBar.addView(transferStatus, weight());
    transferBar.addView(actionText("取消", v -> client.cancelReaderTransfer()));
    transferBar.setVisibility(View.GONE);
    shell.addView(transferBar);
    LinearLayout bar = row();
    bar.setBackgroundColor(NAV);
    bar.setPadding(0, dp(12), 0, dp(10));
    int[] images = {
      R.drawable.ic_home, R.drawable.ic_list, R.drawable.ic_watch, R.drawable.ic_bookmark
    };
    for (int i = 0; i < TABS.length; i++) {
      String name = TABS[i];
      LinearLayout item = panel();
      item.setGravity(Gravity.CENTER);
      item.setOnClickListener(v -> showTab(name));
      icons[i] = icon(images[i], INK);
      icons[i].setPadding(dp(16), dp(4), dp(16), dp(4));
      item.addView(icons[i], dp(58), dp(33));
      TextView caption = txt(name, 12, INK);
      caption.setGravity(Gravity.CENTER);
      caption.setPadding(0, dp(3), 0, 0);
      item.addView(caption);
      bar.addView(item, weight());
    }
    shell.addView(bar);
    buildConnection();
    updateConnection();
    mainPage = shell;
    preparationPage = buildPreparationPage();
    FrameLayout root = new FrameLayout(this);
    root.addView(mainPage, new FrameLayout.LayoutParams(-1, -1));
    root.addView(preparationPage, new FrameLayout.LayoutParams(-1, -1));
    setContentView(root);
  }

  private void showTab(String name) {

    if (name.equals("同步")) updateGate();
    LinearLayout[] pages = {library, chapterPage, connection, bookmarkPage};
    for (int i = 0; i < TABS.length; i++) {
      boolean selected = name.equals(TABS[i]);
      pages[i].setVisibility(selected ? View.VISIBLE : View.GONE);
      icons[i].setBackground(selected ? rounded(PALE, 20) : null);
      ((View) icons[i].getParent()).setSelected(selected);
    }
    fab.setVisibility(name.equals("书库") ? View.VISIBLE : View.GONE);
    scroll.scrollTo(0, 0);
  }

  private void buildConnection() {
    connection.addView(actionText("使用前必读！！！ · 使用教程   ›", v -> showGuide()));
    LinearLayout about = card(connection);
    LinearLayout aboutContent = panel();
    aboutContent.setVisibility(View.GONE);
    TextView aboutToggle = actionText("关于与更新 · " + installedVersion() + "   ▾ 展开", v -> {
      boolean expand = aboutContent.getVisibility() != View.VISIBLE;
      aboutContent.setVisibility(expand ? View.VISIBLE : View.GONE);
      ((TextView)v).setText("关于与更新 · " + installedVersion() + (expand ? "   ▴ 收起" : "   ▾ 展开"));
    });
    about.addView(aboutToggle);
    about.addView(aboutContent);
    updateStatus = txt("启动时自动检查 GitHub 更新（每天最多一次）", 14, BLUE);
    aboutContent.addView(updateStatus);
    aboutContent.addView(actionText("检查更新   ›", v -> checkGithubUpdate(true)));
    aboutContent.addView(actionText("GitHub 开源仓库   ›", v -> openGithub(GithubUpdate.REPO)));
    aboutContent.addView(actionText("GitHub 下载（官方发布）   ›", v -> {
      if (updateResult != null && !updateResult.apkUrl.isEmpty()) openGithub(updateResult.apkUrl);
      else if (updateResult != null) openGithub(GithubUpdate.RELEASES);
      else checkGithubUpdate(true);
    }));
    aboutContent.addView(actionText("蓝奏云下载（可能滞后） · 密码 " + GithubUpdate.MIRROR_PASSWORD + "   ›", v -> mirrorDownload()));
    setup = card(connection);
    identityContent = panel();
    identityContent.setVisibility(configured() ? View.GONE : View.VISIBLE);
    identityToggle = actionText("", v -> {
      identityContent.setVisibility(identityContent.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE);
      updateIdentityHeading();
    });
    setup.addView(identityToggle);
    setup.addView(identityContent);
    identityContent.addView(txt("请导入实际安装到手表上的已签名 HAP（通常位于手机内部存储 haps 文件夹；腕连快速安装也可在实际导出或保存位置选择），或手动填写该应用的公开指纹。无需登录开发者账号。", 15, BLUE));
    watchIdentityLabel = txt("", 14, BLUE);
    identityContent.addView(watchIdentityLabel);
    button(identityContent, "导入已签名 HAP", v -> importHap());
    button(identityContent, "手动输入公开指纹", v -> manualIdentity());
    updateIdentityHeading();
    center = panel();
    connection.addView(center);
    LinearLayout box = card(center);
    box.addView(bold("连接手表", 22, INK));
    box.addView(txt("请打开手表上的「同步」页，按提示确认配对。如出现恢复出厂提示，请拒绝并断开。", 14, BLUE));
    labels.add("选择已配对的手表");
    selector = new Spinner(this);
    listAdapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
    listAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    selector.setAdapter(listAdapter);
    selector.setOnItemSelectedListener(
        new AdapterView.OnItemSelectedListener() {
          public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
            updateConnection();
          }

          public void onNothingSelected(AdapterView<?> parent) {
            updateConnection();
          }
        });
    box.addView(selector, new LinearLayout.LayoutParams(-1, dp(52)));
    connectButton =
        styled(
            "自动连接",
            v -> {
              if (connected || autoConnect || client.isChannel()) endLink("已断开");
              else startClassic();
            });
    box.addView(connectButton, new LinearLayout.LayoutParams(-1, dp(52)));
    status = txt("连接后自动检测双向通信、速度和容量", 14, BLUE);
    box.addView(status);
    speedSummary = txt("", 14, BLUE);
    box.addView(speedSummary);
    capacity = txt("", 14, BLUE);
    box.addView(capacity);
    buildSyncTools();
    updateGate();
    LinearLayout advanced = panel();
    advanced.setVisibility(View.GONE);
    center.addView(
        actionText(
            "高级连接与诊断  ▾",
            v ->
                advanced.setVisibility(
                    advanced.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE)));
    center.addView(advanced);
    LinearLayout root = advanced;
    button(
        root,
        "刷新设备列表",
        v -> {
          if (!autoConnect && !connected) scan();
        });
    button(
        root,
        "刷新手表容量",
        v -> {
          if (ready()) client.requestCapacity();
        });

    button(
        root,
        "BLE 直连（仅诊断，可选通道）",
        v -> {
          if (!configured() || connected || autoConnect) return;
          if (!permitted()) {
            request();
            return;
          }
          BluetoothDevice d = selected();
          if (d != null) {
            autoConnect = false;
            stopScan();
            activeDevice = d;
            authRetry.begin(d.getAddress(), watchIdentity.fingerprint);
            getPreferences(0).edit().putString("watch", d.getAddress()).apply();
            updateConnection();
            client.connect(d);
          }
        });
    button(
        root,
        "手动只读探测",
        v -> {
          if (!autoConnect) client.probe();
        });
    button(
        root,
        "手动 HiChain 认证",
        v -> {
          if (!autoConnect) client.authenticate();
        });
    button(
        root,
        "发送 Ping",
        v -> {
          if (!autoConnect) client.ping();
        });
    root.addView(txt("有效载荷测速（每块均校验及 ACK，最多 40 KB）", 16, 0xff275d60));
    Spinner sizes = new Spinner(this);
    sizes.setAdapter(
        new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"256 B", "512 B", "800 B"}));
    sizes.setSelection(1);
    root.addView(sizes);
    Spinner counts = new Spinner(this);
    counts.setAdapter(
        new ArrayAdapter<>(
            this, android.R.layout.simple_spinner_dropdown_item, new String[] {"20 块", "50 块"}));
    root.addView(counts);
    button(
        root,
        "测手机 → 手表（下行）",
        v -> {
          if (!autoConnect)
            client.startBench(
                "down",
                new int[] {256, 512, 800}[sizes.getSelectedItemPosition()],
                new int[] {20, 50}[counts.getSelectedItemPosition()]);
        });
    button(
        root,
        "测手表 → 手机（上行）",
        v -> {
          if (!autoConnect)
            client.startBench(
                "up",
                new int[] {256, 512, 800}[sizes.getSelectedItemPosition()],
                new int[] {20, 50}[counts.getSelectedItemPosition()]);
        });
    button(root, "取消测速", v -> client.cancelBench());
    button(root, "断开连接", v -> endLink("已断开"));
    button(
        root,
        "复制诊断日志",
        v -> {
          android.content.ClipboardManager c =
              (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
          c.setPrimaryClip(android.content.ClipData.newPlainText("量子互联诊断", logText.toString()));
          Toast.makeText(this, "已复制诊断日志", Toast.LENGTH_SHORT).show();
        });
    button(
        root,
        "仅清除本应用的配对凭据",
        v ->
            new AlertDialog.Builder(this)
                .setTitle("只清除本机测试凭据？")
                .setMessage("不会删除系统蓝牙配对，也不会更改手表。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确认", (d, w) -> clearSelected())
                .show());

    log = txt("诊断日志（不含 PIN、密钥或账号 ID）", 13, 0xff45414d);
    log.setTextIsSelectable(true);
    root.addView(log);
  }

  private void clearSelected() {
    if (autoConnect || client.isChannel()) {
      toast("请先断开连接");
      return;
    }
    BluetoothDevice device = selected();
    if (device == null) return;
    client.clearLocal(device.getAddress());
    toast("已清除该设备的本地凭据");
  }

  private BluetoothDevice selected() {
    int i = selector.getSelectedItemPosition() - 1;
    if (i < 0 || i >= devices.size()) {
      Toast.makeText(this, "请选择已配对的手表", Toast.LENGTH_LONG).show();
      return null;
    }
    return new ArrayList<>(devices.values()).get(i);
  }

  private String sizeLabel(long b) {
    return b < 1024
        ? b + " B"
        : b < 1048576
            ? String.format(Locale.ROOT, "%.1f KiB", b / 1024.0)
            : String.format(Locale.ROOT, "%.1f MiB", b / 1048576.0);
  }

  private int dp(int n) {
    return (int) (n * getResources().getDisplayMetrics().density + 0.5f);
  }

  private TextView txt(String s, int size, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setPadding(0, dp(5), 0, dp(5));
    return t;
  }

  private LinearLayout panel() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private GradientDrawable rounded(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  private Button styled(String s, View.OnClickListener listener) {
    Button b = new Button(this);
    b.setText(s);
    b.setAllCaps(false);
    b.setTextSize(14);
    b.setTextColor(0xff241d50);
    b.setBackground(rounded(PALE, 20));
    b.setMinHeight(dp(48));
    b.setOnClickListener(listener);
    return b;
  }

  private void button(LinearLayout l, String s, View.OnClickListener listener) {
    Button b = styled(s, listener);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(49));
    lp.setMargins(0, dp(4), 0, dp(4));
    l.addView(b, lp);
  }

  private double speed() {
    double v = lastDown > 0 ? lastDown : client.lastSpeedBytesPerSec();
    return v > 0 ? v : 3818;
  }

  private String eta(long bytes) {
    long sec = (long) Math.ceil(bytes / speed());
    return sec < 60 ? sec + " 秒" : (sec / 60) + " 分 " + (sec % 60) + " 秒";
  }

  private String measured() {
    return lastDown > 0 || client.lastSpeedBytesPerSec() > 0 ? "已测速度" : "参考速度（未实测）";
  }

  private LinearLayout card(LinearLayout parent) {
    LinearLayout v = panel();
    v.setPadding(dp(16), dp(12), dp(16), dp(12));
    v.setBackground(rounded(0xfff2f2fa, 24));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(0, dp(6), 0, dp(8));
    parent.addView(v, p);
    return v;
  }

  private void toast(String message) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }

  private boolean ready() {
    if (configured() && connected && client.isPaired() && !autoConnect && !transferring)
      return true;
    showTab("同步");
    toast(autoConnect ? "请等待自动检测完成" : "请先连接手表");
    return false;
  }

  private LinearLayout.LayoutParams weight() {
    return new LinearLayout.LayoutParams(0, -2, 1);
  }

  private LinearLayout row() {
    LinearLayout r = new LinearLayout(this);
    r.setGravity(Gravity.CENTER_VERTICAL);
    return r;
  }

  private TextView bold(String s, int size, int color) {
    TextView t = txt(s, size, color);
    t.setTypeface(Typeface.DEFAULT_BOLD);
    t.setIncludeFontPadding(false);
    t.setPadding(0, 0, 0, 0);
    return t;
  }

  private ImageView icon(int resource, int color) {
    ImageView i = new ImageView(this);
    i.setImageResource(resource);
    i.setColorFilter(color);
    return i;
  }

  private TextView actionText(String text, View.OnClickListener click) {
    TextView t = bold(text, 15, BLUE);
    t.setGravity(Gravity.CENTER_VERTICAL);
    t.setMinHeight(dp(48));
    t.setOnClickListener(click);
    return t;
  }

  private GradientDrawable gradient(
      int start, int end, int radius, GradientDrawable.Orientation direction) {
    GradientDrawable g = new GradientDrawable(direction, new int[] {start, end});
    g.setCornerRadius(dp(radius));
    return g;
  }

  private void pickBook() {
    if (importing) return;
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.setType("*/*");
    i.addCategory(Intent.CATEGORY_OPENABLE);
    startActivityForResult(i, 201);
  }

  private void refreshBooks() {
    disk.execute(
        () -> {
          List<BookStore.Book> result = bookStore.list();
          ui.post(
              () -> {
                if (closed) return;
                books = result;
                BookStore.Book selection = books.isEmpty() ? null : books.get(0);
                for (BookStore.Book b : books)
                  if (chosen != null && chosen.id.equals(b.id)) selection = b;
                chosen = selection;
                renderLibrary();
                renderChapters();
                renderMarks();
                renderJobs();
                launchSync();
              });
        });
  }

  private void renderLibrary() {
    library.removeAllViews();
    LinearLayout hero = panel();
    hero.setPadding(dp(24), dp(24), dp(24), dp(24));
    hero.setMinimumHeight(dp(172));
    hero.setBackground(gradient(0xffdbe2ff, 0xffffdafa, 32, GradientDrawable.Orientation.TL_BR));
    TextView eyebrow = bold("OFFLINE READER   ·   01", 12, BLUE);
    eyebrow.setLetterSpacing(.13f);
    hero.addView(eyebrow);
    TextView headline = bold("书本，轻装上腕", 27, BLUE);
    headline.setPadding(0, dp(20), 0, dp(4));
    hero.addView(headline);
    TextView intro = txt("导入 TXT / EPUB 后可选章同步。TXT 按正则匹配章节标题分章。", 15, BLUE);
    intro.setPadding(0, 0, 0, 0);
    hero.addView(intro);
    library.addView(hero);
    TextView heading = bold("我的书库  ·  " + books.size() + " 本", 23, INK);
    heading.setPadding(0, dp(15), 0, dp(13));
    library.addView(heading);
    for (BookStore.Book book : books) {
      LinearLayout card = row();
      card.setPadding(dp(14), dp(14), dp(14), dp(14));
      card.setBackground(rounded(0xfff4f3fa, 24));
      card.setElevation(dp(1));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
      lp.bottomMargin = dp(12);
      library.addView(card, lp);
      float a = dp(7), b = dp(18);
      float[] radii = {a, a, b, b, b, b, a, a};
      LinearLayout cover = new ShelfCover(this, book.cover, disk, radii);
      cover.setPadding(dp(10), dp(14), dp(8), dp(14));
      GradientDrawable paper =
          gradient(0xff5e538f, 0xff947ac6, 0, GradientDrawable.Orientation.TOP_BOTTOM);
      paper.setCornerRadii(radii);
      cover.setBackground(paper);
      TextView coverName = bold(book.title, 12, Color.WHITE);
      coverName.setMaxLines(3);
      coverName.setEllipsize(TextUtils.TruncateAt.END);
      cover.addView(coverName, new LinearLayout.LayoutParams(-1, 0, 1));
      cover.addView(txt(book.format, 10, Color.WHITE));
      card.addView(cover, dp(77), dp(102));
      LinearLayout detail = panel();
      detail.setPadding(dp(14), 0, 0, 0);
      TextView name = bold(book.title, 20, INK);
      name.setMaxLines(2);
      name.setEllipsize(TextUtils.TruncateAt.END);
      detail.addView(name);
      long count = 0;
      for (BookStore.Chapter c : book.chapters) count += c.chars;
      detail.addView(
          txt(
              book.format + "  ·  " + book.chapters.size() + " 章  ·  " + count + " 字符",
              12,
              0xff4b4955));
      card.addView(detail, weight());
      card.setOnClickListener(
          v -> {
            chosen = book;
            renderChapters();
            showTab("分片");
          });
      ImageView trash = icon(R.drawable.ic_trash, INK);
      trash.setPadding(dp(13), dp(13), dp(13), dp(13));
      trash.setContentDescription("从手机移除" + book.title);
      trash.setOnClickListener(v -> removeBook(book));
      card.addView(trash, dp(48), dp(48));
    }
  }

  private void removeBook(BookStore.Book book) {
    for (int i = 0; i < jobs.length(); i++) {
      if (jobs.optJSONObject(i) != null
          && book.id.equals(jobs.optJSONObject(i).optString("book"))) {
        toast("请先在同步页移除这本书的待传任务");
        return;
      }
    }
    if (transferring || importing) {
      toast("请等待当前任务结束");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("从手机书库移除？")
        .setMessage("移除《" + book.title + "》在应用中的副本。原文件、书签和手表上的章节会保留。")
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "移除",
            (d, w) ->
                disk.execute(
                    () -> {
                      try {
                        bookStore.remove(book);
                        ui.post(
                            () -> {
                              if (!closed) refreshBooks();
                            });
                      } catch (IOException e) {
                        ui.post(() -> toast(e.getMessage()));
                      }
                    }))
        .show();
  }

  private EditText numberField(int value, String hint) {
    EditText field = new EditText(this);
    field.setInputType(2);
    field.setHint(hint);
    field.setContentDescription(hint);
    field.setText(String.valueOf(value));
    field.setSelectAllOnFocus(true);
    return field;
  }

  private void renderChapters() {
    chapterPage.removeAllViews();
    BookStore.Book book = chosen;
    if (book == null) {
      chapterPage.addView(actionText("从书库导入书本  ›", v -> showTab("书库")));
      return;
    }
    chapterPage.addView(actionText(book.title + "   ›", v -> showTab("书库")));
    LinearLayout range = card(chapterPage);
    range.addView(bold("选择章节", 21, INK));
    range.addView(txt("共 " + book.chapters.size() + " 章，每次最多发送 20 章", 14, BLUE));
    EditText first = numberField(1, "起始章"),
        last = numberField(Math.min(20, book.chapters.size()), "结束章");
    LinearLayout line = row();
    line.addView(first, weight());
    line.addView(txt("  至  ", 15, BLUE));
    line.addView(last, weight());
    range.addView(line);
    button(range, "加入同步任务", v -> confirmSend(book, first, last));
    for (int i = 0; i < book.chapters.size(); ) {
      int end = i + 1;
      String group = book.chapters.get(i).group;
      while (end < book.chapters.size() && group.equals(book.chapters.get(end).group)) end++;
      addGroup(chapterPage, group + "  ·  " + (end - i) + " 章", book, i, end, first, last);
      i = end;
    }
  }

  private void addGroup(
      LinearLayout parent,
      String name,
      BookStore.Book book,
      int from,
      int to,
      EditText first,
      EditText last) {
    LinearLayout children = panel();
    children.setPadding(dp(10), 0, 0, 0);
    children.setVisibility(View.GONE);
    parent.addView(
        actionText(
            "▸  " + name,
            v -> {
              boolean expand = children.getVisibility() != View.VISIBLE;
              ((TextView) v).setText((expand ? "▾  " : "▸  ") + name);
              children.setVisibility(expand ? View.VISIBLE : View.GONE);
              if (!expand || children.getChildCount() > 0) return;
              if (to - from > 100) {
                for (int i = from; i < to; i += 100) {
                  int end = Math.min(i + 100, to);
                  addGroup(children, "章节 " + (i + 1) + "–" + end, book, i, end, first, last);
                }
                return;
              }
              for (int i = from; i < to; i++) {
                final int chapter = i + 1;
                children.addView(
                    actionText(
                        chapter + "  ·  " + book.chapters.get(i).title,
                        item -> {
                          first.setText(String.valueOf(chapter));
                          last.setText(
                              String.valueOf(Math.min(chapter + 19, book.chapters.size())));
                          scroll.smoothScrollTo(0, 0);
                        }));
              }
            }));
    parent.addView(children);
  }

  private void confirmSend(BookStore.Book book, EditText first, EditText last) {
    int start, end;
    try {
      start = Integer.parseInt(first.getText().toString()) - 1;
      end = Integer.parseInt(last.getText().toString());
    } catch (NumberFormatException e) {
      toast("请输入章节范围");
      return;
    }
    if (start < 0
        || end <= start
        || end > book.chapters.size()
        || end - start > BookStore.MAX_BATCH) {
      toast("请选择连续的 1 至 20 章");
      return;
    }
    long bytes = 0;
    for (int i = start; i < end; i++) bytes += book.chapters.get(i).bytes;
    new AlertDialog.Builder(this)
        .setTitle("加入第 " + (start + 1) + " 至 " + end + " 章")
        .setMessage(
            sizeLabel(bytes)
                + "  ·  "
                + measured()
                + " "
                + String.format(Locale.ROOT, "%.2f KiB/s", speed() / 1024)
                + "  ·  预计 "
                + eta(bytes))
        .setNegativeButton("取消", null)
        .setPositiveButton("加入同步", (d, w) -> submit(book, start, end))
        .show();
  }

  private boolean configured() {
    return watchIdentity != null;
  }

  private String installedVersion() {
    try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
    catch (Exception e) { return ""; }
  }

  private void openGithub(String url) {
    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
    catch (Exception e) { toast("手机无法打开浏览器，请访问 github.com/yingnya/QuantumReader"); }
  }

  private void mirrorDownload() {
    new AlertDialog.Builder(this).setTitle("蓝奏云下载")
        .setMessage("提取密码：" + GithubUpdate.MIRROR_PASSWORD +
            "\n蓝奏云可能尚未同步最新版本，请以 GitHub 版本为准，下载前核对版本号。")
        .setNegativeButton("取消", null)
        .setPositiveButton("浏览器打开", (d,w) -> openGithub(GithubUpdate.MIRROR)).show();
  }

  private void showUpdateResult(String message) {
    AlertDialog.Builder dialog = new AlertDialog.Builder(this)
        .setTitle("GitHub 更新").setMessage(message +
            "\n\n蓝奏云提取密码：" + GithubUpdate.MIRROR_PASSWORD +
            "（镜像可能滞后，以 GitHub 版本为准）。")
        .setNegativeButton("关闭", null)
        .setNeutralButton("蓝奏云下载", (d,w) -> mirrorDownload());
    String apk = updateResult == null ? "" : updateResult.apkUrl;
    dialog.setPositiveButton(apk.isEmpty() ? "GitHub 发布页" : "GitHub 直链下载",
        (d,w) -> openGithub(apk.isEmpty() ? GithubUpdate.RELEASES : apk)).show();
  }

  private void checkGithubUpdate(boolean manual) {
    if (closed || updateStatus == null) return;
    if (updateChecking) {
      if (manual) { updateManual = true; toast("正在检查更新，请稍候"); }
      return;
    }
    long now = System.currentTimeMillis();
    long elapsed = SystemClock.elapsedRealtime();
    if (manual && lastManualUpdate != 0 && elapsed - lastManualUpdate < 60000L) {
      if (updateResult != null && foreground && !guideOpen) showUpdateResult(updateStatus.getText().toString());
      else toast("刚刚检查过，请稍后再试");
      return;
    }
    SharedPreferences prefs = getPreferences(0);
    long last = prefs.getLong("githubUpdateAttempt", 0);
    String version = installedVersion();
    if (!manual && version.equals(prefs.getString("githubUpdateVersion", "")) &&
        now >= last && last > 0 && now - last < AUTO_UPDATE_INTERVAL) {
      updateStatus.setText(prefs.getString("githubUpdateStatus", "今日已自动检查，可手动刷新"));
      return;
    }
    prefs.edit().putLong("githubUpdateAttempt", now).putString("githubUpdateVersion", version)
        .putString("githubUpdateStatus", "最近已尝试检查更新，可手动刷新").apply();
    if (manual) lastManualUpdate = elapsed;
    updateChecking = true;
    updateManual = manual;
    updateStatus.setText("正在检查 GitHub 更新…");
    updateWorker.execute(() -> {
      GithubUpdate.Result result = GithubUpdate.fetch(version);
      ui.post(() -> {
        if (closed) return;
        updateChecking = false;
        updateResult = result;
        String message;
        if (result.state == GithubUpdate.State.NEWER) {
          message = "发现新版本 " + result.version + (result.apkUrl.isEmpty() ? "。未找到对应安卓 APK，请在 GitHub 发布页核对。" : "，可通过 GitHub 直链下载。");
        } else if (result.state == GithubUpdate.State.CURRENT) {
          message = "当前已是最新版本或更新版本（GitHub 发布：" + result.version + "）。";
        } else {
          message = "暂时无法确认 GitHub 更新，可能是网络或限流，请稍后手动检查。";
        }
        prefs.edit().putString("githubUpdateStatus", message).apply();
        updateStatus.setText(message);
        if (updateManual && foreground && !guideOpen) showUpdateResult(message);
        else if (result.state == GithubUpdate.State.NEWER && foreground && !guideOpen) toast(message);
        updateManual = false;
      });
    });
  }

  private void acknowledgeGuide() {
    getPreferences(0).edit().putBoolean(GUIDE_ACK,true).putBoolean("guideSeen",true).apply();
  }

  private void showGuide() {
    if (closed || guideOpen) return;
    guideOpen=true;
    boolean required=!getPreferences(0).getBoolean(GUIDE_ACK,false);
    ScrollView scrollView=new ScrollView(this);
    LinearLayout guide=panel();
    guide.setPadding(dp(24),dp(12),dp(24),dp(8));
    scrollView.addView(guide);
    guide.addView(bold("重要提示：请保留已签名 HAP 安装包",20,0xff9b2424));
    guide.addView(txt("手机需要读取实际安装到手表上的已签名 HAP，自动识别手表应用包名和签名公钥指纹。请勿随意删除安装包。",16,INK));
    guide.addView(bold("① 找不到 haps 文件夹或 HAP 文件？",18,INK));
    guide.addView(txt("请先在腕连（腕连社区）中检查是否开启了「安装后自动删除安装包」选项（如当前版本提供该选项），建议关闭它，再构建、签名或安装。",16,INK));
    guide.addView(txt("已签名 HAP 通常位于手机内部存储根目录的 haps 文件夹：/storage/emulated/0/haps。打开文件管理器，进入「内部存储 → haps」，不是 Android 系统根目录。若文件夹不存在，可手动创建 haps 文件夹；也可在下载、腕连导出或签名工具指定的保存位置查找。使用腕连快速安装或华为账号登录安装时，请保留并导出实际签名后的 HAP（若该工具提供导出），不要选择原始未签名包；没有导出文件时本应用无法自动找回。",16,INK));
    guide.addView(bold("② 如果安装包已经删除",18,INK));
    guide.addView(txt("请在腕连或签名工具重新构建并签名，然后将新构建的已签名 HAP 重新安装到手表。保留这份安装包，随后在量子阅读器手机端选择完全相同的已签名 HAP。无需恢复出厂或主动卸载原应用。",16,INK));
    guide.addView(bold("③ 如何配置应用指纹",18,INK));
    guide.addView(txt("打开手机端「同步 → 手表应用身份 → 导入已签名 HAP」，在文件选择器进入内部存储的 haps 文件夹或实际保存位置，选中刚才安装到手表的 HAP。应用会在本地读取并核验签名，自动识别包名和公开指纹；核对实际安装的应用并确认保存后再连接。无需华为开发者账号。",16,INK));
    guide.addView(txt("仅当导入格式不受支持时，可使用「手动输入公开指纹」，填写该应用开发者提供的准确「手表包名_签名公钥」，不要猜测，也不要填写证书 SHA-256。",15,BLUE));
    guide.addView(bold("④ 连接与阅读",18,INK));
    guide.addView(txt("只连接自己已配对的手表。出现普通配对确认时，请核对设备。若提示恢复出厂或解绑，请拒绝并断开。手表打开「设置 → 同步」，手机在同步页选择已配对手表，点「自动连接」，允许蓝牙权限。",15,BLUE));
    guide.addView(txt("在书库导入 TXT 或 EPUB，选择起止章，每批最多 20 章，加入同步任务后在同步页点「立即同步」。首次分片可能较慢，保持手表同步页打开并靠近手机。测速只测通信，传书还需要写入和回读。",15,BLUE));
    guide.addView(txt("若传输失败，等待自动重试；长时间停在同一步时可取消、断开重连并重新同步。若确认旧凭据被手表拒绝，手机端自动仅清除该手表与应用身份的本地凭据并重连一次；如手表出现正常配对确认，请本人确认。不会重置手表。可复制诊断日志反馈。",15,BLUE));
    guide.addView(txt("在手表点封面进入目录，左右点按正文边缘翻页，长按正文打开阅读菜单。教程可在同步页再次打开。",15,BLUE));
    AlertDialog dialog=new AlertDialog.Builder(this)
      .setTitle("使用前必读！！！")
      .setView(scrollView)
      .setCancelable(!required)
      .setNeutralButton("配置手表身份",(d,w)->{acknowledgeGuide();showTab("同步");identityContent.setVisibility(View.VISIBLE);updateIdentityHeading();})
      .setPositiveButton("我已阅读", (d,w)->acknowledgeGuide())
      .setOnDismissListener(d->{
        guideOpen=false;
        if (!closed && foreground && updateResult!=null && updateResult.state==GithubUpdate.State.NEWER)
          toast(updateStatus.getText().toString());
      }).create();
    dialog.setCanceledOnTouchOutside(!required);
    dialog.show();
  }

  private boolean canChangeIdentity() {
    if (autoConnect || connected || transferring || client.isChannel() || importingIdentity) {
      toast("请先断开手表并完成当前操作"); return false;
    }
    return true;
  }
  private void importHap() {
    if(!canChangeIdentity()) return;
    Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
    i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
    try { startActivityForResult(i, 202); } catch(Exception e) { toast("无法打开文件选择器"); }
  }
  private void manualIdentity() {
    if(!canChangeIdentity()) return;
    EditText edit=new EditText(this);
    edit.setHint("手表包名_签名公钥");
    if(watchIdentity!=null) edit.setText(watchIdentity.fingerprint);
    AlertDialog d=new AlertDialog.Builder(this).setTitle("手动配置公开指纹").setMessage("仅输入自己安装的手表应用公开指纹，不是证书 SHA-256。").setView(edit).setNegativeButton("取消",null).setPositiveButton("保存",null).show();
    d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
      try { HapIdentity chosen=HapIdentity.manual(edit.getText().toString()); d.dismiss(); confirmIdentity(chosen); }
      catch(Exception e){ edit.setError(e.getMessage()); }
    });
  }
  private void confirmIdentity(HapIdentity chosen) {
    if(!canChangeIdentity()) return;
    new AlertDialog.Builder(this).setTitle("确认手表应用身份").setMessage(chosen.app+"\n"+chosen.fingerprint+"\n请确认是你实际安装的手表应用。").setNegativeButton("取消",null).setPositiveButton("确认",(d,w)->{
      if(!canChangeIdentity())return;
      if(watchIdentity!=null && watchIdentity.fingerprint.equals(chosen.fingerprint)){toast("该身份已配置");return;}
      watchIdentity=chosen;
      getPreferences(0).edit().putString("watchFingerprintV2",chosen.fingerprint).apply();
      endLink("手表身份已更新，请重新连接");
      identityContent.setVisibility(View.GONE); updateGate();
    }).show();
  }
  private void readHap(Uri uri) {
    if(!canChangeIdentity())return;
    importingIdentity=true; toast("正在本地读取并核验 HAP 签名…");
    disk.execute(()->{
      try(InputStream in=getContentResolver().openInputStream(uri)){
        if(in==null)throw new IOException("无法读取文件");
        HapIdentity h=HapIdentity.read(in);
        ui.post(()->{importingIdentity=false;if(!closed)confirmIdentity(h);});
      } catch(Exception e){
        ui.post(()->{importingIdentity=false;if(!closed)new AlertDialog.Builder(this).setTitle("无法识别手表身份").setMessage(e.getMessage()==null?"HAP签名格式不受支持，请使用手动公开指纹。":e.getMessage()).setPositiveButton("确定",null).show();});
      }
    });
  }
  private void updateIdentityHeading() {
    if (identityToggle == null || identityContent == null) return;
    String detail = configured() ? "已配置 · "+watchIdentity.app : "尚未配置";
    identityToggle.setText("手表应用身份 · "+detail+
      (identityContent.getVisibility()==View.VISIBLE ? "   ▴ 收起" : "   ▾ 展开配置"));
  }

  private void updateGate() {
    boolean valid = configured();
    setup.setVisibility(View.VISIBLE);
    updateIdentityHeading();
    center.setVisibility(valid ? View.VISIBLE : View.GONE);
    if(watchIdentityLabel!=null)watchIdentityLabel.setText(valid ? "已配置 · "+watchIdentity.app : "尚未配置手表应用");
    if(account!=null)account.setText(valid ? "手表应用 · "+watchIdentity.app : "未配置手表身份");
  }

  private void syncSettings() {
    LinearLayout form = panel();
    form.setPadding(dp(22), dp(10), dp(22), 0);
    form.addView(txt("在当前阅读进度之后预留的章节数（1–20）", 15, BLUE));
    EditText count = numberField(getPreferences(0).getInt("reserve", 10), "预留章节数");
    form.addView(count);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("同步设置")
            .setView(form)
            .setNeutralButton("修改手表指纹", (d, w) -> manualIdentity())
            .setNegativeButton("取消", null)
            .setPositiveButton("保存", null)
            .show();
    dialog
        .getButton(DialogInterface.BUTTON_POSITIVE)
        .setOnClickListener(
            v -> {
              int value = 0;
              try {
                value = Integer.parseInt(count.getText().toString());
              } catch (NumberFormatException ignored) {
              }
              if (value < 1 || value > 20) {
                count.setError("请输入 1 至 20");
                return;
              }
              getPreferences(0).edit().putInt("reserve", value).apply();
              reserveText.setText("保留后续 " + value + " 章");
              dialog.dismiss();
            });
  }

  private void buildSyncTools() {
    LinearLayout controls = card(center);
    LinearLayout line = row();
    line.addView(bold("自动同步", 18, INK), weight());
    Switch toggle = new Switch(this);
    toggle.setContentDescription("启动时自动连接与同步");
    toggle.setShowText(false);
    toggle.setSwitchMinWidth(dp(52));
    android.graphics.drawable.StateListDrawable track =
        new android.graphics.drawable.StateListDrawable();
    GradientDrawable enabled = rounded(0xff4969be, 18), disabled = rounded(0xff939aa9, 18);
    enabled.setSize(dp(52), dp(30));
    disabled.setSize(dp(52), dp(30));
    track.addState(new int[] {android.R.attr.state_checked}, enabled);
    track.addState(new int[] {}, disabled);
    GradientDrawable thumb = rounded(Color.WHITE, 14);
    thumb.setSize(dp(26), dp(26));
    toggle.setTrackDrawable(track);
    toggle.setThumbDrawable(thumb);
    toggle.setChecked(getPreferences(0).getBoolean("autoSync", false));
    toggle.setOnCheckedChangeListener(
        (v, on) -> {
          getPreferences(0).edit().putBoolean("autoSync", on).apply();
          if (!on) startup = false;
        });
    line.addView(toggle);
    controls.addView(line);
    reserveText = txt("保留后续 " + getPreferences(0).getInt("reserve", 10) + " 章", 14, BLUE);
    controls.addView(reserveText);
    controls.addView(actionText("同步设置   ›", v -> syncSettings()));
    account = txt("", 13, BLUE);
    controls.addView(account);
    LinearLayout tasks = card(center);
    tasks.addView(bold("同步任务", 20, INK));
    pointText = txt("", 14, BLUE);
    tasks.addView(pointText);
    syncInfo = txt("读取腕上进度，合并书签并补齐章节", 14, BLUE);
    tasks.addView(syncInfo);
    tasks.addView(actionText("复制诊断日志", v -> copyLog()));
    syncMeter = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
    syncMeter.setMax(100);
    tasks.addView(syncMeter, new LinearLayout.LayoutParams(-1, dp(10)));
    pendingList = panel();
    tasks.addView(pendingList);
    button(
        tasks,
        "立即同步",
        v -> {
          if (transferring || autoConnect) return;
          if (!connected) {
            runOnConnect = true;
            startClassic();
          } else runSync(jobs.length() == 0);
        });
    tasks.addView(actionText("添加分片任务   ›", v -> showTab("分片")));
    button(
        tasks,
        "从手表读取书签",
        v -> {
          if (!transferring && ready()) client.requestBookmarks();
        });
    button(
        tasks,
        "同步本机书签到手表",
        v -> {
          if (!transferring && ready()) client.syncBookmarks(marks);
        });
  }

  private void renderJobs() {
    pendingList.removeAllViews();
    for (int i = 0; i < jobs.length(); i++) {
      JSONObject job = jobs.optJSONObject(i);
      if (job == null) continue;
      final int index = i;
      LinearLayout item = row();
      String name = markName(job.optString("book"));
      item.addView(
          txt(name + "\n第 " + (job.optInt("from") + 1) + "–" + job.optInt("end") + " 章", 14, INK),
          weight());
      item.addView(
          actionText(
              "移除",
              v -> {
                if (transferring) {
                  toast("请先取消同步");
                  return;
                }
                jobs.remove(index);
                saveJobs();
              }));
      pendingList.addView(item);
    }
    updatePoint();
  }

  private String pointKey() {
    return "point_" + getPreferences(0).getString("watch", "");
  }

  private void updatePoint() {
    String point = getPreferences(0).getString(pointKey(), "");
    try {
      JSONObject p = new JSONObject(point);
      pointText.setText(
          markName(p.getString("book"))
              + " · 第 "
              + (p.getInt("ch") + 1)
              + " 章 · 第 "
              + (p.getInt("p") + 1)
              + " 页");
    } catch (JSONException empty) {
      pointText.setText("尚未获取阅读进度");
    }
  }

  private void saveJobs() {
    getPreferences(0).edit().putString("syncJobs", jobs.toString()).apply();
    renderJobs();
  }

  private void submit(BookStore.Book book, int start, int end) {
    for (int i = 0; i < jobs.length(); i++) {
      JSONObject j = jobs.optJSONObject(i);
      if (j != null
          && book.id.equals(j.optString("book"))
          && start == j.optInt("from")
          && end == j.optInt("end")) {
        showTab("同步");
        toast("该分片已在队列中");
        return;
      }
    }
    try {
      jobs.put(new JSONObject().put("book", book.id).put("from", start).put("end", end));
    } catch (JSONException e) {
      toast("无法保存任务");
      return;
    }
    saveJobs();
    showTab("同步");
    syncInfo.setText("分片已加入，点击立即同步开始传输");
  }

  private void runSync(boolean routine) {
    if (!configured() || !connected || autoConnect || transferring || !client.isPaired()) return;
    JSONObject job = routine ? null : jobs.optJSONObject(0);
    if (!routine && job == null) return;
    if (job != null) {
      String addr = getPreferences(0).getString("watch", "");
      if (job.has("device") && !addr.equals(job.optString("device"))) {
        syncInfo.setText("该分片绑定了其他设备，请切换设备或移除任务");
        return;
      }
      try {
        job.put("device", addr);
      } catch (JSONException invalid) {
        return;
      }
      saveJobs();
    }
    transferring = true;
    showTab("同步");
    int current = session;
    transferBar.setVisibility(View.VISIBLE);
    showPreparation("读取待同步任务",0,-1);
    JSONArray snapshot;
    try {
      snapshot = new JSONArray(marks.toString());
    } catch (JSONException e) {
      snapshot = new JSONArray();
    }
    client.synchronize(
        books,
        snapshot,
        job,
        routine && getPreferences(0).getBoolean("autoSync", false)
            ? getPreferences(0).getInt("reserve", 10)
            : 0,
        new SyncSession.Ui() {
          private void post(Runnable action) {
            ui.post(
                () -> {
                  if (!closed && session == current) action.run();
                });
          }

          public void progress(JSONObject point) {
            post(
                () -> {
                  if (point != null)
                    getPreferences(0).edit().putString(pointKey(), point.toString()).apply();
                  updatePoint();
                });
          }

          public void bookmarks(JSONArray data) {
            post(
                () -> {
                  mergeMarks(data);
                  saveMarks();
                  renderMarks();
                });
          }

          public void log(String message) {
            post(() -> append(message));
          }

          public void preparing(String label,int done,int total) {
            post(()->showPreparation(label,done,total));
          }

          public void starting(String label,int percent) {
            post(() -> {
              showPreparation(label,0,-1);
              preparationTitle.setText("正在传输 · "+percent+"%");
              preparationHint.setText("手表正在逐片写入并校验。开始时可能较慢，请保持同步页打开。");
              syncInfo.setText(label);
              transferStatus.setText(label+" · "+percent+"%");
            });
          }

          public void state(String label, int percent) {
            post(
                () -> {
                  syncInfo.setText(label);
                  closePreparationPage();
                  syncMeter.setIndeterminate(false);
                  syncMeter.setProgress(percent);
                  transferStatus.setText(label + " · " + percent + "%");
                });
          }

          public void finished(boolean ok, String message) {
            post(
                () -> {
                  transferring = false;
                  closePreparationPage();
                  syncMeter.setIndeterminate(false);
                  if(!ok)syncMeter.setProgress(0);
                  transferBar.setVisibility(View.GONE);
                  if (ok && job != null && jobs.optJSONObject(0) == job) {
                    jobs.remove(0);
                    saveJobs();
                  }
                  syncInfo.setText(message);
                  append("同步结果 " + message);
                  if (ok) syncMeter.setProgress(100);
                  if (ok && jobs.length() > 0) runSync(false);
                  else toast(message);
                });
          }
        });
  }

  private void showPreparation(String step,int done,int total) {
    boolean known=total>0;
    String label="正在初始化分片… · "+step+(known?" "+Math.min(done,total)+"/"+total:"");
    syncInfo.setText(label);
    transferStatus.setText(label);
    syncMeter.setIndeterminate(!known);
    preparationStep.setText(known ? step + " " + Math.min(done, total) + "/" + total : step);
    if(preparationPage.getVisibility()!=View.VISIBLE){
      preparationStart=SystemClock.elapsedRealtime();
      preparationTitle.setText("正在准备同步");
      preparationHint.setText("首次分片可能需要一点时间，准备好后会自动发送。");
      mainPage.setVisibility(View.GONE);
      preparationPage.setVisibility(View.VISIBLE);
      showElapsed.run();
    }
    if(known)syncMeter.setProgress(Math.max(0,Math.min(100,done*100/total)));
  }

  private LinearLayout buildPreparationPage() {
    LinearLayout page = panel();
    page.setGravity(Gravity.CENTER);
    page.setPadding(dp(28), dp(24), dp(28), dp(24));
    page.setBackgroundColor(BG);

    ProgressBar indicator = new ProgressBar(this);
    indicator.setIndeterminate(true);
    indicator.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(0xff4969be));
    indicator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    page.addView(indicator, new LinearLayout.LayoutParams(dp(48), dp(48)));

    TextView title = preparationTitle = bold("正在准备同步", 26, INK);
    title.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
    titleParams.topMargin = dp(26);
    page.addView(title, titleParams);

    preparationStep = txt("", 16, BLUE);
    preparationStep.setGravity(Gravity.CENTER);
    page.addView(preparationStep, new LinearLayout.LayoutParams(-1, -2));

    TextView hint = preparationHint = txt("", 14, BLUE);
    hint.setGravity(Gravity.CENTER);
    page.addView(hint, new LinearLayout.LayoutParams(-1, -2));
    elapsedText=txt("",14,BLUE);
    elapsedText.setGravity(Gravity.CENTER);
    page.addView(elapsedText,new LinearLayout.LayoutParams(-1,-2));
    TextView cancel = actionText("取消同步", v -> client.cancelReaderTransfer());
    cancel.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams cancelParams = new LinearLayout.LayoutParams(-1, dp(48));
    cancelParams.topMargin = dp(22);
    page.addView(cancel, cancelParams);
    page.setVisibility(View.GONE);
    return page;
  }

  private void closePreparationPage() {
    if (preparationPage == null || preparationPage.getVisibility() != View.VISIBLE) return;
    ui.removeCallbacks(showElapsed);
    preparationPage.setVisibility(View.GONE);
    mainPage.setVisibility(View.VISIBLE);
  }

  @Override
  public void onBackPressed() {
    if (preparationPage != null && preparationPage.getVisibility() == View.VISIBLE) {
      client.cancelReaderTransfer();
      return;
    }
    super.onBackPressed();
  }

  private void launchSync() {
    if (!startup || !configured() || !getPreferences(0).getBoolean("autoSync", false)) return;
    startup = false;
    runOnConnect = true;
    startClassic();
  }

  private void mergeMarks(JSONArray incoming) {
    if (incoming == null) return;
    int skipped = 0;
    for (int i = 0; i < incoming.length(); i++) {
      JSONObject x = incoming.optJSONObject(i);
      if (x == null) continue;
      boolean exists = false;
      for (int k = 0; k < marks.length(); k++) {
        JSONObject m = marks.optJSONObject(k);
        if (m != null
            && m.optString("book").equals(x.optString("book"))
            && m.optInt("ch") == x.optInt("ch")
            && m.optInt("p") == x.optInt("p")
            && m.optInt("v", 2) == x.optInt("v", 2)) {
          exists = true;
          break;
        }
      }
      if (!exists) {
        if (marks.length() < 10) marks.put(x);
        else skipped++;
      }
    }
    if (skipped > 0) append("本地书签已满，保留现有10条；其余 " + skipped + " 条未合并");
  }

  private void saveMarks() {
    getPreferences(0).edit().putString("bookmarks", marks.toString()).apply();
  }

  private String markName(String id) {
    for (BookStore.Book book : books) if (book.id.equals(id)) return book.title;
    return id;
  }

  private void renderMarks() {
    bookmarkPage.removeAllViews();
    bookmarkPage.addView(txt("书签", 30, 0xff22202b));
    LinearLayout c = card(bookmarkPage);
    c.addView(txt("最多10个。可从手表取回，也可将本机列表发送到手表。", 14, 0xff494554));
    button(c, "前往同步中心", v -> showTab("同步"));
    button(c, "添加本地书签", v -> addMark());
    for (int i = 0; i < marks.length(); i++) {
      JSONObject m = marks.optJSONObject(i);
      if (m == null || "builtin".equals(m.optString("book"))) continue;
      final int n = i;
      LinearLayout item = card(bookmarkPage);
      item.addView(
          txt(
              markName(m.optString("book"))
                  + " · 第"
                  + (m.optInt("ch") + 1)
                  + "章 · 第"
                  + (m.optInt("p") + 1)
                  + "页",
              16,
              0xff22202b));
      button(
          item,
          "删除本地书签",
          v -> {
            marks.remove(n);
            saveMarks();
            renderMarks();
          });
    }
  }

  private void addMark() {
    if (marks.length() >= 10) {
      Toast.makeText(this, "最多10个书签", Toast.LENGTH_SHORT).show();
      return;
    }
    LinearLayout l = panel();
    EditText id = new EditText(this), ch = new EditText(this), page = new EditText(this);
    id.setHint("书籍ID（书库ID）");
    if (chosen != null) id.setText(chosen.id);
    ch.setHint("章（从1开始）");
    page.setHint("页（从1开始）");
    ch.setInputType(2);
    page.setInputType(2);
    l.addView(id);
    l.addView(ch);
    l.addView(page);
    new AlertDialog.Builder(this)
        .setTitle("添加书签")
        .setView(l)
        .setNegativeButton("取消", null)
        .setPositiveButton(
            "保存",
            (d, w) -> {
              try {
                String key = id.getText().toString();
                if ("builtin".equals(key)) throw new Exception("旧内置书已移除");
                int a = Integer.parseInt(ch.getText().toString()) - 1,
                    p = Integer.parseInt(page.getText().toString()) - 1;
                if (!key.matches("builtin|[A-Za-z0-9]{8,24}") || a < 0 || p < 0)
                  throw new Exception("输入有误");
                marks.put(new JSONObject().put("book", key).put("ch", a).put("p", p).put("v", 3));
                saveMarks();
                renderMarks();
              } catch (Exception e) {
                Toast.makeText(this, "书签格式错误", Toast.LENGTH_SHORT).show();
              }
            })
        .show();
  }

  private void importUri(Uri uri) {
    if (importing) return;
    importing = true;
    fab.setAlpha(.5f);
    importLabel.setText("正在导入…");
    disk.execute(
        () -> {
          try {
            String name = "book.txt";
            try (android.database.Cursor c =
                getContentResolver()
                    .query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
              if (c != null && c.moveToFirst()) name = c.getString(0);
            }
            if (name == null || !name.toLowerCase(Locale.ROOT).matches(".*\\.(txt|epub)$"))
              throw new IOException("请选择TXT或EPUB");
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("无法读取文件");
            BookStore.Book b = bookStore.importBook(in, name);
            ui.post(
                () -> {
                  chosen = b;
                  toast("已导入 " + b.title);
                });
          } catch (Exception e) {
            runOnUiThread(
                () -> Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show());
          } finally {
            runOnUiThread(
                () -> {
                  if (closed) return;
                  importing = false;
                  fab.setAlpha(1f);
                  importLabel.setText("导入书本");
                  refreshBooks();
                });
          }
        });
  }

  private void copyLog() {
    android.content.ClipboardManager clipboard =
        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("量子阅读器诊断", logText.toString()));
    toast("已复制诊断日志");
  }

  private void append(String s) {
    if (closed || log == null) return;
    String tm = new java.text.SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date());
    logText.append(tm).append(" ").append(s).append("\n");
    if (logText.length() > 30000) logText.delete(0, logText.length() - 30000);
    getPreferences(0).edit().putString("diagnosticLog", logText.toString()).apply();
    log.setText(logText.toString());
  }

  private boolean permitted() {
    if (Build.VERSION.SDK_INT >= 31)
      return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)
              == PackageManager.PERMISSION_GRANTED
          && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
              == PackageManager.PERMISSION_GRANTED;
    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        == PackageManager.PERMISSION_GRANTED;
  }

  private void request() {
    if (Build.VERSION.SDK_INT >= 31)
      requestPermissions(
          new String[] {Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT},
          5);
    else requestPermissions(new String[] {Manifest.permission.ACCESS_FINE_LOCATION}, 5);
  }

  @Override
  public void onRequestPermissionsResult(int r, String[] p, int[] g) {
    super.onRequestPermissionsResult(r, p, g);
    if (r != 5) return;
    boolean resume = pendingConnect;
    pendingConnect = false;
    if (!permitted()) {
      status.setText("需要蓝牙权限才能连接");
      return;
    }
    if (resume) {
      loadBonded();
      startClassic();
    } else scan();
  }

  private void loadBonded() {
    try {
      devices.clear();
      labels.clear();
      labels.add("选择已配对的手表");
      listAdapter.notifyDataSetChanged();
      selector.setSelection(0);
      int match = 0, matches = 0, saved = 0;
      for (BluetoothDevice b : adapter.getBondedDevices()) {
        add(b, null, true);
        if (b.getAddress().equals(getPreferences(0).getString("watch", ""))) saved = devices.size();
        String name = b.getName();
        if (name != null
            && (name.toUpperCase(Locale.ROOT).contains("WATCH")
                || name.contains("手表")
                || (b.getBluetoothClass() != null
                    && b.getBluetoothClass().getDeviceClass()
                        == BluetoothClass.Device.WEARABLE_WRIST_WATCH))) {
          matches++;
          match = devices.size();
        }
      }
      if (saved != 0) selector.setSelection(saved);
      else if (matches == 1 && getPreferences(0).getString("watch", "").isEmpty())
        selector.setSelection(match);
      updateConnection();
    } catch (Exception e) {
      append("无法读取已配对设备");
    }
  }

  private void add(BluetoothDevice d, String advertised, boolean bonded) {
    try {
      String name = advertised != null ? advertised : d.getName();
      if (name == null) name = "未命名设备";
      String addr = d.getAddress();
      if (devices.containsKey(addr)) return;
      devices.put(addr, d);
      String suffix = addr.length() > 5 ? addr.substring(addr.length() - 5) : addr;
      labels.add(name + (bonded ? " · 已配对" : " · BLE") + " · " + suffix);
      listAdapter.notifyDataSetChanged();

    } catch (Exception ignored) {
    }
  }

  private void scan() {
    if (!permitted()) {
      request();
      return;
    }
    if (adapter == null || !adapter.isEnabled()) {
      append("请在系统设置打开蓝牙");
      return;
    }
    stopScan();
    devices.clear();
    labels.clear();
    listAdapter.notifyDataSetChanged();
    loadBonded();
    scanner = adapter.getBluetoothLeScanner();
    if (scanner == null) {
      append("BLE 扫描不可用");
      return;
    }
    try {
      scanner.startScan(
          null,
          new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),
          scanCallback);
      scanning = true;
      append("扫描 10 秒；选择你的手表，不选择其他设备");
      ui.postDelayed(() -> stopScan(), 10000);
    } catch (Exception e) {
      append("扫描失败 " + e.getClass().getSimpleName());
    }
  }

  private final ScanCallback scanCallback =
      new ScanCallback() {
        @Override
        public void onScanResult(int t, ScanResult r) {
          String n = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName();
          String name = n == null ? "" : n.toUpperCase(Locale.ROOT);
          boolean h = false;
          if (r.getScanRecord() != null && r.getScanRecord().getServiceUuids() != null)
            for (ParcelUuid id : r.getScanRecord().getServiceUuids())
              if (id.toString().startsWith("0000fe86")) h = true;
          if (h || name.contains("HUAWEI") || name.contains("WATCH"))
            runOnUiThread(() -> add(r.getDevice(), n, false));
        }

        @Override
        public void onScanFailed(int e) {
          runOnUiThread(() -> append("扫描错误 " + e));
        }
      };

  private void stopScan() {
    if (scanning && scanner != null) {
      try {
        scanner.stopScan(scanCallback);
      } catch (Exception ignored) {
      }
      scanning = false;
    }
  }

  @Override
  protected void onActivityResult(int r, int result, Intent d) {
    super.onActivityResult(r, result, d);
    if (r == 201 && result == RESULT_OK && d != null && d.getData() != null) {
      importUri(d.getData());
      return;
    }
    if (r == 202 && result == RESULT_OK && d != null && d.getData() != null) {
      readHap(d.getData());
    }
  }

  @Override protected void onResume() { super.onResume(); foreground = true; }
  @Override protected void onPause() { foreground = false; super.onPause(); }

  @Override
  protected void onDestroy() {
    closed = true;
    stopScan();
    ui.removeCallbacksAndMessages(null);
    updateWorker.shutdownNow();
    disk.shutdownNow();
    if (client != null) client.close();
    super.onDestroy();
  }
}
