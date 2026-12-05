"""Compile navigation coordinates and an optional private study pack from OHCM 11.

Only the coordinate index belongs in the Android project. Keep the study ZIP
with the personal source. Requires PyMuPDF and Pillow.
"""
import argparse
from collections import defaultdict
import difflib
import hashlib
import io
import json
from pathlib import Path
import re
import unicodedata
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

import fitz
from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SOURCE_SHA = 'a15f0ebd16d97fec53707f6b48f644e151f4ddb29bbfb21e1827bd005130f1ab'
JAVA = ROOT / 'android/app/src/main/java/com/slashpromo/app/OxfordClinicalIndex.java'
# Coordinates are in the reviewed edition's PDF points, measured from the top.
# Some index titles differ from the page heading or refer to a figure or paragraph.
START = {
    23: 37, 83: 37, 530: 40, 532: 40, 558: 40, 560: 40, 572: 40,
    594: 40, 604: 40, 610: 40, 626: 40, 630: 40, 644: 40, 657: 40,
    666: 40, 674: 40, 676: 40, 677: 40, 693: 35, 699: 35,
    745: 378, 755: 39, 804: 40, 876: 39, 878: 39,
}
OVERRIDE = {
    (22, 'The older person'): 37, (544, 'Gout'): 40,
    (546, 'Enteropathic, psoriatic, and reactive arthritis'): 466,
    (616, 'Fundoplication for GORD'): 40, (749, 'Abdominal paracentesis'): 92,
}
# Skip heading-only navigation groups. The app links their actual children.
GLYPHS = str.maketrans({
    0xe000: '↑', 0xe001: '↓', 0xe002: '⇄', 0xe003: '→', 0xe005: '≲', 0xe006: '≳',
    0xe007: '▶', 0xe008: 'δ', 0xe009: '↔', 0xe013: '∵', 0xe014: '℞', 0xe018: '∴',
    0xe020: 'β', 0xe022: '▶▶', 0xe025: 'α', 0xe028: '✓', 0xe031: 'Δ', 0xe032: '♂',
    0xe033: '♀', 0xe034: 'γ', 0xe045: '▪', 0xe056: '≈', 0xe057: '℞', 0xe058: 'β',
    0xe059: 'Δ', 0xe098: '⚠',
})
GROUPS = {'Medicine and...', 'Special populations', 'Alphabetical index'}
# These named continuations belong to the indicated topic, even where several
# different subjects start on the preceding folio.
EXTRA = {
    (246, 'Dysphagia'): [(247, 39, 281)],
    (262, 'Gastrointestinal malabsorption'): [(263, 39, 239)],
    (546, 'Enteropathic, psoriatic, and reactive arthritis'): [(547, 37, 223)],
    (876, 'Early warning score (NEWS2)'): [(877, 36, 514)],
}

def normal(value):
    return ''.join(c for c in unicodedata.normalize('NFKD', value.lower()) if c.isalnum())

def clean(value):
    return ' '.join(unicodedata.normalize('NFKC', value.translate(GLYPHS)).split())

def title(line):
    first = line['spans'][0]
    if first['size'] < 5.7:
        return ''
    text = ''
    for span in line['spans']:
        if not any(f in span['font'] for f in ('Black', 'Bold')) and span['text'].strip():
            break
        text += span['text']
    return clean(text).strip(' •')

def similarity(a, b):
    a, b = normal(a), normal(b)
    if not a or not b:
        return 0
    if a.startswith(b) or b.startswith(a):
        return .80 + .20 * min(len(a), len(b)) / max(len(a), len(b))
    return difflib.SequenceMatcher(None, a, b).ratio()

def body_limits(page):
    return (41, 280) if page % 2 else (52, 292)

class SourcePage:
    def __init__(self, doc, page):
        self.page = doc[page + 9]
        self.left, self.right = body_limits(page)
        data = self.page.get_text('dict', flags=fitz.TEXTFLAGS_DICT & ~fitz.TEXT_PRESERVE_IMAGES)
        self.lines = sorted((l for b in data['blocks'] for l in b.get('lines', [])
                             if l['dir'][0] > .99 and 33 < l['bbox'][1] < 517
                             and self.left - 2 <= l['bbox'][0] < self.right),
                            key=lambda l: (round(l['bbox'][1], 1), l['bbox'][0]))
        self.images = [i['bbox'] for i in self.page.get_image_info()]

    def anchor(self, p, name):
        if (p, name) in OVERRIDE:
            return OVERRIDE[p, name]
        if p in START:
            return START[p]
        candidates = [(similarity(name, title(l)), -l['bbox'][1]) for l in self.lines]
        score, neg_y = max(candidates, default=(0, 0))
        if score < .77:
            raise ValueError(f'Check topic heading on page {p}: {name} ({score:.2f})')
        return int(-neg_y)

    def cuts(self, top, bottom, name):
        cuts = [(top, 'Overview')]
        for line in self.lines:
            y = int(line['bbox'][1])
            if not top + 15 <= y < bottom - 11 or line['bbox'][0] > self.left + 9:
                continue
            first = line['spans'][0]
            label = title(line)
            if not label or not re.search(r'[A-Za-z]{2}', label) or len(label) > 62 or normal(label) == normal(name):
                continue
            # Do not split table columns into prose or a diagram into fragments.
            if any(b[1] + 2 < y < b[3] - 1 for b in self.images if b[2] - b[0] > 35):
                continue
            if first['size'] < 6.9 or 'Black' not in first['font']:
                continue
            if cuts[-1][1].startswith('Table ') or cuts[-1][0] + 8 > y:
                continue
            cuts.append((y, label))
        return cuts

def json_bytes(data):
    return json.dumps(data, ensure_ascii=False, separators=(',', ':')).encode()

def put(zipfile, name, data):
    info = ZipInfo(name)
    info.compress_type = ZIP_DEFLATED
    zipfile.writestr(info, data)

def compile_book(pdf, index_path, pack_path):
    if hashlib.sha256(pdf.read_bytes()).hexdigest() != SOURCE_SHA:
        raise ValueError('This compiler requires the reviewed 888-page 11th edition.')
    doc = fitz.open(pdf)
    chapters = re.findall(r'new Chapter\("([^"]+)",(\d+),(\d+),R.drawable.\w+,"([^"]+)"\)', JAVA.read_text())
    output, count, visuals = {}, 0, 0
    with ZipFile(pack_path, 'w') as pack:
        for c, (_, start, end, data) in enumerate(chapters):
            by_page = defaultdict(list)
            topics = [(int(p), n) for p, n in (s.split(':', 1) for s in data.split('|'))]
            for t, (p, name) in enumerate(topics):
                if name not in GROUPS:
                    by_page[p].append((t, name))
            for p, items in by_page.items():
                page = SourcePage(doc, p)
                ordered = sorted((page.anchor(p, n), t, n) for t, n in items)
                if len(ordered) != len(set(y for y, _, _ in ordered)):
                    raise ValueError(f'Overlapping topic anchors on p. {p}')
                for i, (y, t, name) in enumerate(ordered):
                    bottom = ordered[i + 1][0] if i + 1 < len(ordered) else 516
                    # Separately titled, unindexed panels on shared folios.
                    panel_start = {7: 305, 209: 313, 501: 390, 525: 425, 687: 291}.get(p, 516)
                    bottom = min(bottom, panel_start)
                    if c < 19:
                        footnote = next((int(l['bbox'][1]) for l in page.lines
                                         if l['bbox'][1] > max(y + 12, 465)
                                         and l['spans'][0]['size'] < 5.4 and 'Black' in l['spans'][0]['font']
                                         and re.match(r'^\d+\s', ''.join(s['text'] for s in l['spans']))), 516)
                        bottom = min(bottom, footnote)
                    ranges = [(p, y, bottom)]
                    ranges.extend(EXTRA.get((p, name), []))
                    # A continuation that starts mid-paragraph or with a clinical
                    # subheading ends at the first separately titled boxed panel.
                    if len(items) == 1 and p + 1 not in by_page and p + 1 <= int(end) and c < 19:
                        next_page = SourcePage(doc, p + 1)
                        early = [l for l in next_page.lines if l['bbox'][1] < 52
                                 and l['bbox'][0] < next_page.left + 11]
                        if early and early[0]['spans'][0]['size'] < 7.45 and not any(r[0] == p + 1 for r in ranges):
                            panel = next((int(l['bbox'][1]) for l in next_page.lines
                                          if title(l) and l['spans'][0]['size'] >= 7.45), 516)
                            if panel > 66:
                                ranges.append((p + 1, 36, panel))
                    key = f'{c}-{t}'
                    sections = []
                    texts = []
                    for printed, top, stop in ranges:
                        source = page if printed == p else SourcePage(doc, printed)
                        cuts = source.cuts(top, stop, name)
                        if printed != p:
                            head = next((title(l) for l in source.lines if top <= l['bbox'][1] < top + 7
                                         and title(l) and len(title(l)) < 60), '')
                            cuts[0] = (top, head or 'Continued reading')
                        for j, (a, label) in enumerate(cuts):
                            b = cuts[j + 1][0] if j + 1 < len(cuts) else stop
                            found = [l for l in source.lines if a <= l['bbox'][1] < b]
                            if not found and not source.images:
                                continue
                            rect = fitz.Rect(source.left, a, source.right, b)
                            parts = [''.join(s['text'] for s in l['spans']) for l in found]
                            value = '\n'.join(stripped for s in parts if (stripped := clean(s)))
                            # Standalone topic titles above the first subsection contain no answer.
                            if normal(value) == normal(name) and len(cuts) > 1:
                                continue
                            symbols = any(unicodedata.category(ch) == 'Co' for ch in value)
                            layout = any(rect.intersects(fitz.Rect(box)) for box in source.images)
                            layout |= bool(re.search(r'(?im)^\s*(?:Table|Fig)\.?\s*\d', value))
                            layout |= any(l['bbox'][0] > source.left + 57 for l in found)
                            # Superscripts, subscripts, equations and custom glyphs must keep their shape.
                            layout |= any(s['flags'] & 1
                                          for line in found for s in line['spans'])
                            visual = symbols or layout or not value
                            if visual:
                                pix = source.page.get_pixmap(matrix=fitz.Matrix(3, 3), clip=rect, alpha=False)
                                image = Image.frombytes('RGB', (pix.width, pix.height), pix.samples)
                                buffer = io.BytesIO()
                                image.save(buffer, 'WEBP', lossless=True, method=2)
                                put(pack, f'{key}/{len(sections)}.webp', buffer.getvalue())
                                visuals += 1
                            sections.append([printed, a, b, label, int(visual)])
                            texts.append('' if visual else value)
                    if not sections:
                        raise ValueError(f'Empty study topic: {name}')
                    output[key] = sections
                    put(pack, key + '.json', json_bytes(texts))
                    count += len(sections)
        assert len(chapters) == 23 and len(output) == 582
        put(pack, 'edition', b'OHCM11-study-1')
    index_path.write_bytes(json_bytes(output) + b'\n')
    print(f'{len(output)} study/reference entries, {count} sections, {visuals} source-layout sections')
    print('Study file SHA-256', hashlib.sha256(pack_path.read_bytes()).hexdigest())

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    for arg in ('personal_pdf', 'coordinate_index', 'private_study_zip'):
        parser.add_argument(arg, type=Path)
    args = parser.parse_args()
    compile_book(args.personal_pdf, args.coordinate_index, args.private_study_zip)
