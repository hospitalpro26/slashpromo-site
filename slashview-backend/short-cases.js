// Private content handler. The exam router checks the current grant and section policy first.
export async function shortCases(req, env, {json}) {
 const path = new URL(req.url).pathname;
 const db = env.DB;
 const memberPath = '/v1/short-cases';
 const contentRoute = /^\/v1\/short-cases\/content\/(general-examination|cardiovascular|respiratory|abdomen|haematology|endocrinology|nephrology|neurology|rheumatology|eye|dermatology|miscellaneous|data-interpretation|imaging|ecg-foundations|ecg-tracings|pictures|instruments|system-hepatobiliary|system-gastrointestinal|system-peripheral-vascular|system-lymphatic|system-neuromuscular|system-pleural|system-valvular|system-thyroid|system-renal-urinary|system-retinal|system-congenital-heart|system-rhythm-conduction|system-obstructive-airways|system-anaemia-marrow|system-pituitary-adrenal|system-diabetes|system-cranial-nerves|system-movement-ataxia|system-inflammatory-arthritis|system-inflammatory-skin|system-examination-foundations|system-myocardial-pericardial|system-lung-parenchyma|system-thoracic-imaging|system-abdominal-findings|system-haemostasis|system-central-neurology|system-autoimmune-vasculitis|system-bone-joint|system-genetic-endocrine|system-skin-infections|system-skin-hair|system-head-neck-signs|system-ecg-interpretation|system-csf-imaging|system-bedside-instruments)\.html$/.exec(path);
 const topicIndex = path === memberPath + '/topics';
 if (contentRoute || topicIndex) {
  if (req.method !== 'GET') return json({error:'Method not allowed'},405);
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
 return json({error:'Not found'},404);
}
