import {test} from 'node:test';
import {createHash} from 'node:crypto';
import assert from 'node:assert/strict';
import {spawnSync} from 'node:child_process';
import {mkdtempSync,writeFileSync,rmSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {fileURLToPath} from 'node:url';
import {setup,call,worker} from './account-fixture.mjs';

const ownerApi='/v1/owner/short-cases', readerApi='/v1/short-cases';
const chapter=readerApi+'/content/cardiovascular.html';
const others=['general-examination','respiratory','abdomen','haematology','endocrinology','nephrology','neurology','rheumatology',
 'eye','dermatology','miscellaneous','data-interpretation','imaging','ecg-foundations','ecg-tracings','pictures','instruments',
 'system-hepatobiliary','system-gastrointestinal','system-peripheral-vascular','system-lymphatic','system-neuromuscular',
 'system-pleural','system-valvular','system-thyroid','system-renal-urinary','system-retinal',
 'system-congenital-heart','system-rhythm-conduction','system-obstructive-airways',
 'system-anaemia-marrow','system-pituitary-adrenal','system-diabetes',
 'system-cranial-nerves','system-movement-ataxia','system-inflammatory-arthritis',
 'system-inflammatory-skin',
 'system-examination-foundations','system-myocardial-pericardial','system-lung-parenchyma',
 'system-thoracic-imaging','system-abdominal-findings','system-haemostasis',
 'system-central-neurology','system-autoimmune-vasculitis','system-bone-joint',
 'system-genetic-endocrine','system-skin-infections','system-skin-hair',
 'system-head-neck-signs','system-ecg-interpretation','system-csf-imaging',
 'system-bedside-instruments'];
const pathFor=id=>readerApi+'/content/'+id+'.html';

test('an account-bound code must be redeemed and separately approved before any private bytes are returned',async t=>{
 const {db,env,member}=setup();
 t.after(()=>db.close());
 const owner=await member('owner@example.test');
 const first=await member('first@example.test');
 const second=await member('second@example.test');
 const change=(action,revision,auth=owner.auth)=>call(env,ownerApi+'/'+action,{accountId:first.id,expectedRevision:revision},auth);
 const redeem=(code,auth)=>call(env,readerApi+'/request',{code},auth);
 assert.equal((await call(env,chapter)).status,401);
 for (const id of others) assert.equal((await call(env,pathFor(id))).status,401);
 assert.equal((await call(env,chapter,undefined,owner.auth)).status,403);
 assert.equal((await call(env,readerApi+'/access',undefined,first.auth)).body.status,'locked');
 assert.equal((await call(env,ownerApi,undefined,first.auth)).status,403);
 assert.equal((await change('issue',0,first.auth)).status,403);
 const results=await Promise.all([change('issue',0),change('issue',0)]);
 assert.deepEqual(results.map(r=>r.status).sort(),[200,409]);
 const issued=results.find(r=>r.status===200).body;
 assert.equal(issued.revision,1);
 assert.match(issued.code,/^([A-F0-9]{4}-){7}[A-F0-9]{4}$/);
 assert.equal((await change('approve',1)).status,409);
 assert.equal((await redeem(issued.code,second.auth)).status,403);
 assert.equal((await call(env,chapter,undefined,first.auth)).status,403);
 assert.equal((await redeem(issued.code,first.auth)).body.status,'pending');
 assert.equal((await redeem(issued.code,first.auth)).body.revision,2);
 assert.equal(db.prepare('SELECT code_hash FROM short_case_access WHERE account_id=?').get(first.id).code_hash,null);
 const listed=await call(env,ownerApi+'?status=pending',undefined,owner.auth);
 assert.deepEqual(listed.body.accounts.map(a=>a.id),[first.id]);
 assert.equal((await call(env,chapter,undefined,first.auth)).status,403);
 for (const id of others) assert.equal((await call(env,pathFor(id),undefined,first.auth)).status,403);
 assert.equal((await change('approve',2)).body.status,'approved');
 const granted=(await call(env,readerApi+'/access',undefined,first.auth)).body;
 assert.equal(granted.status,'approved');
 assert.equal(granted.accountId,first.id);
 assert.equal((await call(env,chapter,undefined,first.auth)).status,503);

 const privateDir=mkdtempSync(join(tmpdir(),'slashview-chapter-test-'));
 t.after(()=>rmSync(privateDir,{recursive:true,force:true}));
 const bytes=Buffer.from('<details><summary>Synthetic question</summary>Example answer</details>\n'.repeat(20000));
 writeFileSync(join(privateDir,'cardiovascular.html'),bytes);
 const staged=spawnSync(process.execPath,[fileURLToPath(new URL('../../scripts/stage-slashview-short-cases.mjs',import.meta.url)),join(privateDir,'cardiovascular.html')],{maxBuffer:5*1024*1024});
 assert.equal(staged.status,0,staged.stderr.toString());
 db.exec(staged.stdout.toString());
 db.exec(staged.stdout.toString());
 const importer=fileURLToPath(new URL('../../scripts/stage-slashview-short-cases.mjs',import.meta.url));
 for (const id of others) {
  const chapterBytes=Buffer.from('Synthetic private '+id+' chapter');
  const file=join(privateDir,id+'.html');
  writeFileSync(file,chapterBytes);
  const imported=spawnSync(process.execPath,[importer,file]);
  assert.equal(imported.status,0,imported.stderr.toString());
  db.exec(imported.stdout.toString());
  const result=await worker.fetch(new Request('https://example.test'+pathFor(id),{headers:first.auth}),env);
  assert.equal(result.status,200);
  assert.equal(result.headers.get('X-Slashview-Chapter-SHA256'),createHash('sha256').update(chapterBytes).digest('hex'));
  assert.deepEqual(Buffer.from(await result.arrayBuffer()),chapterBytes);
 }
 assert.equal((await call(env,readerApi+'/content/unknown.html',undefined,first.auth)).status,404);
 const payload=await worker.fetch(new Request('https://example.test'+chapter,{headers:first.auth}),env);
 assert.equal(payload.status,200);
 assert.equal(payload.headers.get('Cache-Control'),'no-store');
 assert.equal(payload.headers.get('Content-Type'),'text/html; charset=utf-8');
 assert.equal(Number(payload.headers.get('X-Slashview-Chapter-Bytes')),bytes.length);
 assert.deepEqual(Buffer.from(await payload.arrayBuffer()),bytes);
 assert.equal((await call(env,chapter,undefined,second.auth)).status,403);
 for (const id of others) assert.equal((await call(env,pathFor(id),undefined,second.auth)).status,403);
 assert.equal((await change('revoke',3)).body.status,'revoked');
 for (const id of others) assert.equal((await call(env,pathFor(id),undefined,first.auth)).status,403);
 assert.equal((await call(env,chapter,undefined,first.auth)).status,403);
 assert.equal((await redeem(issued.code,first.auth)).status,403);
 const replacement=await change('issue',4);
 assert.notEqual(replacement.body.code,issued.code);
 assert.equal((await redeem(issued.code,first.auth)).status,403);
 assert.equal((await redeem(replacement.body.code,first.auth)).body.status,'pending');
});

test('private routes reuse verified installations, membership and owner settings',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test',{persistent:0});
 const expired=await member('expired@example.test',{trialUntil:'2001-01-01T00:00:00Z'});
 assert.equal((await call(env,ownerApi,undefined,{Authorization:owner.auth.Authorization})).status,403);
 assert.equal((await call(env,readerApi+'/access',undefined,expired.auth)).status,403);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await call(env,ownerApi,undefined,owner.auth)).status,403);
});

test('the complete private topic index uses the book grant and returns only the staged JSON',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test');
 const reader=await member('reader@example.test');
 const other=await member('other@example.test');
 const route=readerApi+'/topics';
 const ownerChange=(action,expectedRevision)=>call(env,ownerApi+'/'+action,{accountId:reader.id,expectedRevision},owner.auth);
 const get=auth=>call(env,route,undefined,auth);
 assert.equal((await get()).status,401);
 assert.equal((await get(reader.auth)).status,403);
 const issued=await ownerChange('issue',0);
 const pending=await call(env,readerApi+'/request',{code:issued.body.code},reader.auth);
 assert.equal(pending.body.status,'pending');
 assert.equal((await get(reader.auth)).status,403);
 assert.equal((await ownerChange('approve',pending.body.revision)).body.status,'approved');
 assert.equal((await get(reader.auth)).status,503);

 const dir=mkdtempSync(join(tmpdir(),'slashview-topic-index-'));
 t.after(()=>rmSync(dir,{recursive:true,force:true}));
 const ids=['cardiovascular',...others];
 const chapters=ids.map(id=>({id,topics:[{anchor:'topic-0',title:'Synthetic '+id,pages:'pp. 1–2'}]}));
 const file=join(dir,'short-case-topics.json');
 const importer=fileURLToPath(new URL('../../scripts/stage-slashview-short-cases.mjs',import.meta.url));
 const stage=()=>spawnSync(process.execPath,[importer,file]);
 writeFileSync(file,JSON.stringify({chapters:chapters.slice(1)}));
 assert.notEqual(stage().status,0);
 const bytes=Buffer.from(JSON.stringify({chapters}));
 writeFileSync(file,bytes);
 const result=stage();
 assert.equal(result.status,0,result.stderr.toString());
 db.exec(result.stdout.toString());
 db.exec(result.stdout.toString());

 const response=await worker.fetch(new Request('https://example.test'+route,{headers:reader.auth}),env);
 assert.equal(response.status,200);
 assert.equal(response.headers.get('Content-Type'),'application/json; charset=utf-8');
 assert.equal(response.headers.get('Cache-Control'),'no-store');
 assert.equal(response.headers.get('X-Slashview-Chapter-SHA256'),createHash('sha256').update(bytes).digest('hex'));
 assert.equal(response.headers.get('X-Slashview-Chapter-Bytes'),String(bytes.length));
 assert.deepEqual(Buffer.from(await response.arrayBuffer()),bytes);
 assert.equal((await get(other.auth)).status,403);
 assert.equal((await get({Authorization:reader.auth.Authorization})).status,401);
 assert.equal((await call(env,readerApi+'/content/short-case-topics.json',undefined,reader.auth)).status,404);
 assert.equal((await call(env,route,{},reader.auth)).status,405);
 assert.equal((await ownerChange('revoke',3)).body.status,'revoked');
 assert.equal((await get(reader.auth)).status,403);
});
