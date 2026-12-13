"""Compile the optional, read-only Slashview reference databases. See android/dictionary/README.md."""
import collections
import gzip
import hashlib
import json
import re
import sqlite3
import sys
import tempfile
import unicodedata
import xml.etree.ElementTree as ET
import zipfile
from html.parser import HTMLParser
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "android/dictionary"
META = ROOT / "android/app/src/main/res/raw/medical_dictionary.json"
SRC = Path(sys.argv[1])
PINS = {
    "desc.gz": "ccd4d0d33bebfd4c836a59e7dd0c635b1d4e20c4f5a6abc55e2eb0ba4c8716dd",
    "nci.zip": "46a815e9c219c359a9389f4e3fcd65b8feedd44cce1858a676fbcb3baf035502",
    "genetics.xml": "28413f680f7cd0233cc4d8590309011f87d42916334ee630215bc06a246746b9",
    "med.zip": "017e6e2049db91b9a3439462ef271c905bf5c24eceac5c3febac2ebf3c07af52",
}
PACKS = {
    "clinical": "Diseases & conditions", "signs": "Signs, symptoms & findings",
    "tests": "Investigations & procedures", "anatomy": "Anatomy & physiology",
    "medicines": "Drugs & substances", "microbes": "Organisms & infections",
    "cancer": "Tumours & oncology", "genetics": "Genetic conditions",
}
EXTRA = {
    "D058186": "AKI", "D051436": "CKD|Chronic kidney disease", "D006973": "HTN",
    "D011087": "PV|Polycythaemia rubra vera", "D003922": "T1DM|Type 1 diabetes",
    "D003924": "T2DM|Type 2 diabetes", "D003920": "DM|Diabetes",
    "D014805": "B12|Vitamin B12", "D014806": "B12 deficiency|Vitamin B12 deficiency", "D003324": "CAD", "D006333": "CHF|HF", "D001281": "AF",
    "D014376": "TB", "D014397": "PTB", "D006509": "HBV infection",
    "D006526": "HCV infection", "D005764": "GORD|GERD", "D003093": "UC",
    "D015212": "IBD", "D011655": "PE", "D009203": "MI|AMI",
    "D020521": "CVA", "D008180": "SLE", "D001172": "RA", "D018798": "IDA",
    "D011085": "PCOS", "D004417": "SOB|Shortness of breath",
    "D029424": "COPD", "D006527": "Wilson disease|Wilson's disease",
    "D015470": "AML", "D054058": "ACS", "D000740": "Anaemia",
}
# Selected clinical definitions replace older terminology notes. Retain the vocabulary ID for indexing.
CLINICAL = {
    "D018805": ("Sepsis", "Sepsis occurs when a dysregulated response to infection causes organ dysfunction serious enough to threaten life. Fever alone does not establish the diagnosis. Suspected sepsis needs emergency assessment.", "Sepsis-3 · Singer et al. JAMA 2016 · PMID 26903338"),
    "D012772": ("Septic shock", "In this high-risk form of sepsis, circulatory failure and metabolic abnormalities persist. In adults, the Sepsis-3 clinical criteria include a need for vasopressors to maintain a mean arterial pressure of at least 65 mmHg and a lactate above 2 mmol/L despite adequate volume resuscitation.", "Sepsis-3 · Singer et al. JAMA 2016 · PMID 26903338"),
    "D006973": ("Hypertension", "Blood pressure that remains elevated over time. People often have no symptoms. Confirmation usually requires repeated measurements using appropriate technique. Diagnostic thresholds depend on the clinical guideline and measurement setting.", "WHO · Hypertension fact sheet"),
    "D003924": ("Type 2 diabetes mellitus", "Insulin resistance and a progressive inability to produce enough insulin lead to persistent hyperglycaemia. The condition can develop gradually without obvious symptoms. Some people eventually need insulin treatment.", "NIDDK · What is diabetes?"),
    "D003922": ("Type 1 diabetes mellitus", "An autoimmune process usually destroys the insulin-producing beta cells of the pancreas. The resulting insulin deficiency causes hyperglycaemia and can lead to ketoacidosis. People with type 1 diabetes require insulin.", "NIDDK · What is diabetes?"),
    "D008288": ("Malaria", "An infection caused by Plasmodium parasites, usually transmitted by infected female Anopheles mosquitoes. Fever, headache and chills are common. Severe disease may cause impaired consciousness, breathing difficulty or organ failure. Suspected malaria needs prompt testing and clinical assessment.", "WHO · Malaria fact sheet"),
    "D051436": ("Chronic kidney disease", "An abnormality of kidney structure or function that persists for at least three months and has implications for health. Assessment considers the cause, glomerular filtration rate and degree of albuminuria.", "KDIGO 2024 · Clinical Practice Guideline for CKD"),
    "D009203": ("Myocardial infarction", "Acute injury to heart muscle caused by ischaemia. Diagnosis generally requires a rise or fall in cardiac troponin with at least one result above the 99th percentile and evidence of acute ischaemia. A raised troponin alone does not establish infarction.", "Fourth Universal Definition of Myocardial Infarction (2018)"),
    "D011087": ("Polycythaemia vera", "A myeloproliferative neoplasm in which the bone marrow produces excessive red blood cells. White blood cell and platelet counts can also rise. Most cases involve an acquired JAK2 variant. Increased blood viscosity contributes to the risk of thrombosis.", "MedlinePlus Genetics · Polycythemia vera"),
}
TYPES = {
    "Disease or Syndrome": "clinical", "Mental or Behavioral Dysfunction": "clinical",
    "Pathologic Function": "clinical", "Congenital Abnormality": "clinical",
    "Acquired Abnormality": "clinical", "Injury or Poisoning": "clinical",
    "Neoplastic Process": "cancer", "Sign or Symptom": "signs", "Finding": "signs",
    "Laboratory or Test Result": "signs", "Laboratory Procedure": "tests",
    "Diagnostic Procedure": "tests", "Therapeutic or Preventive Procedure": "tests",
    "Anatomical Structure": "anatomy", "Body Part, Organ, or Organ Component": "anatomy",
    "Tissue": "anatomy", "Medical Device": "tests",
}
records, by_title, links, tree, parent_paths = {}, {}, collections.defaultdict(list), {}, {}
split_space = re.compile(r"[^a-z0-9]+")
def clean(s):
    return " ".join((s or "").split())

def norm(s):
    base = "".join(c for c in unicodedata.normalize("NFKD", s.lower()) if not unicodedata.combining(c))
    for a,b in [("haem","hem"), ("aemia","emia"), ("oed","ed"), ("oesoph","esoph"), ("paed","ped"), ("gynae","gyne"), ("ischaem","ischem"), ("diarrhoea","diarrhea"), ("melaena","melena"), ("gynaeco","gyneco"), ("pnoea","pnea"), ("coeliac","celiac"), ("tumour","tumor"), ("leuka","leuk"), ("anaesth","anesth"), ("orthopaed","orthoped"), ("oestrog","estrog"), ("'",""), ("’","")]:
        base = base.replace(a,b)
    return split_space.sub(" ", base).strip()

def insert(uid, title, pack, notes, source, aliases=()):
    title, notes = clean(title), notes.strip()
    key = norm(title)
    if not key or not notes:
        return
    if key in by_title:
        existing = by_title[key]
        records[existing]["aliases"].extend(aliases)
        return existing
    records[uid] = dict(title=title, pack=pack, notes=notes, source=source, aliases=list(aliases), guide="", credit="")
    by_title[key] = uid
    return uid

def mesh_pack(trees):
    for prefix,pack in [("C23.888","signs"),("C04","cancer"),("C01","microbes"),("C","clinical"),
                        ("F03","clinical"),("E","tests"),("A","anatomy"),("G","anatomy"),
                        ("D","medicines"),("B","microbes"),("F","anatomy")]:
        if any(t.startswith(prefix) for t in trees):
            return pack

def mesh():
    for _,node in ET.iterparse(gzip.open(SRC/"desc.gz")):
        if node.tag != "DescriptorRecord":
            continue
        uid = node.findtext("DescriptorUI")
        title = node.findtext("DescriptorName/String")
        trees = [x.text for x in node.findall("TreeNumberList/TreeNumber")]
        group = mesh_pack(trees)
        if uid in {"D006529","D013163","D008551","D000568","D013610","D001919","D006396"}:
            group = "signs"
        if group=="microbes" and all(t.startswith(("B01.650","B01.050.150","B01.875","B01.715")) for t in trees):
            group = None
        preferred = node.find('./ConceptList/Concept[@PreferredConceptYN="Y"]')
        notes = clean(preferred.findtext("ScopeNote")) if preferred is not None else ""
        aliases = [t.text for t in node.findall("ConceptList/Concept/TermList/Term/String")]
        aliases += EXTRA.get(uid,"").split("|")
        source = "NLM · MeSH 2026 · " + uid
        if uid in CLINICAL:
            title,notes,credit = CLINICAL[uid]
            source = "Slashview summary · " + credit + "\nIndex · " + source
        if group and notes and not all(t.startswith("C22") for t in trees):
            if insert(uid, title, group, notes, source, aliases) == uid:
                for t in trees:
                    tree[t] = uid
                parent_paths[uid] = trees
                links[uid] += [x.text for x in node.findall("SeeRelatedList/SeeRelatedDescriptor/DescriptorReferredTo/DescriptorUI")]
        node.clear()
    for uid,trees in parent_paths.items():
        for t in trees:
            parent = tree.get(t.rpartition(".")[0])
            if parent:
                links[uid].append(parent)
                links[parent].append(uid)

def nci():
    omitted = re.compile(r'\b(?:CTCAE|AJCC|TNM|Grade [0-9]|NCI CTEP|CDISC|HPO|Questionnaire|Retired|Mouse|Murine|Canine|Rat|Feline|Dog|Monkey|NOS Coded|v[0-9]+|Severe Sepsis|Septicemia)\b', re.I)
    parents, mapped = {}, {}
    with zipfile.ZipFile(SRC/"nci.zip") as archive:
        for line in archive.open("Thesaurus.txt"):
            code,_,supers,names,definition,_,status,kind,_ = line.decode().rstrip("\r\n").split("\t")
            pack = TYPES.get(kind)
            if not pack or status or len(definition)<38:
                continue
            label,*aliases = names.split("|")
            if len(label)>112 or omitted.search(label) or "questionnaire" in definition.lower():
                continue
            if kind == "Finding" and (len(label)>60 or len(definition)<65 or re.search(r'\b(?:Stage|Grade|Positive|Negative|Assessment|Score|History|Question|Status|Response|Present|Absent|Unknown|Indeterminate|Study|Previous|Prior|Trial|Documentation)\b',label,re.I)):
                continue
            if kind == "Laboratory Procedure" and ("gene mutation" in label.lower() or "measurement" in label.lower() and len(label)>40):
                continue
            existing = by_title.get(norm(label))
            if existing and kind == "Sign or Symptom":
                records[existing]["pack"] = "signs"
            if existing and len(records[existing]["notes"])<70 and len(definition)>120:
                records[existing].update(notes=clean(definition),source="NCI Thesaurus™ · Dec 2026 · " + code + " · CC BY 4.0")
            if kind in ("Laboratory Procedure","Laboratory or Test Result"):
                aliases = [a for a in aliases if len(a)>5 and any(word in a.lower() for word in ("measurement"," test"," assay"," count"," level"))]
            mapped[code] = insert(code,label,pack,clean(definition),"NCI Thesaurus™ · Dec 2026 · " + code + " · CC BY 4.0",aliases)
            parents[code] = supers.split("|")
    for code, ids in parents.items():
        for other in ids:
            if mapped[code] and mapped.get(other):
                links[mapped[code]].append(mapped[other])
                links[mapped[other]].append(mapped[code])

class Plain(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []
    def handle_data(self,s):
        self.parts.append(s)
    def handle_starttag(self,tag,attrs):
        if tag in ("p","h2","h3","h4","br","li","tr","div"):
            self.parts.append("\n")
        if tag == "li":
            self.parts.append("• ")
    def text(self):
        return "\n".join(clean(x) for x in "".join(self.parts).splitlines() if clean(x))

def medline():
    topics, referenced = {}, []
    with zipfile.ZipFile(SRC/"med.zip") as z:
        root = ET.parse(z.open(z.namelist()[0])).getroot()
        for t in root:
            if t.get("language")!="English":
                continue
            pid = "M" + t.get("id")
            title = t.get("title")
            parser = Plain()
            parser.feed(t.findtext("full-summary") or "")
            detail = parser.text()
            if not detail:
                continue
            refs = [x.get("id") for x in t.findall("mesh-heading/descriptor") if x.get("id") in records]
            target = by_title.get(norm(title))
            if title=="A1C":
                refs = []
            if not target and len(refs)==1 and norm(title) in map(norm, records[refs[0]]["aliases"]):
                target = refs[0]
            credit = "Source: MedlinePlus, National Library of Medicine · 12 Dec 2026\n"+t.get("url")
            aliases = [x.text for x in t.findall("also-called") if x.text]
            if target and not records[target]["guide"]:
                records[target].update(guide=detail,credit=credit)
                records[target]["aliases"].extend([title]+aliases)
            else:
                target = insert(pid,title,"tests" if title=="A1C" else records[refs[0]]["pack"] if refs else "clinical",detail,credit,aliases)
            if target:
                topics[pid] = target
                referenced.append((target, ["M"+x.get("id") for x in t.findall("related-topic")]))
                for other in refs:
                    links[target].insert(0,other)
                    links[other].insert(0,target)
    for uid,ids in referenced:
        links[uid] = [topics[x] for x in ids if x in topics] + links[uid]
    for t in ET.parse(SRC/"genetics.xml").getroot():
        if not t.tag.endswith("}health-condition-summary"):
            continue
        title = t.findtext("{*}name")
        desc = next((x for x in t.findall("{*}text-list/{*}text") if x.findtext("{*}text-role")=="description"),None)
        if desc is None:
            continue
        detail = "\n".join(clean("".join(p.itertext())) for p in desc.findall("{*}html/{*}p"))
        if not detail:
            continue
        credit = "Source: MedlinePlus, National Library of Medicine · Genetics\n" + t.findtext("{*}ghr-page")
        aliases = [x.text for x in t.findall("{*}synonym-list/{*}synonym") if x.text]
        target = by_title.get(norm(title))
        if target and not records[target]["guide"]:
            records[target].update(guide=detail,credit=credit)
            records[target]["aliases"].extend(aliases)
        elif not target:
            target = insert("G"+t.get("id"),title,"genetics",detail,credit,aliases)
        for k in t.findall("{*}db-key-list/{*}db-key"):
            ref = k.findtext("{*}key")
            if k.findtext("{*}db")=="MeSH" and ref in records:
                links[target].append(ref)
                links[ref].append(target)

def sha(data):
    return hashlib.sha256(data).hexdigest()

def build(pack,folder):
    path = folder / (pack+".db")
    db = sqlite3.connect(path)
    db.executescript("""
        PRAGMA user_version=1;
        CREATE TABLE entries (id TEXT PRIMARY KEY, title TEXT, aliases TEXT, notes TEXT, source TEXT, guide TEXT, credit TEXT, related TEXT);
        CREATE TABLE lookup (id TEXT, title TEXT, term TEXT, names TEXT);
    """)
    for uid,row in sorted(records.items(),key=lambda kv: norm(kv[1]["title"])):
        if row["pack"]!=pack:
            continue
        title = row["title"]
        terms = {norm(title):title}
        for alias in row["aliases"]:
            key = norm(alias)
            if key and len(alias)<=115:
                terms.setdefault(key,clean(alias))
        aliases = [v for v in list(terms.values())[1:] if "," not in v and norm(v)!=norm(title)+"s" and len(v)<65]
        related = [x for x in dict.fromkeys(links[uid]) if x in records and x!=uid]
        related.sort(key=lambda x:records[x]["pack"]!=pack)
        db.execute("INSERT INTO entries VALUES (?,?,?,?,?,?,?,?)",(uid,title," · ".join(aliases[:5]),row["notes"],row["source"],row["guide"],row["credit"]," ".join(related[:8])))
        db.execute("INSERT INTO lookup VALUES (?,?,?,?)",(uid,title,norm(title),"|"+"|".join(terms)+"|"))
    db.execute("CREATE INDEX sorted ON lookup(term)")
    db.commit()
    count = db.execute("SELECT count(*) FROM entries").fetchone()[0]
    assert db.execute("PRAGMA integrity_check").fetchone()[0]=="ok" and count>100
    db.close()
    raw = path.read_bytes()
    data = gzip.compress(raw, compresslevel=9,mtime=0)
    name = pack+"-"+sha(data)[:12]+".db.gz"
    (OUT / name).write_bytes(data)
    print(pack,count,len(data),len(raw),flush=True)
    return dict(key=pack,title=PACKS[pack],count=count,file=name,bytes=len(data),size=len(raw),sha256=sha(raw),compressed=sha(data))

def bedside():
    respiratory = "Clinical Methods · Ch 11 · NCBI Bookshelf NBK213"
    cardiac = "MSD Manual Professional · Cardiovascular Examination"
    meningeal = "MSD Manual Professional · Overview of Meningitis"
    calcium = "Endotext · Hypocalcemia · NCBI Bookshelf NBK279022"
    items = [
        ("Dyspnea","A subjective sense of breathing discomfort, often described as air hunger, chest tightness or increased effort. Ask about onset, exertion and changes with posture or sleep. The experience may be severe even when the respiratory rate is normal.",respiratory,["Dyspnoea"]),
        ("Orthopnea","Breathlessness that develops on lying flat and improves when sitting or standing. Ask whether the patient sleeps propped up and whether this has recently changed.",respiratory,["Orthopnoea"]),
        ("Paroxysmal nocturnal dyspnoea","An episode of breathlessness that wakes someone after a period of sleep. They may need to sit upright or leave the bed to recover. The delay after falling asleep helps distinguish it from orthopnoea.",respiratory,["PND"]),
        ("Murphy sign","A patient abruptly stops breathing in because pressure beneath the right costal margin produces pain as the gallbladder descends. This supports acute cholecystitis in the appropriate clinical setting. Absence of the sign cannot exclude it.","MSD Manual Professional · Acute Cholecystitis",["Murphy’s sign"]),
        ("Kernig sign","With the hip flexed, extension of the knee produces pain or resistance from meningeal irritation. Sensitivity is limited, so an absent response cannot exclude meningitis.",meningeal,["Kernig’s sign"]),
        ("Brudzinski sign","Passive neck flexion elicits involuntary flexion of the hips and knees in a supine patient. It can occur with meningeal irritation. A negative finding does not rule out meningitis.",meningeal,["Brudzinski’s sign"]),
        ("Chvostek sign","Tapping over the facial nerve evokes a brief contraction on the same side of the face. This can reflect increased neuromuscular excitability in hypocalcaemia but also occurs in some healthy people.",calcium,["Chvostek’s sign"]),
        ("Trousseau sign","A characteristic carpal spasm follows sustained inflation of a blood pressure cuff above systolic pressure. It suggests latent tetany, often from hypocalcaemia. The similarly named Trousseau syndrome describes an association between thrombosis and cancer.",calcium,["Trousseau’s sign","Latent tetany sign"]),
        ("Romberg sign","Balance deteriorates markedly with eye closure in someone able to stand with feet together while looking ahead. Removing vision can reveal impaired position sense. The examiner must guard against a fall.","NCBI MedGen · C0240914",["Romberg’s sign","Romberg test"]),
        ("Asterixis","Brief interruptions of sustained muscle contraction produce irregular flapping movements, often visible with the arms extended and wrists bent back. This form of negative myoclonus may accompany hepatic or other metabolic encephalopathy.","MSD Manual Professional · Myoclonus and Portosystemic Encephalopathy",["Flapping tremor","Liver flap"]),
        ("Kussmaul sign","Jugular venous pressure rises or fails to fall during spontaneous inspiration. This suggests restricted right-sided cardiac filling, as may occur with constrictive pericarditis.",cardiac,["Kussmaul’s sign"]),
        ("Pulsus paradoxus","Systolic arterial pressure falls more than usual during inspiration, sometimes causing the palpable pulse to weaken noticeably. Cardiac tamponade and severe airflow obstruction are important causes.",cardiac,["Paradoxical pulse"]),
    ]
    for i,(title,body,source,aliases) in enumerate(items):
        uid = insert("S%03d"%i,title,"signs",body,source,aliases)
        records[uid].update(notes=body,source="Slashview summary · "+source,pack="signs")
    for cluster in [items[0:3],items[4:6],items[6:8],items[10:12]]:
        ids = [by_title[norm(item[0])] for item in cluster]
        for uid in ids:
            links[uid] = ids + links[uid]

for name,digest in PINS.items():
    assert sha((SRC/name).read_bytes())==digest, name
mesh()
nci()
medline()
bedside()
print("Entries",len(records),"with extended summaries",sum(bool(r["guide"]) for r in records.values()),flush=True)
with tempfile.TemporaryDirectory() as temp:
    meta=[build(key,Path(temp)) for key in PACKS]
META.write_text(json.dumps(meta,indent=2,ensure_ascii=False)+"\n")
