# 量子阅读器 QuantumReader

由 **QuantStrato（量子平流）** 开发的华为轻鸿蒙手表离线阅读应用，配套 Android 手机客户端，支持将电子书同步至手表后离线阅读。

## 适用设备

手表端仅面向支持 **API 6 的轻鸿蒙（Lite Wearable）圆形屏幕设备**。已在 HUAWEI WATCH GT 3 上验证核心同步与阅读功能；其他符合条件的设备仍需实际验证。不支持方形屏幕或不同应用架构的设备。

## 主要功能

- 手机导入 TXT、EPUB 文本电子书，按章节选择并同步。
- 经典蓝牙直连传输，支持分片、校验、断点核查和书签同步。
- 手表离线阅读、书库与章节管理，黑底白字。

## 下载与使用

Android 客户端发布后可在 [Releases](https://github.com/yingnya/QuantumReader/releases) 中下载 APK。手表端需要通过其他发布渠道获取和安装；本仓库不提供手表安装包。连接自己的手表，按客户端提示配置、认证后选择章节同步。

请勿接受恢复出厂设置提示。若连接失败，先断开后重试。手表端不需要联网即可阅读已同步内容。

## 关于本仓库

本仓库按 AGPL-3.0 公开量子阅读器两端对应源码。

- [手表端源码（1.0.46 Beta）](watch/)：正式包名 `com.quantstrato.reader`。
- [Android 端源码（0.4.9 Beta，versionCode 18）](android/)：包名 `com.quantstrato.linkdirect`。

手表安装包不在本仓库发布。构建说明见各端目录，签名证书、私钥及私人书籍不随源码提供。

许可证：[GNU AGPL-3.0](LICENSE)。第三方素材保留各自许可证。

开发者：QuantStrato

## 项目致谢

蓝牙通信与认证方案的研究参考了以下开源项目，感谢其作者与贡献者：

- [HuaSideload](https://github.com/burak4arslan/huawei-watch-sideload-ios)（AGPL-3.0）：轻鸿蒙手表的双向通信与开发示例。参考版本：[5c85523](https://github.com/burak4arslan/huawei-watch-sideload-ios/tree/5c85523f8079c710295bce79bc31d24c619067e5)。
- [Gadgetbridge](https://codeberg.org/Freeyourgadget/Gadgetbridge)（AGPL-3.0）：华为设备蓝牙协议与配对研究。参考版本：[a0948ee](https://github.com/Freeyourgadget/Gadgetbridge/tree/a0948ee1cbc2a870f91d313f8e37df5f524465f7)。

第三方项目仍适用各自的许可；致谢不替代许可义务。
