#!/usr/bin/env python3
"""Sign an APK using step-scoped GitHub Secrets, with no secret command arguments."""
import argparse
import base64
import os
from pathlib import Path
import shutil
import subprocess
import tempfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--mapping", type=Path)
    parser.add_argument("--mapping-backup", type=Path)
    args = parser.parse_args()
    for name in ("TELA_KEYSTORE_BASE64", "TELA_KEYSTORE_PASSWORD", "TELA_KEY_ALIAS", "RUNNER_TEMP"):
        if not os.environ.get(name):
            raise SystemExit("Missing signing configuration: " + name)
    if not args.apk.is_file() or args.out.exists():
        raise SystemExit("Unsigned APK is missing, or signed output already exists")
    if bool(args.mapping) != bool(args.mapping_backup):
        raise SystemExit("Both mapping and mapping-backup must be supplied together")
    if args.mapping and (not args.mapping.is_file() or args.mapping_backup.exists()):
        raise SystemExit("Mapping input is missing, or encrypted backup already exists")
    runner_temp = Path(os.environ["RUNNER_TEMP"]).resolve(strict=True)
    args.out.parent.mkdir(parents=True, exist_ok=True)
    encoded = os.environ["TELA_KEYSTORE_BASE64"]
    if len(encoded) > 48 * 1024:
        raise SystemExit("Signing Secret exceeds the expected size")
    try:
        decoded = base64.b64decode(encoded, validate=True)
    except ValueError:
        raise SystemExit("Signing keystore Secret is not valid base64") from None
    with tempfile.TemporaryDirectory(prefix="tela-sign-", dir=runner_temp) as name:
        private = Path(name).resolve()
        if private.parent != runner_temp:
            raise SystemExit("Unexpected temporary signing directory")
        private.chmod(0o700)
        key = private / "release.p12"
        with key.open("xb") as output:
            output.write(decoded)
        key.chmod(0o600)
        result = subprocess.run([
            args.apksigner, "sign", "--ks", str(key),
            "--ks-key-alias", os.environ["TELA_KEY_ALIAS"],
            "--ks-pass", "env:TELA_KEYSTORE_PASSWORD",
            "--key-pass", "env:TELA_KEYSTORE_PASSWORD",
            "--v4-signing-enabled", "false", "--out", str(args.out), str(args.apk),
        ], capture_output=True, text=True)
        if result.returncode:
            raise SystemExit("APK signing failed; check the repository signing Secrets")
        if args.mapping:
            if not shutil.which("gpg"):
                raise SystemExit("GnuPG is required for the encrypted mapping backup")
            args.mapping_backup.parent.mkdir(parents=True, exist_ok=True)
            # gpg-agent creates several Unix sockets; long runner/workspace
            # paths can exceed the OS socket-path limit even for valid files.
            with tempfile.TemporaryDirectory(prefix="tela-gpg-") as gpg_name:
                gnupg = Path(gpg_name).resolve()
                if gnupg.parent != Path(tempfile.gettempdir()).resolve():
                    raise SystemExit("Unexpected temporary GnuPG directory")
                gnupg.chmod(0o700)
                try:
                    encrypted = subprocess.run([
                        "gpg", "--homedir", str(gnupg), "--batch", "--no-tty", "--no-symkey-cache",
                        "--symmetric", "--cipher-algo", "AES256", "--pinentry-mode", "loopback",
                        "--passphrase-fd", "0", "--output", str(args.mapping_backup), str(args.mapping),
                    ], input=os.environ["TELA_KEYSTORE_PASSWORD"].encode("utf-8") + b"\n", capture_output=True)
                finally:
                    subprocess.run(["gpgconf", "--homedir", str(gnupg), "--kill", "gpg-agent"], capture_output=True, check=False)
                if encrypted.returncode:
                    raise SystemExit("Encrypted mapping backup failed")
        # TemporaryDirectory removes this checked, isolated directory on exit.
    print("Release APK signed. Private temporary signing files removed.")
    if args.mapping:
        print("R8 mapping backup encrypted; plaintext mapping is not a public artifact.")


if __name__ == "__main__":
    main()
