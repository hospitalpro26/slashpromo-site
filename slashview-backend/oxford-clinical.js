// One grant covers all sections. The catalog is the only source of private file paths.
const sections = new Set([
 'fcps-toacs','clinical-cases','diagnostic-criteria','tuberculosis','hepatology','short-cases',
 'long-cases','oxford-clinical','cmdt-2026','davidson-24','toacs-tips','tips-mcqs'
]);
const editions = new Map([
 ['oxford-clinical',{binding:'BOOK_FILES',files:{study:['oxford-11-study',45009358],print:['oxford-11-print',57355156]}}],
 ['cmdt-2026',{binding:'BOOK_FILES',files:{study:['cmdt-65-study',118112758]}}],
 ['davidson-24',{binding:'DAVIDSON_FILES',files:{study:['davidson-24-study',65039055]}}]
]);
const questionBanks = new Map([
 ['/v1/cmdt-2026/mcqs/cardiovascular/v1',['cardiovascular','Cardiovascular medicine']],
 ['/v1/cmdt-2026/mcqs/pulmonology/v1',['pulmonology','Pulmonology']],
 ['/v1/cmdt-2026/mcqs/hematology/v1',['hematology','Hematology']],
 ['/v1/cmdt-2026/mcqs/gastroenterology/v1',['gastroenterology','Gastroenterology & hepatology']],
 ['/v1/cmdt-2026/mcqs/breast-gynecology-obstetrics/v1',['breast-gynecology-obstetrics','Breast, gynecology & obstetrics']],
 ['/v1/cmdt-2026/mcqs/rheumatology/v1',['rheumatology','Rheumatology, immunology & allergy']],
 ['/v1/cmdt-2026/mcqs/nephrology-urology/v1',['nephrology-urology','Nephrology & urology']],
 ['/v1/cmdt-2026/mcqs/neurology-psychiatry/v1',['neurology-psychiatry','Neurology & psychiatry']],
 ['/v1/cmdt-2026/mcqs/endocrinology-metabolism-nutrition/v1',['endocrinology-metabolism-nutrition','Endocrinology, metabolism & nutrition']],
 ['/v1/cmdt-2026/mcqs/infectious-diseases/v1',['infectious-diseases','Infectious diseases']],
 ['/v1/cmdt-2026/mcqs/emergencies-toxicology/v1',['emergencies-toxicology','Emergencies & toxicology']],
 ['/v1/cmdt-2026/mcqs/oncology-genetics/v1',['oncology-genetics','Oncology & genetics']],
 ['/v1/cmdt-2026/mcqs/orthopedics-sports/v1',['orthopedics-sports','Orthopedics & sports medicine']],
 ['/v1/cmdt-2026/mcqs/sexual-health-addiction/v1',['sexual-health-addiction','Sexual health & addiction medicine']],
 ['/v1/cmdt-2026/mcqs/general-medicine-prevention/v1',['general-medicine-prevention','General medicine & prevention']],
 ['/v1/cmdt-2026/mcqs/skin-eyes-ent/v1',['skin-eyes-ent','Skin, eyes, ear, nose & throat']]
]);

const idPattern = /^[a-f0-9]{32}$/;
const accessFields = `COALESCE(b.status,'locked') AS status, COALESCE(b.revision,0) AS revision,
 EXISTS(SELECT 1 FROM google_identities g WHERE g.account_id=a.id) AS google_linked,
 COALESCE(p.blocked,(SELECT l.blocked FROM exam_legacy_blocks l WHERE l.account_id=a.id)) AS blocked,
 p.copy_mcq, p.whatsapp_mcq, p.treatment, p.revision AS policy_revision`;
const accessJoins = `LEFT JOIN exam_preparation_access b ON b.account_id=a.id
 LEFT JOIN exam_member_policy p ON p.account_id=a.id`;

function validBlocks(blocked) {
 return Array.isArray(blocked) && blocked.length <= sections.size && blocked.every(key=>sections.has(key))
  && new Set(blocked).size === blocked.length;
}
const treatmentSystems = ['neurology','cardiology','gastroenterology','pulmonary'];
const treatmentKeys = ['enabled',...treatmentSystems,'originalPdf'];
// Each reader generation sends the complete set of switches it supports.
// Accept only those exact shapes, with no gaps or implicit true values.
function validTreatment(value) {
 if (!value || typeof value!=='object' || Array.isArray(value)) return false;
 const keys = Object.hasOwn(value,'pulmonary') ? treatmentKeys
  : treatmentKeys.filter(k=>k!=='pulmonary' && (k!=='gastroenterology'||Object.hasOwn(value,k)));
 return Object.keys(value).length===keys.length
  && keys.every(key=>Object.hasOwn(value,key)&&typeof value[key]==='boolean');
}
function treatmentPolicy(raw, blocked, owner=false) {
 if (raw==null) return {enabled:owner||!blocked.includes('cmdt-2026'),neurology:true,cardiology:true,gastroenterology:owner,pulmonary:owner,originalPdf:owner};
 const value=JSON.parse(raw);
 if(!validTreatment(value)) throw Error('Invalid treatment policy');
 return {gastroenterology:false,pulmonary:false,...value};
}
function examGrant(row, owner) {
 if (owner) return {status:'approved',revision:1,googleLinked:true,policy:{blocked:[],treatment:treatmentPolicy(null,[],true),copyMcq:true,whatsappMcq:true,revision:0}};
 const blocked = JSON.parse(row.blocked);
 if (!validBlocks(blocked)) throw Error('Invalid exam policy');
 return {
  status:row.status,revision:row.revision,googleLinked:row.google_linked===1,
  policy:{blocked,treatment:treatmentPolicy(row.treatment,blocked),copyMcq:row.copy_mcq===1,whatsappMcq:row.whatsapp_mcq===1,revision:row.policy_revision ?? 0}
 };
}

async function examOwner(req, db, account, helpers) {
 const {json, readJson, limited, random, digest} = helpers;
 const url = new URL(req.url);
 const ownerPath = '/v1/owner/exam-preparation';
 const unavailable = () => json({error:'Exam access changed. Refresh and try again.'},409);
 const wrongMethod = () => json({error:'Method not allowed'},405);
 if (url.pathname === ownerPath) {
  if (req.method !== 'GET') return wrongMethod();
  const query = (url.searchParams.get('q') || '').trim();
  const after = url.searchParams.get('after') || '';
  const status = url.searchParams.get('status') || '';
  if (query.length > 150 || (after && !idPattern.test(after)) || !['','locked','issued','pending','approved','revoked'].includes(status))
   return json({error:'Invalid member filter'},400);
  const rows = await db.prepare(`SELECT a.id,a.name,a.email,${accessFields}
   FROM membership_accounts a ${accessJoins}
   WHERE a.status='approved' AND a.eligible_for_approval=1 AND a.id>?
    AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)
    AND (?='' OR CASE WHEN a.id=? THEN 'approved' ELSE COALESCE(b.status,'locked') END=?)
   ORDER BY a.id LIMIT 51`).bind(after,query,query,query,status,account.id,status).all();
  const accounts = rows.results.slice(0,50).map(row=>{
   const self = row.id===account.id;
   return {id:row.id,name:row.name,email:row.email,self,...examGrant(row,self)};
  });
  return json({accounts,next:rows.results.length>50?rows.results[49].id:null});
 }
 const action = url.pathname.slice(ownerPath.length+1);
 if (!['issue','approve','revoke','policy'].includes(action)) return json({error:'Not found'},404);
 if (req.method !== 'POST') return wrongMethod();
 if (await limited(db,'exam-preparation-owner:'+account.id,120,600)) return json({error:'Too many changes. Try again later.'},429);
 const body = await readJson(req,1024);
 if (!body || typeof body.accountId!=='string' || !idPattern.test(body.accountId) || !Number.isSafeInteger(body.expectedRevision) || body.expectedRevision < 0)
  return json({error:'Select an account and refresh its exam status.'},400);
 const target = body.accountId;
 if (target===account.id) return json({error:'Owner access is automatic.'},403);
 const revision = body.expectedRevision;
 const timestamp = new Date().toISOString();
 const eligible = `EXISTS(SELECT 1 FROM membership_accounts a WHERE a.id=? AND a.status='approved' AND a.eligible_for_approval=1
  ${action==='issue'||action==='approve' ? 'AND EXISTS(SELECT 1 FROM google_identities g WHERE g.account_id=a.id)' : ''})`;
 if (action === 'policy') {
  const {blocked,copyMcq,whatsappMcq,treatment} = body;
  const hasTreatment = Object.hasOwn(body,'treatment');
  if(hasTreatment && !validTreatment(treatment)) return json({error:'Choose all treatment permissions.'},400);
  if (!validBlocks(blocked) || typeof copyMcq!=='boolean' || typeof whatsappMcq!=='boolean' || Object.keys(body).length!==(hasTreatment?6:5))
   return json({error:'Choose valid exam sections and sharing permissions.'},400);
  const values = [JSON.stringify(blocked),Number(copyMcq),Number(whatsappMcq),timestamp,account.id];
  // Older owner apps cannot grant or clear PDF access by omitting the new object.
  // Preserve a member’s choices for systems unknown to an older owner app.
  // The revision check on the write rejects any change made after this read.
  if(hasTreatment && !Object.hasOwn(treatment,'pulmonary')){
   const prior=revision ? await db.prepare('SELECT treatment FROM exam_member_policy WHERE account_id=? AND revision=?')
    .bind(target,revision).first() : null;
   if(revision && !prior) return unavailable();
   const saved=treatmentPolicy(prior?.treatment,blocked);
   for(const key of treatmentSystems) if(!Object.hasOwn(treatment,key)) treatment[key]=saved[key];
  }
  const settings=hasTreatment ? JSON.stringify(treatment) : null;
  // A stale update must not fall through to an insert, or overwrite a concurrent grant.
  const changed = revision===0
   ? await db.prepare(`INSERT INTO exam_member_policy(account_id,blocked,copy_mcq,whatsapp_mcq,updated_at,updated_by,treatment,revision)
      SELECT ?,?,?,?,?,?,?,1 WHERE ${eligible} ON CONFLICT(account_id) DO NOTHING RETURNING revision,treatment`)
      .bind(target,...values,settings,target).first()
   : await db.prepare(`UPDATE exam_member_policy SET blocked=?,copy_mcq=?,whatsapp_mcq=?,updated_at=?,updated_by=?,treatment=COALESCE(?,treatment),revision=revision+1
      WHERE account_id=? AND revision=? AND ${eligible} RETURNING revision,treatment`)
      .bind(...values,settings,target,revision,target).first();
  return changed ? json({policy:{blocked,copyMcq,whatsappMcq,treatment:treatmentPolicy(changed.treatment,blocked),revision:changed.revision}}) : unavailable();
 }
 if (action === 'issue') {
  const secret = random(16);
  const codeHash = await digest(secret);
  const changed = revision === 0
   ? await db.prepare(`INSERT INTO exam_preparation_access(account_id,status,code_hash,revision,updated_at,updated_by)
      SELECT ?,'issued',?,1,?,? WHERE ${eligible} ON CONFLICT(account_id) DO NOTHING RETURNING status,revision`)
     .bind(target,codeHash,timestamp,account.id,target).first()
   : await db.prepare(`UPDATE exam_preparation_access SET status='issued',code_hash=?,revision=revision+1,updated_at=?,updated_by=?
      WHERE account_id=? AND revision=? AND status IN ('issued','revoked') AND ${eligible} RETURNING status,revision`)
     .bind(codeHash,timestamp,account.id,target,revision,target).first();
  return changed ? json({...changed,code:secret.toUpperCase().match(/.{4}/g).join('-')}) : unavailable();
 }
 // Only legacy requests can still be pending. A new code directly unlocks Exam Preparation.
 const nextState = action === 'approve' ? 'approved' : 'revoked';
 const allowed = action === 'approve' ? "status='pending'" : "status IN ('issued','pending','approved')";
 const changed = await db.prepare(`UPDATE exam_preparation_access SET status=?,code_hash=NULL,revision=revision+1,updated_at=?,updated_by=?
  WHERE account_id=? AND revision=? AND ${allowed} AND ${eligible} RETURNING status,revision`)
  .bind(nextState,timestamp,account.id,target,revision,target).first();
 return changed ? json(changed) : unavailable();
}

export async function oxfordClinical(req, env, account, isOwner, helpers, slug) {
 const {json, readJson, limited, digest} = helpers;
 const db = env.DB;
 const url = new URL(req.url);
 const path = url.pathname;
 const master = slug === 'exam-preparation';
 const treatmentAware=req.headers.get('X-Slashview-Treatment')==='1';
 const legacyClient = req.headers.get('X-Slashview-Exam')!=='2';
 const memberPath = '/v1/' + slug;
 const wrongMethod = () => json({error:'Method not allowed'},405);
 const retired = () => json({error:'Use the single Exam Preparation code and section settings.'},410);
 if (path.startsWith('/v1/owner/')) {
  if (!isOwner) return json({error:'Forbidden'},403);
  return master ? examOwner(req,db,account,helpers) : retired();
 }
 if (!master && !sections.has(slug)) return json({error:'Not found'},404);
 const current = async () => {
  const row = isOwner ? null : await db.prepare(`SELECT ${accessFields}
   FROM membership_accounts a ${accessJoins} WHERE a.id=?`).bind(account.id).first();
  const grant = examGrant(row,isOwner);
  const blocks = grant.policy.blocked;
  // Older readers cannot distinguish the original PDF from MCQs in a locally saved edition.
  if (!treatmentAware && !grant.policy.treatment.originalPdf && !blocks.includes('cmdt-2026')
      && (path===memberPath+'/access'||path===memberPath+'/request')) {
   if (master || slug==='cmdt-2026') blocks.push('cmdt-2026');
  }
  if (!grant.googleLinked) grant.status='google_required';
  else if (grant.status==='approved') {
   // Earlier clients did not enforce the section list on bundled materials.
   const legacyBlocked = legacyClient && ((master && blocks.length>0) ||
     (slug==='toacs-tips' && blocks.includes('tips-mcqs')));
   if (legacyBlocked || blocks.includes(slug) || (slug==='tips-mcqs' && blocks.includes('toacs-tips')))
    grant.status='blocked';
   if (!master || grant.status==='approved') grant.accountId=account.id;
  }
  return grant;
 };
 if (path === memberPath + '/access') {
  if (req.method !== 'GET') return wrongMethod();
  return json(await current());
 }
 if (path === memberPath + '/request') {
  if (req.method !== 'POST') return wrongMethod();
  if (!master) return retired();
  const state = await current();
  if (!state.googleLinked) return json({status:'google_required',error:'Register with Google before using Exam Preparation.'},403);
  if (state.policy.blocked.length && legacyClient)
   return json({status:'blocked',error:'Update Slashview before entering your exam code.'},403);
  if (await limited(db,'exam-preparation-code:'+account.id,10,900)) return json({error:'Too many attempts. Try again in 15 minutes.'},429);
  const body = await readJson(req,512);
  const code = typeof body?.code === 'string' ? body.code.replace(/[ -]/g,'').toLowerCase() : '';
  if (!idPattern.test(code)) return json({error:'Enter the personal code issued for your account.'},400);
  const result = await db.prepare(`UPDATE exam_preparation_access SET status='approved',code_hash=NULL,
   revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND status='issued' AND code_hash=?
   AND EXISTS(SELECT 1 FROM google_identities WHERE account_id=?) RETURNING revision`)
   .bind(new Date().toISOString(),account.id,account.id,await digest(code),account.id).first();
  return result ? json(await current()) : json({error:'This code is unavailable for your account.'},403);
 }
 // Every private read, including all download pieces and question banks, passes this check.
 const state = await current();
 if (state.status!=='approved') return json({status:state.status,error:'Exam access required for this section.'},403);
 if (master && path.startsWith(memberPath+'/treatment/')) {
  if (req.method!=='GET') return wrongMethod();
  const system=path.slice((memberPath+'/treatment/').length);
  if (url.search || !treatmentSystems.includes(system)) return json({error:'Unknown treatment system.'},404);
  const treatment=state.policy.treatment;
  if (!treatment.enabled || !treatment[system]) return json({error:'This treatment system is restricted.'},403);
  // Build 166 can read at most 256 KiB. Negotiate the larger study edition
  // only after checking the original member and system permissions.
  const study=req.headers.get('X-Slashview-Study')==='2';
  const findPack=key=>db.prepare('SELECT edition,cards FROM treatment_packs WHERE system=?').bind(key).first();
  const pack=(study && await findPack(system+'-study2')) || await findPack(system);
  if(!pack) return json({error:'Study cards are temporarily unavailable.'},503);
  return json({system,edition:pack.edition,cards:JSON.parse(pack.cards)});
 }
 if (slug==='short-cases') return helpers.shortCases(req,env,helpers);
 if (slug==='long-cases') return helpers.longCases(req,env,helpers);
 const {binding, files={}} = editions.get(slug) || {};
 const bank = questionBanks.get(path);
 if (bank) {
  if (req.method !== 'GET') return wrongMethod();
  const {results}=await db.prepare("SELECT position,payload FROM cmdt_mcq_sets WHERE system=? AND version=1 ORDER BY position").bind(bank[0]).all();
  if (results.length !== 12 || results.some((row,i)=>row.position!==i+1)) {
   return json({error:'The question bank is temporarily unavailable.'},503);
  }
  return json({version:1,system:bank[1],sets:results.map(row=>JSON.parse(row.payload))});
 }
 if (path.startsWith(memberPath + '/download/')) {
  if (req.method !== 'GET') return wrongMethod();
  const match = /^(study|print)\/(0|[1-9]\d?)$/.exec(path.slice((memberPath + '/download/').length));
  const file = match && files[match[1]];
  const index = match ? Number(match[2]) : -1;
  const pieceSize = 4 * 1024 * 1024;
  if (!file || index * pieceSize >= file[1] || url.search) return json({error:'Unknown book file'},404);
  // The entire 2026 study archive contains original.pdf. Never stream even a single part without consent.
  if (slug==='cmdt-2026' && !state.policy.treatment.originalPdf)
   return json({error:'The owner must allow the original CMDT PDF.'},403);
  const unavailableFile = () => json({error:'This edition is temporarily unavailable for download.'},503);
  const storage = env[binding];
  if (!storage) return unavailableFile();
  const piece = await storage.fetch(new Request('https://books.internal/'+file[0]+'/'+index+'.bin'));
  const size = Math.min(pieceSize,file[1]-index*pieceSize);
  if (piece.status !== 200) {
   if (piece.body) await piece.body.cancel();
   return unavailableFile();
  }
  // The private binding can stream without Content-Length. Bound memory to one catalog piece.
  const bytes = await piece.arrayBuffer();
  if (bytes.byteLength !== size) return unavailableFile();
  return new Response(bytes,{headers:{
   'Content-Type':'application/octet-stream','Content-Length':String(size),
   'Cache-Control':'no-store','Vary':'Authorization, X-Slashview-Installation','X-Content-Type-Options':'nosniff'
  }});
 }
 return json({error:'Not found'},404);
}
