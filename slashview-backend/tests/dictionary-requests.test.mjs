import assert from 'node:assert/strict';
import test from 'node:test';
import {setup,call,worker} from './account-fixture.mjs';

const submit='/v1/dictionary/misses', list='/v1/owner/dictionary/list', status='/v1/owner/dictionary/status';
const message=(term='Kussmaul breathing')=>({consent:'misses-v1',term,receipt:crypto.randomUUID()});
const view=(state='new',offset=0)=>({state,offset});
async function fixture(t) {
 const {db,env,member}=setup();
 t.after(()=>db.close());
 const owner=await member(env.ACCESS_OWNER_EMAIL), user=await member('member@example.test');
 const mine=(path,data)=>call(env,path,data,user.auth);
 const admin=(path,data)=>call(env,path,data,owner.auth);
 return {db,env,member,user,owner,mine,admin};
}

test('Dictionary requests require verified sign-in and owner actions are protected',async t=>{
 const {owner,env,admin,mine}=await fixture(t);
 for(const path of [submit,list,status]){
  assert.equal((await call(env,path,message())).status,401);
  assert.equal((await call(env,path,{}, {Authorization:owner.auth.Authorization})).status,401);
  assert.equal((await admin(path)).status,405);
 }
 for(const path of [list,status])assert.equal((await mine(path,view())).status,403);
 assert.equal((await admin(list,view())).status,200);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await admin(list,view())).status,403);
 env.REVIEW_ADMIN_ENABLED='true';env.OWNER_GOOGLE_SUBJECT='changed';
 assert.equal((await admin(list,view())).status,403);
});

test('Reject invalid consent, identifiers, numbers, sentences and injected fields',async t=>{
 const {mine,admin,db}=await fixture(t);
 for(const term of ['','ab','repeateddddd','name Ali','I have headache','dr smith','john@example.org','age 22','123456789','this is a long sentence with words','a'.repeat(70),'patient fever','HIV?','<script>','A\nB',null,{}])
  assert.equal((await mine(submit,message(term))).status,400,String(term));
 for(const m of [{consent:false},{consent:'study'},{receipt:'bad'},{email:'private'},{name:'user'},{accountId:'member'}])
  assert.equal((await mine(submit,{...message(),...m})).status,400);
 assert.equal((await mine(submit+'?q=private',message())).status,400);
 assert.equal((await admin(list,{state:'new',offset:-1})).status,400);
 assert.equal(db.prepare('SELECT count(*) n FROM dictionary_request_receipts').get().n,0);
 assert.equal(db.prepare('SELECT count(*) n FROM dictionary_requests').get().n,0);
});

test('Aggregate repeated submissions once per receipt and display no sender or event history',async t=>{
 const {mine,admin,member,env,db}=await fixture(t);
 const msg=message("  Kussmaul   BREATHING ");
 assert.deepEqual((await mine(submit,msg)).body,{accepted:true});
 assert.equal((await mine(submit,msg)).status,200);
 assert.equal((await mine(submit,{...msg,term:'different term'})).status,200);
 const other=await member('another@example.test');
 await call(env,submit,message('Kussmaul breathing'),other.auth);
 await mine(submit,message("Faget's sign"));
 const queue=(await admin(list,view())).body;
 assert.deepEqual(queue.counts,{new:2,planned:0,added:0,dismissed:0});
 assert.deepEqual(queue.items.map(x=>[x.term,x.reports]),[['kussmaul breathing',2],["faget's sign",1]]);
 assert.match(queue.items[0].lastDay,/^\d{4}-\d{2}-\d{2}$/);
 assert.deepEqual(Object.keys(queue.items[0]).sort(),['lastDay','reports','term']);
 assert.deepEqual(db.prepare('PRAGMA table_info(dictionary_requests)').all().map(r=>r.name),['term','reports','last_day','state']);
 assert.deepEqual(db.prepare('PRAGMA table_info(dictionary_request_receipts)').all().map(r=>r.name),['receipt','marker','expires_day']);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_daily').get().n,0);
});

test('Owner triage is reversible, rejects stale edits and does not modify dictionary entries',async t=>{
 const {admin,mine}=await fixture(t);
 const term='kussmaul breathing';
 await mine(submit,message(term));
 let from='new';
 for(const state of ['planned','added','dismissed','new']){
  assert.equal((await mine(status,{term,from,state})).status,403);
  assert.equal((await admin(status,{term,from,state})).status,200);
  assert.equal((await admin(status,{term,from,state})).status,409);
  await mine(submit,message(term));
  assert.equal((await admin(list,view(state))).body.items[0].term,term);
  from=state;
 }
 assert.equal((await admin(status,{term,from,state:'published'})).status,400);
});

test('Owner queue paginates, applies rate limits and expires suggestions and receipts',async t=>{
 const {db,env,admin,mine}=await fixture(t);
 for(let i=0;i<40;i++) assert.equal((await mine(submit,message('term suffix'+String.fromCharCode(97+Math.floor(i/20),97+i%20)))).status,200);
 assert.equal((await mine(submit,message())).status,429);
 assert.equal((await admin(list,view())).body.items.length,30);
 assert.equal((await admin(list,view('new',30))).body.items.length,10);
 db.exec("UPDATE dictionary_requests SET last_day='2001-01-01'; UPDATE dictionary_request_receipts SET expires_day='2001-01-01'");
 await worker.scheduled({},env,{});
 assert.equal(db.prepare('SELECT count(*) n FROM dictionary_request_receipts').get().n,0);
 assert.deepEqual((await admin(list,view())).body.items,[]);
});
