"""Import the supplied 15-page Infectious Diseases PDF without rewriting its answers.

Usage: python scripts/build-tips-infectious.py /path/Infectious_Diseases_TOACS.pdf
Requires PyMuPDF and pdftotext. Source tables are linearized for narrow screens.
"""
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import fitz

source = Path(sys.argv[1])
digest = hashlib.sha256(source.read_bytes()).hexdigest()
assert digest == '441539f49ff64be9c3a017e267d2c21a3f0094122b28b82b32d482828754ffe5', 'Unexpected source PDF'
raw = subprocess.check_output(['pdftotext', '-layout', str(source), '-']).decode()
pages = raw.split('\f')[:15]
assert len(pages) == 15

def clean(text):
    return re.sub(r'\n{3,}', '\n\n', '\n'.join(re.sub(r'[ \t]+', ' ', line.strip()) for line in text.splitlines())).strip()

def page(number):
    text = pages[number - 1]
    text = text.split('TOACS at Your Tips')[0]
    return re.sub(r'^.*INFECTIOUS DISEASES.*\n', '', text).strip()

def after(text, marker):
    assert marker in text, marker
    return text.split(marker, 1)[1].strip()

def before(text, marker):
    assert marker in text, marker
    return text.split(marker, 1)[0].strip()

def between(text, start, end):
    return before(after(text, start), end)

def replace_section(text, start, end, replacement):
    return before(text, start) + '\n\n' + replacement.strip() + '\n\n' + end + ' ' + after(text, end)

station_pages = [[1, 2], [3, 4, 5, 6], [7, 8], [9, 10], [11, 12], [13, 14, 15]]
assets = Path('android/app/src/main/assets')
folder = assets / 'tipsinfectious'
folder.mkdir(exist_ok=True)
items = []
for index, numbers in enumerate(station_pages, 1):
    first = page(numbers[0])
    scenario = clean(between(first, f'Case {index}', 'QUESTIONS'))
    questions = re.findall(r'^\s*[123]\) (.+\?)\s*$', first, flags=re.M)
    assert len(questions) == 3, index
    body = '\n\n'.join(page(n) for n in numbers if n != 15)
    diagnosis = between(body, '1) DIAGNOSIS', '2) INVESTIGATIONS')
    if index == 2:
        investigations = between(body, '2) INVESTIGATIONS', '3) DENGUE MANAGEMENT')
        management = after(body, '3) DENGUE MANAGEMENT')
        management = replace_section(management, '        Group A', ' This patient', '''Group A — Outpatient care
No warning signs. Stable, drinking well, passing urine and able to return for daily review.

Group B — Hospital assessment
Admit for warning signs. Assess pregnancy, infancy, older age, diabetes, renal failure and poor access to care.

Group C — Emergency care
Urgent intensive care for shock, respiratory distress from plasma leakage, severe bleeding or severe organ injury.''')
    elif index == 4:
        investigations = between(body, '2) INVESTIGATIONS', '3) MANAGEMENT')
        investigations = re.sub(r'2\) INVESTIGATIONS \(continued\)', '', investigations)
        investigations = investigations.replace('Clinical reminder', '')
        management = after(body, '3) MANAGEMENT')
    elif index == 5:
        investigations = between(body, '2) INVESTIGATIONS', '3) MANAGEMENT')
        investigations = before(investigations, '                       Definite IE') + '\n\nDefinite IE: 2 major, or 1 major + 3 minor, or 5 minor.\nPossible IE: 1 major + 1 minor, or 3 minor.'
        management = after(body, '3) MANAGEMENT')
        management = replace_section(management, 'Organism ', 'Treat the source', '''Targeted therapy — selected treatment options
Susceptible viridans streptococci or HACEK: Ceftriaxone 2 g IV once daily for 4 weeks with a native valve or 6 weeks with a prosthetic valve.

Staphylococcus aureus on a native valve: Use IV flucloxacillin or cefazolin for MSSA. For MRSA, use IV vancomycin with drug level monitoring or specialist-guided daptomycin.

Coxiella burnetii (Q fever): Oral doxycycline 100 mg every 12 hours plus hydroxychloroquine 200 mg every 8 hours for at least 18 months (native valve) or 24 months (prosthetic valve). Monitor with a specialist.''')
        management = replace_section(management, 'Situation ', '*Avoid cephalosporins', '''Dental prophylaxis doses — adult; child (maximum)
Standard: Amoxicillin orally — 2 g; 50 mg/kg (2 g).
Cannot take oral drugs: Ampicillin IM or IV — 2 g; 50 mg/kg (2 g).
Penicillin allergy: Azithromycin or clarithromycin orally — 500 mg; 15 mg/kg (500 mg).
Penicillin allergy, no oral route: Cefazolin or ceftriaxone IM or IV* — 1 g; 50 mg/kg (1 g).''')
    else:
        investigations = between(body, '2) INVESTIGATIONS', '3) MANAGEMENT')
        management = after(body, '3) MANAGEMENT')
    management = re.sub(r'3\) MANAGEMENT \(continued\)', '', management)
    notes = ''
    if index == 1:
        notes = 'DRUG RESISTANCE\n' + after(management, 'DRUG RESISTANCE')
        management = before(management, 'DRUG RESISTANCE')
    if index == 3:
        management = replace_section(management, ' Isavuconazole ', 'Total duration', '''Isavuconazole: Give 200 mg every 8 hours for 6 doses, then 200 mg once daily.

Posaconazole delayed-release tablets: Give 300 mg twice on day 1, then 300 mg once daily from day 2.''')
        notes = '''LOCALISING THE LESION
All three can affect the oculomotor (III), trochlear (IV), abducens (VI) and ophthalmic (V1) nerves. Test vision and cheek sensation to distinguish them.

Cavernous sinus — III, IV, V1, V2, VI. Cheek numbness suggests V2 involvement. Sympathetic injury may cause Horner syndrome.

Orbital apex — II, III, IV, V1, VI. Optic neuropathy can reduce visual acuity and colour vision.

Superior orbital fissure — III, IV, V1, VI. Eye movements and corneal sensation may be impaired. The optic nerve and V2 are spared.

The down-and-out left eye with a dilated pupil suggests left CN III palsy. Check visual acuity, colour vision and cheek sensation to help localise the lesion.'''
        management = before(management, 'LOCALISING THE LESION')
    if index == 6:
        management = replace_section(management, 'Cardiac findings', 'Continue until', '''Secondary prophylaxis duration — after last attack; minimum age (AHA guidance)
No carditis: 5 years; 21 years.
Carditis without residual valve disease: 10 years; 21 years.
Carditis with residual valve disease: 10 years; 40 years.''')
        notes = '''REVISED JONES CRITERIA • AHA 2015
For a first episode, look for evidence of recent group A streptococcal infection plus 2 major criteria or 1 major and 2 minor criteria.

Major criteria • JONES
J Joint involvement (see population risk below)
O Overt or subclinical carditis
N Nodules (subcutaneous)
E Erythema marginatum
S Sydenham chorea

Minor criteria • CAFE P
C CRP ≥3 mg/dL (30 mg/L)
A Arthralgia
F Fever
E Elevated ESR
P Prolonged PR for age, without carditis

Population risk — low; moderate or high
Major joint finding: Polyarthritis; monoarthritis, polyarthritis or polyarthralgia after excluding other causes.
Minor joint finding: Polyarthralgia; monoarthralgia.
Fever: ≥38.5°C; ≥38°C.
ESR: ≥60 mm/h; ≥30 mm/h.

Count joint findings only once. Raised ESR and CRP together count as one minor criterion. Prior rheumatic fever and leucocytosis do not count as minor criteria.'''
        management = before(management, 'REVISED JONES CRITERIA')
    original = f'tipsinfectious/station-{index:02d}.pdf'
    document = fitz.open()
    with fitz.open(source) as incoming:
        for number in numbers:
            document.insert_pdf(incoming, from_page=number-1, to_page=number-1, links=False, annots=False)
    # no_new_id preserves deterministic output for a fixed source and MuPDF version.
    document.save(assets / original, garbage=4, deflate=True, no_new_id=True)
    document.close()
    item = dict(id=f'tips-infectious-{index:02d}', title=f'Station {index}', system='Infectious Diseases',
        scenario=scenario, findings=[], questions=[dict(question=q, answer=clean(a)) for q,a in zip(questions,[diagnosis,investigations,management])],
        originalPdf=original, originalPages=numbers, sourceTitle='TOACS at Your Tips · Infectious Diseases',
        sourcePdfSha256=digest, originalIndexPdf='tipsinfectious/station-06.pdf',
        originalIndexPages=[13,14,15], originalIndexStartPage=2)
    if notes: item['sourceNotes'] = clean(notes)
    items.append(item)
# Only the supplied clinical photograph; the diagnosis panel is outside this crop.
with fitz.open(source) as document:
    document[12].get_pixmap(matrix=fitz.Matrix(2,2), clip=fitz.Rect(420,77,570,243), annots=False).save(folder / 'station-06-rash.png')
items[-1].update(scenarioImage='tipsinfectious/station-06-rash.png', scenarioImageCaption='Left-arm rash shown in the original station')
(assets / 'toacs-tipsinfectious.json').write_text(json.dumps(items, ensure_ascii=False, indent=2)+'\n')
assert sum(len(s['questions']) for s in items) == 18
# Verify every original page against a fresh renderer (avoids cross-document font caching).
for item in items:
    for position, number in enumerate(item['originalPages']):
        with fitz.open(source) as original, fitz.open(assets / item['originalPdf']) as copy:
            a=original[number-1].get_pixmap(matrix=fitz.Matrix(1,1), annots=False)
            b=copy[position].get_pixmap(matrix=fitz.Matrix(1,1), annots=False)
            assert a.samples == b.samples, f'Page changed: {number}'
print('Imported 6 stations, 18 questions and 15 unchanged original pages.')
