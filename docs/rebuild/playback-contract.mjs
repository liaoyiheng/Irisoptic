import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const fixture = JSON.parse(readFileSync(new URL('./fixtures/playback-contract.json', import.meta.url), 'utf8'));
const [mode, capture] = process.argv.slice(2);

try {
  if (mode === 'preview') {
    console.log(JSON.stringify(fixture.initial));
    for (const { expected } of fixture.steps) console.log(JSON.stringify(expected));
  } else if (mode === 'check' && capture) {
    const actual = JSON.parse(readFileSync(capture, 'utf8'));
    assert.deepEqual(actual.initial, fixture.initial, 'initial state');
    assert.equal(actual.steps.length, fixture.steps.length, 'step count');
    for (const [index, { input, expected, commits }] of fixture.steps.entries()) {
      const context = `step ${index + 1} (${input.type})`;
      assert.deepEqual(actual.steps[index].state, expected, `${context} state`);
      assert.deepEqual(actual.steps[index].commits, commits, `${context} commits`);
    }
    assert.deepEqual(actual.lineSwitchCases, fixture.lineSwitchCases.map(test => test.expected), 'line switch cases');
    console.log(`PASS: ${fixture.steps.length} playback steps and ${fixture.lineSwitchCases.length} line switches`);
  } else {
    throw new Error('Use preview, or check <capture.json>');
  }
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
