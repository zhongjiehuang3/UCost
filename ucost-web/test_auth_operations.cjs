const { test } = require('node:test');
const assert = require('node:assert/strict');
const operations = require('./auth-operations.js');
const first = '11111111-1111-4111-8111-111111111111',
  second = '22222222-2222-4222-8222-222222222222';
function storage() {
  const values = new Map();
  return {
    getItem: k => values.get(k) || null,
    setItem: (k, v) => values.set(k, v),
    removeItem: k => values.delete(k),
    values,
  };
}
test('unknown account result retains one ID across retries and reloads without storing credentials', () => {
  const s = storage();
  assert.equal(
    operations.reserve(s, 'login', 'alice', () => first),
    first
  );
  assert.equal(
    operations.reserve(s, 'login', 'alice', () => second),
    first
  );
  assert.deepEqual([...s.values.values()], [first]);
  assert.ok(!JSON.stringify([...s.values]).includes('password'));
});
test('late result cannot clear a new operation or another action/user', () => {
  const s = storage();
  operations.reserve(s, 'login', 'alice', () => first);
  operations.complete(s, 'login', 'alice', second);
  assert.equal(
    operations.reserve(s, 'login', 'alice', () => second),
    first
  );
  operations.reserve(s, 'register', 'alice', () => second);
  operations.complete(s, 'login', 'alice', first);
  assert.equal(
    operations.reserve(s, 'login', 'alice', () => first),
    first
  );
  assert.equal(
    operations.reserve(s, 'register', 'alice', () => first),
    second
  );
});
test('only an acknowledged matching result retires the pending request', () => {
  const s = storage();
  operations.reserve(s, 'password', 'generation-a', () => first);
  operations.complete(s, 'password', 'generation-a', first);
  assert.equal(
    operations.reserve(s, 'password', 'generation-a', () => second),
    second
  );
});
