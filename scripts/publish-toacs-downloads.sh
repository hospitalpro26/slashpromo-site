#!/usr/bin/env bash
set -euo pipefail

[[ "$PACK_TAG" =~ ^study-packs-[0-9a-f]{24}$ ]]
if ! gh release view "$PACK_TAG" >/dev/null 2>&1; then
  gh release create "$PACK_TAG" study-packs/*.zip study-packs/catalog.json --target "$GITHUB_SHA" \
    --title "Slashview study downloads" --notes "Individual offline TOACS and clinical specialty packs." \
    --draft --prerelease --latest=false
fi

# Confirm visibility, byte counts and content before advertising the APK.
gh api --paginate --slurp "repos/$GITHUB_REPOSITORY/releases?per_page=100" \
  | jq -e --arg tag "$PACK_TAG" 'map(.[]) | map(select(.tag_name == $tag)) | first' \
  > "$RUNNER_TEMP/study-release.json"
python - "$RUNNER_TEMP/study-release.json" <<'PY'
import hashlib
import json
from pathlib import Path
import sys

release = json.loads(Path(sys.argv[1]).read_text())
assert release["prerelease"]
published = {asset["name"]: asset for asset in release["assets"]}
packs = list(Path("study-packs").glob("*.zip")) + [Path("study-packs/catalog.json")]
catalog = json.loads(Path("study-packs/catalog.json").read_text())
expected = {"catalog.json", *(entry["filename"] for entry in catalog["packs"].values())}
assert {pack.name for pack in packs} == expected, "Local assets differ from the catalog"
assert set(published) == expected, "Uploaded assets differ from the catalog"
for pack in packs:
    asset = published[pack.name]
    assert asset["state"] == "uploaded" and asset["size"] == pack.stat().st_size, pack.name
    assert asset["digest"] == "sha256:" + hashlib.sha256(pack.read_bytes()).hexdigest(), pack.name
PY

if python -c 'import json,sys; sys.exit(not json.load(open(sys.argv[1]))["draft"])' "$RUNNER_TEMP/study-release.json"; then
  release_id="$(jq -r '.id' "$RUNNER_TEMP/study-release.json")"
  gh api --method PATCH "repos/$GITHUB_REPOSITORY/releases/$release_id" \
    -F draft=false -F prerelease=true -f make_latest=false >/dev/null
fi
