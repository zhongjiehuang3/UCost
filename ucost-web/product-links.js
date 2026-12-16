/* Stable product identities for local and cloud costing data. */
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.UCostProductLinks=api;})(typeof globalThis!=='undefined'?globalThis:this,function(){
 'use strict';
 const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
 const lists=['materials','labor','extras'];
 const own=(o,k)=>Object.prototype.hasOwnProperty.call(o,k);
 const code=v=>String(v??'').trim();
 function fresh(newUuid,used){const v=newUuid();if(typeof v!=='string'||!UUID.test(v)||used.has(v))throw Error('产品身份编号无效或重复');used.add(v);return v;}
 function normalize(input,newUuid){
  if(!input||typeof input!=='object'||!input.meta||typeof input.meta!=='object'||!Array.isArray(input.products)||lists.some(k=>!Array.isArray(input[k])))throw Error('产品关联数据格式无效');
  const result={...input,meta:{...input.meta},products:input.products.map(p=>({...p}))};for(const k of lists)result[k]=input[k].map(r=>({...r}));
  const version=input.meta.productLinksVersion;
  if(version===undefined){
   if(input.products.some(p=>own(p,'productRef'))||lists.some(k=>input[k].some(r=>own(r,'productRef'))))throw Error('产品关联版本缺失或无效');
   const used=new Set(),byCode=new Map();
   for(const p of result.products){p.productRef=fresh(newUuid,used);const id=code(p.id);if(id){const a=byCode.get(id)||[];a.push(p.productRef);byCode.set(id,a);}}
   for(const k of lists)for(const r of result[k]){const refs=byCode.get(code(r.product))||[];r.productRef=refs.length===1?refs[0]:'';}
   result.meta.productLinksVersion=1;return result;
  }
  if(version!==1)throw Error('产品关联版本缺失或无效');
  const used=new Set();for(const p of result.products)if(typeof p.productRef!=='string'||!UUID.test(p.productRef)||used.has(p.productRef))throw Error('产品身份编号无效或重复');else used.add(p.productRef);
  const byRef=new Map(result.products.map(p=>[p.productRef,p]));for(const k of lists)for(const r of result[k]){if(typeof r.productRef!=='string'||(r.productRef!==''&&!UUID.test(r.productRef)))throw Error('明细产品身份编号无效');const p=byRef.get(r.productRef);if(p)r.product=p.id;}
  return result;
 }
 function importRows(type,rows,hasRef,newUuid){
  if(!['products',...lists,'pools'].includes(type))throw Error('产品关联数据格式无效');
  if(type==='pools')return rows.map(r=>({...r}));
  const used=new Set();return rows.map(row=>{const r={...row};if(type==='products'){
    if(hasRef&&r.productRef!==''){if(typeof r.productRef!=='string'||!UUID.test(r.productRef)||used.has(r.productRef))throw Error('产品身份编号无效或重复');used.add(r.productRef);}else r.productRef=fresh(newUuid,used);
   }else if(!hasRef)r.productRef='';else if(typeof r.productRef!=='string'||(r.productRef!==''&&!UUID.test(r.productRef)))throw Error('明细产品身份编号无效');return r;});
 }
 function bind(row,ref,products){if(ref===''){row.product='';row.productRef='';return;}const p=products.find(x=>x.productRef===ref);if(!p)throw Error('请选择有效产品');row.product=p.id;row.productRef=p.productRef;}
 function rename(state,product,value){product.id=value;for(const k of lists)for(const r of state[k])if(r.productRef===product.productRef)r.product=value;}
 return {normalize,importRows,bind,rename,UUID};
});
