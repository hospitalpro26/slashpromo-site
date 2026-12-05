import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const a=read('android/app/src/main/java/com/slashpromo/app/LongCaseBookActivity.java');
const b=read('slashview-backend/long-cases.js');
const expansion=read('slashview-backend/long-case-expansion.js');
const packs=JSON.parse(expansion.slice(expansion.indexOf('export const additionalPractice = ')+'export const additionalPractice = '.length).trim().replace(/;$/,''));
const original=(name,next)=>JSON.parse(b.slice(b.indexOf('const '+name+' = ')+('const '+name+' = ').length,b.indexOf(';',b.indexOf('const '+name+' = '))).trim());
// The original two collections use literal JSON and remain unchanged. Extract through the next declaration.
const extract=name=>{
 const start=b.indexOf('const '+name+' = ')+('const '+name+' = ').length;
 const end=b.indexOf(';\n',start);
 return JSON.parse(b.slice(start,end));
};
const all=[extract('respiratoryPractice'),extract('cardiovascularPractice'),...Object.values(packs)];
const caseNames=Array.from(a.match(/String\[\] CASES=\{([\s\S]*?)\};/)[1].matchAll(/"((?:[^"\\]|\\.)*)"/g),m=>JSON.parse('"'+m[1]+'"'));
const pages=key=>a.match(new RegExp('int\\[\\] '+key+'=\\{([^}]+)\\}'))[1].split(',').map(Number);
assert.equal(all.length,11);
assert.deepEqual(all.map(g=>g.cases.length),[15,17,7,9,7,7,14,10,9,13,4]);
const cases=all.flatMap(g=>g.cases);
assert.equal(cases.length,112);
assert.equal(cases.reduce((n,c)=>n+c.questions.length,0),672);
assert.deepEqual(caseNames,cases.map(c=>c.title),'Android and backend case titles/order differ');
const start=pages('START'),end=pages('END');
assert.equal(start.length,112);assert.equal(end.length,112);
for(let i=32;i<112;i++){
 assert.equal(start[i],cases[i].printedStart);
 assert.equal(end[i],cases[i].printedEnd);
}
assert.ok(all.every(g=>JSON.stringify(g).length<250000));
assert.ok(a.includes('Search all case titles')&&a.includes('group.path')&&a.includes('group.id'));
console.log('PASS 11 systems, 112 case titles, 672 questions, exact new printed page ranges and separate pack sizes');
