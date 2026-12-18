'use strict';
const { chromium } = require('playwright'),
  assert = require('node:assert/strict'),
  path = require('node:path'),
  { pathToFileURL } = require('node:url');
(async () => {
  const browser = await chromium.launch({
    headless: true,
    executablePath:
      process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  });
  try {
    const page = await browser.newPage({ locale: 'zh-CN' });
    const errors = [];
    page.on('pageerror', e => errors.push(String(e)));
    page.on('dialog', d => d.accept());
    await page.addInitScript(() => localStorage.setItem('ucost-ui-language-v1', 'zh'));
    await page.goto(pathToFileURL(path.join(__dirname, '..', 'index.html')).href, {
      waitUntil: 'load',
    });
    assert.equal(await page.locator('html').getAttribute('lang'), 'en');
    assert.equal(await page.locator('#pageTitle').innerText(), 'Accounting setup');
    assert.equal(await page.locator('#languageToggle').count(), 0);
    await page.locator('#loadDemo').click();
    assert.match(await page.locator('#step-report').innerText(), /Steel Door A/);
    await page.locator('[data-step=products]').click();
    const inputs = page.locator('[data-coll=products][data-key=id]');
    assert.equal(await inputs.first().inputValue(), 'DOOR-A');
    await inputs.first().fill('PANEL-B');
    await inputs.first().fill('DOOR-RENAMED');
    await page.locator('[data-step=materials]').click();
    const first = page.locator('[data-coll=materials][data-key=productRef]').first();
    assert.match(await first.locator('option:checked').innerText(), /DOOR-RENAMED/);
    await page.locator('[data-step=products]').click();
    await page.locator('[data-remove=products]').first().click();
    await page.locator('[data-add=products]').click();
    await page.locator('[data-coll=products][data-key=id]').last().fill('DOOR-RENAMED');
    for (const type of ['materials', 'labor', 'extras']) {
      await page.locator(`[data-step=${type === 'materials' ? 'materials' : 'labor'}]`).click();
      const s = page.locator(`[data-coll=${type}][data-key=productRef]`).first();
      assert.match(await s.locator('option:checked').innerText(), /unlinked/i);
      assert.equal(await s.locator('option:checked').isDisabled(), true);
      const options = await s.locator('option').allTextContents();
      const idx = options.findIndex(x => x.includes('DOOR-RENAMED') && !/unlinked/i.test(x));
      assert(idx >= 0);
      await s.selectOption({ index: idx });
      assert.doesNotMatch(await s.locator('option:checked').innerText(), /unlinked/i);
    }
    async function exportState() {
      const [d] = await Promise.all([
        page.waitForEvent('download'),
        page.locator('#exportJson').click(),
      ]);
      const fs = require('node:fs');
      return JSON.parse(fs.readFileSync(await d.path(), 'utf8'));
    }
    const saved = await exportState();
    assert.equal(saved.meta.productLinksVersion, 1);
    const savedRefs = saved.products.map(p => p.productRef);
    await page.locator('#saveDraft').click();
    await page.reload({ waitUntil: 'load' });
    await page.locator('#loadDraft').click();
    assert.deepEqual(
      (await exportState()).products.map(p => p.productRef),
      savedRefs
    );
    await page.locator('#importJson').setInputFiles({
      name: 'valid.json',
      mimeType: 'application/json',
      buffer: Buffer.from(JSON.stringify(saved)),
    });
    await page.waitForTimeout(100);
    assert.deepEqual(
      (await exportState()).products.map(p => p.productRef),
      savedRefs
    );
    const invalid = JSON.parse(JSON.stringify(saved));
    delete invalid.meta.productLinksVersion;
    await page.locator('#importJson').setInputFiles({
      name: 'invalid.json',
      mimeType: 'application/json',
      buffer: Buffer.from(JSON.stringify(invalid)),
    });
    await page.waitForTimeout(100);
    assert.deepEqual(
      (await exportState()).products.map(p => p.productRef),
      savedRefs
    );
    await page.locator('[data-step=materials]').click();
    const csv =
      'product,name,unit,issued,returned,abnormal,unitCost\nDOOR-RENAMED,Test,kg,1,0,0,1\n';
    await page
      .locator('[data-import-csv=materials]')
      .setInputFiles({ name: 'legacy.csv', mimeType: 'text/csv', buffer: Buffer.from(csv) });
    await page.waitForTimeout(100);
    const after = await exportState();
    assert.equal(after.materials[0].product, 'DOOR-RENAMED');
    assert.equal(after.materials[0].productRef, '');
    const selected = page.locator('[data-coll=materials][data-key=productRef]').first();
    assert.match(await selected.locator('option:checked').innerText(), /unlinked/i);
    assert.deepEqual(errors, []);
    console.log(
      'PASS: real UI rename, deletion, reuse, explicit rebinding, legacy CSV and JSON/draft identity round trips'
    );
  } finally {
    await browser.close();
  }
})().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
