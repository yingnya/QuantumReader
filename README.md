# 量子阅读器 QuantumReader

由 **QuantStrato（量子平流）** 开发的华为轻鸿蒙手表离线阅读应用，配套 Android 手机客户端，支持将电子书同步至手表后离线阅读。

# Android客户端（导入书本）下载⬇️

**Android 系统要求：最低 Android 6.0（API 23，安装要求），建议 Android 12 及以上。Android 6–11 尚未完成真机同步验证，手机需支持蓝牙。**

## ☁️ ~~[国内网络下载（蓝奏云）](https://wwavl.lanzn.com/b00ehe5u7e) 密码：`6cgb`~~

> **重要通知：蓝奏云旧版存在重大配对 BUG，暂时停用，请勿下载。请改用下方 GitHub v0.4.10 紧急修复版。**

## 📥 [GitHub 下载 Android v0.4.10（紧急修复版）](https://github.com/yingnya/QuantumReader/releases/download/v0.4.10/QuantumReader-Android-v0.4.10.apk)

新版已移除测试包名与指纹的默认绑定，不再强制配置华为开发者 ID。打开同步页，导入实际安装到手表的**已签名 HAP**，确认识别出的包名和公钥指纹后连接。手表端无需更新。[查看修复说明](https://github.com/yingnya/QuantumReader/releases/tag/v0.4.10)。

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

请勿接受恢复出厂设置提示。若连接失败，先断开后重试。手表端不需要联网即可阅读已同步内容。

## 关于本仓库

本仓库按 AGPL-3.0 公开量子阅读器两端对应源码。

- [手表端源码（1.0.46 Beta）](watch/)：正式包名 `com.quantstrato.reader`。
- [Android 端源码（0.4.10，versionCode 20）](android/)：包名 `com.quantstrato.linkdirect`。

手表端仅提供未签名 HAP，不提供证书或设备专用签名包。构建说明见各端目录，签名证书、私钥及私人书籍不随源码提供。

许可证：[GNU AGPL-3.0](LICENSE)。第三方素材保留各自许可证。

开发者：QuantStrato

## 项目致谢

蓝牙通信与认证方案的研究参考了以下开源项目，感谢其作者与贡献者：

- [HuaSideload](https://github.com/burak4arslan/huawei-watch-sideload-ios)（AGPL-3.0）：轻鸿蒙手表的双向通信与开发示例。参考版本：[5c85523](https://github.com/burak4arslan/huawei-watch-sideload-ios/tree/5c85523f8079c710295bce79bc31d24c619067e5)。
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)（AGPL-3.0）：华为设备蓝牙协议与配对研究。参考版本：[a0948ee](https://github.com/Freeyourgadget/Gadgetbridge/tree/a0948ee1cbc2a870f91d313f8e37df5f524465f7)。

第三方项目仍适用各自的许可；致谢不替代许可义务。
