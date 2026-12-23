# Pine core for ARM64

`pine-core-3f45292.aar` uses [Pine core at 3f45292](https://github.com/canyie/Pine/commit/3f45292b7dc00ae547280b586fd03fff3e894313), including the ART Nterp and intrinsic-method fixes. The Java API, consumer rules and manifest come from the unchanged Maven Central 0.3.0 release. The ARM64 native library is built from the pinned upstream source with 16 KiB page support. No other ABIs are shipped by this launcher.

The normal Gradle build uses the checked-in AAR. To rebuild it, set `ANDROID_HOME` to an SDK with NDK 27.0.12077973 and CMake 3.22.1, then run `python tools/build_pine.py` from the repository root. The script verifies the Maven inputs and checks that the upstream non-native core files still match the published revision. It also accepts `--checkout` for a clean local checkout with the pinned xz-embedded submodule initialized.

Pine copyright canyie. AndroidELF copyright Swift Gan. See the [upstream license notice](https://github.com/canyie/Pine/blob/3f45292b7dc00ae547280b586fd03fff3e894313/README.md#license) and [Anti 996 License 1.0](https://github.com/996icu/996.ICU/blob/master/LICENSE).
