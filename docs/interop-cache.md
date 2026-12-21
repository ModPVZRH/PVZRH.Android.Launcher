# Interop cache invalidation

The launcher refreshes its private `Data_copy` when the installed game's
version code or update time changes. Its external metadata override is bound
to the accepted game version to prevent an old override from replacing a new
game's metadata.

After a pack restores its configuration, the launcher checks the active
`[IL2CPP]` settings. For the two standard paths under `{GameDataPath}`,
`Managed/Metadata/global-metadata.dat` and
`il2cpp_data/Metadata/global-metadata.dat`, it prefers the configured file
and accepts the other layout if that file is missing or empty. If neither
copy is usable, the launcher restores just the metadata from the installed
game APK. An unavailable custom path produces an error naming the setting.
The launcher leaves the configured path unchanged.

Check `metadata.result` in `launcher-session.txt` for `CONFIGURED`, `FALLBACK`,
`RESTORED`, `CUSTOM_MISSING`, `MISSING` or `DISABLED`. Check the InteropManager
log for the file Cpp2IL used on a generation run.

The bundled BepInEx runtime decides whether interop needs regeneration. Its
cache hash now includes the contents of the metadata file actually passed to
Cpp2IL, using the same resolution of `GlobalMetadataPath`, relative paths and
`{BepInEx}`, `{ProcessName}` and `{GameDataPath}` placeholders. Metadata changes
therefore trigger regeneration even when `libil2cpp.so`, file size and file
timestamps are unchanged. Unchanged metadata does not force regeneration.

An existing content hash remains valid across a path change if the file
contents and other inputs are unchanged. A missing or empty
`Il2Cppmscorlib.dll` forces a rebuild even when the hash matches.
`UpdateInteropAssemblies = false` skips metadata checks and regeneration.

Generation writes into `.interop.bepinex-staging` beside `interop`.
BepInEx validates the generated assemblies and hash and copies unrelated
files before switching directories. If the process exits after moving the
old directory to `.interop.bepinex-previous` and before installing the new
one, the next launch restores the old directory. A failed generation stops
managed startup for that session and preserves the previous cache on disk.

The bundled `core/BepInEx.Unity.IL2CPP.dll` comes from BepInEx.Android
commit `610c993`, built in Release mode with `-p:InsetBuild=false`.
See `Runtimes/Unity/BepInEx.Unity.IL2CPP/Il2CppInteropManager.cs` and
`InteropCache.cs`. The launcher detects changes to
`app/src/main/assets/BepInEx.Android.zip` and updates the framework core
on launch.

The BepInEx.Android `tests/InteropCache` harness exercises the built runtime or
an extracted launcher's framework package. See its README for build and run
commands. Device acceptance should confirm that a pack targeting the old
layout can generate interop, an unchanged second launch reuses the cache,
and changing metadata contents triggers generation again.
