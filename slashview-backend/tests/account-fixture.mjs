import assert from 'node:assert/strict';
import {DatabaseSync} from 'node:sqlite';
import {readFileSync,readdirSync} from 'node:fs';
export const root=new URL('../',import.meta.url);
export const {default:worker}=await import('data:text/javascript;base64,'+Buffer.from(readFileSync(new URL('dashboard-worker.js',root),'utf8')).toString('base64'));
const hash=async value=>Buffer.from(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(value))).toString('hex');
export function setup(){
 const db=new DatabaseSync(':memory:');db.exec('PRAGMA foreign_keys=ON');
 db.exec(readFileSync(new URL('schema.sql',root),'utf8'));
 for(const file of readdirSync(new URL('migrations/',root)).sort())db.exec(readFileSync(new URL('migrations/'+file,root),'utf8'));
 function prepare(sql){let params=[];const statement={bind(...values){params=values;return statement},first(){return db.prepare(sql).get(...params)||null},all(){return {results:db.prepare(sql).all(...params)}},run(){const result=db.prepare(sql).run(...params);return {meta:{changes:Number(result.changes)}}}};return statement;}
 const env={DB:{prepare,async batch(statements){db.exec('BEGIN');try{const result=statements.map(statement=>statement.run());db.exec('COMMIT');return result}catch(error){db.exec('ROLLBACK');throw error}}},AUTH_ENABLED:'true',REVIEW_ADMIN_ENABLED:'true',ACCESS_OWNER_EMAIL:'owner@example.test',OWNER_GOOGLE_SUBJECT:'owner-test'};
 async function member(email,{google=false,persistent=1,trialUntil='2099-01-01T00:00:00.000Z',status='approved'}={}){
  const id=crypto.randomUUID().replaceAll('-',''),token=crypto.randomUUID().replaceAll('-','').repeat(2),installation=crypto.randomUUID().replaceAll('-','').repeat(2),deviceHash=await hash(installation);
  db.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,status,email_verified_at,trial_until,terms_version,privacy_version,pricing_version,consent_at) VALUES (?,?,?,'hash','salt',?,'verified',?,'1','1','1','now')").run(id,email,email,status,trialUntil);
  db.prepare("INSERT INTO devices(account_id,device_hash,created_at) VALUES (?,?,'now')").run(id,deviceHash);
  db.prepare("INSERT INTO sessions(token_hash,account_id,expires_at,device_hash,persistent) VALUES (?,?,?,?,?)").run(await hash(token),id,Math.floor(Date.now()/1000)+3600,deviceHash,persistent);
  if(email===env.ACCESS_OWNER_EMAIL)db.prepare('INSERT INTO google_identities(subject,account_id) VALUES (?,?)').run(env.OWNER_GOOGLE_SUBJECT,id);
  else if(google)db.prepare('INSERT INTO google_identities(subject,account_id) VALUES (?,?)').run('test-'+id,id);
  return {id,installation,auth:{'X-Slashview-Treatment':'1',Authorization:'Bearer '+token,'X-Slashview-Installation':installation}};
 }
 return {db,env,member};
}
export async function call(env,path,input,auth={}){
 const result=await worker.fetch(new Request('https://example.test'+path,{method:input===undefined?'GET':'POST',headers:{'Content-Type':'application/json',...auth},body:input===undefined?undefined:JSON.stringify(input)}),env);
 assert.equal(result.headers.get('Cache-Control'),'no-store');
 return {status:result.status,body:await result.json()};
}
