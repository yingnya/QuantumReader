# QuantumReader Android 0.4.11（versionCode 21）
- 去掉标题栏量子阅读器上方英文标记，应用名和包名不变。
- 「同步 → 关于与更新」新增 GitHub 仓库、手动检查、正式发布下载入口。
- 自动检查启动时异步读取公开 latest release API，每个版本每日最多一次；手动间隔至少 60 秒。仅 HTTPS，短超时、有限响应大小、忽略草稿和预发布；数字版本比较，不提示降级。断网、限流或错误不妨碍同步和阅读；不自动安装。
- 首次使用教程加入内部存储 haps/ 下载路径、安装后自动删除选项提示。安装包丢失时重新签名并安装、导入完全相同的 HAP；不需要登录华为开发者账号、不恢复出厂。
- 保留 0.4.10 身份配置、动态 P2P、HiChain、书籍、书签、分片与传输逻辑。未更改手表源码和协议。
- INTERNET 仅用于 GitHub 公共更新检查，不读取或发送设备标识、书籍、凭据、公钥等信息。
- 本地测试入口：tests/update/GithubUpdateTest.java，JDK17、org.json.jar，编译 GithubUpdate.java 一同运行。测试覆盖版本解析、预发布、防降级、错误响应、断网、重定向、限流与响应限制。

下载可选 GitHub 最新发布中准确匹配 Android 版本的 APK 直链，或蓝奏云 https://wwavl.lanzn.com/b00ehe5u7e（提取码 6cgb，镜像可能滞后，请以 GitHub 版本为准），均使用外部浏览器。不自动安装、无匹配资产时只打开官方发布页。

构建验证：JDK17 / Gradle8.10.2 / AGP8.6.1 / SDK34，31 个 Gradle 任务成功；24 项更新检查测试、15 项 HAP 身份验证、原协议/测速/ReaderTransfer/提交超时四组测试全部通过。实际公开 GitHub API 返回 v0.4.10、正式资产 QuantumReader-Android-v0.4.10.apk，路径符合直链校验。真实手机 UI、浏览器打开/下载及手表通信仍需真机确认。
