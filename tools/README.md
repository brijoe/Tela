# TV helper sources / 电视端助手源码

Tela uploads small, checksum-verified DEX JARs only after the user authorizes ADB. These are not TV APK installations. Normal Android app builds use the bundled artifacts; editing helper Java source alone does not update the packaged program.

| Source | Bundled asset | Pinned definition |
| --- | --- | --- |
| `tv-helper/TelaAppHelper.java` | `tela-app-helper-v2.jar` | `core/adb/HelperArtifacts.kt` |
| `tv-helper/TelaKeyHelper.java` | `tela-key-helper-v1.jar` | `core/adb/HelperArtifacts.kt` |
| `tv-helper/TelaFileHelper.java` | `tela-file-helper-v1.jar` | `core/data/FileHelperSpec.kt` |
| [TelaTextHelper.java](tv-helper/TelaTextHelper.java) | [tela-text-helper-v1.jar](../app/src/main/assets/tela-text-helper-v1.jar) | [HelperArtifacts.kt](../app/src/main/java/app/tela/core/adb/HelperArtifacts.kt) |

- App helper: application metadata, launch entries and 256×256 PNG icons; metadata and icon modes are separate. The bundled version is v2; the retired v1 asset has been removed.
- Key helper: a fixed whitelist of remote key codes, no arbitrary command interface.
- File helper: structured JSON and a fixed operation set, with shared-storage/path checks and nonrecursive deletion.
- Text helper: an isolated, one-shot UTF-8/Base64 stdin request, prepared only for an explicitly requested text paste. It writes but never reads/listens to the TV clipboard, checks shell identity/current user/AppOps, then requests KEYCODE_PASTE. It does not install or change an input method; accepted requests do not prove a target field pasted the text. Asset SHA-256: `b8f67579e4d8338e38540ef60fbc0ceb58cc008ad7d622440e275b25a024b304`.

## Rebuild example / 重新构建示例

From the repository root, with JDK and Android SDK tools installed:

```bash
export ANDROID_HOME=/absolute/path/to/android-sdk
mkdir -p tools/tv-helper/build/apps/classes
mkdir -p tools/tv-helper/build/apps/dex
javac -source 8 -target 8 \
  -cp "$ANDROID_HOME/platforms/android-37.1/android.jar" \
  -d tools/tv-helper/build/apps/classes \
  tools/tv-helper/TelaAppHelper.java
jar cf tools/tv-helper/build/apps/classes.jar \
  -C tools/tv-helper/build/apps/classes .
"$ANDROID_HOME/build-tools/36.0.0/d8" --min-api 26 \
  --lib "$ANDROID_HOME/platforms/android-37.1/android.jar" \
  --output tools/tv-helper/build/apps/dex \
  tools/tv-helper/build/apps/classes.jar
jar cf app/src/main/assets/tela-app-helper-v2.jar \
  -C tools/tv-helper/build/apps/dex classes.dex
sha256sum app/src/main/assets/tela-app-helper-v2.jar
```

Update the corresponding SHA-256 pin after inspecting the rebuilt artifact, then run app tests/builds. JAR timestamps can change the hash even when source is unchanged. On platforms without `sha256sum`, use the platform's SHA-256 utility.

修改后需要同时更新已打包 JAR 和对应哈希；构建缓存目录已忽略，不应提交。增加新的电视操作前应保留固定目标、受限路径、明确确认和取消清理边界。

The scrcpy capture helper is a separate upstream artifact; its source URL, hash and license are listed in [THIRD_PARTY.md](../THIRD_PARTY.md). It is not built from these three files.

## Release automation / 发布自动化

See [GitHub Actions release signing](../docs/GITHUB_RELEASE.md) for setup and operation.

- [sign-release.py](sign-release.py) uses step-scoped Secrets and private temporary files to sign the APK; the mapping backup is encrypted separately.
- [verify-release-apk.py](verify-release-apk.py) checks the actual signer, version, archive, helper assets and proxy contract before exporting the three public files.
- [publish-release.py](publish-release.py) verifies the source tag and attachment hashes, refuses unexpected attachments/overwrites, and creates a draft or publishes a prerelease.

Run the isolated publication-boundary tests with `python3 -m unittest discover -s tools/tests -v`; these do not make network requests or read a signing key.

## Release proxy-contract check / Release 代理契约检查

[check-proxy-throws.py](check-proxy-throws.py) reads `dalvik.annotation.Throws` from real APK DEX files. Use an unshrunk baseline and the minified candidate, with the candidate's R8 mapping to normalize renamed exception types:

```bash
python3 tools/check-proxy-throws.py baseline.apk candidate.apk \
  --mapping app/build/outputs/mapping/release/mapping.txt \
  --assert-preserved
```

This standard-library Python check verifies checked-exception declarations on `Dadb.open` and both socket-timeout proxy methods. It rejects the initial size-optimized build that lost those declarations. JVM tests alone do not verify the metadata in a minified Android artifact.

Local device-validation scripts, downloaded catalogs, real file samples and deployment logs are not part of the public repository.
