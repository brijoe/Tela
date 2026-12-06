#!/usr/bin/env python3
"""Verify a Tela release APK and export only its three public release files.

The output directory must be absent or empty. No signing key is read: the
expected certificate fingerprint is public, and apksigner only verifies the APK.
The baseline is an unshrunk Debug APK from the same proxy API. The candidate's
R8 mapping is used privately and is never copied into the public output.
"""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import zipfile


class VerificationError(Exception):
    """A release check failed; nothing may be published from this invocation."""


def require(condition: bool, message: str) -> None:
    if not condition:
        raise VerificationError(message)


def fingerprint(value: str) -> str:
    normalized = re.sub(r"[:\s]", "", value).lower()
    require(re.fullmatch(r"[0-9a-f]{64}", normalized) is not None,
            "Expected a public SHA-256 certificate fingerprint (64 hex digits)")
    return normalized


def run_tool(executable: str, *arguments: str) -> str:
    result = subprocess.run(
        [str(executable), *map(str, arguments)], text=True,
        capture_output=True, check=False, timeout=120,
    )
    require(result.returncode == 0,
            f"{Path(executable).name} failed with exit code {result.returncode}: "
            + (result.stderr.strip() or result.stdout.strip())[:500])
    return result.stdout


def verify_signature(output: str, expected: str) -> str:
    for scheme in ("v2", "v3"):
        require(re.search(r"(?m)^Verified using " + scheme + r" scheme [^\n]*: true\s*$", output) is not None,
                f"APK signature scheme {scheme} was not verified")
    signers = re.findall(r"(?m)^Signer #\d+ certificate SHA-256 digest:\s*([^\r\n]+)$", output)
    require(len(signers) == 1, "Expected exactly one APK signing certificate")
    actual = fingerprint(signers[0])
    require(actual == fingerprint(expected), "APK certificate SHA-256 does not match the expected release signer")
    return actual


def parse_badging(output: str) -> dict:
    package_lines = re.findall(r"(?m)^package:\s*(.+)$", output)
    require(len(package_lines) == 1, "aapt2 did not report exactly one package")
    attributes = dict(re.findall(r"([A-Za-z][A-Za-z0-9_]*)='([^']*)'", package_lines[0]))
    require(attributes.get("name") == "app.tela", "Unexpected APK application ID")
    code = attributes.get("versionCode", "")
    require(re.fullmatch(r"[0-9]+", code) is not None, "Missing or invalid versionCode")
    version_code = int(code)
    require(1 <= version_code <= 2**31 - 1, "versionCode must be a positive Android integer")
    version_name = attributes.get("versionName", "")
    # Android permits arbitrary display names; publishing additionally requires a
    # short numeric-leading name that is safe to use verbatim in an asset name.
    require(1 <= len(version_name) <= 80
            and re.fullmatch(r"[0-9][0-9A-Za-z._+\-]*", version_name) is not None
            and ".." not in version_name and not version_name.endswith("."),
            "versionName must be numeric-leading and safe for a release filename")
    sdk = re.findall(r"(?m)^(?:sdkVersion|minSdkVersion):'([^'\r\n]*)'[ \t]*\r?$", output)
    require(bool(sdk) and all(value == "26" for value in sdk),
            "Tela release APK must consistently report minSdk 26")
    require(re.search(r"(?m)^application-debuggable(?:\s|:|$)", output) is None,
            "Release APK is debuggable")
    return {"package": "app.tela", "versionName": version_name, "versionCode": version_code}


def verify_metadata(path: Path, package: dict) -> None:
    with path.open(encoding="utf-8") as source:
        metadata = json.load(source)
    require(isinstance(metadata, dict), "Release output metadata must be a JSON object")
    require(metadata.get("applicationId") == package["package"]
            and metadata.get("variantName") == "release",
            "Release output metadata has an unexpected package or variant")
    artifact_type = metadata.get("artifactType")
    require(isinstance(artifact_type, dict) and artifact_type.get("type") == "APK", "Expected APK output metadata")
    elements = metadata.get("elements")
    require(isinstance(elements, list) and len(elements) == 1, "Expected one universal release APK in output metadata")
    element = elements[0]
    require(isinstance(element, dict), "Release output element must be a JSON object")
    require(element.get("filters") == [] and element.get("type") == "SINGLE",
            "Expected an unsplit release APK")
    require(type(element.get("versionCode")) is int
            and element["versionCode"] == package["versionCode"]
            and element.get("versionName") == package["versionName"],
            "APK version differs from the current Release output metadata")
    if "minSdkVersionForDexing" in metadata:
        require(metadata["minSdkVersionForDexing"] == 26, "Release metadata minSdk differs from 26")


def helper_pins(repo: Path) -> dict[str, str]:
    artifacts = repo / "app/src/main/java/app/tela/core/adb/HelperArtifacts.kt"
    spec = repo / "app/src/main/java/app/tela/core/data/FileHelperSpec.kt"
    artifact_text = artifacts.read_text(encoding="utf-8")
    declarations = re.findall(r'\bval\s+(\w+)\s*=\s*ArtifactSpec\s*\(', artifact_text)
    expected_literals = {"KEYS", "VIDEO", "APPS", "TEXT"}
    require(len(declarations) == 5 and set(declarations) == expected_literals | {"FILES"},
            "Expected exactly KEYS/VIDEO/APPS/TEXT and FILES helper declarations")
    # Count every construction, not only well-formed pinned literals: otherwise
    # an extra inline helper or a malformed hash could be silently ignored.
    constructors = re.findall(r'\bArtifactSpec\s*\(', artifact_text)
    type_declarations = re.findall(r'\bclass\s+ArtifactSpec\s*\(', artifact_text)
    require(len(type_declarations) == 1 and len(constructors) == len(declarations) + 1,
            "Unexpected inline or extra ArtifactSpec constructor")
    literals = re.findall(
        r'\bval\s+(\w+)\s*=\s*ArtifactSpec\s*\(\s*"[^"\r\n]+"\s*,\s*"([^"\r\n]+)"\s*,\s*"([0-9a-fA-F]{64})"\s*\)',
        artifact_text,
    )
    require(len(literals) == 4 and {name for name, _, _ in literals} == expected_literals,
            "Expected four literal KEYS/VIDEO/APPS/TEXT helper SHA-256 pins")
    require(len({asset for _, asset, _ in literals}) == 4, "Duplicate pinned helper asset")
    files_bindings = re.findall(
        r'\bval\s+FILES\s*=\s*ArtifactSpec\s*\(\s*FileHelperSpec\.NAME\s*,\s*FileHelperSpec\.ASSET\s*,\s*FileHelperSpec\.SHA256\s*\)',
        artifact_text,
    )
    require(len(files_bindings) == 1, "FILES must use the FileHelperSpec name, asset and SHA-256 pin")
    pins = {asset: digest.lower() for _, asset, digest in literals}
    text = spec.read_text(encoding="utf-8")
    assets = re.findall(r'\bconst\s+val\s+ASSET\s*=\s*"([^"\r\n]+)"', text)
    hashes = re.findall(r'\bconst\s+val\s+SHA256\s*=\s*"([0-9a-fA-F]{64})"', text)
    require(len(assets) == len(hashes) == 1, "Expected one file-helper asset and SHA-256 pin")
    require(assets[0] not in pins, "Duplicate pinned helper asset")
    pins[assets[0]] = hashes[0].lower()
    require(len(pins) == 5 and all(Path(name).name == name and "/" not in name and "\\" not in name
                                   and name.endswith(".jar") for name in pins),
            "Expected five distinct leaf helper JAR names")
    return pins


def verify_assets(archive: zipfile.ZipFile, repo: Path) -> None:
    source_root = repo / "app/src/main/assets"
    require(source_root.is_dir() and not source_root.is_symlink()
            and source_root.resolve().is_relative_to(repo.resolve()), "Invalid source asset directory")
    sources = {}
    for path in source_root.rglob("*"):
        require(not path.is_symlink(), "Source assets must not contain symlinks")
        if path.is_file():
            name = path.relative_to(source_root).as_posix()
            sources[name] = path.read_bytes()
    require(bool(sources), "Source assets are empty")
    names = set(archive.namelist())
    for name, expected in sources.items():
        require("assets/" + name in names, f"Missing packaged source asset: {name}")
        require(archive.read("assets/" + name) == expected, f"Packaged asset differs from source: {name}")
    for name in ("scrcpy-LICENSE.txt", "third-party-notices.txt"):
        require(name in sources and bool(sources[name].strip()), f"Missing or empty license asset: {name}")
    for name, expected in helper_pins(repo).items():
        require(name in sources, f"Pinned helper is missing from source assets: {name}")
        require(hashlib.sha256(sources[name]).hexdigest() == expected, f"Helper SHA-256 pin mismatch: {name}")


def verify_zip(apk: Path, repo: Path) -> None:
    with zipfile.ZipFile(apk) as archive, apk.open("rb") as raw:
        entries = archive.infolist()
        names = [entry.filename for entry in entries]
        require(len(names) == len(set(names)), "APK contains duplicate ZIP member names")
        require(archive.testzip() is None, "APK ZIP integrity check failed")
        require({"AndroidManifest.xml", "resources.arsc", "classes.dex"} <= set(names),
                "APK is missing its manifest, resource table or primary DEX")
        require(archive.getinfo("resources.arsc").compress_type == zipfile.ZIP_STORED,
                "Resource table must be stored uncompressed")
        for entry in entries:
            require(not entry.flag_bits & 1, "Encrypted ZIP members are not supported")
            require(not entry.filename.startswith("/") and ".." not in entry.filename.split("/"),
                    "Unexpected ZIP member path")
            if re.fullmatch(r"classes\d*\.dex", entry.filename):
                data = archive.read(entry)
                require(len(data) >= 112 and data[:4] == b"dex\n", "Invalid DEX payload")
                require(struct.unpack_from("<I", data, 40)[0] == 0x12345678, "Unsupported DEX byte order")
            if entry.is_dir():
                continue
            raw.seek(entry.header_offset)
            header = raw.read(30)
            require(len(header) == 30 and header[:4] == b"PK\x03\x04", "Invalid ZIP local header")
            name_length, extra_length = struct.unpack_from("<HH", header, 26)
            offset = entry.header_offset + 30 + name_length + extra_length
            require(offset + entry.compress_size <= apk.stat().st_size, "ZIP member exceeds APK bounds")
            if entry.compress_type == zipfile.ZIP_STORED:
                require(offset % 4 == 0, f"Unaligned stored ZIP member: {entry.filename}")
            if entry.filename.startswith("lib/") and entry.filename.endswith(".so"):
                require(entry.compress_type == zipfile.ZIP_STORED and offset % 16384 == 0,
                        f"Native library is not stored with 16 KiB ZIP alignment: {entry.filename}")
        verify_assets(archive, repo)


def normalize_contract(contract: dict, mapping_path: Path) -> dict:
    needed = {exception for methods in contract.values() for values in methods.values() for exception in values}
    inverse = {}
    with mapping_path.open(encoding="utf-8") as mapping:
        for line in mapping:
            match = re.fullmatch(r"(\S+) -> (\S+):", line.rstrip("\r\n"))
            if match:
                original, renamed = match.groups()
                descriptor = "L" + renamed.replace(".", "/") + ";"
                if descriptor in needed:
                    inverse[descriptor] = "L" + original.replace(".", "/") + ";"
    return {cls: {method: sorted(inverse.get(exc, exc) for exc in values)
                  for method, values in methods.items()} for cls, methods in contract.items()}


def verify_proxy_contract(repo: Path, baseline: Path, apk: Path, mapping: Path) -> None:
    module_path = repo / "tools/check-proxy-throws.py"
    spec = importlib.util.spec_from_file_location("tela_proxy_throws", module_path)
    require(spec is not None and spec.loader is not None, "Cannot load the APK proxy-contract reader")
    reader = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(reader)
    expected = reader.apk_contract(baseline)
    actual = normalize_contract(reader.apk_contract(apk), mapping)
    for contract in (expected, actual):
        require(set(contract) == set(reader.TARGETS), "Missing APK proxy interfaces")
        for cls, names in reader.TARGETS.items():
            require(set(contract[cls]) == set(names), "Missing APK proxy methods")
            require(all(contract[cls][method] for method in names), "Missing proxy checked-exception declarations")
    require(expected == actual, "R8 changed the proxy checked-exception contract")


def file_identity(path: Path) -> tuple:
    stat = path.stat()
    return stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def ensure_output_directory(path: Path) -> None:
    require(not path.is_symlink(), "Output directory must not be a symlink")
    if path.exists():
        require(path.is_dir() and not any(path.iterdir()), "Output directory must be dedicated and empty")


def export_release(apk: Path, out_dir: Path, metadata: dict, identity: tuple) -> dict:
    ensure_output_directory(out_dir)
    require(file_identity(apk) == identity, "APK changed during verification")
    digest = sha256_file(apk)
    require(file_identity(apk) == identity, "APK changed while hashing")
    public = {key: metadata[key] for key in ("package", "versionName", "versionCode", "certificateSha256")}
    public.update(bytes=identity[2], sha256=digest)
    commit = os.environ.get("GITHUB_SHA")
    if commit:
        require(re.fullmatch(r"(?:[0-9a-fA-F]{40}|[0-9a-fA-F]{64})", commit) is not None,
                "GITHUB_SHA is not a valid commit hash")
        public["sourceCommit"] = commit.lower()
    name = f'Tela-{metadata["versionName"]}.apk'
    out_dir.mkdir(parents=True, exist_ok=True)
    copied = hashlib.sha256()
    with apk.open("rb") as source, (out_dir / name).open("xb") as destination:
        for chunk in iter(lambda: source.read(1024 * 1024), b""):
            destination.write(chunk)
            copied.update(chunk)
    require(file_identity(apk) == identity and copied.hexdigest() == digest,
            "APK changed while exporting")
    with (out_dir / "SHA256SUMS").open("x", encoding="utf-8", newline="\n") as destination:
        destination.write(f"{digest}  {name}\n")
    with (out_dir / "release.json").open("x", encoding="utf-8", newline="\n") as destination:
        json.dump(public, destination, indent=2, ensure_ascii=False)
        destination.write("\n")
    return public


def verify_release(args: argparse.Namespace, repo: Path) -> dict:
    ensure_output_directory(args.out_dir)
    require(args.apk.is_file() and args.baseline.is_file() and args.mapping.is_file(),
            "APK, Debug baseline and R8 mapping must all exist")
    require(args.apk.resolve() != args.baseline.resolve(), "Release candidate and Debug baseline must be different files")
    identity = file_identity(args.apk)
    certificate = verify_signature(
        run_tool(args.apksigner, "verify", "--verbose", "--print-certs", str(args.apk)),
        args.expected_certificate_sha256,
    )
    package = parse_badging(run_tool(args.aapt2, "dump", "badging", str(args.apk)))
    metadata = args.metadata or repo / "app/build/outputs/apk/release/output-metadata.json"
    verify_metadata(metadata, package)
    verify_zip(args.apk, repo)
    verify_proxy_contract(repo, args.baseline, args.apk, args.mapping)
    require(file_identity(args.apk) == identity, "APK changed during checks")
    return export_release(args.apk, args.out_dir, dict(package, certificateSha256=certificate), identity)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", required=True, type=Path, help="Unshrunk Debug APK containing the proxy APIs")
    parser.add_argument("--apk", required=True, type=Path, help="Signed Release APK to verify")
    parser.add_argument("--mapping", required=True, type=Path, help="Private R8 mapping for the Release APK")
    parser.add_argument("--apksigner", required=True, help="Path to the apksigner executable")
    parser.add_argument("--aapt2", required=True, help="Path to the aapt2 executable")
    parser.add_argument("--expected-certificate-sha256", required=True, help="Public expected certificate SHA-256 fingerprint")
    parser.add_argument("--out-dir", required=True, type=Path, help="Absent or empty dedicated public-output directory")
    parser.add_argument("--metadata", type=Path, help="Override the repository's Release output-metadata.json path")
    args = parser.parse_args()
    try:
        result = verify_release(args, Path(__file__).resolve().parent.parent)
    except (VerificationError, AssertionError, OSError, ValueError, KeyError, TypeError,
            struct.error, zipfile.BadZipFile, subprocess.SubprocessError, ImportError) as error:
        print(f"Release verification failed: {error}", file=sys.stderr)
        return 1
    print(f'Verified {result["package"]} {result["versionName"]} '
          f'({result["bytes"]} bytes); exported APK, SHA256SUMS and release.json')
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
