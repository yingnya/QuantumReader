# 量子阅读器 Android 0.3.3 测试版

包名 `com.quantstrato.linkdirect`，versionCode 7。使用原 Android 签名覆盖安装，可搭配 GT3 测试版 1.0.19。

## 书库封面

- 新导入的 EPUB 优先使用 EPUB 3 的 cover-image 或 EPUB 2 的 cover 元数据，兼容 guide 封面页、XHTML 和 SVG 中引用的本地图片，以及常见的封面文件名。
- 手机书库按原书卡比例居中裁切显示，滚动到可见区域后在后台按采样比例解码。图片保存在应用本地，随书库副本一起移除。
- TXT、缺少封面、图片不可解码、外链图片和大于 16 MiB 的封面沿用紫色渐变书卡。
- 旧版书库没有保存 EPUB 原图。重新选择同一份 EPUB 可为 0.3.2 已有索引补充封面，保留书籍 ID、章节及书签。

## 检查与复测

Android 全量 Java 静态编译检查和 8 套 JVM 测试通过。CoverTest 另用 Android 14 Harmony DOM 实现复跑通过。真机待复测封面显示、滚动加载、旧书补图和重启后的显示。交付物为手机端源码，交由 Dot 构建签名。
