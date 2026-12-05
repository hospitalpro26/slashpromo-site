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
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,first.auth)).status,403);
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
 assert.equal((await action('approve',2)).body.status,'approved');
 const pack=(await call(env,memberApi+'/study/respiratory',undefined,first.auth));
 assert.equal(pack.status,200);assert.equal(pack.body.kind,'original-practice');assert.equal(pack.body.cases.length,15);
 assert.equal(pack.body.cases.reduce((n,c)=>n+c.questions.length,0),90);
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,second.auth)).status,403);
 const result=(await call(env,memberApi+'/access',undefined,first.auth)).body;
 assert.equal(result.accountId,first.id);
 assert.equal(result.status,'approved');
 assert.equal((await call(env,'/v1/short-cases/access',undefined,first.auth)).body.status,'locked');
 assert.equal((await call(env,memberApi+'/access',undefined,second.auth)).body.status,'locked');
 assert.equal((await action('revoke',3)).body.status,'revoked');
 assert.equal((await call(env,memberApi+'/study/respiratory',undefined,first.auth)).status,403);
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
