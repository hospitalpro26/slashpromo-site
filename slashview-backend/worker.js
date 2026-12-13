import {shortCases} from "./short-cases.js";
import {longCases} from "./long-cases.js";
import {oxfordClinical} from "./oxford-clinical.js";
import {accessOwner} from "./access-owner.js";
import {verifyGoogle} from "./google-identity.js";
import {scrypt} from "node:crypto";
const encoder = new TextEncoder();
const hex = bytes => Array.from(new Uint8Array(bytes), b => b.toString(16).padStart(2,"0")).join("");
const random = n => hex(crypto.getRandomValues(new Uint8Array(n)));
const digest = async s => hex(await crypto.subtle.digest("SHA-256", encoder.encode(s)));
async function passwordHash(password,salt) {
 const derived=await new Promise((resolve,reject)=>scrypt(password,salt,32,{N:32768,r:8,p:3,maxmem:64*1024*1024},(error,key)=>error?reject(error):resolve(key)));
 return "scrypt-v1$"+hex(derived);
}
async function matchesPassword(password,account) {
 if(!account || account.password_hash.startsWith("scrypt-v1$") || account.google_identity){
  const hash=await passwordHash(password,account?.salt||"0".repeat(64));
  if(!account || !account.password_hash.startsWith("scrypt-v1$"))return false;
  return equal(hash,account.password_hash);
 }
 const salt=account.salt;
 const key=await crypto.subtle.importKey("raw",encoder.encode(password),"PBKDF2",false,["deriveBits"]);
 return equal(hex(await crypto.subtle.deriveBits({name:"PBKDF2",hash:"SHA-256",salt:encoder.encode(salt),iterations:600000},key,256)),account.password_hash);
}
function equal(a,b) { if(a.length!==b.length)return false;let d=0;for(let i=0;i<a.length;i++)d|=a.charCodeAt(i)^b.charCodeAt(i);return d===0; }
const json=(body,status=200)=>Response.json(body,{status,headers:{"Cache-Control":"no-store","X-Content-Type-Options":"nosniff"}});
async function limited(db,key,max,window) {
 const now=Math.floor(Date.now()/1000),bucket=await digest(key+":"+Math.floor(now/window));
 const row=await db.prepare("INSERT INTO rate_limits(bucket,hits,expires_at) VALUES (?,1,?) ON CONFLICT(bucket) DO UPDATE SET hits=hits+1 RETURNING hits").bind(bucket,now+window).first();
 return row.hits>max;
}
function entitlement(account, now=Date.now()) {
 if(account.owner_lifetime===1)return "owner";
 const active = value => typeof value === "string" && Number.isFinite(Date.parse(value)) && Date.parse(value)>now;
 return active(account.paid_until) ? "paid" : active(account.trial_until) ? "trial" : "expired";
}
async function ownerMembership(env,account){
 const owner=String(env.ACCESS_OWNER_EMAIL||"").trim().toLowerCase();
 if(!owner||!account?.email_verified_at||String(account.email||"").toLowerCase()!==owner)return account;
 const identity=await env.DB.prepare("SELECT subject FROM google_identities WHERE account_id=?").bind(account.id).first();
 if(identity&&env.OWNER_GOOGLE_SUBJECT&&identity.subject===env.OWNER_GOOGLE_SUBJECT)return {...account,owner_lifetime:1};
 return account;
}
async function createSession(env,account,deviceId,installation){
 if(typeof deviceId!=="string"||!/^[a-f0-9]{64}$/.test(deviceId))return json({error:"Installation identifier required"},400);
 const device=await digest(deviceId), token=random(32), hash=await digest(token), expires=Math.floor(Date.now()/1000)+86400;
 const persistent=installation===deviceId?1:0, loginAt=new Date().toISOString();
 const results=await env.DB.batch([
  env.DB.prepare("INSERT INTO devices(account_id,device_hash,created_at) SELECT ?,?,? WHERE EXISTS(SELECT 1 FROM accounts WHERE id=? AND status='approved') AND ((SELECT COUNT(*) FROM devices WHERE account_id=?)<2 OR EXISTS(SELECT 1 FROM devices WHERE account_id=? AND device_hash=?)) ON CONFLICT(account_id,device_hash) DO NOTHING").bind(account.id,device,new Date().toISOString(),account.id,account.id,account.id,device),
  env.DB.prepare("DELETE FROM sessions WHERE account_id=? AND device_hash=?").bind(account.id,device),
  env.DB.prepare("INSERT INTO sessions(token_hash,account_id,expires_at,device_hash,persistent) SELECT ?,?,?,?,? WHERE EXISTS(SELECT 1 FROM devices WHERE account_id=? AND device_hash=?) AND EXISTS(SELECT 1 FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1)").bind(hash,account.id,expires,device,persistent,account.id,device,account.id)
 ]);
 if(results[2].meta.changes!==1)return json({error:"Device limit reached or account unavailable"},403);
 // Optional reporting must never make a successful login fail.
 try {
  await env.DB.prepare("UPDATE insights_preferences SET last_login=max(coalesce(last_login,''),?) WHERE account_id=? AND enabled_at<=? AND mode IN ('basic','study')").bind(loginAt,account.id,loginAt).run();
 } catch { /* Preserve the session if reporting is temporarily unavailable. */ }
 return json({token,expires_at:persistent?null:expires});
}
async function readJson(req,max=4096){
 if(!req.headers.get("Content-Type")?.startsWith("application/json"))return null;
 const reader=req.body?.getReader();if(!reader)return null;
 let size=0, chunks=[];try{while(true){const {done,value}=await reader.read();if(done)break;size+=value.byteLength;if(size>max){await reader.cancel();return null}chunks.push(value)}}finally{reader.releaseLock()}
 const bytes=new Uint8Array(size);let offset=0;for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length}
 try{return JSON.parse(new TextDecoder().decode(bytes))}catch{return null}
}
const registrationPreference="COALESCE((SELECT email_enabled FROM registration_policy WHERE id=1),?)";
async function registrationPolicy(env){
 const row=await env.DB.prepare("SELECT "+registrationPreference+" AS enabled").bind(env.REGISTRATION_ENABLED==="true"?1:0).first();
 return {emailEnabled:row.enabled===1,
  googleEnabled:env.GOOGLE_ENABLED==="true" && env.GOOGLE_REGISTRATION_ENABLED==="true" && Boolean(env.GOOGLE_CLIENT_ID)};
}
function registrationClosed(policy){
 return json({code:"email_registration_unavailable",error:policy.googleEnabled?"Email registration is unavailable. Continue with Google.":"Email registration is unavailable."},403);
}
async function sendCode(env,email,code,purpose){
 // Optional service binding to a separately provisioned transactional mail Worker.
 if(!env.MAILER)throw Error("Mail delivery unavailable");
 const response=await env.MAILER.fetch("https://mailer.internal/send",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify({email,code,purpose})});
 if(!response.ok)throw Error("Mail delivery unavailable");
}
async function issueCode(env,account,purpose){
 const code=random(32), hash=await digest(code), expires=Math.floor(Date.now()/1000)+1800;
 await env.DB.prepare("INSERT INTO account_tokens(account_id,purpose,token_hash,expires_at) VALUES (?,?,?,?) ON CONFLICT(account_id,purpose) DO UPDATE SET token_hash=excluded.token_hash,expires_at=excluded.expires_at").bind(account.id,purpose,hash,expires).run();
 try{await sendCode(env,account.email,code,purpose)}catch(e){await env.DB.prepare("DELETE FROM account_tokens WHERE token_hash=?").bind(hash).run();throw e}
}
const messageSubjects = new Set(["Complaint", "Suggestion", "Feedback", "Renewal", "Other"]);
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

function notificationTitle(input) {
 if (!Object.hasOwn(input,"notificationTitle")) return null;
 if (typeof input.notificationTitle !== "string") return undefined;
 const title = input.notificationTitle.trim();
 return title.length >= 1 && title.length <= 80 ? title : undefined;
}

async function messageCentre(req, env, account, owner, route) {
 const db = env.DB;
 const author = owner ? "admin" : "member";
 const incoming = owner ? "member" : "admin";
 if (route === "/broadcast" && req.method === "POST") {
  if (!owner) return json({error:"Forbidden"},403);
  const input = await readJson(req,14000);
  const body = typeof input?.body === "string" ? input.body.trim() : "";
  if (input?.confirmed !== true || !uuid.test(input.id || "") || !messageSubjects.has(input.subject) || !body || body.length > 2000) {
   return json({error:"Choose a subject, enter a message and confirm the broadcast"},400);
  }
  const title = notificationTitle(input);
  if (title === undefined) return json({error:"Enter a notification title of 1–80 characters"},400);
  if (await limited(db,"broadcast:"+account.id,5,3600)) return json({error:"Broadcast limit reached. Try again later."},429);
  const now = new Date().toISOString();
  const open = "SELECT id FROM message_broadcasts WHERE id=? AND owner_id=? AND recipient_count IS NULL";
  const recipients = "SELECT thread_id,account_id FROM message_broadcast_targets WHERE broadcast_id IN ("+open+")";
  await db.batch([
   db.prepare("INSERT INTO message_broadcasts(id,owner_id,subject,body,notification_title) VALUES (?,?,?,?,?) ON CONFLICT(id) DO NOTHING").bind(input.id,account.id,input.subject,body,title),
   db.prepare(`INSERT INTO message_broadcast_targets(broadcast_id,account_id,thread_id)
    SELECT b.id,a.id,lower(hex(randomblob(4))||'-'||hex(randomblob(2))||'-'||hex(randomblob(2))||'-'||hex(randomblob(2))||'-'||hex(randomblob(6)))
    FROM membership_accounts a CROSS JOIN (${open}) b WHERE a.id<>? AND a.status='approved' AND a.eligible_for_approval=1`).bind(input.id,account.id,account.id),
   db.prepare(`INSERT INTO message_threads(id,account_id,subject,created_at,notification_title) SELECT thread_id,account_id,?,?,? FROM (${recipients})`).bind(input.subject,now,title,input.id,account.id),
   db.prepare(`INSERT INTO messages(id,thread_id,author,body,created_at) SELECT thread_id,thread_id,'admin',?,? FROM (${recipients})`).bind(body,now,input.id,account.id),
   db.prepare("UPDATE message_broadcasts SET recipient_count=(SELECT count(*) FROM message_broadcast_targets WHERE broadcast_id=?) WHERE id=? AND owner_id=? AND recipient_count IS NULL").bind(input.id,input.id,account.id)
  ]);
  const saved = await db.prepare("SELECT recipient_count FROM message_broadcasts WHERE id=? AND owner_id=? AND subject=? AND body=? AND notification_title IS ?").bind(input.id,account.id,input.subject,body,title).first();
  return saved ? json({recipient_count:saved.recipient_count},201) : json({error:"Could not send the broadcast"},409);
 }
 if (route === "/members" && req.method === "GET") {
  if (!owner) return json({error:"Forbidden"},403);
  const q = (new URL(req.url).searchParams.get("q") || "").trim();
  if (q.length < 2 || q.length > 100) return json({error:"Enter 2–100 characters to find a member"},400);
  const {results} = await db.prepare("SELECT id,name,email FROM membership_accounts WHERE status='approved' AND eligible_for_approval=1 AND id<>? AND (instr(lower(name),lower(?))>0 OR instr(lower(email),lower(?))>0) ORDER BY name,id LIMIT 20").bind(account.id,q,q).all();
  return json({members:results});
 }
 if (route === "" && req.method === "GET") {
  const params = new URL(req.url).searchParams;
  const before = Number(params.get("before") || Number.MAX_SAFE_INTEGER);
  const sent = params.get("sent") === "1";
  const notifications = params.get("notifications") === "1";
  if (!Number.isSafeInteger(before) || before < 1) return json({error:"Invalid cursor"},400);
  const {results} = await db.prepare(`SELECT t.id,t.subject,t.notification_title,${owner ? "a.name AS member_name," : ""}
    max(m.sequence) AS latest,max(m.created_at) AS updated_at,
    sum(CASE WHEN m.author=? AND m.read_at IS NULL THEN 1 ELSE 0 END) AS unread
    FROM message_threads t JOIN membership_accounts a ON a.id=t.account_id JOIN messages m ON m.thread_id=t.id
    WHERE (?=1 OR t.account_id=?) AND (?=0 OR t.notification_title IS NOT NULL) GROUP BY t.id HAVING max(m.sequence)<? AND (?=0 OR sum(m.author=?)>0) ORDER BY latest DESC LIMIT 31`)
    .bind(incoming,owner?1:0,account.id,notifications?1:0,before,sent?1:0,author).all();
  return json({threads:results.slice(0,30),next:results.length>30?results[29].latest:null,owner,notificationsSupported:true});
 }
 const thread = route.slice(1);
 if (uuid.test(thread)) {
  const record = await db.prepare("SELECT id,subject,notification_title FROM message_threads WHERE id=? AND (?=1 OR account_id=?)").bind(thread,owner?1:0,account.id).first();
  if (!record) return json({error:"Conversation not found"},404);
  if (req.method === "GET") {
   const before = Number(new URL(req.url).searchParams.get("before") || Number.MAX_SAFE_INTEGER);
   if (!Number.isSafeInteger(before) || before < 1) return json({error:"Invalid cursor"},400);
   const {results} = await db.prepare("SELECT sequence,author,body,created_at FROM messages WHERE thread_id=? AND sequence<? ORDER BY sequence DESC LIMIT 16").bind(thread,before).all();
   const messages = results.slice(0,15);
   return json({thread:record,messages:messages.reverse(),next:results.length>15?messages[0].sequence:null});
  }
 }
 if (req.method !== "POST" || (route !== "" && !uuid.test(thread))) return json({error:"Not found"},404);
 const input = await readJson(req,14000);
 if (uuid.test(thread) && Number.isSafeInteger(input?.readThrough) && input.readThrough > 0) {
  await db.prepare("UPDATE messages SET read_at=? WHERE thread_id=? AND author=? AND sequence<=? AND read_at IS NULL").bind(new Date().toISOString(),thread,incoming,input.readThrough).run();
  return json({message:"Marked as read"});
 }
 const body = typeof input?.body === "string" ? input.body.trim() : "";
 if (!body || body.length > 2000 || typeof input?.id !== "string" || !uuid.test(input.id)) return json({error:"Enter a message of 1–2,000 characters"},400);
 if (await limited(db,"messages:"+account.id,owner?60:15,600)) return json({error:"Too many messages. Try again in a few minutes."},429);
 const now = new Date().toISOString();
 if (route === "") {
  if (!messageSubjects.has(input.subject)) return json({error:"Choose a subject"},400);
  const title = notificationTitle(input);
  if (title !== null && !owner) return json({error:"Forbidden"},403);
  if (title === undefined) return json({error:"Enter a notification title of 1–80 characters"},400);
  const recipient = owner ? input.recipient : account.id;
  if (typeof recipient !== "string" || !/^[0-9a-f]{32}$/.test(recipient) || (owner && recipient === account.id)) return json({error:"Choose a member"},400);
  await db.batch([
   db.prepare("INSERT INTO message_threads (id,account_id,subject,created_at,notification_title) SELECT ?,id,?,?,? FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1 ON CONFLICT(id) DO NOTHING").bind(input.id,input.subject,now,title,recipient),
   db.prepare("INSERT INTO messages (id,thread_id,author,body,created_at) SELECT ?,id,?,?,? FROM message_threads WHERE id=? AND account_id=? AND subject=? AND notification_title IS ? AND NOT EXISTS(SELECT 1 FROM messages WHERE thread_id=?) ON CONFLICT(id) DO NOTHING").bind(input.id,author,body,now,input.id,recipient,input.subject,title,input.id)
  ]);
  const saved = await db.prepare("SELECT m.id FROM messages m JOIN message_threads t ON t.id=m.thread_id WHERE m.id=? AND m.thread_id=? AND m.author=? AND m.body=? AND t.account_id=? AND t.subject=? AND t.notification_title IS ?").bind(input.id,input.id,author,body,recipient,input.subject,title).first();
  return saved ? json({id:saved.id},201) : json({error:"Could not start the conversation"},409);
 }
 await db.prepare("INSERT INTO messages (id,thread_id,author,body,created_at) VALUES (?,?,?,?,?) ON CONFLICT(id) DO NOTHING").bind(input.id,thread,author,body,now).run();
 const saved = await db.prepare("SELECT id FROM messages WHERE id=? AND thread_id=? AND author=? AND body=?").bind(input.id,thread,author,body).first();
 return saved ? json({id:thread},201) : json({error:"Could not send the reply"},409);
}

// MLC stores authorization only; patient details and issued documents stay on the device.
const mlcTemplate = "sindh-provisional-v1";
const mlcOfflineMs = 7 * 24 * 60 * 60 * 1000;
const mlcAccountId = /^[a-f0-9]{32}$/;
const mlcHospitalId = /^[a-z0-9-]{3,80}$/;
function mlcText(value,max,{optional=false,multiline=false}={}) {
 if(typeof value!=="string")return optional && value==null ? "" : null;
 const result=value.trim();
 if((!optional&&!result)||result.length>max||/[\u0000-\u0008\u000b-\u001f\u007f]/.test(result)||(!multiline&&/[\r\n\t]/.test(result)))return null;
 return result;
}
function mlcKeys(input,allowed) {
 return input && typeof input==="object" && !Array.isArray(input) && Object.keys(input).every(key=>allowed.includes(key));
}
function mlcPng(value) {
 if(value==="")return "";
 if(typeof value!=="string"||value.length>350000||!/^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(value))return null;
 try{
  const raw=atob(value.slice(22));
  if(raw.length<45||raw.length>262144||Array.from(raw.slice(0,8),c=>c.charCodeAt(0)).join(",")!=="137,80,78,71,13,10,26,10"||raw.slice(12,16)!=="IHDR")return null;
  const bytes=Uint8Array.from(raw.slice(0,33),c=>c.charCodeAt(0)),view=new DataView(bytes.buffer);
  const width=view.getUint32(16),height=view.getUint32(20);
  if(view.getUint32(8)!==13||width<1||height<1||width>2048||height>1024||width*height>2097152)return null;
  // PNG's fixed signature and bounded IHDR prevent accepting SVG or unbounded bitmaps.
  return value;
 }catch{return null;}
}
function mlcHospital(row) {
 return {id:row.id,name:row.name,district:row.district,heading:row.heading,phone:row.phone,templateId:row.template_id,templateVersion:1,referencePrefix:row.reference_prefix};
}
async function mlcProfile(req,env,account,membership,installation) {
 if(req.method!=="GET")return json({error:"Method not allowed"},405);
 if(new URL(req.url).search)return json({error:"MLC profiles are restricted to the signed-in account"},400);
 if(await limited(env.DB,"mlc-profile:"+account.id,60,600))return json({error:"Too many authorization refreshes. Try again later."},429);
 const row=await env.DB.prepare("SELECT enabled,revision,profile_json FROM mlc_profiles WHERE account_id=?").bind(account.id).first();
 if(!row||row.enabled!==1)return json({error:"MLC access requires an active Owner-approved hospital profile",code:"mlc_disabled"},403);
 const profile=JSON.parse(row.profile_json);
 if(profile.accountId!==account.id||profile.hospital?.templateId!==mlcTemplate)return json({error:"MLC profile unavailable"},503);
 const serverTime=Date.now();
 const entitlementEnd=membership==="owner"?serverTime+mlcOfflineMs:Math.max(Date.parse(account.trial_until)||0,Date.parse(account.paid_until)||0);
 const expiresAt=Math.min(serverTime+mlcOfflineMs,entitlementEnd);
 if(expiresAt<=serverTime)return json({error:"Membership expired",membership:"expired"},403);
 return json({enabled:true,profile:{...profile,revision:row.revision},serverTime,expiresAt,installationId:installation});
}
async function mlcOwner(req,env,account,path) {
 const db=env.DB;
 if(path==="/v1/owner/mlc"&&req.method==="GET") {
  const q=(new URL(req.url).searchParams.get("q")||"").trim();
  if(q.length>100)return json({error:"Search must be 100 characters or fewer"},400);
  const hospitals=await db.prepare("SELECT * FROM mlc_hospitals ORDER BY name,id LIMIT 201").all();
  const accounts=await db.prepare("SELECT id,name,email,status,email_verified_at IS NOT NULL AS verified FROM membership_accounts WHERE status='approved' AND eligible_for_approval=1 AND (?='' OR instr(lower(name),lower(?))>0 OR instr(lower(email),lower(?))>0) ORDER BY created_at DESC,id LIMIT 101").bind(q,q,q).all();
  // Match profiles to the exact account page; an omitted older row must never look unassigned.
  const rows=await db.prepare("SELECT p.account_id,p.enabled,p.revision,json_remove(p.profile_json,'$.doctor.signaturePng') AS profile_json,(COALESCE(json_extract(p.profile_json,'$.doctor.signaturePng'),'')<>'') AS signature_configured,p.updated_at,a.name,a.email FROM mlc_profiles p JOIN membership_accounts a ON a.id=p.account_id WHERE a.id IN (SELECT id FROM membership_accounts WHERE status='approved' AND eligible_for_approval=1 AND (?='' OR instr(lower(name),lower(?))>0 OR instr(lower(email),lower(?))>0) ORDER BY created_at DESC,id LIMIT 100) ORDER BY p.updated_at DESC,p.account_id").bind(q,q,q).all();
  const profileCount=await db.prepare("SELECT COUNT(*) AS count FROM mlc_profiles p JOIN membership_accounts a ON a.id=p.account_id WHERE a.status='approved' AND a.eligible_for_approval=1 AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)").bind(q,q,q).first();
  const profiles=rows.results.slice(0,100).map(row=>{
   const profile=JSON.parse(row.profile_json);const doctor=profile.doctor;
   return {accountId:row.account_id,name:row.name,email:row.email,enabled:row.enabled===1,revision:row.revision,doctor,hospital:profile.hospital,signatureConfigured:row.signature_configured===1,updatedAt:row.updated_at};
  });
  return json({hospitals:hospitals.results.slice(0,200).map(mlcHospital),accounts:accounts.results.slice(0,100),profiles,hasMoreAccounts:accounts.results.length>100,hasMoreProfiles:profileCount.count>rows.results.length,hasMoreHospitals:hospitals.results.length>200,templates:[{id:mlcTemplate,version:1,name:"Sindh provisional medicolegal certificate"}],offlineDays:7});
 }
 if(req.method!=="POST")return json({error:"Method not allowed"},405);
 if(await limited(db,"mlc-owner:"+account.id,60,600))return json({error:"Too many changes. Try again later."},429);
 if(path==="/v1/owner/mlc/hospital") {
  const input=await readJson(req,4096);
  if(!mlcKeys(input,["name","district","heading","phone","referencePrefix","templateId"]))return json({error:"Invalid hospital details"},400);
  const name=mlcText(input.name,160),district=mlcText(input.district,100),heading=mlcText(input.heading,160),phone=mlcText(input.phone,40,{optional:true}),prefix=mlcText(input.referencePrefix,40);
  if([name,district,heading,phone,prefix].includes(null)||input.templateId!==mlcTemplate)return json({error:"Enter hospital details and select a supported proforma"},400);
  const existing=await db.prepare("SELECT * FROM mlc_hospitals WHERE name=? COLLATE NOCASE AND district=? COLLATE NOCASE AND template_id=?").bind(name,district,mlcTemplate).first();
  if(existing)return json({hospital:mlcHospital(existing),message:"Hospital already available"});
  const id="mlc-hospital-"+random(12),now=new Date().toISOString();
  const row={id,name,district,heading,phone,template_id:mlcTemplate,reference_prefix:prefix};
  await db.prepare("INSERT INTO mlc_hospitals(id,name,district,heading,phone,template_id,reference_prefix,created_by,created_at) VALUES (?,?,?,?,?,?,?,?,?)").bind(id,name,district,heading,phone,mlcTemplate,prefix,account.id,now).run();
  return json({hospital:mlcHospital(row),message:"Hospital proforma added"},201);
 }
 if(!["/v1/owner/mlc/assign","/v1/owner/mlc/suspend"].includes(path))return json({error:"Not found"},404);
 const assign=path.endsWith("/assign");
 const input=await readJson(req,360000);
 const fields=assign?["accountId","hospitalId","doctorName","designation","pmdc","stampText","signaturePng","expectedRevision"]:["accountId","expectedRevision"];
 if(!mlcKeys(input,fields)||!mlcAccountId.test(input.accountId||"")||!Number.isSafeInteger(input.expectedRevision)||input.expectedRevision<0)return json({error:"Select an account and refresh its current MLC revision"},400);
 const previous=await db.prepare("SELECT enabled,revision,profile_json FROM mlc_profiles WHERE account_id=?").bind(input.accountId).first();
 if((previous?.revision||0)!==input.expectedRevision)return json({error:"MLC profile changed. Refresh before saving.",code:"revision_conflict"},409);
 if(!assign&&!previous)return json({error:"No MLC profile to suspend"},404);
 const revision=input.expectedRevision+1,now=new Date().toISOString(),changeId=random(16);
 if(!assign) {
  const result=await db.batch([
   db.prepare("UPDATE mlc_profiles SET enabled=0,revision=?,updated_by=?,updated_at=?,change_id=? WHERE account_id=? AND revision=?").bind(revision,account.id,now,changeId,input.accountId,input.expectedRevision),
   db.prepare("INSERT INTO mlc_audit(id,account_id,owner_id,action,revision,created_at) SELECT ?,account_id,?,'suspend',revision,? FROM mlc_profiles WHERE account_id=? AND change_id=?").bind(changeId,account.id,now,input.accountId,changeId)
  ]);
  return result[0].meta.changes===1?json({enabled:false,revision,message:"MLC access suspended. Offline authorizations expire within seven days."}):json({error:"MLC profile changed. Refresh before saving.",code:"revision_conflict"},409);
 }
 const target=await db.prepare("SELECT id,name FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1").bind(input.accountId).first();
 if(!target)return json({error:"Choose an approved, verified account"},409);
 const doctorName=mlcText(input.doctorName,160),designation=mlcText(input.designation,160),pmdc=mlcText(input.pmdc,80),stampText=mlcText(input.stampText,500,{multiline:true});
 if([doctorName,designation,pmdc,stampText].includes(null)||!mlcHospitalId.test(input.hospitalId||""))return json({error:"Enter the doctor's name, designation, registration and authorized stamp"},400);
 const hospitalRow=await db.prepare("SELECT * FROM mlc_hospitals WHERE id=?").bind(input.hospitalId).first();
 if(!hospitalRow||hospitalRow.template_id!==mlcTemplate)return json({error:"Select an approved hospital proforma"},400);
 const oldProfile=previous?JSON.parse(previous.profile_json):null;
 const sameIdentity=oldProfile?.hospital?.id===input.hospitalId&&oldProfile?.doctor?.name===doctorName&&oldProfile?.doctor?.pmdc===pmdc;
 const signaturePng=Object.hasOwn(input,"signaturePng")?mlcPng(input.signaturePng):(sameIdentity?oldProfile.doctor.signaturePng:"");
 if(signaturePng===null)return json({error:"Signature must be a PNG image no larger than 256 KB and 2048 × 1024 pixels"},400);
 const profile={accountId:input.accountId,revision,doctor:{name:doctorName,designation,pmdc,stampText,signaturePng},hospital:mlcHospital(hospitalRow)};
 const profileJson=JSON.stringify(profile);
 const mutation=previous?db.prepare("UPDATE mlc_profiles SET enabled=1,revision=?,profile_json=?,updated_by=?,updated_at=?,change_id=? WHERE account_id=? AND revision=? AND EXISTS(SELECT 1 FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1)").bind(revision,profileJson,account.id,now,changeId,input.accountId,input.expectedRevision,input.accountId):db.prepare("INSERT INTO mlc_profiles(account_id,enabled,revision,profile_json,updated_by,updated_at,change_id) SELECT ?,1,?,?,?,?,? WHERE EXISTS(SELECT 1 FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1) ON CONFLICT(account_id) DO NOTHING").bind(input.accountId,revision,profileJson,account.id,now,changeId,input.accountId);
 const result=await db.batch([
  mutation,
  db.prepare("INSERT INTO mlc_audit(id,account_id,owner_id,action,revision,created_at) SELECT ?,account_id,?,'assign',revision,? FROM mlc_profiles WHERE account_id=? AND change_id=?").bind(changeId,account.id,now,input.accountId,changeId)
 ]);
 return result[0].meta.changes===1?json({enabled:true,revision,signatureConfigured:!!signaturePng,message:"Hospital and proforma locked to this doctor"}):json({error:"MLC profile changed or account unavailable. Refresh before saving.",code:"revision_conflict"},409);
}

async function approveAccount(req,env) {
 const input=await readJson(req,1024);
 if(typeof input?.id!=="string"||!/^[a-f0-9]{32}$/.test(input.id))return json({error:"Invalid account"},400);
 const now=new Date(), end=new Date(now);const day=end.getUTCDate();end.setUTCDate(1);end.setUTCMonth(end.getUTCMonth()+3);const last=new Date(Date.UTC(end.getUTCFullYear(),end.getUTCMonth()+1,0)).getUTCDate();end.setUTCDate(Math.min(day,last));
 const result=await env.DB.prepare("UPDATE accounts SET status='approved',approved_at=?,trial_until=? WHERE id=? AND status='pending' AND id IN (SELECT id FROM membership_accounts WHERE eligible_for_approval=1)").bind(now.toISOString(),end.toISOString(),input.id).run();
 return result.meta.changes===1?json({message:"Approved",trial_until:end.toISOString()}):json({error:"Account not pending or email not verified"},409);
}

async function resetDevices(req,env,operatorId) {
 const input=await readJson(req,1024);if(typeof input?.id!=="string"||!/^[a-f0-9]{32}$/.test(input.id))return json({error:"Invalid account"},400);
 if(input.id===operatorId)return json({error:"Choose another account"},400);
 await env.DB.batch([env.DB.prepare("DELETE FROM sessions WHERE account_id=?").bind(input.id),env.DB.prepare("DELETE FROM devices WHERE account_id=?").bind(input.id)]);
 return json({message:"Device authorizations reset"});
}

async function smartMonitorPolicy(db) {
 const row=await db.prepare("SELECT enabled,lab_enabled FROM smart_monitor_policy WHERE id=1").first();
 return {enabled:row?.enabled===1,labEnabled:row?.lab_enabled===1};
}
// Slashview only. Store account-scoped deltas for the current sharing revision.
// Timestamps are UTC. Calendar windows use Pakistan time (UTC+05:00).
const insightsDayMs = 86400000;
const insightsDay = ms => new Date(ms+5*3600000).toISOString().slice(0,10);
const insightsSections = new Set([
 "app","mrcp","cmdt","toacs","tips","short","long","davidson","oxford","tb","hepatology",
 "criteria","drugs","reader","exam","mrcp-haem","mrcp-emerg","mrcp-neph","mrcp-pulm","mrcp-endo",
 "mrcp-gastro","mrcp-hep","mrcp-neuro","mrcp-cardio","mrcp-rheum"
]);
const insightsCounters = ["seconds","opens","attempts","correct","completed","downloads","failures"];
function insightsKeys(object,keys) {
 return object && typeof object==="object" && !Array.isArray(object) &&
  Object.keys(object).length===keys.length && keys.every(k=>Object.hasOwn(object,k));
}
function insightsPreference(id,row) {
 return {accountId:id,mode:row?.mode||"off",revision:row?.revision||0};
}
async function readInsights(db,id) {
 return db.prepare("SELECT mode,revision,enabled_at FROM insights_preferences WHERE account_id=?").bind(id).first();
}
const insightsCleaned=new WeakMap();
async function clearOldInsights(db) {
 const first=insightsDay(Date.now()-89*insightsDayMs);
 const since=first+"T00:00:00.000+05:00";
 const cutoff=new Date(since).toISOString();
 await db.batch([
  db.prepare("DELETE FROM insights_daily WHERE day<?").bind(first),
  db.prepare("DELETE FROM insights_receipts WHERE day<?").bind(first),
  db.prepare("UPDATE insights_preferences SET last_login=NULL WHERE last_login<?").bind(cutoff),
  db.prepare("UPDATE insights_preferences SET last_active=NULL WHERE last_active<?").bind(cutoff),
  db.prepare("UPDATE insights_preferences SET last_sync=NULL, version=NULL WHERE last_sync<?").bind(cutoff)
 ]);
 insightsCleaned.set(db,first);
}
async function insightsConsent(db,id,mode,revision) {
 const enabled = mode==="off" ? null : new Date().toISOString();
 // Only the first revision may create a preference. Wipe counters and receipts when
 // changing scopes, without ever wiping a newer revision on stale-device retries.
 const statement = revision===0
  ? db.prepare("INSERT INTO insights_preferences(account_id,mode,revision,enabled_at) VALUES (?,?,1,?) ON CONFLICT(account_id) DO NOTHING").bind(id,mode,enabled)
  : db.prepare(`UPDATE insights_preferences SET mode=?, revision=revision+1, enabled_at=?,
     last_login=NULL, last_active=NULL, last_sync=NULL, version=NULL WHERE account_id=? AND revision=?`).bind(mode,enabled,id,revision);
 const result=await db.batch([
  statement,
  db.prepare("DELETE FROM insights_daily WHERE account_id=? AND revision < (SELECT revision FROM insights_preferences WHERE account_id=?)").bind(id,id),
  db.prepare("DELETE FROM insights_receipts WHERE account_id=? AND revision < (SELECT revision FROM insights_preferences WHERE account_id=?)").bind(id,id)
 ]);
 if(!result[0].meta.changes) return json(insightsPreference(id,await readInsights(db,id)),409);
 return json({accountId:id,mode,revision:revision+1});
}
function validInsightsRow(row,first,today,mode) {
 if(!insightsKeys(row,["day","section",...insightsCounters]) || !insightsSections.has(row.section)) return false;
 if(typeof row.day!=="string" || !/^\d{4}-\d{2}-\d{2}$/.test(row.day) || row.day<first || row.day>today ||
    !Number.isFinite(Date.parse(row.day)) || insightsDay(Date.parse(row.day))!==row.day) return false;
 if(!insightsCounters.every(k=>Number.isSafeInteger(row[k]) && row[k]>=0 && row[k]<=86400) || row.correct>row.attempts) return false;
 if(row.section==="app") return insightsCounters.slice(2).every(k=>row[k]===0);
 return mode==="study";
}
async function insightsSync(db,id,current,input) {
 const {batch,version,rows,revision,lastActive}=input;
 const now=Date.now(), stamp=new Date(now).toISOString(), today=insightsDay(now);
 const first=insightsDay(Math.max(now-89*insightsDayMs, Date.parse(current.enabled_at)-300000));
 const time=Date.parse(lastActive);
 if(typeof batch!=="string" || !/^[a-f0-9]{32}$/.test(batch) || !Number.isSafeInteger(version) || version<1 || version>2147483647 ||
    typeof lastActive!=="string" || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(?:\.\d{3})?Z$/.test(lastActive) ||
    !Number.isFinite(time) || time>now+300000 || insightsDay(time)<first ||
    !Array.isArray(rows) || rows.length>50 || rows.some(row=>!validInsightsRow(row,first,today,current.mode)))
  return json({error:"Invalid activity summary"},400);
 const active=new Date(Math.min(time,now)).toISOString(), marker=random(16);
 // A heartbeat counts as active even if the client has no completed foreground seconds yet.
 const totals=rows.concat({day:insightsDay(Math.min(time,now)),section:"app",seconds:0,opens:0,attempts:0,correct:0,completed:0,downloads:0,failures:0});
 // Each SQL statement also checks the revision or a one-use receipt marker in this
 // transaction. A concurrent withdrawal cannot resurrect data, even on offline replay.
 const receipt="EXISTS (SELECT 1 FROM insights_receipts WHERE account_id=? AND batch=? AND marker=?)";
 const result=await db.batch([
  db.prepare(`INSERT INTO insights_receipts(account_id,revision,batch,marker,day)
    SELECT account_id,revision,?,?,? FROM insights_preferences WHERE account_id=? AND revision=? AND mode=?
    ON CONFLICT(account_id,batch) DO NOTHING`).bind(batch,marker,today,id,revision,current.mode),
  db.prepare(`INSERT INTO insights_daily(account_id,revision,day,section,seconds,opens,attempts,correct,completed,downloads,failures)
   SELECT ?,?,json_extract(value,'$.day'),json_extract(value,'$.section'),json_extract(value,'$.seconds'),
    json_extract(value,'$.opens'),json_extract(value,'$.attempts'),json_extract(value,'$.correct'),
    json_extract(value,'$.completed'),json_extract(value,'$.downloads'),json_extract(value,'$.failures')
   FROM json_each(?) WHERE ${receipt}
   ON CONFLICT(account_id,day,section) DO UPDATE SET seconds=seconds+excluded.seconds, opens=opens+excluded.opens,
    attempts=attempts+excluded.attempts,correct=correct+excluded.correct,completed=completed+excluded.completed,
    downloads=downloads+excluded.downloads,failures=failures+excluded.failures`).bind(id,revision,JSON.stringify(totals),id,batch,marker),
  db.prepare(`UPDATE insights_preferences SET version=CASE WHEN last_active IS NULL OR last_active<=? THEN ? ELSE version END,
    last_active=max(coalesce(last_active,''),?), last_sync=max(coalesce(last_sync,''),?)
    WHERE account_id=? AND revision=? AND ${receipt}`).bind(active,version,active,stamp,id,revision,id,batch,marker)
 ]);
 if(!result[0].meta.changes) {
  const latest=insightsPreference(id,await readInsights(db,id));
  if(latest.revision!==revision) return json(latest,409);
 }
 return json({ok:true});
}
async function memberInsights(req,db,id,path,membership) {
 if(new URL(req.url).search) return json({error:"Unexpected parameters"},400);
 if(path==="/v1/insights") {
  if(req.method!=="GET") return json({error:"Method not allowed"},405);
  return json(insightsPreference(id,await readInsights(db,id)));
 }
 if(req.method!=="POST") return json({error:"Method not allowed"},405);
 const consent=path==="/v1/insights/consent";
 if(await limited(db,"insights:"+(consent?"consent:":"sync:")+id,consent?30:150,600)) return json({error:"Try again later"},429);
 const input=await readJson(req,consent?512:16384);
 if(!insightsKeys(input,consent?["accountId","revision","mode"]:["accountId","revision","batch","lastActive","version","rows"]) ||
    !Number.isSafeInteger(input.revision) || input.revision<0 ||
    (consent && !["off","basic","study"].includes(input.mode))) return json({error:"Invalid sharing request"},400);
 if(input.accountId!==id) return json({error:"Account changed"},403);
 const row=await readInsights(db,id), current=insightsPreference(id,row);
 if(current.revision!==input.revision || (!consent && current.mode==="off")) return json(current,409);
 // A signed-in member can always withdraw, including after a trial ends.
 if(membership==="expired" && (!consent || input.mode!=="off")) return json({error:"Membership expired"},403);
 if(consent) return current.mode===input.mode ? json(current) : insightsConsent(db,id,input.mode,current.revision);
 return insightsSync(db,id,row,input);
}
const insightsTotals = `
 COALESCE(SUM(CASE WHEN d.section='app' THEN d.seconds ELSE 0 END),0) AS seconds,
 COALESCE(SUM(CASE WHEN d.section='app' THEN d.opens ELSE 0 END),0) AS opens,
 COALESCE(SUM(d.attempts),0) AS attempts, COALESCE(SUM(d.correct),0) AS correct,
 COALESCE(SUM(d.completed),0) AS completed, COALESCE(SUM(d.downloads),0) AS downloads,
 COALESCE(SUM(d.failures),0) AS failures`;
async function insightsSectionsFor(db,first,id) {
 const query=`SELECT section, COUNT(DISTINCT account_id) AS members,
   SUM(seconds) AS seconds, SUM(opens) AS opens, SUM(attempts) AS attempts, SUM(correct) AS correct,
   SUM(completed) AS completed, SUM(downloads) AS downloads, SUM(failures) AS failures
   FROM insights_daily WHERE day>=? AND section!='app' ${id?"AND account_id=?":""}
   GROUP BY section ORDER BY seconds DESC,opens DESC,section`;
 return (await db.prepare(query).bind(...(id?[first,id]:[first])).all()).results;
}
async function insightsOverview(db,days,first,cutoff,now) {
 const [counts,totals,active,registrations,usage,sections,cities,builds]=await Promise.all([
  db.prepare(`SELECT COUNT(*) AS total, COUNT(CASE WHEN p.mode IN ('basic','study') THEN 1 END) AS sharing,
    COUNT(CASE WHEN p.mode='study' THEN 1 END) AS study, COUNT(CASE WHEN p.last_active>=? THEN 1 END) AS recent
    FROM accounts a LEFT JOIN insights_preferences p ON p.account_id=a.id`).bind(new Date(now-300000).toISOString()).first(),
  db.prepare("SELECT "+insightsTotals+" FROM insights_daily d WHERE d.day>=?").bind(first).first(),
  db.prepare(`SELECT COUNT(*) AS active, COUNT(CASE WHEN n>=2 THEN 1 END) AS returningMembers
    FROM (SELECT account_id, COUNT(DISTINCT day) AS n FROM insights_daily WHERE day>=? GROUP BY account_id)`).bind(first).first(),
  db.prepare("SELECT date(created_at,'+5 hours') AS day, COUNT(*) AS newMembers FROM accounts WHERE date(created_at,'+5 hours')>=? GROUP BY day").bind(first).all(),
  db.prepare(`SELECT day, COUNT(DISTINCT account_id) AS active, SUM(CASE WHEN section='app' THEN seconds ELSE 0 END) AS seconds,
    SUM(attempts) AS attempts FROM insights_daily WHERE day>=? GROUP BY day`).bind(first).all(),
  insightsSectionsFor(db,first),
  db.prepare(`SELECT trim(city) AS city, COUNT(*) AS members FROM account_profiles WHERE length(trim(city))>0
    GROUP BY trim(city) COLLATE NOCASE ORDER BY members DESC,city LIMIT 20`).all(),
  db.prepare(`SELECT version, COUNT(*) AS members FROM insights_preferences WHERE last_sync>=? AND version IS NOT NULL
    GROUP BY version ORDER BY members DESC,version DESC LIMIT 20`).bind(cutoff).all()
 ]);
 const daily=Array.from({length:days},(_,i)=>{
  const day=insightsDay(now-(days-i-1)*insightsDayMs);
  return {day,active:0,seconds:0,attempts:0,newMembers:0,...registrations.results.find(r=>r.day===day),...usage.results.find(r=>r.day===day)};
 });
 return json({days,...counts,...totals,active:active.active,returning:active.returningMembers,
  daily,sections,cities:cities.results,builds:builds.results});
}
async function ownerInsights(req,db,path) {
 if(req.method!=="GET") return json({error:"Method not allowed"},405);
 const params=new URL(req.url).searchParams;
 const detail=path==="/v1/owner/insights/member", list=path==="/v1/owner/insights/members";
 const allowed=detail?["days","id"]:list?["days","q","after"]:["days"];
 const invalid=()=>json({error:"Invalid insights filter"},400);
 if([...params.keys()].some(k=>!allowed.includes(k)||params.getAll(k).length!==1) ||
    !["1","7","30","90"].includes(params.get("days"))) return invalid();
 const days=Number(params.get("days")), now=Date.now(), first=insightsDay(now-(days-1)*insightsDayMs);
 const cutoff=new Date(insightsDay(now-89*insightsDayMs)+"T00:00:00.000+05:00").toISOString();
 if(!detail&&!list) return insightsOverview(db,days,first,cutoff,now);
 const q=(params.get("q")||"").trim(), after=params.get("after")||"", id=params.get("id")||"";
 const validId=/^[a-f0-9]{32}$/;
 if(q.length>100 || (after&&!validId.test(after)) || (detail&&!validId.test(id))) return invalid();
 // Page by opaque account ID, then join only that page's totals. Never expose
 // contact details, installation hashes, session material or raw answers here.
 const sql=`WITH page AS (SELECT a.id,a.name,p.city,a.status,strftime('%Y-%m-%dT%H:%M:%fZ',a.created_at) AS registered
  FROM accounts a LEFT JOIN account_profiles p ON p.account_id=a.id
  WHERE ${detail?"a.id=?":"a.id>? AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(p.city),lower(?))>0)"}
  ORDER BY a.id LIMIT 51)
  SELECT a.*, COALESCE(s.mode,'off') AS mode,
   CASE WHEN s.last_login>=? THEN s.last_login END AS lastLogin,
   CASE WHEN s.last_active>=? THEN s.last_active END AS lastActive,
   CASE WHEN s.last_sync>=? THEN s.last_sync END AS lastSync,
   CASE WHEN s.last_sync>=? THEN s.version END AS version, ${insightsTotals}
  FROM page a LEFT JOIN insights_preferences s ON s.account_id=a.id
  LEFT JOIN insights_daily d ON d.account_id=a.id AND d.day>=?
  GROUP BY a.id ORDER BY a.id`;
 const {results}=await db.prepare(sql).bind(...(detail?[id]:[after,q,q,q]),cutoff,cutoff,cutoff,cutoff,first).all();
 if(list) return json({members:results.slice(0,50),next:results.length>50?results[49].id:null});
 if(!results.length) return json({error:"Member not found"},404);
 return json({member:results[0],sections:await insightsSectionsFor(db,first,id)});
}

// Dictionary feedback is independent of member insights. Only aggregate terms and
// coarse dates are retained. Do not log the body or include the term in a URL.
const dictionaryStates = new Set(["new","planned","added","dismissed"]);
const dictionaryBlocked = /\b(?:i|im|my|me|we|our|he|she|his|her|you|your|name|patient|patients|doctor|dr|mr|mrs|miss|prof|address|phone|email|contact|cnic|dob|age|aged|years|old|born|mobile|hospital|ward|bed|record|file|id|whatsapp|www|com|https?|gmail|password|secret|token|son|daughter|father|mother|wife|husband|male|female|boy|girl|case|suffering|please|have|has|am|feeling|live|living)\b/;
function dictionaryTerm(raw) {
 if(typeof raw!=="string" || raw.length>80 || !/^[A-Za-z '-]+$/.test(raw))return "";
 const value=raw.trim().toLowerCase().replace(/ +/g," ");
 if(value.length<3 || value.length>60 || value.split(" ").length>5 ||
    !/^[a-z]+(?:[ '-][a-z]+)*$/.test(value) || dictionaryBlocked.test(value) || /(.)\1{3}/.test(value))return "";
 return value;
}
async function expireDictionaryRequests(db,now) {
 await db.batch([
  db.prepare("DELETE FROM dictionary_request_receipts WHERE expires_day<?").bind(insightsDay(now)),
  db.prepare("DELETE FROM dictionary_requests WHERE last_day<?").bind(insightsDay(now-89*insightsDayMs))
 ]);
}
async function dictionaryRequests(req,db,path,id) {
 if(req.method!=="POST")return json({error:"Method not allowed"},405);
 const bad=()=>json({error:"Invalid dictionary request"},400);
 if(new URL(req.url).search)return bad();
 const submit=path==="/v1/dictionary/misses";
 if(await limited(db,"dict:"+(submit?"add:":"review:")+id,submit?40:180,600))return json({error:"Try again later"},429);
 const input=await readJson(req,512);
 const now=Date.now(), today=insightsDay(now);
 if(submit) {
  if(!insightsKeys(input,["term","receipt","consent"])||input.consent!=="misses-v1"||
      typeof input.receipt!=="string"||!uuid.test(input.receipt))return bad();
  const term=dictionaryTerm(input.term);
  if(!term)return bad();
  await expireDictionaryRequests(db,now);
  const marker=random(16);
  // A single transaction makes an interrupted upload safe to retry.
  await db.batch([
   db.prepare("INSERT INTO dictionary_request_receipts(receipt,marker,expires_day) VALUES (?,?,?) ON CONFLICT(receipt) DO NOTHING")
    .bind(input.receipt,marker,insightsDay(now+8*insightsDayMs)),
   db.prepare(`INSERT INTO dictionary_requests(term,last_day)
    SELECT ?,? WHERE EXISTS(SELECT 1 FROM dictionary_request_receipts WHERE receipt=? AND marker=?)
    ON CONFLICT(term) DO UPDATE SET reports=reports+1,last_day=max(last_day,excluded.last_day)`)
    .bind(term,today,input.receipt,marker)
  ]);
  return json({accepted:true});
 }
 if(!dictionaryStates.has(input?.state))return bad();
 if(path==="/v1/owner/dictionary/status") {
  if(!insightsKeys(input,["term","state","from"])||!dictionaryStates.has(input.from)||
     !dictionaryTerm(input.term)||input.term!==dictionaryTerm(input.term))return bad();
  const result=await db.prepare("UPDATE dictionary_requests SET state=? WHERE term=? AND state=? AND last_day>=?")
    .bind(input.state,input.term,input.from,insightsDay(now-89*insightsDayMs)).run();
  return result.meta.changes?json({updated:true}):json({error:"List changed. Refresh to continue."},409);
 }
 if(!insightsKeys(input,["state","offset"])||!Number.isSafeInteger(input.offset)||input.offset<0||input.offset>1000000)return bad();
 await expireDictionaryRequests(db,now);
 const totals=await db.prepare("SELECT state,count(*) AS n FROM dictionary_requests GROUP BY state").all();
 const {results}=await db.prepare(`SELECT term,reports,last_day AS lastDay FROM dictionary_requests
   WHERE state=? ORDER BY reports DESC,last_day DESC,term LIMIT 30 OFFSET ?`).bind(input.state,input.offset).all();
 const counts={new:0,planned:0,added:0,dismissed:0};
 for(const row of totals.results) counts[row.state]=row.n;
 return json({counts,items:results});
}

async function screenshotMembers(req,db,path,ownerId){
 if(req.method!=="POST")return json({error:"Method not allowed"},405);
 const input=await readJson(req,2048);
 if(!input||typeof input!=="object"||Array.isArray(input))return json({error:"Invalid request"},400);
 const validId=/^[a-f0-9]{32}$/;
 if(path==="/v1/owner/screenshot-members"){
  const {query="",after="",allowedOnly=false}=input;
  if(typeof query!=="string"||query.length>120||typeof after!=="string"||(after&&!validId.test(after))||typeof allowedOnly!=="boolean")
   return json({error:"Invalid search"},400);
  const q=query.trim();
  const {results}=await db.prepare(`SELECT a.id,a.name,a.email,COALESCE(s.allowed,0) AS granted
   FROM membership_accounts a LEFT JOIN screenshot_members s ON s.account_id=a.id
   WHERE a.status='approved' AND a.eligible_for_approval=1 AND a.id>?
    AND (?=0 OR s.allowed=1) AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)
   ORDER BY a.id LIMIT 21`).bind(after,allowedOnly?1:0,q,q,q).all();
  const global=await db.prepare("SELECT allow_screenshots FROM screenshot_policy WHERE id=1").first();
  return json({allowScreenshots:global?.allow_screenshots===1,next:results.length>20?results[19].id:"",
   members:results.slice(0,20).map(({id,name,email,granted})=>({id,name,email,allowed:granted===1,self:id===ownerId}))});
 }
 const {id,allowed}=input;
 if(typeof id!=="string"||!validId.test(id)||typeof allowed!=="boolean"||Object.keys(input).length!==2)
  return json({error:"Choose a member and permission"},400);
 const change=await db.prepare(`INSERT INTO screenshot_members(account_id,allowed,updated_by,updated_at)
  SELECT id,?,?,? FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1
  ON CONFLICT(account_id) DO UPDATE SET allowed=excluded.allowed, updated_by=excluded.updated_by, updated_at=excluded.updated_at`)
  .bind(allowed?1:0,ownerId,new Date().toISOString(),id).run();
 if(change.meta.changes!==1)return json({error:"Approved member not found"},404);
 return json({id,allowed,self:id===ownerId});
}

export default {
 async scheduled(event,env,ctx){
  const now=Math.floor(Date.now()/1000);
  await env.DB.batch([
   env.DB.prepare("DELETE FROM sessions WHERE persistent=0 AND expires_at<=?").bind(now),
   env.DB.prepare("DELETE FROM rate_limits WHERE expires_at<=?").bind(now),
   env.DB.prepare("DELETE FROM account_tokens WHERE expires_at<=?").bind(now),
   env.DB.prepare("DELETE FROM google_nonces WHERE expires_at<=?").bind(now)
  ]);
  await clearOldInsights(env.DB);
  await expireDictionaryRequests(env.DB,Date.now());
 },
 async fetch(req,env,ctx){
 try {
  const path=new URL(req.url).pathname;
  if(!env.DB)return json({error:"Service unavailable"},503);
  if(req.method==="GET" && (path==="/" || path==="/health")) {
   await env.DB.prepare("SELECT 1").first();
   return json({application:"Slashview",service:"Authentication API",status:"online",database:"connected"});
  }
  if(env.AUTH_ENABLED!=="true")return json({error:"Authentication not enabled"},503);
  if(path==="/v1/screenshot-policy" && req.method==="GET"){
   const policy=await env.DB.prepare("SELECT allow_screenshots FROM screenshot_policy WHERE id=1").first();
   return json({allowScreenshots:policy?.allow_screenshots===1});
  }
  if(path==="/v1/registration-policy" && req.method==="GET"){
   const {emailEnabled,googleEnabled}=await registrationPolicy(env);
   return json({emailEnabled,googleEnabled});
  }
  const ip=req.headers.get("CF-Connecting-IP")||"unknown";
  if(req.method==="POST"&&["/v1/google/nonce","/v1/google/login"].includes(path)){
   if(env.GOOGLE_ENABLED!=="true"||!env.GOOGLE_CLIENT_ID)return json({error:"Google sign-in unavailable"},503);
   if(await limited(env.DB,"google:"+ip,15,900))return json({error:"Try again later"},429);
   const now=Math.floor(Date.now()/1000);
   if(path.endsWith("/nonce")){
    const nonce=random(32);
    await env.DB.prepare("INSERT INTO google_nonces(nonce_hash,expires_at) VALUES (?,?)").bind(await digest(nonce),now+300).run();
    return json({nonce});
   }
   const input=await readJson(req,12000);if(!input)return json({error:"Invalid request"},400);
   if(typeof input.deviceId!=="string"||!/^[a-f0-9]{64}$/.test(input.deviceId))return json({error:"Installation identifier required"},400);
   let claims;try{claims=await verifyGoogle(input.idToken,env.GOOGLE_CLIENT_ID)}catch(e){const reason=["Google keys unavailable","Invalid keys","Unknown signing key","Google audience mismatch","Google authorized party mismatch","Invalid claims","Invalid signature"].includes(e.message)?e.message:"Invalid token";console.log(JSON.stringify({evt:"google_verification_failed",reason}));return json({error:"Google sign-in: "+reason},reason==="Google keys unavailable"?503:401)}
   const nonceHash=await digest(claims.nonce);
   let account=await env.DB.prepare("SELECT a.* FROM accounts a JOIN google_identities g ON g.account_id=a.id WHERE g.subject=?").bind(claims.sub).first();
   if(!account){
    if(env.GOOGLE_REGISTRATION_ENABLED!=="true")return json({error:"Google registration not enabled"},503);
    if(input.termsAccepted!==true||input.privacyAcknowledged!==true||input.pricingAccepted!==true||input.policyVersion!=="review-1"){
     const active=await env.DB.prepare("SELECT 1 AS active FROM google_nonces WHERE nonce_hash=? AND expires_at>?").bind(nonceHash,now).first();
     if(!active)return json({error:"Invalid or expired challenge"},401);
     return json({code:"google_profile_required",error:"Enter your city and accept the membership terms."},400);
    }
   }
   const consumed=await env.DB.prepare("DELETE FROM google_nonces WHERE nonce_hash=? AND expires_at>?").bind(nonceHash,now).run();
   if(consumed.meta.changes!==1)return json({error:"Invalid or expired challenge"},401);
   if(!account){
    const email=typeof claims.email==="string"?claims.email.trim().toLowerCase():"";
    if(claims.email_verified!==true||email.length>254||!/^\S+@\S+\.\S+$/.test(email)||!(email.endsWith("@gmail.com")||(typeof claims.hd==="string"&&claims.hd)))return json({error:"Additional email verification required"},403);
    const existing=await env.DB.prepare("SELECT id FROM accounts WHERE email=?").bind(email).first();
    if(existing)return json({error:"Use your existing sign-in method; automatic linking is not supported"},409);
    const profile=registrationProfile(input);if(!profile)return json({error:"City and valid profile details required"},400);
    const id=random(16), stamp=new Date().toISOString(),name=typeof claims.name==="string"?claims.name.trim().slice(0,100)||"Slashview member":"Slashview member";
    const end=new Date(stamp),day=end.getUTCDate();end.setUTCDate(1);end.setUTCMonth(end.getUTCMonth()+3);end.setUTCDate(Math.min(day,new Date(Date.UTC(end.getUTCFullYear(),end.getUTCMonth()+1,0)).getUTCDate()));
    await env.DB.batch([
     env.DB.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,email_verified_at,terms_version,privacy_version,pricing_version,consent_at,status,approved_at,trial_until) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)").bind(id,email,name,random(32),random(32),stamp,"review-1","review-1","review-1",stamp,"approved",stamp,end.toISOString()),
     env.DB.prepare("INSERT INTO google_identities(subject,account_id) VALUES (?,?)").bind(claims.sub,id),env.DB.prepare("INSERT INTO account_profiles(account_id,city,address,whatsapp) VALUES (?,?,?,?)").bind(id,...profile)
    ]);
    return createSession(env,{id},input.deviceId,req.headers.get("X-Slashview-Installation"));
   }
   if(account.status!=="approved"||!account.email_verified_at)return json({status:account.status,error:"Account approval required"},403);
   if(entitlement(await ownerMembership(env,account))==="expired")return json({error:"Membership expired",membership:"expired"},403);
   return createSession(env,account,input.deviceId,req.headers.get("X-Slashview-Installation"));
  }
  if(req.method==="POST" && ["/v1/verification/request","/v1/verification/confirm","/v1/recovery/request","/v1/recovery/confirm"].includes(path)){
   if(await limited(env.DB,"mail-ip:"+ip,15,900))return json({error:"Try again later"},429);
   const input=await readJson(req);if(!input)return json({error:"Invalid request"},400);
   const purpose=path.includes("/verification/")?"verify":"reset";
   const now=Math.floor(Date.now()/1000);
   if(path.endsWith("/request")){
    if(!env.MAILER)return json({error:"Email service unavailable"},503);
    const email=typeof input.email==="string"?input.email.trim().toLowerCase():"";
    if(email.length>254||!/^\S+@\S+\.\S+$/.test(email))return json({error:"Invalid email"},400);
    if(await limited(env.DB,"mail:"+purpose+":"+email,3,3600))return json({error:"Try again later"},429);
    const account=await env.DB.prepare("SELECT id,email,email_verified_at,status FROM accounts WHERE email=?").bind(email).first();
    if(account && (purpose==="verify"?!account.email_verified_at:!!account.email_verified_at) && !["rejected","suspended"].includes(account.status)){
     try{await issueCode(env,account,purpose)}catch{/* generic response prevents disclosure of account existence */}
    }
    return json({message:"If eligible, an email will be sent."},202);
   }
   if(typeof input.code!=="string"||!/^[a-f0-9]{64}$/.test(input.code))return json({error:"Invalid or expired code"},400);
   const hash=await digest(input.code);
   if(purpose==="verify"){
    const result=await env.DB.prepare("UPDATE accounts SET email_verified_at=? WHERE email_verified_at IS NULL AND id=(SELECT account_id FROM account_tokens WHERE token_hash=? AND purpose='verify' AND expires_at>?)").bind(new Date().toISOString(),hash,now).run();
    await env.DB.prepare("DELETE FROM account_tokens WHERE token_hash=? AND purpose='verify'").bind(hash).run();
    return result.meta.changes===1?json({message:"Email verified; approval required"}):json({error:"Invalid or expired code"},400);
   }
   if(typeof input.password!=="string"||input.password.length<12||input.password.length>128)return json({error:"Password must be 12–128 characters"},400);
   const salt=random(32),password=await passwordHash(input.password,salt);
   const results=await env.DB.batch([
    env.DB.prepare("DELETE FROM sessions WHERE account_id=(SELECT account_id FROM account_tokens WHERE token_hash=? AND purpose='reset' AND expires_at>?)").bind(hash,now),
    env.DB.prepare("UPDATE accounts SET password_hash=?,salt=? WHERE id=(SELECT account_id FROM account_tokens WHERE token_hash=? AND purpose='reset' AND expires_at>?) AND email_verified_at IS NOT NULL").bind(password,salt,hash,now),
    env.DB.prepare("DELETE FROM account_tokens WHERE token_hash=? AND purpose='reset'").bind(hash)
   ]);
   return results[1].meta.changes===1?json({message:"Password reset; sign in again"}):json({error:"Invalid or expired code"},400);
  }
  // Operator-only approval API. Secret provisioned out of band; never bundled in APK.
  if(path.startsWith("/v1/admin/")){
   if(env.REVIEW_ADMIN_ENABLED!=="true")return json({error:"Admin access unavailable"},503);
   if(!await accessOwner(req,env,ctx))return json({error:"Administrator identity required"},401);
   if(path==="/v1/admin/dashboard"&&req.method==="GET"){const nonce=crypto.randomUUID();return new Response("<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>Slashview Admin</title><style nonce=\"NONCE\">*{box-sizing:border-box}body{font:16px system-ui;max-width:1080px;margin:24px auto;padding:20px;color:#183654;background:#eef3fc}h1{color:#fff;background:linear-gradient(120deg,#173a91,#6337b9);padding:28px;border-radius:20px;box-shadow:0 8px 24px #173a9122}button,input{font:inherit;padding:12px;margin:5px;border-radius:10px;border:1px solid #c8d4e8}button{cursor:pointer;background:#2455b7;color:white;border:0;font-weight:600}button:hover{background:#173a91}#lock{background:#475569}article{background:white;border:1px solid #dbe5f3;border-left:6px solid #6366f1;border-radius:16px;padding:18px;margin:12px 0;box-shadow:0 4px 16px #1836540d;overflow-wrap:anywhere}article button:last-child{background:#a33148}label{display:block}#status{white-space:pre-wrap;background:#e0e7ff;padding:14px;border-radius:12px;font-weight:600}#summary{display:grid;grid-template-columns:repeat(auto-fit,minmax(130px,1fr));gap:12px;margin:16px 0}#summary div{background:#fff;border-radius:14px;padding:18px;border-top:5px solid #2563eb;font-weight:700}#summary div:nth-child(2){border-color:#16a34a}#summary div:nth-child(3){border-color:#d97706}#summary div:nth-child(4){border-color:#9333ea}</style><h1>Slash<span style=\"color:#ed001c\">view</span> Admin Centre</h1><p>Private administrator dashboard. No credentials are persisted.</p><label>Administrator token <input id=\"token\" type=\"password\" autocomplete=\"off\"></label><button id=\"load\">Load accounts</button><button id=\"lock\">Lock dashboard</button><p id=\"status\" role=\"status\"></p><section id=\"accounts\"></section><script nonce=\"NONCE\">\nconst token=document.querySelector('#token'), status=document.querySelector('#status'), accounts=document.querySelector('#accounts');\nasync function api(path,body){if(location.protocol!=='https:')throw Error('HTTPS required');const t=token.value;if(t.length<32)throw Error('Administrator token required');const r=await fetch(path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+t,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined,cache:'no-store',redirect:'error'});const data=await r.json();if(!r.ok)throw Error(data.error||'Request failed');return data;}\nasync function load(){accounts.replaceChildren();try{const data=await api('/v1/admin/accounts');status.textContent='Recent accounts: '+data.accounts.length+' | Approved: '+data.accounts.filter(a=>a.status==='approved').length+' | Pending: '+data.accounts.filter(a=>a.status==='pending').length+' | Active trials: '+data.accounts.filter(a=>a.status==='approved'&&Date.parse(a.trial_until)>Date.now()).length;for(const a of data.accounts){const card=document.createElement('article');const line=document.createElement('p');line.textContent=a.name+' | '+a.email+' | '+a.status+' | '+(a.email_verified_at?'Verified':'Unverified')+' | Trial ends: '+(a.trial_until||'Not started');card.append(line);const profile=document.createElement('p');profile.textContent='City: '+(a.city||'Not provided')+' | Address: '+(a.address||'Not provided')+' | WhatsApp: '+(a.whatsapp||'Not provided');card.append(profile);if(a.status==='pending'&&(a.email_verified_at||a.manual_request)){const b=document.createElement('button');b.textContent='Approve and start trial';b.onclick=async()=>{if(!confirm('Approve this account and begin its trial?'))return;b.disabled=true;try{await api('/v1/admin/approve',{id:a.id});await load()}catch(e){status.textContent=e.message;b.disabled=false}};card.append(b)}if(a.status==='approved'&&(a.email_verified_at||a.manual_request)){const b=document.createElement('button');b.textContent='Record $1 payment';b.onclick=async()=>{const reference=prompt('Enter the unique reference of an independently verified $1 payment.');if(!reference||!confirm('Confirm payment received and extend membership by one month?'))return;b.disabled=true;try{await api('/v1/admin/renew',{id:a.id,reference});await load()}catch(e){status.textContent=e.message;b.disabled=false}};card.append(b)}if(['pending','approved'].includes(a.status)){const b=document.createElement('button');b.textContent=a.status==='pending'?'Reject':'Suspend';b.onclick=async()=>{if(!confirm('Revoke account access? Local study files will not be deleted.'))return;b.disabled=true;try{await api('/v1/admin/status',{id:a.id,status:a.status==='pending'?'rejected':'suspended'});await load()}catch(e){status.textContent=e.message;b.disabled=false}};card.append(b)}accounts.append(card)}}catch(e){status.textContent=e.message}}\ndocument.querySelector('#load').onclick=load;document.querySelector('#lock').onclick=()=>{token.value='';accounts.replaceChildren();status.textContent='Locked'};\n</script></html>".replaceAll("NONCE",nonce),{headers:{"Content-Type":"text/html; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer","Content-Security-Policy":"default-src 'none'; script-src 'nonce-"+nonce+"'; style-src 'nonce-"+nonce+"'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'"}});}
   if(!env.ADMIN_TOKEN||env.ADMIN_TOKEN.length<32||!equal(req.headers.get("Authorization")||"","Bearer "+env.ADMIN_TOKEN))return json({error:"Unauthorized"},401);
   if(path.endsWith("/accounts")&&req.method==="GET"){
    const rows=await env.DB.prepare("SELECT a.id,a.name,a.email,a.status,a.manual_request,a.email_verified_at,a.approved_at,a.trial_until,a.paid_until,p.city,p.address,p.whatsapp FROM membership_accounts a LEFT JOIN account_profiles p ON p.account_id=a.id ORDER BY a.created_at DESC LIMIT 100").all();
    return json({accounts:rows.results});
   }
   if(path==="/v1/admin/approve"&&req.method==="POST")return await approveAccount(req,env);
   if(path==="/v1/admin/renew"&&req.method==="POST"){
    const input=await readJson(req,1024);
    if(!input||typeof input.id!=="string"||!/^[a-f0-9]{32}$/.test(input.id)||typeof input.reference!=="string"||!/^[A-Za-z0-9_-]{8,100}$/.test(input.reference))return json({error:"Invalid payment reference or account"},400);
    const account=await env.DB.prepare("SELECT id,paid_until,trial_until FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1").bind(input.id).first();
    if(!account)return json({error:"Account not eligible"},409);
    const now=new Date(), end=new Date(Math.max(now.getTime(),Date.parse(account.paid_until)||0,Date.parse(account.trial_until)||0));
    const day=end.getUTCDate();end.setUTCDate(1);end.setUTCMonth(end.getUTCMonth()+1);end.setUTCDate(Math.min(day,new Date(Date.UTC(end.getUTCFullYear(),end.getUTCMonth()+1,0)).getUTCDate()));
    const expiry=end.toISOString();
    const results=await env.DB.batch([
     env.DB.prepare("INSERT INTO manual_payments(reference,account_id,amount_cents,currency,recorded_at,paid_until) SELECT ?,id,100,'USD',?,? FROM accounts WHERE id=? AND status='approved' AND paid_until IS ? AND trial_until IS ?").bind(input.reference,now.toISOString(),expiry,input.id,account.paid_until,account.trial_until),
     env.DB.prepare("UPDATE accounts SET paid_until=? WHERE id=? AND status='approved' AND EXISTS(SELECT 1 FROM manual_payments WHERE reference=? AND account_id=? AND paid_until=?) AND paid_until IS ? AND trial_until IS ?").bind(expiry,input.id,input.reference,input.id,expiry,account.paid_until,account.trial_until)
    ]);
    return results[1].meta.changes===1?json({message:"Manual payment recorded",paid_until:expiry}):json({error:"Account changed; reload and retry"},409);
   }
   if(path==="/v1/admin/devices/reset"&&req.method==="POST")return await resetDevices(req,env);
   if(path==="/v1/admin/status"&&req.method==="POST"){
    const input=await readJson(req,1024);
    if(!input||typeof input.id!=="string"||!/^[a-f0-9]{32}$/.test(input.id)||!["suspended","rejected"].includes(input.status))return json({error:"Invalid request"},400);
    const results=await env.DB.batch([
     env.DB.prepare("UPDATE accounts SET status=? WHERE id=? AND status IN ('pending','approved')").bind(input.status,input.id),
     env.DB.prepare("DELETE FROM sessions WHERE account_id=?").bind(input.id),
     env.DB.prepare("DELETE FROM account_tokens WHERE account_id=?").bind(input.id)
    ]);
    return results[0].meta.changes===1?json({message:"Account access revoked"}):json({error:"Account not eligible"},409);
   }
   return json({error:"Not found"},404);
  }
  if(req.method==="POST" && ["/v1/register","/v1/login"].includes(path)){
   if(path==="/v1/register"){
    const policy=await registrationPolicy(env);
    if(!policy.emailEnabled)return registrationClosed(policy);
   }
   if(await limited(env.DB,"ip:"+ip,20,900))return json({error:"Try again later"},429);
   if(!req.headers.get("Content-Type")?.startsWith("application/json"))return json({error:"JSON required"},415);
   const input=await readJson(req);if(!input||typeof input!=="object"||Array.isArray(input))return json({error:"Invalid request"},400);
   const email=typeof input?.email==="string"?input.email.trim().toLowerCase():"";
   const pass=input?.password;
   if(email.length>254||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||typeof pass!=="string"||pass.length<12||pass.length>128)return json({error:"Valid email and password of 12–128 characters required"},400);
   if(await limited(env.DB,"email:"+email,8,900))return json({error:"Try again later"},429);
   if(path==="/v1/register"){
    if(input.termsAccepted!==true||input.privacyAcknowledged!==true||input.pricingAccepted!==true||input.policyVersion!=="review-1")return json({error:"Current terms, privacy and pricing acceptance required"},400);
    const name=typeof input.name==="string"?input.name.trim():"";
    if(!name||name.length>100)return json({error:"Valid name required"},400);
    const profile=registrationProfile(input);if(!profile)return json({error:"City and valid profile details required"},400);
    if(email===String(env.ACCESS_OWNER_EMAIL||"").trim().toLowerCase())return json({error:"Use Continue with Google for the owner account."},403);
    const salt=random(32), hash=await passwordHash(pass,salt), id=random(16);
    const loginKey="manual:"+await digest(email);
    const created=await env.DB.batch([
     env.DB.prepare("INSERT INTO accounts(id,email,name,password_hash,salt,terms_version,privacy_version,pricing_version,consent_at) SELECT ?,?,?,?,?,?,?,?,? WHERE "+registrationPreference+"=1 AND NOT EXISTS(SELECT 1 FROM accounts WHERE email=?) ON CONFLICT(email) DO NOTHING")
      .bind(id,loginKey,name,hash,salt,"review-1","review-1","review-1",new Date().toISOString(),env.REGISTRATION_ENABLED==="true"?1:0,email),
     env.DB.prepare("INSERT INTO manual_registrations(account_id,email) SELECT id,? FROM accounts WHERE id=?").bind(email,id),
     env.DB.prepare("INSERT INTO account_profiles(account_id,city,address,whatsapp) SELECT id,?,?,? FROM accounts WHERE id=?").bind(...profile,id)
    ]);
    if(!created[0].meta.changes){
     const policy=await registrationPolicy(env);
     if(!policy.emailEnabled)return registrationClosed(policy);
    }
    return json({message:"New manual registrations go to the owner for approval. Once approved, sign in with your password. If you joined with Google, use Continue with Google."},202);
   }
   const manualKey="manual:"+await digest(email);
   const account=await env.DB.prepare("SELECT a.*,m.account_id IS NOT NULL AS manual_request,EXISTS(SELECT 1 FROM google_identities g WHERE g.account_id=a.id) AS google_identity FROM accounts a LEFT JOIN manual_registrations m ON m.account_id=a.id WHERE a.email IN (?,?) ORDER BY manual_request DESC LIMIT 1").bind(manualKey,email).first();
   const matched=await matchesPassword(pass,account);
   if(account&&email===String(env.ACCESS_OWNER_EMAIL||"").trim().toLowerCase())return json({error:"Use Google sign-in for the owner account"},403);
   if(!matched)return json({error:"Invalid credentials"},401);
   if(account.status!=="approved"||(!account.manual_request&&!account.email_verified_at))return json({status:account.status,error:account.manual_request?"Owner approval is required to sign in.":"Account approval and email verification required"},403);
   if(entitlement(await ownerMembership(env,account))==="expired")return json({error:"Membership expired",membership:"expired"},403);
   return createSession(env,account,input.deviceId,req.headers.get("X-Slashview-Installation"));
  }
  const messageRoute = path === "/v1/messages" || path.startsWith("/v1/messages/");
  const mrcp=path==="/v1/mrcp2/haematology/v1"?"haem-v1":
   path==="/v1/mrcp2/emergencies/v1"?"emerg-v1":
   path==="/v1/mrcp2/nephrology/v1"?"neph-v1":
   path==="/v1/mrcp2/pulmonology/v1"?"pulm-v1":
   path==="/v1/mrcp2/endocrinology/v1"?"endo-v1":
   path==="/v1/mrcp2/gastroenterology/v1"?"gastro-v1":
   path==="/v1/mrcp2/hepatology/v1"?"hep-v1":
   path==="/v1/mrcp2/neurology/v1"?"neuro-v1":
   path==="/v1/mrcp2/cardiology/v1"?"cardio-v1":
   path==="/v1/mrcp2/rheumatology/v1"?"rheum-v1":null;
  const monitorAccess=path==="/v1/smart-monitor/access";
  const ownerMonitor=path==="/v1/owner/smart-monitor";
  const ownerAction=ownerMonitor||["/v1/owner/approve","/v1/owner/devices/reset","/v1/owner/registration-policy"].includes(path);
  const mlcRoute=path==="/v1/mlc/profile"||path==="/v1/owner/mlc"||path.startsWith("/v1/owner/mlc/");
  const shortCaseRoute=path.startsWith("/v1/short-cases/")||path==="/v1/owner/short-cases"||path.startsWith("/v1/owner/short-cases/");
  const longCaseRoute=path.startsWith("/v1/long-cases/")||path==="/v1/owner/long-cases"||path.startsWith("/v1/owner/long-cases/");
  const bookRoute=/^\/v1\/(?:owner\/)?(oxford-clinical|cmdt-2026|davidson-24|toacs-tips|exam-preparation)(?:\/|$)/.exec(path);
  const insightsMember=["/v1/insights","/v1/insights/consent","/v1/insights/sync"].includes(path);
  const insightsOwner=["/v1/owner/insights","/v1/owner/insights/members","/v1/owner/insights/member"].includes(path);
  const memberCapture=path==="/v1/me/screenshot-policy";
  const ownerCapture=path==="/v1/owner/screenshot-members"||path==="/v1/owner/screenshot-member";
  const dictionaryOwner=path==="/v1/owner/dictionary/list" || path==="/v1/owner/dictionary/status";
  const dictionaryRoute=dictionaryOwner||path==="/v1/dictionary/misses";
  if(memberCapture || ownerCapture || dictionaryRoute || insightsMember || insightsOwner || mrcp || monitorAccess || messageRoute || ownerAction || mlcRoute || shortCaseRoute || longCaseRoute || bookRoute || ["/v1/me","/v1/logout","/v1/owner/summary","/v1/owner/screenshot-policy"].includes(path)){
   const auth=req.headers.get("Authorization")||"";
   if(!/^Bearer [a-f0-9]{64}$/.test(auth))return json({error:"Unauthorized"},401);
   const hash=await digest(auth.slice(7));
   const device=req.headers.get("X-Slashview-Installation")||"";
   const deviceHash=/^[a-f0-9]{64}$/.test(device)?await digest(device):"";
   if(path==="/v1/logout"&&req.method==="POST"){
    const result=await env.DB.prepare("DELETE FROM sessions WHERE token_hash=? AND (persistent=0 OR device_hash=?)").bind(hash,deviceHash).run();
    return result.meta.changes===1?json({message:"Signed out"}):json({error:"Unauthorized"},401);
   }
   if(!memberCapture && !ownerCapture && !dictionaryRoute && !insightsMember && !insightsOwner && !mrcp && !monitorAccess && !messageRoute && !ownerAction && !mlcRoute && !shortCaseRoute && !longCaseRoute && !bookRoute && path!=="/v1/owner/screenshot-policy" && (!["/v1/me","/v1/owner/summary"].includes(path)||req.method!=="GET"))return json({error:"Not found"},404);
   const now=Math.floor(Date.now()/1000);
   const account=await env.DB.prepare("SELECT a.id,a.name,a.email,a.status,a.email_verified_at,a.manual_request,a.trial_until,a.paid_until,s.device_hash,s.persistent FROM membership_accounts a JOIN sessions s ON s.account_id=a.id WHERE s.token_hash=? AND ((s.persistent=0 AND s.expires_at>?) OR (s.persistent=1 AND s.device_hash=?)) AND EXISTS(SELECT 1 FROM devices d WHERE d.account_id=a.id AND d.device_hash=s.device_hash)").bind(hash,now,deviceHash).first();
   if(!account||account.status!=="approved"||(!account.manual_request&&!account.email_verified_at))return json({error:"Unauthorized"},401);
   const verifiedDevice=deviceHash===account.device_hash;
   if(verifiedDevice&&account.persistent===0){
    await env.DB.prepare("UPDATE sessions SET persistent=1 WHERE token_hash=? AND persistent=0 AND expires_at>?")
     .bind(hash,now).run();
   }
   delete account.device_hash;
   delete account.persistent;
   if(memberCapture){
    if(!verifiedDevice)return json({error:"Verified installation required"},403);
    if(req.method!=="GET")return json({error:"Method not allowed"},405);
    // A grant is scoped to the authenticated session's account, never to an ID in the request.
    const row=await env.DB.prepare(`SELECT
      (SELECT allow_screenshots FROM screenshot_policy WHERE id=1) AS global_setting,
      (SELECT allowed FROM screenshot_members WHERE account_id=?) AS member_setting`).bind(account.id).first();
    return json({allowScreenshots:row.global_setting===1,memberAllowed:row.member_setting===1});
   }
   const membership=entitlement(await ownerMembership(env,account));
   if(ownerCapture){
    if(!verifiedDevice||membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true")return json({error:"Forbidden"},403);
    return await screenshotMembers(req,env.DB,path,account.id);
   }
   if(dictionaryRoute) {
    if(!verifiedDevice || (dictionaryOwner && (membership!=="owner" || env.REVIEW_ADMIN_ENABLED!=="true")))
     return json({error:"Forbidden"},403);
    return await dictionaryRequests(req,env.DB,path,account.id);
   }
   if(insightsMember||insightsOwner) {
    if(!verifiedDevice) return json({error:"Verified installation required"},403);
    // Also expire activity in environments without a configured scheduled trigger.
    if(insightsCleaned.get(env.DB)!==insightsDay(Date.now()-89*insightsDayMs)) {
     const cleanup=clearOldInsights(env.DB).catch(()=>{ /* Retry on the next request. */ });
     if(ctx?.waitUntil) ctx.waitUntil(cleanup);
     else await cleanup;
    }
    if(insightsOwner) {
     if(membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true") return json({error:"Forbidden"},403);
     return await ownerInsights(req,env.DB,path);
    }
    return await memberInsights(req,env.DB,account.id,path,membership);
   }
   if(ownerAction){
    if(membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true"||!verifiedDevice)return json({error:"Forbidden"},403);
    if(ownerMonitor){
     if(req.method==="GET")return json(await smartMonitorPolicy(env.DB));
     if(req.method!=="POST")return json({error:"Method not allowed"},405);
     const input=await readJson(req,512);
     const keys=Object.keys(input||{});
     if(keys.length!==1 || !["enabled","labEnabled"].includes(keys[0]) || typeof input[keys[0]]!=="boolean")
      return json({error:"Choose one switch and select on or off"},400);
     const column=keys[0]==="enabled"?"enabled":"lab_enabled";
     await env.DB.prepare(`INSERT INTO smart_monitor_policy(id,${column},updated_by,updated_at) VALUES(1,?,?,?) ON CONFLICT(id) DO UPDATE SET ${column}=excluded.${column},updated_by=excluded.updated_by,updated_at=excluded.updated_at`)
      .bind(input[keys[0]]?1:0,account.id,new Date().toISOString()).run();
     return json(await smartMonitorPolicy(env.DB));
    }
    if(path==="/v1/owner/registration-policy"){
     const policy=await registrationPolicy(env);
     if(req.method==="GET")return json(policy);
     if(req.method!=="POST")return json({error:"Method not allowed"},405);
     const input=await readJson(req,512);
     if(typeof input?.emailEnabled!=="boolean")return json({error:"Choose on or off"},400);
     if(!input.emailEnabled && !policy.googleEnabled)return json({error:"Enable Google registration before switching to Google only."},409);
     await env.DB.prepare("INSERT INTO registration_policy(id,email_enabled,updated_by,updated_at) VALUES(1,?,?,?) ON CONFLICT(id) DO UPDATE SET email_enabled=excluded.email_enabled,updated_by=excluded.updated_by,updated_at=excluded.updated_at").bind(input.emailEnabled?1:0,account.id,new Date().toISOString()).run();
     return json(await registrationPolicy(env));
    }
    if(req.method!=="POST")return json({error:"Method not allowed"},405);
    if(path==="/v1/owner/approve")return await approveAccount(req,env);
    return await resetDevices(req,env,account.id);
   }
   if(messageRoute) return await messageCentre(req,env,account,membership==="owner"&&env.REVIEW_ADMIN_ENABLED==="true",path.slice("/v1/messages".length));
   if(membership==="expired")return json({error:"Membership expired",membership},403);
   if(mrcp){
    if(!verifiedDevice)return json({error:"Verified installation required"},403);
    if(req.method!=="GET")return json({error:"Method not allowed"},405);
    if(new URL(req.url).search)return json({error:"Unexpected parameters"},400);
    const parts=await env.DB.prepare("SELECT part, fragment FROM mrcp_packs WHERE edition=? ORDER BY part")
     .bind(mrcp).all();
    if(!parts.results.length || parts.results.some((p,i)=>p.part!==i))return json({error:"Pack unavailable"},503);
    const bytes=new TextEncoder().encode(parts.results.map(p=>p.fragment).join(""));
    return new Response(bytes,{headers:{"Content-Type":"application/json; charset=utf-8",
     "Content-Length":String(bytes.byteLength),"Cache-Control":"no-store","Vary":"Authorization, X-Slashview-Installation",
     "X-Content-Type-Options":"nosniff"}});
   }
   if(monitorAccess){
    if(req.method!=="GET")return json({error:"Method not allowed"},405);
    if(!verifiedDevice)return json({error:"Verified installation required"},403);
    const policy=await smartMonitorPolicy(env.DB);
    return json({enabled:policy.enabled,labEnabled:policy.enabled && policy.labEnabled,accountId:account.id});
   }
   if(shortCaseRoute){
    if(!verifiedDevice)return json({error:"Verified installation required"},403);
    return await shortCases(req,env,account,membership==="owner"&&env.REVIEW_ADMIN_ENABLED==="true",{json,readJson,limited,random,digest});
   }
   if(bookRoute){
     if(!verifiedDevice)return json({error:"Verified installation required"},403);
     return await oxfordClinical(req,env,account,membership==="owner"&&env.REVIEW_ADMIN_ENABLED==="true",{json,readJson,limited,random,digest},bookRoute[1]);
    }
   if(longCaseRoute){
     if(!verifiedDevice)return json({error:"Verified installation required"},403);
     return await longCases(req,env,account,membership==="owner"&&env.REVIEW_ADMIN_ENABLED==="true",{json,readJson,limited,random,digest});
    }
   if(mlcRoute){
    if(!verifiedDevice)return json({error:"Verified installation required"},403);
    if(path==="/v1/mlc/profile")return await mlcProfile(req,env,account,membership,device);
    if(membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true")return json({error:"Forbidden"},403);
    return await mlcOwner(req,env,account,path);
   }
   if(path==="/v1/owner/screenshot-policy"){
    if(membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true")return json({error:"Forbidden"},403);
    if(req.method!=="POST")return json({error:"Method not allowed"},405);
    const input=await readJson(req,1024);
    if(!input||Object.keys(input).length!==1||typeof input.allowScreenshots!=="boolean")return json({error:"Choose allow or block"},400);
    await env.DB.prepare("INSERT INTO screenshot_policy(id,allow_screenshots,updated_by,updated_at) VALUES (1,?,?,?) ON CONFLICT(id) DO UPDATE SET allow_screenshots=excluded.allow_screenshots,updated_by=excluded.updated_by,updated_at=excluded.updated_at").bind(input.allowScreenshots?1:0,account.id,new Date().toISOString()).run();
    return json({allowScreenshots:input.allowScreenshots});
   }
   if(path==="/v1/owner/summary"){
    if(membership!=="owner"||env.REVIEW_ADMIN_ENABLED!=="true")return json({error:"Forbidden"},403);
    const stamp=new Date().toISOString();
    const counts=await env.DB.prepare("SELECT COUNT(*) AS total, SUM(CASE WHEN status='pending' THEN 1 ELSE 0 END) AS pending, SUM(CASE WHEN status='approved' AND paid_until>? THEN 1 ELSE 0 END) AS paid, SUM(CASE WHEN status='approved' AND trial_until>? AND (paid_until IS NULL OR paid_until<=?) THEN 1 ELSE 0 END) AS trial FROM accounts").bind(stamp,stamp,stamp).first();
    const recent=await env.DB.prepare("SELECT id,name,status,email_verified_at IS NOT NULL AS verified,manual_request,trial_until,paid_until FROM membership_accounts ORDER BY created_at DESC LIMIT 50").all();
    return json({counts,recent:recent.results.map(member=>({...member,self:member.id===account.id}))});
   }
   return json({account,membership});
  }
  return json({error:"Not found"},404);
 }catch{return json({error:"Service unavailable"},503)}
}};

function registrationProfile(input){const fields=["city","address","whatsapp"].map(k=>typeof input[k]==="string"?input[k].trim():"");return fields[0]&&fields[0].length<=100&&fields[1].length<=200&&fields[2].length<=32&&(!fields[2]||/^[+0-9 ()-]+$/.test(fields[2]))?fields:null;}
