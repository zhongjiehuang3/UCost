'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const L=require('./product-links.js'),E=require('./engine.js');
const uuid=()=>crypto.randomUUID();
function initial(){return L.normalize(E.sample(),uuid);}
test('legacy migration preserves uniquely matching sample costs and does not mutate old input',()=>{
 const original=E.sample(),before=JSON.stringify(original),linked=L.normalize(original,uuid);
 assert.equal(JSON.stringify(original),before);assert.equal(linked.meta.productLinksVersion,1);
 assert.equal(E.calculate(linked).valid,true);assert.deepEqual(E.calculate(linked).totals,E.calculate(original).totals);
 for(const k of ['materials','labor','extras'])for(const row of linked[k])assert(linked.products.some(p=>p.productRef===row.productRef&&p.id===row.product));
});
test('deletion and reuse never rebinds the three detail types; explicit binding does',()=>{
 const state=initial(),p=state.products[0],ref=p.productRef,id=p.id;
 assert(['materials','labor','extras'].every(k=>state[k].some(r=>r.productRef===ref)));
 state.products.shift();state.products.push({...p,productRef:uuid()});
 assert.notEqual(state.products.at(-1).productRef,ref);assert.equal(E.calculate(state).valid,false);
 for(const k of ['materials','labor','extras'])for(const r of state[k].filter(x=>x.productRef===ref)){assert.equal(r.product,id);L.bind(r,state.products.at(-1).productRef,state.products);}
 assert.equal(E.calculate(state).valid,true);
});
test('rename tracks linked rows by identity even through duplicate and partial codes',()=>{
 const state=initial(),p=state.products[0],other=state.products[1],ref=p.productRef;
 L.rename(state,p,other.id);assert.equal(E.calculate(state).valid,false);
 L.rename(state,p,'DOOR');L.rename(state,p,'DOOR-NEW');
 for(const k of ['materials','labor','extras'])for(const r of state[k].filter(x=>x.productRef===ref))assert.equal(r.product,'DOOR-NEW');
 assert.equal(E.calculate(state).valid,true);
});
test('orphan and ambiguous legacy IDs are not guessed',()=>{
 const old=E.sample();old.products.push({...old.products[0]});old.materials.push({...old.materials[0],product:'MISSING'});
 const state=L.normalize(old,uuid);assert.equal(state.materials[0].productRef,'');assert.equal(state.materials.at(-1).productRef,'');
 state.products.push({...state.products[0],id:'MISSING',productRef:uuid()});assert.equal(state.materials.at(-1).productRef,'');assert.equal(E.calculate(state).valid,false);
});
test('bad version, mixed formats and duplicate or malformed refs fail closed',()=>{
 const old=E.sample();old.materials[0].productRef=uuid();assert.throws(()=>L.normalize(old,uuid));
 const v=initial();v.products[1].productRef=v.products[0].productRef;assert.throws(()=>L.normalize(v,uuid));assert.equal(E.calculate(v).valid,false);
 const v2=initial();v2.meta.productLinksVersion='1';assert.throws(()=>L.normalize(v2,uuid));assert.equal(E.calculate(v2).valid,false);
 const v3=initial();v3.materials[0].productRef='bad';assert.throws(()=>L.normalize(v3,uuid));assert.equal(E.calculate(v3).valid,false);
});
test('new and legacy CSV row import cannot attach old details by matching code',()=>{
 const state=initial();const product=state.products[0],row=state.materials[0];
 const oldProducts=L.importRows('products',[{...product,productRef:''}],false,uuid);assert.notEqual(oldProducts[0].productRef,product.productRef);
 const oldRows=L.importRows('materials',[{...row}],false,uuid);assert.equal(oldRows[0].productRef,'');
 assert.deepEqual(L.importRows('products',[product],true,uuid),[product]);assert.deepEqual(L.importRows('materials',[row],true,uuid),[row]);
 assert.throws(()=>L.importRows('products',[product,product],true,uuid));assert.throws(()=>L.importRows('materials',[{...row,productRef:'X'}],true,uuid));
});
test('v1 JSON persists refs and legacy write data does not mutate normalization',()=>{
 const v=initial();v.products.shift();const loaded=L.normalize(JSON.parse(JSON.stringify(v)),uuid);assert.deepEqual(loaded,v);assert.equal(E.calculate(loaded).valid,false);
 assert.throws(()=>L.bind(loaded.materials[0],uuid(),loaded.products));
});
test('product CSV rename synchronizes only live references and preserves orphan labels',()=>{
 const state=initial(),p=state.products[0],kept=state.materials[0],orphan=state.materials.at(-1);const orphanLabel=orphan.product,orphanRef=orphan.productRef;
 const products=L.importRows('products',[{...p,id:'RENAMED'}],true,uuid);const next=L.normalize({...state,products},uuid);
 assert.equal(next.materials[0].product,'RENAMED');assert.equal(next.materials.at(-1).product,orphanLabel);assert.equal(next.materials.at(-1).productRef,orphanRef);assert.notEqual(kept.product,'RENAMED');
});
test('bound display code cannot override immutable ref in calculation',()=>{
 const state=initial(),baseline=E.calculate(state).totals;state.materials[0].product=state.products[1].id;assert.deepEqual(E.calculate(state).totals,baseline);
});
