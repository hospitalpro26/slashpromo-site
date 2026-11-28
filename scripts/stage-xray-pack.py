"""Create a private staging bundle; never mark stations clinically approved."""
import hashlib, json, re, html
from pathlib import Path
from PIL import Image
root=Path(__file__).resolve().parents[1]
review=root/"xray-review"
out=root/"xray-staging"
images=out/"xray"
images.mkdir(parents=True,exist_ok=True)
report=json.loads((review/"review-report.json").read_text())
stations=json.loads((root/"docs/slashview-xray-stations-draft.json").read_text())
assert len(report)==len(stations)==30
assert len({r["stationId"] for r in report})==30
manifest=[]
# Coordinates apply only to the reviewed Wikimedia source at this exact hash.
abdominal_edge_text_sha256 = "3ca32774782fec475335482d7284932b0c0a412d19f0d7070dc1dfaad1339e42"
abdominal_edge_text_boxes = ((0, 180, 165, 1050), (2135, 320, 2285, 585))

def clean(s):
    return html.unescape(re.sub(r"<[^>]*>","",s)).strip()
for station in stations:
    r=next(r for r in report if r["stationId"]==station["id"])
    src=review/r["file"]
    if station["id"].endswith("-013"):
        r=json.loads((review/"prepared/collapse-provenance.json").read_text())
        src=review/"prepared"/r["file"]
    assert hashlib.sha256(src.read_bytes()).hexdigest()==r["sha256"]
    name=station["id"]+".png"
    dst=images/name
    with Image.open(src) as im:
        im.load()
        # Fresh raster removes embedded EXIF and textual metadata, not burned-in identifiers.
        raster=Image.new("RGB",im.size)
        raster.paste(im.convert("RGB"))
        if station["id"] == "SV-TOACS-XR-022":
            if r["sha256"] != abdominal_edge_text_sha256 or im.size != (2285, 2696):
                raise ValueError("Station 022 source changed; review edge-text masks")
            for box in abdominal_edge_text_boxes:
                raster.paste((0, 0, 0), box)
        raster.save(dst,optimize=True)
    author=clean(r["authorHtml"])
    adaptation=r.get("adaptation","Re-encoded PNG; embedded metadata removed; clinical pixels retained.")
    if station["id"].endswith("-013"):
        adaptation+=" Re-encoded PNG without embedded metadata."
    if station["id"] == "SV-TOACS-XR-022":
        adaptation = "Masked burned-in text at the lateral margins; preserved the right-side marker and central field. Re-encoded PNG without embedded metadata."
    credit=f'{author}. {r["license"]}. {r["licenseUrl"]}\nSource: {r["source"]}\n{adaptation}'
    station.update(xrayImage="xray/"+name,xrayCredit=credit,status="draft_pending_clinical_and_privacy_review",findings=["Open the clinical radiograph before revealing the answer. Some source images retain teaching annotations."])
    manifest.append(dict(stationId=station["id"],file="xray/"+name,author=author,license=r["license"],licenseUrl=r["licenseUrl"],source=r["source"],adaptation=adaptation,bytes=dst.stat().st_size,sha256=hashlib.sha256(dst.read_bytes()).hexdigest(),originalSha256=r["sha256"],clinicalReview="pending",privacyReview="pending",licenseReview="pending"))
(out/"toacs-xray.json").write_text(json.dumps(stations,indent=2)+"\n")
(out/"xray-sources.json").write_text(json.dumps(manifest,indent=2)+"\n")
print("Staged 30 offline images and stations; NOT approved for distribution.")
