"""Validate authored content, answer keys, coverage and attribution before packaging."""
import json
from pathlib import Path
A=Path('android/app/src/main/assets')
expected={'tbmcqs':100,'tbtopics':50,'tbextra':16,'tbguides':5,'tbradiology':7}
ids=set()
for cat,count in expected.items():
 cards=json.loads((A/f'toacs-{cat}.json').read_text())
 assert len(cards)==count,(cat,len(cards))
 assert len({c['title'] for c in cards})==count
 for c in cards:
  assert c['id'] not in ids;ids.add(c['id'])
  assert c['title'] and c['scenario'] and c['system'] and 'https://' in c['guideline']
  assert all(q['question'] and q['answer'] for q in c['questions'])
  if cat=='tbmcqs':
   opts=c['options'];assert len(opts)==4 and sum(o['correct'] for o in opts)==1
   assert len({o['text'] for o in opts})==4 and c['explanation']
  if cat in {'tbtopics','tbextra'}:
   assert len(c['questions'])==4 and len(c['challenge'])>=4
   assert {o['correct'] for o in c['challenge']}=={True,False}
   assert len({o['text'] for o in c['challenge']})==len(c['challenge'])
  if cat=='tbradiology':
   assert (A/c['xrayImage']).is_file() and 'creativecommons.org' in c['xrayCredit']
   assert len(c['questions'])==4 and sum(q['marks'] for q in c['questions'])==10
print('PASS TB content counts, unique identities, answer keys, topic games and radiology attribution')
