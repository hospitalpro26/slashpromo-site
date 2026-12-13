"""Build the optional Internal Medicine profiles from the reviewed index and pinned NLM snapshots."""
from collections import Counter
import gzip
import hashlib
import json
from pathlib import Path
import re
import sqlite3
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

from medical_reference import Plain, clean, norm

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
OUT = ROOT / "android/dictionary"
META = ROOT / "android/app/src/main/res/raw/medical_dictionary.json"
PINS = {
    "desc.gz": "ccd4d0d33bebfd4c836a59e7dd0c635b1d4e20c4f5a6abc55e2eb0ba4c8716dd",
    "genetics.xml": "28413f680f7cd0233cc4d8590309011f87d42916334ee630215bc06a246746b9",
    "med.zip": "017e6e2049db91b9a3439462ef271c905bf5c24eceac5c3febac2ebf3c07af52",
}


def sha(data):
    return hashlib.sha256(data).hexdigest()


def references(folder):
    for file, digest in PINS.items():
        if sha((folder / file).read_bytes()) != digest:
            raise ValueError("Unexpected snapshot: " + file)
    sources = {}
    with gzip.open(folder / "desc.gz") as fh:
        for _, node in ET.iterparse(fh):
            if node.tag != "DescriptorRecord":
                continue
            key = node.findtext("DescriptorUI")
            sources[key] = (node.findtext("DescriptorName/String"), "",
                            "https://meshb.nlm.nih.gov/record/ui?ui=" + key)
            node.clear()
    with zipfile.ZipFile(folder / "med.zip") as z:
        for node in ET.parse(z.open(z.namelist()[0])).getroot():
            if node.get("language") != "English":
                continue
            parser = Plain()
            parser.feed(node.findtext("full-summary") or "")
            sources["M" + node.get("id")] = (node.get("title"), parser.text(), node.get("url"))
    for node in ET.parse(folder / "genetics.xml").getroot():
        if not node.tag.endswith("}health-condition-summary"):
            continue
        for part in node.findall("{*}text-list/{*}text"):
            if part.findtext("{*}text-role") == "description":
                detail = "\n".join(clean("".join(p.itertext())) for p in part.findall("{*}html/{*}p"))
                sources["G" + node.get("id")] = (node.findtext("{*}name"), detail, node.findtext("{*}ghr-page"))
    return sources


def profiles(sources):
    section = None
    for line in (HERE / "internal-medicine.txt").read_text(encoding="utf-8").splitlines():
        if line.startswith("# "):
            section = line[2:]
            continue
        key, heading, title, aliases, presentation, *extra = line.split("|")
        actual, detail, url = sources[key]
        if actual.strip() != heading or not section or not url.startswith("https://"):
            raise ValueError((key, actual, heading, section))
        if key.startswith("D"):
            detail, = extra
            credit = "Slashview clinical summary · Terminology reference: NLM MeSH 2026"
        else:
            assert not extra
            # Preserve topic prose, localising US-only emergency numbers for international use.
            detail = re.sub(r"\b(?:9-1-1|911)\b", "local emergency services", detail)
            credit = "Source: MedlinePlus, National Library of Medicine"
            credit += " · Genetics" if key.startswith("G") else " · Health topics"
        if len(presentation) < 60 or len(detail) < 140 or not presentation.endswith("."):
            raise ValueError((title, len(presentation), len(detail)))
        synonyms = list(dict.fromkeys(a for a in aliases.split(";") if a and a != title))
        terms = [title, *synonyms, heading]
        names = "|" + "|".join(dict.fromkeys(norm(t) for t in terms)) + "|"
        yield ("IM" + key, title, " · ".join(synonyms),
               presentation, section, detail, credit + " · " + heading + "\n" + url, "",
               norm(title), names, " " + norm(presentation) + " ")


def build(rows, path):
    systems = Counter(r[4] for r in rows)
    if len(rows) != 500 or len(systems) != 13:
        raise ValueError(systems)
    for field in (0, 3, 5, 8):
        if len({r[field] for r in rows}) != len(rows):
            raise ValueError(f"Duplicate values in column {field}")
    with sqlite3.connect(path) as db:
        db.executescript("""
            PRAGMA user_version=1;
            CREATE TABLE entries (id TEXT PRIMARY KEY, title TEXT, aliases TEXT, notes TEXT,
                source TEXT, guide TEXT, credit TEXT, related TEXT);
            CREATE TABLE lookup (id TEXT PRIMARY KEY, title TEXT, term TEXT UNIQUE, names TEXT,
                specialty TEXT, presentation TEXT);
        """)
        db.executemany("INSERT INTO entries VALUES (?,?,?,?,?,?,?,?)", (r[:8] for r in rows))
        db.executemany("INSERT INTO lookup VALUES (?,?,?,?,?,?)",
                       ((r[0], r[1], r[8], r[9], r[4], r[10]) for r in rows))
        assert db.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
    db.close()
    data = path.read_bytes()
    compressed = gzip.compress(data, compresslevel=9, mtime=0)
    name = "internal-" + sha(compressed)[:12] + ".db.gz"
    (OUT / name).write_bytes(compressed)
    meta = dict(key="internal", title="Internal Medicine", count=len(rows), file=name,
                bytes=len(compressed), size=len(data), sha256=sha(data), compressed=sha(compressed),
                specialties=dict(sorted(systems.items())))
    existing = [p for p in json.loads(META.read_text()) if p["key"] != "internal"]
    META.write_text(json.dumps([meta, *existing], indent=2, ensure_ascii=False) + "\n")
    print(meta)


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as temp:
        build(list(profiles(references(Path(sys.argv[1])))), Path(temp) / "internal.db")
