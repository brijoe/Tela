"""Publication regression tests using an in-memory gh client; no network calls."""
import copy
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
from urllib.parse import parse_qs, unquote

SCRIPT = Path(__file__).resolve().parents[1] / "publish-release.py"
SPEC = importlib.util.spec_from_file_location("publish_release", SCRIPT)
PUBLISH = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PUBLISH)
REPO = "brijoe/Tela"
TAG = "v0.0.1"
COMMIT = "a" * 40
OTHER_COMMIT = "b" * 40
CERTIFICATE = (SCRIPT.parent.parent / "config/release-certificate.sha256").read_text(encoding="utf-8").strip()
ENDPOINT = "repos/" + REPO + "/releases"
REF_ENDPOINT = "repos/" + REPO + "/git/ref/tags/" + TAG
_UNSET = object()


class FakeGitHub:
    def __init__(self, files, release=None, tag_commit=_UNSET, annotated=False):
        self.files = files
        self.release = copy.deepcopy(release)
        self.tag_commit = (COMMIT if release and not release.get("draft") else None) if tag_commit is _UNSET else tag_commit
        self.annotated = annotated
        self.tag_sequence = None
        self.tag_reads = 0
        self.calls = []
        self.fail_create = False
        self.release_pages = None

    def __call__(self, *arguments, payload=None, allow_missing=False):
        self.calls.append((arguments, payload))
        if arguments[:2] == ("release", "upload"):
            if "--clobber" in arguments:
                raise AssertionError("Publication must never clobber assets")
            path = Path(arguments[3])
            if any(asset["name"] == path.name for asset in self.release["assets"]):
                raise RuntimeError("Duplicate asset would not be overwritten")
            self.release["assets"].append(self.asset(path))
            return ""
        if arguments[:2] == ("release", "download"):
            name = arguments[arguments.index("--pattern") + 1]
            folder = Path(arguments[arguments.index("--dir") + 1])
            (folder / name).write_bytes(self.files[name].read_bytes())
            return ""
        if arguments[0] != "api":
            raise AssertionError("Unexpected gh command: " + repr(arguments))
        endpoint = unquote(arguments[1])
        method = arguments[arguments.index("--method") + 1] if "--method" in arguments else "GET"
        if endpoint == REF_ENDPOINT:
            self.tag_reads += 1
            current = self.tag_commit
            if self.tag_sequence:
                current = self.tag_sequence[min(self.tag_reads - 1, len(self.tag_sequence) - 1)]
            if current is None:
                if allow_missing:
                    return None
                raise RuntimeError("HTTP 404")
            target = {"type": "tag", "sha": "c" * 40} if self.annotated else {"type": "commit", "sha": current}
            return json.dumps({"ref": "refs/tags/" + TAG, "object": target})
        if endpoint == "repos/" + REPO + "/git/tags/" + "c" * 40:
            return json.dumps({"object": {"type": "commit", "sha": self.tag_commit}})
        if endpoint == ENDPOINT + "/tags/" + TAG:
            # GitHub's by-tag endpoint does not return an unpublished draft,
            # even when the authenticated account can list/read that draft.
            if self.release is None or self.release.get("draft"):
                if allow_missing:
                    return None
                raise RuntimeError("HTTP 404")
            return json.dumps(self.release)
        list_path, _, query = endpoint.partition("?")
        if list_path == ENDPOINT and method == "GET":
            page = int(parse_qs(query).get("page", ["1"])[0])
            if self.release_pages is not None:
                releases = self.release_pages.get(page, [])
            else:
                releases = [self.release] if page == 1 and self.release is not None else []
            return json.dumps(releases)
        if endpoint == ENDPOINT + "/42" and method == "GET":
            if self.release is None:
                if allow_missing:
                    return None
                raise RuntimeError("HTTP 404")
            return json.dumps(self.release)
        if endpoint == ENDPOINT and method == "POST":
            data = json.loads(payload)
            self.release = dict(data, id=42, assets=[], html_url="https://github.com/" + REPO + "/releases/tag/" + TAG)
            if self.fail_create:
                raise RuntimeError("Unknown POST outcome; request must not be repeated automatically")
            return json.dumps(self.release)
        if endpoint == ENDPOINT + "/42" and method == "PATCH":
            self.release.update(json.loads(payload))
            if not self.release.get("draft") and self.tag_commit is None:
                self.tag_commit = self.release["target_commitish"]
            return json.dumps(self.release)
        raise AssertionError("Unexpected gh API request: " + repr(arguments))

    @staticmethod
    def asset(path):
        data = path.read_bytes()
        return {"name": path.name, "size": len(data), "digest": "sha256:" + hashlib.sha256(data).hexdigest()}

    def mutations(self):
        return [(args, data) for args, data in self.calls
                if args[:2] == ("release", "upload") or "POST" in args or "PATCH" in args]

    def creates(self):
        return [args for args, _ in self.calls if args[:2] == ("api", ENDPOINT) and "POST" in args]

    def publishes(self):
        return [args for args, _ in self.calls if "PATCH" in args]


class PublishReleaseTest(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory(prefix="tela-publish-test-")
        self.addCleanup(temporary.cleanup)
        self.dist = Path(temporary.name)
        apk = self.dist / "Tela-0.0.1.apk"
        apk.write_bytes(b"verified public release APK fixture")
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        self.metadata = {"package": "app.tela", "versionName": "0.0.1", "versionCode": 2,
                         "bytes": apk.stat().st_size, "sha256": digest,
                         "certificateSha256": CERTIFICATE, "sourceCommit": COMMIT}
        self.write_metadata()
        (self.dist / "SHA256SUMS").write_text(digest + "  " + apk.name + "\n", encoding="utf-8")
        (self.dist / "RELEASE_NOTES.md").write_text("Public test notes\n", encoding="utf-8")
        self.files = {name: self.dist / name for name in [apk.name, "SHA256SUMS", "release.json"]}

    def write_metadata(self):
        (self.dist / "release.json").write_text(json.dumps(self.metadata), encoding="utf-8")

    def release(self, *, draft=True, complete=True):
        return {"id": 42, "tag_name": TAG, "target_commitish": COMMIT,
                "body": "notes\n<!-- tela-release-source:" + COMMIT + " -->",
                "draft": draft, "prerelease": True,
                "assets": [FakeGitHub.asset(path) for path in self.files.values()] if complete else [],
                "html_url": "https://github.com/" + REPO + "/releases/tag/" + TAG}

    def run_publish(self, github, *, publish=False):
        arguments = [str(SCRIPT), "--dist", str(self.dist), "--repo", REPO,
                     "--tag", TAG, "--commit", COMMIT]
        with patch.object(PUBLISH, "gh", side_effect=github), patch.object(sys, "argv", arguments), patch.dict(os.environ, {"PUBLISH_RELEASE": str(publish).lower(), "GITHUB_STEP_SUMMARY": ""}):
            return PUBLISH.main()

    def test_local_checksum_failure_never_calls_github(self):
        (self.dist / "SHA256SUMS").write_text("incorrect checksum\n", encoding="utf-8")
        github = FakeGitHub(self.files)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github)
        self.assertEqual([], github.calls)

    def test_wrong_signer_fingerprint_never_calls_github(self):
        self.metadata["certificateSha256"] = "0" * 64
        self.write_metadata()
        github = FakeGitHub(self.files)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github)
        self.assertEqual([], github.calls)

    def test_wrong_source_or_version_never_calls_github(self):
        for field, value in [("sourceCommit", OTHER_COMMIT), ("versionName", "0.0.2"), ("package", "app.other")]:
            with self.subTest(field=field):
                previous = self.metadata[field]
                self.metadata[field] = value
                self.write_metadata()
                github = FakeGitHub(self.files)
                with self.assertRaises((SystemExit, RuntimeError)):
                    self.run_publish(github)
                self.assertEqual([], github.calls)
                self.metadata[field] = previous
        self.write_metadata()

    def test_changed_apk_bytes_never_call_github(self):
        self.files["Tela-0.0.1.apk"].write_bytes(b"tampered")
        github = FakeGitHub(self.files)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github)
        self.assertEqual([], github.calls)

    def test_existing_release_from_another_source_is_not_changed(self):
        remote = self.release()
        remote["target_commitish"] = OTHER_COMMIT
        github = FakeGitHub(self.files, remote)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_existing_release_without_source_marker_is_not_changed(self):
        remote = self.release()
        remote["body"] = "no source binding"
        github = FakeGitHub(self.files, remote)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_complete_published_release_is_verified_read_only(self):
        github = FakeGitHub(self.files, self.release(draft=False))
        self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_published_release_missing_an_asset_is_not_modified(self):
        remote = self.release(draft=False)
        remote["assets"].pop()
        github = FakeGitHub(self.files, remote)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_existing_asset_digest_mismatch_never_clobbers(self):
        remote = self.release()
        remote["assets"][0]["digest"] = "sha256:" + "0" * 64
        github = FakeGitHub(self.files, remote)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())
        self.assertFalse(any("--clobber" in args for args, _ in github.calls))

    def test_missing_remote_digest_is_verified_with_read_only_download(self):
        remote = self.release(draft=False)
        for asset in remote["assets"]:
            asset.pop("digest")
        github = FakeGitHub(self.files, remote)
        self.run_publish(github, publish=True)
        self.assertTrue(any(args[:2] == ("release", "download") for args, _ in github.calls))
        self.assertEqual([], github.mutations())

    def test_new_version_creates_a_draft_and_uploads_only_the_three_public_files(self):
        github = FakeGitHub(self.files)
        self.run_publish(github)
        self.assertEqual(1, len(github.creates()))
        uploads = [args for args, _ in github.calls if args[:2] == ("release", "upload")]
        self.assertEqual(set(self.files), {Path(args[3]).name for args in uploads})
        self.assertEqual([], github.publishes())
        self.assertTrue(github.release["draft"])
        self.assertFalse(any("--clobber" in args for args, _ in github.calls))
        upload_positions = [index for index, (args, _) in enumerate(github.calls) if args[:2] == ("release", "upload")]
        confirmation_positions = [index for index, (args, _) in enumerate(github.calls) if args[:2] == ("api", ENDPOINT + "/42") and "PATCH" not in args]
        self.assertTrue(any(index > max(upload_positions) for index in confirmation_positions), "Uploaded draft assets must be confirmed by release ID")

    def test_existing_draft_is_found_by_list_and_reused_without_another_post(self):
        github = FakeGitHub(self.files, self.release())
        self.assertIsNone(github("api", ENDPOINT + "/tags/" + TAG, allow_missing=True))
        self.run_publish(github)
        self.assertEqual([], github.creates())
        self.assertEqual([], github.mutations())
        self.assertTrue(any(args[0] == "api" and args[1].startswith(ENDPOINT + "?per_page=100&page=") for args, _ in github.calls))
        self.assertTrue(any(args[:2] == ("api", ENDPOINT + "/42") for args, _ in github.calls))
        self.assertIsNone(github.tag_commit, "Preparing an unpublished draft must not require an existing tag")

    def test_draft_on_a_later_list_page_is_reused_without_duplicate_creation(self):
        github = FakeGitHub(self.files, self.release())
        unrelated = [{"id": 100 + index, "tag_name": "v9.0." + str(index), "draft": True} for index in range(100)]
        github.release_pages = {1: unrelated, 2: [github.release]}
        self.run_publish(github)
        self.assertEqual([], github.creates())
        self.assertEqual([], github.mutations())
        self.assertTrue(any(args[0] == "api" and "per_page=100&page=2" in args[1] for args, _ in github.calls))

    def test_multiple_listed_drafts_for_one_tag_are_rejected_without_mutation(self):
        github = FakeGitHub(self.files, self.release())
        duplicate = self.release()
        duplicate["id"] = 43
        github.release_pages = {1: [github.release, duplicate]}
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_create_unknown_outcome_is_not_automatically_retried(self):
        github = FakeGitHub(self.files)
        github.fail_create = True
        with self.assertRaises(RuntimeError):
            self.run_publish(github, publish=True)
        self.assertEqual(1, len(github.creates()))
        self.assertFalse(any(args[:2] == ("release", "upload") for args, _ in github.calls))
        self.assertEqual([], github.publishes())
        # An explicit subsequent run must discover that draft instead of POSTing again.
        github.fail_create = False
        self.run_publish(github)
        self.assertEqual(1, len(github.creates()))

    def test_mismatched_existing_tag_is_rejected_before_any_post(self):
        github = FakeGitHub(self.files, tag_commit=OTHER_COMMIT)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_matching_annotated_tag_is_peeled_and_accepted(self):
        github = FakeGitHub(self.files, self.release(draft=False), tag_commit=COMMIT, annotated=True)
        self.run_publish(github, publish=True)
        self.assertTrue(any("/git/tags/" in args[1] for args, _ in github.calls if args[0] == "api"))
        self.assertEqual([], github.mutations())

    def test_mismatched_annotated_tag_is_rejected_before_any_post(self):
        github = FakeGitHub(self.files, tag_commit=OTHER_COMMIT, annotated=True)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_draft_with_unexpected_remote_asset_is_never_published(self):
        remote = self.release()
        remote["assets"].append({"name": "mapping.txt", "size": 20, "digest": "sha256:" + "0" * 64})
        github = FakeGitHub(self.files, remote)
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.mutations())

    def test_tag_changed_during_release_cannot_be_published(self):
        github = FakeGitHub(self.files)
        github.tag_sequence = [None, OTHER_COMMIT]
        with self.assertRaises((SystemExit, RuntimeError)):
            self.run_publish(github, publish=True)
        self.assertEqual([], github.publishes())

    def test_successful_publication_confirms_all_assets_and_source_tag(self):
        github = FakeGitHub(self.files)
        self.run_publish(github, publish=True)
        self.assertEqual(1, len(github.publishes()))
        self.assertFalse(github.release["draft"])
        self.assertEqual(COMMIT, github.tag_commit)
        self.assertEqual(set(self.files), {asset["name"] for asset in github.release["assets"]})


if __name__ == "__main__":
    unittest.main()
