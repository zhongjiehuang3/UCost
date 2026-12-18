'use strict';

const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, 'app.js'), 'utf8');
const begin = source.indexOf('async function refreshSession(){');
const end = source.indexOf('\nlet pendingAccountOperation=null;', begin);
assert.ok(begin >= 0 && end > begin);

function setup(status, body) {
  const readiness = [];
  const context = {
    sessionRequest: null,
    currentUser: 'existing-user',
    currentUserRef: { generation: 'unchanged' },
    csrfToken: 'csrf',
    cloudRevision: 7,
    clusterState: value => readiness.push(value),
    tr: value => value,
    CLUSTER_FAILURE: 'cluster unavailable',
    boundedRequest: async () => ({ response: { ok: false, status }, body }),
    applySession: () => {
      throw Error('must not reset the session');
    },
  };
  vm.createContext(context);
  vm.runInContext(source.slice(begin, end), context);
  return { context, readiness };
}

test('429 not-started keeps the session and reports busy rather than an outage', async () => {
  const { context, readiness } = setup(429, { code: 'SERVER_BUSY', dispatchState: 'NOT_STARTED' });
  await assert.rejects(context.refreshSession(), /请求未开始/);
  assert.deepEqual(readiness, []);
  assert.equal(context.currentUser, 'existing-user');
  assert.equal(context.currentUserRef.generation, 'unchanged');
  assert.equal(context.cloudRevision, 7);
});

test('503 still marks cluster unavailable and retains identity', async () => {
  const { context, readiness } = setup(503, {});
  await assert.rejects(context.refreshSession(), /cluster unavailable/);
  assert.deepEqual(readiness, [false]);
  assert.equal(context.currentUser, 'existing-user');
});

test('429 does not clear a user or change the preference while disabling cookies', async () => {
  const listener = source.indexOf("$('cookiesLocal').addEventListener('click',async()=>{");
  const to = source.indexOf('\nrender();accountUI();', listener);
  assert.ok(listener >= 0 && to > listener);
  let click, displayed, remembered;
  const context = {
    $: () => ({
      addEventListener: (type, fn) => {
        if (type === 'click') click = fn;
      },
    }),
    cookieBusy: false,
    sessionRequest: null,
    setCookieBusy: () => {},
    boundedRequest: async () => ({
      response: { status: 429, ok: false },
      body: { code: 'SERVER_BUSY', dispatchState: 'NOT_STARTED' },
    }),
    tr: x => x,
    clusterState: () => {
      throw Error('must not mark cluster down');
    },
    rememberCookieChoice: value => {
      remembered = value;
    },
    showCookieMessage: value => {
      displayed = value;
    },
    clearAccount: () => {
      throw Error('must retain the signed-in user');
    },
  };
  vm.createContext(context);
  vm.runInContext(source.slice(listener, to), context);
  await click();
  assert.match(displayed, /请求未开始/);
  assert.equal(remembered, undefined);
});
