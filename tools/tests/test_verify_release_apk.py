"""Regression checks for release publication boundaries; no signing key is used."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import shutil
import struct
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile

SCRIPT = Path(__file__).resolve().parents[1] / "verify-release-apk.py"
SPEC = importlib.util.spec_from_file_location("verify_release_apk", SCRIPT)
VERIFY = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(VERIFY)
REPO = SCRIPT.parent.parent
FINGERPRINT = "a1" * 32
BADGING = "package: name='app.tela' versionCode='1' versionName='0.0.1'\nsdkVersion:'26'\ntargetSdkVersion:'37'\n"
SIGNATURE = ("Verified using v2 scheme (APK Signature Scheme v2): true\n"
             "Verified using v3 scheme (APK Signature Scheme v3): true\n"
             f"Signer #1 certificate SHA-256 digest: {FINGERPRINT}\n")
PACKAGE = {"package": "app.tela", "versionName": "0.0.1", "versionCode": 1}
TEXT_ASSET = "tela-text-helper-v1.jar"
TEXT_SHA256 = "b8f67579e4d8338e38540ef60fbc0ceb58cc008ad7d622440e275b25a024b304"
ARTIFACTS_SOURCE = "app/src/main/java/app/tela/core/adb/HelperArtifacts.kt"
FILE_SPEC_SOURCE = "app/src/main/java/app/tela/core/data/FileHelperSpec.kt"


class VerifyReleaseApkTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="tela-release-check-")
        self.addCleanup(temporary.cleanup)
        self.temp = Path(temporary.name)

    def metadata(self, **element_changes):
        element = {"type": "SINGLE", "filters": [], "versionName": "0.0.1", "versionCode": 1}
        element.update(element_changes)
        path = self.temp / "output-metadata.json"
        path.write_text(json.dumps({"applicationId": "app.tela", "variantName": "release", "artifactType": {"type": "APK"}, "elements": [element], "minSdkVersionForDexing": 26}), encoding="utf-8")
        return path

    def test_badging_checks_identity_version_and_minimum_sdk(self):
        self.assertEqual(PACKAGE, VERIFY.parse_badging(BADGING))
        for candidate in [BADGING.replace("app.tela", "app.other"), BADGING.replace("versionCode='1'", "versionCode='0'"), BADGING.replace("versionCode='1'", "versionCode='2147483648'"), BADGING.replace("0.0.1", "../outside"), BADGING.replace("0.0.1", ""), BADGING.replace("sdkVersion:'26'", "sdkVersion:'25'")]:
            with self.subTest(candidate=candidate), self.assertRaises(VERIFY.VerificationError):
                VERIFY.parse_badging(candidate)

    def test_modern_minimum_sdk_badging_is_accepted(self):
        modern = BADGING.replace("sdkVersion:'26'", "minSdkVersion:'26'")
        self.assertEqual(PACKAGE, VERIFY.parse_badging(modern))
        self.assertEqual(PACKAGE, VERIFY.parse_badging(modern + "sdkVersion:'26'\n"))

    def test_minimum_sdk_aliases_must_not_conflict_or_be_missing(self):
        candidates = [
            BADGING + "minSdkVersion:'25'\n",
            BADGING.replace("sdkVersion:'26'", "minSdkVersion:'26'") + "sdkVersion:'25'\n",
            BADGING + "minSdkVersion:'invalid'\n",
            BADGING.replace("sdkVersion:'26'\n", ""),
        ]
        for candidate in candidates:
            with self.subTest(candidate=candidate), self.assertRaises(VERIFY.VerificationError):
                VERIFY.parse_badging(candidate)

    def test_debuggable_apk_is_rejected(self):
        with self.assertRaisesRegex(VERIFY.VerificationError, "debuggable"):
            VERIFY.parse_badging(BADGING + "application-debuggable\n")

    def test_signature_requires_v2_v3_and_exact_single_public_certificate(self):
        colon_form = ":".join(FINGERPRINT[index:index + 2].upper() for index in range(0, 64, 2))
        self.assertEqual(FINGERPRINT, VERIFY.verify_signature(SIGNATURE, colon_form))
        for candidate, expected in [(SIGNATURE.replace("v3): true", "v3): false"), FINGERPRINT), (SIGNATURE, "b2" * 32), (SIGNATURE + f"Signer #2 certificate SHA-256 digest: {FINGERPRINT}\n", FINGERPRINT)]:
            with self.subTest(output=candidate), self.assertRaises(VERIFY.VerificationError):
                VERIFY.verify_signature(candidate, expected)
        with self.assertRaises(VERIFY.VerificationError):
            VERIFY.fingerprint("not-a-fingerprint")

    def test_release_metadata_rejects_a_stale_signed_version(self):
        VERIFY.verify_metadata(self.metadata(), PACKAGE)
        with self.assertRaisesRegex(VERIFY.VerificationError, "version"):
            VERIFY.verify_metadata(self.metadata(versionCode=2), PACKAGE)
        with self.assertRaisesRegex(VERIFY.VerificationError, "unsplit"):
            VERIFY.verify_metadata(self.metadata(filters=[{"filterType": "ABI", "value": "x86"}]), PACKAGE)

    def test_mapping_normalizes_exception_types_without_exporting_mapping(self):
        mapping = self.temp / "mapping.txt"
        mapping.write_text("dadb.AdbException -> a.b:\n    void privateDetail() -> x\n", encoding="utf-8")
        contract = {"Ldadb/Dadb;": {"open": ["La/b;", "Ljava/lang/Exception;"]}}
        self.assertEqual({"Ldadb/Dadb;": {"open": ["Ldadb/AdbException;", "Ljava/lang/Exception;"]}}, VERIFY.normalize_contract(contract, mapping))

    def source_fixture(self, name="repo", *, omitted_asset=None):
        repo = self.temp / name
        ignore = shutil.ignore_patterns(omitted_asset) if omitted_asset is not None else None
        shutil.copytree(REPO / "app/src/main/assets", repo / "app/src/main/assets", ignore=ignore)
        for relative in [ARTIFACTS_SOURCE, FILE_SPEC_SOURCE]:
            destination = repo / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(REPO / relative, destination)
        return repo

    def change_helper_source(self, repo, old, new, *, relative=ARTIFACTS_SOURCE):
        path = repo / relative
        source = path.read_text(encoding="utf-8")
        self.assertEqual(1, source.count(old), "Fixture mutation must identify one source fragment")
        path.write_text(source.replace(old, new, 1), encoding="utf-8")

    def asset_archive(self, repo, *, changed=None, omitted=None):
        path = self.temp / "assets.apk"
        with zipfile.ZipFile(path, "w") as archive:
            for source in (repo / "app/src/main/assets").rglob("*"):
                if source.is_file():
                    name = source.relative_to(repo / "app/src/main/assets").as_posix()
                    if name != omitted:
                        archive.writestr("assets/" + name, b"different" if name == changed else source.read_bytes())
        return path

    def test_all_real_source_assets_and_five_unique_pins_are_checked(self):
        pins = VERIFY.helper_pins(REPO)
        self.assertEqual({
            "tela-key-helper-v1.jar", "scrcpy-server-v5.0.1.jar",
            "tela-app-helper-v2.jar", "tela-file-helper-v1.jar", TEXT_ASSET,
        }, set(pins))
        self.assertEqual(TEXT_SHA256, pins[TEXT_ASSET])
        archive = self.asset_archive(REPO)
        with zipfile.ZipFile(archive) as opened:
            VERIFY.verify_assets(opened, REPO)
        archive = self.asset_archive(REPO, changed="tela-key-helper-v1.jar")
        with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, "differs"):
            VERIFY.verify_assets(opened, REPO)

    def test_text_helper_must_be_packaged_and_match_source_bytes(self):
        for changed, omitted, message in [
            (None, TEXT_ASSET, "Missing packaged source asset"),
            (TEXT_ASSET, None, "Packaged asset differs from source"),
        ]:
            with self.subTest(changed=changed, omitted=omitted):
                archive = self.asset_archive(REPO, changed=changed, omitted=omitted)
                with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, message):
                    VERIFY.verify_assets(opened, REPO)

    def test_pinned_text_helper_must_exist_in_source_assets(self):
        repo = self.source_fixture(omitted_asset=TEXT_ASSET)
        archive = self.asset_archive(repo)
        with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, "Pinned helper is missing"):
            VERIFY.verify_assets(opened, repo)

    def test_text_pin_tampering_is_rejected_even_when_packaged_bytes_match_source(self):
        repo = self.source_fixture()
        self.change_helper_source(repo, TEXT_SHA256, "0" * 64)
        archive = self.asset_archive(repo)
        with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, "pin mismatch"):
            VERIFY.verify_assets(opened, repo)

    def test_changed_source_and_packaged_text_helper_still_require_the_pinned_hash(self):
        repo = self.source_fixture()
        (repo / "app/src/main/assets" / TEXT_ASSET).write_bytes(b"modified source and packaged text helper")
        archive = self.asset_archive(repo)
        with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, "pin mismatch"):
            VERIFY.verify_assets(opened, repo)

    def test_missing_malformed_or_duplicate_text_literal_is_rejected(self):
        original = (REPO / ARTIFACTS_SOURCE).read_text(encoding="utf-8")
        text_line = next(line for line in original.splitlines(keepends=True) if "val TEXT = ArtifactSpec(" in line)
        changes = [
            (text_line, ""),
            (TEXT_SHA256, "not-a-sha256"),
            (text_line, text_line + text_line),
            ("val TEXT =", "val KEYS ="),
        ]
        for index, (old, new) in enumerate(changes):
            with self.subTest(change=index):
                repo = self.source_fixture(f"repo-{index}")
                self.change_helper_source(repo, old, new)
                with self.assertRaises(VERIFY.VerificationError):
                    VERIFY.helper_pins(repo)

    def test_unknown_literal_and_inline_helpers_are_rejected(self):
        digest = "a" * 64
        additions = [
            f'\nval EXTRA = ArtifactSpec("extra", "extra.jar", "{digest}")\n',
            '\nval EXTRA = ArtifactSpec("extra", "extra.jar", "invalid-hash")\n',
            f'\nval additional = listOf(ArtifactSpec("extra", "extra.jar", "{digest}"))\n',
            '\nval additional = listOf(ArtifactSpec("extra", "extra.jar", "invalid-hash"))\n',
        ]
        for index, addition in enumerate(additions):
            with self.subTest(addition=addition):
                repo = self.source_fixture(f"repo-{index}")
                path = repo / ARTIFACTS_SOURCE
                path.write_text(path.read_text(encoding="utf-8") + addition, encoding="utf-8")
                with self.assertRaises(VERIFY.VerificationError):
                    VERIFY.helper_pins(repo)

    def test_unknown_helper_name_cannot_replace_text(self):
        repo = self.source_fixture()
        self.change_helper_source(repo, "val TEXT =", "val UNKNOWN =")
        with self.assertRaisesRegex(VERIFY.VerificationError, "declarations"):
            VERIFY.helper_pins(repo)

    def test_literal_helpers_cannot_share_an_asset(self):
        repo = self.source_fixture()
        self.change_helper_source(repo, f'"{TEXT_ASSET}"', '"tela-key-helper-v1.jar"')
        with self.assertRaisesRegex(VERIFY.VerificationError, "Duplicate pinned helper asset"):
            VERIFY.helper_pins(repo)

    def test_file_helper_cannot_alias_a_literal_asset(self):
        repo = self.source_fixture()
        self.change_helper_source(repo, '"tela-file-helper-v1.jar"', f'"{TEXT_ASSET}"', relative=FILE_SPEC_SOURCE)
        with self.assertRaisesRegex(VERIFY.VerificationError, "Duplicate pinned helper asset"):
            VERIFY.helper_pins(repo)

    def test_helpers_must_use_leaf_jar_names_on_all_platforms(self):
        for index, name in enumerate(["nested/text.jar", "../text.jar", r"nested\text.jar", "/text.jar", "text.bin"]):
            with self.subTest(name=name):
                repo = self.source_fixture(f"repo-{index}")
                self.change_helper_source(repo, f'"{TEXT_ASSET}"', f'"{name}"')
                with self.assertRaisesRegex(VERIFY.VerificationError, "leaf helper JAR"):
                    VERIFY.helper_pins(repo)

    def test_file_helper_must_keep_its_separate_spec_binding(self):
        repo = self.source_fixture()
        self.change_helper_source(repo, "FileHelperSpec.SHA256", "FileHelperSpec.NAME")
        with self.assertRaisesRegex(VERIFY.VerificationError, "FILES must use"):
            VERIFY.helper_pins(repo)

    def test_duplicate_file_helper_asset_or_hash_constants_are_rejected(self):
        for index, addition in enumerate([
            '\nconst val ASSET = "another-file-helper.jar"\n',
            '\nconst val SHA256 = "' + "0" * 64 + '"\n',
        ]):
            with self.subTest(addition=addition):
                repo = self.source_fixture(f"repo-{index}")
                path = repo / FILE_SPEC_SOURCE
                path.write_text(path.read_text(encoding="utf-8") + addition, encoding="utf-8")
                with self.assertRaisesRegex(VERIFY.VerificationError, "one file-helper asset and SHA-256"):
                    VERIFY.helper_pins(repo)

    def test_missing_licenses_and_changed_source_helper_pins_fail_closed(self):
        archive = self.asset_archive(REPO, omitted="scrcpy-LICENSE.txt")
        with zipfile.ZipFile(archive) as opened, self.assertRaises(VERIFY.VerificationError):
            VERIFY.verify_assets(opened, REPO)
        repo = self.source_fixture()
        (repo / "app/src/main/assets/tela-key-helper-v1.jar").write_bytes(b"modified source and packaged helper")
        archive = self.asset_archive(repo)
        with zipfile.ZipFile(archive) as opened, self.assertRaisesRegex(VERIFY.VerificationError, "pin mismatch"):
            VERIFY.verify_assets(opened, repo)

    @staticmethod
    def basic_entries():
        dex = bytearray(112)
        dex[:8] = b"dex\n035\0"
        struct.pack_into("<I", dex, 40, 0x12345678)
        return [("AndroidManifest.xml", b"manifest"), ("resources.arsc", b"table"), ("classes.dex", bytes(dex))]

    def test_duplicate_zip_members_are_rejected_before_publication(self):
        apk = self.temp / "duplicate.apk"
        with warnings.catch_warnings(), zipfile.ZipFile(apk, "w") as archive:
            warnings.simplefilter("ignore", UserWarning)
            for name, data in self.basic_entries() + [("AndroidManifest.xml", b"other")]:
                archive.writestr(name, data)
        with self.assertRaisesRegex(VERIFY.VerificationError, "duplicate"):
            VERIFY.verify_zip(apk, REPO)

    def test_duplicate_packaged_text_helper_is_rejected_before_asset_validation(self):
        apk = self.temp / "duplicate-text-helper.apk"
        helper = (REPO / "app/src/main/assets" / TEXT_ASSET).read_bytes()
        duplicate_name = "assets/" + TEXT_ASSET
        with warnings.catch_warnings(), zipfile.ZipFile(apk, "w") as archive:
            warnings.simplefilter("ignore", UserWarning)
            for name, data in self.basic_entries() + [(duplicate_name, helper), (duplicate_name, b"tampered duplicate")]:
                archive.writestr(name, data)
        with self.assertRaisesRegex(VERIFY.VerificationError, "duplicate ZIP member"):
            VERIFY.verify_zip(apk, REPO)

    def test_unaligned_stored_entries_are_rejected(self):
        apk = self.temp / "unaligned.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            for name, data in self.basic_entries():
                archive.writestr(name, data)
        with self.assertRaisesRegex(VERIFY.VerificationError, "Unaligned stored"):
            VERIFY.verify_zip(apk, REPO)

    def test_native_libraries_need_16k_zip_alignment_even_when_4_aligned(self):
        apk = self.temp / "native.apk"
        with zipfile.ZipFile(apk, "w") as archive:
            for name, data in self.basic_entries() + [("lib/arm64-v8a/test.so", b"native")]:
                item = zipfile.ZipInfo(name)
                padding = (-(archive.fp.tell() + 30 + len(name.encode("utf-8")) + 4)) % 4
                item.extra = struct.pack("<HH", 0xCAFE, padding) + bytes(padding)
                archive.writestr(item, data)
        with self.assertRaisesRegex(VERIFY.VerificationError, "16 KiB"):
            VERIFY.verify_zip(apk, REPO)

    def test_export_is_only_three_public_files_and_uses_a_metadata_whitelist(self):
        apk = self.temp / "signed.apk"
        apk.write_bytes(b"test public APK bytes")
        output = self.temp / "public"
        metadata = dict(PACKAGE, certificateSha256=FINGERPRINT, mapping="PRIVATE_MAPPING_CONTENT", privatePath="/private/signing")
        with patch.dict(os.environ, {"GITHUB_SHA": "f" * 40}):
            result = VERIFY.export_release(apk, output, metadata, VERIFY.file_identity(apk))
        self.assertEqual({"Tela-0.0.1.apk", "SHA256SUMS", "release.json"}, {path.name for path in output.iterdir()})
        self.assertEqual({"package", "versionName", "versionCode", "bytes", "sha256", "certificateSha256", "sourceCommit"}, set(result))
        self.assertEqual(apk.read_bytes(), (output / "Tela-0.0.1.apk").read_bytes())
        self.assertEqual(result, json.loads((output / "release.json").read_text(encoding="utf-8")))
        self.assertEqual(hashlib.sha256(apk.read_bytes()).hexdigest() + "  Tela-0.0.1.apk\n", (output / "SHA256SUMS").read_text(encoding="utf-8"))
        self.assertNotIn("PRIVATE_MAPPING_CONTENT", (output / "release.json").read_text(encoding="utf-8"))
        with self.assertRaises(VERIFY.VerificationError):
            VERIFY.export_release(apk, output, metadata, VERIFY.file_identity(apk))

    def test_output_directory_must_be_empty_and_existing_files_are_preserved(self):
        output = self.temp / "public"
        output.mkdir()
        marker = output / "existing.txt"
        marker.write_bytes(b"do not replace")
        with self.assertRaises(VERIFY.VerificationError):
            VERIFY.ensure_output_directory(output)
        self.assertEqual(b"do not replace", marker.read_bytes())

    def test_changed_apk_or_invalid_commit_cannot_create_release_outputs(self):
        apk = self.temp / "signed.apk"
        apk.write_bytes(b"before")
        identity = VERIFY.file_identity(apk)
        apk.write_bytes(b"changed")
        output = self.temp / "public"
        metadata = dict(PACKAGE, certificateSha256=FINGERPRINT)
        with self.assertRaisesRegex(VERIFY.VerificationError, "changed"):
            VERIFY.export_release(apk, output, metadata, identity)
        self.assertFalse(output.exists())
        with patch.dict(os.environ, {"GITHUB_SHA": "/not/a/commit"}), self.assertRaisesRegex(VERIFY.VerificationError, "commit"):
            VERIFY.export_release(apk, output, metadata, VERIFY.file_identity(apk))
        self.assertFalse(output.exists())


if __name__ == "__main__":
    unittest.main()
