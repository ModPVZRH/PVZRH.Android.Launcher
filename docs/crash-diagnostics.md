# 闪退诊断日志

游戏异常退出后，弹窗显示退出类别及可获取的异常或信号。点击游戏页的日志导出按钮，
ZIP 中的 `game-sidecar/<游戏包名>/crash-report.txt` 包含原因摘要、证据和运行上下文。
关闭弹窗不会删除报告；下次检测到异常时更新报告。报告中的会话时间用于区分不同运行。

报告包含以下信息。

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
每个 logcat 分片上限 4 MiB，保留当前及上一分片。原因报告读取有界尾部，
弹窗和复制按钮最多显示 8192 个字符，排查时请一并提供 ZIP 中的报告。

## 窗口与多用户

游戏窗口优先从 Activity 原始上下文取得有效的 Display。Android 9、10 以及没有关联
Display 的上下文会尝试已创建的窗口视图、窗口管理器和系统默认屏幕。创建窗口期间不会
为了查找屏幕而再次创建视图。查看会话中的 `display.launchId`、`display.id`、
`display.source`、`display.context` 和 `display.lastError`。副屏的 ID 可以不为 0。
`failedStage=display` 表示启动交接前无法取得有效屏幕。

框架准备、主界面和快捷方式使用当前 Android 用户的外部存储。刚切换用户时，
启动器最多额外等待约 2 秒，检查卷挂载状态和游戏目录实际写入能力。仍无法写入时会提示
解锁或检查剩余空间，在检查通过前保留已运行的游戏。悬浮日志和导出使用同一游戏目录。
Shizuku 存档操作和手动备份指引里的 ADB 命令也使用当前用户的完整路径。实际访问仍受系统权限限制。

## 启动中断

原生阶段进入调用前写入 `started`，返回后记录 `ok` 或 `failed`。游戏进程突然退出时，
收集器会核对私有时序文件中的会话标识和 PID，并校验阶段时间。匹配的数据会合入导出的
`launcher-session.txt`，原始文件保留为同目录的 `launcher-timing.txt`。

| 记录 | 用途 |
| --- | --- |
| `lastNativeStage`、`il2cppInit.status`、`il2cppInitResult` | 确认 IL2CPP 初始化是否返回。初始化失败时不会继续托管引导 |
| `coreclr.status`、`coreclrAttempt`、`coreclrResult`、`runtimeError` | 核对运行库、初始化次数、最近一次返回码和失败原因 |
| `managedEntry.status`、`managedBind.status`、`managedBindResult`、`managedInvoke.status` | 分辨入口绑定、调用及返回 |
| `interopCacheHit`、`interopStarted`、`interopFailed` | 核对日志中是否出现缓存命中、生成或失败信号 |
| `chainloaderInitialized`、`pluginsToLoad`、`pluginLoadingStarted`、`chainloaderCompleted` | 依次核对初始化、待加载插件数量、加载首个插件和启动完成信号 |
| `monomod.architectureProbe`、`dotnet.processArchitecture`、`dotnet.pointerBits` | 分别记录原始平台探测、托管进程架构和指针位数 |
| `monomod.architecture`、`monomod.utilsVersion` | MonoMod 采用的架构以及实际加载的 Utils 程序集版本 |
| `pluginsLoaded`、`pluginsFailed`、`pluginsSkipped` | 插件成功、抛出加载异常、被过滤或依赖不满足的数量。包含启动器内置 UI 插件 |

部分系统会限制单个进程的日志量。出现 `LOGS OVER PROC QUOTA` 或当前游戏进程的
`LOGLIMIT` 丢行提示时，会记录 `logcat.dropped=true`。
收到启动完成信号、收集崩溃或导出时，如果缺少上述加载记录，启动器会检查当前部署的
会话 ID 和日志时间，读取当前部署的 `BepInEx/LogOutput.log` 开头 64 KiB。发现待加载
插件数后可继续读到启动完成标记，最多 4 MiB。每行仅解析开头 4096 字节。
成功补充后记录 `managedLogRecovered=true`。日志文件没有时间戳，只有实时收到完成信号时
才记录 `chainloaderSignalOffsetNs`。确认具体插件可用还需检查插件自身的日志。

Android 容器中，内核提供的架构可能为空，或与实际执行代码的进程不同。MonoMod
在进程架构与指针位数相符时采用进程架构，否则保留原始探测。日志中的
`Android ABI process=Arm64 monomod=Arm64 pointerBits=64 probe=Unknown` 表示原始探测
没有识别出架构，本次已采用 64 位 ARM。重建方式见[托管框架补丁](../tools/managed-runtime/README.md)。

BepInEx 在首次加载流程中直接输出 `Plugin results`。对于旧框架，启动器只在磁盘日志
存在完整结束标记且尝试、失败、跳过数自洽时补计。不会累加 logcat、归档及暂存副本。
主界面发起的游戏结束后，若该会话已完成加载且三项合计与待加载数相同，失败或跳过
会触发独立提示，可直接导出日志。存在致命异常时优先显示闪退报告。

单独一个 `started` 只能说明未记录到返回结果。只有 `Chainloader initialized` 时，
请同时核对故障线程、原生栈及系统退出记录，不能据此认定 .NET 解压失败。
缓存恢复行为见 [Interop 缓存说明](interop-cache.md)。

## Unity 提示 IL2CPP 加载失败

Unity 会先从 Activity 的 `ApplicationInfo.nativeLibraryDir` 加载 `libmain.so`。
启动器向 Activity 提供独立的应用信息副本，指向启动器的原生库目录。Fusion 仍从游戏的
原始目录读取游戏库。即使关闭未裁剪 Unity 替换，启动时也需要启动器的 `libmain.so`。

`lastCompleted=fusionSetup` 只表示 Java 层完成了配置和 Hook 安装。排查时可对照
`launcher-session.txt` 中的 `libmain.directory`、`il2cpp.loadedPath` 和 `il2cpp.redirect`。

| `il2cpp.redirect` | 含义 |
| --- | --- |
| `READY` | 当前进程的 Fusion 已完成原生引导，私有库路径匹配且文件可读、非空。继续检查 `il2cppInit.status` 和 `chainloaderCompleted` |
| `NOT_READY` | 当前进程未确认 Fusion 完成引导。检查 Unity 是否先加载了游戏自带的 `libmain.so`，旧缓存不能证明本次加载成功 |
| `PATH_MISMATCH` | 当前进程返回的库路径与本次游戏对应的私有路径不一致 |
| `MISSING`、`UNREADABLE`、`EMPTY` | 私有库缺失、不可读或为空 |

拒绝重定向时，启动器会立即记录 `il2cpp.privateBytes`，便于检查是否存在上次启动的缓存。
如果随后关闭 Unity 弹窗触发 SIGKILL，报告会保留退出信号。单独的 SIGKILL、空时序文件或
缺少 `il2cpp.redirect` 都不足以认定 IL2CPP 重定向失败。

## 导出范围与内存

- ZIP 根目录的 `device.txt` 记录导出时的启动器进程。游戏进程信息在对应的
  `launcher-session.txt` 中。字段包括 `process64Bit`、`uid`、`systemUser`、
  `storageRoot`、`javaHeapLimitBytes` 和 `javaHeapUsedBytes`。判断位数请看
  `process64Bit`，单凭 256 MiB 的堆上限无法确定进程位数。
- 每个游戏目录最多扫描 8 层、8192 项和 32 个匹配日志。`unity_logs.txt` 每个文件
  保留尾部 1 MiB，所有游戏合计 8 MiB。`bepinex_plugin_logs.txt` 单独保留各游戏
  当前 `LogOutput.log` 的最后 2 MiB。日志按块写入，原始文件不变。
  `export-info.txt` 记录路径、文件大小、截断、扫描限制和读取失败情况。
- 系统日志出现 `(HKS)` 标记时记录 `logcat.opaque=true`。优先检查应用自己写出的
  会话、时序、Java 异常和系统退出记录。采集失败时可查看 `logcat.captureError`、
  `javaCrash.captureError`，采集失败本身不会阻止引导。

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

启动器在 `onUnityPlayerQuitted()` 回调中最多等待整合包保存 2500 毫秒，记录
`quitSaveMs` 及 `unityExitAt` 后转发原回调。这里的 5 秒仅用于事后核对日志，启动器不会拦截退出。
若标记缺失或时间不符，检查带时间戳和 PID 的 logcat，
只接受旧版启动器允许退出的记录，或系统 `Process` 记录中明确来自
`UnityPlayer.kill` 的同 PID 自退出调用栈。单独出现 `Sending signal`、`exit_self`、
Hook 安装日志、被拦截的退出调用或其他进程的日志都不足以忽略异常。

即使检测到 Unity 退出，仍会报告 Java、托管或原生致命异常、其他终止信号、ANR 和低内存退出。
正常退出不会覆盖或清除已有的 `crash-report.txt`。判断是否产生新报告时请核对会话和文件更新时间。

## 退出后的整合包配置与日志

`exitSaveFinished` 表示等待期内任务是否结束，`exitSaveSucceeded` 表示当时是否已确认
保存成功。`exitSaveStatus` 可能为 `SAVED`、`STALE`（会话或整合包已切换）、`FAILED`、
`TIMEOUT` 或 `INTERRUPTED`。首次回写在复制文件时同步计算摘要，提交成功后才更新保存记录。

主界面监测到游戏进程结束后，启动器会重新检查文件锁和启动会话。占用期间每 200 毫秒重试，
最多 15 次。拿到锁后，先处理上次未提交的目录事务，再从当前运行目录补写有变化的内容。
可以在 `bepinex_launcher.log` 中查找同一会话的 `Post-exit save session=… saved=true`，
核对整合包的 `config` 和 `logs/LogOutput.log`。补写成功后会保留原始超时记录。
若启动器主进程也被系统回收，下次部署前仍会尝试保存。此流程只涉及整合包配置与日志。

## 系统退出记录

Android 11 起可以查询系统退出记录。Android 12 起系统可能提供原生 tombstone，
其格式是二进制 protobuf，导出为 ZIP 根目录的 `native-<时间>-<PID>.pb`，
供开发者使用 Android tombstone 工具进一步解析。单项系统 trace 最多读取 512 KiB，
按时间从新到旧保留，合计最多 2 MiB。过大的原生 protobuf 不导出残缺文件，报告中会说明原因。

系统权限、日志轮转及退出记录保留期限会影响可用证据。库名、调用位置或最后一个
报错的模组不等于已确认的根因；仅有 SIGKILL 时也不会推断为内存不足。
原生符号缺失时需要对应版本的符号文件，可能还需要真机复现。

## 验证范围

运行 `./gradlew :app:testDebugUnitTest` 可验证异常链、原生信号、会话隔离、存储重试、
原生阶段回放、超大日志和 ZIP 限额。独立测试应用已在 Android 9、10、14 模拟器验证
窗口创建、旋转、字体变化、返回前台和 32 MiB 日志导出，并覆盖 Android 10 的次用户和
Android 14 的副屏。Android 14 模拟器还通过了模拟 CoreCLR 的 9 组引导测试。在 ARM64
转译环境下使用项目自带 CoreCLR 和独立托管入口，正常返回及主动中止的时序记录均符合预期。

PLR110（Android 17，ARM64，4 KiB 内存页）用隔离测试包和原版游戏 4.2 验证了首次启动、
缓存启动、使用游戏原库和框架文件损坏后的恢复。游戏进入主菜单，内置 Launcher UI 插件加载成功，
菜单退出后保存的日志与运行日志一致。真机还验证了系统限流后的日志恢复。未覆盖所有厂商的分身系统、
16 KiB 内存页设备和原始故障机。判断其他设备的 SIGABRT 仍需核对相应会话的原生故障栈。

同一设备还验证了 Harmony 对测试插件自身方法的修改、插件失败与依赖跳过提示、退出保存
超时后的补写。隔离构建将初始架构模拟为 `Unknown`，在 118 个合成测试插件中验证了
日志限流后的计数恢复，以及暂存完成、提交前被终止的回写恢复。正式包不包含故障注入代码。
