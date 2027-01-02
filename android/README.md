# Android 0.4.13 — 签名 HAP 兼容性修复

兼容腕连快速安装/华为账号登录安装生成的已签名 Lite Wearable HAP（经验证的 `signed.bin` 内层 v1000 格式），不再仅因没有外层 ZIP 签名块而误报未签名。支持包名后续分段以数字开头的实际签名身份；仍完整验证签名 CMS、Profile 证书与包名一致性及实际 BIN 摘要。此前支持的外层签名 HAP 仍经完整核验；损坏的签名、未签名文件和不可识别格式不会自动通过。仅本地身份识别，不替代设备端官方签名链及安装校验。

使用腕连快速安装或华为账号登录安装后，请导入**实际安装的已签名 HAP**；若没有 haps 文件夹，可查看签名工具保存/导出位置（若提供导出）。已删除或未导出的安装包不能由阅读器自动找回。原传输及认证核心、手表端代码不变。详见 [VERSION-0.4.13.md](VERSION-0.4.13.md)。

# Android 0.4.12

「同步 → 关于与更新」默认收起、点击展开；初次打开或从旧版升级时显示一次新版「使用前必读！！！」并明确确认。说明腕连安装后自动删除安装包选项、HAP 保存路径、安装包丢失时重新构建签名和安装、导入同一已签名 HAP 自动配置指纹步骤。手表、传输、身份校验与更新算法未变。
手表应用身份配置卡亦支持独立折叠。明确的旧本地认证凭据被拒时自动清除对应设备与应用身份的 token，重连仅一次；保留系统配对，普通超时不清除，需要正常 PIN 时仍由用户确认。

# Android 0.4.11

在「同步 → 关于与更新」可检查 GitHub 最新正式发布，应用启动每 24 小时自动尝试一次、手动检查间隔至少 60 秒。只读取公开 HTTPS 发布信息，不上传设备信息、书籍或签名身份；失败不会阻断离线使用。不自动下载安装，点击官方发布页面自行下载。更新了首次使用中 HAP 文件查找说明及标题栏，并添加开源仓库入口。

仓库：https://github.com/yingnya/QuantumReader


# 0.4.10 Android 身份配置修复

在「同步」导入你实际安装到手表上的**已签名 HAP**，或手填公开的 `手表包名_签名公钥`，确认后连接。应用不再强制登录或填写华为开发者 ID，也不再内置任何手表目标包名或默认指纹。旧的按蓝牙地址保存的认证凭据不再自动读取；新版按手表签名身份和地址隔离凭据，旧书籍、章节、书签和同步任务保持原样。无需重置手表。

导入支持已验证的 Lite Wearable HAP v2 ZIP 签名块、单个 ECDSA SHA-256/384/512 摘要及 P-256 应用签名证书，含原测试设备的双层签名 BIN 包和普通签名 HAP（其他格式可以手填公开指纹）。核验签名者证书、Profile 声明的包名及证书、实际文件包名、外层归档摘要和 CMS 签名；双层包额外确认内外签名身份一致。这是本地识别功能，不替代华为设备上的受信签名链、设备授权及安装验证。不支持的签名格式会提示手填，不会回退到其他身份。详见 VERSION-0.4.10.md。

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
历史版本的开发者 ID 提取功能不再是连接前提，0.4.10 已从应用入口移除。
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

下载可选 GitHub 最新发布中准确匹配 Android 版本的 APK 直链，或蓝奏云 https://wwavl.lanzn.com/b00ehe5u7e（提取码 6cgb，镜像可能滞后，请以 GitHub 版本为准），均使用外部浏览器。不自动安装、无匹配资产时只打开官方发布页。
