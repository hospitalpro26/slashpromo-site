#!/usr/bin/env python3
"""Fail when a deployed clinical station loses its drug-reference mapping."""
import json
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
assets=ROOT/'android/app/src/main/assets'
data=json.loads((ROOT/'android/app/src/main/res/raw/drugs_dosages.json').read_text())
report=json.loads((ROOT/'docs/slashview/drugs-toacs-coverage.json').read_text())
conditions={c['id']:c for c in data['conditions']}
mappings={}
for row in report['mappings']:
    key=(row['asset'],row['stationId'])
    assert key not in mappings, f'Duplicate mapping: {key}'
    assert row['conditionIds'] and set(row['conditionIds']) <= conditions.keys(), row
    source=assets/row['asset']
    assert source.exists(), f'Source asset missing: {source}'
    assert row['stationId'] in {s['id'] for s in json.loads(source.read_text())}, row
    mappings[key]=row['conditionIds']
exclusions={('toacs-xray.json','SV-TOACS-XR-007'):'Normal radiograph; no disease-specific medication'}
packs='gastroenterology endocrinology rheumatology hematology neurology nephrology infectious toxicology miscellaneous tipsneurology tipsnephrology tipsinfectious tipsemergencies clinicalresp clinicalrespsectionb clinicalcardio ecg brainct brainmri chestct renalct hepatobiliaryct skull hands spine spinemri xray'.split()
required=['toacs.json']+[f'toacs-{p}.json' for p in packs]
total=0
for name in required:
    for station in json.loads((assets/name).read_text()):
        key=(name,station['id']);total+=1
        assert key in mappings or key in exclusions, f'Uncovered clinical station: {key}'
# Prevent conflating cyanide-antidote gram doses with IM vitamin B12 replacement.
assert conditions['tox-cyanide']['regimens'][0]['drugId']=='hydroxocobalamin-cyanide'
assert conditions['neuro-b12-myelopathy']['regimens'][0]['drugId']=='hydroxocobalamin'
print(f'PASS: {total-len(exclusions)}/{total-len(exclusions)} disease stations mapped across {len(required)} clinical packs; 1 normal-image exclusion')
print(f'Additional hepatology/TB mappings: {len(mappings)-(total-len(exclusions))}')
