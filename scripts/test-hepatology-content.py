"""Release gate: inventory, reproducibility, answer keys, recall games and source dates."""
import importlib.util
import json
from pathlib import Path
root=Path(__file__).resolve().parents[1]
spec=importlib.util.spec_from_file_location('hep_authoring',root/'scripts/hepatology/build.py')
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)
expected=module.compile_packs(write=False)
ids=set();stems=set();topics=0;unique_mcqs=0
for cat,generated in expected.items():
 path=root/f'android/app/src/main/assets/toacs-{cat}.json'
 cards=json.loads(path.read_text())
 assert cards==generated, f'{cat}: regenerate authored pack'
 assert path.stat().st_size<4*1024*1024
 assert len(cards)<1000
 for card in cards:
  assert card['id'] not in ids;ids.add(card['id'])
  assert card['title'] and card['system'] and card['scenario']
  assert 'https://' in card['guideline'] and '1 December 2026' in card['guideline']
  assert card['questions'] and all(q['question'].strip() and q['answer'].strip() for q in card['questions'])
  if card['kind']=='mcq':
   choices=card['options']
   assert len(choices)==4 and sum(c['correct'] for c in choices)==1
   assert len({c['text'].strip().casefold() for c in choices})==4
   assert card['explanation'].strip()
   if cat!='hepmixed':
    # The same core clinical concept may appear in different disease banks, but
    # exact stems within a bank must not duplicate one another.
    key=(cat,card['scenario'].casefold());assert key not in stems;stems.add(key);unique_mcqs+=1
   else: assert card['sourceId'] in {x['id'] for p in expected.values() for x in p if x['kind']=='mcq'}
  else:
   topics+=1;game=card['challenge']
   assert len(game)>=4 and {g['correct'] for g in game}=={True,False}
   assert len({g['text'] for g in game})==len(game)
   assert all(g['explanation'] for g in game)
 if cat!='hepmixed':
  assert sum(c['kind']=='topic' for c in cards)==7
  assert any('Treatment' in c['title'] for c in cards)
  assert any(c.get('section')=='guidelines' for c in cards)
  if cat in ('hepa','hepb','hepc','hepd','hepe'): assert any(c.get('section')=='pregnancy' for c in cards)
assert topics==175 and unique_mcqs==725 and len(expected['hepmixed'])==100
# Regression guards against unsafe/outdated teaching shortcuts.
text=json.dumps(expected,ensure_ascii=False)
for fact in ('8.5 mg','2 mg once daily','48-hour albumin','200,000','0.45','13–15 mg/kg','6 months','2025 US withdrawal'):
 assert fact in text,fact
hepc = {card['id']: card for card in expected['hepc']}
pregnancy = hepc['SV-HEPC-T06']
ribavirin = hepc['SV-HEPC-Q025']
assert 'According to AASLD/IDSA HCV Guidance' in ribavirin['scenario']
assert [o['text'] for o in ribavirin['options'] if o['correct']] == ['Up to 6 months']
for card in (pregnancy, ribavirin):
 assert module.RIBAVIRIN_LABEL in card['guideline']
 assert '9 months' in card['questions'][0]['answer'] and 'locally approved label' in card['questions'][0]['answer']
assert any('According to AASLD/IDSA HCV Guidance' in option['text'] and
           '9 months' in option['explanation'] for option in pregnancy['challenge'])
assert all(card['sourceId'] != ribavirin['id'] for card in expected['hepmixed'])
print('PASS Hepatology: 26 reproducible packs, 175 topic/game cards, 725 unique MCQs and 100 curated mixed questions')
