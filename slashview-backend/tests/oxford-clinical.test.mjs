import {test} from 'node:test';
import assert from 'node:assert/strict';
import {setup,call} from './account-fixture.mjs';

const exam='/v1/exam-preparation', ownerApi='/v1/owner/exam-preparation';
for (const [slug,table,otherBook] of [['oxford-clinical','oxford_clinical_access','cmdt-2026'],['cmdt-2026','cmdt_2026_access','oxford-clinical'],['davidson-24','davidson_24_access','cmdt-2026'],['toacs-tips','toacs_tips_access','cmdt-2026']]) {
 const root='/v1/'+slug;
 test(slug+' inherits exam access and can be individually blocked without revoking other books',async t=>{
  const {db,env,member}=setup();t.after(()=>db.close());
  const owner=await member('owner@example.test'),reader=await member('oxford@example.test',{google:true}),other=await member('other@example.test',{persistent:0,google:true});
  const action=(op,rev,auth=owner.auth)=>call(env,ownerApi+'/'+op,{accountId:reader.id,expectedRevision:rev},auth);
  const access=auth=>call(env,root+'/access',undefined,auth);
  const ownerAccess=await access(owner.auth);
  assert.equal(ownerAccess.body.status,'approved');
  assert.equal(ownerAccess.body.accountId,owner.id);
  assert.equal((await access()).status,401);
  assert.equal((await access(reader.auth)).body.status,'locked');
  assert.equal((await access({Authorization:reader.auth.Authorization})).status,401);
  assert.equal((await access({Authorization:other.auth.Authorization})).status,403);
  assert.equal((await action('issue',0,reader.auth)).status,403);
  const code=(await action('issue',0)).body.code;
  assert.equal((await call(env,exam+'/request',{code},reader.auth)).body.status,'approved');
  assert.equal((await access(reader.auth)).body.accountId,reader.id);
  assert.equal((await access(other.auth)).body.status,'locked');
  assert.equal((await call(env,root+'/study',undefined,reader.auth)).status,404);
  const banned=await call(env,ownerApi+'/policy',{accountId:reader.id,expectedRevision:0,blocked:[slug],copyMcq:false,whatsappMcq:false},owner.auth);
  assert.equal(banned.status,200);
  assert.equal((await access(reader.auth)).body.status,'blocked');
  assert.equal((await call(env,'/v1/'+otherBook+'/access',undefined,reader.auth)).body.status,'approved');
  assert.equal((await action('revoke',2)).body.status,'revoked');
  assert.equal((await access(reader.auth)).body.status,'revoked');
  assert.equal(db.prepare('SELECT count(*) AS n FROM '+table).get().n,0);
  env.REVIEW_ADMIN_ENABLED='false';
  assert.equal((await call(env,ownerApi,undefined,owner.auth)).status,403);
 });
}

for(const [slug,other,size] of [
 ['cmdt-2026','oxford-clinical',118112758],
 ['oxford-clinical','cmdt-2026',45009358]
]){
 test(slug+' checks approval and device for every private file segment',async t=>{
  const {db,env,member}=setup();t.after(()=>db.close());
  const r=await member('reader@example.test',{google:true});
  const {worker}=await import('./account-fixture.mjs');
  const get=(book,path,headers)=>worker.fetch(new Request('https://example.test/v1/'+book+'/download/'+path,{headers}),env);
  let reads=0;const last=Math.floor((size-1)/4194304),lastSize=size-last*4194304;
  env.BOOK_FILES={fetch(req){
   reads++;assert.equal(new URL(req.url).origin,'https://books.internal');assert.equal(req.headers.has('Authorization'),false);
   return new Response(new Uint8Array(lastSize));
  }};
  const path='study/'+last;
  assert.equal((await get(slug,path,{})).status,401);
  assert.equal((await get(slug,path,r.auth)).status,403);
  const owner=await member('owner@example.test');
  db.prepare("INSERT INTO exam_preparation_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(r.id,owner.id);
  const restrict=(expectedRevision,blocked)=>call(env,ownerApi+'/policy',{accountId:r.id,expectedRevision,blocked,treatment:{enabled:true,neurology:true,cardiology:true,originalPdf:true},copyMcq:false,whatsappMcq:false},owner.auth);
  assert.equal((await restrict(0,[other])).status,200);
  assert.equal((await get(slug,path,{Authorization:r.auth.Authorization})).status,401);
  assert.equal((await get(other,'study/0',r.auth)).status,403);
  assert.equal((await get(slug,'study/'+(last+1),r.auth)).status,404);
  assert.equal((await get(slug,'other/0',r.auth)).status,404);
  assert.equal(reads,0);
  const result=await get(slug,path,r.auth);assert.equal(result.status,200);
  assert.equal(result.headers.get('Cache-Control'),'no-store');assert.equal((await result.arrayBuffer()).byteLength,lastSize);
  assert.equal((await get(slug,'study/0',r.auth)).status,503);
  assert.equal((await restrict(1,[slug])).status,200);
  assert.equal((await get(slug,path,r.auth)).status,403);assert.equal(reads,2);
 });
}

for(const [slug,title] of [['cardiovascular','Cardiovascular medicine'],['pulmonology','Pulmonology'],['hematology','Hematology'],['gastroenterology','Gastroenterology & hepatology'],['breast-gynecology-obstetrics','Breast, gynecology & obstetrics'],['rheumatology','Rheumatology, immunology & allergy'],['nephrology-urology','Nephrology & urology'],['neurology-psychiatry','Neurology & psychiatry'],['endocrinology-metabolism-nutrition','Endocrinology, metabolism & nutrition'],['infectious-diseases','Infectious diseases'],['emergencies-toxicology','Emergencies & toxicology'],['oncology-genetics','Oncology & genetics'],['orthopedics-sports','Orthopedics & sports medicine'],['sexual-health-addiction','Sexual health & addiction medicine'],['general-medicine-prevention','General medicine & prevention'],['skin-eyes-ent','Skin, eyes, ear, nose & throat']])test(slug+' MCQ bank requires current CMDT approval and returns only a complete bank',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const r=await member('quiz@example.test',{google:true}), path='/v1/cmdt-2026/mcqs/'+slug+'/v1';
 assert.equal((await call(env,path)).status,401);
 assert.equal((await call(env,path,undefined,r.auth)).status,403);
 db.prepare("INSERT INTO exam_preparation_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(r.id,r.id);
 assert.equal((await call(env,path,undefined,r.auth)).status,503);
 const insert=db.prepare("INSERT INTO cmdt_mcq_sets VALUES (?,1,?,?)");
 for(let i=12;i>=1;i--)insert.run(slug,i,JSON.stringify({title:'Synthetic set '+i,items:Array.from({length:25},(_,j)=>({id:(i-1)*25+j+1}))}));
 const result=await call(env,path,undefined,r.auth);
 assert.equal(result.body.system,title);assert.equal(result.status,200);assert.equal(result.body.sets.flatMap(s=>s.items).length,300);
 assert.equal(result.body.sets[0].items[0].id,1);assert.equal(result.body.sets[11].items[24].id,300);
 assert.equal((await call(env,path,{},r.auth)).status,405);
 assert.equal((await call(env,path,undefined,{Authorization:r.auth.Authorization})).status,401);
 assert.equal((await call(env,path.replace('cmdt-2026','oxford-clinical'),undefined,r.auth)).status,404);
 const owner=await member('owner@example.test');
 assert.equal((await call(env,ownerApi+'/policy',{accountId:r.id,expectedRevision:0,blocked:['cmdt-2026'],copyMcq:false,whatsappMcq:false},owner.auth)).status,200);
 assert.equal((await call(env,path,undefined,r.auth)).status,403);
});

test('Davidson requires exam access even for a legacy CMDT-approved member and protects every segment',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const {worker}=await import('./account-fixture.mjs');
 const user=await member('davidson@example.test',{google:true});
 const get=(path,headers)=>worker.fetch(new Request('https://example.test/v1/'+path,{headers}),env);
 const endpoint='davidson-24/download/study/';
 let pieces=0;
 env.DAVIDSON_FILES={fetch(req){
  assert.equal(req.url,'https://books.internal/davidson-24-study/15.bin');
  assert.equal(req.headers.has('Authorization'),false);pieces++;
  return new Response(new Uint8Array(65039055-15*4194304));
 }};
 assert.equal((await get(endpoint+'15',{})).status,401);
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 db.prepare("INSERT INTO cmdt_2026_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(user.id,user.id);
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal((await get('cmdt-2026/download/davidson/15',user.auth)).status,403);
 assert.equal((await call(env,'/v1/davidson-24/access',undefined,user.auth)).body.status,'locked');
 const owner=await member('owner@example.test');
 const ownerPath=ownerApi+'/';
 const action=(op,expectedRevision)=>call(env,ownerPath+op,{accountId:user.id,expectedRevision},owner.auth);
 const code=(await action('issue',0)).body.code;
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal((await call(env,exam+'/request',{code},user.auth)).body.status,'approved');
 assert.equal((await get(endpoint+'15',{Authorization:user.auth.Authorization})).status,401);
 assert.equal((await get(endpoint+'16',user.auth)).status,404);
 const res=await get(endpoint+'15',user.auth);
 assert.equal(res.status,200);assert.equal(res.headers.get('Cache-Control'),'no-store');
 assert.equal((await res.arrayBuffer()).byteLength,65039055-15*4194304);
 assert.equal((await get('oxford-clinical/download/davidson/15',user.auth)).status,404);
 assert.equal((await call(env,ownerApi+'/policy',{accountId:user.id,expectedRevision:0,blocked:['davidson-24'],copyMcq:false,whatsappMcq:false},owner.auth)).status,200);
 assert.equal((await call(env,'/v1/cmdt-2026/access',undefined,user.auth)).body.status,'approved');
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal(pieces,1);
});
