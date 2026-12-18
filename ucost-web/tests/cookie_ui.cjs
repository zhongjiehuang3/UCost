const { chromium } = require('playwright');
(async () => {
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME_PATH || undefined,
  });
  const context = await browser.newContext({ viewport: { width: 1440, height: 940 } });
  const page = await context.newPage();
  const requests = [];
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  page.on('dialog', d => d.accept());
  await page.route('**/api/**', async route => {
    const url = new URL(route.request().url());
    requests.push(url.pathname);
    const json = url.pathname.endsWith('/server')
      ? { serverId: 1 }
      : url.pathname.endsWith('/cluster-health')
        ? { status: 'ready' }
        : url.pathname.endsWith('/session')
          ? { username: null, csrf: 'test-token' }
          : { message: 'ok' };
    await route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify(json),
    });
  });
  await page.goto('http://127.0.0.1:18744/', { waitUntil: 'networkidle' });
  if (requests.some(path => !path.endsWith('/server') && !path.endsWith('/cluster-health')))
    throw Error('Session requested before selection');
  if ((await page.locator('#serverIdentity').getAttribute('data-server-id')) !== '1')
    throw Error('Actual server identity not displayed');
  await page.locator('#loadDemo').click();
  await page.locator('#cookiesCustomize').click();
  await page.locator('#cookiesLocal').click();
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  if (requests.filter(x => x.endsWith('/session')).length)
    throw Error('Session requested when disabled');
  await page.reload({ waitUntil: 'networkidle' });
  if (requests.filter(x => x.endsWith('/session')).length)
    throw Error('Session requested after reload');
  await page.locator('#accountButton').click();
  await Promise.all([
    page.waitForResponse(response => new URL(response.url()).pathname === '/api/session'),
    page.locator('#cookiesNecessary').click(),
  ]);
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  if (requests.filter(x => x.endsWith('/session')).length !== 1)
    throw Error('Enabled mode did not request session');
  await page.locator('#loadDemo').click();
  await page.locator('#cookieSettings').click();
  await page.locator('#cookiesLocal').click();
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  if (!(await page.locator('#step-report').innerText()).includes('70,349.76'))
    throw Error('Disabling lost local data');
  if (await page.locator('#cloudSave').isEnabled()) throw Error('Cloud enabled without cookies');
  const mobile = await browser.newPage({ viewport: { width: 390, height: 844 } });
  mobile.on('pageerror', e => errors.push(String(e)));
  await mobile.goto('http://127.0.0.1:18744/', { waitUntil: 'networkidle' });
  if ((await mobile.evaluate(() => document.documentElement.scrollWidth)) > 395)
    throw Error('Mobile overflow');
  if (!(await mobile.locator('#cookieNotice').isVisible()))
    throw Error('Mobile cookie choice hidden');
  if (errors.length) throw Error(errors.join('; '));
  console.log(
    'PASS: consent gating, choice persistence, local data retention, settings and mobile'
  );
  await browser.close();
})().catch(e => {
  console.error(e);
  process.exit(1);
});
