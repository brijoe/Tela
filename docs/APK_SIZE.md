# APK size and unused-file cleanup / 安装包体积与遗留清理

## Result / 结果

Both sizes below refer to the size-optimization and preview-fix test artifacts, with package `app.tela`, version `0.0.1` / versionCode `1`, and the same existing test signer. MB means 1,000,000 bytes. The subsequent file-browser candidate is **3,735,068 bytes (3.74 MB)** with 164 passing tests; see the [file-browser notes](FILE_BROWSER.md) for its hash and acceptance status.

| Build | Bytes | MB |
| --- | ---: | ---: |
| Before code shrinking | 12,246,835 | 12.25 |
| After R8 and reviewed cleanup | 3,681,820 | 3.68 |
| Saved | 8,565,015 | 8.57 |

Reduction: **69.94%**. Compressed DEX entries decreased from 10,156,911 to 1,614,659 bytes, which accounts for most of the reduction. Source cleanup and R8 removal are not counted as two separate savings for the same dead code.

优化后修复测试包：`视控-0.0.1-cast-fix-test-signed.apk`。

最初的 `视控-0.0.1-optimized-test-signed.apk` 已在实机复现投屏回归，不再推荐安装。它保留了代理方法，却丢失 `Exceptions` 元数据，使 `Dadb.open` 的受检异常在 Java Proxy 中被包装为 `UndeclaredThrowableException`，绕过了启动阶段的可重试异常捕获。当前修复包通过 `-keepattributes Exceptions` 恢复契约；技术详情同时展开代理包装的实际异常，并记录内部堆栈。两份包恰好因归档对齐具有相同字节大小，应使用文件名与 SHA-256 区分。

SHA-256:

```text
54930f9b06bbcc8b30991396dccff1aa55a71c4f226e4749531adb007085a2e3
```

This identifies a locally verified test artifact, not a production-signed public release.

## Changes / 改动

Release enables R8 using the default Android optimize configuration and [application keep rules](../app/proguard-rules.pro). The rules preserve the `dadb.Dadb` interface, its Kotlin `DefaultImpls` bridges, and the socket-timeout interface in [AdbSocketClient.java](../app/src/main/java/app/tela/core/adb/AdbSocketClient.java). These APIs are invoked through Java Proxy and method-name reflection; broad package-wide keep rules are unnecessary.

`android.enableResourceOptimizations=false` remains set for the existing ARM64 AAPT2 compatibility issue described in [Building](BUILDING.md). Resource shrinking is not enabled. All previously packaged native ABIs remain available.

## Removed unused content / 已清理内容

- Retired application-helper v1 asset. The current app uses [the v2 helper definition](../app/src/main/java/app/tela/core/adb/HelperArtifacts.kt); active helpers remain byte-for-byte identical.
- The obsolete `H264CastDecoder` / `NalSplitter` implementation and tests specific to that retired parser. The active [ScrcpyVideoReader](../app/src/main/java/app/tela/feature/cast/ScrcpyVideoReader.kt) and [AvcFrameDecoder](../app/src/main/java/app/tela/feature/cast/AvcFrameDecoder.kt) remain in use.
- Unused `NowPlaying` and `SessionUi` models; unused remote-key wrappers/constants, legacy application-name mappings, duplicated video-asset constants and imports. Current TV-reported labels, key dispatch and capture version are retained.
- **53 unused string names** in both English/default and Simplified Chinese resources, plus one unused XML color: **107 resource entries** removed. Each name was reported by Lint and cross-checked for source/XML references; resources used by the manifest, styles and adaptive icons remain.

The existing `CastQuality.AUTO` enum is intentionally retained for previously saved preference compatibility. Test-only deployment labels and generic raw-exec security tests are also retained. Historical design files are outside the APK and are not part of the package-size cleanup.

## Validation / 验证范围

- `:app:assembleRelease`, `:app:testDebugUnitTest` and `:app:lintRelease` passed.
- **133 JVM tests passed**; no failures, errors or skipped tests. Five proxy-failure tests cover the real Dadb double-proxy contract, a missing-declaration negative control, wrapper expansion, retained operation context and timeout declarations.
- [The APK Throws checker](../tools/check-proxy-throws.py) rejects the broken optimized APK and accepts the fixed minified artifact after normalizing exception types with its R8 mapping. It checks `Dadb.open` and both timeout methods, closing the gap left by method-name/count checks.
- Release Lint: **0 errors, 12 warnings, 1 hint**, and **0 UnusedResources findings**. This is not a zero-warning build.
- [Current video-reader tests](../app/src/test/java/app/tela/ScrcpyVideoReaderTest.kt) now cover consecutive session/config/key/delta packets with 1–3 byte short reads, mixed Annex-B prefixes preserved as payload bytes, and all truncated frame-header lengths. The sole-static-frame regression and truncated-payload checks remain.
- Real optimized APK DEX definitions were inspected: the required public Dadb API, public static default bridges and timeout method names/overloads remain present. Extra R8-generated forwarding methods are allowed.
- All four active television-helper SHA-256 pins were checked. Remaining helper/notice/native payloads match the baseline exactly; only the retired helper asset is removed. License assets are retained.
- v2/v3 signatures, signer compatibility, package/version, non-debuggable status, adaptive/monochrome icon references, ZIP integrity, stored-entry alignment and 16 KiB native-library alignment were checked.

JVM tests use the normal test variant; they do not execute the minified Android DEX. Static APK/DEX checks do not establish live TV authorization, MediaCodec/Surface rendering or lifecycle behavior on hardware. TV preview recovery with the fixed APK was confirmed by the tester after installation. A complete start/stop, background/foreground, saved-settings and multi-device regression remains outstanding; rendered video pixels were not independently inspected during the static checks. See [Building](BUILDING.md) for signing and mapping-file handling.
