"""Generate navigation/layout metadata from the owner's unchanged Davidson 24 PDF.

The output contains headings and coordinates only, never book paragraphs or images.
Run with the private source PDF and an output JSON path. Requires PyMuPDF and numpy.
"""
import argparse
from collections import Counter, defaultdict
import hashlib
import json
from pathlib import Path
import re
import unicodedata

import fitz
import numpy as np

PDF_SHA256 = "be9776b7ad7a2758e2a86d9dae905bd1d78e35865dee3dd530bad8b8e3a864f1"
FIRST, LAST, OFFSET = 648, 701, 51
GLYPHS = {"e01c": " ", "e01d": "fl", "e01e": "fi", "e01f": "fi", "e046": "•", "e047": "•"}
GROUP_TITLES = [
    ("clinical-examination", "Clinical examination in endocrine disease"),
    ("overview", "An overview of endocrinology"),
    ("thyroid", "The thyroid gland"),
    ("reproductive", "The reproductive system"),
    ("parathyroid", "The parathyroid glands"),
    ("adrenal", "The adrenal glands"),
    ("endocrine-pancreas", "The endocrine pancreas and gastrointestinal tract"),
    ("pituitary", "The hypothalamus and the pituitary gland"),
    ("multiple-glands", "Disorders affecting multiple endocrine glands"),
]
# Source captions containing boxed panel letters are split into several PDF text
# blocks. These visually checked bounds include every panel and caption line.
FIGURE_BOUNDS = {
    "7": [55.5, 251.4, 306.5, 494],
    "8": [307, 39, 558, 373],
    "10": [47, 618.8, 308, 735.4],
    "18": [47, 597.8, 558, 745],
    "24": [47, 39, 298, 397],
    "27": [47, 39, 558, 206.1],
    "28": [47, 210, 298, 608.5],
    "30": [315.5, 39, 566.5, 350],
    "31": [47, 39, 558, 413.6],
    "32": [55.5, 39, 306.5, 468],
}


def readable(text):
    for char, replacement in GLYPHS.items():
        text = text.replace(chr(int(char, 16)), replacement)
    return text.strip()


def fold(text):
    return " ".join(re.findall(r"[^\W_]+", unicodedata.normalize("NFKC", readable(text)).casefold()))


def slug(text):
    return "-".join(re.findall(r"[a-z0-9]+", unicodedata.normalize("NFKD", readable(text)).lower()))


def rect(values):
    return fitz.Rect(values)


def intersects(a, b):
    return not (a[2] <= b[0] or a[0] >= b[2] or a[3] <= b[1] or a[1] >= b[3])


def source_blocks(page):
    result = []
    for block in page.get_text("dict")["blocks"]:
        if block["type"] != 0 or block["bbox"][1] < 30 or block["bbox"][0] > 570:
            continue
        runs = []
        for line in block["lines"]:
            style = "inline" if line["spans"][0]["font"].endswith("f1060") else "heading" if is_heading(line) else "body"
            if not runs or (style != runs[-1][0] and not (style == "body" and runs[-1][0] == "inline")):
                runs.append((style, []))
            runs[-1][1].append(line)
        for style, run in runs:
            spans = [s for line in run for s in line["spans"]]
            lines = ["".join(s["text"] for s in line["spans"]) for line in run]
            bounds = fitz.Rect(run[0]["bbox"])
            for line in run[1:]:
                bounds |= fitz.Rect(line["bbox"])
            fonts = Counter()
            for s in spans:
                fonts[s["font"].split("_")[-1]] += len(s["text"])
            record = {"box": list(bounds), "text": "\n".join(lines), "fonts": fonts, "spans": spans,
                      "body": fonts["f1029"] > 0 and fonts["f1029"] >= sum(fonts.values()) * .35}
            if style == "inline":
                record["headingTitle"] = readable(run[0]["spans"][0]["text"])
            result.append(record)
    return result


def table_box(page, block):
    """Find the printed table's coloured band and continuous outside border."""
    pix = page.get_pixmap(matrix=fitz.Matrix(2, 2))
    rgb = np.frombuffer(pix.samples, dtype=np.uint8).reshape(pix.height, pix.width, pix.n)[:, :, :3]
    y0 = block["box"][1]
    candidates = []
    for y in np.arange(y0 - 6, y0 + 2, .5):
        row = rgb[round(y * 2)].astype(int)
        blue = (row.max(axis=1) - row.min(axis=1) > 20) & (row.min(axis=1) < 230)
        positions = np.where(blue)[0]
        for run in np.split(positions, np.where(np.diff(positions) > 1)[0] + 1):
            if len(run) > 250 and run[0] / 2 - 12 <= block["box"][0] <= run[-1] / 2:
                candidates.append((len(run), run[0] / 2, run[-1] / 2))
    if not candidates:
        raise ValueError("Cannot locate table header: " + readable(block["text"]))
    _, blue_left, blue_right = max(candidates)
    nominal_left, nominal_right = blue_left - 24, blue_right + 1
    bottom_candidates = []
    for nominal in (nominal_left, nominal_right):
        for x in np.arange(nominal - 2, nominal + 2.1, .5):
            xpx = round(x * 2)
            shade = np.min(rgb[:, xpx - 1:xpx + 2, :], axis=(1, 2))
            white = shade > 245
            start = round((block["box"][3] + 6) * 2)
            for end in range(start, min(len(white) - 10, 1510)):
                if all(white[end:end + 10]):
                    bottom_candidates.append(end / 2)
                    break
    if not bottom_candidates:
        raise ValueError("Cannot locate table bottom")
    bottom = max(bottom_candidates)
    return [nominal_left - 2, y0 - 9, nominal_right + 2, bottom + 1]


def page_visuals(page, printed, blocks):
    visuals = []
    for b in blocks:
        match = re.match(r"20\.(\d+)\s+", readable(b["text"]))
        if match and any(s["font"].endswith("f1031") and 8.8 < s["size"] < 9.2 for s in b["spans"]):
            bounds = table_box(page, b)
            edge = 48 if printed % 2 == 0 else 56.5
            # The icon can share the coloured band; the publisher's column grid
            # gives the outer border independently of that icon's colours.
            bounds[0] = edge - 2 if b["box"][0] < 200 else edge + 258
            bounds[2] = edge + (511 if bounds[2] > 400 else 251)
            visuals.append({"key": "box-20." + match[1], "page": printed,
                            "box": bounds, "title": readable(b["text"]).replace("\n", " ")})
    captions = []
    for b in blocks:
        match = re.match(r"Fig\.\s*20\.(\d+)\s+", readable(b["text"]))
        if match:
            captions.append((b, match[1]))
    for b, number in sorted(captions, key=lambda x: x[0]["box"][1]):
        x0, cy, x1, bottom = b["box"]
        left = 48 if printed % 2 == 0 else 56.5
        if x0 < 120 and x1 > 310:
            bounds = [left - 1, 39, left + 510, bottom + 3]
        elif x0 < 120:
            bounds = [left - 1, 39, left + 250, bottom + 3]
        else:
            bounds = [left + 259, 39, left + 510, bottom + 3]
        earlier = [v["box"][3] for v in visuals if v["box"][3] < cy and
                   v["box"][0] < bounds[2] and v["box"][2] > bounds[0]]
        for prior in blocks:
            r = prior["box"]
            if prior["body"] and r[3] < cy and r[0] < bounds[2] and r[2] > bounds[0] and not any(intersects(r, v["box"]) for v in visuals):
                earlier.append(r[3])
        bounds[1] = max([39] + [y + 2 for y in earlier])
        bounds = FIGURE_BOUNDS.get(number, bounds)
        visuals.append({"key": "figure-20." + number, "page": printed, "box": bounds,
                        "title": "Figure 20." + number})
    return visuals


def is_heading(block):
    return bool(block.get("headingTitle")) or any((s["font"].endswith("f1031") and s["size"] >= 10.9) or
               (s["font"].endswith("f1045") and s["size"] >= 9.9) or
               (s["font"].endswith("f1051") and s["size"] >= 8.8) for s in block["spans"])


def region(page, box, kind=0, pad=0):
    x0, y0, x1, y1 = box
    return [page, round(max(0, x0 - pad), 2), round(max(30, y0 - pad), 2),
            round(min(570, x1 + pad), 2), round(min(755, y1 + pad), 2), kind]


def flow_key(record):
    box = record["box"]
    return record["page"], (1 if box[0] >= 307 else 0), box[1], box[0]


def build_catalog(doc, pages, visuals):
    toc = doc.get_toc()
    primary = set()
    context = ""
    in_chapter = False
    for level, title, page in toc:
        if level == 2:
            in_chapter = title == "20 Endocrinology"
        if not in_chapter:
            continue
        if level == 4:
            context = title
            if title != "Multiple Choice Questions":
                primary.add(fold(title))
        elif level == 5 and context.startswith("Presenting problems"):
            primary.add(fold(title))
    primary.add(fold("Further information"))
    group_titles = {fold(title): key for key, title in GROUP_TITLES}
    flows = []
    for page, blocks in pages.items():
        page_visual = [v for v in visuals if v["page"] == page]
        for b in blocks:
            if page in (648, 649) and (page == 649 or b["box"][1] > 110):
                continue
            if page == 701 and b["box"][0] > 307 and b["box"][1] >= 386:
                continue
            if any(intersects(b["box"], v["box"]) for v in page_visual):
                continue
            heading = is_heading(b)
            if b["body"] or heading:
                flows.append({**b, "page": page, "heading": heading})
    # The chapter's unheaded introduction precedes the 'overview' band on p650.
    flows.append({"page": 650, "box": [48, 39, 48, 39], "text": "Introduction to endocrinology", "heading": True, "synthetic": True})
    flows.sort(key=flow_key)
    topics, group, current, section = [], "clinical-examination", None, None
    context = ""
    counter = Counter()

    def start_topic(title, page, intro=False):
        nonlocal current, section
        key = group + "-" + slug(title)
        counter[key] += 1
        if counter[key] > 1:
            key += "-" + str(counter[key])
        current = {"id": key, "group": group, "title": title,
                   "context": context, "start": page, "first": page, "last": page,
                   "sections": [], "_intro": intro, "_body": 0}
        topics.append(current)
        section = {"id": "overview", "title": "Overview", "regions": [], "_records": []}
        current["sections"].append(section)

    for record in flows:
        title = re.sub(r"\s+", " ", readable(record.get("headingTitle", record["text"])))
        normalized = fold(title)
        if record.get("synthetic"):
            group, context = "overview", ""
            start_topic(title, record["page"])
            continue
        if record["heading"] and normalized in group_titles:
            new_group = group_titles[normalized]
            if new_group == group and group == "overview":
                continue
            group, context = new_group, ""
            start_topic(title if group == "clinical-examination" else "Introduction", record["page"], True)
        elif record["heading"] and normalized in primary and max(s["size"] for s in record["spans"]) >= 10.9:
            if title.startswith("Presenting problems"):
                context = title
            elif "Functional anatomy" in title or (current and current["context"] and record["spans"][0]["size"] > 11.5):
                context = ""
            start_topic(title, record["page"])
        elif record["heading"]:
            if current is None:
                raise ValueError("Section without topic: " + title)
            used = {s["id"] for s in current["sections"]}
            key = slug(title)
            base, n = key, 2
            while key in used:
                key, n = base + "-" + str(n), n + 1
            section = {"id": key, "title": title, "regions": [], "_records": []}
            current["sections"].append(section)
        if current is None:
            raise ValueError("Source paragraph precedes the chapter")
        section["_records"].append(record)
        section["regions"].append(region(record["page"], record["box"], pad=.7))
        current["_body"] += int(record["body"])
    topics = [t for t in topics if t["_body"] or t["group"] == "clinical-examination"]
    clinical = next(t for t in topics if t["group"] == "clinical-examination")
    clinical["sections"].append({"id": "examination-guide", "title": "Clinical examination guide", "regions": [
        [648, 46, 111, 559, 751, 1], [649, 54, 39, 568, 751, 1]], "_records": []})
    topics.append({"id": "multiple-glands-further-information", "group": "multiple-glands", "title": "Further information",
                   "context": "", "start": 701, "first": 701, "last": 701, "sections": [
                       {"id": "references", "title": "Further information", "regions": [[701, 315, 385, 568, 750, 0]], "_records": []}], "_body": 1})
    visual_by_key = {v["key"]: v for v in visuals}
    assigned = defaultdict(list)
    for topic in topics:
        source_pages = [r[0] for s in topic["sections"] for r in s["regions"]]
        first, last = min(source_pages), max(source_pages)
        seen = set()
        for section in topic["sections"]:
            if not section["_records"]:
                continue
            ordered = []
            for record, r in zip(section["_records"], section["regions"]):
                ordered.append(r)
                text = readable(record["text"]).replace("\n", " ")
                refs = re.findall(r"\b(Box(?:es)?|Fig(?:ure)?s?\.?)\s*20\.(\d+)", text)
                for kind, number in refs:
                    key = ("box-" if kind.startswith("Box") else "figure-") + "20." + number
                    visual = visual_by_key.get(key)
                    if visual is None or key in seen or not first - 2 <= visual["page"] <= last + 3:
                        continue
                    ordered.append(region(visual["page"], visual["box"], 1))
                    assigned[key].append((topic["id"], section["id"]))
                    seen.add(key)
            section["regions"] = ordered
    for key, topic_id, section_id in [("figure-20.15", "reproductive-functional-anatomy-physiology-and-investigations", "the-female")]:
        if key not in assigned:
            target = next(s for t in topics if t["id"] == topic_id for s in t["sections"] if s["id"] == section_id)
            visual = visual_by_key[key]
            target["regions"].append(region(visual["page"], visual["box"], 1))
            assigned[key].append((topic_id, section_id))
    unassigned = [v for v in visuals if v["key"] not in assigned]
    # Kept in the private audit report until every resource has a verified owner.
    groups = []
    for key, title in GROUP_TITLES:
        children = [t for t in topics if t["group"] == key]
        if not children:
            raise ValueError("Empty group " + key)
        for topic in children:
            refs = [r[0] for s in topic["sections"] for r in s["regions"]]
            topic["first"], topic["last"] = min(refs), max(refs)
        groups.append({"id": key, "title": title, "start": min(t["start"] for t in children), "first": min(t["first"] for t in children),
                       "last": max(t["last"] for t in children), "topics": [t["id"] for t in children]})
    audit = {"unassignedVisuals": unassigned, "visualOwners": dict(assigned), "bodyBlocks": sum(t["_body"] for t in topics),
             "topics": [{"id": t["id"], "title": t["title"], "first": t["first"], "last": t["last"],
                         "sections": [s["title"] for s in t["sections"]]} for t in topics]}
    for topic in topics:
        topic.pop("_body", None)
        topic.pop("_intro", None)
        for section in topic["sections"]:
            section.pop("_records", None)
    return {"version": 1, "chapter": 20, "title": "Endocrinology", "first": FIRST, "last": LAST,
            "pdfSha256": PDF_SHA256, "glyphs": GLYPHS, "groups": groups, "topics": topics}, audit


def validate_catalog(doc, pages, visuals, catalog, audit):
    """Fail closed on missing prose, leaked body text in titles or invalid spans."""
    expected_visuals = {"box-20." + str(n) for n in range(1, 63)} | {"figure-20." + str(n) for n in range(1, 33)}
    if {v["key"] for v in visuals} != expected_visuals or audit["unassignedVisuals"]:
        raise ValueError("Every numbered box and figure needs a verified source crop and topic owner")
    allowed_titles = {fold(title) for _, title, _ in doc.get_toc()} | {
        "overview", "introduction", "introduction to endocrinology", "clinical examination guide"}
    rectangles = defaultdict(list)
    seen_ids = set()
    for topic in catalog["topics"]:
        if topic["id"] in seen_ids or not re.fullmatch(r"[a-z0-9][a-z0-9_-]{0,95}", topic["id"]):
            raise ValueError("Invalid or repeated topic identifier")
        seen_ids.add(topic["id"])
        if fold(topic["title"]) not in allowed_titles or (topic["context"] and fold(topic["context"]) not in allowed_titles):
            raise ValueError("Only source headings may be exported as navigation text")
        for section in topic["sections"]:
            if not re.fullmatch(r"[a-z0-9][a-z0-9_-]{0,95}", section["id"]) or fold(section["title"]) not in allowed_titles:
                raise ValueError("Only source headings may be exported as section titles")
            if not section["regions"]:
                raise ValueError("Empty source section")
            for r in section["regions"]:
                if len(r) != 6 or not FIRST <= r[0] <= LAST or not 0 <= r[1] < r[3] <= 612 or not 30 <= r[2] < r[4] <= 755 or r[5] not in (0, 1):
                    raise ValueError("Invalid source region")
                rectangles[r[0]].append((fitz.Rect(r[1:5]), r[5]))
    body_blocks = 0
    body_characters = 0
    for page, blocks in pages.items():
        for block in blocks:
            if not block["body"]:
                continue
            body_blocks += 1
            body_characters += len(block["text"])
            bounds = fitz.Rect(block["box"])
            covering = [kind for box, kind in rectangles[page] if box.contains(bounds)]
            if not covering:
                raise ValueError("Uncovered body paragraph on printed page " + str(page))
            if 0 in covering and any(0xE000 <= ord(c) <= 0xF8FF and f"{ord(c):04x}" not in GLYPHS for c in block["text"]):
                raise ValueError("Unverified source glyph in extracted text")
    audit["coverage"] = {"sourceBodyBlocks": body_blocks, "sourceBodyCharacters": body_characters,
                         "uncoveredBodyBlocks": 0, "partialBodyBlocks": 0, "unverifiedTextGlyphs": 0,
                         "exportedTitlesOutsideSourceHeadingsOrUiLabels": 0,
                         "numberedFigures": 32, "numberedBoxes": 62}


def main(source, output, report=None):
    if hashlib.sha256(source.read_bytes()).hexdigest() != PDF_SHA256:
        raise ValueError("Use the verified Davidson 24 source; coordinates must not be reused for another PDF.")
    doc = fitz.open(source)
    if len(doc) != 1428:
        raise ValueError("Unexpected source page count")
    pages, visuals = {}, []
    for printed in range(FIRST, LAST + 1):
        page = doc[printed + OFFSET - 1]
        blocks = source_blocks(page)
        found = page_visuals(page, printed, blocks)
        pages[printed] = blocks
        visuals.extend(found)
    catalog, audit = build_catalog(doc, pages, visuals)
    validate_catalog(doc, pages, visuals, catalog, audit)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if report:
        report.write_text(json.dumps({"visuals": visuals, **audit}, indent=2), encoding="utf-8")
    print("Generated", len(catalog["topics"]), "topics;", sum(len(t["sections"]) for t in catalog["topics"]), "sections;", len(visuals), "numbered visual resources;", len(audit["unassignedVisuals"]), "visuals still need ownership review")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pdf", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--report", type=Path)
    options = parser.parse_args()
    main(options.pdf, options.output, options.report)
