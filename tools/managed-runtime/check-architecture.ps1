# Run with PowerShell on .NET 10 or later. Exercise the DLL packed with the launcher.
$ErrorActionPreference = 'Stop'
$asset = Join-Path $PSScriptRoot '../../app/src/main/assets/BepInEx.Android.zip'
$zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $asset).Path)
try {
    $stream = $zip.GetEntry('core/MonoMod.Utils.dll').Open()
    $memory = [System.IO.MemoryStream]::new()
    try {
        $stream.CopyTo($memory)
        $assembly = [Reflection.Assembly]::Load($memory.ToArray())
    } finally {
        $stream.Dispose()
        $memory.Dispose()
    }
} finally {
    $zip.Dispose()
}
if ($assembly.GetName().Version -ne [version]'25.0.12.0') { throw 'Unexpected MonoMod.Utils version' }
$kind = $assembly.GetType('MonoMod.Utils.ArchitectureKind', $true)
$method = $assembly.GetType('MonoMod.Utils.PlatformDetection', $true).GetMethod(
    'ResolveAndroidArchitecture', [Reflection.BindingFlags]'NonPublic,Static')
$cases = @(
    @('Unknown','Arm64',8,'Arm64'),
    @('Arm','Arm64',8,'Arm64'),
    @('x86_64','Arm64',8,'Arm64'),
    @('Arm64','Arm64',8,'Arm64'),
    @('Arm64','X64',8,'x86_64'),
    @('Unknown','X64',8,'x86_64'),
    @('Arm64','Arm',4,'Arm'),
    @('x86_64','X86',4,'x86'),
    @('Unknown','Arm64',4,'Unknown'),
    @('Arm','X64',4,'Arm'),
    @('Unknown','Wasm',8,'Unknown')
)
foreach ($test in $cases) {
    $probe, $process, $bytes, $expected = $test
    $actual = $method.Invoke($null, @([Enum]::Parse($kind, $probe),
        [Runtime.InteropServices.Architecture]$process, $bytes))
    if ($actual -ne [Enum]::Parse($kind, $expected)) { throw "Failed $test, got $actual" }
}
Write-Output "Verified $($cases.Count) Android architecture cases in $($assembly.FullName)"
