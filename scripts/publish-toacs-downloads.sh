#!/usr/bin/env bash
set -euo pipefail

[[ "$PACK_TAG" =~ ^study-packs-[0-9a-f]{24}$ ]]
if ! gh release view "$PACK_TAG" >/dev/null 2>&1; then
  gh release create "$PACK_TAG" study-packs/*.zip --target "$GITHUB_SHA" \
    --title "Slashview study downloads" --notes "Individual offline TOACS categories." \
    --prerelease --latest=false
fi

# Confirm visibility, byte counts and content before advertising the APK.
gh api "repos/$GITHUB_REPOSITORY/releases/tags/$PACK_TAG" > "$RUNNER_TEMP/study-release.json"
python - "$RUNNER_TEMP/study-release.json" <<'PY'
import hashlib
import json
from pathlib import Path
import sys

release = json.loads(Path(sys.argv[1]).read_text())
assert not release["draft"] and release["prerelease"]
published = {asset["name"]: asset for asset in release["assets"]}
packs = list(Path("study-packs").glob("*.zip"))
assert len(packs) == 12 and len(published) == len(packs)
for pack in packs:
    asset = published[pack.name]
    assert asset["state"] == "uploaded" and asset["size"] == pack.stat().st_size, pack.name
    assert asset["digest"] == "sha256:" + hashlib.sha256(pack.read_bytes()).hexdigest(), pack.name
PY
