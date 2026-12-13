#!/usr/bin/env python3
"""Fetch verified Robolectric 4.14.1 runtimes before running the complete test suite.

Usage: python scripts/prefetch-robolectric.py OUTPUT_DIRECTORY
Pass that directory to Robolectric's robolectric.dependency.dir system property.
The API 35 jar is also needed for resources, alongside the API 28/34 test SDKs.
"""

import argparse
import hashlib
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


BASE_URL = "https://repo.maven.apache.org/maven2/org/robolectric/android-all-instrumented"
MIRROR_URL = "https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all-instrumented"
# SHA512 values checked against Maven Central and the successful local test cache
# on 2026-12-12. A changed remote checksum must never silently replace these pins.
ARTIFACTS = (
    ("9-robolectric-4913185-2-i7",
     "24687b9ea919eb20f5e27e47274f2aa711e98eb332d4769d34044a3b4952a71393831d0a3f61ba726dc8fe220673a76138c11a0716f304999e5b029146fe88eb"),
    ("14-robolectric-10818077-i7",
     "7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455"),
    ("15-robolectric-12650502-i7",
     "87bdd0341838f5f630e1ff412ab29cb2f06e0f8cb7751f14679d11b4ee6084873001f8f6a8581ae6e139fa7c9a654b632412827430f984ebecc3c2588674f7e7"),
)


def digest(path):
    checksum = hashlib.sha512()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            checksum.update(chunk)
    return checksum.hexdigest()


def read_checksum(path):
    parts = path.read_text(encoding="ascii").split()
    value = parts[0].lower() if parts else ""
    if not re.fullmatch(r"[0-9a-f]{128}", value):
        raise ValueError(f"Invalid SHA512 file: {path.name}")
    return value


def download(url, destination, checksum=False):
    try:
        fetch(url, destination, checksum)
        if not destination.is_file():
            raise subprocess.CalledProcessError(22, "curl")
    except subprocess.SubprocessError:
        # Only retry transport failures. A bad checksum still fails the build.
        print("Retrying via Google's Maven Central mirror", flush=True)
        fetch(url.replace(BASE_URL, MIRROR_URL, 1), destination, checksum)


def fetch(url, destination, checksum):
    # Retry transport errors and HTTP errors (including Maven throttling). The
    # subprocess timeout also bounds the whole retry operation, not just a read.
    subprocess.run(
        ["curl", "--fail", "--location", "--silent", "--show-error",
         "--proto", "=https", "--proto-redir", "=https",
         "--retry", "3", "--retry-all-errors", "--retry-delay", "3",
         "--connect-timeout", "15", "--max-time", "30" if checksum else "120",
         "--retry-max-time", "60" if checksum else "240",
         "--output", str(destination), url],
        check=True, timeout=90 if checksum else 300,
    )


def prefetch(output):
    output = Path(output).resolve()
    output.mkdir(parents=True, exist_ok=True)
    for version, expected in ARTIFACTS:
        name = f"android-all-instrumented-{version}.jar"
        target = output / name
        checksum_target = output / (name + ".sha512")
        try:
            valid = (target.is_file() and checksum_target.is_file()
                     and read_checksum(checksum_target) == expected
                     and digest(target) == expected)
        except (OSError, UnicodeError, ValueError):
            valid = False
        if valid:
            print(f"Verified cached {name}", flush=True)
            continue

        print(f"Fetching {name}", flush=True)
        # Stage on the destination filesystem so each final rename is atomic.
        # A failed request or hash check cannot publish a partial runtime jar.
        with tempfile.TemporaryDirectory(prefix=".robolectric-", dir=output) as staging:
            staged = Path(staging) / name
            staged_checksum = Path(staging) / (name + ".sha512")
            url = f"{BASE_URL}/{version}/{name}"
            download(url + ".sha512", staged_checksum, checksum=True)
            if read_checksum(staged_checksum) != expected:
                raise ValueError(f"Maven SHA512 differs from the pinned value: {name}")
            download(url, staged)
            if digest(staged) != expected:
                raise ValueError(f"Downloaded SHA512 differs from the pinned value: {name}")
            os.replace(staged, target)
            os.replace(staged_checksum, checksum_target)
        print(f"Verified downloaded {name}", flush=True)
    print(f"All {len(ARTIFACTS)} Robolectric runtimes verified in {output}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output_directory", type=Path)
    args = parser.parse_args()
    try:
        prefetch(args.output_directory)
    except (OSError, ValueError, subprocess.SubprocessError) as error:
        print(f"Robolectric prefetch failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
