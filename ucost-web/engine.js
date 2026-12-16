/* CostPilot AI Manufacturing v0.2 – zero-dependency, auditable deterministic engine. */
(function(root,factory){const api=factory();if(typeof module==='object'&&module.exports)module.exports=api;else root.CostPilotMfg=api;})(typeof globalThis!=='undefined'?globalThis:this,function(){
  'use strict';
  const DRIVERS={machineHours:'机器工时（小时）',laborHours:'直接人工工时（小时）',area:'占用面积（㎡）',quantity:'完工产品数量（单位需可比）',weight:'加工重量（kg）',batches:'生产批次数（次）',materialCost:'直接材料成本（元）',laborCost:'直接人工成本（元）',custom:'自定义作业量'};
  const METHODS={variety:'品种法 · 产品品种',batch:'分批法 · 生产批次'};
  const own=(o,k)=>Object.prototype.hasOwnProperty.call(o||{},k);
  const present=(o,k)=>own(o,k)&&o[k]!==''&&o[k]!==null&&o[k]!==undefined;
  const finite=(n)=>typeof n==='number'&&Number.isFinite(n);
  function n(v){if(v==null||(typeof v==='string'&&!v.trim())||!['string','number'].includes(typeof v))return NaN;return Number(v);}
  function money(x){return Math.abs(x)<1e-9?0:x;}
  const f2=x=>Number(x).toFixed(2);const f4=x=>Number(x).toFixed(4);
  const pick=(o,k)=>n(o[k]);
  function sample(){return {
    meta:{company:'示例 · 智能板材工厂',period:'2026-10',method:'variety',customName:'切割长度',customUnit:'米',currency:'CNY',overheadConfirmed:true,extraConfirmed:true},
    products:[
      {id:'DOOR-A',name:'钢制门 A',center:'钣金车间',qty:100,unit:'扇',machineHours:130,area:210,weight:450,batches:3,custom:260,materialsConfirmed:true,laborConfirmed:true,wipMode:'equivalent',openMat:900,openConv:600,endQty:20,endMatPct:100,endConvPct:40,openWIP:0,closeWIP:0},
      {id:'PANEL-B',name:'隔断板 B',center:'钣金车间',qty:80,unit:'㎡',machineHours:90,area:180,weight:420,batches:2,custom:200,materialsConfirmed:true,laborConfirmed:true,wipMode:'manual',openMat:0,openConv:0,endQty:0,endMatPct:0,endConvPct:0,openWIP:1000,closeWIP:2000}
    ],
    materials:[
      {product:'DOOR-A',name:'镀锌钢板',unit:'张',issued:120,returned:4,abnormal:1,unitCost:80},
      {product:'DOOR-A',name:'门框配件',unit:'套',issued:104,returned:4,abnormal:0,unitCost:12},
      {product:'PANEL-B',name:'铝型材',unit:'米',issued:350,returned:10,abnormal:0,unitCost:30},
      {product:'PANEL-B',name:'玻璃面板',unit:'㎡',issued:166,returned:6,abnormal:2,unitCost:60}
    ],
    labor:[{product:'DOOR-A',name:'冲压与装配',hours:180,rate:42},{product:'PANEL-B',name:'开料与焊接',hours:120,rate:45}],
    extras:[{product:'DOOR-A',name:'可直接计量的工序电费',category:'power',amount:880}],
    pools:[
      {name:'车间共享电费',center:'钣金车间',type:'variable',amount:12000,driver:'machineHours',normalCapacity:''},
      {name:'车间厂房租金',center:'钣金车间',type:'fixed',amount:9000,driver:'area',normalCapacity:440},
      {name:'设备折旧',center:'钣金车间',type:'fixed',amount:6000,driver:'machineHours',normalCapacity:250},
      {name:'检验间接费用',center:'钣金车间',type:'variable',amount:4500,driver:'batches',normalCapacity:''}
    ]
  };}
  function blank(){return {meta:{company:'',period:'',method:'variety',customName:'自定义指标',customUnit:'',currency:'CNY',overheadConfirmed:false,extraConfirmed:false},products:[],materials:[],labor:[],extras:[],pools:[]};}
  function validateAndCalculate(input){
    const d=input||{};const errors=[],warnings=[],questions=[],traces=[];
    const meta=d.meta||{};const products=Array.isArray(d.products)?d.products:[];
    const materials=Array.isArray(d.materials)?d.materials:[];
    const labor=Array.isArray(d.labor)?d.labor:[];
    const extras=Array.isArray(d.extras)?d.extras:[];
    const pools=Array.isArray(d.pools)?d.pools:[];
    if(!['variety','batch'].includes(meta.method)) errors.push('核算方式只支持品种法或分批法；分步法不在本版范围内。');
    if(!String(meta.period||'').trim())questions.push({step:'setup',text:'请填写核算期间（建议按月）。'});
    if(!products.length)questions.push({step:'products',text:'请至少添加一个产品品种或生产批次。'});
    if(!meta.overheadConfirmed)questions.push({step:'overheads',text:'请确认制造费用池已经完整录入；没有共同制造费用，也需要明确确认。'});
    if(!meta.extraConfirmed)questions.push({step:'labor',text:'请确认直接燃料动力和其他直接费用是否完整录入（没有请勾选已核对）。'});
    const ids=new Set();const pmap=new Map();const facts=new Map();const linksVersion=meta.productLinksVersion;const linked=linksVersion===1;const refPattern=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;const refs=new Set();
    if(linksVersion!==undefined&&!linked)errors.push('产品关联版本缺失或无效');
    if(!linked&&[...products,...materials,...labor,...extras].some(row=>own(row,'productRef')))errors.push('产品关联版本缺失或无效');
    const validNum=(v,label,{min=0,allowEmpty=false,max=Infinity}={})=>{
      if(allowEmpty&&(v===''||v===null||v===undefined)) return null;
      const val=n(v);
      if(!finite(val)||val<min||val>max){errors.push(label+'必须是'+(min===0?'非负':'至少 '+min)+'的有限数字'+(max!==Infinity?'，且不超过 '+max:'')+'。');return null;}
      return val;
    };
    for(let i=0;i<products.length;i++){
      const p=products[i],name=`第 ${i+1} 个产品`;
      const id=String(p.id||'').trim();
      if(!id)errors.push(name+'缺少产品/批次编号。');
      if(id&&ids.has(id))errors.push(`产品/批次编号重复：${id}。`);
      ids.add(id);const ref=linked?p.productRef:id;if(linked&&(typeof ref!=='string'||!refPattern.test(ref)||refs.has(ref)))errors.push('产品身份编号无效或重复');else{if(linked)refs.add(ref);pmap.set(ref,p);}
      if(!String(p.name||'').trim())errors.push(name+'缺少产品名称。');
      if(!String(p.unit||'').trim())errors.push(name+'缺少完工产量计量单位。');
      if(!String(p.center||'').trim())errors.push(name+'缺少成本中心/车间。');
      const qty=validNum(p.qty,name+'完工产量',{min:1e-12});
      for(const key of ['machineHours','area','weight','batches','custom']){
        if(present(p,key))validNum(p[key],`${name}${DRIVERS[key]}`);
      }
      if(!p.materialsConfirmed)questions.push({step:'materials',text:`请确认「${p.name||id}」的全部材料领用、退料、异常耗用已录入。`});
      if(!p.laborConfirmed)questions.push({step:'labor',text:`请确认「${p.name||id}」的直接人工工时与人工费已录入。`});
      if(!['manual','equivalent'].includes(p.wipMode))errors.push(`${name}请选择在产品核算方式。`);
      if(p.wipMode==='manual'){
        if(!present(p,'openWIP')||!present(p,'closeWIP'))questions.push({step:'products',text:`请填写「${p.name||id}」的期初与期末在产品金额（没有填0）。`});
        else {validNum(p.openWIP,`${name}期初在产品`);validNum(p.closeWIP,`${name}期末在产品`);}
      }
      if(p.wipMode==='equivalent'){
        const req={openMat:'期初在产品材料成本',openConv:'期初在产品加工成本',endQty:'期末在产品数量',endMatPct:'期末在产品材料完工程度（%）',endConvPct:'期末在产品加工完工程度（%）'};
        for(const [key,label] of Object.entries(req)){
          if(!present(p,key))questions.push({step:'products',text:`请填写「${p.name||id}」的${label}（没有填0）。`});
          else validNum(p[key],`${name}${label}`,{max:key.endsWith('Pct')?100:Infinity});
        }
      }
      facts.set(ref,{id,p,qty,material:0,abnormalMaterial:0,materialRows:[],labor:0,laborHours:0,laborRows:[],extra:0,extraRows:[],overhead:0,allocations:[]});
    }
    function ledger(list,title,cb){
      list.forEach((row,i)=>{
        const label=`${title}第 ${i+1} 行`;
        const key=linked?row.productRef:String(row.product||'').trim();
        if(linked&&(typeof key!=='string'||(key!==''&&!refPattern.test(key)))){errors.push('明细产品身份编号无效');return;}
        if(!key||!pmap.has(key)){errors.push(`${label}的产品编号未在产品清单中找到。`);return;}
        cb(row,label,facts.get(key));
      });
    }
    ledger(materials,'材料', (r,label,f)=>{
      if(!String(r.name||'').trim())errors.push(label+'缺少材料名称。');
      if(!String(r.unit||'').trim())errors.push(label+'缺少材料计量单位。');
      const issued=validNum(r.issued,label+'领用量'),ret=validNum(r.returned,label+'退料量'),ab=validNum(r.abnormal,label+'异常耗用量'),price=validNum(r.unitCost,label+'材料单位成本');
      if([issued,ret,ab,price].some(v=>v===null))return;
      if(ret+ab>issued+1e-9){errors.push(label+'：退料量 + 异常耗用量不能超过领用量。');return;}
      const capital=(issued-ret-ab)*price,abCost=ab*price;
      f.material+=capital;f.abnormalMaterial+=abCost;
      f.materialRows.push({name:r.name,issued,returned:ret,abnormal:ab,capital,abCost,unit:r.unit,unitCost:price});
    });
    ledger(labor,'人工', (r,label,f)=>{
      if(!String(r.name||'').trim())errors.push(label+'缺少工序/岗位名称。');
      const hrs=validNum(r.hours,label+'实际人工工时'),rate=validNum(r.rate,label+'全口径小时人工成本');
      if(hrs===null||rate===null)return;
      f.laborHours+=hrs;f.labor+=hrs*rate;f.laborRows.push({name:r.name,hours:hrs,rate,cost:hrs*rate});
    });
    ledger(extras,'直接费用',(r,label,f)=>{
      if(!String(r.name||'').trim())errors.push(label+'缺少费用项目名称。');
      if(!['power','other'].includes(r.category))errors.push(label+'费用类型应为直接燃料动力或其他直接费用。');
      const amount=validNum(r.amount,label+'金额');if(amount===null)return;
      f.extra+=amount;f.extraRows.push({name:r.name,category:r.category,amount});
    });
    let idleTotal=0,overheadTotal=0,overheadAllocated=0;
    const poolReports=[];
    for(let j=0;j<pools.length;j++){
      const pool=pools[j],tag=`制造费用池第 ${j+1} 行（${pool.name||'未命名'}）`;
      if(!String(pool.name||'').trim())errors.push(tag+'缺少费用池名称。');
      if(!['fixed','variable'].includes(pool.type))errors.push(tag+'类型必须为固定或变动。');
      if(!own(DRIVERS,pool.driver))errors.push(tag+'分摊依据不支持。');
      if(!String(pool.center||'').trim())errors.push(tag+'缺少成本中心。');
      const amount=validNum(pool.amount,tag+'费用总额');
      if(amount===null||!own(DRIVERS,pool.driver)||!['fixed','variable'].includes(pool.type))continue;
      overheadTotal+=amount;
      if(!amount){poolReports.push({name:pool.name,center:pool.center,type:pool.type,driver:pool.driver,amount:0,totalDriver:0,rate:0,allocated:0,idle:0,rows:[]});continue;}
      const recipients=Array.from(facts.values()).filter(f=>pool.center==='ALL'||f.p.center===pool.center);
      if(!recipients.length){errors.push(tag+'未找到所属成本中心的产品；检查费用池与产品的车间名称是否一致。');continue;}
      const vals=[];let used=0,failed=false;
      for(const f of recipients){
        let value;
        if(pool.driver==='quantity')value=f.qty;
        else if(pool.driver==='materialCost')value=f.material;
        else if(pool.driver==='laborCost')value=f.labor;
        else if(pool.driver==='laborHours')value=f.laborHours;
        else if(!present(f.p,pool.driver)){
          questions.push({step:'products',text:`「${f.p.name}」需要填写${pool.driver==='custom'? (meta.customName||'自定义作业量'):DRIVERS[pool.driver]}，用于分摊「${pool.name}」。`});failed=true;continue;
        }else value=n(f.p[pool.driver]);
        if(!finite(value)||value<0){failed=true;continue;}
        vals.push({f,value});used+=value;
      }
      if(failed)continue;
      if(used<=0){errors.push(tag+'：受益产品的分配动因合计为0，不能将费用随意平均分摊。');continue;}
      let normal=null;
      if(pool.type==='fixed'){
        if(!present(pool,'normalCapacity')){questions.push({step:'overheads',text:`「${pool.name}」属于固定费用，请填写与分摊依据同单位的正常产能/正常作业量。`});continue;}
        normal=validNum(pool.normalCapacity,tag+'正常产能',{min:1e-12});if(normal===null)continue;
      }
      const denom=pool.type==='fixed'?Math.max(used,normal):used;
      const rate=amount/denom;
      const rows=vals.map(({f,value})=>{const alloc=rate*value;f.overhead+=alloc;f.allocations.push({pool:pool.name,type:pool.type,driver:pool.driver,value,rate,amount:alloc,totalDriver:used,normalCapacity:normal,center:pool.center});return{id:f.id,name:f.p.name,driverValue:value,amount:alloc};});
      const allocated=rows.reduce((s,r)=>s+r.amount,0);const idle=money(amount-allocated);
      overheadAllocated+=allocated;idleTotal+=idle;
      poolReports.push({name:pool.name,center:pool.center,type:pool.type,driver:pool.driver,amount,totalDriver:used,normalCapacity:normal,denominator:denom,rate,allocated,idle,rows});
      traces.push(`${pool.name}：${pool.type==='fixed'?'固定':'变动'}费用 ${f2(amount)} ÷ ${pool.type==='fixed'?`max(实际作业量 ${f4(used)}, 正常作业量 ${f4(normal)})`:`实际作业量 ${f4(used)}`} = 单位分配率 ${f4(rate)}；分配金额 ${f2(allocated)}，未分配 ${f2(idle)}。`);
    }
    if(errors.length||questions.length)return {valid:false,errors,questions,warnings,poolReports,products:[],totals:null};
    const results=[];
    let totalMaterial=0,totalAbnormal=0,totalLabor=0,totalExtra=0,totalOpening=0,totalClosing=0,totalFinished=0;
    for(const f of facts.values()){
      const p=f.p;const periodConv=f.labor+f.extra+f.overhead;
      let opening,closing,finished,eq=null;
      if(p.wipMode==='manual'){
        opening=pick(p,'openWIP');closing=pick(p,'closeWIP');
        const available=opening+f.material+periodConv;
        if(closing>available+1e-7)errors.push(`「${p.name}」期末在产品金额超过本期可归集成本（${available.toFixed(2)}）。`);
        finished=available-closing;
        if(closing>0)warnings.push(`「${p.name}」的期末在产品成本采用人工填报，需另外保留可靠的计量与凭据。`);
      }else{
        opening=pick(p,'openMat')+pick(p,'openConv');
        const euMat=f.qty+pick(p,'endQty')*pick(p,'endMatPct')/100;
        const euConv=f.qty+pick(p,'endQty')*pick(p,'endConvPct')/100;
        if(euMat<=0||euConv<=0){errors.push(`「${p.name}」约当产量必须大于0。`);continue;}
        const poolMat=pick(p,'openMat')+f.material;
        const poolConv=pick(p,'openConv')+periodConv;
        const perMat=poolMat/euMat,perConv=poolConv/euConv;
        const closingMat=pick(p,'endQty')*pick(p,'endMatPct')/100*perMat;
        const closingConv=pick(p,'endQty')*pick(p,'endConvPct')/100*perConv;
        closing=closingMat+closingConv;
        finished=f.qty*(perMat+perConv);
        eq={matEu:euMat,convEu:euConv,matUnit:perMat,convUnit:perConv,closingMat,closingConv,closingQty:pick(p,'endQty'),matPct:pick(p,'endMatPct'),convPct:pick(p,'endConvPct')};
        traces.push(`${p.name}：加权平均约当产量（材料 ${f4(euMat)}，加工 ${f4(euConv)}）；材料约当单位成本 ${f4(perMat)}、加工约当单位成本 ${f4(perConv)}；完工成本 ${f2(finished)}，期末在产品 ${f2(closing)}。`);
      }
      if(finished< -1e-7){errors.push(`「${p.name}」计算的完工成本为负，请核对。`);continue;}
      totalMaterial+=f.material;totalAbnormal+=f.abnormalMaterial;totalLabor+=f.labor;totalExtra+=f.extra;totalOpening+=opening;totalClosing+=closing;totalFinished+=finished;
      results.push({id:f.id,name:p.name,center:p.center,qty:f.qty,unit:p.unit,material:f.material,abnormalMaterial:f.abnormalMaterial,labor:f.labor,laborHours:f.laborHours,extra:f.extra,overhead:f.overhead,opening,closing,finished,unitCost:finished/f.qty,equivalent:eq,allocations:f.allocations,materialRows:f.materialRows,laborRows:f.laborRows,extraRows:f.extraRows});
      traces.push(`${p.name}：完工成本 = 期初在产品 ${f2(opening)} + 本期直接材料 ${f2(f.material)} + 直接人工 ${f2(f.labor)} + 其他直接费用 ${f2(f.extra)} + 分配制造费用 ${f2(f.overhead)} - 期末在产品 ${f2(closing)} = ${f2(finished)}；单位完工成本 ${f4(finished/f.qty)} 元/${p.unit}。`);
    }
    if(errors.length)return {valid:false,errors,questions,warnings,poolReports,products:results,totals:null};
    const available=totalOpening+totalMaterial+totalLabor+totalExtra+overheadAllocated;
    const diff=available-totalClosing-totalFinished;
    if(Math.abs(diff)>1e-6*Math.max(1,available))errors.push('成本勾稽校验不平衡，请排查数据：差额 '+diff);
    const poolDiff=overheadTotal-overheadAllocated-idleTotal;
    if(Math.abs(poolDiff)>1e-6*Math.max(1,overheadTotal))errors.push('制造费用池分配与未分配金额不平衡：差额 '+poolDiff);
    if(idleTotal>1e-7)warnings.push('存在因正常产能不足而未分配的固定制造费用：应作为当期费用单独核对，不计入存货。');
    if(totalAbnormal>1e-7)warnings.push('存在非正常材料耗用：已单列、不计入产品成本；其会计处理请与企业实际凭证核对。');
    if(pools.some(p=>p.driver==='quantity')&&new Set(products.map(p=>p.unit)).size>1)warnings.push('不同产品的完工单位不同，却使用“数量”分配制造费用；可能缺乏可比性，建议改用工时、面积或标准工时。');
    if(!pools.length)warnings.push('没有制造费用池。请确认生产间接费用确实为0，而不是漏录。');
    if (![totalMaterial,totalAbnormal,totalLabor,totalExtra,overheadTotal,overheadAllocated,idleTotal,totalOpening,totalClosing,totalFinished,available,diff,poolDiff,...results.map(p=>p.unitCost)].every(Number.isFinite)) errors.push('计算结果超出可表示范围，请检查输入数据。');
    const totals={material:totalMaterial,abnormalMaterial:totalAbnormal,labor:totalLabor,extra:totalExtra,overheadPool:overheadTotal,overheadAllocated,idle:idleTotal,opening:totalOpening,closing:totalClosing,finished:totalFinished,available,diff,poolDiff,objects:results.length};
    return{valid:errors.length===0,errors,questions,warnings,products:results,poolReports,totals,traces,meta};
  }
  return{DRIVERS,METHODS,sample,blank,calculate:validateAndCalculate};
});
