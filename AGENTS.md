# AGENTS.md

## Project Context

WOMMO is a personal LSPosed module (API 102) that patches MIUI/HyperOS system
components. One APK ships two independent hook families:

- Java/Kotlin hooks under `app/src/main/java/com/yifeplayte/wommo/hook/` for
  regular Android processes that have dex code, built on ezhooktool.
- Native hooks under `app/src/main/cpp/` for the HyperOS 4 Flutter launcher
  (`com.miui.home`), whose business logic is a Dart AOT snapshot (`libapp.so`).
  That APK contains no dex, so Java hooks cannot reach it.

When a feature exists on both launcher generations, both implementations share
one preference key: the Java hook covers the legacy launcher, the native hook
covers the Flutter one, and the settings UI switch is the same.

## Repository Layout

```text
app/src/main/java/com/yifeplayte/wommo/
  App.kt                                  XposedService binding, UI process
  hook/MainHook.kt                        the only XposedModule; lifecycle
  hook/hooks/Base*.kt                     hook base classes
  hook/hooks/singlepackage/              one group object per host package
  hook/hooks/singlepackage/<group>/      BaseHook implementations (lowercase)
  hook/hooks/multipackage/*.kt            BaseMultiHook implementations
  hook/hooks/subpackage/                  BaseSubPackage + BaseSubHook groups
  hook/utils/                             Log, DexKit, preferences, fields...
  activity/sections/*.kt                  settings UI; keys match hook keys
  utils/                                  Build, Clazz, Object, Terminal...
app/src/main/cpp/
  classhelper/                            pre-existing JNI helper library
  wommo_native.cpp                        module descriptor + hook callbacks
  config/native_config.h                  feature bits + switch transport config
  log.h                                   WOMMO_LOGW / WOMMO_LOGE only
  hooks/hooks.h                           native feature hook declarations
  hooks/*_hook.cpp                        one file per native feature
native-hook-kit/                           shared source-level native scaffold
app/src/main/resources/META-INF/xposed/   module.prop, java_init.list,
                                          native_init.list, scope.list
```

`classhelper` is a separate pre-existing JNI helper. Do not rename it, merge it
into `wommo_native`, or change its exported symbols; Kotlin code loads it by
name (`utils/Object.kt`).

## Java/Dex Hook System

### Entry and lifecycle

- `META-INF/xposed/java_init.list` declares `com.yifeplayte.wommo.hook.MainHook`
  as the module entry.
- `MainHook` lifecycle:
  - `onModuleLoaded`: set `EzReflect.logger = Log`, call
    `EzXposed.initOnModuleLoaded(this, param)`, then install hooks on
    `EzXposed.onTargetReady`.
  - `onPackageLoaded` / `onPackageReady`: initialize `EzXposed` for the host
    package; `onPackageReady` also initializes DexKit with the host APK path
    for every package except `system`.
  - `onSystemServerStarting`: system_server support.
  - `onHotReloading` / `onHotReloaded`: delegate to
    `EzXposed.handleHotReloading` / `handleHotReloadedWithTargetReady`; after a
    reload the hooks are re-installed so fresh preference values are read.
- `installHooks()` iterates the three reflection registries
  (`singlePackagesHooked`, `multiPackagesHooked`, `subPackagesHooked`), calls
  `init()` on each, then closes DexKit.
- `PACKAGE_NAME_HOOKED` is the union of all registry package names. It decides
  which packages receive `onPackageLoaded`/`onPackageReady` and powers the
  "restart all scope" dialog (`killall <pkg>` via libsu for every hooked
  package except `android`).
- The settings UI calls `reloadAllTargets()` after a switch change, which asks
  `XposedService.hotReloadModule` to reload every running target process.

### Hook kinds

| Base | Scope | Pick when |
| --- | --- | --- |
| `BaseHook` | one package | normal single-process feature |
| `BasePackage` | one package | group object; owns the `BaseHook` list |
| `BaseMultiHook` | several packages | the same logic is installed per package through `hooks: Map<String, () -> Unit>` |
| `BaseSubHook` | one sub-package | feature lives in a plugin with its own ClassLoader |
| `BaseSubPackage` | one sub-package | group object; resolves the plugin ClassLoader |

- Every hook has a `key` (snake_case feature identifier). `isEnabled` reads the
  remote preference `getBoolean(key, false)`, so a hook installs only when the
  user enabled it.
- `init()` is single-shot (`isInit` guard) and wraps `hook()` in `runCatching`,
  logging failures instead of crashing the host.

### Registry scanning and directory conventions

- `ClassScanner.scanObjectOf<T>(packageName)` reflects the module's own
  dex elements and returns every singleton (`INSTANCE` field) assignable to `T`
  whose class lives directly in `packageName` (inner classes are skipped).
- `BasePackage` groups hooks from the package
  `javaClass.packageName + "." + javaClass.simpleName.lowercase()`.
  Example: `singlepackage/Home.kt` (`object Home : BasePackage("com.miui.home")`)
  owns the hooks in `singlepackage/home/`.
- The same convention applies to `BaseSubPackage`. Group object names are
  CamelCase, their hook packages are all-lowercase.
- A new group object only needs to exist; `MainHook` discovers it.

### Adding a Java hook

1. Choose the group: `singlepackage` (one package), `multipackage` (several),
   or a `subpackage` plugin. Reuse an existing group object when one covers the
   host package; otherwise add a `BasePackage`/`BaseMultiHook`/`BaseSubPackage`.
2. Add `object <Feature> : BaseHook()` (or `BaseSubHook`) in the group's
   lowercase package, override `key` and `hook()`.
3. Implement with the ezhooktool DSL: `loadClass(...)`,
   `findMethod { name(...); paramCount(...); ... }`,
   `.createHook { before { it.args[...] = ... } / after { ... } }`,
   `returnConstant(...)`.
4. Add a UI switch/slider in the matching `activity/sections/*.kt` with the
   same key (`SPSwitch`/`SPSlider`) and a string resource in `res/values`;
   append it last in its card.
5. When reimplementing an existing feature (for example on a new launcher
   generation), reuse the existing key so the same switch keeps working.

### Tooling

- ezhooktool core helpers used everywhere: `loadClass`, `findMethod`,
  `findAllMethods`, `createHook`/`createHooks`, `callMethod`, `getFieldOrNull`,
  `putField`, `putStaticField`, `paramsAssignableFrom`, `notAbstract`.
- DexKit (`hook/utils/DexKit.kt`) locates obfuscated members when names are
  unavailable: `dexKitBridge.findClass { matcher { usingStrings = listOf(...) } }`
  / `findMethod { ... }`, then `.getInstance()` / `.getMethodInstance()` which
  apply `EzXposed.safeClassLoader`. `.single()` throws on ambiguity, so prefer
  stable markers (unique strings) and log clearly on failure.
- Only members whose names are actually obfuscated need DexKit. A bundled
  third-party SDK keeps its own public names (`com.xiaomi.onetrack.OneTrack.track`
  for example), so hook it by name like a framework API instead of wrapping it in
  a structural search. Judge by whether the name is readable, not by whether the
  class belongs to the host APK.
- Name anything resolved through DexKit (and any class, method, field or string
  held in a variable or constant) after its kind and origin, using a
  `<kind><Purpose>` camelCase name. `clazzXxx`, `methodXxx`, `fieldXxx` and
  `stringXxx` are examples, not a closed list: `constructorXxx`, `enumXxx` or
  another kind prefix reads naturally when the member is of a different kind.
  `Xxx` describes what the member is rather than how it was found
  (`methodReportDeviceState`, `fieldEngineList`, `stringVirusScanUrl`). The
  prefix makes the deliberately-not-a-real-name members obvious at the call
  site, so a later version bump can find every fragile lookup by searching for
  them.
- `hook/utils/AdditionalFields.kt` replaces XposedHelpers additional instance
  fields with a weak identity map. Use it instead of holding strong references.
- `utils/Object.kt` loads `libclasshelper` and exposes `invokeSuper*Method` for
  calling super implementations from hooks.
- `utils/Clazz.kt` can force static final fields through `Unsafe` when
  reflection refuses; only use it when a normal hook cannot work.
- `hook/utils/Log.kt` writes to logcat (tag `WOMMO`) and to the libxposed log;
  use `Log.i/w/e` from hooks. `utils/Build.kt` exposes `IS_HYPER_OS`,
  `HYPER_OS_VERSION`, `IS_TABLET`, `IS_INTERNATIONAL_BUILD` for version-gated
  paths (see `SystemUIPlugin.initClassLoader()` for the branching pattern).
- Settings live in the remote preferences group `config`
  (`XSharedPreferences` on the hook side, `SharedPreferences.mSP` on the UI
  side). Hook code must read them at `init()` time (or after hot reload), not
  cache them forever.
- These are LSPosed's remote preferences, not a file: values are stored in
  `/data/adb/lspd/config/modules_config.db`, table `module_configs`, one row per
  key with a Java-serialized blob in `data` (a one-byte `01`/`00` at the end
  encodes the boolean). `/data/user/0/<pkg>/shared_prefs/` and any
  `/data/misc/apexdata/.../prefs/<pkg>/config.xml` are stale leftovers and do
  not reflect current settings, so never read them to check a switch.
- That database belongs to LSPosed: treat it as **read only**. Reading a switch
  means pulling a copy of the `.db`, `-wal` and `-shm` files (no `sqlite3` on
  device). Never write to it, never push a modified copy back, and never use it
  to flip a preference. Doing so bypasses the module UI, races the LSPosed
  daemon holding the file open, and a hand-built row is easy to corrupt with
  another key's blob. Enable a switch from the module UI (`App.mService`
  writes it), then restart the affected process.
- UI writes go through `App.mService?.getRemotePreferences("config")`. The
  nullable receiver makes `SharedPreferences.put` a silent no-op while the
  XposedService is not bound, so a switch can look toggled without anything
  being stored; verify through the database, not the UI.
- Hot reload covers new and changed Java hooks: LSPosed re-runs
  `onHotReloaded`, `installHooks()` runs again, and each newly enabled hook
  logs `Inited hook: <name>`. A hook added while the module was already active
  installs without a system_server restart.

## Native Hook System (Flutter MiuiHome)

### Entry and lifecycle

- `META-INF/xposed/native_init.list` declares `libwommo_native.so`, the single
  native entry. Do not add one `.so` per feature.
- LSPosed's HYOS entry initializes in the root spawner (cmdline `usap64`, exe
  `/system_ext/bin/hyos_spawner`) before the launcher child is forked.
  The exported `native_init` is provided by the shared `NativeHookKit`; the
  module implements `GetModuleDescriptor()` with `OnNativeInit` and
  `OnLibraryLoaded`.  Business hooks only install from the `libapp.so` load
  callback inside `com.miui.home`.
- Image verification is handle-bound and fail closed (see
  `AcquireLauncherImage` in `wommo_native.cpp`):
  1. the process must be exactly `com.miui.home` (spawner family only passes
     `native_init`, never the library callback);
  2. the LSPosed-reported library handle must export
     `_kDartIsolateSnapshotInstructions`;
  3. `dladdr` on that symbol must report a mapping path that is either
     `/data/app/.../base.apk!/lib/arm64-v8a/libapp.so` or
     `/product/priv-app/MiuiHome/.../MiuiHome.apk!/lib/arm64-v8a/libapp.so`;
  4. `AcquireImageAtBase` must find the same ELF image again by load bias so
     the segments are pinned to the verified handle.
  Never fall back to a loose `libapp.so` name match for patching.

### Patch persistence: madvise guard

- HyperOS memory cleanup can issue `madvise(MADV_DONTNEED)` over the mapped
  launcher image. That drops the modified copy-on-write code pages and the
  kernel re-reads the original bytes, silently reverting every patch.
- The shared `NativeHookKit` (`native-hook-kit`) uses the pinned
  `org.lsposed.lsplt:lsplt-standalone:2.1.1-7d609ac-compat` AAR through prefab
  to hook every `madvise` PLT slot that can drop the patched image.  The guard
  follows the image the launcher build actually uses: 7751+ runs its Dart
  payload on `libhyper_os_flutter.so`, while 7748 maps it straight from the
  APK and issues cleanup through the Rust mmap crates
  (`libmemmap2.dylib.so`, `libnix.dylib.so`).  Each slot keeps its own LSPlt
  backup, and the guard removes registered pages from `MADV_DONTNEED` ranges,
  so several modules can form a GOT chain.
- The artifact is committed in the `native-hook-kit` submodule under
  `third_party/maven`; no Maven Central or LSPlt checkout is needed at build
  time. It is built from upstream `7d609ac` with 16KB page alignment and keeps
  a legacy `MapInfo::Scan()` overload for MiuiBackGestureHook's older LSPlt ABI.
- The APK also contains `lib/arm64-v8a/liblsplt.so`. LSPosed loads
  `libwommo_native.so` directly from the APK, so the native target must carry a
  `DT_RUNPATH` of `$ORIGIN`; without it the loader cannot resolve
  `liblsplt.so`. The build passes that value through
  `cpp/linker-rpath.txt` because CMake/Ninja would otherwise strip `$ORIGIN`
  down to `$`.
- The pinned compat AAR is shared by soname. All guards operate on the same
  LSPlt registry, and each module preserves its own protected pages. Keep every
  consumer on the same AAR version; diverging `liblsplt.so` copies reintroduce
  the soname/ABI collision.
- Page registration happens before the patch is written to close the
  concurrent-cleanup race. `dart::PatchCode` calls `ProtectHookRange` before
  touching the code; the LSPlt guard is a hard prerequisite when the external
  dependency is available.
- The inline LSPosed `hookFunc` fallback remains for setups where LSPlt cannot
  load or the runtime segment is already owned by another LSPlt module. It is a
  fallback, not the preferred path.
- Verify the guard from logs (`madvise guard installed: LSPlt GOT chain` or the
  inline fallback message) before concluding a patch is durable.

### Adding a feature hook

1. Create `app/src/main/cpp/hooks/<feature>_hook.cpp` with an idempotent
   installer taking `const wommo::dart::Image&`.
2. Declare it in `hooks/hooks.h`.
3. Register `{ "<feature>", <feature bit>, &wommo::hooks::Install<Feature>Hook }`
   in `kDartHooks[]` in `wommo_native.cpp`.  Pass `0u` for a hook that has no
   module switch yet, otherwise the feature bit from `hooks/native_config.h`.
4. Add the source to `WOMMO_NATIVE_SOURCES` in `cpp/CMakeLists.txt`.
5. Installers must stay idempotent across the repeated `libapp.so` load
   callbacks: skip the fingerprint scan once the original hook pointer is
   set, otherwise the rescan fails because the function now starts with the
   hook jump.
6. When a feature needs symbols from another launcher library (for example
   the lazily loaded `librust_maml_sdk.so`), do not load it from the
   `libapp.so` callback.  Add a per-library installer (see
   `InstallBackHomeRatioSdkHooks`) and call it from `OnLibraryLoaded` with
   the LSPosed handle; `dlopen(RTLD_NOLOAD)` fails inside that callback.
   Protect every hooked address with `ProtectHookRange` first.
7. When the feature has a user switch, also add the bit in
   `hooks/native_config.h`, the same bit plus the preference key in
   `NativeConfigEndpoint.kt`, and the matching `SPSwitch` in the settings UI.
8. Entry logging is automatic for `kDartHooks[]`: `RunDartHooks` emits one
   `Inited hook: <name>` or `Failed init hook: <name>` per feature per process.
   Library-scoped installers (joystick guard, maml SDK) must call their
   one-shot result logger after installation, matching the Java BaseHook lines.

### Switch values (system_server endpoint)

HYOS processes own no ART runtime: the module's Java entry and the framework's
remote preference store are unreachable from inside them (verified on myron:
`/proc/<pid>/exe` is `/system_ext/bin/hyos_spawner`, no `libart.so`, and
LSPosed only loads the APK's `native_init.list` entry).  The switch values are
therefore published by the module's Java hook in system_server:

- `hook/hooks/singlepackage/system/NativeConfigEndpoint.kt` is the authority.
  It hooks `android.content.IClipboard$Stub.onTransact`, claims the private code
  `0x00574F4D`, requires the genuine interface descriptor frame, verifies
  uid + pid + `/proc/<pid>/cmdline` against the processes that map
  `libwommo_native.so`, and answers `ack`, `available`, `flags`, `revision`.
  It is infrastructure, not a user feature: `isEnabled` is `true`.
  The carrier is the clipboard service, not WMS: HyperOS hides `window` from
  third-party processes (`checkService("window")` returns null in the
  untrusted_app weather/gallery processes while `activity`, `display`, `input`
  and `clipboard` resolve), and clipboard traffic is far colder than a window
  transaction.  Do not move the endpoint back onto a service that only platform
  apps can see.
- The feature bit of each gated hook and its preference key:

  | bit | hook | preference key |
  | --- | --- | --- |
  | 0 | `perfect_icons` | `enable_perfect_icons` |
  | 1 | `hide_landscape_nav_bar` | `hide_landscape_nav_bar` |
  | 2 | `drag_to_pa` | `allow_move_non_miui_widgets_to_minus_screen` |
  | 3 | `allow_search_on_4x7` | `allow_search_on_4x7` |
  | 4 | `back_home_ratio` (Dart part and maml SDK part) | `restore_back_home_ratio` |
  | 5 | `joystick_touch_guard` (all three backends) | `joystick_touch_guard` |
  | 6 | `disable_icon_highlight` | `disable_icon_highlight` |
- The shared `NativeHookKit` (`native-hook-kit/src/config.cpp`) resolves
  `libbinder_ndk` through the default namespace first and falls back to
  `dlopen("libbinder_ndk.so", RTLD_NOW)`: LSPosed loads the module library into
  a namespace whose default group does not include the process' global group,
  so `dlsym(RTLD_DEFAULT, ...)` cannot see the binder API at all (observed on
  myron).  The soname lookup makes the linker attach the already loaded library
  to this namespace - no second copy is mapped - and the handle must stay local:
  never add `RTLD_GLOBAL`, it would change symbol resolution for every other
  library in the process.
- `RunDartHooks` asks once per process (`EnsureReady`, bounded retry) and gates
  each hook on its feature bit.  A hook skipped while the endpoint had not
  answered yet is retried by a bounded worker thread (the service manager caches
  a failed lookup for a few seconds, so retrying from the next library callback
  is too early) and, as a free extra chance, from the next library-load
  callback.  A slow boot therefore does not disable a feature for the whole
  process lifetime.
- Fail closed: an unreachable endpoint, an unusable frame or an unreadable
  preference store leave every gated feature off, exactly like a switched-off
  feature.  The launcher log then reports `hook '<name>' skipped: switch off
  (flags=0x.. ready=0)`.
- Feature bits are mirrored in `native_config.h` and `NativeConfigEndpoint.kt`;
  unknown bits in an answer are masked out with one warning, so a hot-reloaded
  Java side can be newer than the running native side.
- Toggling a gated feature takes a restart of the affected process: the patches
  are installed once, not consulted per call (`joystick_touch_guard` also covers
  weather and gallery).

### Dart runtime hooks (runtime values)

Some features need values that only exist while Dart code runs (gesture
geometry, live window rects).  Dart AOT uses `x15` as its frame/stack
pointer, so a Dart function must never be replaced by a plain C function:
the C compiler clobbers `x15` and the caller's frame is corrupted.  Use a
naked assembly trampoline instead (`back_home_ratio_hook.cpp` is the
reference):

- save `x0..x18`, `x30` and `d0..d7` on the real `sp`, call a C recorder
  with the registers it needs (pass `x28` too when the recorder reads
  compressed pointers), restore every register and `br` to the LSPosed
  `original` pointer;
- to capture a return value, `blr` the original first, keep `x0` on the
  stack, feed it to the recorder and restore it before `ret`;
- read Dart fields at `offset + 7`, rebuild compressed pointers as
  `low32 | (x28 << 32)` and treat boxed values as objects.  Validate every
  captured value (range, finiteness, freshness timestamp) and fail closed;
  object layouts are not guaranteed across launcher builds.

### Patching rules

- Locate code by instruction fingerprint, never by launcher version offsets.
  A fingerprint must match exactly once in every supported libapp.so build.
  Missing or ambiguous matches fail closed: log a warning and keep the original
  launcher behavior.
- Pool-page operands (`add x17, x27, #page`, `ldr ..., [x17, #imm]`) differ
  between builds. Use wildcard `PatternWord` entries for them and keep the rest
  exact.
- Patch the smallest possible unit. Prefer bypassing the one failing branch
  (`nop` / `ret` at a verified site) over rewriting shared behavior. Do not
  force data fields that other code paths depend on (for example, do not set
  `isMIUIWidget` globally just to pass the drag-to-PA gate).
- Write through `dart::PatchCode`: it manages mprotect, restores RX, clears the
  instruction cache, and reads the words back. Never patch without read-back
  verification.
- Version-specific offsets discovered during reverse engineering are evidence,
  not constants. Keep them in local notes; only fingerprints belong in code.
- The switch values reach the native side through the system_server endpoint
  described in "Switch values": a hook without a feature bit still installs
  unconditionally, a gated hook installs only while its switch is on.

### Logging

HyperOS logd filters INFO/DEBUG from the launcher process. Use `WOMMO_LOGW` /
`WOMMO_LOGE` (tag `WommoNative`) for everything. Never use `android.util.Log`
from native code; keep diagnostics in logcat under the module tag or in the
LSPosed logs.

Feature hooks mute their runtime logs by default so animation hot paths never
pay for IO: each hook file defines a local `WOMMO_<FEATURE>_LOGW/LOGE` macro
that expands to `((void)0)` under a commented
`// #define WOMMO_<FEATURE>_DEBUG` line.  Uncomment that line to get the logs
back when debugging on device.  The entry (`wommo_native.cpp`) and the shared
`NativeHookKit` keep their one-shot startup WARN logs because the deploy
workflow checks them.

## Device and Testing Workflow

Target device: Redmi 25102RKBEC (`myron`), HyperOS 4 / Android 17, 4K pages,
LSPosed 2.2.0 (API 102).

**Restarting a process: always kill by package name, never by PID.**
`killall com.miui.home` is the supported way to restart the launcher; it
survives spawner churn and cannot hit an unrelated process. `pidof` is only a
snapshot: the Dart `usap64` spawners fork and exit continuously, so a PID read a
few seconds earlier may already be a different process by the time `kill`
runs. Killing a stale PID has already taken down `com.miui.weather2` and the
launcher together, which left Android believing the launcher was still alive
(`am start` replied "already delivered to top-most instance" with no process
present, `WaitTime` reached 168 s) and needed a device restart to clear.

Build (debug is the iteration target, release for delivery):

```text
./gradlew :app:assembleDebug
```

Deploy Java hooks: `adb install -r <apk>`, then restart the affected scope
processes (the in-app "restart all scope" dialog runs `killall` per hooked
package, or do it manually with adb/root). Verify with `adb logcat | grep
WOMMO` and the module log.

Deploy native hooks:

1. `adb install -r app/build/outputs/apk/debug/WOMMO-*.apk`
2. Restart the launcher **by package name only**: `su -c 'killall com.miui.home'`
   (or `am force-stop com.miui.home`). The launcher is forked from a HYOS
   spawner, and a package-scoped kill lets Android re-fork it from the current
   spawner, which is the case that matters for loading the new APK.
3. If the hook logs are missing, the launcher was forked from a spawner that
   did not load the module. Only then restart the spawner itself, and use the
   process-name form: `su -c 'killall usap64'`. Android recreates one.
4. Verify: `adb logcat -d | grep WommoNative` and check the reported file
   offset. Then verify the patched words in `/proc/<pid>/mem` as root.
5. Confirm the launcher is stable (no new tombstone) before visible tests.
   User-visible behavior must be confirmed on the device by the user.

Cross-version testing (native): keep both launcher APKs (system
`/product/priv-app/MiuiHome/MiuiHome.apk` and the current `/data/app` update).
`adb install -r <apk>` switches versions. Every new fingerprint must resolve
uniquely and patch correctly on both before the change is considered done.
Meta field offsets must not be hardcoded (they differ per launcher build).

Gesture paths (recents/back-home) only run on a fast diagonal swipe from the
bottom edge (`input swipe <x> 2560 <x2> 1950 <150-400>`); a slow or straight
swipe and a HOME key event return home without engaging the close animation.
The Flutter launcher exposes no uiautomator hierarchy (`null root node`), so
locate grid icons by tapping and reading `mCurrentFocus` instead of
`uiautomator dump`.

LSPosed scope is controlled only through:

```text
su -c '/data/adb/modules/zygisk_lsposed/lspctl scope add|remove|list <module> <pkg> --user=0'
```

## Recovery: Launcher Safe Mode

A crash loop makes the launcher start in safe mode (`com.miui.home:safe_mode`
and `libapp.so` is not loaded). Fix it by reinstalling the launcher APK with
`adb install -r <MiuiHome.apk>`; do not delete data, files, or properties.
Keep the previous known-good MiuiHome APK on hand before every native test.

## Reverse Engineering Toolkit

- `libapp.so` has a `.gnu_debugdata` section: XZ-compressed ELF containing the
  full Dart symbol table. Decompress and use `readelf -sW` for function names
  and offsets.
- Dart AOT facts: `x27` is the object pool pointer, `x28 << 32` supplies the
  high bits when decompressing 32-bit pointers, `x22` holds the null object,
  and the bool singletons are `x22+0x20` (true) and `x22+0x30` (false), so a
  bool condition often appears as `tbnz/tbz wN, #4`.  `x15` is the Dart
  frame/stack pointer (see the Dart runtime hooks section).
- Maml icons and widgets are rendered by `librust_maml_sdk.so`: external
  commands go through the exported `send_command(id, ...)` and variables
  through `put_variable_number(id, ...)`, so those symbols are the native
  boundary for anything maml-related.
- The applied icon theme (`/data/system/theme/icons`) also carries maml fancy
  icons under `layer_animating_icons/<pkg>/<n>/{fancy,quiet}/`; built-in
  dynamic icons live in `/system/media/theme/default/dynamicicons`.  Copy the
  device file before analysing it, local copies can lag behind.
- To observe the pool or objects at runtime, read the target process memory as
  root (`/proc/<pid>/mem`); a small static NDK scanner is enough.
- Strings in the APK are authoritative for user-visible behavior (toasts, log
  messages); Dart symbol names are authoritative for logic.
- jadx is useless for the Flutter launcher (no dex) but remains the right tool
  for any legacy launcher APK and for the module's own Java side.

## Code and Commit Conventions

- Language: code comments and commit messages in English.
- Commits: a single short English line describing the change, matching the
  existing `git log` style. Commit only when asked; never push unless asked.
- This project is GPL-3.0 with no per-file license headers. Do not import
  SPDX/license headers from reference projects; if code is adapted, keep a
  short attribution comment instead of a foreign license identifier.
- Do not add comments to code unless they explain a non-obvious contract
  (for example why a fingerprint is shaped the way it is).
- Settings UI order: unless asked otherwise, a new switch goes last in the card
  that owns it; never insert it in the middle of an existing card.

## Operating Boundaries

- Never write Android system properties, even with already-present values.
- Never write LSPosed's `modules_config.db`. It is read-only input: read switches
  from a pulled copy, and change them through the module UI. Hand-editing it
  bypasses the UI, races the daemon that holds the file open, and has already
  produced a corrupted row (one key's blob stored under another key's name).
- Never modify files under `/data/adb/modules` or install helpers under
  `/system/bin`.
- Keep the static scope minimal; do not add new packages to `scope.list` for a
  feature unless its process genuinely must be hooked.
- A native patch must never be enabled unless its fingerprint and target range
  were both verified; fail closed and look like stock behavior otherwise.
- Keep the Java and native hook families independent: a failure in one must not
  affect the other, and new features should be added to whichever family owns
  the target process.
