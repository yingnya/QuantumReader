# 构建说明：API6 Lite Wearable 1.0.46 Beta

## 对应源与发行身份
正式应用的 entry/src 逐文件与实际未签名发行 APP 的构建源码一致。正式包名 com.quantstrato.reader，versionName 1.0.46/versionCode 1000046，vendor 与 About 作者 QuantStrato；保留用户提供的 Beta 版本图及同步诊断标记 build_1_0_44_packetfiles。
原始 API6 单页快照超出编译堆时的兼容修复仅涉及 UI：详情/删除确认分离成 pages/detail/index；书架主页面与数字键盘未拆。原 ReaderStore、Reading、StorageCore、Writer、SyncCore、Protocol、SyncBatch、link 页面等业务源保持不变。新 UI bundle 保留旧目录 readArrayBuffer fallback，以 tests/prepare-view-core.cjs 再生。

## 工具链配置
安装/配置华为官方 API6 2.2.0.3 SDK、Node14.21.3、Gradle7.3、JDK17；依据个人环境创建根目录 local.properties（不要提交）：
```properties
sdk.dir=/your/path/to/harmony-sdk
hwsdk.dir=/your/path/to/harmony-sdk
nodejs.dir=/your/path/to/node-v14.21.3
```
使用工具链自带 ACE loader 及锁定依赖；需能通过华为官方 Gradle 仓库解析插件。无需在仓库配置证书。先运行 README 中四套测试。普通源修改后如影响 UI 共用依赖，执行 node tests/prepare-view-core.cjs，并再次执行四套测试；如同步逻辑未改变，不要重新生成 ReaderSyncCore.js。确实修改同步源后才由原 tests/prepare-sync-core.cjs 生成，并做新回归/真机验证。

## 复现精确 1.0.46 的已确认连接页字节码
华为旧 webpack 针对各路由独立生成模块编号。仅拆 UI 也会导致原样链接编译的模块编号发生改变，因此该发行将独立的原始连接页编译快照锁定为本次经过确认的原链接 BC，有以下 SHA256：
```
58221beff206f5f07e99b4fb22540d0e93162bbb4a2932df8c77a32d6bcad1f3
```
仓库不包含 BC 二进制。reproduce/original-link-source 是完整的编译参考源布局（仅编译参考，不是安装候选），可使用同一工具链重新生成。原项目 index.bc 缺失属于已知官方旧编译器限制，连接页仍可单独生成。参考项目测试槽包名仅用于复现编译，不携带任何证书或个人签名。请复制本地 local.properties 到参考工程，并独立执行：
```sh
cd reproduce/original-link-source
gradle --offline :entry:generateDebugJsBin -x :entry:validateDebugSigning -x :entry:signDebugJsBin
sha256sum entry/build/intermediates/js/debug/normal/lite/assets/js/default/pages/link/index.bc
cd ../..
```
若无法得到精确摘要，停止并报告，不用其他版本冒充。本版链接和其依赖必须逐字节与参考源对应。然后从正式工程生成 release：
```sh
gradle --offline :entry:generateReleaseJsBin :entry:packageReleaseHap packageReleaseApp -x :entry:validateReleaseSigning -x :entry:signReleaseJsBin -x :entry:signReleaseHap -x signReleaseApp
```
核对全部五个实际 JRRY（app/index/link/settings/detail），不能只看 Gradle SUCCESS。完整复现流程的固定操作由 `tools/pin-release-link.py` 完成，先确保原始参考编译生成的 BC 摘要精确一致，再替换正式 release 中间快照及等长未签名 BIN 资源，删除旧 HAP/APP 输出：
```sh
python tools/pin-release-link.py
gradle --offline :entry:packageReleaseHap packageReleaseApp -x :entry:generateReleaseJsBin -x :entry:generateReleaseJsManifest -x :entry:compileReleaseJsWithNode -x :entry:validateReleaseSigning -x :entry:signReleaseJsBin -x :entry:signReleaseHap -x signReleaseApp
```
随后由官方 app packaging 任务生成真实 APP（外层含 pack.info 和 HAP）；检查内部 config.json、JS manifest、所有真实 JRRY 与图像资源、签名文件不存在及 ZIP CRC。除设置页因作者文本变化，app/index/link/detail 已确认与原真机版本的四个快照完全相同。用户应在合法社区签名流程中自行签名；不提交生产/调测私钥或设备 Profile，不从已签名包中复用签名。
未来版本修改链接逻辑时，不可盲目沿用本版旧链接摘要或二进制。

## 运行时限制及回归
GT3 Lite 的旧 JerryScript 官方桌面测试堆约 48KiB。真实编译 app/index/link/settings/detail；小章查询、旧章节阅读、新详情页示例书统计、取消、恢复书架页、删除测试通过。完整39分片桌面官方夹具因内存退出10；四套主机源测试通过不等于真机无限传输。
保持独立的 native 文件回调事件、分块文件写回读验证及 r_end 独立目录提交，真实持久化才发送 r_done。不要增加无界队列、跨页实例缓存或重复扫描，不随意把最后一片ACK和已提交混为一谈。保持旧目录及旧分片格式兼容，禁止未经用户同意删除既有数据。

复现验证：在公开源码的 reference 工程将作者显示统一为 QuantStrato 后，实际重新执行官方 API6 2.2.0.3 构建，生成的独立 link.bc 仍精确等于上列 SHA256。参考工程的 index.bc 仍因旧编译堆限制缺失，符合预期。发布源码只保留源文件和重现脚本。
