// Each edition has its own owner-issued grants and an explicit list of private downloads.
const editions = new Map([
 ['exam-preparation',{table:'exam_preparation_access',binding:null,files:{}}],
 ['toacs-tips',{table:'toacs_tips_access',binding:null,files:{}}],
 ['oxford-clinical',{table:'oxford_clinical_access',binding:'BOOK_FILES',files:{study:['oxford-11-study',45009358],print:['oxford-11-print',57355156]}}],
 ['cmdt-2026',{table:'cmdt_2026_access',binding:'BOOK_FILES',files:{study:['cmdt-65-study',118112758]}}],
 ['davidson-24',{table:'davidson_24_access',binding:'DAVIDSON_FILES',files:{study:['davidson-24-study',65039055]}}]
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
export async function oxfordClinical(req, env, account, isOwner, helpers, slug) {
 const {json, readJson, limited, random, digest} = helpers;
 const db = env.DB;
 const url = new URL(req.url);
 const path = url.pathname;
 const {table, binding, files} = editions.get(slug);
 const ownerPath = '/v1/owner/' + slug;
 const memberPath = '/v1/' + slug;
 const idPattern = /^[a-f0-9]{32}$/;
 const unavailable = () => json({error:'Book access changed. Refresh and try again.'},409);
 const wrongMethod = () => json({error:'Method not allowed'},405);
 const current = async () => await db.prepare(`SELECT status,revision FROM ${table} WHERE account_id=?`)
  .bind(account.id).first() || {status:'locked', revision:0};

 if (path === memberPath + '/access') {
  if (req.method !== 'GET') return wrongMethod();
  if (['toacs-tips','exam-preparation'].includes(slug) && isOwner) return json({status:'approved',revision:1,accountId:account.id});
  const state = await current();
  return json(state.status === 'approved' ? {...state, accountId:account.id} : state);
 }
 const bank = questionBanks.get(path);
 if (bank) {
  if (req.method !== 'GET') return wrongMethod();
  if ((await current()).status !== 'approved') return json({error:'CMDT approval required.'},403);
  const {results}=await db.prepare("SELECT position,payload FROM cmdt_mcq_sets WHERE system=? AND version=1 ORDER BY position").bind(bank[0]).all();
  if (results.length !== 12 || results.some((row,i)=>row.position!==i+1)) {
   return json({error:'The question bank is temporarily unavailable.'},503);
  }
  return json({version:1,system:bank[1],sets:results.map(row=>JSON.parse(row.payload))});
 }
 if (path.startsWith(memberPath + '/download/')) {
  if (req.method !== 'GET') return wrongMethod();
  if ((await current()).status !== 'approved') return json({error:'Owner approval is required for this book.'},403);
  const match = /^(study|print)\/(0|[1-9]\d?)$/.exec(path.slice((memberPath + '/download/').length));
  const file = match && files[match[1]];
  const index = match ? Number(match[2]) : -1;
  const pieceSize = 4 * 1024 * 1024;
  if (!file || index * pieceSize >= file[1] || url.search) return json({error:'Unknown book file'},404);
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
 if (path === memberPath + '/request') {
  if (req.method !== 'POST') return wrongMethod();
  const state = await current();
  if (state.status === 'pending' || state.status === 'approved') return json(state);
  if (await limited(db,slug+'-code:'+account.id,10,900)) return json({error:'Too many attempts. Try again in 15 minutes.'},429);
  const body = await readJson(req,512);
  const code = typeof body?.code === 'string' ? body.code.replace(/[ -]/g,'').toLowerCase() : '';
  if (!idPattern.test(code)) return json({error:'Enter the personal code issued for your account.'},400);
  const result = await db.prepare(`UPDATE ${table} SET status='pending', code_hash=NULL, revision=revision+1, updated_at=?, updated_by=? WHERE account_id=? AND status='issued' AND code_hash=? RETURNING status,revision`)
   .bind(new Date().toISOString(),account.id,account.id,await digest(code)).first();
  if (result) return json(result);
  const latest = await current();
  if (latest.status === 'pending' || latest.status === 'approved') return json(latest);
  return json({error:'This code is unavailable for your account.'},403);
 }
 if (path !== ownerPath && !path.startsWith(ownerPath + '/')) return json({error:'Not found'},404);
 if (!isOwner) return json({error:'Forbidden'},403);
 if (path === ownerPath) {
  if (req.method !== 'GET') return wrongMethod();
  const query = (url.searchParams.get('q') || '').trim();
  const after = url.searchParams.get('after') || '';
  const status = url.searchParams.get('status') || '';
  if (query.length > 150 || (after && !idPattern.test(after)) || !['','locked','issued','pending','approved','revoked'].includes(status))
   return json({error:'Invalid member filter'},400);
  const rows = await db.prepare(`SELECT a.id,a.name,a.email,COALESCE(b.status,'locked') AS status,COALESCE(b.revision,0) AS revision
   FROM membership_accounts a LEFT JOIN ${table} b ON b.account_id=a.id
   WHERE a.status='approved' AND a.eligible_for_approval=1 AND a.id>?
    AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)
    AND (?='' OR COALESCE(b.status,'locked')=?)
   ORDER BY a.id LIMIT 51`).bind(after,query,query,query,status,status).all();
  return json({accounts:rows.results.slice(0,50),next:rows.results.length>50?rows.results[49].id:null});
 }
 const action = path.slice(ownerPath.length+1);
 if (!['issue','approve','revoke'].includes(action)) return json({error:'Not found'},404);
 if (req.method !== 'POST') return wrongMethod();
 if (await limited(db,slug+'-owner:'+account.id,120,600)) return json({error:'Too many changes. Try again later.'},429);
 const body = await readJson(req,1024);
 if (!body || !idPattern.test(body.accountId || '') || !Number.isSafeInteger(body.expectedRevision) || body.expectedRevision < 0)
  return json({error:'Select an account and refresh its book status.'},400);
 const target = body.accountId;
 const revision = body.expectedRevision;
 const timestamp = new Date().toISOString();
 const eligible = "EXISTS(SELECT 1 FROM membership_accounts WHERE id=? AND status='approved' AND eligible_for_approval=1)";
 if (action === 'issue') {
  const secret = random(16);
  const codeHash = await digest(secret);
  const changed = revision === 0
   ? await db.prepare(`INSERT INTO ${table}(account_id,status,code_hash,revision,updated_at,updated_by) SELECT ?,'issued',?,1,?,? WHERE `+eligible+" ON CONFLICT(account_id) DO NOTHING RETURNING status,revision")
     .bind(target,codeHash,timestamp,account.id,target).first()
   : await db.prepare(`UPDATE ${table} SET status='issued',code_hash=?,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND status IN ('issued','revoked') AND `+eligible+" RETURNING status,revision")
     .bind(codeHash,timestamp,account.id,target,revision,target).first();
  return changed ? json({...changed,code:secret.toUpperCase().match(/.{4}/g).join('-')}) : unavailable();
 }
 const nextState = action === 'approve' ? 'approved' : 'revoked';
 const allowed = action === 'approve' ? "status='pending'" : "status IN ('issued','pending','approved')";
 const changed = await db.prepare(`UPDATE ${table} SET status=?,code_hash=NULL,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND `+allowed+' AND '+eligible+' RETURNING status,revision')
  .bind(nextState,timestamp,account.id,target,revision,target).first();
 return changed ? json(changed) : unavailable();
}
