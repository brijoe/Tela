# GitHub Actions release signing / GitHub 自动签名发布

[Release APK](../.github/workflows/release.yml) runs manually on the standard Ubuntu runner from `main`. It builds a Debug baseline and an R8 Release APK, runs Android and publication-helper tests plus Release Lint, signs only after those checks, and verifies the actual package before preparing a GitHub prerelease.

## Signing identity / 签名身份

The public certificate fingerprint is pinned in [release-certificate.sha256](../config/release-certificate.sha256). The private PKCS12 keystore and its password are not repository files.

Repository Settings → Secrets and variables → Actions contains:

| Secret | Purpose |
| --- | --- |
| `TELA_KEYSTORE_BASE64` | Encoded PKCS12 keystore; base64 is encoding, while GitHub Secrets provides protected storage |
| `TELA_KEYSTORE_PASSWORD` | Strong keystore/key password |
| `TELA_KEY_ALIAS` | Signing alias |

Keep an independent private backup of the keystore, password and alias. Secret values cannot be recovered from the GitHub settings UI. Replacing a Secret must reuse the original key; generating a new key changes upgrade identity. Passwords must not be pasted into issues, commits or workflow logs. Only trusted maintainers should have permission to change the release workflow.

The first project-signature release differs from earlier Android Debug test APKs and generally cannot update them in place. The release notes explain the migration/data-loss boundary. Later published versions must retain the same signer and increase Android versionCode.

## Run / 使用

1. Open repository Actions → **Release APK** → **Run workflow** and select `main`.
2. Leave `release_tag` empty to derive it from versionName, or enter the exactly matching tag such as `v0.0.1`.
3. Keep `publish` unchecked for a reviewable draft. Check it only when the verified build should be made public.
4. Review the run, APK, `SHA256SUMS`, `release.json`, source tag/commit and version-specific notes.

Public Release attachments are limited to the signed APK, SHA256SUMS and public release.json. Existing files are verified rather than overwritten. Extra existing assets, a conflicting source tag or uncertain upload/publication results stop the process for inspection. It never automatically retries a mutating GitHub request after an unknown outcome.

## Secrets and permissions / 凭据与权限

Official Actions are pinned to full commit SHAs. The build job has read-only repository access; signing Secrets are available only to its signing step. The separate publication job has contents-write access but no signing Secrets. There are no pull-request triggers, paid larger runners or cross-repository secret exports.

The signing keystore is decoded into a private temporary directory, passed to apksigner without secret command arguments, and removed on exit. The verifier checks the pinned certificate, v2/v3 signatures, package/version, ZIP alignment, helper/license assets and the proxy checked-exception declarations in real DEX.

## Mapping and artifacts / 映射与构建产物

The public build artifact is retained for 3 days. A separate **encrypted** R8 mapping backup is retained for 7 days; plaintext mappings are not uploaded. Download and privately archive the encrypted backup before expiration if long-term crash deobfuscation is needed. It is OpenPGP/AES-256 encrypted using the signing-password Secret; decrypt with GnuPG by entering that password locally, not as a command-line argument.

Standard hosted-runner compute is free for public repositories under GitHub's current billing rules; storage allowances and billing settings still apply. This workflow avoids larger runners, persistent build caches and long artifact retention. See [GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions).
