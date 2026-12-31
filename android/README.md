当前版本见 [Android 0.4.9 更新说明](VERSION-0.4.9.md)。

当前候选版本见 [Android 0.4.7 变更和测试](VERSION-0.4.7.md)。

当前版本见 [量子阅读器 Android 0.4.1 测试说明](VERSION-0.4.1.md)。以下为早期通信版本记录。

# 量子互联·直连 v0.2.0
原创 Android 测试客户端，GT3 API6 已安装的手表测试包 1.0.15（com.quantstrato.textprobe）保持不变。
Android 独立包 com.quantstrato.linkdirect；线协议的手机逻辑包名 com.quantstrato.linkdemo 和原 HAP 一致。
BLE FE86 / FE01 / FE02，以及基于 Gadgetbridge GT3 coordinator 的经典蓝牙 RFCOMM SDP。
只读 LinkParams、安全协商、用户确认 HiChain op1 与会话认证 op2、AES-CBC/GCM、P2P 0x34 Ping/Pong。
不发送初始化账号设置、ExtendedAccount、解绑、恢复出厂、健康数据或文件传输命令；
仍只能对本人设备在清楚风险后进行认证，实际固件可能出现重新配对请求，请拒绝恢复出厂。
本地设备标识及认证令牌使用本应用私有存储，令牌加 Android Keystore 加密。仅清除本地凭据不会动手表。
可选官方开发者中心 UID 提取只读取明确标签的17位数字，需用户点击完成登录；退出清除 WebView 登录数据。
参考 HuaSideload (AGPL-3.0) https://github.com/burak4arslan/huawei-watch-sideload-ios/tree/5c85523f8079c710295bce79bc31d24c619067e5 ，Gadgetbridge (AGPL-3.0) https://github.com/Freeyourgadget/Gadgetbridge/tree/a0948ee1cbc2a870f91d313f8e37df5f524465f7 。本项目 AGPL-3.0。
构建：JDK17、Gradle8.10.2、AGP8.6.1、Android SDK34 extension12，生成 :app:assembleDebug。
测试：CRC、TLV、分片重组、损坏 CRC、CBC/GCM、P2P ACK、HMAC、模拟 HiChain op1/op2、失败验证停止、UID 正则及 DOM 模拟均通过。
真实登录、GT3 蓝牙物理连接、HiChain 兼容性、Ping/Pong 未在云端真机验证。

## v0.2.1 双向有效载荷测速
用户实际 GT3 真机确认 RFCOMM 双向收发正常，BLE 不通。Android app 保持原包名、证书及本地认证数据；
HAP 升至测试槽 1.0.16，仍为 com.quantstrato.textprobe。连接后手机发 bench_start(dir/len/n/id)，
对端 ready 后 sender 逐块发送 ASCII 256/512/800 B，每一块接收端校验重复字符和序号，应用层 ACK 确认才发下一块。
3秒超时最多重传2次；错误/超时/取消均不报虚假结果。总上限50×800=40000 B；
主测速口径为发送端首包到末 ACK 的有效载荷 goodput（非裸蓝牙速度），上行另显示手机首包到末包接收窗口。
JVM BenchTest 覆盖两方向、40 KB、重复/错误包、坏 ID、重传上限及取消。GT3 新测速版本实际速率待用户反馈。

## v0.2.2 重连诊断
用户反馈首轮真机双向成功、随后连接及认证不稳定。经典蓝牙仅从系统已配对 GT3 连接，
连接前短暂等待、首次连接失败最多延时重试一次、点击去抖、15秒连接超时；
使用同一连接成功探测的 LinkParams，明确记录协商类型和 HiChain groupErrorMsg，
若旧凭据拒绝，提示用户明确清除本应用凭据再连接，绝不自动重置或发送账户设置。
保留原有测吞吐流程、同 Android 包名及签名。JVM 协议与 BenchTest 均通过，真机稳定性待验证。
