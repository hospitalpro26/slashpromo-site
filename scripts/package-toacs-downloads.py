"""Build independently downloadable packs from the validated Android study sources."""
import hashlib
import json
from pathlib import Path
import re
import sys
import runpy

import contextlib
with contextlib.redirect_stdout(sys.stderr):
    runpy.run_path("scripts/test-tb-content.py")
    runpy.run_path("scripts/test-hepatology-content.py")
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

assets = Path("android/app/src/main/assets")
category_source = Path("android/app/src/main/java/com/slashpromo/app/ToacsCategory.java")
catalog_path = Path("android/app/src/main/res/raw/toacs_catalog.json")
output = Path(sys.argv[1])
output.mkdir(parents=True, exist_ok=True)

def sha256(data):
    return hashlib.sha256(data).hexdigest()

revisions = json.loads((assets / "toacs-revisions.json").read_text())
catalog = {}
for category, count in re.findall(r'\("([a-z]+)", "[^"]+", (\d+)\)', category_source.read_text()):
    # Protected packs stay on the authenticated exam service, outside public releases.
    if category in {"tipsendocrinology", "tipshematology",
                    "tipsgastroenterology", "tipsrheumatology",
                    "tipsecg", "tipsmiscellaneous", "tipsinstruments", "tipsfundoscopy",
                    "tipsscan", "tipschest", "tipsspine", "tipshand", "tipsskull"}:
        continue
    station_path = "toacs.json" if category == "mixed" else f"toacs-{category}.json"
    stations_data = (assets / station_path).read_bytes()
    stations = json.loads(stations_data)
    assert len(stations) == int(count), station_path
    if category == "gastroenterology":
        assert len({station["id"] for station in stations}) == len(stations)
        for station in stations:
            management = station["management"]
            assert management["topic"].strip() and management["summary"].strip(), station["id"]
            assert len(management["detail"]) >= 3, station["id"]
            for section in management["detail"]:
                title, body = section.split("\n", 1)
                assert title.strip() and body.strip(), station["id"]
            assert management["references"] and all(
                url.startswith("https://") for url in management["references"]
            ), station["id"]
    if category == "criteria":
        for station in stations:
            options = station["challenge"]
            assert len(options) >= 4, station["id"]
            assert all(isinstance(option["correct"], bool) for option in options), station["id"]
            assert {option["correct"] for option in options} == {True, False}, station["id"]
            texts = {option["text"].strip().casefold() for option in options}
            assert "" not in texts and len(texts) == len(options), station["id"]
    mri = category in {"spinemri", "brainmri"}
    ct = category in {"brainct", "chestct", "hepatobiliaryct", "renalct"}
    image_key = "mriImage" if mri else "ctImage" if ct else "ecgImage" if category == "ecg" else "xrayImage"
    credit_key = "mriCredit" if mri else "ctCredit" if ct else "xrayCredit"

    instrument = category == "instruments"
    if instrument:
        image_key = "instrumentImage"
        credit_key = "instrumentCredit"
    if mri or ct or instrument or category in {"skull", "spine", "hands", "tbradiology"}:
        assert len({s["id"] for s in stations}) == len(stations)
        assert len({s[image_key] for s in stations}) == len(stations)
        for station in stations:
            assert station["status"] == "source_review_complete"
            assert ("https://creativecommons.org/" in station[credit_key]
                    or (instrument and "License: Public domain dedication" in station[credit_key]))
            questions = station["questions"]
            assert len(questions) == (4 if mri or ct or instrument or category == "tbradiology" else 3) and all(q["question"] and q["answer"] for q in questions)
            assert sum(q["marks"] for q in questions) == station["totalMarks"] == 10
    files = {station_path: stations_data}
    if category.startswith("tips"):
        assert len({station["id"] for station in stations}) == len(stations)
        for station in stations:
            assert station["title"].strip() and station["system"].strip() and station["scenario"].strip()
            assert station["questions"] and all(
                question["question"].strip() and question["answer"].strip()
                for question in station["questions"]
            ), station["id"]
            if "scenarioImage" in station:
                path = station["scenarioImage"]
                assert re.fullmatch(rf"{category}/[a-zA-Z0-9_-]+\.(png|jpg|webp)", path), path
                assert station["scenarioImageCaption"].strip()
                files[path] = (assets / path).read_bytes()
            pages = station["originalPages"]
            assert pages and all(isinstance(page, int) and 0 < page <= 10000 for page in pages)
            assert pages == sorted(set(pages)), station["id"]
            path = station["originalPdf"]
            assert re.fullmatch(rf"{category}/[a-zA-Z0-9_-]+\.pdf", path), path
            data = (assets / path).read_bytes()
            assert data.startswith(b"%PDF-") and b"%%EOF" in data[-1024:], path
            files[path] = data
            if "originalIndexPdf" in station:
                index_path = station["originalIndexPdf"]
                assert re.fullmatch(rf"{category}/[a-zA-Z0-9_-]+\.pdf", index_path), index_path
                index_pages = station["originalIndexPages"]
                assert index_pages and index_pages == sorted(set(index_pages))
                assert all(isinstance(page, int) and 0 < page <= 10000 for page in index_pages)
                index_data = (assets / index_path).read_bytes()
                assert index_data.startswith(b"%PDF-") and b"%%EOF" in index_data[-1024:], index_path
                files[index_path] = index_data
            if "clinicalUpdate" in station:
                assert station["clinicalUpdate"].strip() and re.fullmatch(r"\d{4}-\d{2}-\d{2}", station["reviewedDate"])
                assert station["references"] and all(url.startswith("https://") for url in station["references"])
    if mri or ct or instrument or category in {"ecg", "xray", "skull", "spine", "hands", "tbradiology"}:
        for station in stations:
            path = station[image_key]
            assert re.fullmatch(rf"{category}/[\w-]+\.(png|jpg|webp)", path), path
            files[path] = (assets / path).read_bytes()
    assert all(0 < len(data) <= 32 * 1024 * 1024 for data in files.values())
    assert sum(map(len, files.values())) <= 256 * 1024 * 1024
    temporary = output / f"{category}.zip"
    with ZipFile(temporary, "w") as archive:
        for name, data in sorted(files.items()):
            archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    archive_data = temporary.read_bytes()
    digest = sha256(archive_data)
    filename = f"toacs-{category}-{digest}.zip"
    temporary.rename(output / filename)
    catalog[category] = {
        "filename": filename,
        "archiveBytes": len(archive_data),
        "archiveSha256": digest,
        "manifest": {
            "schemaVersion": 1, "category": category, "version": revisions.get(category, 1),
            "stationCount": len(stations),
            "sha256": {name: sha256(data) for name, data in sorted(files.items())},
        },
    }
assert len(catalog) == 61
catalog_json = json.dumps(catalog, sort_keys=True, separators=(",", ":"))
tag = "study-packs-" + sha256(catalog_json.encode())[:24]
catalog_path.parent.mkdir(parents=True, exist_ok=True)
catalog_path.write_text(json.dumps({"tag": tag, "packs": catalog}) + "\n")
(output / "catalog.json").write_bytes(catalog_path.read_bytes())
print(tag)
