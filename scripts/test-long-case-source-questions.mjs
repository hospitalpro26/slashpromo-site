import assert from 'node:assert/strict';
import fs from 'node:fs';
const stations = JSON.parse(fs.readFileSync('android/app/src/main/assets/toacs-clinicalrespsectionb.json', 'utf8'));
const expected = {
  "SV-LONG-RESP-B-002": [
    "What are your differential diagnoses?",
    "Why not this is COPD?",
    "What investigations should be done in chronic bronchitis?",
    "What is chronic bronchitis?",
    "What are the causes of chronic bronchitis?",
    "What are the presentations of chronic bronchitis?",
    "What are the complications of chronic bronchitis?",
    "How to treat chronic bronchitis?",
    "What are the indications of long-term domiciliary oxygen therapy in COPD?",
    "How to treat acute exacerbations?",
    "How to differentiate between emphysema and chronic bronchitis?"
  ],
  "SV-LONG-RESP-B-003": [
    "Why it is COPD?",
    "What are the differential diagnoses of COPD?",
    "Why not this is a case of chronic bronchitis?",
    "What is the basic difference between bronchial asthma and COPD?",
    "How to confirm your diagnosis?",
    "What are the findings in spirometry?",
    "What investigations should be done in COPD?",
    "What is COPD?",
    "What are the mechanisms of airflow limitation in COPD?",
    "What are the presentations of COPD?",
    "What are the systemic features in COPD?",
    "What are the risk factors or causes of COPD?",
    "What organisms are associated with acute exacerbation of COPD?",
    "What are the complications of COPD?",
    "What are the stages or classification of COPD?",
    "How to manage COPD?",
    "How domiciliary oxygen is given? What is the aim of the therapy?",
    "What is the role of inhaled steroid in COPD?",
    "What is the role of oral steroid in COPD? What are the indications of steroid in COPD?",
    "What is the prognosis of COPD?",
    "How to manage acute exacerbation of COPD (type II respiratory failure)?",
    "Why low concentration O2 given in COPD? Or what happens when high flow O2 given?",
    "What are the discharge criteria of COPD patient?"
  ]
};
assert.deepEqual(stations.map(s => s.id), Array.from({length: 15}, (_, i) => 'SV-LONG-RESP-B-' + String(i + 1).padStart(3, '0')));
const rest = JSON.parse(fs.readFileSync('scripts/fixtures/respiratory-original-questions.json', 'utf8'));
for (const [id, fixture] of Object.entries(rest)) expected[id] = fixture.questions;
for (const [id, questions] of Object.entries(expected)) {
 const station = stations.find(s => s.id === id);
 assert.deepEqual(station.questions.slice(3).map(q => q.question), questions, `${id}: preserve original wording and order`);
 assert(station.questions.every(q => q.answer.trim().length > 0));
 assert(station.questions.every(q => !/[\u0000-\u0008\u000b\u000c\u000e-\u001f]/.test(q.answer)));
}
const ui = fs.readFileSync('android/app/src/main/java/com/slashpromo/app/LibraryActivity.java', 'utf8');
assert(ui.includes('prompt.setTextColor(0xffb42318)'));
assert(ui.includes('answer.setTextColor(0xff144ba1)'));
assert(ui.includes('category.isLongCase()'));
assert(ui.includes('body.addView(reveal)'));
console.log('PASS original Station 2 and 3 question wording, sequence, answer integrity and reveal styling');

assert.equal(Object.keys(rest).length, 12);
assert.equal(Object.values(rest).reduce((sum, f) => sum + f.questions.length, 0), 234);
assert(!JSON.stringify(stations).includes('CHAPTER'));
assert(ui.includes('Download material update'));
assert(ui.includes('Install material update'));
assert(ui.includes('checkCategoryUpdates'));
assert(ui.includes('Section B · Respiratory System'));
console.log('PASS all 15 respiratory cases, 234 additional original questions, and section update controls');
