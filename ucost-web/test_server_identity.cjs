const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(require('node:path').join(__dirname, 'server-identity.js'), 'utf8');
const settle = () => new Promise(resolve => setImmediate(resolve));

async function run(fetcher) {
  const classes = new Set();
  const badge = {
    textContent: '',
    dataset: {},
    classList: {
      toggle(key, on) {
        if (on) classes.add(key);
        else classes.delete(key);
      },
      contains: key => classes.has(key),
    },
  };
  const calls = [];
  let pageshow;
  vm.runInNewContext(source, {
    document: {
      querySelector: () => null,
      getElementById: id => {
        assert.equal(id, 'serverIdentity');
        return badge;
      },
    },
    window: {
      addEventListener: (event, listener) => {
        assert.equal(event, 'pageshow');
        pageshow = listener;
      },
    },
    AbortSignal,
    fetch: async (path, options) => {
      calls.push({ path, options });
      return fetcher();
    },
  });
  await settle();
  return { badge, calls, pageshow };
}

(async () => {
  for (const serverId of [1, 2, 3]) {
    const { badge, calls } = await run(() => ({ ok: true, json: async () => ({ serverId }) }));
    assert.equal(badge.textContent, `Connected to server ${serverId}`);
    assert.equal(badge.dataset.serverId, String(serverId));
    assert.equal(badge.classList.contains('is-connected'), true);
    assert.equal(calls[0].path, 'api/server');
    assert.equal(calls[0].options.cache, 'no-store');
    assert.equal(calls[0].options.credentials, 'omit');
  }
  for (const result of [
    {},
    { serverId: 0 },
    { serverId: -1 },
    { serverId: 4 },
    { serverId: 10 },
    { serverId: '1' },
    { serverId: '3' },
    { serverId: 1.5 },
    { serverId: null },
  ]) {
    const { badge } = await run(() => ({ ok: true, json: async () => result }));
    assert.equal(badge.textContent, 'Server unavailable');
    assert.equal(badge.dataset.serverId, undefined);
    assert.equal(badge.classList.contains('is-connected'), false);
  }
  for (const fetcher of [
    () => {
      throw Error('offline');
    },
    () => ({ ok: false }),
    () => ({
      ok: true,
      json: async () => {
        throw Error('invalid JSON');
      },
    }),
  ]) {
    const { badge } = await run(fetcher);
    assert.equal(badge.textContent, 'Server unavailable');
    assert.equal(badge.dataset.serverId, undefined);
    assert.equal(badge.classList.contains('is-connected'), false);
  }
  let current = 1;
  const restored = await run(() => ({ ok: true, json: async () => ({ serverId: current }) }));
  current = 2;
  restored.pageshow({ persisted: true });
  await settle();
  assert.equal(restored.badge.textContent, 'Connected to server 2');
  current = 3;
  restored.pageshow({ persisted: true });
  await settle();
  assert.equal(restored.badge.textContent, 'Connected to server 3');
  assert.equal(restored.badge.dataset.serverId, '3');
  console.log(
    'PASS: live server identity, no guessed fallback, no cookies/cache, browser restore refresh'
  );
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
