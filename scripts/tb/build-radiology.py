"""Assemble attributed source images. Pass the extracted PMC10440398 image directory."""
import json,shutil,sys
from pathlib import Path
A=Path('android/app/src/main/assets');D=A/'tbradiology';D.mkdir(exist_ok=True)
items=[]
for cat,index,name in [('spinemri',0,'Spine MRI · Pott disease'),('brainmri',9,'Brain MRI · Tuberculoma')]:
 c=json.loads((A/f'toacs-{cat}.json').read_text())[index]
 old=c.pop('mriImage');credit=c.pop('mriCredit');i=len(items)+1
 c.update(id=f'SV-TB-RAD-{i:03}',title=name,system=name.split(' · ')[0],xrayImage=f'tbradiology/{i:02}.jpg',xrayCredit=credit)
 shutil.copyfile(A/old,A/c['xrayImage']);items.append(c)
rows=[
 ('Pleura X-ray · Effusion',1,'A patient has fever, pleuritic pain and breathlessness. Describe the chest radiograph before proposing a cause.',
  'There is right basal opacity with costophrenic-angle blunting, consistent with a right pleural effusion. The image alone cannot establish TB.',
  'TB pleuritis, parapneumonic effusion, malignancy and other causes of unilateral fluid.',
  'Ultrasound-guided pleural fluid studies, respiratory TB testing and pleural biopsy when indicated; send microbiology and histology. ADA is supportive, not definitive.',
  'Treat confirmed TB using susceptibility-guided multidrug therapy; drain a large symptomatic effusion when indicated. This source case had pre-XDR disease, so its regimen must not be generalized to susceptible pleuritis.'),
 ('Pleura ultrasound · Fluid collection',2,'Review the ultrasound in a patient with a suspected pleural effusion.',
  'A measured pleural fluid collection is indicated by the arrow. Ultrasound identifies fluid and guides a safe sampling site; it does not establish the organism.',
  'TB, bacterial parapneumonic effusion, malignant effusion and other pleural fluid causes.',
  'Perform appropriately indicated ultrasound-guided sampling with chemistry, cell differential, cytology and mycobacterial tests. Obtain tissue if required for diagnosis.',
  'Manage respiratory symptoms and the established cause. TB treatment depends on susceptibility; organized empyema requires a drainage/source-control assessment.'),
 ('Abdominal CT · Ileo-caecal TB',3,'A patient with constitutional symptoms develops persistent abdominal pain. Review the coronal contrast study.',
  'The source study demonstrates ileocaecal/proximal ascending-colon thickening with abdominal lymphadenopathy. Bowel inflammation and nodes require clinical and tissue correlation.',
  'Intestinal TB, Crohn disease, lymphoma, adenocarcinoma and other infections.',
  'Assess obstruction and peritonism. Obtain endoscopic or image-guided tissue for histology, NAAT and culture/DST; investigate TB at other sites.',
  'Use a full susceptibility-guided TB regimen when established. Obstruction, perforation or significant bleeding requires urgent surgical review. The illustrated source patient had pre-XDR disease.'),
 ('Chest-wall MRI · Tuberculous collection',4,'A patient has a slowly enlarging anterior chest-wall swelling and systemic symptoms. Review this MRI.',
  'The arrow indicates a high-signal collection anterior to the manubrium. The clinical differential includes a tuberculous cold abscess; imaging alone cannot prove the cause.',
  'Pyogenic abscess, infected soft-tissue lesion and necrotic tumour; assess contiguous bone or pleural disease.',
  'Sample the collection for mycobacterial NAAT, culture/DST, routine cultures and histology as indicated. Review chest/bone imaging for extent.',
  'Treat with an effective multidrug regimen and consider drainage or surgical source control. This is chest-wall MRI, not a routine lung-parenchymal MRI protocol.')]
for title,fig,scenario,findings,ddx,diagnosis,treatment in rows:
 i=len(items)+1;rel=f'tbradiology/{i:02}.jpg'
 shutil.copyfile(Path(sys.argv[1])/f'cureus-0015-00000042281-i0{fig}.jpg',A/rel)
 items.append(dict(id=f'SV-TB-RAD-{i:03}',title=title,system=title.split(' · ')[0],scenario=scenario,findings=[],questions=[dict(question=q,answer=a,marks=m) for q,a,m in [('Describe the image and likely diagnosis.',findings,3),('What are the main differentials?',ddx,2),('How would you confirm the diagnosis?',diagnosis,2),('What is the management approach?',treatment,3)]],totalMarks=10,status='source_review_complete',xrayImage=rel,xrayCredit=f'Sankalp Yadav, Cureus 2023;15:e42281, figure {fig}.\nSource: https://pmc.ncbi.nlm.nih.gov/articles/PMC10440398/\nLicense: https://creativecommons.org/licenses/by/3.0/ (PMC XML licence).\nUnmodified source JPEG; annotations retained.',guideline='https://www.who.int/publications/i/item/9789240125124'))
miliary=json.loads(Path('scripts/tb/radiology-miliary.json').read_text())
shutil.copyfile(Path(sys.argv[2])/'tzae031f6.jpg', A/miliary['xrayImage'])
items.append(miliary)
(A/'toacs-tbradiology.json').write_text(json.dumps(items,ensure_ascii=False,indent=2)+'\n')
print('Built',len(items),'attributed radiology stations')
