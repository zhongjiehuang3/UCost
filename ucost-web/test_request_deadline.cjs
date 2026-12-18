const assert = require('node:assert/strict');
const { run } = require('./request-deadline.js');
(async () => {
  let count = 0,
    signal;
  const stages = [];
  await assert.rejects(
    run(
      s => {
        count++;
        signal = s;
        return new Promise(() => {});
      },
      { mutation: true, deadlineMillis: 25, waitingMillis: 5, progress: s => stages.push(s) }
    ),
    e => e.code === 'OUTCOME_UNKNOWN' && e.outcomeUnknown === true
  );
  assert.equal(count, 1);
  assert.equal(signal.aborted, true);
  assert.deepEqual(stages, ['sending', 'waiting', 'finished']);
  await assert.rejects(
    run(() => new Promise(() => {}), { deadlineMillis: 10, waitingMillis: 2 }),
    e => e.code === 'READ_TIMEOUT' && e.outcomeUnknown === false
  );
  assert.equal(await run(async () => 42, { deadlineMillis: 20 }), 42);
  await assert.rejects(
    run(
      async () => {
        throw new TypeError('offline');
      },
      { mutation: true }
    ),
    e => e.code === 'OUTCOME_UNKNOWN'
  );
  // Deadline covers body consumption as part of task, not just response headers.
  await assert.rejects(
    run(
      async () => {
        await Promise.resolve('headers');
        return new Promise(() => {});
      },
      { mutation: true, deadlineMillis: 10 }
    ),
    e => e.code === 'OUTCOME_UNKNOWN'
  );
  console.log(
    'PASS request deadlines, staged feedback, unknown mutation outcome, read distinction, no retry, stalled body'
  );
})().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
