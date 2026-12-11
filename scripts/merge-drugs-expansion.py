#!/usr/bin/env python3
"""Rebuild the reviewed TOACS expansion over its unchanged Build 146 baseline."""
import json, subprocess
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
PATH='android/app/src/main/res/raw/drugs_dosages.json'
BASE='ff75c50f21d61c532aa473123a18c6a5f724f3b1'
data=json.loads(subprocess.check_output(['git','show',f'{BASE}:{PATH}'],cwd=ROOT))
parts=[(f.stem,json.loads(f.read_text())) for f in sorted((ROOT/'scripts/drugs-expansion').glob('*.json'))]
prefer={'aspirin':'neuro-renal','ceftriaxone':'neuro-renal','dexamethasone':'neuro-renal','immunoglobulin-iv':'neuro-renal','furosemide':'neuro-renal','octreotide':'imaging','zoledronic-acid':'imaging','cefazolin':'infection','enoxaparin':'gastro','rituximab':'endo-rheum-hem','azithromycin':'infection','acetylcysteine':'emergencies'}
coverage=[]
for name,part in parts:
 if name=='emergencies':
  for drug in part['drugs']:
   if drug['id']=='hydroxocobalamin':drug['id']='hydroxocobalamin-cyanide'
  for c in part['conditions']:
   for r in c['regimens']:
    if r['drugId']=='hydroxocobalamin':r['drugId']='hydroxocobalamin-cyanide'
 part['conditions']=[c for c in part['conditions'] if c['id']!='hem-lead-poisoning']
 for item in part.get('coverage',[]):
  item['conditionIds']=[{'hem-lead-poisoning':'tox-lead','cp-rheumatic-fever':'infect-rheumatic-fever'}.get(i,i) for i in item['conditionIds']]
  coverage.append(item)
 for key in ['systems','sources','drugs','conditions']:
  index={x['id']:x for x in data[key]}
  for item in part[key]:
   old=index.get(item['id'])
   if old is None:data[key].append(item);index[item['id']]=item
   elif key=='drugs':
    refs=sorted(set(old['sourceIds']+item['sourceIds']))
    if prefer.get(item['id'])==name:old.update(item)
    old['sourceIds']=refs
   elif key=='conditions':raise ValueError('Duplicate condition '+item['id'])
   elif key=='sources' and old['url']!=item['url']:raise ValueError('Conflicting source '+item['id'])
# Keep only referenced sources; redundant sources may have supported a removed duplicate.
used=set()
for key in ['drugs','conditions']:
 for item in data[key]:
  used.update(item['sourceIds'])
  for r in item.get('regimens',[]):used.update(r['sourceIds'])
data['sources']=[s for s in data['sources'] if s['id'] in used]
data['reviewedAt']='2026-12-12'
data['scope']='Adult reference expanded across TOACS clinical topics, with indication-specific drug regimens and procedural or specialist treatment plans. Not a complete formulary or a substitute for local prescribing protocols. Check formulation, allergies, pregnancy, organ function and interactions. Source consultation is not independent clinician approval; paediatric regimens are not included.'
# Source date pertains to this expansion; original entries retain their source attribution.
data['coverageSummary']={'baselineConditions':19,'conditions':len(data['conditions']),'drugs':len(data['drugs'])}
(ROOT/PATH).write_text(json.dumps(data,indent=2,ensure_ascii=False)+'\n')
# Coalesce mappings when a station has more than one relevant disease.
merged={}
for row in coverage:
 key=(row['asset'],row['stationId'])
 merged.setdefault(key,set()).update(row['conditionIds'])
coverage=[dict(asset=a,stationId=s,conditionIds=sorted(v)) for (a,s),v in sorted(merged.items())]
(ROOT/'docs/slashview/drugs-toacs-coverage.json').write_text(json.dumps({'baselineCommit':BASE,'mappings':coverage},indent=2)+'\n')
print(f"Merged {len(data['conditions'])} conditions, {len(data['drugs'])} medicines, {sum(len(c['regimens']) for c in data['conditions'])} regimens; {len(coverage)} station mappings")
