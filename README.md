# 量子阅读器 QuantumReader

由 **QuantStrato（量子平流）** 开发的华为轻鸿蒙手表离线阅读应用，配套 Android 手机客户端，支持将电子书同步至手表后离线阅读。

# Android客户端（导入书本）下载⬇️

**Android 系统要求：最低 Android 6.0（API 23，安装要求），建议 Android 12 及以上。Android 6–11 尚未完成真机同步验证，手机需支持蓝牙。**

> [!WARNING]
> **重大BUG：请立即更新至 Android v0.4.12。** 0.4.9 及更早的相关版本固定使用了开发者测试手表包名和签名公钥指纹，可能导致其他用户无法正常认证连接。新版会根据你实际安装的已签名 HAP 自动识别正确应用身份，无需登录开发者账号。请安装 0.4.12 后，在同步页导入与手表安装包完全相同的已签名 HAP。
>
## 下方的下载链接 国内用户建议按顺序尝试

## 🐧 [QQ闪传（可能会过期） Android v0.4.12（最新版）](https://qfile.qq.com/q/jrnZXgA2oE) 

## ☁️ [国内蓝奏云下载 Android v0.4.12（最新版）](https://wwavl.lanzn.com/b00ehe8ycb) 密码：`hmrz`
> [!IMPORTANT]
> *PS：蓝奏云可能会出现需要会员的情况，如果手机端访问需要会员，可以把浏览器 UA 改成电脑端访问下载
>



## 📥 [GitHub 下载 Android v0.4.12（最新版）](https://github.com/yingnya/QuantumReader/releases/download/v0.4.12/QuantumReader-Android-v0.4.12.apk)

新版继续保留动态手表应用身份：不内置测试包名或指纹，无需登录华为开发者 ID。新增首次使用必读、可折叠的应用身份与更新卡片、GitHub 自动检查和下载，以及明确旧凭据被拒时仅清除对应本地 token 并自动重连一次。手表端无需更新。[查看 v0.4.12 发布说明](https://github.com/yingnya/QuantumReader/releases/tag/v0.4.12)。

## 适用设备

手表端仅面向支持 **API 6 的轻鸿蒙（Lite Wearable）圆形屏幕设备**。已在 HUAWEI WATCH GT 3 上验证核心同步与阅读功能；其他符合条件的设备仍需实际验证。不支持方形屏幕或不同应用架构的设备。

## 主要功能

- 手机导入 TXT、EPUB 文本电子书，按章节选择并同步。
- 经典蓝牙直连传输，支持分片、校验、断点核查和书签同步。
- 手表离线阅读、书库与章节管理，黑底白字。

## 界面预览

<p align="center"><img src="docs/screenshots/main-menu.png" alt="量子阅读器主菜单" width="280" /></p>

以下为社区展示图的独立原图（界面及数据仅作示意）。

| 等待连接 | 已连接 | 正在同步 |
| :---: | :---: | :---: |
| ![等待连接](docs/screenshots/01-waiting.png) | ![已连接](docs/screenshots/02-connected.png) | ![正在同步](docs/screenshots/03-syncing.png) |
| 同步完成 | 书架 | 书籍详情 |
| ![同步完成](docs/screenshots/04-complete.png) | ![书架](docs/screenshots/05-bookshelf.png) | ![书籍详情](docs/screenshots/06-book-detail.png) |
| 阅读 | 自动翻页 | GitHub |
| ![阅读](docs/screenshots/07-reader.png) | ![自动翻页](docs/screenshots/08-auto-page.png) | ![GitHub](docs/screenshots/09-github.png) |

## 下载与使用

通过 [Releases](https://github.com/yingnya/QuantumReader/releases) 获取 Android APK 与手表端未签名 HAP。手表 HAP 需要针对自己的设备完成合法签名后才能安装；也可从社区获取已发布的手表版本。打开手机端「同步」，导入实际安装到手表的已签名 HAP 或手动填写真实包名、公钥指纹，认证后选择章节同步；无需登录华为开发者账号。

**使用前必读：** 在手机内部存储根目录的 `haps` 文件夹（通常是 `/storage/emulated/0/haps`）或安装工具的导出/下载目录找到签名安装包。若找不到，请检查腕连是否开启「安装后自动删除安装包」（若版本提供该选项）。若已经删除，请重新构建、签名，将新签名 HAP 安装到手表，再在手机「同步 → 手表应用身份 → 导入已签名 HAP」选择完全相同的包，确认自动读取的包名及公钥指纹。指纹配置不需要登录华为开发者账号，不要猜测指纹。

「同步 → 关于与更新」默认折叠，展开可手动检查 GitHub 更新和下载。应用启动时自动检查公开 GitHub 正式发布，不上传手表身份、书籍或凭据，不自动安装。蓝奏云链接已开放；镜像可能滞后，请核对版本为 0.4.12，以 GitHub 为准。

若确认旧本地认证凭据被拒，应用自动仅清除当前设备和手表签名身份对应的 token，断开并重新连接一次；普通网络超时不会清除凭据，系统配对和书籍会保留。正常配对 PIN 仍需本人确认。请勿接受恢复出厂设置提示。手表端不需要联网即可阅读已同步内容。

## 关于本仓库

本仓库按 AGPL-3.0 公开量子阅读器两端对应源码。

- [手表端源码（1.0.46 Beta）](watch/)：正式包名 `com.quantstrato.reader`。
- [Android 端源码（0.4.12，versionCode 22）](android/)：包名 `com.quantstrato.linkdirect`。

手表端仅提供未签名 HAP，不提供证书或设备专用签名包。构建说明见各端目录，签名证书、私钥及私人书籍不随源码提供。

许可证：[GNU AGPL-3.0](LICENSE)。第三方素材保留各自许可证。

开发者：江以晴-量子平流QuantStrato

## 项目致谢

蓝牙通信与认证方案的研究参考了以下开源项目，感谢其作者与贡献者：

- [HuaSideload](https://github.com/burak4arslan/huawei-watch-sideload-ios)（AGPL-3.0）：轻鸿蒙手表的双向通信与开发示例。参考版本：[5c85523](https://github.com/burak4arslan/huawei-watch-sideload-ios/tree/5c85523f8079c710295bce79bc31d24c619067e5)。
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)（AGPL-3.0）：华为设备蓝牙协议与配对研究。参考版本：[a0948ee](https://github.com/Freeyourgadget/Gadgetbridge/tree/a0948ee1cbc2a870f91d313f8e37df5f524465f7)。

第三方项目仍适用各自的许可；致谢不替代许可义务。

## 站外贡献者

感谢通过 QQ、社区及其他站外渠道提供问题反馈、真机测试和改进建议的朋友（排名不分先后）：

- 苏箜
