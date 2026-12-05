export async function shortCases(req, env, account, isOwner, helpers) {
 const {json, readJson, limited, random, digest} = helpers;
 const db = env.DB;
 const url = new URL(req.url);
 const path = url.pathname;
 const ownerPath = '/v1/owner/short-cases';
 const memberPath = '/v1/short-cases';
 const idPattern = /^[a-f0-9]{32}$/;
 const unavailable = () => json({error:'Book access changed. Refresh and try again.'},409);
 const wrongMethod = () => json({error:'Method not allowed'},405);
 const current = async () => await db.prepare('SELECT status,revision FROM short_case_access WHERE account_id=?')
  .bind(account.id).first() || {status:'locked', revision:0};

 if (path === memberPath + '/access') {
  if (req.method !== 'GET') return wrongMethod();
  const state = await current();
  return json(state.status === 'approved' ? {...state, accountId:account.id} : state);
 }
 if (path === memberPath + '/request') {
  if (req.method !== 'POST') return wrongMethod();
  const state = await current();
  if (state.status === 'pending' || state.status === 'approved') return json(state);
  if (await limited(db,'short-cases-code:'+account.id,10,900)) return json({error:'Too many attempts. Try again in 15 minutes.'},429);
  const body = await readJson(req,512);
  const code = typeof body?.code === 'string' ? body.code.replace(/[ -]/g,'').toLowerCase() : '';
  if (!idPattern.test(code)) return json({error:'Enter the personal code issued for your account.'},400);
  const result = await db.prepare("UPDATE short_case_access SET status='pending', code_hash=NULL, revision=revision+1, updated_at=?, updated_by=? WHERE account_id=? AND status='issued' AND code_hash=? RETURNING status,revision")
   .bind(new Date().toISOString(),account.id,account.id,await digest(code)).first();
  if (result) return json(result);
  const latest = await current();
  if (latest.status === 'pending' || latest.status === 'approved') return json(latest);
  return json({error:'This code is unavailable for your account.'},403);
 }
 const contentRoute = /^\/v1\/short-cases\/content\/(general-examination|cardiovascular|respiratory|abdomen|haematology|endocrinology|nephrology|neurology|rheumatology|eye|dermatology|miscellaneous|data-interpretation|imaging|ecg-foundations|ecg-tracings|pictures|instruments|system-hepatobiliary|system-gastrointestinal|system-peripheral-vascular|system-lymphatic|system-neuromuscular|system-pleural|system-valvular|system-thyroid|system-renal-urinary|system-retinal|system-congenital-heart|system-rhythm-conduction|system-obstructive-airways|system-anaemia-marrow|system-pituitary-adrenal|system-diabetes|system-cranial-nerves|system-movement-ataxia|system-inflammatory-arthritis|system-inflammatory-skin|system-examination-foundations|system-myocardial-pericardial|system-lung-parenchyma|system-thoracic-imaging|system-abdominal-findings|system-haemostasis|system-central-neurology|system-autoimmune-vasculitis|system-bone-joint|system-genetic-endocrine|system-skin-infections|system-skin-hair|system-head-neck-signs|system-ecg-interpretation|system-csf-imaging|system-bedside-instruments)\.html$/.exec(path);
 const topicIndex = path === memberPath + '/topics';
 if (contentRoute || topicIndex) {
  if (req.method !== 'GET') return wrongMethod();
  if ((await current()).status !== 'approved') return json({error:'Owner approval required'},403);
  const book = await db.prepare('SELECT version,parts,byte_count FROM short_case_content WHERE file=?')
   .bind(topicIndex ? 'short-case-topics.json' : contentRoute[1] + '.html').first();
  if (!book) return json({error:topicIndex ? 'The topic index is not available yet.' : 'The approved chapter is not available yet.'},503);
  let next = 0;
  let transferred = 0;
  const stream = new ReadableStream({
   async pull(controller) {
    // Keep only a small batch in memory while streaming the immutable version.
    const batch = await db.prepare('SELECT part,data,byte_count FROM short_case_content_chunks WHERE version=? AND part>=? ORDER BY part LIMIT 32')
     .bind(book.version,next).all();
    if (!batch.results.length) throw Error('Incomplete private chapter');
    for (const row of batch.results) {
     if (row.part !== next || next >= book.parts) throw Error('Incomplete private chapter');
     const bytes = typeof Uint8Array.fromBase64 === 'function' ? Uint8Array.fromBase64(row.data) : Uint8Array.from(atob(row.data), c => c.charCodeAt(0));
     if (bytes.byteLength !== row.byte_count) throw Error('Incomplete private chapter');
     controller.enqueue(bytes);
     transferred += bytes.byteLength;
     next++;
    }
    if (next === book.parts) {
     if (transferred !== book.byte_count) throw Error('Incomplete private chapter');
     controller.close();
    }
   }
  });
  return new Response(stream,{headers:{
   'Content-Type':topicIndex ? 'application/json; charset=utf-8' : 'text/html; charset=utf-8','Cache-Control':'no-store',
   'X-Slashview-Chapter-Bytes':String(book.byte_count),
   'X-Slashview-Chapter-SHA256':book.version,
   'X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer',
   'Content-Security-Policy':"sandbox; default-src 'none'; img-src data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'"
  }});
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
   FROM membership_accounts a LEFT JOIN short_case_access b ON b.account_id=a.id
   WHERE a.status='approved' AND a.eligible_for_approval=1 AND a.id>?
    AND (?='' OR instr(lower(a.name),lower(?))>0 OR instr(lower(a.email),lower(?))>0)
    AND (?='' OR COALESCE(b.status,'locked')=?)
   ORDER BY a.id LIMIT 51`).bind(after,query,query,query,status,status).all();
  return json({accounts:rows.results.slice(0,50),next:rows.results.length>50?rows.results[49].id:null});
 }
 const action = path.slice(ownerPath.length+1);
 if (!['issue','approve','revoke'].includes(action)) return json({error:'Not found'},404);
 if (req.method !== 'POST') return wrongMethod();
 if (await limited(db,'short-cases-owner:'+account.id,120,600)) return json({error:'Too many changes. Try again later.'},429);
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
   ? await db.prepare("INSERT INTO short_case_access(account_id,status,code_hash,revision,updated_at,updated_by) SELECT ?,'issued',?,1,?,? WHERE "+eligible+" ON CONFLICT(account_id) DO NOTHING RETURNING status,revision")
     .bind(target,codeHash,timestamp,account.id,target).first()
   : await db.prepare("UPDATE short_case_access SET status='issued',code_hash=?,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND status IN ('issued','revoked') AND "+eligible+" RETURNING status,revision")
     .bind(codeHash,timestamp,account.id,target,revision,target).first();
  return changed ? json({...changed,code:secret.toUpperCase().match(/.{4}/g).join('-')}) : unavailable();
 }
 const nextState = action === 'approve' ? 'approved' : 'revoked';
 const allowed = action === 'approve' ? "status='pending'" : "status IN ('issued','pending','approved')";
 const changed = await db.prepare('UPDATE short_case_access SET status=?,code_hash=NULL,revision=revision+1,updated_at=?,updated_by=? WHERE account_id=? AND revision=? AND '+allowed+' AND '+eligible+' RETURNING status,revision')
  .bind(nextState,timestamp,account.id,target,revision,target).first();
 return changed ? json(changed) : unavailable();
}
