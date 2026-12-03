import {test} from 'node:test';
import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync,readdirSync} from 'node:fs';
const root=new URL('../',import.meta.url);
const {default:worker}=await import('data:text/javascript;base64,'+Buffer.from(readFileSync(new URL('dashboard-worker.js',root),'utf8')).toString('base64'));
const hash=async value=>Buffer.from(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value))).toString('hex');
function setup(){
 const db=new DatabaseSync(':memory:');db.exec('PRAGMA foreign_keys=ON');
 db.exec(readFileSync(new URL('schema.sql',root),'utf8'));
 for(const file of readdirSync(new URL('migrations/',root)).sort())db.exec(readFileSync(new URL('migrations/'+file,root),'utf8'));
 function prepare(sql){let params=[];const statement={bind(...values){params=values;return statement},first(){return db.prepare(sql).get(...params)||null},all(){return {results:db.prepare(sql).all(...params)}},run(){const result=db.prepare(sql).run(...params);return {meta:{changes:Number(result.changes)}}}};return statement;}
 const env={DB:{prepare,async batch(statements){db.exec('BEGIN');try{const result=statements.map(statement=>statement.run());db.exec('COMMIT');return result}catch(error){db.exec('ROLLBACK');throw error}}},AUTH_ENABLED:'true',REVIEW_ADMIN_ENABLED:'true',ACCESS_OWNER_EMAIL:'owner@example.test',OWNER_GOOGLE_SUBJECT:'owner-test'};
 async function member(email,{persistent=1,trialUntil='2099-01-01T00:00:00.000Z',status='approved'}={}){
  const id=crypto.randomUUID().replaceAll('-',''),token=crypto.randomUUID().replaceAll('-','').repeat(2),installation=crypto.randomUUID().replaceAll('-','').repeat(2),deviceHash=await hash(installation);
  db.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,status,email_verified_at,trial_until,terms_version,privacy_version,pricing_version,consent_at) VALUES (?,?,?,'hash','salt',?,'verified',?,'1','1','1','now')").run(id,email,email,status,trialUntil);
  db.prepare("INSERT INTO devices(account_id,device_hash,created_at) VALUES (?,?,'now')").run(id,deviceHash);
  db.prepare("INSERT INTO sessions(token_hash,account_id,expires_at,device_hash,persistent) VALUES (?,?,?,?,?)").run(await hash(token),id,Math.floor(Date.now()/1000)+3600,deviceHash,persistent);
  if(email===env.ACCESS_OWNER_EMAIL)db.prepare('INSERT INTO google_identities(subject,account_id) VALUES (?,?)').run(env.OWNER_GOOGLE_SUBJECT,id);
  return {id,installation,auth:{Authorization:'Bearer '+token,'X-Slashview-Installation':installation}};
 }
 return {db,env,member};
}
async function call(env,path,input,auth={}){
 const result=await worker.fetch(new Request('https://example.test'+path,{method:input===undefined?'GET':'POST',headers:{'Content-Type':'application/json',...auth},body:input===undefined?undefined:JSON.stringify(input)}),env);
 assert.equal(result.headers.get('Cache-Control'),'no-store');
 return {status:result.status,body:await result.json()};
}
const png='data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jRZkAAAAASUVORK5CYII=';
const assign=accountId=>({accountId,hospitalId:'taluka-lakhi-ghulam-shah',doctorName:'Dr. Test Doctor',designation:'Medical Officer',pmdc:'TEST-ONLY',stampText:'Dr. Test Doctor\nMedical Officer\nTest hospital authorization',expectedRevision:0});

test('MLC is disabled by default and owner approval binds exactly one hospital to the signed-in doctor and installation',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test'),first=await member('first@example.test'),second=await member('second@example.test');
 assert.equal((await call(env,'/v1/mlc/profile')).status,401);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,first.auth)).body.code,'mlc_disabled');
 assert.equal((await call(env,'/v1/owner/mlc',undefined,first.auth)).status,403);
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(first.id),first.auth)).status,403);
 const list=await call(env,'/v1/owner/mlc',undefined,owner.auth);
 assert.equal(list.status,200);assert.equal(list.body.profiles.length,0);assert.equal(list.body.accounts.length,3);
 assert.ok(list.body.accounts.some(account=>account.id===owner.id));
 assert.equal(list.body.hospitals[0].templateId,'sindh-provisional-v1');
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(first.id),owner.auth)).status,200);
 const granted=await call(env,'/v1/mlc/profile',undefined,first.auth);
 assert.equal(granted.status,200);assert.equal(granted.body.profile.accountId,first.id);assert.equal(granted.body.installationId,first.installation);
 assert.equal(granted.body.profile.hospital.name,'Taluka Hospital Lakhi Ghulam Shah');
 assert.equal(granted.body.profile.hospital.templateVersion,1);assert.equal(granted.body.profile.revision,1);
 assert.equal(granted.body.profile.doctor.signaturePng,'');
 assert.equal(granted.body.expiresAt-granted.body.serverTime,7*86400*1000);
 assert.equal((await call(env,'/v1/mlc/profile?accountId='+first.id,undefined,second.auth)).status,400);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,second.auth)).body.code,'mlc_disabled');
 assert.equal((await call(env,'/v1/mlc/profile',undefined,{Authorization:first.auth.Authorization})).status,401);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,{...first.auth,'X-Slashview-Installation':second.installation})).status,401);
 assert.equal((await call(env,'/v1/mlc/profile',{hospitalId:'other'},first.auth)).status,405);
 assert.equal(db.prepare('SELECT COUNT(*) AS count FROM mlc_profiles WHERE account_id=?').get(first.id).count,1);
 assert.equal(db.prepare('SELECT action,revision FROM mlc_audit').get().action,'assign');
 db.close();
});

test('MLC owner changes use revision guards, clear signatures on hospital or identity changes, and suspend new grants',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test'),doctor=await member('doctor@example.test');
 const details=assign(doctor.id);
 assert.equal((await call(env,'/v1/owner/mlc/assign',{...details,signaturePng:png},owner.auth)).status,200);
 const granted=(await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body;
 assert.equal(granted.profile.doctor.signaturePng,png);
 const list=(await call(env,'/v1/owner/mlc',undefined,owner.auth)).body;
 assert.equal(list.profiles[0].signatureConfigured,true);assert.equal(list.profiles[0].doctor.signaturePng,undefined);
 assert.equal(JSON.stringify(list).includes(png),false);
 assert.equal((await call(env,'/v1/owner/mlc/assign',details,owner.auth)).status,409);
 assert.equal((await call(env,'/v1/owner/mlc/assign',{...details,expectedRevision:1},owner.auth)).status,200);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body.profile.doctor.signaturePng,png);
 const hospital={name:'Test Hospital',district:'Test District',heading:'CASUALTY MEDICAL OFFICER',phone:'',referencePrefix:'TEST/',templateId:'sindh-provisional-v1'};
 const created=await call(env,'/v1/owner/mlc/hospital',hospital,owner.auth);
 assert.equal(created.status,201);
 assert.equal((await call(env,'/v1/owner/mlc/hospital',hospital,owner.auth)).body.hospital.id,created.body.hospital.id);
 assert.equal((await call(env,'/v1/owner/mlc/assign',{...details,hospitalId:created.body.hospital.id,expectedRevision:2},owner.auth)).status,200);
 const changed=(await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body;
 assert.equal(changed.profile.hospital.name,'Test Hospital');assert.equal(changed.profile.doctor.signaturePng,'');
 assert.equal(changed.profile.revision,3);assert.equal(db.prepare('SELECT COUNT(*) AS count FROM mlc_profiles').get().count,1);
 assert.equal((await call(env,'/v1/owner/mlc/suspend',{accountId:doctor.id,expectedRevision:2},owner.auth)).status,409);
 assert.equal((await call(env,'/v1/owner/mlc/suspend',{accountId:doctor.id,expectedRevision:3},doctor.auth)).status,403);
 assert.equal((await call(env,'/v1/owner/mlc/suspend',{accountId:doctor.id,expectedRevision:3},owner.auth)).status,200);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body.code,'mlc_disabled');
 assert.deepEqual(db.prepare('SELECT action,revision FROM mlc_audit ORDER BY revision').all().map(row=>[row.action,row.revision]),[['assign',1],['assign',2],['assign',3],['suspend',4]]);
 assert.equal((await call(env,'/v1/owner/mlc',undefined,owner.auth)).body.profiles[0].enabled,false);
 db.close();
});

test('MLC authorizations require verified devices and owner identity and expire no later than membership',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test',{persistent:0}),doctor=await member('doctor@example.test',{trialUntil:new Date(Date.now()+3600_000).toISOString()});
 const bearerOnly={Authorization:owner.auth.Authorization};
 assert.equal((await call(env,'/v1/owner/mlc',undefined,bearerOnly)).status,403);
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(doctor.id),bearerOnly)).status,403);
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(doctor.id),owner.auth)).status,200);
 const grant=(await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body;
 assert.ok(grant.expiresAt-grant.serverTime<=3600_000);
 env.OWNER_GOOGLE_SUBJECT='wrong';
 assert.equal((await call(env,'/v1/owner/mlc',undefined,owner.auth)).status,403);
 assert.equal((await call(env,'/v1/owner/mlc/suspend',{accountId:doctor.id,expectedRevision:1},owner.auth)).status,403);
 env.OWNER_GOOGLE_SUBJECT='owner-test';env.REVIEW_ADMIN_ENABLED='false';
 assert.equal((await call(env,'/v1/owner/mlc',undefined,owner.auth)).status,403);
 db.prepare("UPDATE accounts SET trial_until='2000-01-01T00:00:00.000Z' WHERE id=?").run(doctor.id);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,doctor.auth)).body.membership,'expired');
 db.prepare("UPDATE accounts SET status='suspended' WHERE id=?").run(doctor.id);
 assert.equal((await call(env,'/v1/mlc/profile',undefined,doctor.auth)).status,401);
 db.close();
});

test('MLC validates profile fields and PNG bounds, never accepts patient records, and migration is additive',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test'),doctor=await member('doctor@example.test'),pending=await member('pending@example.test',{status:'pending'});
 for(const patch of [{doctorName:''},{pmdc:''},{stampText:''},{patientName:'Patient'},{expectedRevision:-1},{expectedRevision:1.5},{signaturePng:'data:image/svg+xml;base64,PHN2Zz4='},{signaturePng:'data:image/png;base64,AAAA'},{signaturePng:'x'.repeat(350001)},{hospitalId:'missing-hospital'}]){
  assert.equal((await call(env,'/v1/owner/mlc/assign',{...assign(doctor.id),...patch},owner.auth)).status,400,JSON.stringify(Object.keys(patch)));
 }
 const bytes=Buffer.from(png.slice(22),'base64');bytes.writeUInt32BE(99999,16);
 assert.equal((await call(env,'/v1/owner/mlc/assign',{...assign(doctor.id),signaturePng:'data:image/png;base64,'+bytes.toString('base64')},owner.auth)).status,400);
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(pending.id),owner.auth)).status,409);
 assert.equal((await call(env,'/v1/owner/mlc/hospital',{name:'Test Hospital',district:'Test',heading:'Heading',referencePrefix:'TEST/',templateId:'arbitrary-template'},owner.auth)).status,400);
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(doctor.id),owner.auth)).status,200);
 db.exec(readFileSync(new URL('migrations/0012_mlc_authorization.sql',root),'utf8'));
 assert.equal(db.prepare('SELECT COUNT(*) AS count FROM accounts').get().count,3);
 assert.equal(db.prepare('SELECT COUNT(*) AS count FROM mlc_profiles').get().count,1);
 assert.equal(db.prepare('PRAGMA integrity_check').get().integrity_check,'ok');
 assert.equal((await call(env,'/v1/owner/mlc?q=doctor',undefined,owner.auth)).body.accounts.length,1);
 db.close();
});

test('concurrent MLC approvals cannot overwrite one another or duplicate an audit revision',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test'),doctor=await member('doctor@example.test');
 const details=assign(doctor.id);
 const results=await Promise.all([
  call(env,'/v1/owner/mlc/assign',{...details,doctorName:'Dr. First Approval'},owner.auth),
  call(env,'/v1/owner/mlc/assign',{...details,doctorName:'Dr. Second Approval'},owner.auth)
 ]);
 assert.deepEqual(results.map(result=>result.status).sort(),[200,409]);
 assert.equal(db.prepare('SELECT COUNT(*) AS count FROM mlc_profiles').get().count,1);
 assert.equal(db.prepare('SELECT COUNT(*) AS count FROM mlc_audit').get().count,1);
 const expectedName=results[0].status===200?'Dr. First Approval':'Dr. Second Approval';
 const grant=await call(env,'/v1/mlc/profile',undefined,doctor.auth);
 assert.equal(grant.body.profile.revision,1);
 assert.equal(grant.body.profile.doctor.name,expectedName);
 const changes=await Promise.all([
  call(env,'/v1/owner/mlc/assign',{...details,expectedRevision:1},owner.auth),
  call(env,'/v1/owner/mlc/suspend',{accountId:doctor.id,expectedRevision:1},owner.auth)
 ]);
 assert.deepEqual(changes.map(result=>result.status).sort(),[200,409]);
 assert.deepEqual(db.prepare('SELECT revision FROM mlc_audit ORDER BY revision').all().map(row=>row.revision),[1,2]);
 db.close();
});

test('owner member pagination always includes each listed doctor’s existing profile',async()=>{
 const {db,env,member}=setup();const owner=await member('owner@example.test');
 const doctor=await member('target@example.test');
 assert.equal((await call(env,'/v1/owner/mlc/assign',assign(doctor.id),owner.auth)).status,200);
 db.prepare("UPDATE accounts SET created_at='2099-01-01T00:00:00.000Z' WHERE id=?").run(doctor.id);
 const profileRow=db.prepare('SELECT profile_json FROM mlc_profiles WHERE account_id=?').get(doctor.id);
 for(let i=0;i<105;i++){
  const id=i.toString(16).padStart(32,'0');
  db.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,status,email_verified_at,trial_until,terms_version,privacy_version,pricing_version,consent_at,created_at) VALUES (?,?,?,'hash','salt','approved','verified','2099-01-01T00:00:00.000Z','1','1','1','now',?)").run(id,'page'+i+'@example.test','Paging doctor '+i,'2026-01-'+String(1+i%28).padStart(2,'0')+'T00:00:00.000Z');
  const profile=JSON.parse(profileRow.profile_json);profile.accountId=id;
  db.prepare("INSERT INTO mlc_profiles(account_id,enabled,revision,profile_json,updated_by,updated_at,change_id) VALUES (?,1,1,?,?,'2099-01-01T00:00:00.000Z',?)").run(id,JSON.stringify(profile),owner.id,'change-'+i);
 }
 const page=(await call(env,'/v1/owner/mlc',undefined,owner.auth)).body;
 assert.equal(page.accounts.length,100);assert.equal(page.hasMoreAccounts,true);assert.equal(page.hasMoreProfiles,true);
 assert.ok(page.accounts.some(account=>account.id===doctor.id));
 assert.ok(page.profiles.some(profile=>profile.accountId===doctor.id),'The listed target must not be reported as unassigned');
 for(const account of page.accounts){
  const saved=db.prepare('SELECT account_id FROM mlc_profiles WHERE account_id=?').get(account.id);
  assert.equal(page.profiles.some(profile=>profile.accountId===account.id),!!saved);
 }
 const search=(await call(env,'/v1/owner/mlc?q=target%40example.test',undefined,owner.auth)).body;
 assert.equal(search.accounts.length,1);assert.equal(search.profiles[0].accountId,doctor.id);
 assert.equal(search.hasMoreAccounts,false);assert.equal(search.hasMoreProfiles,false);
 db.close();
});
