"""Verify the shipped launcher runtime or explicitly sync a normal BepInEx distribution."""
import argparse
import hashlib
import io
from pathlib import Path
import re
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"
FRAMEWORK = "BepInEx.Android.zip"
RUNTIME = (FRAMEWORK, "dotnet.zip", "PVZRH.LauncherUi.dll")


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def members(data):
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        result = {}
        for info in archive.infolist():
            if info.is_dir():
                continue
            name = info.filename.replace("\\", "/")
            require(name not in result and not any(s in ("", ".", "..") for s in name.split("/")),
                    f"Duplicate or invalid path {name!r}")
            result[name] = archive.read(info)
        return result


def framework(data):
    entries = members(data)
    config = entries["config/BepInEx.cfg"].decode("utf-8-sig")
    for setting, value in (
        ("UpdateInteropAssemblies", "true"),
        ("UnityBaseLibrariesSource", r"https?://\S+"),
        ("PreloadIL2CPPInteropAssemblies", "true"),
    ):
        require(re.search(rf"(?im)^{setting}[ \t]*=[ \t]*{value}[ \t]*\r?$", config),
                f"Expected a normal distribution with {setting}. Build with -p:InsetBuild=false")
    for name in ("BepInEx.Core", "BepInEx.Unity.IL2CPP", "BepInEx.Preloader.Core",
                 "Il2CppInterop.Runtime", "Il2CppInterop.HarmonySupport"):
        require(entries[f"core/{name}.dll"].startswith(b"MZ"), f"Invalid {name}.dll")
    require(b"NextCoreEntrypoint" in entries["core/BepInEx.Unity.IL2CPP.dll"], "Missing managed entry point")
    require(all(path.startswith("core/") or path in {"config/BepInEx.cfg", "plugins/.keep"} for path in entries),
            "Unexpected files outside core and config")
    return {name: sha(buf) for name, buf in entries.items()}


def sync(path, apply):
    incoming = path.read_bytes()
    replacement = framework(incoming)
    destination = ASSETS / FRAMEWORK
    current = framework(destination.read_bytes())
    changed = sorted(name for name in current.keys() | replacement.keys() if current.get(name) != replacement.get(name))
    print("Changed members", changed)
    print("Candidate SHA-256", sha(incoming))
    if not apply:
        require(not changed, "Different runtime. Review changes and pass --sync to update the asset explicitly.")
        return
    with tempfile.NamedTemporaryFile(dir=ASSETS, delete=False) as output:
        temp = Path(output.name)
        output.write(incoming)
    try:
        require(sha(temp.read_bytes()) == sha(incoming), "Staged asset mismatch")
        temp.replace(destination)
    finally:
        temp.unlink(missing_ok=True)


def verify(apk):
    expected = {}
    with zipfile.ZipFile(apk) as archive:
        require(len(archive.namelist()) == len(set(archive.namelist())), "Duplicate APK entries")
        require(archive.testzip() is None, "Invalid APK CRC")
        require("assets/2022.3.62.zip" not in archive.namelist(), "Truncated legacy Unity ZIP packaged")
        require("assets/unstrip.lib.zip" not in archive.namelist(), "Duplicate Unity ZIP packaged")
        require("assets/libunity.so" not in archive.namelist(), "Duplicate Unity executable packaged")
        require("lib/arm64-v8a/libunity.sym.so" not in archive.namelist(), "Symbols packaged as JNI")
        unity = members((ASSETS / "unstrip.lib.zip").read_bytes())
        for name, folder in (("libunity.so", "lib/arm64-v8a/"), ("libunity.sym.so", "assets/")):
            data = unity[name]
            require(archive.read(folder + name) == data, f"APK does not match {name}")
            expected[name, "-"] = (len(data), sha(data))
        for name in RUNTIME:
            source = (ASSETS / name).read_bytes()
            require(archive.read("assets/" + name) == source, f"APK does not match {name}")
            if name == FRAMEWORK:
                framework(source)
            expected[name, "-"] = (len(source), sha(source))
            if name.endswith(".zip"):
                for member, data in members(source).items():
                    expected[name, member] = (len(data), sha(data))
        actual = {}
        for line in archive.read("assets/launcher-assets.tsv").decode().splitlines():
            name, size, digest, path = line.split("\t")
            require((name, path) not in actual, f"Duplicate manifest key {path}")
            actual[name, path] = (int(size), digest)
        require(actual == expected, "Invalid framework manifest or ZIP member digest")
        for name in ("main", "fusion", "coreclr", "dobby", "unity", "unityinfo", "pine"):
            lib = archive.read(f"lib/arm64-v8a/lib{name}.so")
            require(lib[:5] == b"\x7fELF\x02" and lib[18:20] == b"\xb7\0", f"Invalid arm64 {name}")
            require(b"DobbyTestFailNearAllocation" not in lib, f"Testing Dobby detected in {name}")
            if name == "dobby":
                require(b"DobbyHook\0" in lib, "Missing DobbyHook")
            if name == "pine":
                aars = list((ROOT / "app/libs").glob("pine-core-*.aar"))
                require(len(aars) == 1, "Expected one pinned Pine core AAR")
                with zipfile.ZipFile(aars[0]) as pine:
                    require(lib == pine.read("jni/arm64-v8a/libpine.so"), "Unexpected Pine native library")
    print(f"Verified {len(expected)} asset digests and production ARM64 libraries in {apk}")
    print("APK SHA-256", sha(apk.read_bytes()))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--apk", type=Path)
    group.add_argument("--framework", type=Path, help="Compare an external normal BepInEx.Android.zip")
    parser.add_argument("--sync", action="store_true", help="Replace the bundled framework after validation")
    args = parser.parse_args()
    if args.sync and not args.framework:
        parser.error("--sync requires --framework")
    if args.apk:
        verify(args.apk)
    else:
        sync(args.framework, args.sync)


if __name__ == "__main__":
    main()
