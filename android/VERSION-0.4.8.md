# Android 0.4.8 Beta

com.quantstrato.linkdirect，versionCode 16。用原 Android 签名覆盖安装。先配合 Watch 1.0.39 或 1.0.40 PacketFiles 验证。

- ReaderTransfer 在预检批次中等候 1.5 秒未收到应用层 ACK 时，首次重发原分片。后续保留 9 秒间隔和总计两次重传上限。
- r_end 等候进展 1.5 秒后，可在前 18 秒内最多重发三次相同的提交请求，驱动手表恢复挂起的目录步骤或重放已确认的回执。保留原有提交期限、目录校验、最终查证与失败保护。诊断日志新增“恢复目录提交”，章节重试次数按章统计。
- 新增跨端故障注入，覆盖 368 字节、226 个 UTF-16 码元、2 片正文，丢失回读、目录启动和校验定时事件。模拟确认两次正文写入、一次目录追加和最终 r_finished。运行 SyncSessionTest 时在临时副本使用 tests/integration/sync-peer-1.0.38-host.cjs 作为相邻 Watch/tests/sync-peer.cjs。
- Android 静态编译、CommitTimeoutTest、ReaderTransferTest、SyncSessionTest 通过。真机仍需用首次同步的 5 章和 20 章任务验证，检查 r_done 与 r_finished。
