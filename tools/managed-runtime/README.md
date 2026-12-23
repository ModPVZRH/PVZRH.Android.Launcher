# Android 托管框架补丁

启动器直接打包 `app/src/main/assets/BepInEx.Android.zip`。普通 Gradle 构建使用仓库里的成品。
以下步骤供重新构建或更新托管框架时使用。

| 仓库 | 基线提交 | 补丁和产物 |
| --- | --- | --- |
| `ModPVZRH/MonoMod` | `9da670d6e3e928cbcad20ea096620b203aefd5ee` | `monomod.patch` 修改 `MonoMod.Utils.dll` 的 Android 架构选择，保留 `25.0.12-star` |
| `ModPVZRH/BepInEx.Android` | `610c99342ea243028290a70ae6e5cfc29b290385` | `bepinex.patch` 让 `BepInEx.Unity.IL2CPP.dll` 输出 ABI，并由 `BepInEx.Core.dll` 汇总首次加载结果 |

使用 .NET 10 SDK、Git 和 Python，准备两个对应提交的干净工作树。在启动器根目录执行，
将 `$mm` 和 `$bep` 设为各自的工作树路径。BepInEx 的 `External/Il2CppInterop` 及其
`packages` 提供构建所用的依赖。单独构建 MonoMod 以匹配现有的固定 NuGet 版本。

```powershell
$rev = '9da670d6e3e928cbcad20ea096620b203aefd5ee'
$patches = (Resolve-Path tools/managed-runtime).Path
git -C $mm apply "$patches/monomod.patch"
git -C $bep submodule update --init External/Il2CppInterop
git -C $bep apply "$patches/bepinex.patch"

dotnet build "$mm/src/MonoMod.Utils/MonoMod.Utils.csproj" -c Release -f net10.0 `
  -p:VersionSuffix=star -p:RestoreLockedMode=true "-p:RepositoryCommit=$rev" "-p:SourceRevisionId=$rev"
dotnet build "$bep/Runtimes/Unity/BepInEx.Unity.IL2CPP/BepInEx.Unity.IL2CPP.csproj" `
  -c Release -p:InsetBuild=false -p:GeneratePackageOnBuild=false

python tools/managed-runtime/stage.py `
  --monomod "$mm/artifacts/bin/MonoMod.Utils/release_net10.0/MonoMod.Utils.dll" `
  --bepinex "$bep/bin/Unity.IL2CPP"
python tools/runtime_assets.py --framework build/android-plugin-fix/BepInEx.Android.zip
```

`stage.py` 仅替换上表的三个程序集，保留其余依赖和配置。比较命令在存在差异时返回非零，
检查 `Changed members` 中的条目后再同步。程序集内嵌的调试信息可能随构建目录而变化。

```powershell
python tools/runtime_assets.py --framework build/android-plugin-fix/BepInEx.Android.zip --sync
pwsh -File tools/managed-runtime/check-architecture.ps1
.\gradlew.bat -PciVersion=607 :app:testDebugUnitTest :app:testReleaseUnitTest :app:assembleRelease
python tools/runtime_assets.py --apk app/build/outputs/apk/release/app-release-unsigned.apk
```

架构检查脚本使用运行在 .NET 10 上的 PowerShell，直接加载启动器 ZIP 中的程序集。检查覆盖
未知或错误的原始架构、正常的 ARM64 和 x64、32 位进程以及指针位数不匹配。启动器 APK
仍只包含 ARM64 原生库。真机诊断字段见[闪退诊断日志](../../docs/crash-diagnostics.md)。
