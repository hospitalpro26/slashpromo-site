import {test} from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync,readdirSync} from 'node:fs';
const root=new URL('../',import.meta.url);
const encode=x=>Buffer.from(JSON.stringify(x)).toString('base64url');
const keys=await crypto.subtle.generateKey({name:'RSASSA-PKCS1-v1_5',modulusLength:2048,publicExponent:new Uint8Array([1,0,1]),hash:'SHA-256'},true,['sign','verify']);
const jwk={...await crypto.subtle.exportKey('jwk',keys.publicKey),kid:'test'};
async function jwt(claims){const input=encode({alg:'RS256',kid:'test'})+'.'+encode(claims);return input+'.'+Buffer.from(await crypto.subtle.sign('RSASSA-PKCS1-v1_5',keys.privateKey,new TextEncoder().encode(input))).toString('base64url');}
function setup(){
 const db=new DatabaseSync(':memory:');db.exec(readFileSync(new URL('schema.sql',root),'utf8'));
 for(const file of readdirSync(new URL('migrations/',root)).sort())db.exec(readFileSync(new URL('migrations/'+file,root),'utf8'));
 function prepare(sql){let params=[];const statement={bind(...p){params=p;return statement},first(){return db.prepare(sql).get(...params)||null},all(){return {results:db.prepare(sql).all(...params)}},run(){const r=db.prepare(sql).run(...params);return {meta:{changes:Number(r.changes)}}}};return statement;}
 const messages=[];
 const env={DB:{prepare,async batch(statements){db.exec('BEGIN');try{const r=statements.map(s=>s.run());db.exec('COMMIT');return r}catch(e){db.exec('ROLLBACK');throw e}}},AUTH_ENABLED:'true',REGISTRATION_ENABLED:'true',GOOGLE_ENABLED:'true',GOOGLE_REGISTRATION_ENABLED:'true',GOOGLE_CLIENT_ID:'test.apps.googleusercontent.com',REVIEW_ADMIN_ENABLED:'true',ACCESS_TEAM_DOMAIN:'https://test.cloudflareaccess.com',ACCESS_AUD:'admin',ACCESS_OWNER_EMAIL:'owner@example.test',ADMIN_TOKEN:'a'.repeat(32),MAILER:{async fetch(url,opts){messages.push(JSON.parse(opts.body));return new Response('OK')}}};
 return {db,env,messages};
}
const {default:worker}=await import('data:text/javascript;base64,'+Buffer.from(readFileSync(new URL('dashboard-worker.js',root),'utf8')).toString('base64'));
const profile={name:'Test member',email:'member@example.test',password:'A long test password!',city:'Sukkur',address:'',whatsapp:'',termsAccepted:true,privacyAcknowledged:true,pricingAccepted:true,policyVersion:'review-1'};
async function call(env,path,body,headers={}){const response=await worker.fetch(new Request('https://example.test'+path,{method:body?'POST':'GET',headers:{'Content-Type':'application/json','CF-Connecting-IP':'test',...headers},body:body?JSON.stringify(body):undefined}),env);return {status:response.status,body:await response.json()};}
async function owner(){const now=Math.floor(Date.now()/1000);return {'Cf-Access-Jwt-Assertion':await jwt({iss:'https://test.cloudflareaccess.com',aud:['admin'],email:'owner@example.test',iat:now,exp:now+600}),Authorization:'Bearer '+'a'.repeat(32)};}
async function withKeys(fn){const previous=globalThis.fetch;globalThis.fetch=async()=>Response.json({keys:[jwk]});try{await fn()}finally{globalThis.fetch=previous}}
test('email registration, duplicate protection, verification, approval, recovery and session revocation',()=>withKeys(async()=>{
 const {db,env,messages}=setup();
 assert.equal((await call(env,'/v1/register',{...profile,city:''})).status,400);
 assert.equal((await call(env,'/v1/register',profile)).status,202);
 assert.equal((await call(env,'/v1/register',{...profile,city:'Karachi'})).status,202);
 assert.equal(db.prepare('SELECT COUNT(*) AS n FROM accounts').get().n,1);
 assert.equal(db.prepare('SELECT city FROM account_profiles').get().city,'Sukkur');
 const account=db.prepare('SELECT * FROM accounts').get();
 assert.notEqual(account.password_hash,profile.password);
 const headers=await owner();
 assert.equal((await call(env,'/v1/admin/approve',{id:account.id},headers)).status,409);
 assert.equal((await call(env,'/v1/verification/request',{email:profile.email})).status,202);
 const verify=messages.at(-1).code;
 assert.equal((await call(env,'/v1/verification/confirm',{code:verify})).status,200);
 assert.equal((await call(env,'/v1/verification/confirm',{code:verify})).status,400);
 assert.equal((await call(env,'/v1/admin/approve',{id:account.id},headers)).status,200);
 const login=await call(env,'/v1/login',{...profile,deviceId:'b'.repeat(64)});assert.equal(login.status,200);
 const auth={Authorization:'Bearer '+login.body.token};assert.equal((await call(env,'/v1/me',null,auth)).status,200);
 assert.equal((await call(env,'/v1/recovery/request',{email:profile.email})).status,202);
 const reset=messages.at(-1).code;const password='A different secure password!';
 assert.equal((await call(env,'/v1/recovery/confirm',{code:reset,password})).status,200);
 assert.equal((await call(env,'/v1/me',null,auth)).status,401);
 assert.equal((await call(env,'/v1/recovery/confirm',{code:reset,password})).status,400);
 assert.equal((await call(env,'/v1/login',{...profile,deviceId:'b'.repeat(64)})).status,401);
 assert.equal((await call(env,'/v1/login',{...profile,password,deviceId:'b'.repeat(64)})).status,200);
 assert.equal((await call(env,'/v1/admin/accounts',null,headers)).body.accounts[0].city,'Sukkur');
 assert.equal((await call(env,'/v1/admin/accounts')).status,401);
 db.close();
}));
test('Google verifies signature/audience and nonce; new accounts receive automatic trials; replay and email linking rejected',()=>withKeys(async()=>{
 const {db,env}=setup();const now=Math.floor(Date.now()/1000);
 const nonce=(await call(env,'/v1/google/nonce',{})).body.nonce;
 const claims={iss:'https://accounts.google.com',aud:env.GOOGLE_CLIENT_ID,iat:now,exp:now+600,sub:'google-test',email:'member@gmail.com',email_verified:true,nonce};
 const token=await jwt(claims);
 assert.equal((await call(env,'/v1/google/login',{...profile,idToken:token,deviceId:'invalid'})).status,400);
 assert.equal(db.prepare('SELECT COUNT(*) AS total FROM accounts').get().total,0);
 assert.equal((await call(env,'/v1/google/login',{...profile,idToken:await jwt({...claims,aud:'wrong'}),deviceId:'c'.repeat(64)})).status,401);
 const login=await call(env,'/v1/google/login',{...profile,idToken:token,deviceId:'c'.repeat(64)});assert.equal(login.status,200);assert.ok(login.body.token);
 assert.equal((await call(env,'/v1/google/login',{...profile,idToken:token,deviceId:'c'.repeat(64)})).status,401);
 const account=db.prepare('SELECT status,approved_at,trial_until FROM accounts').get();assert.equal(account.status,'approved');const expected=new Date(account.approved_at), day=expected.getUTCDate();expected.setUTCDate(1);expected.setUTCMonth(expected.getUTCMonth()+3);expected.setUTCDate(Math.min(day,new Date(Date.UTC(expected.getUTCFullYear(),expected.getUTCMonth()+1,0)).getUTCDate()));assert.equal(account.trial_until,expected.toISOString());assert.ok(account.approved_at);
 const next=(await call(env,'/v1/google/nonce',{})).body.nonce;
 assert.equal((await call(env,'/v1/google/login',{...profile,idToken:await jwt({...claims,nonce:next}),deviceId:'c'.repeat(64)})).status,200);
 const third=(await call(env,'/v1/google/nonce',{})).body.nonce;
 assert.equal((await call(env,'/v1/google/login',{...profile,idToken:await jwt({...claims,nonce:third,sub:'different-sub'}),deviceId:'c'.repeat(64)})).status,409);
 db.close();
}));
test('missing mailer fails closed and additive profile migration preserves existing account',async()=>{
 const {db,env}=setup();delete env.MAILER;
 assert.equal((await call(env,'/v1/register',profile)).status,503);
 assert.equal((await call(env,'/v1/recovery/request',{email:profile.email})).status,503);
 db.exec(readFileSync(new URL('migrations/0006_account_profiles.sql',root),'utf8'));
 assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check,'ok');db.close();
});

test('owner summary fails closed and lifetime exemption requires configured Google identity',()=>withKeys(async()=>{
 const {db,env}=setup();const now=Math.floor(Date.now()/1000);
 env.ACCESS_OWNER_EMAIL='owner@gmail.com';env.OWNER_GOOGLE_SUBJECT='owner-test';
 const nonce=(await call(env,'/v1/google/nonce',{})).body.nonce;
 const claims={iss:'https://accounts.google.com',aud:env.GOOGLE_CLIENT_ID,iat:now,exp:now+600,sub:'owner-test',email:'owner@gmail.com',email_verified:true,nonce};
 const login=await call(env,'/v1/google/login',{...profile,idToken:await jwt(claims),deviceId:'d'.repeat(64)});
 assert.equal(login.status,200);
 const auth={Authorization:'Bearer '+login.body.token};
 assert.equal((await call(env,'/v1/owner/summary')).status,401);
 db.prepare("UPDATE accounts SET trial_until=?").run('2000-01-01T00:00:00.000Z');
 assert.equal((await call(env,'/v1/me',null,auth)).body.membership,'owner');
 const summary=await call(env,'/v1/owner/summary',null,auth);
 assert.equal(summary.status,200);assert.equal(summary.body.counts.total,1);
 assert.equal(summary.body.recent[0].email,undefined);
 assert.equal((await call(env,'/v1/screenshot-policy')).body.allowScreenshots,false);
 assert.equal((await call(env,'/v1/owner/screenshot-policy',{allowScreenshots:true})).status,401);
 assert.equal((await call(env,'/v1/owner/screenshot-policy',{allowScreenshots:'true'},auth)).status,400);
 assert.equal((await call(env,'/v1/owner/screenshot-policy',null,auth)).status,405);
 assert.equal((await call(env,'/v1/owner/screenshot-policy',{allowScreenshots:true},auth)).status,200);
 assert.equal((await call(env,'/v1/screenshot-policy')).body.allowScreenshots,true);
 assert.equal((await call(env,'/v1/owner/screenshot-policy',{allowScreenshots:false},auth)).status,200);
 assert.equal((await call(env,'/v1/screenshot-policy')).body.allowScreenshots,false);
 assert.equal(db.prepare('SELECT updated_by FROM screenshot_policy').get().updated_by,db.prepare('SELECT id FROM accounts').get().id);

 env.OWNER_GOOGLE_SUBJECT='wrong-subject';
 db.prepare("UPDATE accounts SET trial_until=?").run('2099-01-01T00:00:00.000Z');
 assert.equal((await call(env,'/v1/owner/screenshot-policy',{allowScreenshots:true},auth)).status,403);
 assert.equal((await call(env,'/v1/screenshot-policy')).body.allowScreenshots,false);
 db.prepare("UPDATE accounts SET trial_until=?").run('2000-01-01T00:00:00.000Z');
 assert.equal((await call(env,'/v1/owner/summary',null,auth)).status,403);
 delete env.OWNER_GOOGLE_SUBJECT;
 assert.equal((await call(env,'/v1/me',null,auth)).status,403);
 db.close();
}));

test('Message Centre isolates member conversations and authorizes the verified owner', async () => {
 const {db,env}=setup();
 env.OWNER_GOOGLE_SUBJECT='owner-subject';
 async function member(email) {
  const id=crypto.randomUUID().replaceAll('-','');
  const token=crypto.randomUUID().replaceAll('-','').repeat(2);
  const hash=Buffer.from(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(token))).toString('hex');
  db.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,status,email_verified_at,terms_version,privacy_version,pricing_version,consent_at) VALUES (?,?,?,'hash','salt','approved','verified','1','1','1','now')").run(id,email,email);
  db.prepare("INSERT INTO devices(account_id,device_hash,created_at) VALUES (?,'device','now')").run(id);
  db.prepare("INSERT INTO sessions(token_hash,account_id,expires_at,device_hash) VALUES (?,?,?,'device')").run(hash,id,Math.floor(Date.now()/1000)+600);
  return {id,auth:{Authorization:'Bearer '+token}};
 }
 const admin=await member('owner@example.test');
 const first=await member('first@example.test');
 const second=await member('second@example.test');
 db.prepare("INSERT INTO google_identities(subject,account_id) VALUES ('owner-subject',?)").run(admin.id);
 const api='/v1/messages';
 const id=crypto.randomUUID();
 const newMessage={id,subject:'Renewal',body:'How do I renew?',recipient:second.id};
 assert.equal((await call(env,api)).status,401);
 assert.equal((await call(env,api+'/members?q=first',null,first.auth)).status,403);
 assert.equal((await call(env,api+'/members?q=first',null,admin.auth)).body.members[0].id,first.id);
 assert.equal((await call(env,api,newMessage,first.auth)).status,201);
 assert.equal((await call(env,api,newMessage,first.auth)).status,201);
 assert.equal((await call(env,api,{...newMessage,body:'Changed'},first.auth)).status,409);
 assert.equal((await call(env,api,null,second.auth)).body.threads.length,0);
 assert.equal((await call(env,api+'/'+id,null,second.auth)).status,404);
 assert.equal((await call(env,api+'/'+id,{id:crypto.randomUUID(),body:'Not mine'},second.auth)).status,404);
 const inbox=await call(env,api,null,admin.auth);
 assert.equal(inbox.body.owner,true);
 assert.equal(inbox.body.threads[0].unread,1);
 const conversation=await call(env,api+'/'+id,null,admin.auth);
 assert.equal(conversation.body.messages.length,1);
 assert.equal(conversation.body.messages[0].author,'member');
 const sequence=conversation.body.messages[0].sequence;
 assert.equal((await call(env,api+'/'+id,{readThrough:sequence},admin.auth)).status,200);
 assert.equal((await call(env,api,null,admin.auth)).body.threads[0].unread,0);
 assert.equal((await call(env,api+'/'+id,{id:crypto.randomUUID(),body:'I can help.'},admin.auth)).status,201);
 assert.equal((await call(env,api,null,first.auth)).body.threads[0].unread,1);
 assert.equal((await call(env,api+'/'+id+'?before='+sequence,null,first.auth)).body.messages.length,0);
 assert.equal((await call(env,api,{id:crypto.randomUUID(),subject:'Feedback',body:'Welcome!',recipient:second.id},admin.auth)).status,201);
 assert.equal((await call(env,api,null,second.auth)).body.threads[0].unread,1);
 const broadcast={id:crypto.randomUUID(),subject:'Other',body:'Service update',confirmed:true};
 assert.equal((await call(env,api+'/broadcast',broadcast,first.auth)).status,403);
 assert.equal((await call(env,api+'/broadcast',{...broadcast,confirmed:false},admin.auth)).status,400);
 assert.equal((await call(env,api+'/broadcast',broadcast,admin.auth)).body.recipient_count,2);
 assert.equal((await call(env,api+'/broadcast',broadcast,admin.auth)).body.recipient_count,2);
 assert.equal((await call(env,api+'/broadcast',{...broadcast,body:'Different'},admin.auth)).status,409);
 const firstThreads=(await call(env,api,null,first.auth)).body.threads;
 const secondThreads=(await call(env,api,null,second.auth)).body.threads;
 assert.equal(firstThreads.length,2);
 assert.equal(secondThreads.length,2);
 assert.notEqual(firstThreads[0].id,secondThreads[0].id);
 assert.equal((await call(env,api+'/'+firstThreads[0].id,null,second.auth)).status,404);
 assert.equal((await call(env,api+'?sent=1',null,first.auth)).body.threads.length,1);
 assert.equal((await call(env,api+'?sent=1',null,second.auth)).body.threads.length,0);
 assert.equal((await call(env,api+'?sent=1',null,admin.auth)).body.threads.length,4);
 env.OWNER_GOOGLE_SUBJECT='different';
 assert.equal((await call(env,api+'/'+id,null,admin.auth)).status,404);
 db.prepare("UPDATE accounts SET status='suspended' WHERE id=?").run(first.id);
 assert.equal((await call(env,api,null,first.auth)).status,401);
 db.close();
});
