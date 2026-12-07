import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import vm from 'node:vm';
const html = readFileSync(new URL('../android/app/src/main/res/raw/smart_monitor_dashboard.html', import.meta.url), 'utf8');
const source = html.match(/<script id="simulator">([\s\S]*?)<\/script>/)[1];
const model = vm.runInNewContext(source + '\nMonitor');
for (const source of ['esp32', 'wifi', 'live', '', null]) {
  assert.throws(() => model.demoSample({type:'sensing_update', source, timestamp:0, classification:{presence:true}}));
}
let state = model.step(model.empty('rest'), 'start', false);
assert.equal(state.phase, 'stopped');
state = model.step(state, 'start', true);
for (let index = 0; index < 120; index++) state = model.step(state, 'tick', true);
assert.equal(state.history.length, 60);
assert.ok(state.history.every(frame => frame.source === 'simulated' && frame.present && frame.hr >= 58 && frame.hr <= 96 && frame.rr >= 12 && frame.rr <= 24));
assert.ok(new Set(state.history.map(frame => frame.hr)).size > 1);
state = model.step(state, 'pause', true);
assert.deepEqual(model.step(state, 'tick', true), state);
assert.equal(model.step(state, 'start', true).seconds, 120);
for (const event of ['tick', 'start']) assert.equal(model.step(state, event, false).history.length, 0);
assert.equal(model.step(state, 'stop', true).seconds, 0);
for (const scenario of ['empty', 'motion', 'auto']) {
  let demo = model.step(model.empty(scenario), 'start', true);
  for (let t=0;t<60;t++) demo = model.step(demo, 'tick', true);
  assert.ok(demo.history.filter(f => !f.present || f.activity === 'Moving').every(f => f.hr === null && f.rr === null));
  if (scenario === 'auto') {
    assert.equal(new Set(demo.history.map(f => f.activity)).size, 3);
    assert.ok(model.trend(demo.history, 'rr', 60, 12, 24).split('M').length > 2);
  } else assert.equal(model.trend(demo.history, 'hr', 30, 58, 96), '');
}
console.log('Smart Monitor simulation, controls, provenance, trend gaps and consent checks passed');

const frozen = state.history;
const latest = model.reviewWindow(frozen, 60, null);
assert.equal(latest.frames[latest.index].seconds, 119);
const earliest = model.reviewWindow(frozen, 60, 0);
assert.equal(earliest.frames[earliest.index].seconds, 60);
const shorter = model.reviewWindow(frozen, 30, 60);
assert.equal(shorter.frames[shorter.index].seconds, 90);
const selected = model.reviewWindow(frozen, 30, 100);
assert.deepEqual(selected.frames[selected.index], frozen[40]);
assert.equal(model.reviewWindow([], 30, 44).index, -1);
assert.equal(model.reviewWindow([frozen[0]], 30, 100).index, 0);
assert.equal(model.reviewWindow(frozen, 60, 999).index, 59);
assert.equal(state.phase, 'paused');
assert.equal(state.seconds, 120);
console.log('Replay selects the correct recorded second and stays inside the visible window');

let interrupted = model.step(model.empty('rest'), 'start', true);
const advance = (event) => { interrupted = model.step(interrupted, event, true); };
advance('tick');
advance('drop');
for (let i = 0; i < 10; i++) advance('tick');
advance('tick');
const recorded = interrupted.history;
assert.equal(recorded.length, 12);
assert.ok(recorded[0].hr && recorded[11].rr);
assert.ok(recorded.slice(1,11).every(f => f.signalLost && f.present === null && f.hr === null && f.rr === null));
for (const [key, min, max] of [['hr',58,96],['rr',12,24]]) {
  const path = model.trend(recorded, key, 30, min, max);
  assert.equal(path.match(/M/g).length, 2);
  assert.ok(!path.includes('L'));
}
assert.equal(model.reviewWindow(recorded, 30, 5).frames[5].signalLost, true);
advance('drop'); advance('tick'); advance('pause'); advance('tick');
assert.equal(interrupted.missingSeconds, 9);
advance('start'); advance('restore'); advance('tick');
assert.ok(interrupted.history.at(-1).hr);
advance('drop'); advance('tick');
assert.equal(model.step(interrupted, 'tick', false).missingSeconds, 0);
advance('stop');
assert.equal(interrupted.history.length, 0);
console.log('Ten-second signal loss, early restoration, replay gaps, pause and consent cleanup passed');
