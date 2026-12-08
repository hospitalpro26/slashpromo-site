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
FIRST, LAST, OFFSET = 386, 478, 44
GLYPHS = {"e01d": "fl", "e01e": "fi", "e01f": " ", "e048": "•", "e04a": "•", "e066": "•", "e073": "•"}
FONT_GLYPHS = {"f623": {"e01f": "fl"}, "f631": {"e01f": "fl"}, "f637": {"e01f": "fi", "e01e": " "}, "f666": {"e01f": "fi"}, "f676": {"e01f": "fi"}, "f673": {"e01f": "fi"}}
GROUP_TITLES = [
    ("clinical-examination", "Clinical examination of the cardiovascular system"),
    ("anatomy-physiology", "Functional anatomy and physiology"),
    ("investigations", "Investigation of cardiovascular disease"),
    ("presenting-problems", "Presenting problems in cardiovascular disease"),
    ("arrhythmias", "Cardiac arrhythmias"),
    ("arrhythmia-management", "Principles of management of cardiac arrhythmias"),
    ("coronary-artery-disease", "Coronary artery disease"),
    ("peripheral-arterial-disease", "Peripheral arterial disease"),
    ("aorta", "Diseases of the aorta"),
    ("heart-valves", "Diseases of the heart valves"),
    ("congenital-heart-disease", "Congenital heart disease"),
    ("myocardium", "Diseases of the myocardium"),
    ("pericardium", "Diseases of the pericardium"),
]
FIGURE_BOUNDS = {
    "5": [47, 324.9, 558, 746],
    "7": [307, 261.9, 558, 746],
    "8": [55.5, 39, 306.5, 269],
    "11": [55.5, 39, 306.5, 463],
    "15": [55.5, 39, 566.5, 269],
    "16": [55.5, 275, 566.5, 484.8],
    "25": [315.5, 39, 566.5, 470],
    "42": [315.5, 240.5, 566.5, 399],
    "43": [47, 280, 298, 376],
    "44": [47, 406, 558, 746],
    "45": [55.5, 39, 566.5, 247],
    "46": [315.5, 258, 566.5, 426.2],
    "51": [307, 175.1, 558, 456],
    "52": [55.5, 524.3, 566.5, 745.7],
    "54": [47, 39, 558, 508],
    "55": [47, 521, 298, 626],
    "59": [307, 39, 558, 597],
    "60": [55.5, 39, 306.5, 518],
    "64": [315.5, 39, 566.5, 288.5],
    "65": [315.5, 296.5, 566.5, 597.5],
    "71": [55.5, 39, 566.5, 485.3],
    "73": [55.5, 39, 566.5, 341.5],
    "74": [55.5, 365, 306.5, 551.5],
    "75": [55.5, 39, 306.5, 383.5],
    "79": [47, 356.4, 558, 746],
    "81": [47, 39, 558, 437],
    "83": [55.5, 39, 306.5, 695.5],
    "86": [55.5, 39, 566.5, 438],
    "88": [47, 39, 558, 436],
    "89": [47, 448, 298, 556.8],
    "97": [55.5, 441, 566.5, 749],
}
TABLE_BOUNDS = {
    "1": [315.4, 40.64, 567.0, 161.5],
    "2": [46.2, 35.04, 298.0, 462.5],
    "3": [315.4, 41.0, 567.0, 189.0],
    "4": [306.9, 575.29, 558.0, 685.5],
    "5": [46.2, 41.0, 298.0, 196.5],
    "6": [54.7, 601.1, 306.5, 729.0],
    "7": [315.4, 526.42, 567.0, 729.0],
    "8": [46.2, 419.61, 558.0, 744.5],
    "9": [306.9, 41.0, 558.0, 102.5],
    "10": [54.7, 41.0, 306.0, 309.5],
    "11": [46.2, 41.0, 558.0, 220.0],
    "12": [54.7, 41.06, 567.0, 407.5],
    "14": [306.9, 615.1, 558.0, 744.5],
    "13": [46.2, 379.6, 298.0, 518.0],
    "15": [315.4, 479.71, 567.0, 670.0],
    "17": [46.2, 279.2, 297.0, 408.0],
    "16": [46.2, 41.0, 298.0, 267.0],
    "18": [54.7, 356.48, 306.5, 580.0],
    "19": [315.4, 577.21, 567.0, 732.5],
    "20": [46.2, 298.62, 298.0, 364.5],
    "21": [54.7, 516.55, 306.0, 678.0],
    "22": [46.2, 41.0, 298.0, 153.5],
    "23": [46.2, 41.0, 298.0, 145.5],
    "24": [46.2, 157.19, 297.5, 392.0],
    "25": [315.4, 41.0, 567.0, 294.5],
    "26": [315.4, 318.24, 567.0, 572.5],
    "27": [315.4, 443.08, 567.0, 533.0],
    "28": [306.9, 390.95, 558.0, 650.5],
    "29": [54.7, 518.47, 306.0, 744.0],
    "30": [46.2, 41.0, 558.0, 614.0],
    "31": [54.7, 41.0, 306.0, 273.5],
    "32": [315.4, 41.0, 567.0, 134.0],
    "33": [46.2, 41.07, 298.0, 161.0],
    "34": [54.7, 41.0, 306.0, 138.0],
    "35": [54.7, 151.16, 306.5, 310.0],
    "36": [306.9, 41.0, 558.0, 286.5],
    "37": [306.9, 41.0, 558.0, 133.0],
    "38": [306.9, 145.32, 558.0, 301.5],
    "39": [54.7, 41.75, 306.0, 251.5],
    "40": [54.7, 258.75, 306.0, 404.0],
    "41": [54.7, 331.79, 306.0, 508.5],
    "42": [315.4, 403.59, 567.0, 505.5],
    "43": [315.4, 519.2, 567.5, 666.0],
    "44": [46.2, 40.64, 298.0, 236.0],
    "46": [46.2, 309.91, 297.0, 478.5],
    "47": [306.9, 41.0, 558.0, 446.0],
    "48": [306.9, 455.85, 558.0, 576.0],
    "45": [46.2, 40.76, 298.0, 294.5],
    "49": [46.2, 41.0, 298.5, 255.0],
    "50": [46.2, 267.13, 298.0, 353.0],
    "51": [46.2, 41.0, 298.0, 243.0],
    "52": [306.9, 41.0, 558.0, 141.5],
    "53": [315.4, 41.0, 566.0, 216.0],
    "54": [46.2, 41.0, 298.0, 134.0],
    "55": [306.9, 41.0, 558.0, 469.33],
    "56": [54.7, 41.0, 306.0, 408.0],
    "57": [315.4, 375.44, 567.0, 501.67],
    "58": [46.2, 41.0, 298.0, 309.5],
    "59": [306.9, 41.0, 558.0, 161.5],
    "60": [306.9, 177.68, 558.0, 315.0],
    "61": [306.9, 329.4, 558.0, 458.0],
    "62": [46.2, 41.0, 298.0, 290.5],
    "63": [306.9, 41.0, 558.0, 188.5],
    "64": [46.2, 544.19, 298.0, 733.0],
    "65": [306.9, 514.15, 558.0, 733.0],
    "66": [315.4, 41.0, 567.0, 185.0],
    "67": [315.4, 209.2, 566.0, 365.0],
    "68": [46.2, 41.0, 298.0, 165.5],
    "69": [46.2, 177.67, 298.0, 298.0],
    "71": [315.4, 518.7, 567.5, 615.0],
    "70": [54.7, 519.06, 306.0, 666.0],
    "72": [46.2, 40.64, 558.0, 459.0],
    "73": [315.4, 438.83, 567.0, 584.0],
    "74": [315.4, 598.4, 567.0, 744.5],
    "75": [306.9, 40.64, 558.0, 239.5],
    "76": [54.7, 41.0, 306.5, 208.5],
    "77": [46.2, 50.03, 299.0, 353.0],
    "78": [54.7, 406.88, 306.5, 627.0],
    "79": [54.7, 646.09, 306.5, 744.0],
    "80": [315.4, 261.71, 567.0, 353.0],
    "81": [306.9, 472.41, 558.0, 736.0],
    "82": [54.7, 534.15, 306.0, 744.0],
    "83": [315.4, 417.0, 567.0, 490.0],
    "84": [46.2, 41.0, 298.0, 196.0],
    "85": [306.9, 41.0, 558.0, 180.5],
    "86": [315.4, 41.0, 567.0, 239.5],
    "87": [46.2, 41.0, 297.5, 197.0],
    "88": [46.2, 207.68, 298.0, 365.0],
    "89": [306.9, 41.0, 558.0, 325.5],
    "90": [54.7, 340.26, 306.5, 521.5],
    "91": [315.4, 340.61, 568.0, 462.5],
    "92": [46.2, 631.23, 297.5, 744.5],
    "93": [54.7, 461.4, 306.0, 544.0],
    "94": [46.2, 40.87, 558.0, 275.0],
    "95": [306.9, 298.62, 558.0, 526.5],
    "96": [46.2, 40.02, 558.0, 435.0],
    "97": [46.2, 464.57, 299.5, 576.0],
    "98": [306.9, 464.57, 558.0, 571.0],
    "99": [54.7, 41.37, 306.0, 227.5],
    "100": [54.7, 241.14, 306.0, 419.5],
    "101": [46.2, 571.11, 297.5, 680.5],
    "102": [46.2, 41.0, 298.0, 371.5],
    "103": [306.9, 41.0, 558.0, 320.5],
    "104": [54.7, 142.86, 306.5, 439.0],
    "105": [306.9, 466.82, 558.0, 629.5],
    "106": [306.9, 642.29, 558.0, 744.0],
    "107": [46.2, 41.0, 298.0, 341.5],
    "108": [306.9, 41.0, 558.0, 177.0],
    "109": [46.2, 41.0, 298.0, 142.0],
    "110": [306.9, 41.0, 558.0, 177.0],
}

# These figures/tables are referred to by combined references, whose second
# reference may not have an explicit chapter prefix in the PDF text layer.
EXPLICIT_OWNERS = {
    "equation-pressure-gradient": ("investigations-doppler-echocardiography", "overview"),
    "figure-16.21": ("presenting-problems-abnormal-heart-sounds", "clinical-assessment"),
    "figure-16.37": ("arrhythmias-bundle-branch-block", "overview"),
    "figure-16.38": ("arrhythmias-atrial-ectopic-beats", "overview"),
    "box-16.32": ("arrhythmia-management-other-anti-arrhythmic-drugs", "adenosine"),
    "figure-16.67": ("coronary-artery-disease-acute-coronary-syndrome", "electrocardiogram"),
}
SEARCH_ALIASES = {
    "Electrocardiogram": ["ECG", "EKG", "electrocardiography"],
    "The 12-lead ECG": ["12 lead ECG", "12 lead EKG"],
    "Brain natriuretic peptide": ["BNP", "NT-proBNP"],
    "Computed tomography": ["CT", "cardiac CT"],
    "Magnetic resonance imaging": ["MRI", "cardiac MRI"],
    "Transthoracic echocardiography": ["TTE"],
    "Transoesophageal echocardiography": ["TOE", "TEE", "transesophageal echocardiography"],
    "Heart failure": ["cardiac failure", "congestive heart failure", "CHF"],
    "Atrioventricular block": ["AV block", "heart block"],
    "Bundle branch block": ["BBB", "LBBB", "RBBB"],
    "Atrial fibrillation": ["AF", "AFib"],
    "Supraventricular tachycardia": ["SVT"],
    "Atrioventricular nodal re-entrant tachycardia": ["AVNRT"],
    "Atrioventricular re-entrant tachycardia": ["AVRT", "Wolff-Parkinson-White", "WPW"],
    "Ventricular premature beats": ["VPB", "PVC", "premature ventricular contractions"],
    "Ventricular tachycardia": ["VT"],
    "Torsades de pointes": ["TdP"],
    "Implantable cardiac defibrillators": ["ICD"],
    "Cardiac resynchronisation therapy": ["CRT", "cardiac resynchronization therapy"],
    "Angina pectoris": ["angina", "stable angina", "ischemic heart disease", "ischaemic heart disease"],
    "Acute coronary syndrome": ["ACS", "myocardial infarction", "heart attack", "MI", "STEMI", "NSTEMI", "unstable angina"],
    "Hypertension": ["high blood pressure", "HTN"],
    "Accelerated hypertension": ["malignant hypertension"],
    "Persistent ductus arteriosus": ["PDA", "patent ductus arteriosus"],
    "Atrial septal defect": ["ASD"],
    "Ventricular septal defect": ["VSD"],
    "Tetralogy of Fallot": ["TOF"],
    "Grown-up congenital heart disease": ["GUCH", "adult congenital heart disease", "ACHD"],
    "Dilated cardiomyopathy": ["DCM"],
    "Hypertrophic cardiomyopathy": ["HCM", "HOCM"],
    "Arrhythmogenic ventricular cardiomyopathy": ["ARVC"],
    "Takotsubo cardiomyopathy": ["stress cardiomyopathy"],
}


# These exact source regions contain subscripts/superscripts that the Android
# PDF text extractor does not reliably preserve. Keep their original typography;
# all other paragraph regions remain selectable text and book search is unchanged.
SOURCE_LAYOUT_FALLBACKS = [
    ('anatomy-physiology-nerve-supply-of-the-heart', 'overview', [389, 316.88, 440.37, 566.47, 606.79, 0]),
    ('anatomy-physiology-circulation', 'overview', [391, 56.17, 41.49, 305.51, 228.91, 0]),
    ('anatomy-physiology-circulation', 'overview', [391, 56.17, 230.44, 305.56, 323.39, 0]),
    ('investigations-the-12-lead-ecg', 'overview', [393, 56.17, 356.39, 305.78, 428.35, 0]),
    ('investigations-the-12-lead-ecg', 'overview', [393, 56.17, 429.87, 305.92, 514.26, 0]),
    ('investigations-myocardial-perfusion-scanning', 'overview', [397, 316.88, 555.83, 566.17, 638.28, 0]),
    ('presenting-problems-heart-failure', 'ivabradine', [407, 316.88, 544.76, 566.47, 638.28, 0]),
    ('arrhythmias-atrial-fibrillation', 'prevention-of-thromboembolism-and-stroke', [415, 56.17, 41.49, 305.92, 102.95, 0]),
    ('arrhythmias-atrial-fibrillation', 'prevention-of-thromboembolism-and-stroke', [415, 56.17, 104.48, 305.7, 155.44, 0]),
    ('arrhythmias-atrial-fibrillation', 'prevention-of-thromboembolism-and-stroke', [415, 56.17, 156.96, 305.86, 333.88, 0]),
    ('arrhythmias-torsades-de-pointes', 'management', [418, 308.38, 293.42, 557.88, 365.37, 0]),
    ('arrhythmia-management-class-ii-drugs', 'non-selective-blockers', [420, 47.67, 660.8, 296.83, 732.75, 0]),
    ('arrhythmia-management-class-ii-drugs', 'cardioselective-blockers', [420, 308.38, 660.8, 555.85, 680.43, 0]),
    ('coronary-artery-disease-angina-pectoris', 'beta-blockers', [429, 56.17, 639.8, 305.79, 743.42, 0]),
    ('coronary-artery-disease-angina-pectoris', 'if-channel-antagonist', [430, 47.67, 572.1, 117.04, 584.33, 0]),
    ('coronary-artery-disease-acute-coronary-syndrome', 'electrocardiogram', [436, 47.67, 387.88, 297.41, 522.82, 0]),
    ('aorta-hypertension', 'beta-blockers', [449, 56.17, 681.79, 305.47, 711.76, 0]),
    ('aorta-hypertension', 'other-vasodilators', [449, 316.88, 681.22, 566.2, 743.25, 0]),
    ('heart-valves-mitral-stenosis', 'pathogenesis', [453, 316.88, 482.35, 566.54, 617.29, 0]),
    ('heart-valves-pulmonary-stenosis', 'clinical-features', [461, 316.88, 650.3, 566.62, 743.25, 0]),
]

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
            if line["bbox"][0] > 570 or line["bbox"][1] < 30:
                continue
            style = "inline" if line["spans"][0]["font"].endswith("f676") else "heading" if is_heading(line) else "body"
            if not runs or ((line["bbox"][0] >= 307) != (runs[-1][1][-1]["bbox"][0] >= 307)) or (style != runs[-1][0] and not (style == "body" and runs[-1][0] == "inline")):
                runs.append((style, []))
            runs[-1][1].append(line)
        for style, run in runs:
            spans = [s for line in run for s in line["spans"]]
            lines = ["".join(font_readable(s["text"], s["font"]) for s in line["spans"]) for line in run]
            bounds = fitz.Rect(run[0]["bbox"])
            for line in run[1:]:
                bounds |= fitz.Rect(line["bbox"])
            if bounds.x0 > 570 or bounds.y0 < 30:
                continue
            fonts = Counter()
            for s in spans:
                fonts[s["font"].split("_")[-1]] += len(s["text"])
            record = {"box": list(bounds), "text": "\n".join(lines), "fonts": fonts, "spans": spans,
                      "body": fonts["f625"] > 0 and fonts["f625"] >= sum(fonts.values()) * .35}
            if style == "inline":
                record["headingTitle"] = font_readable(run[0]["spans"][0]["text"], run[0]["spans"][0]["font"]).strip()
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
        match = re.match(r"(?:Box\s+)?16\.(\d+)\s+", readable(b["text"]))
        if match and any(s["font"].endswith(("f627", "f623")) and 8.8 < s["size"] < 9.2 for s in b["spans"]):
            bounds = table_box(page, b)
            bounds = TABLE_BOUNDS.get(match[1], bounds)
            visuals.append({"key": "box-16." + match[1], "page": printed,
                            "box": bounds, "title": readable(b["text"]).replace("\n", " ")})
    captions = []
    for b in blocks:
        match = re.match(r"Fig\.\s*16\.(\d+)\s+", readable(b["text"]))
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
        visuals.append({"key": "figure-16." + number, "page": printed, "box": bounds,
                        "title": "Figure 16." + number})
    return visuals


def is_heading(block):
    return bool(block.get("headingTitle")) or any((s["font"].endswith("f627") and s["size"] >= 10.9) or
               (s["font"].endswith("f663") and s["size"] >= 9.9) or
               (s["font"].endswith("f666") and s["size"] >= 8.8) for s in block["spans"])


def region(page, box, kind=0, pad=0):
    x0, y0, x1, y1 = box
    return [page, round(max(0, x0 - pad), 2), round(max(30, y0 - pad), 2),
            round(min(570, x1 + pad), 2), round(min(755, y1 + pad), 2), kind]


def flow_key(record):
    box = record["box"]
    return record["page"], (1 if box[0] >= 307 else 0), box[1], box[0]



def font_readable(text, font):
    mapping = dict(GLYPHS)
    mapping.update(FONT_GLYPHS.get(font.split('_')[-1], {}))
    for key, value in mapping.items():
        text = text.replace(chr(int(key, 16)), value)
    return text


def block_title(record):
    if record.get('headingTitle'):
        return record['headingTitle']
    return re.sub(r'\s+', ' ', record['text']).strip()


def build_catalog(doc, pages, visuals):
    group_titles = {fold(title): key for key, title in GROUP_TITLES}
    flows = []
    for printed, blocks in pages.items():
        if printed < 388:
            continue
        resources = [v for v in visuals if v['page'] == printed]
        for b in blocks:
            if any(intersects(b['box'], v.get('exclusionBox', v['box'])) for v in resources):
                continue
            if b['body'] or is_heading(b) or (printed == 478 and b['fonts'].get('f673')):
                flows.append({**b, 'page': printed, 'heading': is_heading(b)})
    flows.sort(key=flow_key)
    topics, group, context, current, section = [], 'anatomy-physiology', '', None, None
    counter = Counter()

    def start_topic(title, page):
        nonlocal current, section
        base = group + '-' + slug(title)
        if len(base) > 94:
            base = base[:82].rstrip('-') + '-' + hashlib.sha256(base.encode()).hexdigest()[:10]
        counter[base] += 1
        key = base if counter[base] == 1 else base + '-' + str(counter[base])
        current = {'id': key, 'group': group, 'title': title, 'context': context,
                   'start': page, 'first': page, 'last': page, 'sections': [], '_body': 0}
        topics.append(current)
        section = {'id': 'overview', 'title': 'Overview', 'regions': [], '_records': []}
        current['sections'].append(section)

    start_topic('Introduction to cardiology', 388)
    for record in flows:
        title = block_title(record)
        normalized = fold(title)
        size = max(s['size'] for s in record['spans'])
        source_heading = any(s['font'].endswith('f627') and s['size'] >= 10.9 for s in record['spans'])
        if record['heading'] and normalized in group_titles:
            group, context = group_titles[normalized], ''
            start_topic('Introduction', record['page'])
        elif source_heading and title == 'Further information':
            context = ''
            start_topic(title, record['page'])
        elif source_heading:
            if size >= 11.5:
                context = title
                start_topic(title, record['page'])
                current['context'] = ''
            else:
                start_topic(title, record['page'])
        elif record['heading']:
            used = {s['id'] for s in current['sections']}
            key = slug(title)[:92]
            base, n = key, 2
            while key in used:
                key, n = base + '-' + str(n), n + 1
            section = {'id': key, 'title': title, 'regions': [], '_records': []}
            current['sections'].append(section)
        section['_records'].append(record)
        section['regions'].append(region(record['page'], record['box'], pad=.5))
        current['_body'] += int(record['body'] or (record['page'] == 478 and record['fonts'].get('f673', 0)))

    topics.insert(0, {'id': 'clinical-examination-guide', 'group': 'clinical-examination',
                     'title': 'Clinical examination of the cardiovascular system', 'context': '',
                     'start': 386, 'first': 386, 'last': 387, '_body': 1,
                     'sections': [{'id': 'examination-guide', 'title': 'Clinical examination guide',
                                   'regions': [[386, 46, 39, 570, 755, 1], [387, 54, 39, 570, 755, 1]], '_records': []}]})
    by_key = {v['key']: v for v in visuals}
    assigned = defaultdict(list)
    for topic in topics:
        text_pages = [r[0] for s in topic['sections'] for r in s['regions']]
        if not text_pages:
            continue
        first, last = min(text_pages), max(text_pages)
        seen = set()
        for section in topic['sections']:
            ordered = []
            for record, r in zip(section['_records'], section['regions']):
                ordered.append(r)
                refs = re.findall(r'\b(Box(?:es)?|Fig(?:ure)?s?\.?)\s*16\.(\d+)', record['text'].replace('\n', ' '))
                for kind, number in refs:
                    key = ('box-' if kind.startswith('Box') else 'figure-') + '16.' + number
                    v = by_key.get(key)
                    if v and key not in seen and first - 3 <= v['page'] <= last + 4:
                        ordered.append(region(v['page'], v['box'], 1))
                        assigned[key].append((topic['id'], section['id']))
                        seen.add(key)
            if section['_records']:
                section['regions'] = ordered
    # Combined references may omit a repeated chapter/figure prefix. Their
    # visually verified owners keep floating illustrations with the correct topic.
    fallback = []
    for v in visuals:
        if v['key'] in assigned:
            continue
        explicit = EXPLICIT_OWNERS.get(v['key'])
        if explicit:
            topic = next(t for t in topics if t['id'] == explicit[0])
            section = next(x for x in topic['sections'] if x['id'] == explicit[1])
            original = region(v['page'], v['box'], 1)
            if v['key'] == 'equation-pressure-gradient':
                following = next((i for i, r in enumerate(section['regions'])
                                  if r[5] == 0 and (r[0] > v['page'] or
                                     (r[0] == v['page'] and r[2] > v['box'][3]))), len(section['regions']))
                section['regions'].insert(following, original)
            else:
                section['regions'].append(original)
            assigned[v['key']].append(explicit)
            continue
        vk = flow_key(v)
        candidates = [(flow_key(r), topic, section) for topic in topics for section in topic['sections']
                      for r in section['_records'] if flow_key(r) <= vk]
        if not candidates:
            raise ValueError('No source owner for ' + v['key'])
        _, topic, section = max(candidates, key=lambda x: x[0])
        section['regions'].append(region(v['page'], v['box'], 1))
        assigned[v['key']].append((topic['id'], section['id']))
        fallback.append({'resource': v['key'], 'page': v['page'], 'topic': topic['title'], 'section': section['title']})
    # Some family headings (for example Physiology and Mitral valve disease)
    # immediately introduce a child topic. Keep their source heading regions
    # with that first child instead of exposing an empty reading screen.
    retained = []
    pending = []
    for topic in topics:
        if not topic['_body'] and not any(r[5] == 1 for x in topic['sections'] for r in x['regions']):
            pending.extend(topic['sections'])
            continue
        if pending:
            first = topic['sections'][0]
            first['regions'] = [r for x in pending for r in x['regions']] + first['regions']
            first['_records'] = [r for x in pending for r in x['_records']] + first['_records']
            pending = []
        retained.append(topic)
    if pending:
        raise ValueError('Unowned source family headings')
    topics = retained
    groups = []
    for key, title in GROUP_TITLES:
        children = [t for t in topics if t['group'] == key]
        if not children:
            raise ValueError('Empty group ' + key)
        for topic in children:
            refs = [r[0] for s in topic['sections'] for r in s['regions']]
            topic['first'], topic['last'] = min(refs), max(refs)
        groups.append({'id': key, 'title': title, 'start': min(t['start'] for t in children),
                       'first': min(t['first'] for t in children), 'last': max(t['last'] for t in children),
                       'topics': [t['id'] for t in children]})
    if fallback:
        raise ValueError('Unreviewed resource owners: ' + repr(fallback))
    audit = {'visualOwners': dict(assigned), 'fallbackOwners': fallback,
             'bodyBlocks': sum(t['_body'] for t in topics)}
    font_maps = {}
    for topic in topics:
        aliases = list(SEARCH_ALIASES.get(topic['title'], []))
        american = topic['title'].replace('ischaemi', 'ischemi').replace('tumours', 'tumors').replace('haem', 'hem').replace('resynchronisation', 'resynchronization')
        if american != topic['title']:
            aliases.append(american)
        if aliases:
            topic['aliases'] = sorted(set(aliases))
        topic.pop('_body')
        for section in topic['sections']:
            for record in section.pop('_records'):
                pdf_page = doc[record['page'] + OFFSET - 1]
                names = {f[3].split('+', 1)[-1]: f[3] for f in pdf_page.get_fonts(full=True)}
                for span in record['spans']:
                    pu = {f'{ord(c):04x}' for c in span['text'] if 0xe000 <= ord(c) <= 0xf8ff}
                    if pu:
                        mapping = {**GLYPHS, **FONT_GLYPHS.get(span['font'].split('_')[-1], {})}
                        exact_name = names.get(span['font'])
                        if not exact_name or not pu <= mapping.keys():
                            raise ValueError('Unverified font glyph: ' + span['font'])
                        font_maps.setdefault(exact_name, {}).update({key: mapping[key] for key in sorted(pu)})
    return {'version': 1, 'chapter': 16, 'title': 'Cardiology', 'first': FIRST, 'last': LAST,
            'indexPage': 385, 'pdfSha256': PDF_SHA256, 'glyphs': {}, 'glyphsByFont': font_maps,
            # Figure 16.62's overflowing label shares coordinates with nearby
            # prose. Its exact source font is retained only in the original page.
            'excludedTextFonts': ['BKSNPW+p477_g_d0_f720'], 'textOrder': 'source',
            'groups': groups, 'topics': topics}, audit


def apply_source_layout_fallbacks(catalog, audit):
    changed = 0
    applied = []
    for topic_id, section_id, original in SOURCE_LAYOUT_FALLBACKS:
        topic = next(t for t in catalog['topics'] if t['id'] == topic_id)
        section = next(s for s in topic['sections'] if s['id'] == section_id)
        matches = [r for r in section['regions'] if r == original]
        if len(matches) != 1:
            raise ValueError('Source-layout fallback must match exactly once: ' + topic_id + '/' + section_id)
        matches[0][5] = 1
        if topic_id == 'coronary-artery-disease-angina-pectoris' and section_id == 'if-channel-antagonist' and original[0] == 430:
            # Match the column width so the short original heading is not
            # enlarged fourfold by a full-width image view.
            matches[0][1:5] = [47, 570, 298, 587]
        applied.append({'topic': topic_id, 'section': section_id, 'region': list(matches[0])})
        changed += 1
    if changed != 20:
        raise ValueError('Unexpected source-layout fallback count')
    audit['sourceLayoutFallbacks'] = applied


def validate_catalog(doc, pages, visuals, catalog, audit):
    expected = {'box-16.' + str(n) for n in range(1, 111)} | {'figure-16.' + str(n) for n in range(1, 102)} | {'equation-pressure-gradient'}
    if {v['key'] for v in visuals} != expected or set(audit['visualOwners']) != expected:
        raise ValueError('Every numbered box and figure requires a source crop and topic owner')
    allowed = {fold(block_title(b)) for blocks in pages.values() for b in blocks if is_heading(b)}
    allowed.update(map(fold, ['Overview', 'Introduction', 'Introduction to cardiology', 'Clinical examination guide']))
    rectangles = defaultdict(list)
    ids = set()
    for topic in catalog['topics']:
        if topic['id'] in ids or not re.fullmatch(r'[a-z0-9][a-z0-9_-]{0,95}', topic['id']):
            raise ValueError('Invalid topic identifier: ' + topic['id'])
        ids.add(topic['id'])
        if fold(topic['title']) not in allowed or (topic['context'] and fold(topic['context']) not in allowed):
            raise ValueError('Only source headings may be exported')
        sections = set()
        for s in topic['sections']:
            if s['id'] in sections or not s['regions'] or fold(s['title']) not in allowed:
                raise ValueError('Invalid section ' + s['title'])
            sections.add(s['id'])
            for r in s['regions']:
                if len(r) != 6 or not FIRST <= r[0] <= LAST or not 0 <= r[1] < r[3] <= 612 or not 30 <= r[2] < r[4] <= 755 or r[5] not in (0, 1):
                    raise ValueError('Invalid source region ' + str(r))
                rectangles[r[0]].append((fitz.Rect(r[1:5]), r[5]))
    total, chars, uncovered, uncovered_headings = 0, 0, [], []
    for printed, blocks in pages.items():
        for b in blocks:
            if is_heading(b) and printed >= 388:
                visual = any(intersects(b['box'], v.get('exclusionBox', v['box'])) for v in visuals if v['page'] == printed)
                fallback = any(r[0] == printed and fitz.Rect(r[1:5]).contains(fitz.Rect(b['box'])) for _, _, r in SOURCE_LAYOUT_FALLBACKS)
                if not visual and not fallback and not any(box.contains(fitz.Rect(b['box'])) and kind == 0 for box, kind in rectangles[printed]):
                    uncovered_headings.append({'page': printed, 'title': block_title(b)})
            if not b['body']:
                continue
            total += 1
            chars += len(b['text'])
            bounds = fitz.Rect(b['box'])
            if not any(box.contains(bounds) for box, kind in rectangles[printed]):
                uncovered.append({'page': printed, 'box': b['box'], 'text': b['text']})
    audit['coverage'] = {'sourceBodyBlocks': total, 'sourceBodyCharacters': chars,
                         'uncoveredBodyBlocks': len(uncovered), 'uncoveredHeadings': len(uncovered_headings), 'numberedFigures': 101, 'numberedBoxes': 110,
                         'clinicalExaminationPages': 2, 'originalEquations': 1, 'originalLayoutRegions': len(SOURCE_LAYOUT_FALLBACKS), 'verifiedFontMaps': len(catalog['glyphsByFont'])}
    audit['uncovered'] = uncovered
    if uncovered_headings:
        raise ValueError('Uncovered headings: ' + repr(uncovered_headings))
    if uncovered:
        raise ValueError('Uncovered body paragraphs: ' + str(len(uncovered)))


def main(source, output, report=None):
    if hashlib.sha256(source.read_bytes()).hexdigest() != PDF_SHA256:
        raise ValueError('Use the verified Davidson 24 source; these coordinates are source-specific.')
    doc = fitz.open(source)
    if len(doc) != 1428:
        raise ValueError('Unexpected source page count')
    pages, visuals = {}, []
    for printed in range(FIRST, LAST + 1):
        page = doc[printed + OFFSET - 1]
        blocks = source_blocks(page)
        pages[printed] = blocks
        if printed >= 388:
            visuals.extend(page_visuals(page, printed, blocks))
    if not any(v['key'] == 'figure-16.43' for v in visuals):
        raise ValueError('Missing source caption for Figure 16.43')
    # The pressure-gradient equation uses stacked fraction/Greek-symbol layout;
    # retain the original equation instead of flattening its mathematical order.
    visuals.append({'key': 'equation-pressure-gradient', 'page': 395,
                    'box': [132, 527, 228, 552], 'title': 'Pressure-gradient equation'})
    # Figure 16.62 has a legend overflowing into the adjacent source column.
    # Preserve that complete original page while keeping the neighbouring prose
    # as readable text; the source figure area alone is excluded from text flow.
    overflow = next(v for v in visuals if v['key'] == 'figure-16.62')
    overflow['exclusionBox'] = overflow['box']
    overflow['box'] = [55.5, 39, 570, 755]
    catalog, audit = build_catalog(doc, pages, visuals)
    apply_source_layout_fallbacks(catalog, audit)
    try:
        validate_catalog(doc, pages, visuals, catalog, audit)
    finally:
        if report:
            report.parent.mkdir(parents=True, exist_ok=True)
            report.write_text(json.dumps({'visuals': visuals, **audit}, ensure_ascii=False, indent=2) + '\n')
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print('Generated', len(catalog['groups']), 'groups;', len(catalog['topics']), 'topics;',
          sum(len(t['sections']) for t in catalog['topics']), 'sections;', len(visuals), 'original visual resources')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('pdf', type=Path)
    parser.add_argument('output', type=Path)
    parser.add_argument('--report', type=Path)
    args = parser.parse_args()
    main(args.pdf, args.output, args.report)
