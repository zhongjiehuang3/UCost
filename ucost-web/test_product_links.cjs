'use strict';

const { test } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const links = require('./product-links.js');
const engine = require('./engine.js');

const uuid = () => crypto.randomUUID();

function linkedSample() {
  return links.normalize(engine.sample(), uuid);
}

test('legacy migration preserves uniquely matching sample costs and does not mutate old input', () => {
  const original = engine.sample();
  const before = JSON.stringify(original);
  const linked = links.normalize(original, uuid);

  assert.equal(JSON.stringify(original), before);
  assert.equal(linked.meta.productLinksVersion, 1);
  assert.equal(engine.calculate(linked).valid, true);
  assert.deepEqual(engine.calculate(linked).totals, engine.calculate(original).totals);

  for (const key of ['materials', 'labor', 'extras']) {
    for (const row of linked[key]) {
      assert(
        linked.products.some(
          product => product.productRef === row.productRef && product.id === row.product
        )
      );
    }
  }
});

test('deletion and reuse never rebinds the three detail types; explicit binding does', () => {
  const state = linkedSample();
  const product = state.products[0];
  const ref = product.productRef;
  const id = product.id;
  assert(
    ['materials', 'labor', 'extras'].every(key => state[key].some(row => row.productRef === ref))
  );

  state.products.shift();
  state.products.push({ ...product, productRef: uuid() });
  assert.notEqual(state.products.at(-1).productRef, ref);
  assert.equal(engine.calculate(state).valid, false);

  for (const key of ['materials', 'labor', 'extras']) {
    for (const row of state[key].filter(candidate => candidate.productRef === ref)) {
      assert.equal(row.product, id);
      links.bind(row, state.products.at(-1).productRef, state.products);
    }
  }
  assert.equal(engine.calculate(state).valid, true);
});

test('rename tracks linked rows by identity even through duplicate and partial codes', () => {
  const state = linkedSample();
  const product = state.products[0];
  const other = state.products[1];
  const ref = product.productRef;
  links.rename(state, product, other.id);
  assert.equal(engine.calculate(state).valid, false);

  links.rename(state, product, 'DOOR');
  links.rename(state, product, 'DOOR-NEW');

  for (const key of ['materials', 'labor', 'extras']) {
    for (const row of state[key].filter(candidate => candidate.productRef === ref)) {
      assert.equal(row.product, 'DOOR-NEW');
    }
  }
  assert.equal(engine.calculate(state).valid, true);
});

test('orphan and ambiguous legacy IDs are not guessed', () => {
  const legacy = engine.sample();
  legacy.products.push({ ...legacy.products[0] });
  legacy.materials.push({ ...legacy.materials[0], product: 'MISSING' });
  const state = links.normalize(legacy, uuid);
  assert.equal(state.materials[0].productRef, '');
  assert.equal(state.materials.at(-1).productRef, '');

  state.products.push({ ...state.products[0], id: 'MISSING', productRef: uuid() });
  assert.equal(state.materials.at(-1).productRef, '');
  assert.equal(engine.calculate(state).valid, false);
});

test('bad version, mixed formats and duplicate or malformed refs fail closed', () => {
  const legacy = engine.sample();
  legacy.materials[0].productRef = uuid();
  assert.throws(() => links.normalize(legacy, uuid));

  const duplicateRef = linkedSample();
  duplicateRef.products[1].productRef = duplicateRef.products[0].productRef;
  assert.throws(() => links.normalize(duplicateRef, uuid));
  assert.equal(engine.calculate(duplicateRef).valid, false);

  const stringVersion = linkedSample();
  stringVersion.meta.productLinksVersion = '1';
  assert.throws(() => links.normalize(stringVersion, uuid));
  assert.equal(engine.calculate(stringVersion).valid, false);

  const malformedRef = linkedSample();
  malformedRef.materials[0].productRef = 'bad';
  assert.throws(() => links.normalize(malformedRef, uuid));
  assert.equal(engine.calculate(malformedRef).valid, false);
});

test('new and legacy CSV row import cannot attach old details by matching code', () => {
  const state = linkedSample();
  const product = state.products[0];
  const row = state.materials[0];

  const oldProducts = links.importRows('products', [{ ...product, productRef: '' }], false, uuid);
  assert.notEqual(oldProducts[0].productRef, product.productRef);

  const oldRows = links.importRows('materials', [{ ...row }], false, uuid);
  assert.equal(oldRows[0].productRef, '');

  assert.deepEqual(links.importRows('products', [product], true, uuid), [product]);
  assert.deepEqual(links.importRows('materials', [row], true, uuid), [row]);
  assert.throws(() => links.importRows('products', [product, product], true, uuid));
  assert.throws(() => links.importRows('materials', [{ ...row, productRef: 'X' }], true, uuid));
});

test('v1 JSON persists refs and legacy write data does not mutate normalization', () => {
  const state = linkedSample();
  state.products.shift();
  const loaded = links.normalize(JSON.parse(JSON.stringify(state)), uuid);
  assert.deepEqual(loaded, state);
  assert.equal(engine.calculate(loaded).valid, false);
  assert.throws(() => links.bind(loaded.materials[0], uuid(), loaded.products));
});

test('product CSV rename synchronizes only live references and preserves orphan labels', () => {
  const state = linkedSample();
  const product = state.products[0];
  const kept = state.materials[0];
  const orphan = state.materials.at(-1);
  const orphanLabel = orphan.product;
  const orphanRef = orphan.productRef;
  const products = links.importRows('products', [{ ...product, id: 'RENAMED' }], true, uuid);
  const next = links.normalize({ ...state, products }, uuid);
  assert.equal(next.materials[0].product, 'RENAMED');
  assert.equal(next.materials.at(-1).product, orphanLabel);
  assert.equal(next.materials.at(-1).productRef, orphanRef);
  assert.notEqual(kept.product, 'RENAMED');
});

test('bound display code cannot override immutable ref in calculation', () => {
  const state = linkedSample();
  const baseline = engine.calculate(state).totals;
  state.materials[0].product = state.products[1].id;
  assert.deepEqual(engine.calculate(state).totals, baseline);
});
