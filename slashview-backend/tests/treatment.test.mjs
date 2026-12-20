import {test} from 'node:test';
import assert from 'node:assert/strict';
import {setup,call,worker} from './account-fixture.mjs';
const exam='/v1/exam-preparation',admin='/v1/owner/exam-preparation';
const initial={enabled:true,neurology:true,cardiology:true,gastroenterology:false,originalPdf:false};
test('personal treatment permission, system isolation, legacy saves, PDF and full exam revocation',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const owner=await member('owner@example.test');
 const a=await member('member-a@example.test',{google:true}),b=await member('member-b@example.test',{google:true});
 const auth=m=>({...m.auth,'X-Slashview-Exam':'2'});
 const read=(m,system)=>call(env,exam+'/treatment/'+system,undefined,auth(m));
 const save=(revision,treatment,blocked=[],user=owner)=>call(env,admin+'/policy',{accountId:a.id,expectedRevision:revision,
  copyMcq:false,whatsappMcq:false,blocked,...(treatment===undefined?{}:{treatment})},auth(user));
 for(const system of ['neurology','cardiology'])
  db.prepare('INSERT INTO treatment_packs VALUES (?,?,?)').run(system,'CMDT 2026',JSON.stringify([{id:system}]));
 assert.equal((await call(env,exam+'/treatment/neurology')).status,401);
 assert.equal((await read(a,'cardiology')).status,403);
 for(const m of [a,b]){
  const {code}=(await call(env,admin+'/issue',{accountId:m.id,expectedRevision:0},auth(owner))).body;
  assert.equal((await call(env,exam+'/request',{code},auth(m))).status,200);
  assert.equal((await call(env,exam+'/request',{code},auth(m))).status,403);
  assert.deepEqual((await call(env,exam+'/access',undefined,auth(m))).body.policy.treatment,initial);
 }
 const study=(m,s)=>call(env,exam+'/treatment/'+s,undefined,{...auth(m),'X-Slashview-Study':'2'});
 assert.deepEqual((await study(a,'neurology')).body.cards,[{id:'neurology'}]);
 for(const s of ['neurology','cardiology']){
  const cards=[{id:s,viva:'fixture',core:'x'.repeat(263000)}];
  db.prepare('INSERT INTO treatment_packs VALUES (?,?,?)').run(s+'-study2','CMDT 2026',JSON.stringify(cards));
  assert.equal((await study(a,s+'-study2')).status,404);
  const current=await study(a,s);
  assert.equal(current.body.system,s);
  assert.deepEqual(current.body.cards,cards);
  assert.deepEqual((await read(a,s)).body.cards,[{id:s}]);
 }
 const gi='gastroenterology';
 db.prepare('INSERT INTO treatment_packs VALUES (?,?,?)').run(gi+'-study2','CMDT 2026',JSON.stringify([{id:'example'}]));
 assert.equal((await study(owner,gi)).status,200);
 assert.equal((await study(a,gi)).status,403);
 assert.equal((await study(b,gi)).status,403);
 assert.equal((await study(a,gi+'-study2')).status,404);
 assert.equal((await read(a,'constructor')).status,404);
 assert.equal((await read(a,'neurology?accountId='+b.id)).status,404);
 assert.equal((await call(env,exam+'/treatment/neurology',{},auth(a))).status,405);
 let reads=0;
 env.BOOK_FILES={fetch(){reads++;return new Response(new Uint8Array(4194304))}};
 const pdf=(m,index=0)=>worker.fetch(new Request('https://test.invalid/v1/cmdt-2026/download/study/'+index,{headers:auth(m)}),env);
 for(const i of [0,1,28])assert.equal((await pdf(a,i)).status,403);
 assert.equal(reads,0);
 const legacy=auth(a);delete legacy['X-Slashview-Treatment'];
 const old=await call(env,exam+'/access',undefined,legacy);
 assert.equal(old.body.status,'approved');assert.deepEqual(old.body.policy.blocked,['cmdt-2026']);
 for(const value of [null,[],true,{}, {...initial,originalPdf:'true'}, {...initial,extra:true}])
  assert.equal((await save(0,value)).status,400);
 assert.equal((await save(0,initial,[],a)).status,403);
 const prefs={...initial,neurology:false,originalPdf:true};
 assert.equal((await save(0,prefs)).status,200);
 assert.equal((await study(a,'neurology')).status,403);
 assert.equal((await study(b,'neurology')).status,200);
 assert.equal((await save(0,initial)).status,409);
 assert.equal((await read(a,'neurology')).status,403);
 assert.deepEqual((await read(a,'cardiology')).body.cards,[{id:'cardiology'}]);
 assert.equal((await read(b,'neurology')).status,200);
 assert.equal((await pdf(b)).status,403);assert.equal((await pdf(a)).status,200);
 assert.deepEqual((await save(1,undefined,['cmdt-2026'])).body.policy.treatment,prefs);
 assert.equal((await pdf(a,2)).status,403);assert.equal((await read(a,'cardiology')).status,200);
 assert.equal((await save(2,{...initial,enabled:false})).status,200);
 assert.equal((await study(a,'cardiology')).status,403);
 assert.equal((await read(a,'cardiology')).status,403);assert.equal((await read(a,'neurology')).status,403);
 assert.equal((await pdf(a)).status,403);assert.equal(reads,1);
 assert.equal((await read(b,'cardiology')).status,200);
 assert.equal((await save(3,{...initial,cardiology:false})).status,200);
 assert.equal((await read(a,'neurology')).status,200);assert.equal((await read(a,'cardiology')).status,403);
 assert.equal((await save(4,{...initial,gastroenterology:"true"})).status,400);
 assert.equal((await save(4,{...initial,gastroenterology:true})).status,200);
 assert.equal((await study(a,gi)).status,200);
 assert.equal((await study(b,gi)).status,403);
 assert.equal((await pdf(a)).status,403);
 const {gastroenterology,...older}=initial;
 assert.equal((await save(5,older)).body.policy.treatment.gastroenterology,true);
 assert.equal((await study(a,gi)).status,200);
 assert.equal((await save(5,initial)).status,409);
 assert.equal((await save(6,initial)).status,200);
 assert.equal((await study(a,gi)).status,403);
 assert.equal((await save(7,older)).body.policy.treatment.gastroenterology,false);
 assert.equal((await call(env,admin+'/revoke',{accountId:a.id,expectedRevision:2},auth(owner))).status,200);
 assert.equal((await study(a,'neurology')).status,403);
 assert.equal((await read(a,'neurology')).status,403);
 assert.equal((await read(b,'neurology')).status,200);
});
