"""Preserve the supplied Clinical Emergencies PDF as 12 station originals.

Usage: python scripts/build-tips-emergencies.py /path/to/source.pdf
The reviewed transcription is maintained in assets/toacs-tipsemergencies.json.
The scanned originals are copied without resizing or recompressing their images.
"""
import hashlib
from pathlib import Path
import sys
import fitz

EXPECTED_SHA256 = "c7262002a3088c13fd66e7113f6571f210ce6e0d0612a671f3fb3f8e3c91021b"
STATION_PAGES = [[1], [2], [3], [4, 5], [6, 7], [8], [9], [10], [11], [12], [13], [14]]

source = Path(sys.argv[1])
assert hashlib.sha256(source.read_bytes()).hexdigest() == EXPECTED_SHA256, "Unexpected source PDF"
target = Path("android/app/src/main/assets/tipsemergencies")
target.mkdir(parents=True, exist_ok=True)
with fitz.open(source) as incoming:
    assert len(incoming) == 14
    for number, pages in enumerate(STATION_PAGES, 1):
        output = target / f"station-{number:02d}.pdf"
        with fitz.open() as document:
            for page in pages:
                document.insert_pdf(incoming, from_page=page - 1, to_page=page - 1, links=False, annots=False)
            document.save(output, garbage=4, deflate=True, no_new_id=True)
        with fitz.open(output) as copied:
            assert len(copied) == len(pages)
            for position, page in enumerate(pages):
                original = incoming[page - 1].get_pixmap(matrix=fitz.Matrix(1, 1), annots=False)
                preserved = copied[position].get_pixmap(matrix=fitz.Matrix(1, 1), annots=False)
                assert original.samples == preserved.samples, f"Original page {page} changed"
print("Preserved all 14 original pages in 12 station PDFs; rendered pixel comparisons passed.")
