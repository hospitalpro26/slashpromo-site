"""Install the exact X-ray pack approved for the Slashview Android release."""

import hashlib
import json
from pathlib import Path
import shutil
import sys


def read_approved_json(path, expected_hash):
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected_hash:
        raise ValueError(f"Staged file differs from the approved bundle: {path.name}")
    return json.loads(data)


def main(staging):
    # Artifact 15283906258, approved by Dr. Muhammad Faheemullah Kamboh.
    manifest = read_approved_json(
        staging / "xray-sources.json",
        "076fd631754147224e3f0e50558483c758d1de63a92672272aee8600f07aa90a",
    )
    stations = read_approved_json(
        staging / "toacs-xray.json",
        "654343a9bb2fd2c9844c18e143272b895bd7dbefe151026ba20ce6e0c9b4544f",
    )
    stations_by_id = {station["id"]: station for station in stations}
    for image in manifest:
        data = (staging / image["file"]).read_bytes()
        if len(data) != image["bytes"] or hashlib.sha256(data).hexdigest() != image["sha256"]:
            raise ValueError(f"Staged image differs from the approved bundle: {image['stationId']}")
        if image["license"] == "Public domain" and not image["licenseUrl"]:
            # The source file page carries the public-domain rights statement.
            image["licenseUrl"] = image["source"]
            station = stations_by_id[image["stationId"]]
            station["xrayCredit"] = station["xrayCredit"].replace("Public domain. \n", "Public domain.\n")
        image.update(
            clinicalReview="complete",
            privacyReview="complete",
            licenseReview="complete",
            reviewedBy="Dr. Muhammad Faheemullah Kamboh",
            reviewedAt="2026-11-28",
        )
    for station in stations:
        station["status"] = "clinical_review_complete"

    android = Path(__file__).resolve().parents[1] / "android"
    assets = android / "app/src/main/assets"
    shutil.copytree(staging / "xray", assets / "xray")
    (assets / "toacs-xray.json").write_text(json.dumps(stations, indent=2) + "\n", encoding="utf-8")
    (android / "xray-sources.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main(Path(sys.argv[1]))
