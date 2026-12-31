# 开发约定
- 仅做用户授权的源码变更，运行四套源测试；用户协作流程中 Codex 提供源 ZIP，Dot 负责官方 API6 编译、真实 JRRY 校验、签名和发布物。
- 保留 API6 Lite JS ES5 兼容性；不使用正则字面量或旧引擎不支持的新语法，不因编译删功能。
- 不擅改传输协议、保存、回调时序、目录结构、设备指纹或其他身份。若用户明确要求改变同步，须独立回归、记录实际真机证据。不能把源码测试当作真机通过。
- 不将个人账户、设备 UID、私人书本、证书、P7B、P12、签名凭据、本地绝对路径、构建产物或本地配置提交仓库。
- 当前 1.0.46 的只读主页面 UI bundle 由 tests/prepare-view-core.cjs 再生，保持 legacy readArrayBuffer fallback。保留已分离的详情/删除 UI。原同步文件由 tests/prepare-sync-core.cjs 再生仅在经授权的真实同步源改动后使用。
- 代码以 AGPL-3.0 发布，保留上游版权及许可证。详见 README 与 BUILD.md。
