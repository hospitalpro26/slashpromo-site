import {additionalPractice} from "./long-case-expansion.js";

// Independently authored study prompts aligned to the Respiratory case index; not a reproduction of the textbook.
const respiratoryPractice = {
 "schema": 1,
 "system": "respiratory",
 "revision": 1,
 "kind": "original-practice",
 "cases": [
  {
   "id": 1,
   "title": "Bronchial Asthma",
   "scenario": "A 28-year-old schoolteacher reports intermittent chest tightness and wheezing, waking at night twice this week. Symptoms vary with dust exposure; examination between episodes may be normal.",
   "reference": "https://ginasthma.org/2026-gina-strategy-report/",
   "questions": [
    {
     "question": "What diagnosis is suggested?",
     "answer": "Asthma is likely because the respiratory symptoms fluctuate over time and with triggers. Objective demonstration of variable expiratory airflow is needed where feasible."
    },
    {
     "question": "What history must be elicited?",
     "answer": "Ask about nocturnal symptoms, exercise, allergens, occupational exposure, reliever use, past exacerbations, hospital admission, adherence, inhaler technique and associated rhinitis."
    },
    {
     "question": "How would you establish the diagnosis?",
     "answer": "Perform spirometry with bronchodilator response. If initial testing is nondiagnostic, repeat during symptoms or use serial peak expiratory flow or specialist challenge testing."
    },
    {
     "question": "What are the important alternatives?",
     "answer": "Consider COPD, inducible laryngeal obstruction, cardiac failure, bronchiectasis and dysfunctional breathing according to age, exposures and examination."
    },
    {
     "question": "What is the treatment principle?",
     "answer": "Use an inhaled corticosteroid-containing strategy, address triggers and inhaler technique, give a written action plan and review control. Select the regimen and escalation using current asthma guidance."
    },
    {
     "question": "Which acute findings require urgent care?",
     "answer": "Inability to speak normally, marked breathlessness, exhaustion, altered consciousness, a quiet chest or hypoxaemia require emergency assessment and treatment."
    }
   ]
  },
  {
   "id": 2,
   "title": "Chronic Bronchitis",
   "scenario": "A 53-year-old smoker has a productive cough on most mornings over several winters, with increasing exertional breathlessness and no recent fever.",
   "reference": "https://goldcopd.org/",
   "questions": [
    {
     "question": "Define the clinical syndrome.",
     "answer": "Chronic bronchitis describes productive cough for at least three months in each of two successive years after other explanations are excluded."
    },
    {
     "question": "Can the diagnosis alone establish COPD?",
     "answer": "No. Chronic bronchitis is a symptom-defined phenotype; persistent post-bronchodilator obstruction must be established by spirometry to diagnose COPD."
    },
    {
     "question": "What exposures and risks should be assessed?",
     "answer": "Tobacco, household biomass smoke, occupational dust and fumes, recurrent respiratory infections, and symptoms suggesting tuberculosis, cancer or bronchiectasis."
    },
    {
     "question": "What would you investigate?",
     "answer": "Spirometry, oxygen saturation and a chest radiograph are useful starting points. Investigate haemoptysis, weight loss, focal signs or recurrent infections appropriately."
    },
    {
     "question": "What is the management approach?",
     "answer": "Support smoking cessation and exposure reduction, vaccination, physical activity and rehabilitation where indicated. Treat confirmed airflow obstruction with appropriate inhaled therapy."
    },
    {
     "question": "What complications should you anticipate?",
     "answer": "Exacerbations, progressive airflow limitation, respiratory failure and pulmonary hypertension in advanced lung disease."
    }
   ]
  },
  {
   "id": 3,
   "title": "Chronic Obstructive Pulmonary Disease (COPD)",
   "scenario": "A 66-year-old former smoker reports progressive exertional dyspnoea and recurrent winter exacerbations. Expiration is prolonged and breath sounds are reduced.",
   "reference": "https://goldcopd.org/",
   "questions": [
    {
     "question": "How do you confirm COPD?",
     "answer": "Demonstrate persistent airflow obstruction on post-bronchodilator spirometry, typically FEV1/FVC below 0.70, in the appropriate clinical context."
    },
    {
     "question": "How would you assess disease burden?",
     "answer": "Assess symptom limitation, exacerbation and hospitalisation history, spirometry, oxygenation, exercise tolerance and relevant comorbidities."
    },
    {
     "question": "What other diagnoses can mimic it?",
     "answer": "Asthma, heart failure, bronchiectasis, tuberculosis sequelae, interstitial lung disease and central airway obstruction."
    },
    {
     "question": "Outline long-term care.",
     "answer": "Smoking cessation, vaccinations, appropriate long-acting bronchodilation, pulmonary rehabilitation, inhaler technique review and individualised follow-up. Consider inhaled corticosteroid indications separately."
    },
    {
     "question": "What should an exacerbation assessment include?",
     "answer": "Assess breathing, oxygenation, blood gases when indicated, and consider pneumonia, pulmonary embolism, pneumothorax or heart failure. Treat the cause and severity using local protocols."
    },
    {
     "question": "When might ventilatory support be needed?",
     "answer": "Acute hypercapnic respiratory acidosis despite initial therapy warrants urgent assessment for non-invasive ventilation when appropriate, with escalation if contraindicated or unsuccessful."
    }
   ]
  },
  {
   "id": 4,
   "title": "Chronic Bronchitis with Emphysema",
   "scenario": "A 62-year-old with prolonged smoking exposure is breathless on minimal exertion, has a long-standing cough and hyperinflated chest with reduced breath sounds.",
   "reference": "https://goldcopd.org/",
   "questions": [
    {
     "question": "What does emphysema mean?",
     "answer": "Permanent enlargement of distal airspaces associated with destruction of alveolar walls. It may coexist with chronic bronchitis and COPD."
    },
    {
     "question": "Which bedside features suggest hyperinflation?",
     "answer": "Reduced chest expansion, prolonged expiration, quiet breath sounds and a hyperresonant chest may be present. None alone confirms emphysema."
    },
    {
     "question": "What tests help characterise emphysema?",
     "answer": "Spirometry establishes obstruction, lung volumes assess gas trapping, gas transfer may be reduced, and CT shows the extent and distribution when indicated."
    },
    {
     "question": "When consider alpha-1 antitrypsin deficiency?",
     "answer": "Consider testing in COPD, particularly with younger onset, limited smoking exposure, family history or characteristic emphysema distribution."
    },
    {
     "question": "How is breathlessness managed?",
     "answer": "Optimise inhaled bronchodilation, smoking cessation, exercise-based rehabilitation and comorbidity care. Assess oxygen requirement and refer selected patients for specialist interventions."
    },
    {
     "question": "Which new symptom needs urgent exclusion of complications?",
     "answer": "Sudden pleuritic pain or abrupt worsening of breathlessness should prompt assessment for pneumothorax, embolism or another acute complication."
    }
   ]
  },
  {
   "id": 5,
   "title": "Chronic Bronchitis with Cor Pulmonale",
   "scenario": "A 69-year-old with advanced airflow obstruction develops ankle oedema, exertional limitation and elevated jugular venous pressure.",
   "reference": "https://goldcopd.org/",
   "questions": [
    {
     "question": "What is cor pulmonale?",
     "answer": "Right ventricular structural or functional impairment arising from pulmonary hypertension due to lung disease or hypoxia, rather than primary left-heart disease."
    },
    {
     "question": "What findings support right-heart involvement?",
     "answer": "Elevated jugular venous pressure, peripheral oedema, hepatic congestion, a right ventricular heave or a prominent pulmonary component of the second sound."
    },
    {
     "question": "What differential diagnoses are important?",
     "answer": "Left-heart failure, pulmonary embolic disease, pulmonary arterial hypertension, renal disease and other causes of fluid retention."
    },
    {
     "question": "How would you investigate?",
     "answer": "Assess oxygenation, blood gases when indicated, ECG, chest imaging and echocardiography; evaluate alternative cardiac or thromboembolic causes."
    },
    {
     "question": "Outline management priorities.",
     "answer": "Optimise the underlying lung disease and hypoxaemia, cautiously manage congestion, assess long-term oxygen eligibility and seek specialist input for disproportionate pulmonary hypertension."
    },
    {
     "question": "Why should pulmonary vasodilators not be used routinely?",
     "answer": "Pulmonary hypertension associated with lung disease has different mechanisms and evidence from group 1 disease. Specialist classification is required before considering specific therapy."
    }
   ]
  },
  {
   "id": 6,
   "title": "Bronchiectasis",
   "scenario": "A 40-year-old has daily mucopurulent sputum, repeated chest infections and occasional blood-streaked sputum. Coarse crackles persist after coughing.",
   "reference": "https://doi.org/10.1183/13993003.01126-2025",
   "questions": [
    {
     "question": "What is bronchiectasis?",
     "answer": "A clinical syndrome associated with abnormal permanent bronchial dilatation, usually accompanied by chronic respiratory symptoms and recurrent infection."
    },
    {
     "question": "Which investigation establishes the structural diagnosis?",
     "answer": "Thin-section chest CT demonstrates bronchial dilatation, lack of normal tapering and sometimes airway wall thickening or mucus plugging."
    },
    {
     "question": "Which underlying causes should be explored?",
     "answer": "Previous infection, tuberculosis, immune deficiency, allergic bronchopulmonary aspergillosis, aspiration, ciliary disorders and cystic fibrosis in appropriate patients."
    },
    {
     "question": "What samples are useful?",
     "answer": "Sputum culture during clinical stability and exacerbations, with mycobacterial testing where indicated, helps guide targeted treatment."
    },
    {
     "question": "What is central to long-term management?",
     "answer": "Personalised airway clearance training, vaccination, physical activity, management of the cause and an individual exacerbation plan."
    },
    {
     "question": "What complication requires an emergency approach?",
     "answer": "Life-threatening haemoptysis, hypoxaemia or sepsis needs urgent stabilisation and respiratory or interventional specialist care."
    }
   ]
  },
  {
   "id": 7,
   "title": "Pleural Effusion (Tubercular)",
   "scenario": "A 35-year-old presents with fever, weight loss, pleuritic pain and a unilateral effusion in a region with a high tuberculosis burden.",
   "reference": "https://www.who.int/publications/i/item/9789240107984",
   "questions": [
    {
     "question": "Which bedside signs suggest fluid?",
     "answer": "Reduced expansion, markedly dull percussion, diminished breath sounds and reduced vocal resonance over a substantial effusion."
    },
    {
     "question": "How would you confirm and sample it?",
     "answer": "Chest imaging and thoracic ultrasound establish and localise fluid. Perform ultrasound-guided diagnostic aspiration when appropriate."
    },
    {
     "question": "What fluid investigations help establish an exudate?",
     "answer": "Measure pleural protein and LDH with paired serum samples, using Light's criteria; request cell differential and other tests according to the differential."
    },
    {
     "question": "How do you investigate tuberculosis?",
     "answer": "Obtain appropriate respiratory and pleural specimens for mycobacterial testing and culture. Pleural biomarkers and tissue sampling may support diagnosis depending on local availability."
    },
    {
     "question": "What else causes a lymphocytic exudate?",
     "answer": "Malignancy, lymphoma, other chronic infections and inflammatory conditions. A lymphocytic effusion alone does not establish TB."
    },
    {
     "question": "What is the treatment principle?",
     "answer": "Confirm or establish a strong clinical diagnosis, assess resistance and HIV status where appropriate, and use the national TB programme regimen and follow-up."
    }
   ]
  },
  {
   "id": 8,
   "title": "Lung Abscess",
   "scenario": "A patient with impaired swallowing develops fever, foul sputum and a pulmonary cavity containing an air-fluid level.",
   "reference": "https://www.nice.org.uk/guidance/ng250",
   "questions": [
    {
     "question": "What diagnosis is suggested?",
     "answer": "A lung abscess is a possible explanation for a necrotic cavity with infection. Consider competing causes before attributing it to aspiration."
    },
    {
     "question": "What predisposes to this condition?",
     "answer": "Aspiration risk, poor dentition, impaired consciousness or swallowing, airway obstruction, and immunocompromise."
    },
    {
     "question": "What alternative diagnoses must be excluded?",
     "answer": "Cavitating tuberculosis, cavitating cancer, fungal infection, septic emboli, necrotising pneumonia and loculated empyema."
    },
    {
     "question": "Which tests help?",
     "answer": "Chest radiography and contrast CT when indicated define the cavity and look for obstruction or pleural infection. Obtain appropriate microbiological samples."
    },
    {
     "question": "How is it managed?",
     "answer": "Treat infection with an appropriate regimen guided by aspiration risk, cultures and local resistance. Address aspiration and source factors; involve specialists if response is poor."
    },
    {
     "question": "When should the diagnosis be reconsidered?",
     "answer": "Persistent fever, enlarging cavity, recurrent haemoptysis or lack of radiographic improvement should trigger reassessment for obstruction, resistant organisms or another diagnosis."
    }
   ]
  },
  {
   "id": 9,
   "title": "Bronchial Carcinoma",
   "scenario": "A 61-year-old with a smoking history reports unexplained weight loss, new persistent cough and haemoptysis. Imaging shows a suspicious lung lesion.",
   "reference": "https://www.nice.org.uk/guidance/ng122",
   "questions": [
    {
     "question": "What findings raise suspicion of cancer?",
     "answer": "Persistent or changing cough, unexplained haemoptysis, weight loss, chest pain, focal signs, recurrent pneumonia in the same region or clubbing."
    },
    {
     "question": "Which pathological groups matter clinically?",
     "answer": "Small-cell lung cancer and non-small-cell lung cancer, including adenocarcinoma and squamous carcinoma, have different staging and treatment pathways."
    },
    {
     "question": "How would you obtain a diagnosis?",
     "answer": "Refer through the lung cancer pathway. Obtain appropriate CT staging and choose tissue sampling that provides diagnosis and staging while minimising risk."
    },
    {
     "question": "Why is molecular testing relevant?",
     "answer": "Actionable molecular alterations and immune markers may guide systemic therapy in eligible patients with non-small-cell lung cancer."
    },
    {
     "question": "What determines the treatment plan?",
     "answer": "Histology, stage, molecular profile, cardiopulmonary reserve, performance status and patient goals. Review in a multidisciplinary team."
    },
    {
     "question": "Which complications require urgent assessment?",
     "answer": "Major haemoptysis, central airway obstruction, spinal cord compression, symptomatic brain metastases, and severe superior vena cava obstruction."
    }
   ]
  },
  {
   "id": 10,
   "title": "Consolidation",
   "scenario": "A 47-year-old develops fever, productive cough and focal pleuritic pain. Examination reveals bronchial breathing and increased vocal resonance at one base.",
   "reference": "https://www.nice.org.uk/guidance/ng250",
   "questions": [
    {
     "question": "What does consolidation describe?",
     "answer": "Replacement of alveolar air by material such as inflammatory exudate, blood or cells. It is a physical and imaging pattern, not an aetiological diagnosis."
    },
    {
     "question": "How does it differ from a pleural effusion on examination?",
     "answer": "Both can cause dull percussion, but consolidation with a patent bronchus often produces bronchial breathing and increased vocal resonance; effusion usually reduces sound transmission."
    },
    {
     "question": "What are common causes?",
     "answer": "Pneumonia, aspiration, pulmonary haemorrhage, infarction, organising pneumonia and some malignancies."
    },
    {
     "question": "What investigations assess acute pneumonia?",
     "answer": "Assess physiological severity, oxygenation and chest imaging. Microbiology, laboratory testing and blood gas evaluation depend on severity and context."
    },
    {
     "question": "What guides treatment?",
     "answer": "Clinical severity, likely pathogen, acquisition setting, allergy, local resistance and complications guide antimicrobial and supportive care."
    },
    {
     "question": "What if the opacity persists?",
     "answer": "Reassess the diagnosis and consider obstruction or malignancy, particularly with smoking history or recurrent focal disease."
    }
   ]
  },
  {
   "id": 11,
   "title": "Pneumothorax",
   "scenario": "A young adult presents with abrupt unilateral pleuritic pain and breathlessness. Breath sounds are reduced on that side.",
   "reference": "https://www.brit-thoracic.org.uk/clinical-resources/guidelines/pleural-disease/",
   "questions": [
    {
     "question": "What is pneumothorax?",
     "answer": "Air within the pleural space, causing partial or complete collapse of the adjacent lung."
    },
    {
     "question": "How are spontaneous pneumothoraces classified?",
     "answer": "Primary occurs without recognised underlying lung disease; secondary occurs in established lung disease and may cause more physiological compromise."
    },
    {
     "question": "What signs suggest tension physiology?",
     "answer": "Severe respiratory or circulatory compromise with unilateral reduced air entry should raise concern. Do not rely on late signs such as tracheal deviation."
    },
    {
     "question": "How do you confirm a stable pneumothorax?",
     "answer": "Chest imaging or skilled bedside ultrasound can confirm it. CT may clarify uncertainty in selected stable cases."
    },
    {
     "question": "What determines management in a stable adult?",
     "answer": "Symptoms, physiological status, underlying lung disease, recurrence risk, follow-up and local expertise guide observation, ambulatory care, aspiration or drainage."
    },
    {
     "question": "What is the immediate priority when tension pneumothorax is suspected?",
     "answer": "Arrange emergency decompression by trained clinicians without waiting for imaging in an unstable patient, followed by definitive pleural management."
    }
   ]
  },
  {
   "id": 12,
   "title": "Collapse of the Lung",
   "scenario": "An inpatient develops hypoxaemia with reduced expansion and radiographic lobar volume loss after surgery.",
   "reference": "https://www.nice.org.uk/guidance/ng250",
   "questions": [
    {
     "question": "Define atelectasis.",
     "answer": "Loss of aeration and volume in part or all of the lung, due to airway obstruction, compression or other mechanisms."
    },
    {
     "question": "Which radiographic features indicate volume loss?",
     "answer": "Displaced fissures, elevated hemidiaphragm, crowded vessels, or movement of hilar and mediastinal structures toward the affected side."
    },
    {
     "question": "How can collapse differ from a large effusion?",
     "answer": "Collapse generally pulls structures toward the affected side; a large effusion may displace them away, although combined pathology can alter this pattern."
    },
    {
     "question": "What common causes should be explored?",
     "answer": "Mucus plugging, endobronchial obstruction, foreign body, post-operative splinting and external compression."
    },
    {
     "question": "What does initial management involve?",
     "answer": "Treat the cause, support oxygenation as required, optimise pain control and mobilisation, and arrange respiratory physiotherapy or airway intervention when indicated."
    },
    {
     "question": "When is bronchoscopy useful?",
     "answer": "Suspected obstructing lesion, foreign body, or persistent collapse despite appropriate treatment warrants specialist consideration."
    }
   ]
  },
  {
   "id": 13,
   "title": "Superior Vena Cava (SVC) Obstruction",
   "scenario": "A patient with a mediastinal mass develops facial swelling, distended chest-wall veins and breathlessness that worsens when bending forward.",
   "reference": "https://www.nice.org.uk/guidance/ng122",
   "questions": [
    {
     "question": "What is the syndrome?",
     "answer": "Impaired venous return through the superior vena cava, producing venous congestion of the head, neck and upper limbs."
    },
    {
     "question": "What causes should be considered?",
     "answer": "Thoracic malignancy, mediastinal disease and catheter-associated thrombosis are important causes."
    },
    {
     "question": "What examination findings support it?",
     "answer": "Facial or upper-limb oedema, dilated collateral veins, neck venous distension and sometimes cyanosis."
    },
    {
     "question": "What imaging is useful?",
     "answer": "Contrast-enhanced CT of the chest assesses the site, degree and cause of obstruction and assists specialist planning."
    },
    {
     "question": "What features suggest an immediate emergency?",
     "answer": "Stridor, severe respiratory distress, confusion or neurological compromise from cerebral oedema, and haemodynamic instability."
    },
    {
     "question": "How is definitive treatment selected?",
     "answer": "Urgent multidisciplinary assessment determines whether endovascular intervention, malignancy-directed treatment or thrombosis management is appropriate. Obtain tissue diagnosis when safe and feasible."
    }
   ]
  },
  {
   "id": 14,
   "title": "Diffuse Parenchymal Lung Disease (DPLD)",
   "scenario": "A 58-year-old has progressive exertional dyspnoea, dry cough and bilateral fine inspiratory crackles without signs of airway obstruction.",
   "reference": "https://www.thoracic.org/",
   "questions": [
    {
     "question": "What group of disorders is suggested?",
     "answer": "Interstitial or diffuse parenchymal lung disease, a heterogeneous group involving lung interstitium and sometimes alveoli or small airways."
    },
    {
     "question": "What history is crucial?",
     "answer": "Occupational and environmental exposures, drugs, smoking, connective tissue disease symptoms, family history and tempo of progression."
    },
    {
     "question": "How would you characterise lung function?",
     "answer": "Spirometry and lung volumes may show restriction; diffusion capacity and exercise oxygenation help assess gas-transfer impairment and functional severity."
    },
    {
     "question": "Which imaging is central?",
     "answer": "High-resolution chest CT characterises the distribution and pattern; multidisciplinary review integrates imaging, exposures, serology and pathology when required."
    },
    {
     "question": "How do you decide therapy?",
     "answer": "Establish the subtype and underlying cause. Fibrotic, inflammatory and exposure-related disorders require different treatments; specialist evaluation is essential."
    },
    {
     "question": "What complications need monitoring?",
     "answer": "Progressive respiratory impairment, exertional hypoxaemia, acute exacerbation and pulmonary hypertension."
    }
   ]
  },
  {
   "id": 15,
   "title": "Cystic Fibrosis",
   "scenario": "A young adult with childhood respiratory infections, bronchiectasis and poor weight gain reports chronic sputum production and gastrointestinal symptoms.",
   "reference": "https://www.cff.org/medical-professionals/cf-diagnosis-clinical-care-guidelines",
   "questions": [
    {
     "question": "What is the underlying mechanism?",
     "answer": "Pathogenic CFTR dysfunction affects epithelial ion and water transport, leading to abnormal secretions and multisystem disease."
    },
    {
     "question": "What clinical clues support cystic fibrosis?",
     "answer": "Recurrent sinopulmonary infection, bronchiectasis, pancreatic insufficiency or malabsorption, poor growth and male infertility are possible clues."
    },
    {
     "question": "How is the diagnosis established?",
     "answer": "A compatible phenotype or screening result plus objective evidence of CFTR dysfunction; sweat chloride testing and CFTR analysis are central."
    },
    {
     "question": "How are equivocal sweat tests handled?",
     "answer": "Repeat testing at an experienced centre and specialist genetic or functional evaluation are needed; interpretation depends on the clinical setting."
    },
    {
     "question": "Outline multidisciplinary management.",
     "answer": "Airway clearance, targeted infection management, nutritional support, pancreatic enzyme replacement if indicated, complication screening and genotype-appropriate CFTR modulators where eligible."
    },
    {
     "question": "Which complications should be screened for?",
     "answer": "CF-related diabetes, liver disease, nutritional deficiencies, declining lung function and fertility issues, alongside airway microbiology."
    }
   ]
  }
 ]
};

// Original cardiovascular clinical practice aligned to Chapter 3 topic titles.
const cardiovascularPractice = {
 "schema": 1,
 "system": "cardiovascular",
 "revision": 1,
 "kind": "original-practice",
 "cases": [
  {
   "id": 1,
   "title": "Mitral Stenosis",
   "scenario": "A young adult with previous rheumatic fever develops exertional dyspnoea and palpitations, with an apical diastolic rumble.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "Explain the haemodynamics.",
     "answer": "Obstructed left ventricular filling increases left atrial pressure and can produce pulmonary congestion."
    },
    {
     "question": "Which auscultatory findings support the diagnosis?",
     "answer": "An apical low-pitched diastolic murmur, opening snap and loud S1 may occur with mobile rheumatic leaflets; calcification and low flow can alter them."
    },
    {
     "question": "What complications should be assessed?",
     "answer": "Atrial fibrillation, embolism, haemoptysis, pulmonary hypertension and right-heart failure."
    },
    {
     "question": "How is severity investigated?",
     "answer": "Echocardiography evaluates valve area, morphology, gradient at the recorded heart rate, regurgitation and pulmonary pressure."
    },
    {
     "question": "What is the anticoagulation consideration in AF?",
     "answer": "For rheumatic moderate or severe mitral stenosis with atrial fibrillation, vitamin K antagonist therapy is generally preferred over direct oral anticoagulants."
    },
    {
     "question": "When is definitive intervention considered?",
     "answer": "Significant symptoms or high-risk findings require valve-team assessment for balloon commissurotomy or surgery based on anatomy, regurgitation and atrial thrombus."
    }
   ]
  },
  {
   "id": 2,
   "title": "Mitral Regurgitation",
   "scenario": "A middle-aged patient with exertional breathlessness has a displaced apex and a pansystolic murmur radiating toward the axilla.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "What causes the murmur?",
     "answer": "Systolic leakage through an incompletely closed mitral valve loads the left atrium and ventricle."
    },
    {
     "question": "Differentiate primary from secondary MR.",
     "answer": "Primary disease involves the valve apparatus; secondary regurgitation arises from ventricular or atrial remodelling."
    },
    {
     "question": "How can acute severe MR present?",
     "answer": "Acute pulmonary oedema or shock, sometimes after infarction or infection; chronic physical signs may be absent."
    },
    {
     "question": "What does echo establish?",
     "answer": "Mechanism, severity, chamber size, ventricular function and pulmonary pressure using integrated measurements."
    },
    {
     "question": "What complications follow chronic MR?",
     "answer": "Atrial fibrillation, heart failure, pulmonary hypertension and ventricular dysfunction."
    },
    {
     "question": "How is management planned?",
     "answer": "Treat contributing disease and refer significant lesions for evaluation of repair, replacement or selected transcatheter intervention."
    }
   ]
  },
  {
   "id": 3,
   "title": "Mixed Mitral Stenosis with Mitral Regurgitation",
   "scenario": "A person with rheumatic valve disease has both apical systolic and diastolic murmurs and reduced exercise tolerance.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "Why can both lesions coexist?",
     "answer": "Commissural fusion limits opening while distorted leaflets may fail to close."
    },
    {
     "question": "What determines symptoms?",
     "answer": "Combined pressure and volume load, rhythm, heart rate and ventricular function."
    },
    {
     "question": "Why not rely on one Doppler number?",
     "answer": "Regurgitation changes transmitral flow; gradients must be interpreted with anatomy and regurgitation severity."
    },
    {
     "question": "Which complications are important?",
     "answer": "Atrial arrhythmia, embolism, pulmonary hypertension and congestion."
    },
    {
     "question": "Is balloon commissurotomy suitable for every case?",
     "answer": "No. Significant associated regurgitation generally makes isolated balloon treatment unsuitable."
    },
    {
     "question": "What is the treatment strategy?",
     "answer": "Manage symptoms and assess the combined lesions with a specialist valve team before choosing intervention."
    }
   ]
  },
  {
   "id": 4,
   "title": "Aortic Stenosis",
   "scenario": "An older adult has exertional presyncope and chest pressure, with an ejection murmur radiating to the carotids.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "Which signs support stenosis?",
     "answer": "A delayed carotid upstroke and crescendo-decrescendo systolic murmur may occur; their intensity depends on flow."
    },
    {
     "question": "What are common causes?",
     "answer": "Age-related calcification, bicuspid valve and rheumatic disease."
    },
    {
     "question": "Why may syncope occur on exertion?",
     "answer": "Fixed outflow obstruction limits cardiac output augmentation."
    },
    {
     "question": "What is the key investigation?",
     "answer": "Echo with jet velocity, mean gradient, valve area, flow and ventricular function; discordant findings may need additional testing."
    },
    {
     "question": "Which symptoms need expedited referral?",
     "answer": "New exertional angina, syncope, dyspnoea or decline in functional capacity."
    },
    {
     "question": "What determines replacement strategy?",
     "answer": "Severity, symptoms, anatomy, age, procedural risk, durability and preferences guide surgical versus transcatheter assessment."
    }
   ]
  },
  {
   "id": 5,
   "title": "Aortic Regurgitation",
   "scenario": "A patient with exertional dyspnoea and pounding heartbeats has wide pulse pressure and an early diastolic murmur.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "What is the haemodynamic defect?",
     "answer": "Diastolic flow into the left ventricle adds volume load; acute regurgitation may rapidly increase filling pressure."
    },
    {
     "question": "What causes should be considered?",
     "answer": "Valve disease, bicuspid valve, endocarditis, root dilatation and acute aortic dissection."
    },
    {
     "question": "How can the murmur be elicited?",
     "answer": "Listen along the left sternal edge with the patient leaning forward at end-expiration."
    },
    {
     "question": "Which imaging is required?",
     "answer": "Echo evaluates severity, ventricular dimensions and function, valve and root; CT or MRI can define aortic anatomy."
    },
    {
     "question": "Which presentation is an emergency?",
     "answer": "Abrupt chest or back pain, shock or pulmonary oedema with possible acute regurgitation needs urgent assessment."
    },
    {
     "question": "When is intervention considered?",
     "answer": "Severe disease with symptoms, ventricular enlargement or dysfunction, or relevant aortic indications prompts specialist referral."
    }
   ]
  },
  {
   "id": 6,
   "title": "Mixed Aortic Stenosis and Regurgitation",
   "scenario": "A patient with progressive exertional limitation has both a systolic ejection and early diastolic murmur.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/All-ESC-Practice-Guidelines/Valvular-Heart-Disease",
   "questions": [
    {
     "question": "How do the lesions load the ventricle?",
     "answer": "Stenosis increases pressure load; regurgitation increases volume load."
    },
    {
     "question": "Can pulse pressure grade both lesions?",
     "answer": "No. Opposing effects on pulse contour make bedside grading unreliable."
    },
    {
     "question": "What should imaging report?",
     "answer": "Both lesions, flow state, valve morphology, aorta and ventricular size and function."
    },
    {
     "question": "Why may velocity be increased?",
     "answer": "Regurgitation increases forward systolic flow and may influence gradients."
    },
    {
     "question": "What indicates progression?",
     "answer": "Angina, presyncope, declining exercise capacity, congestion or deteriorating ventricular measurements."
    },
    {
     "question": "How is intervention planned?",
     "answer": "Integrate combined burden, symptoms and imaging trends with specialist valve-team review."
    }
   ]
  },
  {
   "id": 7,
   "title": "Congestive Cardiac Failure with Valvular Lesion",
   "scenario": "A patient with known valve disease develops orthopnoea, crackles, elevated JVP and peripheral oedema.",
   "reference": "https://hfsa.org/hfguidelines2022",
   "questions": [
    {
     "question": "What syndrome is suggested?",
     "answer": "Heart failure with pulmonary and systemic congestion; identify the mechanical lesion and ventricular physiology."
    },
    {
     "question": "What must be assessed urgently?",
     "answer": "Oxygenation, work of breathing, blood pressure, perfusion and rhythm; identify shock or acute pulmonary oedema."
    },
    {
     "question": "Which tests help define the cause?",
     "answer": "ECG, chest imaging, renal function, electrolytes, natriuretic peptides when useful, and echocardiography."
    },
    {
     "question": "What may precipitate decompensation?",
     "answer": "Arrhythmia, infection, ischaemia, anaemia, uncontrolled pressure or progression of valve disease."
    },
    {
     "question": "How should congestion be treated?",
     "answer": "Monitored diuretic therapy and respiratory support when indicated, adjusted to perfusion, renal function and valve haemodynamics."
    },
    {
     "question": "Why is definitive valve assessment essential?",
     "answer": "Medical therapy may relieve symptoms and treat ventricular dysfunction but cannot remove a severe fixed mechanical lesion."
    }
   ]
  },
  {
   "id": 8,
   "title": "Hypertension",
   "scenario": "A 46-year-old with repeated elevated clinic blood pressure is asymptomatic and has a family history of early stroke.",
   "reference": "https://www.escardio.org/Guidelines/Clinical-Practice-Guidelines/all-esc-practice-guidelines/elevated-blood-pressure-and-hypertension",
   "questions": [
    {
     "question": "How is persistent hypertension confirmed?",
     "answer": "Use repeated standardised readings and out-of-office monitoring where feasible unless urgent circumstances require action."
    },
    {
     "question": "Describe correct office measurement.",
     "answer": "Validated device, appropriate cuff, rest, supported arm, initial measurements in both arms; standing readings when indicated."
    },
    {
     "question": "Which baseline assessments matter?",
     "answer": "Cardiovascular risk, renal function, urine albumin, glucose, lipids and ECG, with targeted assessment for organ injury."
    },
    {
     "question": "When suspect a secondary cause?",
     "answer": "Young or abrupt onset, resistant hypertension, hypokalaemia, renal disease or suggestive endocrine or sleep symptoms."
    },
    {
     "question": "What defines hypertensive emergency?",
     "answer": "Severe pressure elevation with acute target-organ injury, not the numerical reading alone."
    },
    {
     "question": "Outline chronic management.",
     "answer": "Lifestyle measures and individualised medicines and targets; monitor response, tolerance, organ risk and adherence."
    }
   ]
  },
  {
   "id": 9,
   "title": "Subacute Bacterial Endocarditis",
   "scenario": "A patient with a valve abnormality has several weeks of fever, weight loss and a new murmur.",
   "reference": "https://www.acc.org/latest-in-cardiology/ten-points-to-remember/2023/08/29/20/49/2023-esc-guidelines-for-endocarditis-esc-2023",
   "questions": [
    {
     "question": "What diagnosis is concerning?",
     "answer": "Infective endocarditis, including a subacute native or prosthetic valve presentation."
    },
    {
     "question": "How should cultures be obtained?",
     "answer": "Obtain multiple peripheral blood culture sets before antibiotics when feasible; do not delay emergency treatment in an unstable patient."
    },
    {
     "question": "What imaging is appropriate?",
     "answer": "Start with transthoracic echo; transoesophageal echo or additional imaging is needed in selected cases, including high suspicion with nondiagnostic findings."
    },
    {
     "question": "Which complications should be sought?",
     "answer": "Valve destruction, heart failure, embolic events, abscess and conduction abnormalities."
    },
    {
     "question": "What guides antimicrobial treatment?",
     "answer": "Organism, susceptibility, native versus prosthetic valve, renal function and specialist guidance."
    },
    {
     "question": "When is surgery considered urgently?",
     "answer": "Heart failure from severe valve dysfunction, uncontrolled infection or abscess, or high embolic risk warrants prompt team assessment."
    }
   ]
  },
  {
   "id": 10,
   "title": "Rheumatic Fever",
   "scenario": "A teenager develops migratory large-joint pain and fever following a sore throat, with a new apical murmur.",
   "reference": "https://www.who.int/publications/i/item/9789240100077",
   "questions": [
    {
     "question": "Explain the mechanism.",
     "answer": "An immune-mediated inflammatory illness following group A streptococcal infection."
    },
    {
     "question": "How is diagnosis supported?",
     "answer": "Use risk-adjusted Jones criteria and evidence of preceding streptococcal infection in the appropriate context, recognising exceptions."
    },
    {
     "question": "Why obtain echocardiography?",
     "answer": "It can demonstrate clinical or subclinical carditis and define valve involvement."
    },
    {
     "question": "What differential diagnoses matter?",
     "answer": "Septic arthritis, infective endocarditis, reactive arthritis and other inflammatory disorders."
    },
    {
     "question": "What is initial management?",
     "answer": "Eradicate streptococcal infection, treat inflammation, assess carditis and manage heart failure if present."
    },
    {
     "question": "Why is secondary prophylaxis important?",
     "answer": "Recurrences can worsen chronic valve damage; arrange appropriate long-term antibiotic prophylaxis and follow-up."
    }
   ]
  },
  {
   "id": 11,
   "title": "Eisenmenger’s Syndrome",
   "scenario": "A young adult with a longstanding unrepaired congenital shunt has cyanosis, clubbing and exercise limitation.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Explain the physiology.",
     "answer": "Longstanding pulmonary overcirculation and pressure may cause high pulmonary vascular resistance with bidirectional or reversed shunting."
    },
    {
     "question": "Which defects can cause it?",
     "answer": "Large VSD, ASD, PDA and other systemic-to-pulmonary communications."
    },
    {
     "question": "What assessments are needed?",
     "answer": "Specialist echo, oxygen saturation, blood counts, iron status and selected advanced haemodynamic evaluation."
    },
    {
     "question": "Why is closure hazardous?",
     "answer": "Removing the communication in irreversible pulmonary vascular disease may precipitate right ventricular failure."
    },
    {
     "question": "Should erythrocytosis automatically be treated by venesection?",
     "answer": "No. Evaluate hydration, iron status and symptoms; avoid routine phlebotomy for haematocrit alone."
    },
    {
     "question": "What is the long-term approach?",
     "answer": "Adult congenital and pulmonary hypertension care, targeted therapy when indicated, prevention of complications and counselling on high-risk pregnancy."
    }
   ]
  },
  {
   "id": 12,
   "title": "Tetralogy of Fallot",
   "scenario": "An adult with childhood cyanotic congenital heart disease has reduced exercise capacity and an ejection systolic murmur.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Name the four components.",
     "answer": "VSD, right ventricular outflow obstruction, overriding aorta and right ventricular hypertrophy."
    },
    {
     "question": "What determines cyanosis?",
     "answer": "Outflow obstruction and systemic vascular resistance influence right-to-left flow across the VSD."
    },
    {
     "question": "Which signs may occur before repair?",
     "answer": "Cyanosis, clubbing and an outflow ejection murmur, whose loudness does not directly grade cyanosis."
    },
    {
     "question": "How is anatomy evaluated?",
     "answer": "Echo, ECG and oxygenation; MRI or CT and haemodynamic assessment as indicated."
    },
    {
     "question": "What complications can follow repair?",
     "answer": "Pulmonary regurgitation, RV enlargement or dysfunction, residual obstruction and arrhythmias."
    },
    {
     "question": "What surveillance is needed?",
     "answer": "Lifelong adult congenital follow-up with ventricular, valve, rhythm and functional assessment."
    }
   ]
  },
  {
   "id": 13,
   "title": "Ventricular Septal Defect (VSD)",
   "scenario": "A young adult has a childhood murmur, reduced exercise tolerance and a harsh lower left parasternal pansystolic murmur.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Define VSD.",
     "answer": "A communication between ventricles whose impact depends on size, pressure gradient and pulmonary vascular resistance."
    },
    {
     "question": "Why can a small defect be loud?",
     "answer": "A restrictive opening can generate high-velocity turbulent flow despite a small shunt."
    },
    {
     "question": "What consequences follow a large shunt?",
     "answer": "Pulmonary overcirculation, ventricular volume loading, heart failure and pulmonary vascular disease."
    },
    {
     "question": "Which tests establish significance?",
     "answer": "Echo defines site, size, direction and cardiac effects; additional haemodynamic studies when necessary."
    },
    {
     "question": "What complications should be considered?",
     "answer": "Aortic cusp prolapse or regurgitation, infection, ventricular dysfunction and pulmonary hypertension."
    },
    {
     "question": "How is closure selected?",
     "answer": "Assess shunt burden, chamber enlargement, complications and operability; established Eisenmenger physiology generally precludes closure."
    }
   ]
  },
  {
   "id": 14,
   "title": "Atrial Septal Defect (ASD)",
   "scenario": "A 31-year-old with exertional fatigue has a wide relatively fixed split second heart sound and pulmonary flow murmur.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Explain the lesion.",
     "answer": "An atrial communication may cause left-to-right shunting and right-heart volume overload."
    },
    {
     "question": "Why may S2 splitting be fixed?",
     "answer": "Increased right-sided filling and altered respiratory variation delay pulmonary valve closure."
    },
    {
     "question": "Which types are important?",
     "answer": "Secundum, primum and sinus venosus defects have different anatomy and repair options."
    },
    {
     "question": "What should imaging assess?",
     "answer": "Defect type, right-heart enlargement, shunting, pulmonary pressures and associated venous anomalies."
    },
    {
     "question": "Which late complications occur?",
     "answer": "Atrial arrhythmia, right ventricular dysfunction, pulmonary hypertension and possible paradoxical embolism."
    },
    {
     "question": "When is closure appropriate?",
     "answer": "Use specialist assessment of right-heart load, shunt direction, resistance and anatomy; irreversible pulmonary vascular disease is a contraindication."
    }
   ]
  },
  {
   "id": 15,
   "title": "Patent Ductus Arteriosus (PDA)",
   "scenario": "A young adult has bounding pulses and a continuous murmur below the left clavicle.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Define PDA.",
     "answer": "Persistence of the fetal connection between proximal descending aorta and pulmonary artery."
    },
    {
     "question": "Why is the murmur continuous?",
     "answer": "An aortic-to-pulmonary pressure gradient can persist through systole and diastole."
    },
    {
     "question": "What is differential cyanosis?",
     "answer": "Right-to-left ductal flow may produce lower-limb cyanosis greater than right upper-limb cyanosis."
    },
    {
     "question": "What does echo evaluate?",
     "answer": "Duct anatomy, flow, ventricular loading and function, pulmonary pressures and associated lesions."
    },
    {
     "question": "What complications may occur?",
     "answer": "Heart failure, pulmonary vascular disease and infective complications."
    },
    {
     "question": "How is closure considered?",
     "answer": "Refer significant or otherwise indicated shunts for assessment; closure can be harmful with established irreversible pulmonary vascular disease."
    }
   ]
  },
  {
   "id": 16,
   "title": "Coarctation of Aorta",
   "scenario": "A young adult has upper-limb hypertension, leg fatigue and delayed weak femoral pulses.",
   "reference": "https://doi.org/10.1161/CIR.0000000000001402",
   "questions": [
    {
     "question": "Describe the anatomical defect.",
     "answer": "Aortic narrowing, usually near the isthmus, producing proximal hypertension and distal flow limitation."
    },
    {
     "question": "What is the bedside approach?",
     "answer": "Compare arm and leg pressures, assess radiofemoral delay and listen over the chest and back."
    },
    {
     "question": "Which associated conditions matter?",
     "answer": "Bicuspid aortic valve, other congenital lesions and aortic dilatation."
    },
    {
     "question": "How is anatomy defined?",
     "answer": "Echo assesses cardiac effects; CT or MR angiography defines narrowing, arch and collaterals."
    },
    {
     "question": "What complications persist after repair?",
     "answer": "Residual hypertension, recurrent obstruction, aneurysm, dissection and associated valve disease."
    },
    {
     "question": "How is management planned?",
     "answer": "Treat hypertension and refer significant narrowing for congenital specialist catheter or surgical evaluation; lifelong surveillance is needed."
    }
   ]
  },
  {
   "id": 17,
   "title": "Hypertrophic Cardiomyopathy",
   "scenario": "A young adult with exertional presyncope and family history of sudden death has a murmur increasing on standing.",
   "reference": "https://professional.heart.org/en/science-news/2024-guideline-for-the-management-of-hypertrophic-cardiomyopathy/",
   "questions": [
    {
     "question": "What is the suspected phenotype?",
     "answer": "Otherwise unexplained myocardial hypertrophy; exclude loading conditions and other phenocopies."
    },
    {
     "question": "Why may standing increase the murmur?",
     "answer": "Lower ventricular filling can increase dynamic outflow obstruction."
    },
    {
     "question": "What imaging is useful?",
     "answer": "Echo for hypertrophy, obstruction and function; MRI can refine anatomy and tissue characterisation."
    },
    {
     "question": "What contributes to sudden death risk assessment?",
     "answer": "Prior ventricular arrhythmia, unexplained syncope, family history and relevant imaging findings in structured specialist assessment."
    },
    {
     "question": "What should relatives be offered?",
     "answer": "Family counselling, ECG and echo screening, and genetic counselling or testing when indicated."
    },
    {
     "question": "Outline treatment principles.",
     "answer": "Individualise symptom and obstruction management, AF care, activity counselling and sudden death prevention, including device or advanced treatment assessment when indicated."
    }
   ]
  }
 ]
};

const studyCollections = {respiratory:respiratoryPractice, cardiovascular:cardiovascularPractice, ...additionalPractice};

export async function longCases(req, env, account, isOwner, helpers) {
 const {json, readJson, limited, random, digest} = helpers;
 const db = env.DB;
 const url = new URL(req.url);
 const path = url.pathname;
 const ownerPath = '/v1/owner/long-cases';
 const memberPath = '/v1/long-cases';
 const idPattern = /^[a-f0-9]{32}$/;
 const unavailable = () => json({error:'Book access changed. Refresh and try again.'},409);
 const wrongMethod = () => json({error:'Method not allowed'},405);
 const current = async () => await db.prepare('SELECT status,revision FROM long_case_access WHERE account_id=?')
  .bind(account.id).first() || {status:'locked', revision:0};

 if (path === memberPath + '/access') {
  if (req.method !== 'GET') return wrongMethod();
  const state = await current();
  return json(state.status === 'approved' ? {...state, accountId:account.id} : state);
 }
 if (path === memberPath + '/request') {
  if (req.method !== 'POST') return wrongMethod();
  const state = await current();
  if (state.status === 'pending' || state.status === 'approved') return json(state);
  if (await limited(db,'long-cases-code:'+account.id,10,900)) return json({error:'Too many attempts. Try again in 15 minutes.'},429);
  const body = await readJson(req,512);
  const code = typeof body?.code === 'string' ? body.code.replace(/[ -]/g,'').toLowerCase() : '';
  if (!idPattern.test(code)) return json({error:'Enter the personal code issued for your account.'},400);
  const result = await db.prepare("UPDATE long_case_access SET status='pending', code_hash=NULL, revision=revision+1, updated_at=?, updated_by=? WHERE account_id=? AND status='issued' AND code_hash=? RETURNING status,revision")
   .bind(new Date().toISOString(),account.id,account.id,await digest(code)).first();
  if (result) return json(result);
  const latest = await current();
  if (latest.status === 'pending' || latest.status === 'approved') return json(latest);
  return json({error:'This code is unavailable for your account.'},403);
 }
 const studyMatch = /^\/v1\/long-cases\/study\/([a-z-]+)$/.exec(path);
 if (studyMatch && Object.prototype.hasOwnProperty.call(studyCollections,studyMatch[1])) {
  if (req.method !== 'GET') return wrongMethod();
  if ((await current()).status !== 'approved') return json({error:'Owner approval required'},403);
  return json(studyCollections[studyMatch[1]]);
 }
 if (path !== ownerPath && !path.startsWith(ownerPath + '/')) return json({error:'Not found'},404);
 if (!isOwner) return json({error:'Forbidden'},403);
 if (path === ownerPath) {
  if (req.method !== 'GET') return wrongMethod();
  const query = (url.searchParams.get('q') || '').trim();
  const after = url.searchParams.get('after') || '';
  const status = url.searchParams.get('status') || '';
  if (query.length > 150 || (after && !idPattern.test(after)) || !['','locked','issued','pending','approved','revoked'].includes(status))
   return json({error:'Invalid member filter'},400);
  const rows = await db.prepare(`SELECT a.id,a.name,a.email,COALESCE(b.status,'locked') AS status,COALESCE(b.revision,0) AS revision
   FROM membership_accounts a LEFT JOIN long_case_access b ON b.account_id=a.id
   WHERE a.status='approved' AND a.eligible_for_approval=1 AND a.id>?
    AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)
    AND (?='' OR COALESCE(b.status,'locked')=?)
   ORDER BY a.id LIMIT 51`).bind(after,query,query,query,status,status).all();
  return json({accounts:rows.results.slice(0,50),next:rows.results.length>50?rows.results[49].id:null});
 }
 const action = path.slice(ownerPath.length+1);
 if (!['issue','approve','revoke'].includes(action)) return json({error:'Not found'},404);
 if (req.method !== 'POST') return wrongMethod();
 if (await limited(db,'long-cases-owner:'+account.id,120,600)) return json({error:'Too many changes. Try again later.'},429);
 const body = await readJson(req,1024);
 if (!body || !idPattern.test(body.accountId || '') || !Number.isSafeInteger(body.expectedRevision) || body.expectedRevision < 0)
  return json({error:'Select an account and refresh its book status.'},400);
 const target = body.accountId;
 const revision = body.expectedRevision;
 const timestamp = new Date().toISOString();
 const eligible = "EXISTS(SELECT 1 FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1)";
 if (action === 'issue') {
  const secret = random(16);
  const codeHash = await digest(secret);
  const changed = revision === 0
   ? await db.prepare("INSERT INTO long_case_access(account_id,status,code_hash,revision,updated_at,updated_by) SELECT ?,'issued',?,1,?,? WHERE "+eligible+" ON CONFLICT(account_id) DO NOTHING RETURNING status,revision")
     .bind(target,codeHash,timestamp,account.id,target).first()
   : await db.prepare("UPDATE long_case_access SET status='issued',code_hash=?,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND status IN ('issued','revoked') AND "+eligible+" RETURNING status,revision")
     .bind(codeHash,timestamp,account.id,target,revision,target).first();
  return changed ? json({...changed,code:secret.toUpperCase().match(/.{4}/g).join('-')}) : unavailable();
 }
 const nextState = action === 'approve' ? 'approved' : 'revoked';
 const allowed = action === 'approve' ? "status='pending'" : "status IN ('issued','pending','approved')";
 const changed = await db.prepare('UPDATE long_case_access SET status=?,code_hash=NULL,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND '+allowed+' AND '+eligible+' RETURNING status,revision')
  .bind(nextState,timestamp,account.id,target,revision,target).first();
 return changed ? json(changed) : unavailable();
}
