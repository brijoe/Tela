#!/usr/bin/env python3
"""Publish verified release files without replacing an existing version's assets."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from urllib.parse import quote


def gh(*arguments, payload=None, allow_missing=False):
    result = subprocess.run(["gh", *arguments], input=payload, text=True, capture_output=True)
    if result.returncode:
        if allow_missing and "HTTP 404" in result.stderr:
            return None
        raise RuntimeError("GitHub request failed; inspect the existing release before rerunning")
    return result.stdout


def api(path, payload=None, allow_missing=False):
    arguments = ["api", path]
    if payload is not None:
        arguments += ["--method", "POST", "--input", "-"]
    text = gh(*arguments, payload=None if payload is None else json.dumps(payload), allow_missing=allow_missing)
    return None if text is None else json.loads(text)


def check_asset(repo, tag, remote, path):
    expected = hashlib.sha256(path.read_bytes()).hexdigest()
    if remote.get("size") != path.stat().st_size:
        raise RuntimeError("Existing release asset has different bytes: " + path.name)
    digest = remote.get("digest")
    if digest:
        if digest != "sha256:" + expected:
            raise RuntimeError("Existing release asset digest differs: " + path.name)
    else:
        with tempfile.TemporaryDirectory(prefix="tela-release-read-") as folder:
            gh("release", "download", tag, "--repo", repo, "--pattern", path.name, "--dir", folder)
            downloaded = Path(folder) / path.name
            if not downloaded.is_file() or hashlib.sha256(downloaded.read_bytes()).hexdigest() != expected:
                raise RuntimeError("Existing release asset could not be verified: " + path.name)


def find_release(endpoint, tag):
    # The by-tag REST endpoint returns published releases only. Drafts must be
    # found through the authenticated release list and then addressed by ID.
    published = api(endpoint + "/tags/" + quote(tag, safe=""), allow_missing=True)
    if published is not None:
        return published
    found = []
    for page in range(1, 11):
        batch = api(endpoint + "?per_page=100&page=" + str(page))
        if not isinstance(batch, list):
            raise RuntimeError("Unexpected release-list response")
        found.extend(item for item in batch if item.get("tag_name") == tag)
        if len(found) > 1:
            raise RuntimeError("Multiple releases use the requested tag; inspect them before publishing")
        if len(batch) < 100:
            return found[0] if found else None
    raise RuntimeError("Release lookup exceeded its safe pagination limit")


def verify_tag(repo, tag, commit, required=False):
    reference = api("repos/" + repo + "/git/ref/tags/" + quote(tag, safe=""), allow_missing=True)
    if reference is None:
        if required:
            raise RuntimeError("Published version has no confirmed source tag")
        return
    obj = reference.get("object", {})
    visited = set()
    for _ in range(8):
        sha = obj.get("sha", "")
        if not re.fullmatch(r"[0-9a-f]{40}", sha) or sha in visited:
            raise RuntimeError("Invalid or cyclic release tag")
        visited.add(sha)
        if obj.get("type") == "commit":
            if sha != commit:
                raise RuntimeError("Existing version tag points to a different source commit")
            return
        if obj.get("type") != "tag":
            raise RuntimeError("Release tag does not resolve to a commit")
        obj = api("repos/" + repo + "/git/tags/" + sha).get("object", {})
    raise RuntimeError("Release tag nesting exceeds the allowed depth")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dist", type=Path, required=True)
    parser.add_argument("--repo", required=True)
    parser.add_argument("--tag", required=True)
    parser.add_argument("--commit", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", args.repo):
        raise SystemExit("Invalid repository")
    if not re.fullmatch(r"[0-9a-f]{40}", args.commit):
        raise SystemExit("Release source must be an exact commit SHA")
    if not re.fullmatch(r"v\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?", args.tag):
        raise SystemExit("Unsupported release tag")
    metadata = json.loads((args.dist / "release.json").read_text(encoding="utf-8"))
    version = args.tag[1:]
    if metadata.get("versionName") != version or metadata.get("sourceCommit") != args.commit or metadata.get("package") != "app.tela":
        raise SystemExit("Artifact identity differs from the requested release")
    expected_certificate = (Path(__file__).resolve().parents[1] / "config/release-certificate.sha256").read_text().strip()
    if metadata.get("certificateSha256") != expected_certificate:
        raise SystemExit("Artifact signer differs from the committed certificate fingerprint")
    apk = args.dist / ("Tela-" + version + ".apk")
    checksum = args.dist / "SHA256SUMS"
    if not apk.is_file() or apk.stat().st_size != metadata.get("bytes"):
        raise SystemExit("Missing APK or incorrect byte size")
    digest = hashlib.sha256(apk.read_bytes()).hexdigest()
    if digest != metadata.get("sha256") or checksum.read_text().strip() != digest + "  " + apk.name:
        raise SystemExit("Release checksum mismatch")
    assets = [apk, checksum, args.dist / "release.json"]
    notes = (args.dist / "RELEASE_NOTES.md").read_text(encoding="utf-8").rstrip()
    marker = "<!-- tela-release-source:" + args.commit + " -->"
    body = (notes + "\n\n### 安装包校验\n\n"
            + "- APK SHA-256：`" + digest + "`\n"
            + "- 签名证书 SHA-256：`" + expected_certificate + "`\n\n" + marker + "\n")
    endpoint = "repos/" + args.repo + "/releases"
    verify_tag(args.repo, args.tag, args.commit)
    release = find_release(endpoint, args.tag)
    if release is None:
        # A failed POST may have succeeded remotely. There is no automatic POST
        # retry: a rerun first reads the existing version and verifies its assets.
        release = api(endpoint, {"tag_name": args.tag, "target_commitish": args.commit,
                                 "name": "视控 " + version + " · 公开测试版",
                                 "body": body, "draft": True, "prerelease": True})
    if release.get("target_commitish") != args.commit or marker not in release.get("body", ""):
        raise SystemExit("An existing release belongs to a different source; it will not be changed")
    verify_tag(args.repo, args.tag, args.commit, required=not release.get("draft"))
    remote = {item["name"]: item for item in release.get("assets", [])}
    expected_names = {path.name for path in assets}
    if set(remote) - expected_names:
        raise SystemExit("Unexpected assets exist in the release; inspect the draft before publishing")
    for path in assets:
        if path.name in remote:
            check_asset(args.repo, args.tag, remote[path.name], path)
        elif release.get("draft"):
            gh("release", "upload", args.tag, str(path), "--repo", args.repo)
        else:
            raise SystemExit("A published release is missing an asset; it will not be modified")
    release = api(endpoint + "/" + str(release["id"]))
    remote = {item["name"]: item for item in release.get("assets", [])}
    if set(remote) != expected_names:
        raise SystemExit("Release asset set differs from the three verified public files")
    for path in assets:
        if path.name not in remote:
            raise SystemExit("Release upload is not confirmed; inspect the draft before rerunning")
        check_asset(args.repo, args.tag, remote[path.name], path)
    verify_tag(args.repo, args.tag, args.commit, required=not release.get("draft"))
    if os.environ.get("PUBLISH_RELEASE", "false").lower() == "true" and release.get("draft"):
        # gh uses the Actions token only in this publication job. Signing Secrets
        # are never available here; public release data has already been checked.
        gh("api", endpoint + "/" + str(release["id"]), "--method", "PATCH", "--input", "-",
           payload=json.dumps({"draft": False, "prerelease": True, "make_latest": "false"}))
        release = api(endpoint + "/" + str(release["id"]))
        if release.get("draft"):
            raise SystemExit("Publication is not confirmed")
    verify_tag(args.repo, args.tag, args.commit, required=not release.get("draft"))
    url = release.get("html_url", "")
    if not url.startswith("https://github.com/" + args.repo + "/releases/"):
        raise SystemExit("Unexpected release URL")
    print(url)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as output:
            output.write(("Draft ready: " if release.get("draft") else "Published: ") + url + "\n")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, RuntimeError) as error:
        raise SystemExit(str(error)) from None
