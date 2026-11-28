"""Prepare station 013 for review only; does not confer clinical approval."""
import hashlib
import json
from pathlib import Path
from PIL import Image
root = Path(__file__).resolve().parents[1]
review = root / "xray-review"
report = json.loads((review / "review-report.json").read_text())
entry = next(x for x in report if x["stationId"] == "SV-TOACS-XR-013")
source = review / entry["file"]
assert hashlib.sha256(source.read_bytes()).hexdigest() == entry["sha256"]
with Image.open(source) as image:
    assert image.size == (2028, 742), "Unexpected figure geometry; review crop manually"
    panel = image.crop((804, 0, 1441, 742))
    target = review / "prepared"
    target.mkdir(exist_ok=True)
    output = target / "SV-TOACS-XR-013.png"
    panel.save(output)
    record = dict(entry, file=output.name, originalSha256=entry["sha256"],
        sha256=hashlib.sha256(output.read_bytes()).hexdigest(), bytes=output.stat().st_size,
        width=panel.width, height=panel.height,
        adaptation="Figure 1 panel B cropped from composite; original teaching arrows retained; no alteration of clinical pixels.",
        status="prepared_pending_clinical_and_privacy_review")
    (target / "collapse-provenance.json").write_text(json.dumps(record, indent=2) + "\n")
print("Prepared clinical PA panel, 637 x 742; review still required.")
