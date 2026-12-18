const { chromium } = require('playwright');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
(async () => {
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME_PATH || undefined,
  });
  try {
    const context = await browser.newContext({ viewport: { width: 1440, height: 940 } });
    const page = await context.newPage();
    const userRef = { shardId: 1, id: '7', generation: crypto.randomUUID() };
    let ready = true;
    const commands = [];
    const errors = [];
    page.on('pageerror', error => errors.push(String(error)));
    page.on('dialog', dialog => dialog.accept());
    await page.route('**/api/**', async route => {
      const path = new URL(route.request().url()).pathname;
      let body,
        status = 200;
      if (path.endsWith('/server')) body = { serverId: 2 };
      else if (path.endsWith('/cluster-health')) {
        status = ready ? 200 : 503;
        body = { status: ready ? 'ready' : 'unavailable', message: '服务器故障，请等待恢复' };
      } else if (path.endsWith('/session'))
        body = { username: 'test-user', userRef, csrf: 'test-csrf' };
      else if (path.endsWith('/data') && route.request().method() === 'GET')
        body = { revision: 0, data: null };
      else if (path.endsWith('/data')) {
        commands.push(route.request().postDataJSON());
        assert.equal(route.request().headers()['x-ucost-user-generation'], userRef.generation);
        if (commands.length === 1) {
          ready = false;
          await route.abort();
          return;
        }
        body = { revision: 1, operationId: commands[0].operationId, message: '已保存到云端' };
      } else body = { message: 'ok' };
      await route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
    });
    await page.goto(process.env.UCOST_TEST_URL || 'http://127.0.0.1:18744/', {
      waitUntil: 'networkidle',
    });
    assert.equal(await page.locator('#serverIdentity').innerText(), 'Connected to server 2');
    await page.locator('#cookiesNecessary').click();
    await page.locator('#cloudSave:enabled').waitFor();
    await page.locator('#loadDemo').click();
    await page.locator('#cloudSave').click();
    await page.locator('#clusterFailure:not(.hidden)').waitFor();
    assert.equal(
      await page.locator('#clusterFailure').innerText(),
      'The server is unavailable. Please wait for recovery.'
    );
    assert(await page.locator('#cloudSave').isDisabled());
    assert(await page.locator('#cloudLoad').isDisabled());
    assert((await page.locator('#step-report').innerText()).includes('70,349.76'));
    assert.equal(
      await page.evaluate(
        () =>
          Object.keys(sessionStorage).filter(key => key.startsWith('ucost-pending-save:')).length
      ),
      1
    );
    ready = true;
    await page.evaluate(() => window.dispatchEvent(new Event('online')));
    await page.locator('#cloudSave:enabled').waitFor();
    await page.locator('#cloudSave').click();
    await page.waitForFunction(() =>
      Object.keys(sessionStorage).every(key => !key.startsWith('ucost-pending-save:'))
    );
    assert.equal(commands.length, 2);
    assert.deepEqual(commands[0], commands[1]);
    assert.deepEqual(errors, []);
    console.log(
      'PASS: cluster failure keeps local work, disables cloud, preserves exact operation and payload across recovery'
    );
  } finally {
    await browser.close();
  }
})().catch(error => {
  console.error(error);
  process.exitCode = 1;
});
