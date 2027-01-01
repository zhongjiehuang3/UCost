/* Stable product identities for local and cloud costing data. */
(function (root, factory) {
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.UCostProductLinks = api;
})(typeof globalThis !== 'undefined' ? globalThis : this, function () {
  'use strict';

  const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
  const detailLists = ['materials', 'labor', 'extras'];
  const own = (object, key) => Object.prototype.hasOwnProperty.call(object, key);
  const code = value => String(value ?? '').trim();

  function fresh(newUuid, used) {
    const ref = newUuid();
    if (typeof ref !== 'string' || !UUID.test(ref) || used.has(ref)) {
      throw Error('产品身份编号无效或重复');
    }
    used.add(ref);
    return ref;
  }

  function normalize(input, newUuid) {
    if (
      !input ||
      typeof input !== 'object' ||
      !input.meta ||
      typeof input.meta !== 'object' ||
      !Array.isArray(input.products) ||
      detailLists.some(key => !Array.isArray(input[key]))
    ) {
      throw Error('产品关联数据格式无效');
    }

    const result = {
      ...input,
      meta: { ...input.meta },
      products: input.products.map(product => ({ ...product })),
    };
    for (const key of detailLists) result[key] = input[key].map(row => ({ ...row }));

    const version = input.meta.productLinksVersion;
    if (version === undefined) {
      // Only a complete legacy workspace can link rows by a unique product code.
      if (
        input.products.some(product => own(product, 'productRef')) ||
        detailLists.some(key => input[key].some(row => own(row, 'productRef')))
      ) {
        throw Error('产品关联版本缺失或无效');
      }

      const used = new Set();
      const byCode = new Map();
      for (const product of result.products) {
        product.productRef = fresh(newUuid, used);
        const id = code(product.id);
        if (id) {
          const refs = byCode.get(id) || [];
          refs.push(product.productRef);
          byCode.set(id, refs);
        }
      }
      for (const key of detailLists) {
        for (const row of result[key]) {
          const refs = byCode.get(code(row.product)) || [];
          row.productRef = refs.length === 1 ? refs[0] : '';
        }
      }
      result.meta.productLinksVersion = 1;
      return result;
    }

    if (version !== 1) throw Error('产品关联版本缺失或无效');
    const used = new Set();
    for (const product of result.products) {
      if (
        typeof product.productRef !== 'string' ||
        !UUID.test(product.productRef) ||
        used.has(product.productRef)
      ) {
        throw Error('产品身份编号无效或重复');
      } else {
        used.add(product.productRef);
      }
    }

    // Keep an orphan's original reference and label if its product was deleted.
    const byRef = new Map(result.products.map(product => [product.productRef, product]));
    for (const key of detailLists) {
      for (const row of result[key]) {
        if (
          typeof row.productRef !== 'string' ||
          (row.productRef !== '' && !UUID.test(row.productRef))
        ) {
          throw Error('明细产品身份编号无效');
        }
        const product = byRef.get(row.productRef);
        if (product) row.product = product.id;
      }
    }
    return result;
  }

  function importRows(type, rows, hasRef, newUuid) {
    if (!['products', ...detailLists, 'pools'].includes(type)) throw Error('产品关联数据格式无效');
    if (type === 'pools') return rows.map(row => ({ ...row }));

    const used = new Set();
    return rows.map(row => {
      const imported = { ...row };
      if (type === 'products') {
        if (hasRef && imported.productRef !== '') {
          if (
            typeof imported.productRef !== 'string' ||
            !UUID.test(imported.productRef) ||
            used.has(imported.productRef)
          ) {
            throw Error('产品身份编号无效或重复');
          }
          used.add(imported.productRef);
        } else {
          imported.productRef = fresh(newUuid, used);
        }
      } else if (!hasRef) {
        // A legacy detail CSV alone cannot establish which product owned a code.
        imported.productRef = '';
      } else if (
        typeof imported.productRef !== 'string' ||
        (imported.productRef !== '' && !UUID.test(imported.productRef))
      ) {
        throw Error('明细产品身份编号无效');
      }
      return imported;
    });
  }

  function bind(row, ref, products) {
    if (ref === '') {
      row.product = '';
      row.productRef = '';
      return;
    }
    const product = products.find(candidate => candidate.productRef === ref);
    if (!product) throw Error('请选择有效产品');
    row.product = product.id;
    row.productRef = product.productRef;
  }

  function rename(state, product, value) {
    product.id = value;
    for (const key of detailLists) {
      for (const row of state[key]) {
        if (row.productRef === product.productRef) row.product = value;
      }
    }
  }

  return { normalize, importRows, bind, rename, UUID };
});
