import test from 'node:test';
import assert from 'node:assert/strict';
import {pbkdf2Sync} from 'node:crypto';
import {setup,call,worker} from './account-fixture.mjs';

const ownerPath='/v1/owner/insights', overview=ownerPath+'?days=7', members=ownerPath+'/members?days=7';
const pref='/v1/insights', consent=pref+'/consent', sync=pref+'/sync';
const id=()=>crypto.randomUUID().replaceAll('-','');
const day=(n=0)=>new Date(Date.now()+18000000-n*86400000).toISOString().slice(0,10);
const row=(section,extra={})=>({day:day(),section,seconds:40,opens:1,attempts:0,correct:0,completed:0,downloads:0,failures:0,...extra});
const settings=(accountId,mode='study',revision=0)=>({accountId,mode,revision});
const batch=(accountId,rows=[],revision=1)=>({accountId,revision,batch:id(),lastActive:new Date().toISOString(),version:156,rows});

async function fixture(t) {
 const {db,env,member}=setup();
 t.after(()=>db.close());
 const owner=await member(env.ACCESS_OWNER_EMAIL), user=await member('member@example.test');
 db.prepare("UPDATE accounts SET name='Learner' WHERE id=?").run(user.id);
 db.prepare("INSERT INTO account_profiles(account_id,city,address,whatsapp) VALUES (?,?,'private street','+000000')").run(user.id,'Sukkur');
 const detail=ownerPath+'/member?days=7&id='+user.id;
 const mine=(path,input)=>call(env,path,input,user.auth);
 const admin=(path,input)=>call(env,path,input,owner.auth);
 return {db,env,owner,user,member,mine,admin,detail};
}

test('Sharing is off by default. Only a verified owner installation can read reports',async t=>{
 const {env,owner,user,mine,admin,detail}=await fixture(t);
 for(const path of [pref,consent,sync,overview,members,detail]) assert.equal((await call(env,path)).status,401);
 for(const path of [overview,members,detail]) {
  assert.equal((await mine(path)).status,403);
  assert.equal((await call(env,path,undefined,{Authorization:owner.auth.Authorization})).status,401);
  assert.equal((await admin(path,{})).status,405);
 }
 const original=await mine('/v1/me');
 assert.deepEqual((await mine(pref)).body,settings(user.id,'off'));
 assert.equal((await mine(sync,batch(user.id,[],0))).status,409);
 assert.equal((await mine(consent,settings(owner.id))).status,403);
 assert.equal((await mine(consent,settings(user.id,'unknown'))).status,400);
 assert.equal((await mine(consent,{...settings(user.id),gps:1})).status,400);
 const member=(await admin(detail)).body.member;
 assert.equal(member.city,'Sukkur');
 assert.equal(member.mode,'off');
 for(const key of ['lastActive','lastSync','version','lastLogin']) assert.equal(member[key],null);
 assert.match(member.registered,/Z$/);
 assert.doesNotMatch(JSON.stringify(member),/example|private street|0000000\+|device_hash|token|whatsapp/i);
 assert.deepEqual((await mine(consent,settings(user.id,'basic'))).body,settings(user.id,'basic',1));
 assert.deepEqual(await mine('/v1/me'),original);
 env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await admin(overview)).status,403);
 env.REVIEW_ADMIN_ENABLED='true';
 env.OWNER_GOOGLE_SUBJECT='changed';
 assert.equal((await admin(overview)).status,403);
});

test('Basic sharing excludes study data. Invalid or non-allowlisted summaries leave no footprint',async t=>{
 const {db,owner,user,mine,admin,detail}=await fixture(t);
 assert.equal((await mine(consent,settings(user.id,'basic'))).status,200);
 assert.equal((await mine(sync,batch(owner.id))).status,403);
 const good=batch(user.id,[row('app')]);
 for(const variant of [
  {batch:'string'}, {notes:'private'}, {lastActive:'today'}, {version:0},
  {rows:[row('app',{attempts:1})]}, {rows:[row('app',{seconds:-1})]}, {rows:[row('app',{seconds:86401})]},
  {rows:[row('app',{day:day(90)})]}, {rows:[row('app',{day:day(-1)})]}, {rows:[row('mrcp')]},
  {rows:[row('app',{bookTitle:'private'})]}, {rows:Array(51).fill(row('app'))}
 ]) assert.equal((await mine(sync,{...good,...variant})).status,400);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_daily').get().n,0);
 assert.equal((await mine(sync,good)).status,200);
 const info=(await admin(detail)).body;
 assert.deepEqual(info.sections,[]);
 assert.equal(info.member.seconds,40);
 assert.equal(info.member.version,156);
 assert.equal(info.member.attempts,0);
 assert.ok(info.member.lastActive && info.member.lastSync);
 assert.equal((await mine(consent,settings(user.id,'study',1))).body.revision,2);
 assert.equal((await admin(detail)).body.member.lastActive,null);
 for(const invalid of [row('mlc'),row('mrcp',{correct:1}),row('private PDF'),row('smart-monitor'),row('mrcp',{question:'free-text'})])
  assert.equal((await mine(sync,batch(user.id,[invalid],2))).status,400);
});

test('Offline retries are counted once. Reports separate study, foreground and heartbeat activity in Pakistan time',async t=>{
 const {db,env,user,mine,admin,detail,member}=await fixture(t);
 const prior=new Date(Date.now()-3*86400000).toISOString();
 assert.equal((await mine(consent,settings(user.id))).status,200);
 db.prepare('UPDATE insights_preferences SET enabled_at=?').run(prior);
 const original=batch(user.id,[row('app',{seconds:60}),row('mrcp-cardio',{attempts:3,correct:2,downloads:1}),
  row('toacs',{seconds:10,completed:2,failures:1})]);
 assert.deepEqual(await mine(sync,original),{status:200,body:{ok:true}});
 assert.equal((await mine(sync,original)).status,200);
 const offline=batch(user.id,[row('app',{day:day(2),seconds:15}),row('mrcp-cardio',{day:day(2),seconds:15,attempts:1,correct:1})]);
 offline.lastActive=new Date(Date.now()-2*86400000).toISOString();
 offline.version=155;
 assert.equal((await mine(sync,offline)).status,200);
 const other=await member('second@example.test');
 await call(env,consent,settings(other.id,'basic'),other.auth);
 assert.equal((await call(env,sync,{...batch(other.id),batch:original.batch},other.auth)).status,200);
 const {body:report,status}=await admin(overview);
 assert.equal(status,200);
 assert.equal(report.days,7);assert.equal(report.daily.length,7);
 assert.deepEqual(report.daily.map(d=>d.day),Array.from({length:7},(_,i)=>day(6-i)));
 assert.equal(report.total,3);assert.equal(report.study,1);assert.equal(report.sharing,2);
 assert.equal(report.active,2);assert.equal(report.recent,2);assert.equal(report.returning,1);
 assert.equal(report.seconds,75);assert.equal(report.opens,2);
 assert.equal(report.attempts,4);assert.equal(report.correct,3);
 assert.equal(report.completed,2);assert.equal(report.failures,1);assert.equal(report.downloads,1);
 assert.equal(report.daily.at(-1).active,2);assert.equal(report.daily.at(-1).newMembers,3);
 assert.equal(report.daily.at(-3).attempts,1);
 assert.equal(report.daily.at(-2).active,0);
 assert.deepEqual(report.cities,[{city:'Sukkur',members:1}]);
 assert.deepEqual(report.builds,[{version:156,members:2}]);
 assert.equal(report.sections.length,2);
 assert.equal(report.sections[0].members,1);
 assert.equal(report.sections[0].section,'mrcp-cardio');
 assert.equal(report.sections[0].seconds,55);
 assert.deepEqual((await admin(detail)).body.sections,report.sections);
 assert.equal((await admin(detail)).body.member.lastActive,original.lastActive);
 assert.equal((await admin(ownerPath+'?days=1')).body.seconds,60);
 assert.equal((await admin(ownerPath+'?days=90')).body.daily.length,90);
});

test('Revision checks and immediate revocation stop stale sharing through expiry, retries and re-enrolment',async t=>{
 const {db,user,mine,admin,detail}=await fixture(t);
 await mine(consent,settings(user.id));
 const data=batch(user.id,[row('reader')]);
 await mine(sync,data);
 assert.deepEqual(await mine(consent,settings(user.id,'off',0)),{status:409,body:settings(user.id,'study',1)});
 assert.equal((await admin(detail)).body.sections.length,1);
 db.exec("UPDATE accounts SET trial_until='2000-01-01T00:00:00Z'");
 assert.equal((await mine(sync,data)).status,403);
 assert.equal((await mine(consent,settings(user.id,'off',1))).status,200);
 assert.deepEqual(await mine(sync,data),{status:409,body:settings(user.id,'off',2)});
 assert.equal((await mine(consent,settings(user.id,'study',2))).status,403);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_daily').get().n,0);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_receipts').get().n,0);
 const {body:report}=await admin(detail);
 assert.deepEqual(report.sections,[]);
 assert.equal(report.member.mode,'off');assert.equal(report.member.lastSync,null);
 db.exec("UPDATE accounts SET trial_until='2099-01-01T00:00:00Z'");
 assert.equal((await mine(consent,settings(user.id,'study',2))).status,200);
 assert.equal((await mine(sync,data)).status,409);
 assert.equal((await admin(overview)).body.active,0);
});

test('Owner directory uses stable pagination, validates filters and finds members beyond the first 50',async t=>{
 const {db,admin,detail}=await fixture(t);
 const add=db.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,terms_version,privacy_version,pricing_version,consent_at) VALUES (?,?,?,'x','x','1','1','1','now')");
 for(let i=0;i<61;i++)add.run(id(),i+'@example.test','Member '+i);
 const first=(await admin(members+'&after=&q=')).body;
 assert.equal(first.members.length,50);
 const second=(await admin(members+'&after='+first.next)).body;
 assert.equal(second.members.length,13);assert.equal(second.next,null);
 assert.equal(new Set([...first.members,...second.members].map(m=>m.id)).size,63);
 assert.equal((await admin(members+'&q=sUKKur')).body.members[0].name,'Learner');
 assert.equal((await admin(members+'&q=Member%2055')).body.members[0].name,'Member 55');
 assert.equal((await admin(ownerPath+'/member?days=30&id='+id())).status,404);
 for(const path of [members+'&after=x',members+'&q='+'x'.repeat(101),overview+'&days=30',overview+'&id=x',detail+'&q=a',ownerPath+'?days=8'])
  assert.equal((await admin(path)).status,400);
});

test('Only subsequent successful sign-ins update lastLogin. Cleanup expires reports without dropping consent or sessions',async t=>{
 const {db,env,user,mine,admin,detail}=await fixture(t);
 const password='A long test password!',salt='a'.repeat(64);
 const hash=pbkdf2Sync(password,salt,600000,32,'sha256').toString('hex');
 db.prepare("UPDATE accounts SET password_hash=?,salt=? WHERE id=?").run(hash,salt,user.id);
 const login=async secret=>call(env,'/v1/login',{email:'member@example.test',password:secret,deviceId:'b'.repeat(64)});
 assert.equal((await login(password)).status,200);
 await mine(consent,settings(user.id));
 await mine(sync,batch(user.id,[row('mrcp')]));
 assert.equal((await login(password+'!')).status,401);
 assert.equal((await admin(detail)).body.member.lastLogin,null);
 assert.equal((await login(password)).status,200);
 assert.ok((await admin(detail)).body.member.lastLogin);
 db.exec("UPDATE insights_daily SET day='2001-01-01'; UPDATE insights_receipts SET day='2001-01-01'; UPDATE insights_preferences SET last_active='2001',last_login='2001',last_sync='2001'");
 await worker.scheduled({},env);
 const {body:report}=await admin(detail);
 assert.deepEqual(report.sections,[]);
 for(const key of ['lastActive','lastSync','version','lastLogin'])assert.equal(report.member[key],null);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_daily').get().n,0);
 assert.equal(db.prepare('SELECT count(*) n FROM insights_receipts').get().n,0);
 assert.deepEqual((await mine(pref)).body,settings(user.id,'study',1));
});
