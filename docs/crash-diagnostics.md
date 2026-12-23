# 闪退诊断日志

游戏异常退出后，弹窗显示退出类别及可获取的异常或信号。点击游戏页的日志导出按钮，
ZIP 中的 `game-sidecar/<游戏包名>/crash-report.txt` 包含原因摘要、证据和运行上下文。
关闭弹窗不会删除报告；下次检测到异常时更新报告。报告中的会话时间用于区分不同运行。

诊断包含：

- Java/Kotlin 未捕获异常的异常链、最深层 `Caused by` 和对应调用位置。
- .NET 明确记录的未处理异常；普通 BepInEx Error 不单独作为闪退原因。
- 原生崩溃的信号、signal code、fault address、abort message 和可读取的堆栈。
- Android 提供的进程退出原因、PID、描述、PSS/RSS（KB）及 ANR 等系统记录。
- 游戏/启动器版本、整合包、设备、启动时可用内存和启动阶段日志。

`launcher-session.txt` 记录当前启动会话。诊断按启动时间和 PID 过滤 logcat。
`sessionId` 区分两次启动，`source` 区分主界面和快捷方式。排查启动失败时，先看
`lastCompleted`、`failedStage` 和 `bootstrapFailed`，再对照原生阶段的 `.status` 和同一
PID 的日志。突然终止可能只留下上一个检查点。详见[启动指标说明](optimization-results.zh-CN.md#如何读启动记录)。

游戏进程持续采集所有日志标签，覆盖 Fusion、LibMain、Dobby、CoreCLR 和模组输出。
每个 logcat 分片上限 4 MiB，保留当前及上一分片；原因报告读取有界尾部，
导出的 sidecar 文件保留更长上下文。

## 安装 Toast Hook 时崩溃

查看 `launcher-session.txt` 中的 `toastHooks` 字段。正常模式为 `NORMAL`。
Android 12（API 31）默认采用 `ANDROID_12` 模式，跳过静态 `Toast.makeText` Hook。
游戏资源仍使用游戏包名，消息提示通过启动器的操作包名提交。

API 32 及以上的设备在安装期间会临时记录进程和时间。若上次安装未完成，且同一系统
和 Pine 版本下的游戏进程在安装开始后 30 秒内发生原生崩溃，启动器会核对 PID 和
系统提供的原生栈。栈中同时出现 `MakeInitializedClassesVisiblyInitialized` 和
`ExclusiveLock` 时，后续启动采用 `PREVIOUS_ART_CRASH` 模式。正常退出、系统回收或
单独残留的安装记录均不会触发。可在「设置 → 维护 → 重置消息提示兼容模式」中清除
自动选择，下次启动会重新尝试安装。API 31 的默认保护始终生效。

## 游戏菜单退出

部分机型上，从游戏菜单退出时 Unity 会主动向自己的进程发送 SIGKILL，Android 也会把这次
退出记录为 `SIGNALED / 9`。只有会话 PID 与系统退出记录一致、且存在本次会话结束前
5 秒内的 Unity 退出证据时，启动器才跳过仅由该信号触发的异常提示。

启动器在 `onUnityPlayerQuitted()` 回调中等待整合包保存，记录 `exitSaveFinished`、`quitSaveMs`
及 `unityExitAt` 后转发原回调。这里的 5 秒仅用于事后核对日志，启动器不会拦截退出。
若标记缺失或时间不符，检查带时间戳和 PID 的 logcat，
只接受旧版启动器允许退出的记录，或系统 `Process` 记录中明确来自
`UnityPlayer.kill` 的同 PID 自退出调用栈。单独出现 `Sending signal`、`exit_self`、
Hook 安装日志、被拦截的退出调用或其他进程的日志都不足以忽略异常。

即使检测到 Unity 退出，仍会报告 Java、托管或原生致命异常、其他终止信号、ANR 和低内存退出。
正常退出不会覆盖或清除已有的 `crash-report.txt`。判断是否产生新报告时请核对会话和文件更新时间。

## 系统退出记录

Android 11 起可以查询系统退出记录。Android 12 起系统可能提供原生 tombstone，
其格式是二进制 protobuf，导出为 ZIP 根目录的 `native-<时间>-<PID>.pb`，
供开发者使用 Android tombstone 工具进一步解析。系统 trace 最多读取 512 KiB；
过大的原生 protobuf 不导出残缺文件，并在报告中说明。

系统权限、日志轮转及退出记录保留期限会影响可用证据。库名、调用位置或最后一个
报错的模组不等于已确认的根因；仅有 SIGKILL 时也不会推断为内存不足。
原生符号缺失时需要对应版本的符号文件，可能还需要真机复现。

验证：`./gradlew :app:testDebugUnitTest`。诊断单元测试覆盖异常链、原生信号、
内存回收、普通模组错误、旧会话及其他进程日志隔离。真机还需验证快速启动崩溃、
原生崩溃、闪退后再次启动和日志导出。
