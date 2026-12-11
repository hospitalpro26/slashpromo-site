#!/usr/bin/env python3
"""Check referential integrity and coverage of the adult medication reference."""
import json
from pathlib import Path
from urllib.parse import urlparse

ROOT = Path(__file__).resolve().parents[1]
data = json.loads((ROOT / 'android/app/src/main/res/raw/drugs_dosages.json').read_text())
assert data['schemaVersion'] == 1
assert data['audience'] == 'Adults (18+)'
assert data['scope'].strip()
from datetime import date
date.fromisoformat(data['reviewedAt'])

def indexed(key):
    items = data[key]
    assert items, f'{key} is empty'
    result = {item['id']: item for item in items}
    assert len(result) == len(items), f'Duplicate {key} ID'
    return result

systems, conditions, drugs, sources = [indexed(key) for key in ('systems', 'conditions', 'drugs', 'sources')]
for source in sources.values():
    parsed = urlparse(source['url'])
    assert parsed.scheme == 'https' and parsed.netloc, source
    assert source['title'].strip(), source

def citations(item):
    assert item.get('sourceIds'), f'Missing sources: {item}'
    assert set(item['sourceIds']) <= sources.keys(), f'Unknown source: {item}'

used_drugs, used_systems, used_sources = set(), set(), set()
regimen_count = 0
for condition in conditions.values():
    assert condition['systemId'] in systems
    used_systems.add(condition['systemId'])
    assert condition['name'].strip() and condition['overview'].strip()
    assert condition['approach'] and condition['redFlags']
    assert isinstance(condition['regimens'], list)
    if not condition['regimens'] or 'nonDrugManagement' in condition:
        plan = condition.get('nonDrugManagement')
        assert isinstance(plan, str) and plan.strip(), f'Missing explicit management plan: {condition["id"]}'
    citations(condition)
    used_sources.update(condition['sourceIds'])
    for regimen in condition['regimens']:
        assert regimen['drugId'] in drugs, regimen
        used_drugs.add(regimen['drugId'])
        for key in ('role', 'dose', 'route', 'frequency', 'duration', 'maxDose'):
            assert isinstance(regimen[key], str) and regimen[key].strip(), (condition['id'], key)
        assert isinstance(regimen['notes'], list)
        citations(regimen)
        used_sources.update(regimen['sourceIds'])
        regimen_count += 1
for drug in drugs.values():
    for key in ('name', 'drugClass', 'summary', 'contraindications', 'interactions', 'renal', 'hepatic', 'pregnancy', 'monitoring'):
        assert isinstance(drug[key], str) and drug[key].strip(), (drug['id'], key)
    citations(drug)
    used_sources.update(drug['sourceIds'])
assert used_drugs == drugs.keys(), 'A drug has no linked indication'
assert used_systems == systems.keys(), 'An empty system is shown'
assert used_sources == sources.keys(), 'Unused or omitted source'
print(f'PASS: {len(systems)} systems, {len(conditions)} conditions, {len(drugs)} drugs, {regimen_count} indication-specific regimens; all references resolve')
print('Structural verification only; prescribing details require source review.')
