"""Verify every record, attribution, cross-link and original bookmark target offline."""
import collections
import gzip
import hashlib
import json
from pathlib import Path
import sqlite3
from medical_reference import norm

root = Path(__file__).resolve().parents[1]
catalog = json.loads((root/'android/app/src/main/res/raw/medical_dictionary.json').read_text())
assert len(catalog) == 9

def open_pack(p):
    archive=(root/'android/dictionary'/p['file']).read_bytes()
    assert len(archive)==p['bytes'] and hashlib.sha256(archive).hexdigest()==p['compressed']
    data=gzip.decompress(archive)
    assert len(data)==p['size'] and hashlib.sha256(data).hexdigest()==p['sha256']
    db=sqlite3.connect(':memory:')
    db.deserialize(data)
    assert db.execute('PRAGMA integrity_check').fetchone()==('ok',)
    assert db.execute('PRAGMA user_version').fetchone()==(1,)
    assert db.execute('SELECT count(*) FROM entries').fetchone()[0]==p['count']
    assert db.execute('SELECT count(*) FROM lookup').fetchone()[0]==p['count']
    return db

pack=catalog[0]
db=open_pack(pack)
prior=open_pack(pack['previous'])
before={r[0]:r[1:6] for r in prior.execute('SELECT * FROM entries')}
classic=open_pack(pack['previous']['previous'])
assert len(before)==13774 and classic.execute("SELECT count(*) FROM entries").fetchone()[0]==500
classic.close()
entries={r[0]:r[1:] for r in db.execute('SELECT * FROM entries')}
for k,v in before.items():
    assert entries[k][0]==v[0] and entries[k][2:5]==v[2:5]
    old={s for s in v[1].split(' · ') if s}
    if k=="SVC74716":
        old.discard("Venereal Disease Research Laboratory Test")
    assert old.issubset(entries[k][1].split(' · '))
new=json.loads((root/'scripts/medicine-index/drs-clinical.json').read_text())
assert len(entries)==len(before)+sum('meaning' in e for e in new)
for e in new:
    record=entries[e['id']]
    assert e['title']==record[0] and 'DRs Clinical' in record[5]
    assert all(norm(a) in {norm(n) for n in record[1].split(' · ')} for a in e['aliases'])
assert len(entries)==pack['count']
assert len(set(norm(row[0]) for row in entries.values()))==len(entries)
assert collections.Counter(r[3] for r in entries.values()) == pack['specialties']
indexed=set()
names=set()
for uid,title,term,aliases,specialty,presentation in db.execute('SELECT * FROM lookup'):
    indexed.add(uid)
    entry=entries[uid]
    assert entry[0]==title and term==norm(title) and entry[3]==specialty
    assert '|'+term+'|' in aliases and entry[2].strip() and entry[5].strip()
    assert uid in before or entry[5].startswith('Study sources · ')
    assert uid in before or uid.startswith('SV')
    assert all(link in entries and link!=uid for link in entry[6].split())
    assert presentation.startswith(' ') and presentation.endswith(' ')
    assert not any(x in entry[5] for x in ['file://','/workspace/','workers.dev','/mnt/data','@'])
    assert all(t in aliases for t in ['|'+norm(a)+'|' for a in entry[1].split(' · ') if a])
    names.update(aliases.strip('|').split('|'))
assert indexed==set(entries)
for src in ['medicines','clinical']:
    for item in json.loads((root/'scripts/medicine-index'/(src+'.json')).read_text()):
        assert norm(item['title']) in names, item['title']
for p in catalog[1:]:
    base=open_pack(p)
    assert not set(entries).intersection(x[0] for x in base.execute('SELECT id FROM entries'))
    base.close()
print('PASS',len(entries),'entries,',len(names),'indexed names and spellings,',len(before),'preserved existing IDs, all 8 companion packs')
