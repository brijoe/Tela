# Build Tela / 构建说明

[中文 README](../README.md) · [English README](../README.en.md)

## Prerequisites / 环境

- JDK 21 recommended / 建议 JDK 21。
- Android SDK Platform **37.1**, Android Build Tools **36.0.0**, and platform-tools.
- Gradle **9.6.1** is downloaded through the included official wrapper; the distribution checksum is pinned.
- Accept Android SDK licenses through Android Studio or the SDK manager before building.

Configure `ANDROID_HOME` or create an untracked `local.properties`:

```properties
sdk.dir=/absolute/path/to/android-sdk
```

请使用本机实际 SDK 路径，不要把 `local.properties` 提交到 Git。仓库不包含 ADB 身份、手机数据或签名私钥。

## Debug / 调试构建

```bash
./gradlew :app:assembleDebug
```

Output / 产物：`app/build/outputs/apk/debug/app-debug.apk`。

The first build needs network access to Google Maven, Maven Central and Gradle's distribution host. This repository does not replace dependencies with unverified mirrors.

首次构建需要能够访问依赖源。Android Studio 也可直接打开仓库根目录同步。

## Validation / 检查

```bash
./gradlew :app:testDebugUnitTest :app:lintRelease
```

Current tests cover identity reuse, device-bound tasks and cancellation, helper deployment, video framing, layout budgets, APK confirmation/deadlines, file paths/snapshots, cache policy and device-information parsing. Passing JVM tests does not establish compatibility with all Android devices or all TV firmware.

测试覆盖身份复用、目标绑定、取消、部署、视频协议、布局预算、安装确认与时限、文件路径和缓存等；仍需在候选包中验证实际 UI、视频渲染与用户指定 APK 的安装。

## Release / 正式变体

```bash
./gradlew :app:assembleRelease
```

Output / 产物：`app/build/outputs/apk/release/app-release-unsigned.apk`。

Release builds enable R8 code shrinking and optimization with the default Android optimize rules and the narrow application rules in [proguard-rules.pro](../app/proguard-rules.pro). These preserve the `dadb.Dadb` proxy API, its Kotlin `DefaultImpls` bridges, the socket-timeout interface, and the `Exceptions` attribute. Java Proxy requires the declared checked exceptions as well as method names: losing that metadata turns an expected stream-open failure into `UndeclaredThrowableException`, bypassing preview startup retries. Dependency consumer rules continue to protect their own reflection and JNI boundaries. Keep the generated mapping files privately with each shipped build for crash diagnosis.

Release 已开启 R8 代码精简，ADB 动态代理相关接口有独立保留规则。资源压缩未开启，`android.enableResourceOptimizations=false` 仍保留以兼容下述 ARM64 AAPT2 环境；不要把代码精简与资源优化开关混为一谈。电视助手作为独立 assets 原样打包，不参与手机端 R8。体积对比、遗留文件清理和验证边界见 [APK size notes](APK_SIZE.md)。

No production signing key is included or generated automatically. Sign with a key that you own and keep private. Do not publish a debug-key-signed test candidate as a production build. A different signer generally cannot overwrite an existing installation; uninstalling loses private app data and the ADB identity.

仓库没有正式签名配置和私钥，Release 默认未签名。正式发布前请确定签名保管和从测试证书迁移的方案，不能通过把密码写进构建脚本解决。

## ARM64 Linux hosts / ARM64 主机构建

AGP may obtain an x86-64 AAPT2 binary, which cannot run natively on an ARM64 Linux host. A compatible ARM64 AAPT2 can be supplied through a local Gradle option:

```bash
./gradlew :app:assembleDebug \
  -Pandroid.aapt2FromMavenOverride=/absolute/path/to/compatible/aapt2
```

The path belongs in local configuration, not in the shared project. Resource optimizations are currently disabled in the project because an older ARM64 AAPT2 produced a release archive missing resources when that step was enabled. Always verify that a release APK contains `AndroidManifest.xml` and `resources.arsc`, and run signature verification before distribution.

该覆盖参数是实验选项，工具版本不匹配可能造成资源打包问题。当前项目关闭资源优化以兼容已验证的 ARM64 构建环境；不要仅凭 Gradle 返回成功就认为 APK 可安装。

## TV helpers / 电视端助手

Small DEX JARs are intentionally included in `app/src/main/assets` so a normal app build does not need to install tools or compile code on a user's TV. Source for Tela's own helpers is in [tools/tv-helper](../tools/tv-helper/). Regeneration and checksum requirements are documented in [tools/README.md](../tools/README.md).

The scrcpy server is an unmodified upstream release with a pinned hash and included license. See [THIRD_PARTY.md](../THIRD_PARTY.md). Do not regenerate it from Tela's Java helpers or strip its notices.

普通 App 构建直接打包已校验助手；修改助手源码后须重新构建相应 DEX JAR 并更新哈希，不能只修改 Java 源文件。助手由已授权 ADB 会话上传运行，不是静默安装的电视 APK。
