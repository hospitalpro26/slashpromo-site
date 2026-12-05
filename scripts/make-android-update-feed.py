#!/usr/bin/env python3
"""Generate public update metadata from the already signed and verified release APK."""
import hashlib
import json
import re
import sys
from pathlib import Path

tag, version, source, output = sys.argv[1:]
if not re.fullmatch(r"android-[1-9][0-9]{0,9}", tag) or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
    raise ValueError("Invalid Android release identifier")
apk = Path(source)
size = apk.stat().st_size
if apk.name != "slashpromo-release.apk" or not 0 < size <= 150 * 1024 * 1024:
    raise ValueError("Invalid APK release asset")
digest = hashlib.sha256()
with apk.open("rb") as stream:
    for chunk in iter(lambda: stream.read(1024 * 1024), b""):
        digest.update(chunk)
feed = {
    "tag_name": tag, "name": "Slashview " + version, "draft": False, "prerelease": False,
    "body": "Signed Android update. Install over your existing Slashview application.",
    "assets": [{"name": apk.name, "size": size, "state": "uploaded",
                "browser_download_url": "https://github.com/hospitalpro26/slashpromo-site/releases/download/" + tag + "/" + apk.name,
                "digest": "sha256:" + digest.hexdigest()}]
}
Path(output).write_text(json.dumps(feed, indent=2) + "\n", encoding="utf-8")
