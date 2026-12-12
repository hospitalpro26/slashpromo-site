import {test} from 'node:test';
import assert from 'node:assert/strict';
import {worker, setup,call} from './account-fixture.mjs';
for(const [endpoint,edition] of [['haematology','haem-v1'],['emergencies','emerg-v1'],['nephrology','neph-v1'],['pulmonology','pulm-v1'],['endocrinology','endo-v1'],['gastroenterology','gastro-v1'],['hepatology','hep-v1'],['neurology','neuro-v1'],['cardiology','cardio-v1'],['rheumatology','rheum-v1']]){
const path='/v1/mrcp2/'+endpoint+'/v1';
test('MRCP2 '+edition+' bank rejects guests, incorrect devices, unapproved and expired accounts',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 assert.equal((await call(env,path)).status,401);
 const user=await member('registered@example.test');
 assert.equal((await call(env,path,undefined,{Authorization:user.auth.Authorization})).status,401);
 const expired=await member('expired@example.test',{trialUntil:'2020-01-01'});
 assert.equal((await call(env,path,undefined,expired.auth)).status,403);
 const pending=await member('pending@example.test',{status:'pending'});
 assert.equal((await call(env,path,undefined,pending.auth)).status,401);
 const legacy=await member('old@example.test',{persistent:0});
 assert.equal((await call(env,path,undefined,{Authorization:legacy.auth.Authorization})).status,403);
});
test('MRCP2 '+edition+' requires no FCPS grant, joins ordered UTF-8 fragments, never caches, fails closed',async t=>{
 const {db,env,member}=setup();t.after(()=>db.close());
 const {auth}=await member('registered@example.test');
 assert.equal((await call(env,path,undefined,auth)).status,503);
 assert.equal((await call(env,path,{},auth)).status,405);
 assert.equal((await call(env,path+'?other=1',undefined,auth)).status,400);
 const add=db.prepare('INSERT INTO mrcp_packs VALUES(?,?,?)');
 add.run(edition,1,'β"}');
 assert.equal((await call(env,path,undefined,auth)).status,503);
 add.run(edition,0,'{"name":"α');
 add.run(edition==='haem-v1'?'emerg-v1':'haem-v1',0,'ignore');
 const res=await worker.fetch(new Request('https://example.test'+path,{headers:auth}),env);
 assert.equal(res.status,200);
 assert.equal(res.headers.get('Cache-Control'),'no-store');
 const data=await res.text();
 assert.equal(data,'{"name":"αβ"}');
 assert.equal(+res.headers.get('Content-Length'),Buffer.byteLength(data));
 await call(env,'/v1/logout',{},auth);
 assert.equal((await call(env,path,undefined,auth)).status,401);
});
}
