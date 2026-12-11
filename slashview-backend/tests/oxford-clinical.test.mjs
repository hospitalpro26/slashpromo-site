import {test} from 'node:test';
import assert from 'node:assert/strict';
import {setup,call} from './account-fixture.mjs';
for (const [slug,table,otherBook] of [['oxford-clinical','oxford_clinical_access','cmdt-2026'],['cmdt-2026','cmdt_2026_access','oxford-clinical'],['davidson-24','davidson_24_access','cmdt-2026'],['toacs-tips','toacs_tips_access','cmdt-2026']]) {
const root='/v1/'+slug,ownerApi='/v1/owner/'+slug;
test(slug+' uses a separate account-bound one-time code and owner approval',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('oxford@example.test'),other=await member('other@example.test',{persistent:0});
 const action=(op,rev,auth=owner.auth)=>call(env,ownerApi+'/'+op,{accountId:reader.id,expectedRevision:rev},auth);
 const access=(auth)=>call(env,root+'/access',undefined,auth);
 if(slug==='toacs-tips') {
  const ownerAccess=await access(owner.auth);
  assert.equal(ownerAccess.body.status,'approved');
  assert.equal(ownerAccess.body.accountId,owner.id);
  assert.equal(db.prepare('SELECT count(*) AS n FROM '+table).get().n,0);
 }
 const redeem=(code,auth)=>call(env,root+'/request',{code},auth);
 assert.equal((await access()).status,401);
 assert.equal((await access(reader.auth)).body.status,'locked');
 assert.equal((await access({Authorization:reader.auth.Authorization})).status,401);
 assert.equal((await access({Authorization:other.auth.Authorization})).status,403);
 assert.equal((await action('issue',0,reader.auth)).status,403);
 const long=(await call(env,'/v1/owner/long-cases/issue',{accountId:reader.id,expectedRevision:0},owner.auth)).body.code;
 assert.equal((await redeem(long,reader.auth)).status,403);
 const otherBookCode=(await call(env,'/v1/owner/'+otherBook+'/issue',{accountId:reader.id,expectedRevision:0},owner.auth)).body.code;
 assert.equal((await redeem(otherBookCode,reader.auth)).status,403);
 const code=(await action('issue',0)).body.code;
 assert.match(code,/^([A-F0-9]{4}-){7}[A-F0-9]{4}$/);
 assert.equal((await action('approve',1)).status,409);
 assert.equal((await redeem(code,other.auth)).status,403);
 assert.equal((await redeem(code,reader.auth)).body.status,'pending');
 assert.equal(db.prepare('SELECT code_hash FROM '+table+' WHERE account_id=?').get(reader.id).code_hash,null);
 assert.equal((await call(env,ownerApi+'?status=pending',undefined,owner.auth)).body.accounts[0].id,reader.id);
 assert.equal((await action('approve',2)).body.status,'approved');
 assert.equal((await access(reader.auth)).body.accountId,reader.id);
 assert.equal((await call(env,'/v1/'+otherBook+'/access',undefined,reader.auth)).body.status,'issued');
 assert.equal((await access(other.auth)).body.status,'locked');
 assert.equal((await call(env,'/v1/long-cases/access',undefined,reader.auth)).body.status,'issued');
 assert.equal((await call(env,'/v1/short-cases/access',undefined,reader.auth)).body.status,'locked');
 assert.equal((await call(env,root+'/study',undefined,reader.auth)).status,404);
 assert.equal((await action('revoke',3)).body.status,'revoked');
 assert.equal((await redeem(code,reader.auth)).status,403);
 assert.notEqual((await action('issue',4)).body.code,code);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await call(env,ownerApi,undefined,owner.auth)).status,403);
});
}

for(const [slug,table,other,size] of [
 ['cmdt-2026','cmdt_2026_access','oxford-clinical',118112758],
 ['oxford-clinical','oxford_clinical_access','cmdt-2026',45009358]
]){
 test(slug+' checks approval and device for every private file segment',async t=>{
  const {db,env,member}=setup();t.after(()=>db.close());
  const r=await member('reader@example.test');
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
  db.prepare('INSERT INTO '+table+"(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(r.id,r.id);
  assert.equal((await get(slug,path,{Authorization:r.auth.Authorization})).status,401);
  assert.equal((await get(other,'study/0',r.auth)).status,403);
  assert.equal((await get(slug,'study/'+(last+1),r.auth)).status,404);
  assert.equal((await get(slug,'other/0',r.auth)).status,404);
  assert.equal(reads,0);
  const result=await get(slug,path,r.auth);assert.equal(result.status,200);
  assert.equal(result.headers.get('Cache-Control'),'no-store');assert.equal((await result.arrayBuffer()).byteLength,lastSize);
  assert.equal((await get(slug,'study/0',r.auth)).status,503);
  db.prepare("UPDATE "+table+" SET status='revoked' WHERE account_id=?").run(r.id);
  assert.equal((await get(slug,path,r.auth)).status,403);assert.equal(reads,2);
 });
}

for(const [slug,title] of [['cardiovascular','Cardiovascular medicine'],['pulmonology','Pulmonology'],['hematology','Hematology'],['gastroenterology','Gastroenterology & hepatology'],['breast-gynecology-obstetrics','Breast, gynecology & obstetrics'],['rheumatology','Rheumatology, immunology & allergy'],['nephrology-urology','Nephrology & urology'],['neurology-psychiatry','Neurology & psychiatry'],['endocrinology-metabolism-nutrition','Endocrinology, metabolism & nutrition'],['infectious-diseases','Infectious diseases'],['emergencies-toxicology','Emergencies & toxicology'],['oncology-genetics','Oncology & genetics'],['orthopedics-sports','Orthopedics & sports medicine'],['sexual-health-addiction','Sexual health & addiction medicine'],['general-medicine-prevention','General medicine & prevention'],['skin-eyes-ent','Skin, eyes, ear, nose & throat']])test(slug+' MCQ bank requires current CMDT approval and returns only a complete bank',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const r=await member('quiz@example.test'), path='/v1/cmdt-2026/mcqs/'+slug+'/v1';
 assert.equal((await call(env,path)).status,401);
 assert.equal((await call(env,path,undefined,r.auth)).status,403);
 db.prepare("INSERT INTO cmdt_2026_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(r.id,r.id);
 assert.equal((await call(env,path,undefined,r.auth)).status,503);
 const insert=db.prepare("INSERT INTO cmdt_mcq_sets VALUES (?,1,?,?)");
 for(let i=12;i>=1;i--)insert.run(slug,i,JSON.stringify({title:'Synthetic set '+i,items:Array.from({length:25},(_,j)=>({id:(i-1)*25+j+1}))}));
 const result=await call(env,path,undefined,r.auth);
 assert.equal(result.body.system,title);assert.equal(result.status,200);assert.equal(result.body.sets.flatMap(s=>s.items).length,300);
 assert.equal(result.body.sets[0].items[0].id,1);assert.equal(result.body.sets[11].items[24].id,300);
 assert.equal((await call(env,path,{},r.auth)).status,405);
 assert.equal((await call(env,path,undefined,{Authorization:r.auth.Authorization})).status,401);
 assert.equal((await call(env,path.replace('cmdt-2026','oxford-clinical'),undefined,r.auth)).status,404);
 db.prepare("UPDATE cmdt_2026_access SET status='revoked' WHERE account_id=?").run(r.id);
 assert.equal((await call(env,path,undefined,r.auth)).status,403);
});

test('Davidson requires its own grant even for a CMDT-approved member and protects every segment',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const {worker}=await import('./account-fixture.mjs');
 const user=await member('davidson@example.test');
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
 assert.equal((await get('cmdt-2026/download/davidson/15',user.auth)).status,404);
 assert.equal((await call(env,'/v1/davidson-24/access',undefined,user.auth)).body.status,'locked');
 const owner=await member('owner@example.test');
 const ownerPath='/v1/owner/davidson-24/';
 const action=(op,expectedRevision)=>call(env,ownerPath+op,{accountId:user.id,expectedRevision},owner.auth);
 const code=(await action('issue',0)).body.code;
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal((await call(env,'/v1/davidson-24/request',{code},user.auth)).body.status,'pending');
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal((await action('approve',2)).body.status,'approved');
 assert.equal((await get(endpoint+'15',{Authorization:user.auth.Authorization})).status,401);
 assert.equal((await get(endpoint+'16',user.auth)).status,404);
 const res=await get(endpoint+'15',user.auth);
 assert.equal(res.status,200);assert.equal(res.headers.get('Cache-Control'),'no-store');
 assert.equal((await res.arrayBuffer()).byteLength,65039055-15*4194304);
 assert.equal((await get('oxford-clinical/download/davidson/15',user.auth)).status,403);
 assert.equal((await action('revoke',3)).body.status,'revoked');
 assert.equal((await call(env,'/v1/cmdt-2026/access',undefined,user.auth)).body.status,'approved');
 assert.equal((await get(endpoint+'15',user.auth)).status,403);
 assert.equal(pieces,1);
});
