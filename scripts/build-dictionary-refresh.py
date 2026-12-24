"""Run from the repository root after adding content-addressed dictionary archives and updating the raw indexes."""
import json, hashlib, re
from pathlib import Path

target = Path('android/dictionary/refresh-v1.json')
original = json.loads(target.read_text()) if target.exists() else {}
out = {'version': 1}
for kind, folder in [('medical', 'dictionary'), ('english', 'lexicon')]:
    records = json.loads(Path(f'android/app/src/main/res/raw/{kind}_dictionary.json').read_text())
    previous = {p['file']: p for p in original.get(kind, [])}
    assert len({r['key'] for r in records}) == len(records) > 0
    if previous:
        assert {r['key'] for r in records} == {r['key'] for r in previous.values()}, 'new category needs app support'
    for row in records:
        row.pop('previous', None)
        digest = row['compressed'] if kind == 'medical' else row['sha256']
        assert re.fullmatch('[a-z0-9]+-[a-f0-9]{12}\\.db\\.gz', row['file'])
        assert row['file'] == row['key'] + '-' + digest[:12] + '.db.gz'
        old = previous.get(row['file'])
        if old:
            assert {**row, 'revision': old['revision']} == old, 'rebuild changed archives under a new name'
            row['revision'] = old['revision']
        else:
            data = (Path('android') / folder / row['file']).read_bytes()
            assert len(data) == row['bytes'] and hashlib.sha256(data).hexdigest() == digest
            row['revision'] = 'main'
    out[kind] = records
target.write_text(json.dumps(out, ensure_ascii=False, indent=2) + '\n')
