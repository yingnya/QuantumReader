# 量子阅读器 · 手表端 QuantumReader
面向华为圆形轻鸿蒙手表、Lite Wearable API 6（JS FA）的离线阅读器。发行包名 `com.quantstrato.reader`，安装版本 1.0.46 Beta（versionCode 1000046），作者 QuantStrato。手机端配套 Android 0.4.9（versionCode 18）。本仓库中的源码对应已发布的未签名社区 APP，安装仍需兼容设备、正常签名/部署及实际通信支持。

## 功能
- 手机侧导入普通文本，分片同步到手表；书架、书籍详情、数字键盘检索章节、书签、续读、自动翻页。
- 书架点击封面打开目录，长按封面查看详情并可确认删除手表副本；手机原书不受影响，支持重新同步。
- 设置→同步后保持连接页开启；支持原有经典蓝牙通信、双向测速、新封面和回退默认图。不同设备/固件的实际支持与表现需要自行验证。
- 作品内置三段简短试读示例《腕上时光》；不附第三方小说、账户、设备资料或签名凭证。

## 来源和许可
本项目以 GNU Affero General Public License v3（AGPL-3.0）发布，完整文本见 [LICENSE](LICENSE)。
传输实现参考的开源项目（固定提交）：
- [HuaSideload](https://github.com/burak4arslan/huawei-watch-sideload-ios/tree/5c85523f8079c710295bce79bc31d24c619067e5)，AGPL-3.0。
- [Gadgetbridge](https://github.com/Freeyourgadget/Gadgetbridge/tree/a0948ee1cbc2a870f91d313f8e37df5f524465f7)，AGPL-3.0。
- UI 图标使用 [Microsoft Fluent System Icons](https://github.com/microsoft/fluentui-system-icons)，原 MIT 许可及著作权声明见 [LICENSE-Fluent.txt](LICENSE-Fluent.txt)。
原源码的来源注释保持原样。以上各项目保留各自著作权与许可，感谢上游开发者。应用标志/品牌与示例内容随项目源提供，未声称拥有原上游商标。GitHub 标志用于链接至项目自身仓库。

## 开发与验证
需要兼容的华为官方 API6 Linux SDK 2.2.0.3、Node 14.21.3、Gradle 7.3、JDK17、Gradle 插件 `com.huawei.ohos:hap:3.1.2.0`。不分发 SDK、签名材料、已编译 HAP/APP 或 APK。公开源码开发者可按 [BUILD.md](BUILD.md) 自行使用合法可用的工具链构建；本项目协作约定为 Codex 修改源码和测试，Dot 负责官方工具链编译及签名。
```sh
node tests/test-import.cjs
node tests/test-link.js
node tests/test-cold-have.cjs
node tests/test-packet-files.cjs
```
当前手表 1.0.46 测试身份与对应手机客户端已经由用户实际验证；社区正式包名、签名及其他设备仍须验证。不将源码测试当成真机测试。
