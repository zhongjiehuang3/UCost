'use strict';
const { test } = require('node:test'),
  assert = require('node:assert/strict'),
  fs = require('node:fs'),
  vm = require('node:vm'),
  crypto = require('node:crypto');
const ops = require('./cloud-operations.js');
const src = fs.readFileSync(require('node:path').join(__dirname, 'app.js'), 'utf8');
const start = src.indexOf("$('cloudSave').addEventListener('click',async()=>{"),
  end = src.indexOf("$('cookieSettings').addEventListener", start);
assert(start >= 0 && end > start);
const fn = src.slice(start, end);
function fixture(prior, err) {
  const owner = { id: '7', shardId: 1, generation: crypto.randomUUID() },
    pending = {
      operationId: crypto.randomUUID(),
      revision: 3,
      data: { meta: {}, products: [], materials: [], labor: [], extras: [], pools: [] },
    },
    m = new Map(),
    storage = {
      getItem: k => m.get(k) || null,
      setItem: (k, v) => m.set(k, v),
      removeItem: k => m.delete(k),
    },
    events = [],
    alerts = [];
  ops.prepare(storage, owner, pending.revision, pending.data, () => pending.operationId);
  let click;
  const ctx = {
    $: () => ({
      addEventListener: (n, f) => {
        click = f;
      },
    }),
    window: { UCostCloudOperations: ops },
    sessionStorage: storage,
    currentUserRef: owner,
    cloudRevision: 3,
    state: { meta: { productLinksVersion: 1 } },
    cloudBusy: () => {},
    tr: s => s,
    I: { message: s => s },
    confirm: () => true,
    alert: s => alerts.push(s),
    api: async (path, data) => {
      events.push({ path, data });
      if (path.startsWith('operations?')) return { operationId: pending.operationId, ...prior };
      if (path === 'data') throw typeof err === 'function' ? err(pending) : err;
      throw Error('unexpected');
    },
  };
  vm.runInNewContext(fn, ctx);
  return { owner, pending, storage, events, alerts, click };
}
test('legacy pending queries original operation then sends exact original payload; matched upgrade refusal clears it', async () => {
  const f = fixture({ state: 'UNKNOWN' }, p =>
    Object.assign(Error('upgrade'), {
      status: 409,
      code: 'PRODUCT_LINKS_UPGRADE_REQUIRED',
      dispatchState: 'NOT_STARTED',
      operationId: p.operationId,
    })
  );
  await f.click();
  assert.deepEqual(
    f.events.map(x => x.path.split('?')[0]),
    ['operations', 'data']
  );
  assert.deepEqual(f.events[1].data, f.pending);
  assert.equal(ops.read(f.storage, f.owner), null);
});
test('confirmed legacy operation is resolved without replay', async () => {
  const f = fixture({ state: 'COMPLETED', result: { revision: 4 } }, Error());
  await f.click();
  assert.equal(f.events.length, 1);
  assert.equal(ops.read(f.storage, f.owner), null);
});
test('unknown error and mismatched operation ID keep pending', async () => {
  for (const e of [
    () => Object.assign(Error('unknown'), { status: 503 }),
    () =>
      Object.assign(Error('bad'), {
        status: 409,
        code: 'PRODUCT_LINKS_UPGRADE_REQUIRED',
        dispatchState: 'NOT_STARTED',
        operationId: crypto.randomUUID(),
      }),
    p =>
      Object.assign(Error('collision'), {
        status: 409,
        code: 'OPERATION_ID_CONFLICT',
        dispatchState: 'NOT_STARTED',
        operationId: p.operationId,
      }),
  ]) {
    const f = fixture({ state: 'UNKNOWN' }, e);
    await f.click();
    assert.deepEqual(ops.read(f.storage, f.owner), f.pending);
  }
});
test('matched proven CAS conflict clears pending so user can reload', async () => {
  const f = fixture({ state: 'UNKNOWN' }, p =>
    Object.assign(Error('conflict'), {
      status: 409,
      code: 'SNAPSHOT_REVISION_CONFLICT',
      dispatchState: 'NOT_STARTED',
      operationId: p.operationId,
    })
  );
  await f.click();
  assert.equal(ops.read(f.storage, f.owner), null);
});
