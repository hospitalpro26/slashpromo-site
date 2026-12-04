// Print private D1 staging SQL for a chapter; keep the SQL and input outside the repository.
// Load the SQL in the existing Slashview auth D1 with its normal administrator credentials.
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {basename} from 'node:path';
// The optional ID preserves the previous single-argument Cardiovascular import.
const chapters = ['general-examination','cardiovascular','respiratory','abdomen',
 'haematology','endocrinology','nephrology','neurology','rheumatology',
 'eye','dermatology','miscellaneous','data-interpretation','imaging',
 'ecg-foundations','ecg-tracings','pictures','instruments',
 'system-hepatobiliary','system-gastrointestinal','system-peripheral-vascular','system-lymphatic','system-neuromuscular',
 'system-pleural','system-valvular','system-thyroid','system-renal-urinary','system-retinal',
 'system-congenital-heart','system-rhythm-conduction','system-obstructive-airways',
 'system-anaemia-marrow','system-pituitary-adrenal','system-diabetes',
 'system-cranial-nerves','system-movement-ataxia','system-inflammatory-arthritis',
 'system-inflammatory-skin',
 'system-examination-foundations','system-myocardial-pericardial','system-lung-parenchyma',
 'system-thoracic-imaging','system-abdominal-findings','system-haemostasis',
 'system-central-neurology','system-autoimmune-vasculitis','system-bone-joint',
 'system-genetic-endocrine','system-skin-infections','system-skin-hair',
 'system-head-neck-signs','system-ecg-interpretation','system-csf-imaging',
 'system-bedside-instruments'];
const inputName = basename(process.argv[2] || '');
const indexName = 'short-case-topics.json';
const isIndex = inputName === indexName;
const chapter = process.argv[3] ?? chapters.find(id => inputName === id + '.html') ?? 'cardiovascular';
if (![3,4].includes(process.argv.length) || !chapters.includes(chapter) || (isIndex && process.argv[3]) || (!isIndex && inputName.endsWith('.json')))
 throw Error('Pass chapter.html and an optional chapter ID, or the private short-case-topics.json file.');
const fileName = isIndex ? indexName : chapter + '.html';
const bytes=readFileSync(process.argv[2]);
if (!bytes.length || bytes.length > 64*1024*1024) throw Error('Chapter must be between 1 byte and 64 MiB');
if (isIndex) {
 if (bytes.length > 1024*1024) throw Error('Topic index exceeds the Android reader limit of 1 MiB');
 const index = JSON.parse(bytes);
 if (!Array.isArray(index.chapters) || index.chapters.length !== chapters.length) throw Error('Topic index must include all chapters');
 const remaining = new Set(chapters);
 for (const entry of index.chapters) {
  if (!remaining.delete(entry.id) || !Array.isArray(entry.topics) || !entry.topics.length) throw Error('Unknown, duplicate or empty chapter in topic index');
  const anchors = new Set();
  for (const {anchor,title,pages} of entry.topics) {
   if (typeof anchor !== 'string' || !/^[A-Za-z0-9_-]{1,100}$/.test(anchor) || anchors.has(anchor) ||
       typeof title !== 'string' || !title.trim() || typeof pages !== 'string' || !pages.trim()) throw Error('Invalid topic in '+entry.id);
   anchors.add(anchor);
  }
 }
}
const version=createHash('sha256').update(bytes).digest('hex');
const size=49152;
const parts=Math.ceil(bytes.length/size);
for (let part=0;part<parts;part++) {
 const chunk=bytes.subarray(part*size,(part+1)*size);
 // The encoder emits only hexadecimal or standard base64 alphabet in interpolated strings.
 process.stdout.write(`INSERT INTO short_case_content_chunks(version,part,data,byte_count) VALUES ('${version}',${part},'${chunk.toString('base64')}',${chunk.length}) ON CONFLICT(version,part) DO NOTHING;\n`);
}
process.stdout.write(`INSERT INTO short_case_content(file,version,parts,byte_count) SELECT '${fileName}','${version}',${parts},${bytes.length} WHERE (SELECT COUNT(*)=${parts} AND SUM(byte_count)=${bytes.length} AND MIN(part)=0 AND MAX(part)=${parts-1} FROM short_case_content_chunks WHERE version='${version}') ON CONFLICT(file) DO UPDATE SET version=excluded.version,parts=excluded.parts,byte_count=excluded.byte_count;\n`);
process.stderr.write(`Private chapter SHA-256 ${version}; ${parts} parts; ${bytes.length} bytes.\n`);
