"""Build the authored TB syllabus and MCQs; no generated filler questions."""
import json
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
ASSETS=ROOT/'android/app/src/main/assets'
SRC=Path(__file__).resolve().parent
GUIDE='https://www.who.int/publications/i/item/9789240125124'
DIAG='https://www.who.int/publications/i/item/9789240125421'
CDC='https://www.cdc.gov/tb/hcp/treatment/tuberculosis-disease.html'
IDSA='https://www.idsociety.org/practice-guideline/treatment-of-drug-susceptible-tb/'
def save(name,items):
 (ASSETS/f'toacs-{name}.json').write_text(json.dumps(items,ensure_ascii=False,indent=2)+'\n')
def challenge(a,b):
 return [dict(text=a,correct=True,explanation='This is a relevant principle for this topic.'),dict(text=b,correct=True,explanation='Interpret this together with the full clinical assessment.'),dict(text='A negative TST alone safely excludes active TB at any site.',correct=False,explanation='Immune tests can be negative in active disease and do not replace site-specific investigation.'),dict(text='Add one new drug to a failing TB regimen without susceptibility testing.',correct=False,explanation='This can amplify resistance; reassess and construct a complete effective regimen.')]
specific=[line.split("\t") for line in (SRC/"challenges.tsv").read_text().splitlines()]
assert len(specific)==50
topics=[]
for i,line in enumerate((SRC/'topics.tsv').read_text().splitlines(),1):
 title,system,basic,diagnosis,treatment,pearls=line.split('\t')
 qs=[dict(question=q,answer=a,marks=m) for q,a,m in [('What is the underlying disease or principle?',basic,2),('How is it assessed and diagnosed?',diagnosis,3),('What is the treatment or management approach?',treatment,3),('What complications and exam traps matter?',pearls,2)]]
 topics.append(dict(id=f'SV-TB-TOPIC-{i:03}',title=title,scenario=title,system=system,findings=[],questions=qs,totalMarks=10,challengePrompt='Select all correct clinical statements.',challenge=challenge(basic.split('. ')[0]+'.',diagnosis.split('. ')[0]+'.'),guideline=GUIDE+'\n'+DIAG+'\n'+IDSA))
for i,t in enumerate(topics):
 t["challenge"][2]=dict(text=specific[i][0],correct=False,explanation=specific[i][1])
topics[43]['guideline'] += '\nhttps://tbksp.who.int/en/node/3033'
assert len(topics)==50
save('tbtopics',topics)
extra=[]
for t in topics:
 if t['system']=='Extrapulmonary TB':
  c=dict(t);c['id']=t['id'].replace('TOPIC','EXTRA');extra.append(c)
assert len(extra)==16
save('tbextra',extra)
mcqs=[]
for i,line in enumerate((SRC/'mcqs.tsv').read_text().splitlines(),1):
 system,stem,answer,distractors,explanation=line.split('\t')
 opts=[dict(text=answer,correct=True)]+[dict(text=d,correct=False) for d in distractors.split('|')]
 assert len(opts)==4 and len({o['text'] for o in opts})==4
 mcqs.append(dict(id=f'SV-TB-MCQ-{i:03}',title=stem,scenario=stem,system=system,findings=[],questions=[dict(question=stem,answer=answer+' — '+explanation,marks=1)],totalMarks=1,options=opts,explanation=explanation,guideline=GUIDE+'\n'+DIAG+'\n'+CDC))
assert len(mcqs)==100
save('tbmcqs',mcqs)
guides=[
 ('WHO diagnosis · second edition (2026)',DIAG,'Published 3 November 2026. Consolidates diagnosis of infection, disease and drug resistance. The update adds near-point-of-care diagnostic classes, tongue-swab sampling and sputum pooling strategies in defined settings.','Select a WHO-recommended test appropriate to the patient and specimen. A new sampling strategy is not permission to use an unvalidated product; check the current WHO product list and national implementation.','Use rapid diagnosis alongside clinical assessment and appropriate culture/DST. A negative test does not exclude every paucibacillary case; assess the specimen and pretest probability.'),
 ('WHO treatment and care · second edition (2026)',GUIDE,'Published 25 September 2026. Covers susceptible and resistant TB, children/adolescents, care and support; includes updated short-regimen guidance for pre-XDR disease by severity.','Apply the full regimen eligibility, contraindication, dosing and monitoring tables. Do not choose treatment by an acronym or duration alone. CNS, extensive bone disease, pregnancy and core-drug resistance need particular attention.','Older notes may omit newer options. This section links the source and dates its review; it does not claim every WHO option is already available in Pakistan.'),
 ('ATS/CDC/ERS/IDSA treatment update (2025)','https://www.cdc.gov/tb/php/dear-colleague-letters/2025-treatment-guidelines.html','The update supports specific four-month susceptible-TB regimens and six-month BPaLM/BPaL regimens in eligible patients. It is written for settings with routine cultures, DST and radiographic assessment.','The adult rifapentine–moxifloxacin regimen has age, weight, interaction and disease restrictions. The paediatric non-severe regimen is different. Do not shorten conventional adult HRZE/HR arbitrarily.','Use WHO and the national programme for local implementation, and identify jurisdiction differences explicitly, including pregnancy, ART timing and adjunctive steroid guidance.'),
 ('Current MDR, pre-XDR and XDR definitions','https://www.who.int/news-room/questions-and-answers/item/tuberculosis-extensively-drug-resistant-tuberculosis-(XDR-TB)','MDR: resistance to isoniazid plus rifampicin. RR: rifampicin resistance regardless of other resistance. Pre-XDR: MDR/RR plus fluoroquinolone resistance. XDR: additionally bedaquiline or linezolid resistance, or both.','Ask for expanded DST and specialist regimen selection. The historical injectable-based XDR definition must not be used as the current definition.','A resistance label does not by itself identify a complete effective regimen. Document the actual drugs tested and their results.'),
 ('Pakistan programme · local application','https://ntp.gov.pk/ntp-old/uploads/National_Guidelines_for_TB_Revised_2019.pdf','The publicly located Pakistan national guideline is dated 2019. It is useful national context but must not be presented as the latest drug-resistant treatment standard in 2026.','Use the treating NTP/PMDT centre to confirm current local pathways, medicine supply, notification, preventive therapy and resistance management. Compare newer WHO recommendations with locally adopted protocols.','Source review date: 1 December 2026. Guidance is a dated offline snapshot; use Check for new stations in Manage download for published content updates. No automatic live-guideline monitoring is implied.')]
items=[]
for i,(title,url,summary,application,caution) in enumerate(guides,1):
 items.append(dict(id=f'SV-TB-GUIDE-{i:03}',title=title,scenario=title,system='Guidelines · reviewed 1 December 2026',findings=[],questions=[dict(question=q,answer=a,marks=m) for q,a,m in [('What does this source cover?',summary,3),('How should it be applied?',application,4),('What limitation should I remember?',caution,3)]],totalMarks=10,guideline=url))
save('tbguides',items)
print('Built 100 MCQs, 50 topics, 16 extrapulmonary cards and 5 guideline cards.')
