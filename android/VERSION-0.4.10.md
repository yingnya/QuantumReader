# 0.4.10 (code20) — Android 身份修复

- `HapIdentity.java`：本地读取已签名 HAP；解析签名块中的应用 CMS（不把 Profile/CA 证书作为签名公钥），匹配 SignerInfo 的 issuer/serial，核验 CMS 签名摘要以及实际 HAP 外签归档摘要，核对 Profile 开发/分发证书和实际包名。双层 Lite BIN 核对内外签名者/包名与 Profile。输出 P-256 65 字节未压缩公钥点的 Base64，而不是证书 SHA256。支持目前验证的 v2 ZIP 签名块、单个 EC SHA256/384/512 摘要；不支持的签名格式使用显式手动公开指纹。不在手机端安装 HAP，也不代替设备对证书信任和授权的核验。
- `MainActivity.java`：同步页新增 HAP 文件选择、手填、确认界面；所有连接、BLE 和同步入口改为已配置手表身份检查，不再要求华为开发者 ID。未配置、失败或取消不会自动绑定，失败保留旧有效配置；成功切换时仅断开旧连接，书籍/任务保留。
- `Protocol.java`：删除固定手表包名和指纹，P2P 动态传入已验证目标。保留手机逻辑身份与帧格式。
- `DirectClient.java`：动态发送目标/接收过滤；认证 token 新键按实际指纹和设备地址隔离，不自动读取旧按地址 token，不清除系统配对或手表。HiChain、AES、RFCOMM、重试和 ReaderTransfer/SyncSession 均未变。
- `AndroidManifest.xml`：移除不用的华为账号登录入口和 INTERNET 权限；所有导入/指纹核验均本地完成。旧账号相关源文件留作历史，不暴露登录入口。
- `app/build.gradle`：版本号0.4.10/code20；通过官方 API34 基础SDK构建，无扩展专用 API，minSdk23/targetSdk34不变。
- `tests/identity/`：独立临时EC证书、签名HAP测试，错误证书/包名、损坏摘要、未签名、动态目标及凭据隔离；旧协议测试改为显式传入测试身份。
- 本版仅 Android 端，HAP 本身未修改。已签名旧版可正常覆盖；无需卸载。真机仍需用户确认文件选择、扫码配置、认证和收发。

应用代码授权 AGPL-3.0，原始上游说明保留。签名私钥、恢复材料、私人 HAP/用户数据永不包含在此源码包。
