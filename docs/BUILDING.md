# Building Paddington

Paddington is a normal Android app project built with **Gradle + the Android
Gradle Plugin (AGP)**, with the LSPosed bits added on top. This page documents
how it is structured and how to build and debug it.

## What an LSPosed module needs

At a minimum, a module APK contains:

1. **A Java class that implements `IXposedHookLoadPackage`.** This is the
   entry point LSPosed calls when your module is loaded into a target process.
   For Paddington it is
   [`app/app/src/main/java/com/mschiller890/paddington/Hook.java`](../app/app/src/main/java/com/mschiller890/paddington/Hook.java).
2. **`assets/xposed_init`** — a plain text file listing the fully qualified
   class name of that entry point (one per line):
   ```
   com.mschiller890.paddington.Hook
   ```
3. **Manifest metadata** that tells LSPosed Manager the module exists and what
   it does (`xposedmodule`, `xposeddescription`, `xposedminversion`,
   `xposedscope`). See
   [`app/app/src/main/AndroidManifest.xml`](../app/app/src/main/AndroidManifest.xml).

The module also ships a settings screen (`MainActivity.kt` +
`res/layout/activity_main.xml`, One UI views with ViewBinding) and a
`ContentProvider` that exposes the configured padding to System UI, which runs
as a different UID and cannot read the module's private preferences.

## Project layout

```
paddington/
├── .github/workflows/build.yml    # CI: builds on push/PR, publishes on tags
├── app/                           # the Gradle project
│   ├── build.gradle.kts
│   ├── settings.gradle.kts
│   ├── github.properties          # GitHub Packages token (gitignored, required)
│   ├── gradle/libs.versions.toml  # version catalog (AGP, One UI libraries, ...)
│   └── app/                       # the app module
│       ├── libs/api-82.jar        # XposedBridge API (compileOnly)
│       ├── build.gradle.kts
│       └── src/main/
│           ├── assets/xposed_init
│           ├── AndroidManifest.xml
│           ├── java/com/mschiller890/paddington/
│           │   ├── Hook.java              # LSPosed entry point
│           │   ├── MainActivity.kt        # settings UI (One UI views + ViewBinding)
│           │   └── SettingsProvider.java  # content provider for System UI
│           └── res/                       # One UI layouts + launcher icons
└── paddington.keystore            # signing key (gitignored, generated)
```

## Building

### Prerequisites

- **JDK 21** (`java`, `javac`). The Gradle project is compiled for Java 21.
- **Android SDK** with:
  - Platform **Android 36.1** (`platforms;android-36.1`) — the build uses
    compileSdk 36 with minor API level 1. AGP downloads any missing component
    automatically (`android.builder.sdkDownload=true`), so a bare SDK is fine.
  - Platform-tools (`adb`)

Point the SDK out either via `local.properties` (`sdk.dir=...`) or the
`ANDROID_HOME` environment variable.

### GitHub Packages token (required)

The One UI design library and its `sesl*` dependencies come from GitHub
Packages, which needs a token even for public packages. Before the build can
resolve dependencies, create `app/github.properties` (gitignored):

```properties
ghUsername=your_github_username
ghAccessToken=your_token_with_read_packages_scope
```

A token with the `read:packages` scope (generated at
<https://github.com/settings/tokens/new>) is enough. The build also accepts
`GH_USERNAME` / `GH_ACCESS_TOKEN` environment variables, or `ghUsername` /
`ghAccessToken` in your global `~/.gradle/gradle.properties`. See
`app/settings.gradle.kts`.

### Commands

```powershell
# Debug APK (signed with paddington.keystore, same key as release)
.\app\gradlew.bat :app:assembleDebug

# Release APK
.\app\gradlew.bat :app:assembleRelease

# Override the version for a build
.\app\gradlew.bat :app:assembleRelease -PversionName=1.0 -PversionCode=1
```

Outputs:

- `app/app/build/outputs/apk/debug/app-debug.apk`
- `app/app/build/outputs/apk/release/app-release.apk`

### Versioning

By default `versionCode`/`versionName` come from `defaultConfig` (1 / 1.0).
The CI workflow derives them from the git tag: a tag `v1.2.3` builds
versionName `1.2.3` and versionCode `10203`; otherwise it falls back to
`0.0.<run_number>`. Locally, pass `-PversionName=... -PversionCode=...` to
override.

## The LSPosed-specific Gradle bits

In `app/app/build.gradle.kts`:

- `compileOnly(files("libs/api-82.jar"))` — the XposedBridge API is only
  needed at compile time. It must **not** be packaged into the APK; LSPosed
  provides the classes at runtime in the target process.
- Both `debug` and `release` build types sign with `paddington.keystore`
  (repo root, password `paddington`). This keeps the signature stable so LSPosed
  can update the module in place.

## Continuous integration

[`.github/workflows/build.yml`](../.github/workflows/build.yml):

- runs on **Ubuntu**, sets up JDK 21 + the Android SDK
  (`setup-android`; AGP downloads any missing SDK components during the build),
- passes `GH_USERNAME` / `GH_ACCESS_TOKEN` (from the built-in `GITHUB_TOKEN`)
  to the build so the One UI libraries can be resolved from GitHub Packages,
- restores `paddington.keystore` from the `KEYSTORE_B64` secret (or generates a
  throwaway one),
- runs `:app:assembleRelease`, uploads the APK as an artifact, and on `v*`
  tags publishes a GitHub Release with the APK.

To sign releases reproducibly, add a `KEYSTORE_B64` repo secret containing the
base64 of the `paddington.keystore` file:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("paddington.keystore"))
```

## Installing and enabling

```bash
adb install -r app\app\build\outputs\apk\release\app-release.apk
```

Then in **LSPosed Manager**:

1. Modules → enable **Paddington**.
2. Scope → make sure `System UI` is ticked.
3. Restart System UI (or reboot).

Verify it is actually running from the module log:

```bash
adb logcat | grep -i paddington
```

You should see lines like:

```
Paddington: hooked com.android.systemui.statusbar.phone.IndicatorGardenAlgorithmCenterCutout
Paddington: IndicatorGardenAlgorithmCenterCutout.calculateLeftPadding 44 -> 89 (density=2.8125, padding=16dp)
```

## Troubleshooting

### `resources.arsc` must be stored uncompressed (Android 11+)

This is handled automatically by AGP — `resources.arsc` and the manifest are
stored uncompressed and 4-byte aligned out of the box, so you don't need any
custom zip handling.

### Hooks not firing

If the module loads (`Paddington: loaded, classloader=...`) but your hook never
runs, the target is wrong — virtual dispatch resolves to the subclass override.
See [docs/DEBUGGING.md](docs/DEBUGGING.md).

### Zygote restart kills the LSPosed daemon

On Zygisk setups, restarting zygote can leave the LSPosed companion daemon
dead so no module loads at all. Relaunch it and restart zygote again:

```sh
/data/adb/modules/zygisk_lsposed/daemon
```

## Notes

- **Upgrading AGP / One UI libraries:** bump versions in
  `app/gradle/libs.versions.toml`. The One UI (`oneui-design`, `oneui-icons`)
  and `sesl*` artifacts are pinned to specific versions from GitHub Packages;
  if you bump them, keep AGP and compileSdk in step with what those artifacts
  require.
- **Publishing:** push a `v*` tag; CI builds, signs (if `KEYSTORE_B64` is set)
  and attaches the APK to a GitHub Release. Users install it as a normal APK
  and enable it in LSPosed Manager.
