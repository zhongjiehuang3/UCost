const { chromium } = require('playwright');
const crypto = require('node:crypto');
(async () => {
  const user = 'testui' + crypto.randomBytes(6).toString('hex');
  const password = 'Ui' + crypto.randomBytes(18).toString('hex');
  console.log('TEMP_USER ' + user);
  const browser = await chromium.launch({
    headless: true,
    executablePath: process.env.CHROME_PATH || undefined,
  });
  const context = await browser.newContext({ viewport: { width: 1440, height: 940 } });
  const page = await context.newPage();
  const errors = [];
  page.on('pageerror', e => errors.push(String(e)));
  page.on('dialog', d => d.accept());
  await page.goto(process.env.UCOST_TEST_URL || 'https://ucost.zhongjiehuang.com/', {
    waitUntil: 'networkidle',
  });
  if ((await context.cookies()).some(c => c.name === 'UCOST_SESSION'))
    throw Error('cookie set before choice');
  await page.locator('#cookiesCustomize').click();
  await page.locator('#cookiesLocal').click();
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  await page.reload({ waitUntil: 'networkidle' });
  if ((await context.cookies()).some(c => c.name === 'UCOST_SESSION'))
    throw Error('cookie set in local-only mode');
  await page.locator('#accountButton').click();
  await page.locator('#cookieNotice:not(.hidden)').waitFor();
  const [sessionResponse] = await Promise.all([
    page.waitForResponse(r => r.url().endsWith('/api/session')),
    page.locator('#cookiesNecessary').click(),
  ]);
  if (!sessionResponse.ok()) throw Error('Session initialization failed');
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  await page.locator('#accountButton').click();
  await page.locator('#accountUsername').fill(user);
  await page.locator('#accountPassword').fill(password);
  await page.locator('#registerButton').click();
  await page.locator('#confirmPassword').fill(password);
  await page.locator('#registerButton').click();
  await page.getByText('Registration succeeded. Please sign in.').waitFor();
  await page.locator('#accountPassword').fill(password);
  await page.locator('#accountForm button[type=submit]').click();
  await page.locator('#cloudSave:enabled').waitFor();
  await page.locator('#loadDemo').click();
  if (!(await page.locator('#step-report').innerText()).includes('70,349.76'))
    throw Error('demo failed');
  await Promise.all([page.waitForEvent('dialog'), page.locator('#cloudSave').click()]);
  await page.locator('#accountButton').click();
  await page.locator('#logoutButton').click();
  await page.locator('#accountButton').click();
  await page.locator('#accountUsername').fill(user);
  await page.locator('#accountPassword').fill(password);
  await page.locator('#accountForm button[type=submit]').click();
  await page.locator('#cloudLoad:enabled').waitFor();
  const loadDialogs = [];
  page.on('dialog', d => loadDialogs.push(d.message()));
  await page.locator('#cloudLoad').click();
  await page.waitForFunction(
    () => document.querySelector('#pageTitle').textContent === 'Accounting setup'
  );
  await page.waitForTimeout(200);
  await page.locator('[data-step="report"]').first().click();
  if (!(await page.locator('#step-report').innerText()).includes('70,349.76'))
    throw Error('cloud read failed');
  const cookie = (await context.cookies()).find(c => c.name === 'UCOST_SESSION');
  if (!cookie || !cookie.secure || !cookie.httpOnly || cookie.sameSite !== 'Strict')
    throw Error('session cookie flags');
  await page.locator('#cookieSettings').click();
  await page.locator('#cookiesLocal').click();
  await page.locator('#cookieNotice').waitFor({ state: 'hidden' });
  if ((await context.cookies()).some(c => c.name === 'UCOST_SESSION'))
    throw Error('cookie not removed');
  if (await page.locator('#cloudSave').isEnabled())
    throw Error('cloud enabled after disabling cookies');
  if (!(await page.locator('#step-report').innerText()).includes('70,349.76'))
    throw Error('local work lost when disabling cookie');
  await page.reload({ waitUntil: 'networkidle' });
  if ((await context.cookies()).some(c => c.name === 'UCOST_SESSION'))
    throw Error('cookie restored against choice');
  const mobile = await browser.newPage({ viewport: { width: 390, height: 844 } });
  mobile.on('pageerror', e => errors.push(String(e)));
  await mobile.goto(process.env.UCOST_TEST_URL || 'https://ucost.zhongjiehuang.com/', {
    waitUntil: 'networkidle',
  });
  if ((await mobile.evaluate(() => document.documentElement.scrollWidth)) > 395)
    throw Error('mobile overflow');
  if (errors.length) throw Error(errors.join('; '));
  console.log(
    'PASS: consent choices, cookie removal, register, login, save, cloud reload, cookie flags, mobile, no JS errors'
  );
  await browser.close();
})().catch(e => {
  console.error(e);
  process.exit(1);
});
