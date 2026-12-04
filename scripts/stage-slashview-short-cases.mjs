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
 'system-hepatobiliary','system-gastrointestinal','system-peripheral-vascular','system-lymphatic','system-neuromuscular'];
const inputName = basename(process.argv[2] || '');
const chapter = process.argv[3] ?? chapters.find(id => inputName === id + '.html') ?? 'cardiovascular';
if (![3,4].includes(process.argv.length) || !chapters.includes(chapter))
 throw Error('Usage: node scripts/stage-slashview-short-cases.mjs /private/path/chapter.html [' + chapters.join('|') + '] > /private/path/short-cases.sql');
const bytes=readFileSync(process.argv[2]);
if (!bytes.length || bytes.length > 64*1024*1024) throw Error('Chapter must be between 1 byte and 64 MiB');
const version=createHash('sha256').update(bytes).digest('hex');
const size=49152;
const parts=Math.ceil(bytes.length/size);
for (let part=0;part<parts;part++) {
 const chunk=bytes.subarray(part*size,(part+1)*size);
 // The encoder emits only hexadecimal or standard base64 alphabet in interpolated strings.
 process.stdout.write(`INSERT INTO short_case_content_chunks(version,part,data,byte_count) VALUES ('${version}',${part},'${chunk.toString('base64')}',${chunk.length}) ON CONFLICT(version,part) DO NOTHING;\n`);
}
process.stdout.write(`INSERT INTO short_case_content(file,version,parts,byte_count) SELECT '${chapter}.html','${version}',${parts},${bytes.length} WHERE (SELECT COUNT(*)=${parts} AND SUM(byte_count)=${bytes.length} AND MIN(part)=0 AND MAX(part)=${parts-1} FROM short_case_content_chunks WHERE version='${version}') ON CONFLICT(file) DO UPDATE SET version=excluded.version,parts=excluded.parts,byte_count=excluded.byte_count;\n`);
process.stderr.write(`Private chapter SHA-256 ${version}; ${parts} parts; ${bytes.length} bytes.\n`);
