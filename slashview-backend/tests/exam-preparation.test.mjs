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

test('Exam Preparation requires a personal code followed by owner approval and consumes the code',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test'),other=await member('other@example.test');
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
 assert.equal((await redeem(code)).body.status,'pending');
 assert.equal(db.prepare('SELECT code_hash FROM exam_preparation_access WHERE account_id=?').get(reader.id).code_hash,null);
 assert.equal((await access(reader.auth)).body.status,'pending');
 assert.equal((await redeem(code)).body.revision,2);
 assert.equal((await call(env,ownerEndpoint+'?status=pending',undefined,owner.auth)).body.accounts[0].id,reader.id);
 assert.equal((await action('approve',1)).status,409);
 assert.equal((await action('approve',2)).body.status,'approved');
 const approved=await access(reader.auth);
 assert.equal(approved.body.accountId,reader.id);
 assert.equal(approved.body.revision,3);
 assert.equal((await access(other.auth)).body.status,'locked');
 assert.equal((await action('revoke',2)).status,409);
 assert.equal((await action('revoke',3)).body.status,'revoked');
 assert.equal((await access(reader.auth)).body.status,'revoked');
 assert.equal((await redeem(code)).status,403);
 const replacement=(await action('issue',4)).body.code;
 assert.notEqual(replacement,code);
 assert.equal((await redeem(code)).status,403);
 assert.equal((await redeem(replacement)).body.status,'pending');
});

test('Exam codes and every existing book code remain independent in both directions',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test');
 const issue=slug=>call(env,'/v1/owner/'+slug+'/issue',{accountId:reader.id,expectedRevision:0},owner.auth);
 const examCode=(await issue('exam-preparation')).body.code;
 for(const [slug] of otherEditions){
  const response=await issue(slug);
  assert.equal(response.status,200,slug);
  assert.equal((await call(env,endpoint+'/request',{code:response.body.code},reader.auth)).status,403,slug);
  assert.equal((await call(env,'/v1/'+slug+'/request',{code:examCode},reader.auth)).status,403,slug);
  assert.equal((await call(env,'/v1/'+slug+'/access',undefined,reader.auth)).body.status,'issued',slug);
 }
 assert.equal((await call(env,endpoint+'/request',{code:examCode},reader.auth)).body.status,'pending');
 assert.equal((await call(env,ownerEndpoint+'/approve',{accountId:reader.id,expectedRevision:2},owner.auth)).body.status,'approved');
 for(const [slug] of otherEditions)
  assert.equal((await call(env,'/v1/'+slug+'/access',undefined,reader.auth)).body.status,'issued',slug);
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

test('Exam migration is additive and existing book approvals work without an Exam grant',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test'),reader=await member('reader@example.test');
 for(const [slug] of otherEditions){
  const api='/v1/owner/'+slug;
  const code=(await call(env,api+'/issue',{accountId:reader.id,expectedRevision:0},owner.auth)).body.code;
  assert.equal((await call(env,'/v1/'+slug+'/request',{code},reader.auth)).body.status,'pending');
  assert.equal((await call(env,api+'/approve',{accountId:reader.id,expectedRevision:2},owner.auth)).body.status,'approved');
 }
 db.exec(readFileSync(new URL('migrations/0024_exam_preparation_access.sql',root),'utf8'));
 assert.equal((await call(env,endpoint+'/access',undefined,reader.auth)).body.status,'locked');
 assert.equal(db.prepare('SELECT count(*) AS n FROM exam_preparation_access').get().n,0);
 for(const [slug] of otherEditions)
  assert.equal((await call(env,'/v1/'+slug+'/access',undefined,reader.auth)).body.status,'approved',slug);
});
