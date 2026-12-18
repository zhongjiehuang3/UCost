'use strict';
const assert = require('node:assert/strict'),
  test = require('node:test'),
  fs = require('node:fs'),
  vm = require('node:vm'),
  path = require('node:path'),
  crypto = require('node:crypto');
const source = fs.readFileSync(path.join(__dirname, 'i18n.js'), 'utf8'),
  E = require('./engine.js');
function runtime() {
  const box = { module: { exports: {} } };
  vm.runInNewContext(source, box);
  return box.module.exports;
}
function plain(value) {
  return JSON.parse(JSON.stringify(value));
}
test('Tagged templates translate static UI without rewriting Chinese user fields', () => {
  const I = runtime(),
    name = '材料名称 <原始用户内容>',
    html = I.ui`<b>材料名称</b><em>${name}</em>`;
  assert.equal(html, '<b>Material name</b><em>' + name + '</em>');
  assert.equal(I.message(name), name);
});
test('Invalid accounting input translates questions and numeric validation without requiring a report trace array', () => {
  const I = runtime(),
    state = E.blank(),
    blank = I.engineResult(E.calculate(state), state);
  assert.match(blank.questions[0].text, /accounting period/);
  assert.deepEqual(plain(blank.traces), []);
  state.products = [
    {
      id: '甲编号',
      name: '材料名称',
      center: '核算设置',
      unit: '车间',
      qty: -1,
      wipMode: 'manual',
      openWIP: 0,
      closeWIP: 0,
    },
  ];
  const r = I.engineResult(E.calculate(state), state);
  assert.ok(
    r.errors.some(s => s.startsWith('Product 1 Completed quantity must be a finite number'))
  );
  assert.ok(r.questions.some(q => q.text.includes('“材料名称”')));
  assert.ok(!r.errors.join('').includes('第 '));
});
test('Report localisation preserves every number, product, ledger and input value', () => {
  const I = runtime(),
    state = E.sample(),
    before = JSON.stringify(state),
    raw = E.calculate(state),
    display = I.engineResult(raw, state);
  assert.equal(raw.valid, true);
  assert.equal(JSON.stringify(state), before);
  for (const key of ['products', 'totals', 'poolReports', 'valid'])
    assert.deepEqual(plain(display[key]), plain(raw[key]));
  assert.ok(display.traces.every(s => !s.includes('完工成本') && !s.includes('分配金额')));
  for (const name of state.products.map(p => p.name))
    assert.ok(display.traces.some(s => s.includes(name)));
});
test('Dynamic cost-pool/custom-driver messages preserve user data even when it matches dictionary text', () => {
  const I = runtime(),
    state = E.sample();
  state.pools[0].name = '核算设置';
  state.pools[0].driver = 'custom';
  state.meta.customName = '材料名称';
  delete state.products[0].custom;
  const r = I.engineResult(E.calculate(state), state);
  assert.ok(
    r.questions.some(q => q.text.includes('Enter 材料名称') && q.text.includes('“核算设置”'))
  );
  assert.equal(
    I.engineMessage('产品/批次编号重复：核算设置。', state),
    'Duplicate product/batch ID: 核算设置.'
  );
  assert.match(
    I.engineMessage('制造费用池第 1 行（核算设置）费用总额必须是非负的有限数字。', state),
    /^Overhead pool row 1 \(核算设置\)/
  );
});
test('Known account and cloud responses appear in English and unknown messages pass through', () => {
  const { message } = runtime();
  assert.equal(message('当前密码不正确'), 'The current password is incorrect.');
  assert.match(message('必要 Cookie 已关闭'), /cookies/i);
  assert.equal(
    message('事务已回滚，请保留原操作编号重试'),
    'The transaction rolled back. Retry with the original operation ID.'
  );
  assert.match(
    message('请刷新页面以升级产品关联后再保存；未保存的数据请先导出 JSON。'),
    /reload the page to upgrade product links/
  );
  assert.match(
    message('产品关联标识无效，请核对数据；现有云端数据未更改。'),
    /product links are invalid/
  );
  assert.equal(message('unexpected 409 #abcd'), 'unexpected 409 #abcd');
});
test('Account validity messages remain English as the input changes', () => {
  const listeners = new Map();
  const input = {
    value: '',
    minLength: 12,
    maxLength: 128,
    validity: { valueMissing: true },
    setCustomValidity(message) {
      this.custom = message;
    },
    addEventListener(event, listener) {
      listeners.set(event, listener);
    },
  };
  const document = { readyState: 'complete', querySelectorAll: () => [input] };
  vm.runInNewContext(source, { module: { exports: {} }, document });
  assert.equal(input.custom, 'Complete this field.');
  input.value = '原始密码不变';
  input.validity = { tooShort: true };
  listeners.get('input')();
  assert.equal(input.custom, 'Use at least 12 characters.');
  input.validity = {};
  listeners.get('invalid')();
  assert.equal(input.custom, '');
  assert.equal(input.value, '原始密码不变');
});
test('The reviewed engine, authentication and cloud operation protocols match their release hashes', () => {
  const expected = {
    'engine.js': '1302e263cf814593a3911468f5e5f84aa8a5cd68e1c04c97ee1d4c1fc7f8711c',
    'cloud-operations.js': '3eeccd3c86c3c8804564ac9833693ea04d3cce3a19068e9b4ba27104063360a5',
    'auth-operations.js': '2ac7b9816adbcee0484430a9d8e037173c6cb4be17ba78086d28678ba0db9d36',
  };
  for (const [name, hash] of Object.entries(expected))
    assert.equal(
      crypto
        .createHash('sha256')
        .update(fs.readFileSync(path.join(__dirname, name)))
        .digest('hex'),
      hash,
      name
    );
  const app = fs.readFileSync(path.join(__dirname, 'app.js'), 'utf8');
  for (const message of ['请先登录', '登录已失效，请重新登录', '登录身份已改变，请重新登录'])
    assert.ok(app.includes("result.message==='" + message + "'"));
});

test('Admission refusal is displayed clearly in English', () => {
  const I = runtime();
  assert.equal(
    I.message('请求未开始，请稍后重试；如有先前未确认的操作，请先查询结果。'),
    'This request did not start. Try again later; check any earlier unconfirmed operation first.'
  );
});
