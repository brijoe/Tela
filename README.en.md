<img src="docs/images/tela-icon.svg" width="88" height="88" alt="Tela app icon: a dimensional TV and remote in dark blue" />

# Tela · 视控

[简体中文](README.md) · **English**

Tela (视控) is an Android phone remote and management app for compatible Android TVs, built with Kotlin and Jetpack Compose.

**Status:** `0.0.3` (`versionCode = 3`) — a public testing release; compatibility is still being validated.

[0.0.3 release notes](docs/releases/v0.0.3.md) · [GitHub Releases](https://github.com/brijoe/Tela/releases)

The app icon pairs a dimensional TV and remote with the interface's dark blue, violet, and silver palette, with a mint indicator light. Android adaptive icons and an Android 13+ monochrome variant are included. See the [icon design notes](design/README.md) for assets and validation scope.

## Interface

*Earlier layout illustrations with sample data, not 0.0.2 device screenshots. Some controls have changed since these illustrations were drawn.*

<table>
  <tr>
    <td align="center"><b>Live remote</b><br/><a href="docs/images/ui-remote.png"><img src="docs/images/ui-remote.png" width="260" alt="Live remote: UI layout illustration with sample data" /></a></td>
    <td align="center"><b>Apps & favorites</b><br/><a href="docs/images/ui-apps.png"><img src="docs/images/ui-apps.png" width="260" alt="Apps & favorites: UI layout illustration with sample data" /></a></td>
    <td align="center"><b>Devices</b><br/><a href="docs/images/ui-devices.png"><img src="docs/images/ui-devices.png" width="260" alt="Devices: UI layout illustration with sample data" /></a></td>
  </tr>
  <tr>
    <td align="center"><b>TV files</b><br/><a href="docs/images/ui-files.png"><img src="docs/images/ui-files.png" width="260" alt="TV files: UI layout illustration with sample data" /></a></td>
    <td align="center"><b>TV information</b><br/><a href="docs/images/ui-info.png"><img src="docs/images/ui-info.png" width="260" alt="TV information: UI layout illustration with sample data" /></a></td>
    <td align="center"><b>Confirm installation</b><br/><a href="docs/images/ui-install.png"><img src="docs/images/ui-install.png" width="260" alt="Confirm installation: UI layout illustration with sample data" /></a></td>
  </tr>
</table>

Click an image to view it at full resolution.

The app has three main sections: **Remote**, **Apps**, and **Devices**. Live picture preview shares the remote screen; files, TV information, diagnostics, and app settings are accessible from the device hub.

## Features

| Area | What it does |
| --- | --- |
| Visual remote | User-enabled TV picture preview beside icon-only navigation, volume, power, and keyboard controls. Portrait layout adapts to available height; landscape separates picture and controls. |
| Screen preview | H.264 video from the bundled scrcpy capture helper, decoded with Android MediaCodec. Picture only; audio capture is disabled. |
| Text paste | Chinese, English, email and emoji share one paste channel. Focus a paste-enabled TV field first; this replaces the TV clipboard and unconfirmed requests are not automatically retried. |
| Applications | Real application names, launch entries, 256 × 256 icons, search, user/system filters, favorites, and local caching. |
| APK installation | Select a file, inspect its name/package/version/size and target TV, then explicitly confirm. Upload progress and TV installation are separate stages. |
| TV files | Browse shared storage and accessible USB volumes; upload, download, create folders, rename files, and delete files or empty folders with confirmation. |
| TV information | Read available system, CPU, memory, storage, Android output-resolution, and network information. Unavailable fields remain unknown. |
| Diagnostics | Check local-network permission, the selected endpoint, ADB response, and helper preparation without assuming a failed connection means the TV is asleep. |
| Multiple TVs | Saved profiles, aliases, address updates, and per-device favorites and quality preferences; one active control target at a time. |
| Infrared | Offline keys on phones with a compatible IR emitter. The bundled profile currently targets Xiaomi TVs only. |
| Languages | Simplified Chinese, English, or the system app language. |

Returning from the background keeps the current page and uses lightweight health checks. A broken control socket for the same TV is repaired without resetting the logical session, navigating to the connection page, or clearing the application list; failed recovery is reported on the existing page. Cached application icons are reused. The file browser caches recently visited folders and each folder's scroll position per TV, restores cache hits without rereading, and does not poll in the background. First visits, explicit refreshes and affected file operations read as needed. File actions use a bottom sheet, and acknowledged deletion updates the visible list in place. See the [file-browser notes](docs/FILE_BROWSER.md) for limits and acceptance status.

## Connect a TV

1. Put the phone and TV on the same local network.
2. Enable developer options and the TV's USB/network debugging setting, as required by its firmware.
3. Open Tela, select a discovered device or enter its address and classic ADB TCP port.
4. Approve the debugging request **on the TV** if it appears. Choose “Always allow” when appropriate to reuse authorization.
5. Wait for automatic helper preparation; enable the TV picture only when you want to view it.

The default classic ADB port is usually `5555`; firmware may use a different port. Android 17 phones also require Tela's local-network permission.

### What runs on the TV?

After explicit ADB authorization, Tela checks helper hashes and uploads missing or mismatched files to the TV's temporary directory. Application, key, and file helpers perform their respective tasks; the scrcpy capture process starts only when picture preview is enabled. The isolated text helper starts only for an explicit Paste to TV request, writes the requested clipboard text and requests paste, then exits. It does not read the previous clipboard or change the TV input method.

There is **no TV APK to install manually and no Root requirement**, but the TV does execute these authorized temporary programs with shell permissions. Interrupted sessions can leave temporary files behind. This is not a phone-only way to bypass TV authorization.

## Operations stay attached to the selected TV

File transfers, installation, and destructive confirmations capture the target device and connection generation. A running write task blocks switching; cancelling and switching waits for cleanup rather than redirecting the operation to another TV.

Uploads use temporary files before committing their final names. Existing files are not overwritten by default. Downloads check the selected file's metadata before and after transfer. Clear-data and uninstall actions require confirmation; destructive actions are not offered for system applications.

APK upload has a three-minute total limit and TV installation a two-minute wait limit. A timeout or disconnect after installation submission can leave the result **unconfirmed**: Tela does not automatically retry or claim to undo an accepted installation. Application-list refresh does not keep a completed installation stuck in progress.

## Build from source

Recommended environment:

- JDK 21 for the Gradle runtime; application Java compatibility is 17.
- Android SDK Platform **37.1** and Build Tools **36.0.0**.
- The included Gradle **9.6.1** wrapper; AGP **9.4.1** with built-in Kotlin.
- Kotlin Compose plugin **2.4.21**, Compose BOM **2026.12.00**, and AndroidX.

The phone app requires Android 8.0 / API 26 or newer and currently targets API 37.

Create an untracked `local.properties` for your SDK:

```properties
sdk.dir=/path/to/android-sdk
```

Build a debug APK:

```bash
./gradlew :app:assembleDebug
```

Build the release variant:

```bash
./gradlew :app:assembleRelease
```

Release builds enable R8 code shrinking; see the [APK size and cleanup notes](docs/APK_SIZE.md) for measured results and validation limits. Local Gradle output remains unsigned. The [GitHub Actions release workflow](docs/GITHUB_RELEASE.md) signs with the long-term project key stored in repository Secrets and verifies its public certificate fingerprint. Earlier debug/test-signed installations generally cannot be updated in place with this new project signature.

For SDK setup, ARM64 AAPT2 configuration, and rebuilding the bundled helpers, see [Building](docs/BUILDING.md).

## Architecture and checks

```text
Compose screens / ViewModels
    → DeviceManager + DeviceTaskRegistry + repositories
    → TvSession / immutable TvBinding + helper deployment
    → dadb over authorized ADB TCP connections
    → temporary TV helpers / scrcpy capture
```

The project keeps one Android application module, with feature, data, model, and transport responsibilities separated by packages. Device switching and task cancellation are coordinated centrally. See the [architecture notes](docs/ARCHITECTURE.md) for implementation details and remaining trade-offs.

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease
```

Tests cover connection identity, target binding, cancellation and switching gates, helper integrity, APK confirmation/deadlines, video framing, file paths, information parsing, and layout budgets. Passing unit tests or lint does not mean every phone, TV, or UI flow has been tested on hardware.

## Compatibility and current limits

- Currently tested primarily with **MiTV-ANSP0 / Android 9**; broader compatibility requires validation. Helpers use platform APIs that can vary across TV firmware.
- Classic ADB TCP is supported. Six-digit wireless-debugging pairing and an Android TV Remote v2 transport are not implemented.
- Native Samsung Tizen and LG webOS TVs are outside this ADB-based implementation's scope.
- Protected video can be blank; screen preview has no audio and is stopped when the app goes to the background.
- IR availability does not guarantee that the Xiaomi code profile matches every TV model.
- All TV text input uses one clipboard-paste channel: Chinese, English, email and emoji share the same TV helper, with a limit of 1024 UTF-16 units. Pasting replaces the TV clipboard and requires a compatible TV system and paste-enabled field. Focus the TV text field first; unconfirmed requests keep the draft and are not automatically retried. See the [text input notes](docs/TV_TEXT_INPUT.md).
- File management has no recursive deletion, copy/move operations, folder renaming, resumable transfers, or direct APK installation from the file page. Use Apps for APK installation.
- Phone document providers may refuse deletion of a cancelled partial download. File metadata checks do not eliminate races with a malicious process on a compromised TV.
- Android can reclaim the whole app process: live connections and in-memory folder state cannot survive that event, although saved profiles and disk icon caches remain available.

## Privacy and licensing

Tela works over the local network without a required cloud account or relay backend. TV application metadata and icons are cached locally; video capture is user initiated. The ADB identity stays in private app storage. Device-summary copying omits IP/MAC addresses, serial numbers, and debugging credentials.

A project license for Tela's original code has **not yet been declared**. Do not infer a license from the public repository. Bundled third-party components retain their own licenses and notices; see [THIRD_PARTY.md](THIRD_PARTY.md) and the in-app open-source notices. These include [scrcpy](https://github.com/Genymobile/scrcpy), [dadb](https://github.com/mobile-dev-inc/dadb), and Xiaomi IR signal data from [Flipper-IRDB](https://github.com/Lucaslhm/Flipper-IRDB).
