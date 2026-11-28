// Release validation for the approved, bundled X-ray station pack.
// This script does not approve clinical content or modify any user data.
import {readFile,readdir} from 'node:fs/promises';
import {createHash} from 'node:crypto';
const root=new URL('../',import.meta.url);
const assets=new URL('android/app/src/main/assets/',root);
const manifest=JSON.parse(await readFile(new URL('android/xray-sources.json',root),'utf8'));
const stations=JSON.parse(await readFile(new URL('toacs-xray.json',assets),'utf8'));
const fail=m=>{throw Error(m)};
if(!Array.isArray(manifest)||manifest.length!==30||!Array.isArray(stations)||stations.length!==30)fail('Expected exactly 30 approved radiographs and stations');
const ids=new Set(), paths=new Set(), hashes=new Set();
for(const station of stations){
  if(!/^SV-TOACS-XR-\d{3}$/.test(station.id)||ids.has(station.id))fail('Duplicate or invalid station ID');
  ids.add(station.id);
  if(station.status!=='clinical_review_complete')fail('Clinical review missing: '+station.id);
  const s=manifest.find(x=>x.stationId===station.id);
  if(!s||s.clinicalReview!=='complete'||s.privacyReview!=='complete'||s.licenseReview!=='complete'||!s.reviewedBy||!s.reviewedAt)fail('Review evidence missing: '+station.id);
  const path=station.xrayImage;
  if(!/^xray\/[A-Za-z0-9_-]+\.(jpg|png|webp)$/.test(path)||paths.has(path)||s.file!==path)fail('Invalid or duplicate image path');
  paths.add(path);
  if(!s.author||!s.license||!s.source||!s.licenseUrl||!s.adaptation||!station.xrayCredit)fail('Attribution missing: '+station.id);
  if(!station.xrayCredit.includes(s.author)||!station.xrayCredit.includes(s.license)||!station.xrayCredit.includes(s.source))fail('Displayed attribution mismatch: '+station.id);
  const bytes=await readFile(new URL(path,assets));
  const hash=createHash('sha256').update(bytes).digest('hex');
  if(bytes.length!==s.bytes||hash!==s.sha256||hashes.has(hash))fail('Image integrity or duplication: '+station.id);
  hashes.add(hash);
  const ext=path.split('.').pop();
  const signature=ext==='jpg'?bytes[0]===255&&bytes[1]===216:ext==='png'?bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])):bytes.toString('ascii',0,4)==='RIFF'&&bytes.toString('ascii',8,12)==='WEBP';
  if(!signature)fail('Invalid image signature: '+station.id);
  if(!Array.isArray(station.questions)||station.questions.length!==3||station.questions.some(q=>!q.question||!q.answer||!Number.isInteger(q.marks)||q.marks<=0)||station.questions.reduce((sum,q)=>sum+q.marks,0)!==10||station.totalMarks!==10)fail('Invalid question bank: '+station.id);
  if(!station.scenario||!Array.isArray(station.findings)||!Array.isArray(station.learningPoints))fail('Missing station content: '+station.id);
}
const disk=await readdir(new URL('xray/',assets));
if(disk.length!==paths.size||disk.some(f=>!paths.has('xray/'+f)))fail('Unexpected bundled image files');
console.log('Verified 30 reviewed X-ray stations, offline image hashes and attribution.');
