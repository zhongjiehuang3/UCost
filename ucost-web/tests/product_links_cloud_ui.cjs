'use strict';
const { chromium } = require('playwright'),
  assert = require('node:assert/strict'),
  http = require('node:http'),
  fs = require('node:fs'),
  path = require('node:path'),
  crypto = require('node:crypto');
const root = path.resolve(__dirname, '..'),
  E = require('../engine.js');
(async () => {
  const server = http.createServer((req, res) => {
    const name =
      decodeURIComponent(new URL(req.url, 'http://localhost').pathname).replace(/^\/+/, '') ||
      'index.html';
    if (name.includes('..')) {
      res.writeHead(400).end();
      return;
    }
    try {
      const data = fs.readFileSync(path.join(root, name));
      res.setHeader('content-type', name.endsWith('.js') ? 'text/javascript' : 'text/html');
      res.end(data);
    } catch {
      res.writeHead(404).end();
    }
  });
  await new Promise(r => server.listen(0, '127.0.0.1', r));
  const browser = await chromium.launch({
    headless: true,
    executablePath:
      process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  try {
    let snapshot = E.sample(),
      revision = 1;
    const receipts = new Map(),
      userRef = { shardId: 1, id: '7', generation: crypto.randomUUID() },
      requests = [];
    async function setup() {
      const page = await browser.newPage();
      page.on('dialog', d => d.accept());
      await page.route('**/api/**', async route => {
        const req = route.request(),
          u = new URL(req.url()),
          p = u.pathname.split('/').pop();
        let status = 200,
          body = {};
        if (p === 'server') body = { serverId: 1 };
        else if (p === 'cluster-health') body = { status: 'ready', replicationMode: 'single' };
        else if (p === 'session') body = { username: 'synthetic', userRef, csrf: 'synthetic-csrf' };
        else if (p === 'data' && req.method() === 'GET') body = { revision, data: snapshot };
        else if (p === 'data') {
          const x = req.postDataJSON();
          requests.push(x);
          if (receipts.has(x.operationId)) body = receipts.get(x.operationId);
          else if (x.revision !== revision) {
            status = 409;
            body = {
              code: 'SNAPSHOT_REVISION_CONFLICT',
              dispatchState: 'NOT_STARTED',
              operationId: x.operationId,
              message: 'conflict',
            };
          } else {
            assert.equal(x.data.meta.productLinksVersion, 1);
            snapshot = x.data;
            revision++;
            body = { operationId: x.operationId, revision };
            receipts.set(x.operationId, body);
          }
        } else body = { message: 'ok' };
        await route.fulfill({
          status,
          contentType: 'application/json',
          body: JSON.stringify(body),
        });
      });
      await page.goto(`http://127.0.0.1:${server.address().port}/`, { waitUntil: 'load' });
      await page.locator('#cookiesNecessary').click();
      await page.locator('#cloudLoad:enabled').waitFor();
      await page.locator('#cloudLoad').click();
      return page;
    }
    const first = await setup(),
      second = await setup();
    await first.locator('[data-step=products]').click();
    await first.locator('[data-remove=products]').first().click();
    await first.locator('#cloudSave').click();
    assert.equal(revision, 2);
    assert(
      snapshot.materials.some(
        r =>
          r.product === 'DOOR-A' &&
          r.productRef &&
          !snapshot.products.some(p => p.productRef === r.productRef)
      )
    );
    const before = JSON.stringify(snapshot);
    await second.locator('#cloudSave').click();
    await second.waitForFunction(() =>
      Object.keys(sessionStorage).every(k => !k.startsWith('ucost-pending-save:'))
    );
    assert.equal(revision, 2);
    assert.equal(JSON.stringify(snapshot), before);
    assert.equal(requests.length, 2);
    assert.equal(requests[1].revision, 1);
    assert.equal(
      await second.evaluate(
        () => Object.keys(sessionStorage).filter(k => k.startsWith('ucost-pending-save:')).length
      ),
      0
    );
    await first.locator('#cloudLoad').click();
    await first.locator('[data-step=materials]').click();
    assert.match(
      await first
        .locator('[data-coll=materials][data-key=productRef]')
        .first()
        .locator('option:checked')
        .innerText(),
      /unlinked/i
    );
    console.log(
      'PASS: simulated cloud legacy migration, v1 save/load, orphan preservation and stale revision refusal'
    );
  } finally {
    await browser.close();
    await new Promise(r => server.close(r));
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
