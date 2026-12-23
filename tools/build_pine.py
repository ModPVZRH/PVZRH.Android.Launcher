"""Rebuild the launcher's ARM64 Pine AAR. Requires git, ANDROID_HOME and Python 3.10+."""
import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PINE = "3f45292b7dc00ae547280b586fd03fff3e894313"
RELEASE = "533500f532c6f9582f485273e7b5d0babfb1194d"


def artifact(work, path, digest):
    file = work / Path(path).name
    urllib.request.urlretrieve("https://repo.maven.apache.org/maven2/" + path, file)
    if hashlib.sha256(file.read_bytes()).hexdigest() != digest:
        raise ValueError(f"Unexpected SHA-256 for {file.name}")
    return zipfile.ZipFile(file)


def build(work, checkout):
    sdk = Path(os.environ["ANDROID_HOME"])
    ndk = sdk / "ndk/27.0.12077973"
    cmake = sdk / "cmake/3.22.1/bin"
    ext = ".exe" if os.name == "nt" else ""
    if not checkout:
        checkout = work / "pine"
        subprocess.run(["git", "clone", "--no-checkout", "https://github.com/canyie/Pine.git", checkout], check=True)
        subprocess.run(["git", "-C", checkout, "checkout", "--detach", PINE], check=True)
        subprocess.run(["git", "-C", checkout, "submodule", "update", "--init",
                        "core/src/main/cpp/external/xz-embedded"], check=True)
    git = ["git", "-C", checkout]
    if (subprocess.check_output(git + ["rev-parse", "HEAD"], text=True).strip() != PINE
            or subprocess.check_output(git + ["status", "--porcelain", "--", "core"])):
        raise ValueError(f"Expected clean Pine checkout at {PINE} with xz-embedded initialized")
    # Reuse only the published Java API and metadata. All upstream core changes are native.
    subprocess.run(git + ["diff", "--exit-code", RELEASE, PINE, "--", "core", ":(exclude)core/src/main/cpp"], check=True)
    with artifact(work, "dev/rikka/ndk/thirdparty/cxx/1.2.0/cxx-1.2.0.aar",
                  "e5e4fdab7530f1ae5601c1458265e525f05bd43f885b691ee200d800fdd731f6") as cxx:
        cxx.extractall(work)
    module = (work / "prefab/modules/cxx").as_posix()
    (work / "cxxConfig.cmake").write_text(
        'add_library(cxx::cxx STATIC IMPORTED)\n'
        f'set_target_properties(cxx::cxx PROPERTIES IMPORTED_LOCATION "{module}/libs/android.arm64-v8a/libcxx.a" '
        f'INTERFACE_INCLUDE_DIRECTORIES "{module}/include")\n', encoding="utf-8")
    binary = work / "native"
    tool = cmake / ("cmake" + ext)
    # Keep checkout paths out of __FILE__ diagnostics and debug information used by the linker.
    mappings = " ".join(f'"-ffile-prefix-map={path.resolve().as_posix()}={prefix}"'
                        for path, prefix in ((checkout, "pine"), (work, "build"), (ndk, "ndk")))
    subprocess.run([tool, "-S", checkout / "core/src/main/cpp", "-B", binary, "-G", "Ninja",
                    f"-DCMAKE_MAKE_PROGRAM={cmake / ('ninja' + ext)}",
                    f"-DCMAKE_TOOLCHAIN_FILE={ndk / 'build/cmake/android.toolchain.cmake'}",
                    "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-21", "-DANDROID_STL=none",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON", "-DCMAKE_BUILD_TYPE=RelWithDebInfo",
                    f"-DCMAKE_C_FLAGS={mappings}", f"-DCMAKE_CXX_FLAGS={mappings}",
                    f"-Dcxx_DIR={work}"], check=True)
    subprocess.run([tool, "--build", binary, "--target", "pine"], check=True)
    strip = next((ndk / "toolchains/llvm/prebuilt").glob("*/bin/llvm-strip" + ext))
    library = binary / "libpine.so"
    subprocess.run([strip, "--strip-unneeded", library], check=True)
    output = ROOT / f"app/libs/pine-core-{PINE[:7]}.aar"
    output.parent.mkdir(exist_ok=True)
    with artifact(work, "top/canyie/pine/core/0.3.0/core-0.3.0.aar",
                  "b1bd0642891b7b501b81f0dae43cf5e20f0dd199c034293fe22158e6c5a76162") as source, \
            zipfile.ZipFile(output, "w") as result:
        for name in source.namelist():
            if not name.startswith("jni/"):
                result.writestr(zipfile.ZipInfo(name), source.read(name), zipfile.ZIP_DEFLATED)
        result.writestr(zipfile.ZipInfo("jni/arm64-v8a/libpine.so"), library.read_bytes(), zipfile.ZIP_DEFLATED)
    print(output, hashlib.sha256(output.read_bytes()).hexdigest())


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkout", type=Path, help="Reuse a local checkout at the pinned revision")
    with tempfile.TemporaryDirectory() as temp:
        build(Path(temp), parser.parse_args().checkout)
