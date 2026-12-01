"""Compile original exam questions into independently downloadable Hepatology packs.
TSV format: question | answer | three semicolon-separated distractors | rationale.
The mixed exam deliberately reuses four questions per disease; it is not counted
as 100 additional unique questions. Stable IDs preserve learning progress.
"""
import json, re
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
HERE=Path(__file__).resolve().parent
ASSETS=ROOT/'android/app/src/main/assets'
RIBAVIRIN_LABEL='https://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=35f99f76-f2ef-4a81-91ff-285419664be3'
META={
'hepa':('Hepatitis A','Viral hepatitis','https://www.cdc.gov/hepatitis-a/hcp/clinical-care/index.html','CDC clinical care, updated October 2026'),
'hepb':('Hepatitis B','Viral hepatitis','https://www.who.int/publications/b/71432\nhttps://www.journal-of-hepatology.eu/article/S0168-8278(25)00174-6/fulltext','WHO 2024 and EASL 2025; recommendations are labelled by source'),
'hepc':('Hepatitis C','Viral hepatitis','https://www.hcvguidelines.org/guidance/simplified-hcv-treatment-for-treatment-naive-adults-without-cirrhosis/\nhttps://www.hcvguidelines.org/guidance/hcv-in-pregnancy/\nhttps://www.hcvguidelines.org/guidance/patients-with-decompensated-cirrhosis/','AASLD/IDSA living guidance checked December 2026'),
'hepd':('Hepatitis D','Viral hepatitis','https://doi.org/10.1016/j.jhep.2023.05.001\nhttps://www.ema.europa.eu/en/medicines/human/EPAR/hepcludex\nhttps://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=12391cc2-38c2-4cf5-86d3-2be9370127fc','EASL 2023; current EMA product information; US label May 2026'),
'hepe':('Hepatitis E','Viral hepatitis','https://www.who.int/news-room/fact-sheets/detail/hepatitis-e\nhttps://easl.eu/wp-content/uploads/2018/10/EASL-CPG-hepatitis-E-virus-infection.pdf','WHO fact sheet July 2026; EASL HEV guideline 2018'),
'hephcc':('Hepatocellular carcinoma','Procedures & cancer','https://doi.org/10.1016/j.jhep.2024.08.028\nhttps://doi.org/10.1097/HEP.0000000000000466','EASL HCC 2025 and AASLD HCC 2023'),
'heptransplant':('Liver transplantation','Procedures & cancer','https://www.aasld.org/practice-guidelines/liver-transplantation-adult\nhttps://doi.org/10.14309/ajg.0000000000002572','AASLD transplant resources; ACG alcohol-associated liver disease 2024'),
'hepbiopsy':('Liver biopsy','Procedures & cancer','https://www.bsg.org.uk/clinical-resource/guidelines-on-the-use-of-liver-biopsy/','BSG/RCR/RCP liver biopsy guideline 2020, reviewed 2024'),
'heptips':('TIPS','Procedures & cancer','https://easlcampus.eu/sites/default/files/2025-04/EASL_CPG_on_TIPS.pdf','EASL TIPS 2025'),
'hepascites':('Ascites & hydrothorax','Cirrhosis & emergencies','https://doi.org/10.1002/hep.31884','AASLD ascites/SBP guidance 2021; HRS updates are in the HRS module'),
'hepvarices':('Varices & portal hypertension','Cirrhosis & emergencies','https://doi.org/10.1097/HEP.0000000000000647','AASLD portal hypertension guidance 2024'),
'hepenceph':('Hepatic encephalopathy','Cirrhosis & emergencies','https://doi.org/10.14309/AJG.0000000000003899\nhttps://www.aasld.org/practice-guidelines/hepatic-encephalopathy','ACG hepatic encephalopathy 2026; established AASLD/EASL principles'),
'hepaih':('Autoimmune hepatitis','Liver diseases','https://doi.org/10.1016/j.jhep.2025.03.017\nhttps://doi.org/10.1136/gutjnl-2024-333171','EASL 2025 and BSG 2025; first-line recommendations differ'),
'heppbc':('Primary biliary cholangitis','Liver diseases','https://www.aasld.org/practice-guidelines/primary-biliary-cholangitis\nhttps://www.aasld.org/statement-aasld-aasld-acknowledges-withdrawal-obeticholic-acid-primary-biliary-cholangitis-and','AASLD PBC guidance plus November 2025 obeticholic-acid withdrawal statement'),
'heppsc':('Primary sclerosing cholangitis','Liver diseases','https://doi.org/10.1002/hep.32771','AASLD PSC/cholangiocarcinoma 2022 guidance'),
'hepmasld':('MASLD & MASH','Liver diseases','https://doi.org/10.1159/000539371\nhttps://www.fda.gov/drugs/news-events-human-drugs/fda-approves-treatment-serious-liver-disease-known-mash\nhttps://dailymed.nlm.nih.gov/dailymed/drugInfo.cfm?setid=e67ea09f-a840-439c-86c8-f98585f978b2','EASL/EASD/EASO 2024; FDA/US product updates checked December 2026'),
'hepald':('Alcohol-associated liver disease','Liver diseases','https://doi.org/10.14309/ajg.0000000000002572','ACG alcohol-associated liver disease 2024'),
'hepwilson':('Wilson disease','Liver diseases','https://doi.org/10.1016/j.jhep.2024.11.007\nhttps://www.aasld.org/practice-guidelines/diagnosis-and-treatment-wilson-disease','EASL-ERN 2025 and AASLD Wilson guidance'),
'hepiron':('Haemochromatosis','Liver diseases','https://doi.org/10.1016/j.jhep.2022.03.033','EASL haemochromatosis 2022'),
'hepdili':('Drug-induced liver injury','Liver diseases','https://doi.org/10.1002/hep.32689','AASLD DILI guidance 2023'),
'hepalf':('Acute liver failure','Cirrhosis & emergencies','https://www.aasld.org/liver-fellow-network/core-series/back-basics/defining-and-managing-acute-liver-failure\nhttps://doi.org/10.1002/lt.26503','AASLD acute liver failure resources and transplant review'),
'hephrs':('Hepatorenal syndrome & AKI','Cirrhosis & emergencies','https://doi.org/10.1016/j.jhep.2024.03.031','ADQI/ICA 2024 consensus; replaces mandatory 48-hour albumin challenge'),
'hepsbp':('Spontaneous bacterial peritonitis','Cirrhosis & emergencies','https://doi.org/10.1002/hep.31884','AASLD ascites/SBP 2021; use local antimicrobial resistance guidance'),
'hepcirrhosis':('Cirrhosis & integrated care','Cirrhosis & emergencies','https://www.aasld.org/practice-guidelines\nhttps://doi.org/10.1097/HEP.0000000000000647','AASLD cirrhosis complication guidance; date-specific sources in linked modules'),
'hepvascular':('Budd–Chiari & vascular liver disease','Liver diseases','https://doi.org/10.1016/j.jhep.2025.08.001','EASL vascular liver disease guideline published November 2025'),
}
# Curated reading paths. All source questions remain available in each separate MCQ bank.
# Sections are genuinely separate cards, including a dedicated treatment card.
GROUPS={
'hepa':['1-6','7-10','11-13','14-16','17-20','21-23','24-25'],
'hepb':['1-9','10-16','17-20','21-23','24-36','37-47','48-50'],
'hepc':['1-3,21,40-41','11-17,44-45','4-10,18-20','31-36','4-10,42-43,46-50','22-30','37-39'],
'hepd':['1-5,12-15','6-11,38-40','16-20,46-48','17-20,41','21-37,49','42-45','23-25,50'],
'hepe':['1-5,11-14','6-10,17-18,41-42','15-18,43,49-50','38-41','27-37','19-26','44-48'],
}
# Viral groups use explicitly authored narratives below; reading Q&A are supplemental.
NOTES={
'hepa':[
'HAV is a non-enveloped RNA virus spread mainly by the faecal–oral route. Incubation is roughly 15–50 days. Adults more often develop symptomatic jaundice than children. Hepatocyte injury is immune mediated. HAV does not establish chronic infection; prolonged cholestatic or relapsing illness can still occur.',
'Confirm a compatible acute illness with anti-HAV IgM. Total antibody/IgG indicates previous exposure or vaccination and is not an acute diagnostic test. Assess ALT/AST, bilirubin, ALP, INR, glucose, CBC, electrolytes and creatinine according to severity. Ultrasound is useful if obstruction is possible. Test competing causes rather than interpreting an isolated IgM without context.',
'Present the syndrome, exposure history and severity first. Ask about contaminated food/water, travel, contacts, medicines and existing liver disease. Examine hydration, jaundice, mental state and chronic liver signs. Distinguish uncomplicated acute hepatitis from acute liver failure: encephalopathy plus INR ≥1.5 needs urgent specialist/transplant-centre care.',
'Common problems are dehydration, prolonged cholestasis and relapsing symptoms. Acute liver failure is uncommon but more concerning in older adults or existing liver disease. Rare extrahepatic complications include renal injury and immune phenomena. Persistent abnormalities require reassessment; do not relabel them as chronic HAV.',
'Treatment is supportive: adequate fluids and nutrition, symptom control, medication review and follow-up of liver function. There is no routine HAV antiviral. Avoid alcohol and unnecessary hepatotoxic medicines. Admit for inability to maintain intake, hypoglycaemia, significant coagulopathy, confusion or deterioration. Refer acute liver failure urgently.',
'Pregnancy does not create a routine indication for antiviral treatment. Use supportive care and coordinate obstetric review when unwell. Inactivated HAV vaccination can be considered when exposure risk warrants it; post-exposure prophylaxis follows risk-based public-health guidance. Assess obstetric and alternative hepatic causes if the course is atypical.',
'CDC clinical care was updated in October 2026. After exposure, give indicated prophylaxis as soon as possible within 14 days: vaccine for eligible susceptible people aged ≥12 months; immune globulin for infants or vaccine contraindication, and vaccine plus IG for selected high-risk people. Contact/public-health decisions depend on age, immune status and chronic liver disease.'
],
'hepb':[
'HBV is a partially double-stranded DNA virus that replicates through reverse transcription. Blood, sexual and perinatal transmission are important. Chronic infection is conventionally established by HBsAg persistence for at least 6 months. Risk of chronicity is highest after infection in infancy. Persistent cccDNA explains why current therapy usually suppresses rather than eradicates infection.',
'Start with HBsAg, anti-HBs and total anti-HBc. Add IgM anti-HBc for suspected acute infection, recognizing positivity can occur in flares. Stage with HBV DNA, HBeAg/anti-HBe, ALT, bilirubin, albumin, INR, CBC/platelets, renal tests and fibrosis assessment. Screen HCV, HIV and HDV; positive anti-HDV needs RNA. Ultrasound and HCC risk assessment complete baseline staging.',
'An exam answer should separate infection status, activity, fibrosis and treatment eligibility. Do not call HBeAg-negative disease inactive without DNA/ALT and longitudinal assessment. Identify cirrhosis/decompensation, family HCC history, pregnancy, immunosuppression and coinfections. Explain monitoring if treatment is deferred and discuss household/sexual contact vaccination.',
'Immune-complex manifestations include polyarteritis nodosa, membranous nephropathy and serum-sickness-like symptoms. Investigate renal impairment/proteinuria and systemic vasculitis. Liver complications include cirrhosis, HCC and reactivation during immunosuppression. HBV can cause HCC without cirrhosis; surveillance eligibility is risk based.',
'High-barrier oral agents include TDF, TAF and entecavir. Typical adult doses with appropriate renal status are TDF 300 mg daily, TAF 25 mg daily with food, or entecavir 0.5 mg daily in nucleoside-naive compensated disease; entecavir 1 mg is used in specified resistant/decompensated settings. Adjust for renal function and label. Review bone/renal risk, HIV status and prior lamivudine resistance. Peginterferon is for selected compensated nonpregnant patients, never decompensated cirrhosis. Do not stop long-term therapy casually.',
'First decide whether the mother needs treatment for her own liver disease. For transmission prevention, WHO 2024 recommends TDF when HBV DNA is ≥200,000 IU/mL or HBeAg is positive if DNA is unavailable, preferably from the second trimester; exact timing/duration varies by guideline. TDF has extensive pregnancy experience. EASL 2025 also discusses TAF under appropriate circumstances. Arrange timely neonatal birth-dose vaccine; CDC recommends vaccine plus HBIG within 12 hours for exposed infants, while WHO emphasizes a birth dose within 24 hours. Complete the series and post-vaccination testing. Monitor postpartum flares, including after stopping prophylaxis.',
'WHO 2024 expanded treatment eligibility using fibrosis, DNA/ALT and risk factors, and simplified pregnancy/HDV pathways. EASL 2025 provides a separate detailed algorithm. Cirrhosis, coinfection, immunosuppression and family history can alter decisions; a single DNA threshold is not the whole algorithm. US and European recommendations may differ. Use dated guidance and local Pakistan programme/access requirements. HCC surveillance and reactivation prevention remain necessary despite viral suppression.'
],
'hepc':[
'HCV is an RNA virus transmitted mainly through blood exposure. Acute infection may be asymptomatic and can become chronic. Chronic inflammation leads to fibrosis, cirrhosis and HCC. Modern direct-acting antiviral combinations usually achieve cure; cure does not confer immunity and antibody often remains positive.',
'Use antibody screening with reflex HCV RNA to establish current infection. In recent exposure or immunosuppression, RNA may be needed despite negative antibody. Assess CBC, liver tests, INR when indicated, eGFR, fibrosis/cirrhosis and pregnancy status. Check HBV triple serology and HIV. Review all drugs and supplements. Genotype/resistance testing is regimen- and setting-dependent, not universally required for uncomplicated pangenotypic care.',
'Confirm viraemia, determine prior treatment and compensated versus decompensated disease, check interactions and select the appropriate pathway. Explain adherence, adverse effects and SVR12 testing. Do not exclude treatment solely for ongoing injection drug use; offer harm reduction. Patients with cirrhosis continue HCC and portal hypertension surveillance after cure.',
'Important associations include mixed cryoglobulinaemic vasculitis (purpura, arthralgia, neuropathy, low C4), MPGN, B-cell lymphoma, porphyria cutanea tarda and lichen planus. Severe renal or systemic vasculitis needs specialist immune therapy alongside antiviral cure. Extrahepatic disease can justify urgent treatment even without advanced liver fibrosis.',
'For eligible treatment-naive adults without cirrhosis, common simplified options are glecaprevir/pibrentasvir 300/120 mg daily with food for 8 weeks or sofosbuvir/velpatasvir 400/100 mg daily for 12 weeks. These are not universal regimens for every patient. Avoid protease inhibitors in decompensated cirrhosis; specialist options include SOF/VEL plus ribavirin for 12 weeks, or SOF/VEL for 24 weeks if ribavirin-ineligible. Review renal function, HBV reactivation and interactions, especially rifampicin, acid suppressants and amiodarone. Confirm SVR ≥12 weeks after completion.',
'Treat before conception when feasible. DAA pregnancy evidence remains limited; AASLD/IDSA allows individual specialist discussion rather than claiming universal safety or an absolute prohibition. Ribavirin is contraindicated in pregnancy. AASLD/IDSA describes teratogenic risk for up to 6 months after stopping, for patients who took ribavirin and female partners of treated men. One U.S. capsule label instructs effective contraception during treatment and after stopping for 9 months in female patients or 6 months in female partners of treated men. For clinical counselling, check the locally approved label for the actual product. Assess RNA and liver tests in pregnancy; pruritus/jaundice warrants bile-acid evaluation for ICP. Caesarean delivery is not routinely indicated solely for HCV. Breastfeeding is generally allowed unless nipples are cracked/bleeding, with separate HIV considerations. Exposed infants need recommended RNA follow-up.',
'AASLD/IDSA is living guidance, checked December 2026. Use the correct simplified, cirrhosis, decompensation or retreatment pathway. SVR12 confirms cure; reinfection testing uses RNA rather than antibody. No HCV vaccine or recommended routine antiviral needlestick PEP exists. HCC surveillance remains necessary in established cirrhosis after cure.'
],
'hepd':[
'HDV is a defective circular RNA virus requiring HBsAg to form infectious particles. Coinfection means simultaneous HBV/HDV acquisition; superinfection means HDV acquisition in established HBV and is much more likely to become chronic. Chronic HDV accelerates cirrhosis, decompensation and HCC risk.',
'Screen HBsAg-positive people with anti-HDV at least once under EASL guidance; confirm active infection with HDV RNA. Repeat with ongoing risk or unexplained hepatitis. Assess HBV DNA, liver function, platelets, fibrosis and decompensation. Low HBV DNA does not exclude severe HDV because HDV can suppress HBV replication.',
'Begin with HBV status, distinguish coinfection from superinfection using history and HBV markers, then prove HDV replication. State compensation status before choosing therapy. Review blood/sexual exposure and vaccinate susceptible contacts against HBV. Arrange specialist follow-up and HCC surveillance for cirrhosis.',
'The dominant morbidity is aggressive hepatic disease: progressive fibrosis, portal hypertension, liver failure and HCC. Evaluate renal or vasculitic symptoms in the wider HBV coinfection context rather than attributing every extrahepatic finding specifically to HDV. Acute deterioration requires urgent assessment even when HBV DNA is low.',
'Bulevirtide blocks NTCP-mediated entry and is given subcutaneously daily for eligible compensated disease where approved. Doses differ: EU adult label 2 mg daily; US bulevirtide-gmod label (May 2026) 8.5 mg daily. Do not interchange formulations/doses without the local label. Monitor RNA, ALT, liver function, bile acids and injection reactions. Peginterferon alfa for about 48 weeks is an option in selected compensated nonpregnant patients but is unsuitable in decompensation. HBV nucleos(t)ide agents treat HBV indications, not HDV directly. Withdrawal can cause serious flares; plan monitoring.',
'Pregnancy needs joint hepatology/obstetric care. Avoid peginterferon. Bulevirtide pregnancy evidence is insufficient for routine recommendation; follow current product guidance and specialist assessment. TDF may be used for maternal HBV indications or transmission prophylaxis, but it does not directly cure HDV. Neonatal HBV immunoprophylaxis remains essential.',
'Pair EASL 2023 HDV guidance with current regulator labels. US approval occurred in 2026, so older statements that no US-approved therapy exists are outdated. EU and US doses are different. The US label advises close clinical/laboratory follow-up for at least 6 months after discontinuation. Local Pakistan approval and availability must be verified separately; no fixed short curative course should be promised.'
],
'hepe':[
'HEV is an RNA virus. Genotypes 1/2 cause predominantly human waterborne infection; 3/4 are often zoonotic through undercooked meat. Most acute infections resolve, but immunosuppressed people can develop chronic infection. Pregnancy-associated severe disease is particularly important in genotype-1 endemic settings.',
'Test anti-HEV IgM in compatible acute hepatitis and use HEV RNA when available, especially with immunosuppression, uncertain serology or persistent disease. IgG alone does not prove current infection. Assess INR, glucose, renal function and mental state as well as liver enzymes. HEV can mimic drug injury or trigger decompensation in pre-existing liver disease.',
'Ask about unsafe water, travel, undercooked pork/game, transfusion and immunosuppression. Identify pregnancy and chronic liver disease early. Separate uncomplicated acute hepatitis, acute liver failure and persistent infection. In an immunosuppressed patient, RNA persisting beyond 3 months supports chronic infection and treatment consideration.',
'Neurological associations include neuralgic amyotrophy and Guillain–Barré syndrome; renal and haematological complications can occur. G6PD deficiency can complicate acute hepatitis with haemolysis. Chronic HEV may rapidly progress to fibrosis in transplant recipients. Do not assume mild jaundice means low risk in immunosuppression.',
'Uncomplicated acute HEV receives supportive care. Severe acute disease or acute-on-chronic failure needs specialist escalation; ribavirin is sometimes considered in selected nonpregnant severe cases, not routinely for all. For chronic infection, safely reduce immunosuppression with the transplant team when possible. Persistent infection may receive specialist ribavirin, often initially 12 weeks, adjusted to haemoglobin and renal function. Check serum and stool RNA before stopping; persistence/relapse may require longer treatment. Ribavirin causes haemolytic anaemia and is teratogenic.',
'Symptomatic HEV during pregnancy warrants early hospital assessment, especially in later trimesters. Monitor INR, glucose, renal function, mental state and fetus; involve obstetrics and a liver/transplant centre for deterioration. Ribavirin is contraindicated. Consider HELLP and acute fatty liver of pregnancy in the differential. Delivery timing is individualized and does not replace liver-failure care.',
'WHO updated its HEV fact sheet in July 2026; the EASL 2018 specialist guideline remains a cited framework for chronic infection. Prevention centres on safe water, sanitation and thoroughly cooked meat. HEV vaccine licensing/access is country-specific, not universal. HAV/HBV vaccines do not protect against HEV. Confirm local availability before recommending vaccination.'
]}
GROUPS['hepa']=['1-2,5,14','3-4,17,21','7-8,18,23','15-16','6,19,22','13','9-12,20,24-25']
GROUPS['hepb']=['1-2,8-9,15','3-7,10-14','26-32,48-50','16-18,33-35','19-28,33-35','36-47','29-32,48-50']
GROUPS.update({
'hephcc':['1-2','3-9','10-13','18-20','11-17,21','22-25','3-9,14,18-20'],
'heptransplant':['1-5','6-11','12-14','15-19','20-21','22-25','5,8,20,24'],
'hepbiopsy':['1-3','4,7-10','11-15','5-6,21-22','2-3,8,23','24-25,9-10','1,7-9,12-15'],
'heptips':['1-4','5-10','11-13','4-7,18-20','11-13,17-18','14-16,21-25','12-13,16,21'],
'hepascites':['1-5','6-8','9-11','12-15,17-18','10-11,16-20','21-25','1,8-9,17,24'],
'hepvarices':['1-4','5-6,24','7-9','18,21-23','10-20','19-25','2-6,16-17,21-22'],
'hepenceph':['1-4','10-13,16,20','5-9','14,17-19,21','5-9,22-24','15-16,25','10-11,15,22'],
'hepaih':['1-6','7-8,13','9-12','14-17','10-17,21-23','18-20,24-25','10,15-17,20,24'],
'heppbc':['1-6','7-9','10-12','13,16-18','10-16,19,21-22','20,23-25','10-12,21-22'],
'heppsc':['1-4','5-8','9-12','9-10,14-15','13-18','19-25','3,6,16-18,20,22'],
'hepmasld':['1-3','4-7','8-12','8,19,21','9-10,13-20','22-25','1,16-18,23-25'],
'hepald':['1-5','6-8','9-12','15-17,21','9-14,18-19','20-25','6,10-14,19-20'],
'hepwilson':['1-5','6-10','11-13','17-19,24','14-16,20','21-25','6-10,13,16,21'],
'hepiron':['1-4','5,20-22','6-9','15-16,18','10-14,17','19-25','10-12,16,20,23'],
'hepdili':['1-2','3-7','8-10','16-17,20','8-9,11-15,18-19,21-22','23-25','3-6,10,13,18,22'],
'hepalf':['1-3','4-11','12-15','16-19','6-8,15-18,22-25','20-21,23-25','1,3,6,16,20-21'],
'hephrs':['1-6','7-9,13-14','10-12','17-19','15-20','21-25','1-9,25'],
'hepsbp':['1-3','4-7','8-11','14-19','9-13,19','20-25','2,6,8,12-13,20-22'],
'hepcirrhosis':['1-4','5-8','9-12','16-17,20-23','10-14,18-20','15,24-25','9-10,13,16-17,21'],
'hepvascular':['1-2,13','3-7,15-16','8-12','14,19-23','8-12,17-18,24','19-20,25','5-9,17-18,21,24'],
})
OVERVIEWS={
'hephcc':'HCC is a primary hepatocyte malignancy arising most often in chronic liver disease. Separate surveillance, diagnosis, staging and treatment. Tumour burden alone is insufficient: liver reserve and performance status determine what is safe. Use a multidisciplinary pathway spanning ablation, resection, transplantation, arterial therapy and systemic treatment.',
'heptransplant':'Liver transplantation replaces a failing liver or treats selected liver-confined malignancy. Referral, listing and transplantation are different stages. Decompensation, acute liver failure and selected HCC warrant early assessment. Explain allocation, donor options, operative risk, lifelong immunosuppression and structured follow-up.',
'hepbiopsy':'Biopsy is a targeted diagnostic tool, not an automatic response to every abnormal liver test. Define the clinical question and whether histology changes management. Choose percutaneous or transjugular access according to anatomy, ascites and haemostatic risk. Interpret tissue with serology, imaging, medication history and sampling limitations.',
'heptips':'TIPS creates a low-resistance intrahepatic portosystemic channel. It treats selected portal hypertensive complications, especially high-risk/refractory bleeding and recurrent/refractory ascites. It does not cure the cause of cirrhosis. Cardiac reserve, encephalopathy risk, infection and hepatic function determine suitability.',
'hepascites':'Ascites reflects excess peritoneal fluid. Portal hypertension from cirrhosis is common, but cardiac disease, malignancy, tuberculosis and pancreatic disease must be considered. Use paracentesis, paired albumin for SAAG, total protein, cell count and culture. Management combines cause treatment, nutrition, sodium reduction, careful diuresis and drainage when needed.',
'hepvarices':'Portal hypertension generates portosystemic collaterals that can bleed catastrophically. Distinguish preventing decompensation/first bleeding, acute haemostasis and preventing rebleeding. NSBBs, endoscopic therapy and TIPS serve different roles. In a bleeding patient, resuscitation, antibiotics and vasoactive therapy start before endoscopic confirmation.',
'hepenceph':'HE is a clinical neuropsychiatric syndrome caused by liver insufficiency or portosystemic shunting. Never attribute every delirium to the liver. Check glucose, infection, bleeding, constipation, medicines, renal function and electrolytes. Treat precipitants, use lactulose and indicated rifaximin, and protect nutrition and the airway.',
'hepaih':'AIH is immune-mediated inflammatory liver disease with variable presentation from asymptomatic enzyme elevation to acute liver failure. Diagnosis combines IgG, autoantibodies, histology and exclusion of alternatives. Treat active disease to complete biochemical response while minimizing immunosuppressant harm. Pregnancy planning and acute severe disease require separate decisions.',
'heppbc':'PBC is chronic autoimmune small-duct cholangiopathy. Cholestatic tests plus specific antibodies often establish the diagnosis without biopsy. UDCA is foundational disease-modifying treatment; itch, fatigue, bone health and advanced disease require additional care. Older obeticholic-acid algorithms must be revisited after its 2025 US withdrawal.',
'heppsc':'PSC causes inflammatory biliary strictures and is closely associated with IBD. MRCP usually establishes large-duct disease; biopsy helps in small-duct disease or AIH overlap. Exclude IgG4-related and secondary cholangiopathies. Care includes biliary obstruction/infection, colorectal and hepatobiliary malignancy surveillance, and transplant assessment.',
'hepmasld':'MASLD links hepatic steatosis with cardiometabolic risk. MASH adds inflammatory hepatocyte injury. Fibrosis stage predicts liver outcomes, while cardiovascular disease is a major competing risk. Use sequential noninvasive staging, sustainable weight management and treatment of diabetes, obesity and dyslipidaemia. Selected noncirrhotic F2–F3 disease may qualify for approved medication.',
'hepald':'Alcohol-associated liver disease spans steatosis, hepatitis and cirrhosis. Treat alcohol-use disorder and liver injury together. Acute jaundice after substantial exposure requires exclusion of infection and competing causes, severity scoring and nutritional support. Steroids are restricted to suitable severe hepatitis and stopped for nonresponse.',
'hepwilson':'Wilson disease is autosomal recessive ATP7B-related copper accumulation. Presentations are hepatic, neurological, psychiatric or haemolytic. No single test excludes it: combine ceruloplasmin, urine copper, slit-lamp examination, genetics and selected hepatic copper. Lifelong copper-directed treatment and family screening prevent avoidable damage.',
'hepiron':'Haemochromatosis is pathological iron loading, often HFE-related, with hepatic, endocrine, cardiac and joint injury. Ferritin alone is nonspecific. Combine transferrin saturation, ferritin, genotype and MRI where needed. Stage fibrosis and treat suitable nonanaemic patients with phlebotomy while monitoring haemoglobin and avoiding iron deficiency.',
'hepdili':'DILI includes predictable dose-related toxicity and idiosyncratic reactions to drugs, herbs and supplements. Construct an exposure timeline and classify the biochemical pattern with the R ratio. Exclude viral, autoimmune, obstructive and vascular causes. Withdraw the likely culprit, monitor severity and avoid hazardous rechallenge.',
'hepalf':'ALF is acute liver injury with coagulopathy and encephalopathy in a patient without established cirrhosis, with recognized disease-specific exceptions. It is a time-critical syndrome. Identify cause and reversible problems while contacting a transplant centre early. Falling enzymes do not prove recovery when INR or consciousness worsens.',
'hephrs':'HRS-AKI is a haemodynamic kidney-injury phenotype in cirrhosis with ascites and may coexist with structural disease. The 2024 ADQI/ICA criteria include creatinine and urine-output changes and prompt reassessment after appropriate resuscitation. They do not require a blanket 48-hour albumin challenge. Treat precipitants and use vasoconstrictor/albumin therapy carefully.',
'hepsbp':'SBP is infected ascites without a surgically treatable abdominal source. It can be silent or present as AKI or encephalopathy. An ascitic PMN count ≥250 cells/mm³ triggers prompt treatment even with negative culture. Choose antibiotics for local resistance, use albumin in appropriate patients and distinguish secondary peritonitis.',
'hepcirrhosis':'Cirrhosis combines architectural distortion, portal hypertension and reduced functional reserve. Distinguish compensated from decompensated disease and treat the cause. Integrated care includes HCC surveillance, portal-pressure management, nutrition, vaccination, safe prescribing and early recognition of ascites, bleeding, HE, infection and AKI.',
'hepvascular':'Vascular liver disorders affect inflow, sinusoids or outflow. Budd–Chiari is hepatic venous outflow obstruction; PVT affects portal inflow; sinusoidal obstruction follows endothelial injury in characteristic settings. Define anatomy and chronicity, investigate systemic thrombosis risks, and use expert stepwise medical, radiological and transplant pathways.'
}
APPROACHES={
'hephcc':'In the exam: identify an at-risk patient → confirm with multiphasic imaging or appropriate biopsy → stage tumour, liver reserve and performance status → discuss MDT options → plan recurrence/HCC follow-up. Do not diagnose or exclude HCC from AFP alone.',
'heptransplant':'In the exam: state indication and urgency → assess severity and reversible precipitants → identify contraindications and psychosocial/nutritional needs → refer early → explain donor/allocation options and lifelong graft care. Do not promise eligibility from one score.',
'hepbiopsy':'In the exam: state the diagnostic question → consider noninvasive alternatives → review medicines, coagulation, platelets and imaging → select route and obtain consent → explain observation and urgent bleeding symptoms → correlate histology with clinical evidence.',
'heptips':'In the exam: state indication and timing → evaluate liver, cardiac, pulmonary and neurological risk → map vascular anatomy → choose expert intervention → plan HE prevention and patency surveillance. Explain that portal decompression can worsen HE or cardiac failure.',
'hepascites':'In the exam: confirm ascites and look for decompensation → perform diagnostic tap → interpret SAAG/protein/PMN/culture → treat infection if present → prescribe sodium reduction and individualized diuretics or large-volume drainage → consider TIPS/transplant for refractory disease.',
'hepvarices':'In the exam: ABC and haemodynamic stabilization → restrictive transfusion individualized to shock/comorbidity → antibiotics plus vasoactive drug → endoscopy within 12 hours after stabilization → assess early/rescue TIPS → secondary prophylaxis and transplant review.',
'hepenceph':'In the exam: assess airway and glucose → grade mental state → exclude alternative neurological/metabolic causes → identify triggers → lactulose to 2–3 soft stools/day and indicated rifaximin → nutrition, recurrence prevention and transplant/caregiver planning.',
'hepaih':'In the exam: establish hepatitic pattern and severity → IgG/autoantibodies and viral/drug exclusions → biopsy when appropriate → assess cirrhosis and pregnancy plans → select induction/maintenance therapy → monitor biochemical remission and drug toxicity.',
'heppbc':'In the exam: cholestatic pattern → ultrasound to exclude obstruction → AMA/PBC-specific ANA → apply two-of-three diagnostic domains → UDCA 13–15 mg/kg/day → assess response and symptoms → bone, cancer and transplant risk management.',
'heppsc':'In the exam: cholestasis plus IBD history → MRCP and IgG4/secondary-cause assessment → biopsy only when indicated → evaluate concerning strictures for infection/malignancy → endoscopic therapy where needed → IBD and cancer surveillance plus transplant planning.',
'hepmasld':'In the exam: document steatosis and cardiometabolic risks → quantify alcohol and exclude other causes → FIB-4 followed by elastography/validated testing → treat weight and metabolic disease → specialist therapy for eligible fibrosis → cirrhosis surveillance when present.',
'hepald':'In the exam: quantify exposure nonjudgmentally → identify withdrawal, infection and decompensation → assess MELD/severity → nutrition and thiamine → selected steroid treatment with Lille review at day 4/7 → sustained abstinence support and timely transplant consideration.',
'hepwilson':'In the exam: connect liver, neurological, psychiatric and haemolytic features → combine copper tests, eye examination and genetics → apply integrated diagnostic scoring → identify acute liver failure → chelation/zinc according to phenotype → lifelong monitoring and family screening.',
'hepiron':'In the exam: confirm biochemical iron loading → distinguish inflammatory ferritin from overload → genotype/MRI and fibrosis staging → assess endocrine/cardiac/joint injury → phlebotomy with haemoglobin/ferritin monitoring → family screening and HCC surveillance if advanced fibrosis.',
'hepdili':'In the exam: build a medication timeline including traditional remedies → calculate R ratio → exclude competing causes including HEV → assess bilirubin/INR/mental state → stop culprit and provide specific antidote where relevant → document avoidance and report serious reactions.',
'hepalf':'In the exam: recognize INR ≥1.5 plus encephalopathy → stabilize airway/glucose/circulation → urgent transplant-centre contact → cause-directed tests and early NAC when appropriate → monitor cerebral oedema, AKI, infection and metabolic failure → serial prognosis and listing assessment.',
'hephrs':'In the exam: confirm cirrhosis/ascites and AKI → stop avoidable nephrotoxins and identify infection/bleeding/volume loss → investigate structural/obstructive causes → resuscitate only when indicated and reassess promptly → vasoconstrictor plus tailored albumin → transplant/RRT planning.',
'hepsbp':'In the exam: sample ascites early → PMN ≥250 means treat → culture before antibiotics when feasible → resistance-aware antibiotics and indicated albumin → reassess response and exclude a secondary source → prophylaxis and transplant evaluation after recovery.',
'hepcirrhosis':'In the exam: identify cause, compensation and severity → screen for portal hypertension/HCC → actively search for each decompensation complication → treat cause and nutrition → avoid harmful medicines → educate on red flags and refer for transplant when indicated.',
'hepvascular':'In the exam: distinguish inflow from outflow obstruction → Doppler then CT/MR as needed → evaluate clot extent, bowel/liver threat and underlying thrombophilia/MPN → anticoagulate when appropriate → consider recanalization/TIPS/transplant according to response.'
}

def indices(spec):
 out=[]
 for part in spec.split(','):
  bounds=list(map(int,part.split('-')))
  out.extend(range(bounds[0],bounds[-1]+1))
 return list(dict.fromkeys(out))

def compile_packs(write=True):
 packs={}; counts={}; all_mcqs=[]
 for cat,(name,cluster,urls,edition) in META.items():
  rows=[]
  for line in (HERE/f'{cat}.tsv').read_text().splitlines():
   stem,answer,distractors,explanation=line.split('|')
   opts=[answer]+distractors.split(';')
   assert len(opts)==4 and len(set(opts))==4,(cat,stem,opts)
   rows.append((stem,answer,opts,explanation))
  expected=25 if cat=='hepa' or cat not in {'hepb','hepc','hepd','hepe'} else 50
  assert len(rows)==expected,(cat,len(rows))
  source=f'{edition}\n{urls}\nReviewed 1 December 2026. Adult exam revision; individual treatment requires local guidance, clinical assessment and product-specific prescribing.'
  mcqs=[]
  for i,(stem,answer,opts,explanation) in enumerate(rows,1):
   mcqs.append(dict(id=f'SV-{cat.upper()}-Q{i:03}',kind='mcq',title=stem,scenario=stem,system=name,cluster=cluster,
      findings=[],questions=[dict(question=stem,answer=answer+'. '+explanation)],
      options=[dict(text=o,correct=j==0) for j,o in enumerate(opts)],explanation=explanation,guideline=source+'\n'+RIBAVIRIN_LABEL if cat=='hepc' and i==25 else source))
  headings=['Main topic & pathology','Investigations & diagnosis','Exam approach','Extrahepatic complications','Treatment','Pregnancy','Guidelines & prevention'] if cat in NOTES else ['Main topic & pathology','Investigations & diagnosis','Exam approach','Complications & safety','Treatment','Follow-up & special situations','Guidelines & exam pearls']
  topics=[]
  for n,(heading,spec) in enumerate(zip(headings,GROUPS[cat])):
   selected=[rows[j-1] for j in indices(spec)]
   narrative=NOTES[cat][n] if cat in NOTES else OVERVIEWS[cat] if n==0 else APPROACHES[cat] if n==2 else None
   questions=[]
   if narrative: questions.append(dict(question=heading+' — explain the approach',answer=narrative))
   if n==6:
    questions.append(dict(question='Which guidance supports this card, and what are its limits?',answer=edition+'. Reviewed 1 December 2026. This is a dated study summary, not a claim that every recommendation is universal. Check local availability, contraindications and newer guidance before prescribing.\n'+urls))
   questions.extend(dict(question=s,answer=a+'. '+e) for s,a,o,e in selected)
   # Each game is authored from this card's own clinical facts. Both correct and
   # incorrect options carry explanations; no generic filler options are used.
   game=[]
   for j,(s,a,opts,e) in enumerate(selected[:4]):
    correct=j%2==0
    game.append(dict(text=s+' → '+(a if correct else opts[1]),correct=correct,explanation='Correct answer: '+a+'. '+e))
   if len(game)<4:
    for s,a,opts,e in selected:
     for distractor in opts[1:]:
      if len(game)>=4: break
      text=s+' → '+distractor
      if text not in {g['text'] for g in game}:
       game.append(dict(text=text,correct=False,explanation='Correct answer: '+a+'. '+e))
   assert len(game)>=4 and {o['correct'] for o in game}=={True,False},cat
   topics.append(dict(id=f'SV-{cat.upper()}-T{n+1:02}',kind='topic',section='guidelines' if n==6 else 'pregnancy' if n==5 and cat in NOTES else 'topic',
       title=name+' · '+heading,scenario=heading,system=name,cluster=cluster,findings=[],questions=questions,
       challengePrompt='Select every correct pairing. Some options deliberately contain an exam trap.',challenge=game,guideline=source+'\n'+RIBAVIRIN_LABEL if cat=='hepc' and (n==5 or 25 in indices(spec)) else source))
  packs[cat]=topics+mcqs; counts[cat]=len(packs[cat]); all_mcqs.extend(mcqs)
 mixed=[]
 for cat,cards in packs.items():
  qs=[c for c in cards if c['kind']=='mcq']
  for idx in (0,6,12,20):
   item=dict(qs[idx]); item['sourceId']=item['id']; item['id']=f'SV-HEPMIXED-Q{len(mixed)+1:03}';mixed.append(item)
 packs['hepmixed']=mixed;counts['hepmixed']=100
 assert len(all_mcqs)==725 and len(mixed)==100
 if write:
  for cat,cards in packs.items():
   (ASSETS/f'toacs-{cat}.json').write_text(json.dumps(cards,ensure_ascii=False,indent=2)+'\n')
  (HERE/'manifest.json').write_text(json.dumps({'reviewed':'2026-12-01','uniqueMcqs':725,'mixedExamCount':100,'mixedReusesBankQuestions':True,'studyCards':175,'packs':counts},indent=2)+'\n')
 return packs

if __name__=='__main__':
 result=compile_packs();print(f'Built {len(result)} packs: 175 study/game cards, 725 unique MCQs, 100-question curated mixed exam.')
