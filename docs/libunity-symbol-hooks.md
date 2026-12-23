# Unity library selection and symbol checks

The existing unstripped Unity setting controls replacement. The launcher chooses a single engine before installing the game hooks. Java and Fusion use the same absolute library and symbol paths from the staged configuration.

| Mode | Engine | Symbols | Native behavior |
| --- | --- | --- | --- |
| BUNDLED | Launcher installation directory | Private `libunity/libunity.sym.so` | Guard null script calls, keep Unity path checks |
| ONLINE | Private `libunity/online/libunity.so` | Same directory as the library | Guard null script calls and use the existing private-directory compatibility hook |
| ORIGINAL | Game installation directory | None | Skip replacement hooks when the setting is off |

Gradle splits `app/src/main/assets/unstrip.lib.zip` into a native library and a symbol asset. The APK contains one copy of each. The installer extracts the executable to `nativeLibraryDir`. The launcher rechecks the packaged digests, including any private copy of the symbols.

## Release configuration

In the release repository, update `info.json` along with the two files. The top-level `unityBuild` is the complete Unity version and revision from the game and replacement ELF notes. The top-level `buildId` is the GNU build ID shared by the **replacement and its symbols**. The game library has a separate GNU build ID. Use `llvm-readelf -n` to inspect the notes. Set `abi` to `arm64-v8a`.

Each of `urlLib` and `urlLibSym` must specify the file's `sha256` (64 hex characters) and `size` (bytes) alongside its existing mirror URLs. Set both `offline-mode` values to `false` to enable online selection. If either flag is true or the release lacks complete verification data, the launcher checks the bundled pair. Identical online and bundled pairs use the installed image when available.

The regular update check caches the pair metadata together. When online mode is advertised through the proxy, the launcher checks the release repository directly over HTTPS before accepting new hashes. A network failure can reuse previously confirmed metadata. An existing online cache must pass the current size, SHA-256, Unity revision, ABI, Build ID and symbol checks. The launcher downloads both files to a staging directory and replaces the live directory in one recoverable transaction. A failed update keeps the previous files and selects a compatible bundled pair. If replacement is enabled and neither pair is usable, startup stops with a diagnostic.

The small `libunityinfo.so` reader checks files without loading Unity. Fusion repeats symbol resolution before `dlopen`. A native initialization failure stops the launch. Retrying requires a fresh game process.

Check `launcher-session.txt` for `pine.version`, `libunity.gameBuild`, `libunity.buildId` and `libunity.mode`. For a replacement engine, `unityHooks.status` records whether all hooks required by the selected mode were installed, even if the device throttled logcat output.

The constructor and `UnityPlayerActivity.onCreate` Pine hooks stay active in all modes. When Unity supplies a lifecycle listener, its `onUnityPlayerQuitted()` callback triggers the shared exit save and records `unityExitAt` before forwarding to the original listener. There is no exit interception. Activity teardown and next-launch recovery remain available.

## Symbol resolution

The bundled Unity 2022.3.62f1c1 library has GNU build ID
`3465ee5266828bfb8e83cf66807dcc78f76b4f02`. Its symbol companion identifies
`IsInForbiddenLocation` at RVA `0xA0BDDC`. Disassembly of `IllegalUsageCheck`
confirms calls to that function with the library/install-directory blacklists
containing `/data/data`, `/data/user`, `/storage` and `/sdcard`. The old
`0x69A808` RVA falls inside a particle-system setter's epilogue in this build;
it is not a path-check function entry.

The actual signature is
`bool IsInForbiddenLocation(const core::basic_string<...>&, const char* const*, size_t)`.
The replacement preserves that ABI, returns false and treats the Unity string
object as opaque. It never logs that object as a C string.

Before returning an RVA, the resolver requires:

- Valid ELF headers and bounded program/section, string and symbol tables.
- A matching, nonempty GNU build ID in the library and symbol companion.
- An exact, defined `STT_FUNC` symbol with an aligned entry and known size.
- The full function range inside an executable symbol section and a readable,
  executable, file-backed load segment in the library.
- A unique function definition. Identical SYMTAB/DYNSYM definitions are allowed;
  conflicting definitions are rejected.

The online mode requires both symbols. The bundled mode only resolves the scripting guard. A missing or mismatched companion prevents either replacement from loading. There is no fixed-address fallback.

## Regression checks

Configure a separate Android ARM64 CMake build with `-DFUSION_BUILD_TESTS=ON`
and `-DDOBBY_TEST_LIBRARY=<absolute path to the testing libdobby.so>`.
See [the native test setup](native-crash-fixes.md#short-il2cpp-methods).
Build `elf_symbol_test`, `libunity_hook_test`, `unity_symbol_fixture` and
`unity_symbol_fixture_no_path`. These test targets are not packaged in the APK.

Run `elf_symbol_test` on Android. Optionally pass the paths to the extracted
bundled `libunity.so` and `libunity.sym.so` to check the real Unity symbols too.
The fixture cases cover shifted RVAs/file offsets, build-ID mismatch or absence,
missing/ambiguous/undefined/non-function symbols, malformed note/string/symbol
tables, invalid executable ranges, wrong architecture and truncated files.

For the hook integration test, place the executable, both fixture libraries and the same testing `libdobby.so` in a temporary device directory. Include `libc++_shared.so` for a shared C++ runtime build. Each fixture can serve as its own symbol companion. The final two arguments select online compatibility and the expected success value, respectively.

```sh
export LD_LIBRARY_PATH=.
both=./libunity_symbol_fixture.so
guard=./libunity_symbol_fixture_no_path.so
./libunity_hook_test "$both" "$both" 0 1
./libunity_hook_test "$both" "$both" 1 1
./libunity_hook_test "$guard" "$guard" 0 1
./libunity_hook_test "$guard" "$guard" 1 0
./libunity_hook_test "$both" "$guard" 1 0
./libunity_hook_test "$both" missing.sym.so 0 0
```

The tests install Dobby hooks on stand-in functions and check the null guard, original trampoline and path behavior for both modes. Failed validation must leave both functions untouched.
