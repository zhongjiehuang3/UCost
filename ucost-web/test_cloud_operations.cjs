const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const operations = require('./cloud-operations.js');
const records = new Map();
const storage = {
  getItem: key => records.get(key) || null,
  setItem: (key, value) => records.set(key, value),
  removeItem: key => records.delete(key),
};
const first = { shardId: 1, id: '7', generation: crypto.randomUUID() };
const reused = { ...first, generation: crypto.randomUUID() };
const anotherShard = { ...first, shardId: 2 };
const payload = { meta: { company: 'original' }, products: [] };
const pending = operations.prepare(storage, first, 3, payload, () => crypto.randomUUID());
payload.meta.company = 'changed after dispatch';
assert.equal(operations.read(storage, first).data.meta.company, 'original');
assert.deepEqual(
  operations.prepare(storage, first, 9, payload, () => {
    throw Error('must retain operation id');
  }),
  pending
);
assert.equal(operations.read(storage, reused), null);
assert.equal(operations.read(storage, anotherShard), null);
operations.clear(storage, first, crypto.randomUUID());
assert.equal(operations.read(storage, first).operationId, pending.operationId);
operations.clear(storage, first, pending.operationId);
assert.equal(operations.read(storage, first), null);
assert.throws(
  () =>
    operations.prepare(
      {
        ...storage,
        setItem: () => {
          throw Error('storage unavailable');
        },
      },
      first,
      0,
      payload,
      () => crypto.randomUUID()
    ),
  /storage unavailable/
);
assert.throws(() => operations.read(storage, { ...first, generation: 'missing' }));
console.log(
  'PASS: pending save survives retry, freezes payload, separates generations/shards, requires durable browser receipt'
);
