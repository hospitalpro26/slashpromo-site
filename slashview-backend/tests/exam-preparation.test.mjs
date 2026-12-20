import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {setup,call,root} from './account-fixture.mjs';

const endpoint='/v1/exam-preparation';
const ownerEndpoint='/v1/owner/exam-preparation';
const otherEditions=[
 ['toacs-tips','toacs_tips_access'],
 ['oxford-clinical','oxford_clinical_access'],
 ['cmdt-2026','cmdt_2026_access'],
 ['davidson-24','davidson_24_access'],
 ['short-cases','short_case_access'],
 ['long-cases','long_case_access']
];

const policyApi=ownerEndpoint+'/policy';
const defaults={treatment:{enabled:true,neurology:true,cardiology:true,gastroenterology:false,pulmonary:false,poisoning:false,originalPdf:false},blocked:[],copyMcq:false,whatsappMcq:false,revision:0};
const modern=reader=>({...reader.auth,'X-Slashview-Exam':'2'});
const slugs=['fcps-toacs','clinical-cases','diagnostic-criteria','tuberculosis','hepatology','tips-mcqs',...otherEditions.map(([slug])=>slug)];

test('Google registration is required before an owner can issue or approve an exam code',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test');
 const action=(op,expectedRevision)=>call(env,ownerEndpoint+'/'+op,{accountId:reader.id,expectedRevision},owner.auth);
 const access=()=>call(env,endpoint+'/access',undefined,modern(reader));
 assert.equal((await access()).body.status,'google_required');
 assert.equal((await action('issue',0)).status,409);
 db.prepare("INSERT INTO exam_preparation_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'pending',2,'now',?)").run(reader.id,owner.id);
 assert.equal((await action('approve',2)).status,409);
 assert.equal((await call(env,endpoint+'/request',{code:'a'.repeat(32)},modern(reader))).body.status,'google_required');
 const rows=(await call(env,ownerEndpoint+'?status=pending',undefined,owner.auth)).body.accounts;
 assert.equal(rows.length,1);assert.equal(rows[0].id,reader.id);
 assert.equal(rows[0].googleLinked,false);assert.deepEqual(rows[0].policy,defaults);
 db.prepare('INSERT INTO google_identities(subject,account_id) VALUES (?,?)').run('registered',reader.id);
 assert.equal((await access()).body.status,'pending');
 assert.equal((await action('approve',2)).body.status,'approved');
 assert.equal((await access()).body.status,'approved');
 db.prepare('DELETE FROM google_identities WHERE account_id=?').run(reader.id);
 assert.equal((await access()).body.status,'google_required');
 assert.equal((await call(env,'/v1/long-cases/study/respiratory',undefined,reader.auth)).status,403);
 assert.equal((await action('revoke',3)).body.status,'revoked');
});

test('One account-bound code opens all exam sections once, with no secondary code or approval',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test',{google:true}),other=await member('other@example.test',{google:true});
 const access=auth=>call(env,endpoint+'/access',undefined,auth);
 const action=(op,expectedRevision,auth=owner.auth)=>call(env,ownerEndpoint+'/'+op,{accountId:reader.id,expectedRevision},auth);
 const redeem=(code,auth=reader.auth)=>call(env,endpoint+'/request',{code},auth);
 assert.equal((await access(reader.auth)).body.status,'locked');
 assert.equal((await action('approve',0)).status,409);
 assert.equal((await action('issue',0,reader.auth)).status,403);
 assert.equal((await call(env,ownerEndpoint,undefined,reader.auth)).status,403);
 const issued=await action('issue',0);
 const code=issued.body.code;
 assert.match(code,/^([A-F0-9]{4}-){7}[A-F0-9]{4}$/);
 const stored=db.prepare('SELECT * FROM exam_preparation_access WHERE account_id=?').get(reader.id);
 assert.match(stored.code_hash,/^[a-f0-9]{64}$/);
 assert.equal(JSON.stringify(stored).includes(code.replaceAll('-','').toLowerCase()),false);
 assert.equal((await access(reader.auth)).body.status,'issued');
 assert.equal((await action('approve',1)).status,409);
 assert.equal((await redeem(code,other.auth)).status,403);
 assert.equal((await redeem('invalid')).status,400);
 const race=await Promise.all([redeem(code),redeem(code)]);
 assert.deepEqual(race.map(r=>r.status).sort(),[200,403]);
 assert.equal(db.prepare('SELECT code_hash FROM exam_preparation_access WHERE account_id=?').get(reader.id).code_hash,null);
 const approved=await access(reader.auth);
 assert.deepEqual(approved.body,{accountId:reader.id,status:'approved',googleLinked:true,revision:2,policy:defaults});
 assert.deepEqual(race.find(r=>r.status===200).body,approved.body);
 assert.equal((await access(other.auth)).body.status,'locked');
 for(const slug of slugs)assert.deepEqual((await call(env,'/v1/'+slug+'/access',undefined,reader.auth)).body,approved.body,slug);
 assert.equal((await action('revoke',1)).status,409);
 assert.equal((await action('revoke',2)).body.status,'revoked');
 assert.equal((await access(reader.auth)).body.status,'revoked');
 assert.equal((await redeem(code)).status,403);
 const replacement=(await action('issue',3)).body.code;
 assert.notEqual(replacement,code);
 assert.equal((await redeem(code)).status,403);
 assert.equal((await redeem(replacement)).body.status,'approved');
});

test('Old book grants and code endpoints cannot bypass the exam gate or mutate it',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test',{google:true});
 const target={accountId:reader.id,expectedRevision:0};
 for(const [slug,table] of otherEditions){
  db.prepare('INSERT INTO '+table+"(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(reader.id,owner.id);
  assert.equal((await call(env,'/v1/'+slug+'/access',undefined,reader.auth)).body.status,'locked',slug);
  for(const op of ['issue','approve','revoke']){
   assert.equal((await call(env,'/v1/owner/'+slug+'/'+op,target,owner.auth)).status,410,slug);
   assert.equal((await call(env,'/v1/owner/'+slug+'/'+op,target,reader.auth)).status,403,slug);
  }
  assert.equal((await call(env,'/v1/'+slug+'/request',{code:'a'.repeat(32)},reader.auth)).status,410,slug);
  assert.equal(db.prepare('SELECT status FROM '+table+' WHERE account_id=?').get(reader.id).status,'approved');
 }
 for(const path of ['long-cases/study/respiratory','short-cases/topics','cmdt-2026/mcqs/cardiovascular/v1','oxford-clinical/download/study/0'])
  assert.equal((await call(env,'/v1/'+path,undefined,reader.auth)).status,403,path);
 assert.equal(db.prepare('SELECT count(*) AS n FROM exam_preparation_access').get().n,0);
});

test('Exam access and requests require an active approved account and its registered installation',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const reader=await member('reader@example.test');
 const paths=[endpoint+'/access',endpoint+'/request',ownerEndpoint];
 for(const path of paths){
  const input=path.endsWith('/request')?{code:'a'.repeat(32)}:undefined;
  assert.equal((await call(env,path,input)).status,401,path);
  assert.equal((await call(env,path,input,{Authorization:reader.auth.Authorization})).status,401,path);
  assert.equal((await call(env,path,input,{...reader.auth,'X-Slashview-Installation':'b'.repeat(64)})).status,401,path);
 }
 for(const status of ['pending','rejected','suspended']){
  const denied=await member(status+'@example.test',{status});
  assert.equal((await call(env,endpoint+'/access',undefined,denied.auth)).status,401,status);
  assert.equal((await call(env,endpoint+'/request',{code:'a'.repeat(32)},denied.auth)).status,401,status);
 }
 const expired=await member('expired@example.test',{trialUntil:'2000-01-01T00:00:00.000Z'});
 db.prepare("INSERT INTO exam_preparation_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',1,'now',?)").run(expired.id,reader.id);
 for(const [path,input] of [[endpoint+'/access',undefined],[endpoint+'/request',{code:'a'.repeat(32)}]]){
  const denied=await call(env,path,input,expired.auth);
  assert.equal(denied.status,403);assert.equal(denied.body.membership,'expired');
 }
 db.prepare('UPDATE accounts SET email_verified_at=NULL WHERE id=?').run(reader.id);
 assert.equal((await call(env,endpoint+'/access',undefined,reader.auth)).status,401);
 db.prepare("UPDATE accounts SET email_verified_at='verified' WHERE id=?").run(reader.id);
 db.prepare('DELETE FROM sessions WHERE account_id=?').run(reader.id);
 assert.equal((await call(env,endpoint+'/access',undefined,reader.auth)).status,401);
});

test('Exam owner bypass requires the verified owner identity and preserves existing owner controls',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test',{trialUntil:'2000-01-01T00:00:00.000Z'});
 const approved=await call(env,endpoint+'/access',undefined,owner.auth);
 assert.equal(approved.status,200);assert.equal(approved.body.status,'approved');
 assert.equal(approved.body.accountId,owner.id);assert.equal(approved.body.revision,1);
 assert.equal(db.prepare('SELECT count(*) AS n FROM exam_preparation_access').get().n,0);
 assert.equal((await call(env,ownerEndpoint,undefined,owner.auth)).status,200);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await call(env,endpoint+'/access',undefined,owner.auth)).body.status,'locked');
 assert.equal((await call(env,ownerEndpoint,undefined,owner.auth)).status,403);
 env.REVIEW_ADMIN_ENABLED='true';env.OWNER_GOOGLE_SUBJECT='different-subject';
 assert.equal((await call(env,endpoint+'/access',undefined,owner.auth)).status,403);
});

test('Migration preserves existing approvals and explicit section bans until the owner restores them',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test',{google:true});
 db.prepare("INSERT INTO exam_preparation_access(account_id,status,revision,updated_at,updated_by) VALUES (?,'approved',7,'now',?)").run(reader.id,owner.id);
 for(const [,table] of otherEditions)
  db.prepare('INSERT INTO '+table+"(account_id,status,revision,updated_at,updated_by) VALUES (?,'revoked',4,'now',?)").run(reader.id,owner.id);
 const migration=readFileSync(new URL('migrations/0029_exam_member_policy.sql',root),'utf8');
 db.exec(migration);
 const read=(slug,auth=modern(reader))=>call(env,'/v1/'+slug+'/access',undefined,auth);
 const original=await read('exam-preparation');
 assert.equal(original.body.revision,7);assert.equal(original.body.status,'approved');
 assert.deepEqual(original.body.policy.blocked.sort(),otherEditions.map(([slug])=>slug).sort());
 for(const [slug] of otherEditions)assert.equal((await read(slug)).body.status,'blocked',slug);
 assert.equal((await read('tips-mcqs')).body.status,'blocked');
 assert.equal((await read('clinical-cases')).body.status,'approved');
 assert.equal((await read('exam-preparation',reader.auth)).body.status,'blocked');
 const restore=await call(env,policyApi,{accountId:reader.id,expectedRevision:0,blocked:[],copyMcq:false,whatsappMcq:false},owner.auth);
 assert.deepEqual(restore.body.policy,{...defaults,revision:1});
 db.exec(migration);
 for(const [slug,table] of otherEditions){
  assert.equal((await read(slug)).body.status,'approved',slug);
  assert.equal(db.prepare('SELECT status FROM '+table+' WHERE account_id=?').get(reader.id).status,'revoked');
 }
 assert.equal((await read('exam-preparation',reader.auth)).body.status,'approved');
});

test('Only verified owners may save complete, valid policies, with independent conflict detection',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test',{google:true});
 const target={accountId:reader.id,expectedRevision:0,blocked:['cmdt-2026'],copyMcq:true,whatsappMcq:false};
 const save=(partial={},auth=owner.auth)=>call(env,policyApi,{...target,...partial},auth);
 assert.equal((await save({},{})).status,401);
 assert.equal((await save({},{Authorization:owner.auth.Authorization})).status,401);
 assert.equal((await save({},reader.auth)).status,403);
 assert.equal((await save({accountId:owner.id})).status,403);
 env.REVIEW_ADMIN_ENABLED='false';assert.equal((await save()).status,403);env.REVIEW_ADMIN_ENABLED='true';
 assert.equal((await save({accountId:'a'.repeat(32)})).status,409);
 for(const invalid of [{blocked:'all'},{blocked:['cmdt-2026','cmdt-2026']},{blocked:['exam-preparation']},
    {blocked:['constructor']},{copyMcq:1},{whatsappMcq:null},{expectedRevision:-1},{expectedRevision:'0'},{unexpected:true}])
  assert.equal((await save(invalid)).status,400,JSON.stringify(invalid));
 const race=await Promise.all([save(),save()]);
 assert.deepEqual(race.map(r=>r.status).sort(),[200,409]);
 const first={treatment:{...defaults.treatment,enabled:false},blocked:['cmdt-2026'],copyMcq:true,whatsappMcq:false,revision:1};
 assert.deepEqual(race.find(r=>r.status===200).body.policy,first);
 const rows=(await call(env,ownerEndpoint+'?q=reader',undefined,owner.auth)).body.accounts;
 assert.equal(rows.length,1);assert.equal(rows[0].googleLinked,true);assert.equal(rows[0].revision,0);
 assert.deepEqual(rows[0].policy,first);assert.equal(rows[0].self,false);
 const self=(await call(env,ownerEndpoint+'?status=approved',undefined,owner.auth)).body.accounts[0];
 assert.equal(self.self,true);assert.equal(self.status,'approved');
 assert.deepEqual(self.policy,{...defaults,treatment:{...defaults.treatment,gastroenterology:true,pulmonary:true,poisoning:true,originalPdf:true},copyMcq:true,whatsappMcq:true});
 assert.equal((await save({expectedRevision:2})).status,409);
 assert.equal((await save({expectedRevision:1,blocked:slugs})).body.policy.revision,2);
 assert.equal((await save({expectedRevision:1})).status,409);
 assert.deepEqual((await call(env,endpoint+'/access',undefined,modern(reader))).body.policy.blocked,slugs);
});

test('Section bans and copy or WhatsApp settings are independent, scoped to the member and survive code rotation',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test',{google:true}),other=await member('other@example.test',{google:true});
 const save=(expectedRevision,blocked,copyMcq,whatsappMcq)=>call(env,policyApi,{accountId:reader.id,expectedRevision,blocked,copyMcq,whatsappMcq},owner.auth);
 const action=(op,expectedRevision)=>call(env,ownerEndpoint+'/'+op,{accountId:reader.id,expectedRevision},owner.auth);
 const access=(slug,auth=modern(reader))=>call(env,'/v1/'+slug+'/access',undefined,auth);
 const initial=await save(0,['tips-mcqs','long-cases','cmdt-2026','short-cases'],true,false);
 const issue=await action('issue',0);
 const redeem=auth=>call(env,endpoint+'/request',{code:issue.body.code},auth);
 assert.equal((await redeem(reader.auth)).status,403);
 assert.equal((await access('exam-preparation')).body.status,'issued');
 assert.deepEqual((await redeem(modern(reader))).body.policy,initial.body.policy);
 for(const version of [undefined,'1','3']){
  const auth=version?{...reader.auth,'X-Slashview-Exam':version}:reader.auth;
  const result=await access('exam-preparation',auth);
  assert.equal(result.body.status,'blocked');assert.equal(result.body.accountId,undefined);
 }
 assert.equal((await access('exam-preparation')).body.status,'approved');
 assert.equal((await access('tips-mcqs')).body.status,'blocked');
 assert.equal((await access('toacs-tips')).body.status,'approved');
 assert.equal((await access('toacs-tips',reader.auth)).body.status,'blocked');
 assert.equal((await access('oxford-clinical')).body.status,'approved');
 for(const path of ['long-cases/study/respiratory','short-cases/topics','short-cases/content/cardiovascular.html',
    'cmdt-2026/mcqs/cardiovascular/v1','cmdt-2026/download/study/0']){
  const refused=await call(env,'/v1/'+path,undefined,modern(reader));
  assert.equal(refused.status,403,path);assert.equal(refused.body.status,'blocked',path);
 }
 const second=await save(1,['toacs-tips'],false,true);
 assert.deepEqual(second.body.policy,{treatment:defaults.treatment,blocked:['toacs-tips'],copyMcq:false,whatsappMcq:true,revision:2});
 assert.equal((await access('tips-mcqs')).body.status,'blocked');
 assert.equal((await access('cmdt-2026')).body.status,'approved');
 assert.deepEqual((await access('exam-preparation',other.auth)).body.policy,defaults);
 assert.equal((await access('exam-preparation')).body.revision,2);
 assert.equal((await action('revoke',2)).body.status,'revoked');
 const replacement=await action('issue',3);
 const restored=await call(env,endpoint+'/request',{code:replacement.body.code},modern(reader));
 assert.deepEqual(restored.body.policy,second.body.policy);
 assert.equal((await save(2,[],false,false)).status,200);
 assert.deepEqual((await access('tips-mcqs')).body.policy,{...defaults,revision:3});
 assert.equal((await access('exam-preparation',reader.auth)).body.status,'approved');
});
