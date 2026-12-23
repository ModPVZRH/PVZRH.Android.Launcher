"""Stage only the launcher compatibility assemblies, preserving the other runtime files."""
import argparse
from pathlib import Path
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
FRAMEWORK = ROOT / "app/src/main/assets/BepInEx.Android.zip"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--monomod", required=True, type=Path, help="Patched MonoMod.Utils.dll")
    parser.add_argument("--bepinex", required=True, type=Path, help="Normal bin/Unity.IL2CPP output directory")
    args = parser.parse_args()
    files = {
        "core/MonoMod.Utils.dll": (args.monomod, b"ResolveAndroidArchitecture"),
        "core/BepInEx.Core.dll": (args.bepinex / "BepInEx.Core.dll", "Plugin results total=".encode("utf-16le")),
        "core/BepInEx.Unity.IL2CPP.dll": (args.bepinex / "BepInEx.Unity.IL2CPP.dll", "Android ABI process=".encode("utf-16le")),
    }
    replacements = {}
    for name, (path, marker) in files.items():
        data = path.read_bytes()
        if not data.startswith(b"MZ") or marker not in data:
            raise ValueError(f"Missing compatibility changes in {path}")
        replacements[name] = data
    output = ROOT / "build/android-plugin-fix" / FRAMEWORK.name
    output.parent.mkdir(parents=True, exist_ok=True)
    with ZipFile(FRAMEWORK) as source, ZipFile(output, "w") as target:
        for member in source.infolist():
            name = member.filename.replace("\\", "/")
            target.writestr(member, replacements.pop(name) if name in replacements else source.read(member))
    if replacements:
        raise ValueError(f"Missing framework entries {list(replacements)}")
    print(output)


if __name__ == "__main__":
    main()
