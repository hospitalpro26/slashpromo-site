"""Build the offline Internal Medicine library from source-linked reference IDs.
No private book or station text is needed by the release build.
"""
import collections
import gzip
import hashlib
import json
import re
import sqlite3
import tempfile
from pathlib import Path
from medical_reference import norm

SCRIPTS = Path(__file__).resolve().parent
INDEX = SCRIPTS / "medicine-index"
ROOT = SCRIPTS.parent
DEST = ROOT / "android/dictionary"
META = ROOT / "android/app/src/main/res/raw/medical_dictionary.json"
GROUPS = dict(clinical="Diseases & conditions", signs="Signs, symptoms & findings",
              medicines="Drugs & substances", tests="Investigations & procedures",
              microbes="Organisms & infections", cancer="Tumours & oncology",
              genetics="Genetic conditions")
STUDY = dict(T="TOACS", P="TOACS at Your Tips", S="Short Cases", L="Long Cases",
             R="DRs Clinical", C="CMDT 2026", O="Oxford Clinical Medicine",
             D="Davidson’s", Q="MRCP2", M="Drugs & Dosages")
EXTRA = {
    "anti bacterial agents": ["Antibiotics","Antibiotic","Antibacterial agents"],
    "anti inflammatory agents non steroidal": ["NSAID","NSAIDs","Nonsteroidal anti-inflammatory drugs"],
    "tuberculosis pulmonary": ["Pulmonary TB","PTB","Pulmonary tuberculosis","Lung TB"],
    "acetaminophen": ["Paracetamol","APAP"],
    "albuterol": ["Salbutamol"], "rifampin": ["Rifampicin"],
    "blood glucose": ["Blood sugar"], "breathing problems": [],
    "lupus": [], "wheezing stridor": [], "rales": ["Crackles","Crepitations"],
    "hemoptysis": ["Coughing up blood"], "pleurisy": ["Pleuritis"],
    "dyspnea": ["Breathlessness", "Shortness of breath", "SOB"],
    "syncope": ["Fainting"], "abdominal pain": ["Bellyache"],
    "digital clubbing": ["Finger clubbing", "Clubbing", "Nail clubbing"],
    "dysphagia": ["Difficulty swallowing"], "jaundice": ["Icterus"],
    "chest pain": [], "anemia": [], "fever": ["Pyrexia"],
    "wheezing": ["Wheeze"],
    "hematuria": ["Blood in urine"], "seizure": ["Seizures"],
    "diabetes mellitus": ["Diabetes", "DM"], "palpitation": ["Palpitations"],
    "pruritus": ["Itching"], "edema": ["Swelling"], "ascites": [],
    "pallor": ["Paleness"], "hypoxia": [], "orthopnea": [],
    "pulmonary tuberculosis": ["PTB", "Lung TB", "Pulmonary TB"],
}


def sha(payload):
    return hashlib.sha256(payload).hexdigest()


def read_pack(meta):
    data = (DEST / meta["file"]).read_bytes()
    if sha(data) != meta["compressed"]:
        raise ValueError(meta["file"])
    raw = gzip.decompress(data)
    if sha(raw) != meta["sha256"]:
        raise ValueError(meta["key"])
    db = sqlite3.connect(":memory:")
    db.deserialize(raw)
    out = list(db.execute("SELECT e.*,l.term,l.names FROM entries e JOIN lookup l USING(id)"))
    assert len(out) == meta["count"]
    db.close()
    return out


def words(s):
    return tuple(sorted(norm(s).split()))


def add_names(row, names, display=True):
    known = set(row[9].strip("|").split("|"))
    displayed = row[2].split(" · ") if row[2] else []
    for name in names:
        key = norm(name)
        if not key or key == row[8]:
            continue
        if key not in known:
            row[9] += key + "|"
            known.add(key)
        if display and key not in {norm(x) for x in displayed}:
            displayed.append(name)
    row[2] = " · ".join(displayed)


def make_rows(old, base):
    selected = dict(x.split() for x in (INDEX / "sources.tsv").read_text().splitlines())
    labels = collections.defaultdict(set)
    links = {}
    output = {}
    titles = {}
    primary = {}
    existing = {}
    mappings = {}
    for row in read_pack(old):
        key, title, aliases, notes, specialty, guide, credit, related, term, names = row
        output[key] = [*row, " " + norm(notes) + " "]
        titles[term] = key
        primary[words(title)] = key
        for name in aliases.split(" · "):
            if len(norm(name)) > 5 and norm(name) not in {"pulmonary tuberculosis","hepatocellular carcinoma","pulmonary embolism"}:
                existing[norm(name)] = key

    vocab = {}
    for pack in base:
        if pack["key"] not in GROUPS:
            continue
        for rec in read_pack(pack):
            vocab[rec[0]] = (pack["key"], rec)
    drugs = json.loads((INDEX / "medicines.json").read_text())
    clinical = json.loads((INDEX / "clinical.json").read_text())
    for item in drugs:
        if item.get("id"):
            selected.setdefault(item["id"], "")
    # Keep the established profile and saved ID for a shared headword. Prefer natural
    # order over inverted indexing headings only for matching word sets with a direct alias.
    for key in sorted(selected, key=lambda k: ("," in vocab[k][1][1], k)):
        group, record = vocab[key]
        _, title, aliases, notes, source, guide, credit, related, term, names = record
        uid = titles.get(term) or existing.get(term)
        if term in {"hepatitis a infection","hepatitis b infection","hepatitis c infection",
                    "hepatitis d infection","hepatitis e infection"}:
            uid = titles.get(term.removesuffix(" infection"), uid)
        if term == "lupus":
            uid = titles.get("systemic lupus erythematosus",uid)
        if term == "breathing problems":
            uid = titles.get("dyspnea",uid)
        if key == "C206672":
            continue
        if not uid and "," in title and words(title) in primary:
            other = primary[words(title)]
            if "|" + output[other][8] + "|" in names:
                uid = other
        if not uid and term.endswith("s") and term[:-1] in titles and "|" + term[:-1] + "|" in names:
            uid = titles[term[:-1]]
        if uid:
            mappings[key] = uid
            labels[uid].update(selected[key])
            add_names(output[uid], [title], False)
            continue
        uid = "SV" + key
        mappings[key] = uid
        titles[term] = uid
        primary[words(title)] = uid
        labels[uid].update(selected[key])
        # A search term in a thesaurus can mean a narrower concept. Keep indexed
        # terms separate from the actual definition and avoid broad keyword lists.
        candidates = EXTRA.get(term, [v for v in aliases.split(" · ") if v and "/" not in v
                                     and norm(v) != term+"s" and len(norm(v)) >= 3])
        if source.startswith("Source: MedlinePlus"):
            notes = re.sub(r"\b(?:9-1-1|911)\b", "local emergency services", notes)
        if term in {"blood glucose", "serum albumin", "blood urea nitrogen"}:
            group = "tests"
        row = [uid, title, "", notes, GROUPS[group], "", source, "", term, "|"+term+"|", ""]
        add_names(row, candidates[:5])
        if "," in title:
            natural = [a for a in names.strip("|").split("|") if words(a)==words(title) and a!=term]
            add_names(row,[a.capitalize() for a in natural[:1]])
        # Keep unambiguous order variants in the local lookup index.
        add_names(row, [a for a in names.strip("|").split("|") if words(a) == words(term)], False)
        output[uid] = row
        links[uid] = related.split()

    for item in drugs + clinical:
        term = norm(item["title"])
        uid = mappings.get(item.get("id")) or titles.get(term)
        if not uid:
            uid = "SVX-" + item["key"]
            assert uid not in output and term
            titles[term] = uid
            output[uid] = [uid, item["title"], "", item["meaning"], GROUPS[item.get("group", "medicines")],
                           "", item["credit"], "", term, "|"+term+"|", ""]
        else:
            row = output[uid]
            if uid.startswith("IM"):
                raise ValueError("Attempted profile replacement: "+uid)
            # Separate indications or forms of the same drug retain their own context.
            note = item["meaning"]
            if row[5]:
                row[5] += "\n\n" + item["title"] + " — " + note
                row[6] += "\n" + item["credit"]
            elif uid.startswith("SVX-"):
                row[5] = note
                row[6] += "\n" + item["credit"]
            else:
                row[5] = item["title"] + " — " + note
                row[6] += "\n" + item["credit"]
        labels[uid].update(item.get("refs","M"))
        add_names(output[uid], [item["title"], *item["aliases"]])
    for uid,row in output.items():
        targets = dict.fromkeys(mappings[k] for k in links.get(uid,[]) if k in mappings and mappings[k]!=uid)
        row[7] = " ".join(list(targets)[:5])
        if labels[uid]:
            refs = " · ".join(name for k,name in STUDY.items() if k in labels[uid])
            row[6] = "Study sources · "+refs+"\n"+row[6]
        if uid.startswith("SV"):
            row[10] = " "+norm(row[3]+" "+row[5])+" "
        assert row[1].strip() and row[3].strip() and row[6].strip() and row[8] == norm(row[1])
    assert len(output) == len({r[8] for r in output.values()})
    assert sum(k.startswith("IM") for k in output)==500
    print("Study sources",collections.Counter(k for s in labels.values() for k in s))
    return sorted(output.values(),key=lambda r:r[8])


def extend_clinical(rows):
    """Keep stable saved IDs. Add original definitions and reviewed search names."""
    index = {r[0]:r for r in rows}
    # RPR and VDRL are distinct nontreponemal tests. Transfer the misplaced name.
    rpr = index["SVC74716"]
    name = "Venereal Disease Research Laboratory Test"
    rpr[2] = " · ".join(s for s in rpr[2].split(" · ") if s != name)
    rpr[9] = rpr[9].replace("|"+norm(name)+"|", "|")
    for rec in json.loads((INDEX/"drs-clinical.json").read_text()):
        uid, title = rec["id"], rec["title"]
        pages = ", ".join(str(p) for p in rec["pages"])
        source = "DRs Clinical · pp. "+pages
        if uid in index:
            row = index[uid]
            assert title == row[1] and "meaning" not in rec
            row[6] = "Study sources · "+source+"\n"+row[6]
        else:
            assert uid.startswith("SVDX-") and rec["meaning"] and rec["url"].startswith("https://")
            term = norm(title)
            credit = "Study sources · "+source+"\nSlashview study definition\n"+rec["url"]
            row = [uid,title,"",rec["meaning"],GROUPS[rec["group"]],"",credit,"",
                   term,"|"+term+"|"," "+norm(rec["meaning"])+" "]
            index[uid] = row
        add_names(row,rec["aliases"])
    assert len(index) == len({r[8] for r in index.values()})
    return sorted(index.values(),key=lambda r:r[8])


def build():
    catalog = json.loads(META.read_text())
    internal, *base = catalog
    prior = internal
    while prior["file"] != "internal-a8ca20a44956.db.gz":
        prior = prior["previous"]
    old = prior["previous"]
    assert old["file"] == "internal-8a95dd1b3b95.db.gz"
    rows = extend_clinical(make_rows(old,base))
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "medicine.db"
        db = sqlite3.connect(path)
        db.executescript("""
          PRAGMA user_version=1;
          CREATE TABLE entries(id TEXT PRIMARY KEY,title TEXT,aliases TEXT,notes TEXT,
             source TEXT,guide TEXT,credit TEXT,related TEXT);
          CREATE TABLE lookup(id TEXT PRIMARY KEY,title TEXT,term TEXT UNIQUE,names TEXT,
             specialty TEXT,presentation TEXT);
          CREATE INDEX by_specialty ON lookup(specialty,term);
        """)
        with db:
            db.executemany("INSERT INTO entries VALUES(?,?,?,?,?,?,?,?)",(row[:8] for row in rows))
            db.executemany("INSERT INTO lookup VALUES(?,?,?,?,?,?)",
                           ((r[0],r[1],r[8],r[9],r[4],r[10]) for r in rows))
        assert db.execute("PRAGMA integrity_check").fetchone()[0] == "ok"
        db.close()
        raw = path.read_bytes()
    data = gzip.compress(raw, compresslevel=9, mtime=0)
    filename = "internal-"+sha(data)[:12]+".db.gz"
    (DEST/filename).write_bytes(data)
    meta = dict(key="internal",title="Internal Medicine",count=len(rows),file=filename,bytes=len(data),
                size=len(raw),sha256=sha(raw),compressed=sha(data),
                specialties=dict(sorted(collections.Counter(r[4] for r in rows).items())))
    print(meta)
    meta["previous"] = prior
    META.write_text(json.dumps([meta,*base],ensure_ascii=False,indent=2)+"\n")


if __name__ == "__main__":
    build()
