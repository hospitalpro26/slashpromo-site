import {test} from 'node:test';
import assert from 'node:assert/strict';
import {setup,call} from './account-fixture.mjs';

const ownerApi='/v1/owner/long-cases', memberApi='/v1/long-cases';

test('Long Cases codes are account-bound, single-use and independently approved',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test');
 const first=await member('first@example.test');
 const second=await member('second@example.test');
 const action=(name,revision,auth=owner.auth)=>call(env,ownerApi+'/'+name,{accountId:first.id,expectedRevision:revision},auth);
 const redeem=(code,auth)=>call(env,memberApi+'/request',{code},auth);
 assert.equal((await call(env,memberApi+'/access')).status,401);
 assert.equal((await call(env,memberApi+'/study/respiratory')).status,401);
 assert.equal((await call(env,memberApi+'/study/cardiovascular')).status,401);
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,first.auth)).status,403);
 assert.equal((await call(env,memberApi+'/study/cardiovascular',undefined,first.auth)).status,403);
 assert.equal((await call(env,ownerApi,undefined,first.auth)).status,403);
 assert.equal((await call(env,memberApi+'/access',undefined,first.auth)).body.status,'locked');
 assert.equal((await action('issue',0,first.auth)).status,403);
 const code=(await action('issue',0)).body.code;
 assert.match(code,/^([A-F0-9]{4}-){7}[A-F0-9]{4}$/);
 assert.equal((await action('approve',1)).status,409);
 assert.equal((await redeem(code,second.auth)).status,403);
 assert.equal((await redeem(code,first.auth)).body.status,'pending');
 assert.equal((await redeem(code,first.auth)).body.status,'pending');
 assert.equal(db.prepare('SELECT code_hash FROM long_case_access WHERE account_id=?').get(first.id).code_hash,null);
 assert.equal((await call(env,memberApi+'/access',undefined,first.auth)).body.status,'pending');
 assert.equal((await call(env,ownerApi+'?status=pending',undefined,owner.auth)).body.accounts[0].id,first.id);
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,first.auth)).status,403);
 assert.equal((await call(env,memberApi+'/study/cardiovascular',undefined,first.auth)).status,403);
 assert.equal((await action('approve',2)).body.status,'approved');
 const pack=(await call(env,memberApi+'/study/respiratory',undefined,first.auth));
 assert.equal(pack.status,200);assert.equal(pack.body.kind,'original-practice');assert.equal(pack.body.cases.length,15);
 assert.equal(pack.body.cases.reduce((n,c)=>n+c.questions.length,0),90);
 const cardio=await call(env,memberApi+'/study/cardiovascular',undefined,first.auth);
 assert.equal(cardio.status,200);assert.equal(cardio.body.system,'cardiovascular');
 assert.equal(cardio.body.cases.length,17);
 assert.equal(cardio.body.cases.reduce((n,c)=>n+c.questions.length,0),102);
 assert.equal(cardio.body.cases[0].title,'Mitral Stenosis');
 assert.equal(cardio.body.cases[16].title,'Hypertrophic Cardiomyopathy');
 assert.equal((await call(env,memberApi+'/study/cardiovascular',undefined,second.auth)).status,403);
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,second.auth)).status,403);
 const result=(await call(env,memberApi+'/access',undefined,first.auth)).body;
 assert.equal(result.accountId,first.id);
 assert.equal(result.status,'approved');
 assert.equal((await call(env,'/v1/short-cases/access',undefined,first.auth)).body.status,'locked');
 assert.equal((await call(env,memberApi+'/access',undefined,second.auth)).body.status,'locked');
 assert.equal((await action('revoke',3)).body.status,'revoked');
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,first.auth)).status,403);
 assert.equal((await call(env,memberApi+'/study/cardiovascular',undefined,first.auth)).status,403);
 assert.equal((await call(env,memberApi+'/access',undefined,first.auth)).body.status,'revoked');
 assert.equal((await redeem(code,first.auth)).status,403);
 const replacement=(await action('issue',4)).body.code;
 assert.notEqual(code,replacement);
 assert.equal((await redeem(replacement,first.auth)).body.status,'pending');
});

test('Long Cases owner and member endpoints require verified installation and active membership',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test',{persistent:0});
 const expired=await member('expired@example.test',{trialUntil:'2001-01-01T00:00:00Z'});
 assert.equal((await call(env,ownerApi,undefined,{Authorization:owner.auth.Authorization})).status,403);
 assert.equal((await call(env,memberApi+'/access',undefined,expired.auth)).status,403);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await call(env,ownerApi,undefined,owner.auth)).status,403);
});

test('All nine new Long Cases collections preserve their exact case order and remain owner protected',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'), reader=await member('all-systems@example.test'), outsider=await member('other-reader@example.test');
 const expected={"gastroenterology":[["Chronic Duodenal Ulcer",263,270],["Chronic Duodenal Ulcer with Pyloric Stenosis",271,273],["Carcinoma of the Stomach",274,278],["Carcinoma Head of the Pancreas",279,282],["Inflammatory Bowel Disease",283,292],["Ileocecal Tuberculosis",293,295],["Carcinoma of Colon",296,302]],"hepatobiliary":[["Obstructive Jaundice",305,310],["Acute Viral Hepatitis",311,319],["Chronic Liver Disease (Cirrhosis of Liver)",320,337],["Liver Abscess",338,342],["Primary Biliary Cirrhosis",343,347],["Hepatoma",348,352],["Secondaries in the Liver",353,355],["Hemochromatosis",356,360],["Budd-Chiari Syndrome",361,364]],"nephrology":[["Nephrotic Syndrome",367,373],["Post-Streptococcal Glomerulonephritis",374,378],["Polycystic Kidney Disease",379,383],["Chronic Kidney Disease (Diabetic Nephropathy)",384,395],["Hypertension with Chronic Kidney Disease",396,400],["Lupus Nephritis",401,403],["Pyrexia of Unknown Origin in Hemodialysis Patient",404,406]],"rheumatology":[["Systemic Lupus Erythematosus",409,420],["Rheumatoid Arthritis",421,433],["Dermatomyositis",434,440],["Ankylosing Spondylitis",441,447],["Systemic Sclerosis",448,454],["Juvenile Idiopathic Arthritis",455,459],["Hemophilic Arthritis",460,466]],"neurology":[["Parkinsonism",469,478],["Motor Neuron Disease",479,486],["Multiple Sclerosis",487,494],["Cerebrovascular Disease",495,506],["Friedreich’s Ataxia",507,510],["Peripheral Neuropathy",511,517],["Guillain-Barré Syndrome",518,523],["Chronic Inflammatory Demyelinating Polyneuropathy",524,526],["Myasthenia Gravis",527,532],["Spastic Paraplegia (Cord Compression)",533,541],["Transverse Myelitis",542,545],["Myopathy",546,553],["Wilson’s Disease",554,557],["Intracranial Space Occupying Lesion",558,562]],"endocrinology":[["Hypothyroidism",565,572],["Graves’ Disease (with Thyrotoxicosis)",573,582],["Cushing’s Syndrome",583,590],["Addison’s Disease",591,596],["Hypopituitarism (due to Sheehan’s Syndrome)",597,600],["Acromegaly",601,607],["Diabetes Mellitus",608,618],["Obesity",619,622],["Short Stature",623,626],["Multiple Endocrine Neoplasia",627,630]],"hematology":[["Chronic Myeloid Leukemia",633,637],["Chronic Lymphatic Leukemia",638,641],["Lymphoma",642,650],["Aplastic Anemia",651,654],["Hereditary Hemolytic Anemia",655,659],["Idiopathic Thrombocytopenic Purpura",660,667],["Henoch-Schönlein Purpura",668,671],["Hemophilia",672,676],["Anemia",677,683]],"dermatology":[["Exfoliative Dermatitis or Erythroderma",687,694],["Psoriasis",695,706],["Darier’s Disease or Keratosis Follicularis",707,714],["Post Kala-Azar Dermal Leishmaniasis",715,720],["Lepromatous Leprosy",721,732],["Pityriasis Rubra Pilaris",733,739],["Pemphigus Vulgaris",740,747],["Bullous Pemphigoid",748,752],["Lichen Planus",753,758],["Arsenicosis",759,762],["Leg Ulcer (Venous Ulcer)",763,766],["Leukocytoclastic Vasculitis (Small Vessel Vasculitis)",767,770],["Erythema Nodosum",771,774]],"miscellaneous":[["Kala-azar",777,784],["Pyrexia of Unknown Origin",785,789],["Takayasu’s Disease",790,792],["Pyrexia of Unknown Origin (HIV/AIDS)",793,805]]};
 const action=(name,revision)=>call(env,ownerApi+'/'+name,{accountId:reader.id,expectedRevision:revision},owner.auth);
 const urls=Object.keys(expected).map(id=>memberApi+'/study/'+id);
 for(const url of urls){
  assert.equal((await call(env,url)).status,401,url);
  assert.equal((await call(env,url,undefined,reader.auth)).status,403,url);
 }
 const code=(await action('issue',0)).body.code;
 assert.equal((await call(env,memberApi+'/request',{code},reader.auth)).body.status,'pending');
 for(const url of urls)assert.equal((await call(env,url,undefined,reader.auth)).status,403,url);
 assert.equal((await action('approve',2)).body.status,'approved');
 let cases=0,questions=0;
 for(const [id,order] of Object.entries(expected)){
  const url=memberApi+'/study/'+id;
  const pack=await call(env,url,undefined,reader.auth);
  assert.equal(pack.status,200,url);
  assert.equal(pack.body.system,id);assert.equal(pack.body.kind,'original-practice');
  assert.deepEqual(pack.body.cases.map(c=>[c.title,c.printedStart,c.printedEnd]),order);
  for(const [i,c] of pack.body.cases.entries()){
   assert.equal(c.id,i+1);assert.ok(c.scenario.trim());assert.equal(c.questions.length,6);
   assert.ok(c.questions.every(q=>q.question.trim()&&q.answer.trim()));questions+=c.questions.length;
  }
  assert.ok(JSON.stringify(pack.body).length<250000);
  cases+=pack.body.cases.length;
  assert.equal((await call(env,url,undefined,outsider.auth)).status,403,url);
 }
 assert.equal(cases,80);assert.equal(questions,480);
 assert.equal((await call(env,memberApi+'/study/unknown',undefined,reader.auth)).status,404);
 assert.equal((await call(env,memberApi+'/study/constructor',undefined,reader.auth)).status,404);
 assert.equal((await action('revoke',3)).body.status,'revoked');
 for(const url of urls)assert.equal((await call(env,url,undefined,reader.auth)).status,403,url);
});
