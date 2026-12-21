# 启动优化与真机测试

2026 年 12 月 21 日，Debug `1.1.3-ci.594`。基线为 `323fd6e`，最终代码为 `2c9b833`。
[原方案](optimization-plan.zh-CN.md)列出了优化前的问题和验收目标。

**同一个大整合包重复快捷启动时，启动器准备耗时中位数从 2.537 秒降至 1.097 秒。**
这两组各有 20 次启动。加入退出保存和原生计时修正后的最终版另测 3 次，中位数为
1.198 秒。插件加载仍占主要时间，无法用准备阶段的降幅推断主菜单出现时间或游戏帧率。

## 做了哪些改动

| 路径 | 实现与恢复方式 |
| --- | --- |
| 主界面和快捷方式 | 先只读检查目标和权限，再停止启动器自己的旧游戏进程。随 Intent 传递会话和设置快照。Bootstrap 在锁内复核并一次部署 UI 与用户插件。处理横竖屏切换时的 Activity 重建问题。 |
| 整合包 | 重新计算源目录与运行目录的 SHA-256 摘要，校验禁用项和 UI 版本。命中时跳过插件写入，仍保存配置、归档日志并处理附加文件。详见[运行状态](runtime-state.md)。 |
| 正常退出 | Unity 主动退出与 Activity 销毁共用保存任务。主动退出最多等待 1.2 秒。主界面恢复和下一次部署保留补救保存。 |
| BepInEx 和 .NET | Gradle 生成 `launcher-assets.tsv`。启动时核对版本和受保护文件内容，失效时暂存、校验、切换。缓存命中无需打开内置框架 ZIP。 |
| 游戏资源和 Unity | `Data_copy` 按游戏版本和更新时间刷新，提交前检查文件数与主数据文件。校验 Unity 基础库 ZIP，隔离损坏文件，下载失败最多重试一次。下载源按当前整合包配置解析，临时禁用前先记录原设置，以便后续保存时恢复。 |
| IL2CPP | 按游戏版本、更新时间、文件身份、ABI、页大小、预留大小和处理版本复用私有工作副本。准备时先删除旧标记，加载、绑定和安装初始化回调都成功后才写回。准备或绑定中断时下次重建。 |
| 日志与界面 | 原生进度改用信息级别，保留异常行同步落盘和 Java 崩溃独立写入。按 UTF-8 字节轮转日志，启动器普通日志采用有界队列批量写入。框架检查转到 IO 线程，按包名更新界面。已发现全部支持的游戏时跳过全量应用扫描。 |

## 测试条件

- 设备为 OnePlus PLR110，Android 16 / API 36，ARM64。手机安装的是 RH 4.2。
  原整合包位于 RHMod 目录，手机没有安装 RHMod。复制插件、配置和元数据到独立测试目录，
  只修改副本的名称与目标包名。118 个用户 DLL 中启用 117 个，另有一个启动器 UI 插件。
- 三组测试使用相同的隔离启动器包名和专用数据目录，保留正式安装与原存档。
  计时前已准备好框架、游戏数据、Unity 基础库及 interop。首次生成和修复耗时不计入下表。
- 最终测试 APK 与标准包名 APK 的资产完全相同。逐字节比对 ARM64 库，只有
  `libmain.so` 和 `libfusion.so` 各自的 20 字节 GNU build ID 不同。
  测试结束后已卸载隔离应用并清理两个临时目录。
- 分批顺序测试，未交替随机化，温度与系统负载可能影响结果。每轮有新的游戏 PID。
  基线第 1 轮沿用已运行的启动器，其余各轮先停止测试启动器和子进程，再通过
  `am start -W` 调用快捷入口。去掉基线首轮后，准备阶段中位数为 2,535 ms。
- 取手机执行启动命令前的设备时间，与游戏 logcat 的同一墙钟时间比较。
  第一处共同标记为 `Starting game launcher:`，位于 Fusion 初始化和调用游戏 Activity 之前。
  第二处为 `Chainloader startup complete`。两者均早于完整的菜单交互验证。
  内部 `handoffNs` 从进入启动逻辑算到发出游戏 Activity 启动请求，用途和起点均不同。

## 结果

[逐轮数据 CSV](benchmarks/launcher-594.csv)仅保留计数和测量值。空白表示没有采集到该字段。
P90 取升序第 ⌈0.9 × 有效样本数⌉ 个值。最终版样本少，单列各轮数据。

| 共同标记 | 基线中位数 / P90 | 优化候选版中位数 / P90 | 中位数降幅 | P90 降幅 |
| --- | ---: | ---: | ---: | ---: |
| 启动器准备，每组 20 次 | 2,537 / 2,631 ms | 1,097 / 1,271 ms | 56.8% | 51.7% |
| Chainloader 完成，每组可取到 18 次时间戳 | 20,482 / 20,885 ms | 19,598.5 / 20,109 ms | 4.3% | 3.7% |

- 候选版 20 轮均为一次部署，插件缓存命中，用户插件写入 0 字节，框架 ZIP 读取 0 次。
  插件校验中位数 243.6 ms，包含校验的部署中位数 454.8 ms。内部交接中位数 903.4 ms。
  从首条插件加载记录到 Chainloader 完成估计耗时中位数 16.12 秒，15 轮有完整信号。
- 最终版 3 轮准备耗时为 1,274、1,146、1,198 ms，Chainloader 完成耗时为
  20,110、18,670、19,993 ms。三次均只部署一次，用户插件写入和框架 ZIP 读取均为零。
  原生计时文件记录三次 IL2CPP 缓存命中，准备耗时中位数 0.63 ms。
  基线两条原生日志间隔中位数为 82 ms，计时方式不同。
- 43 轮在插件加载结束时的 `LogOutput.log` 均有 118 条 `Loading [` 记录，未匹配到
  `[Error` 或 `[Fatal`。抽查可进入游戏主菜单并操作退出。后续 Unity 日志仍有
  UnityAnalyticsModule 和 NavMesh 相关缺失信息，原设备日志也有同类信息。
  未逐个验证插件功能，也未测关卡帧率。
- `pss_kib` 是加载后的单次内存快照。基线和候选版分别有 19、20 次快照，
  中位数分别为 579.44、579.36 MiB。没有采集峰值内存或主菜单可交互时间的 P90。

## 故障恢复与回归

- 基线单独复现过一次横屏快捷重启时的协程取消。修正后有效目标会更换 PID，
  无效快捷方式保留当前游戏 PID。主界面启动也命中插件缓存且只部署一次。
- 在隔离副本移走 BepInEx 核心 DLL、.NET 核心 DLL、一个运行插件和 IL2CPP 完成标记。
  启动后核对缺失文件的摘要。该轮打开两份框架 ZIP，重新复制 117 个用户插件，
  共 147,663,360 字节。IL2CPP 重建后下次命中。
- 快捷启动后从游戏菜单正常退出。核对 `unityExitAt`、`exitSaveFinished=true`、
  `savedContent`、归档时间以及归档日志与运行日志相同的 SHA-256。
- 53 项 JVM 测试全部通过。使用编译后的运行目录代码和 JFR 统计 100 个 256 KiB
  模拟插件的写入量，基线两轮都是 25 MiB，优化后首轮 25 MiB、次轮 0 字节。
- 六个 ARM64 测试程序在真机上通过，包括 ELF 符号、两种 Unity 测试库、
  返回缓冲区、短函数、链式 Hook 和密集 Hook 测试。正式 APK 使用生产 Dobby。
- BepInEx.Android 的 `tests/InteropCache` 使用与最终 APK 一致的 39 个核心 DLL 运行通过，
  包括仅改元数据、同内容复用、路径替换、二进制更新、手动关闭更新、文件缺失及句柄释放。
- 磁盘写入失败、事务中断和异常分类由自动测试覆盖。真机没有故意填满存储、触发崩溃、
  同时安装两个游戏版本或进行多机型验证。

## 如何读启动记录

查看 `PVZRH_Launcher/<游戏包名>/BepInEx/launcher-session.txt`。
同一游戏下次启动会覆盖会话文件，比较前应逐次保存。以 `sessionId` 和 PID 区分运行。
设备启用 ADB 后，可以直接读取 RH 包的记录。

```powershell
adb shell cat /sdcard/PVZRH_Launcher/com.LanPiaoPiao.PlantsVsZombiesRH/BepInEx/launcher-session.txt
```

| 字段 | 含义 |
| --- | --- |
| `source`、`stopPreviousNs`、`bootstrapOffsetNs`、`handoffNs` | 启动入口、停止旧进程耗时、进入 Bootstrap 的时间偏移和发出游戏 Activity 请求时的累计耗时 |
| `<阶段>.offsetNs`、`<阶段>.durationNs` | 相对启动起点的偏移及阶段耗时，用单调时钟，单位为纳秒。阶段包括 `framework`、`gameData`、`libunity`、`deployment`、`unityLibraries`、`pine`、`fusionSetup`、`il2cpp`、`coreclr` 和 `managedEntry` |
| `frameworkArchiveReads`、`gameData.filesCopied`、`gameData.bytesCopied` | 框架 ZIP 打开次数及游戏数据复制量。命中仍需读取已解压的文件做校验 |
| `deployments`、`pluginCacheHit`、`userPluginFilesCopied`、`userPluginBytesCopied` | 成功部署次数、插件复用结果及用户插件复制量，不含启动器 UI、配置和日志 |
| `runtimeSaveNs`、`pluginVerificationNs` | 部署内部的保存和校验耗时，已包含在部署时间中 |
| `il2cpp.cache`、原生阶段的 `.status` | 原生阶段直接写入私有文件，由 FileObserver 读回，降低 logcat 丢行影响 |
| `interopEstimateNs`、`pluginLoadEstimateNs`、`chainloaderSignalOffsetNs` | 根据托管日志到达时间估算，缺失或 `unknown` 表示没有完整信号 |
| `logcatSyncs`、`exitSaveFinished` | 检查点前同步落盘请求数和退出等待期间任务是否结束。确认保存成功还需核对归档内容和错误日志 |

## 构建和复核

在启动器仓库根目录执行以下命令。显式版本号避免本地构建递增 `ci-version.txt`。

```powershell
.\gradlew.bat -PciVersion=594 :app:testDebugUnitTest :app:assembleDebug
python tools/runtime_assets.py --apk app/build/outputs/apk/debug/app-debug.apk
```

本次标准包名 Debug APK 通过 v2 签名、4 字节 ZIP 对齐、225 项资产摘要和生产 ARM64 库检查。
校验工具同时拒绝残缺的旧 Unity ZIP 和测试 Dobby。本次本地构建使用独立输出目录保留先前的 APK。
本次标准包名产物的 SHA-256 为
`5b53e0d8bd34e2d06e925c37756187eaeceaff79ce8b6e9e3a8d9cae6ff05562`。
重新构建时签名密钥和构建环境可能改变文件摘要。

常规构建只依赖仓库内的资产。需要对比外部框架时，在 BepInEx.Android 仓库构建普通发行包，
显式指定 `-p:InsetBuild=false`。回到启动器仓库执行下列命令，按本地实际输出调整路径。

```powershell
$framework = "../BetaDev/BepInEx.Android/bin/BepInEx.Android.zip"
python tools/runtime_assets.py --framework $framework
```

有差异时，工具列出文件并返回非零状态。确认需要更新后才使用
`python tools/runtime_assets.py --framework $framework --sync`，随后重新构建并复核 APK。
本次本地构建的外部普通发行包有 8 个 DLL 与内置版本不同，保留了原内置版本和生产 Dobby。
外部框架的插件扫描和 interop 生成策略没有改动。独立原生测试使用
[测试版 Dobby 构建说明](native-crash-fixes.md#short-il2cpp-methods)。
