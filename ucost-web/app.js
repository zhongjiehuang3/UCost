/* UCost Manufacturing v0.2 browser app — self-contained, offline-first UI */
(function () {
'use strict';
const I = window.UCostI18n, tr = I.text, ui = I.ui;
const E = window.CostPilotMfg, L = window.UCostProductLinks, uuid = () => crypto.randomUUID();
let state = L.normalize(blankWorkspace(), uuid);
let active = 'setup';
let questionIndex = 0;
let rendering = false;

function blankWorkspace() {
  const workspace = E.blank();
  workspace.meta.customName = 'Custom driver';
  return workspace;
}

const demoLabels = new Map([
  ['示例 · 智能板材工厂', 'Example Sheet Metal Works'],
  ['切割长度', 'Cutting length'],
  ['米', 'm'],
  ['钢制门 A', 'Steel Door A'],
  ['隔断板 B', 'Partition Panel B'],
  ['钣金车间', 'Sheet Metal Workshop'],
  ['扇', 'doors'],
  ['㎡', 'm²'],
  ['镀锌钢板', 'Galvanised steel sheets'],
  ['张', 'sheets'],
  ['门框配件', 'Door frame fittings'],
  ['套', 'sets'],
  ['铝型材', 'Aluminium profiles'],
  ['玻璃面板', 'Glass panels'],
  ['冲压与装配', 'Stamping and assembly'],
  ['开料与焊接', 'Cutting and welding'],
  ['可直接计量的工序电费', 'Metered process electricity'],
  ['车间共享电费', 'Shared workshop electricity'],
  ['车间厂房租金', 'Workshop rent'],
  ['设备折旧', 'Equipment depreciation'],
  ['检验间接费用', 'Inspection overheads']
]);

function demoWorkspace() {
  const workspace = E.sample();
  const translate = (row, fields) => {
    for (const field of fields) row[field] = demoLabels.get(row[field]) ?? row[field];
  };
  translate(workspace.meta, ['company', 'customName', 'customUnit']);
  for (const product of workspace.products) translate(product, ['name', 'center', 'unit']);
  for (const material of workspace.materials) translate(material, ['name', 'unit']);
  for (const labour of workspace.labor) translate(labour, ['name']);
  for (const expense of workspace.extras) translate(expense, ['name']);
  for (const pool of workspace.pools) translate(pool, ['name', 'center']);
  return L.normalize(workspace, uuid);
}

const PAGES = [
  {
    id: 'setup',
    title: '核算设置',
    desc: '先确定核算期间、核算对象与成本口径，避免不同口径混算。',
    subtitle: '企业与方法'
  },
  {
    id: 'products',
    title: '生产对象与在产品',
    desc: '按产品品种或生产批次建立成本对象，并确定完工数量、费用动因与在产品成本。',
    subtitle: '产品 / 批次'
  },
  {
    id: 'materials',
    title: '材料实际耗用',
    desc: '登记领料、退料与异常耗用，自动按材料计量单位计算直接材料成本。',
    subtitle: '材料台账'
  },
  {
    id: 'labor',
    title: '直接人工与动力',
    desc: '按人工工时乘以单位人工成本，并单独归集可追溯的生产燃料、动力等直接费用。',
    subtitle: '直接人工'
  },
  {
    id: 'overheads',
    title: '制造费用分摊',
    desc: '每个共同费用池可以选择不同的分配动因；固定制造费用考虑正常产能。',
    subtitle: '制造费用池'
  },
  {
    id: 'report',
    title: '成本核算报告',
    desc: '查看完工产品成本、单位成本、在产品、费用分摊明细与核算勾稽校验。',
    subtitle: '核算结果'
  }
];

const $ = id => document.getElementById(id);
const fmt = (x, dec = 2) =>
  new Intl.NumberFormat('en-GB', { minimumFractionDigits: dec, maximumFractionDigits: dec })
    .format(Number(x || 0));
const esc = s =>
  String(s == null ? '' : s)
    .replace(
      /[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = x => '¥ ' + fmt(x);
const str = s => s == null ? '' : String(s);
const input = (coll, i, key, value, opts = {}) => {
  const attr = `data-coll="${coll}" data-index="${i}" data-key="${key}"`;
  const typ = opts.type || 'text';
  const wide = opts.wide ? ' wide' : opts.narrow ? ' narrow' : '';
  return `<input class="cell-input${wide}" type="${typ}" ${typ === 'number' ? 'min="0" step="any"' : ''} value="${esc(value)}" ${attr} aria-label="${esc(opts.label || key)}" />`;
};
const field = (label, body, hint = '') => `<div class="field"><label>${esc(label)}${body}</label>${
  hint ? `<div class="hint">${esc(hint)}</div>` : ''}</div>`;
const fullInput = (coll, i, key, value, label, opts = {}) => {
  const typ = opts.type || 'text';
  return field(label,
    `<input type="${typ}" ${typ === 'number' ? 'min="0" step="any"' : ''} data-coll="${coll}" data-index="${i}" data-key="${key}" value="${esc(value)}" placeholder="${esc(opts.placeholder || '')}" />`,
    opts.hint || '');
};
const select = (coll, i, key, val, items, cls = 'cell-select') =>
  `<select class="${cls}" data-coll="${coll}" data-index="${i}" data-key="${key}">${
    items
      .map(
        it => `<option value="${esc(it[0])}" ${String(it[0]) === String(val) ? 'selected' : ''} ${it[2] ? 'disabled' : ''}>${esc(it[1])}</option>`)
      .join('')}</select>`;
const fullSelect = (coll, i, key, val, items, label) =>
  field(label, select(coll, i, key, val, items, 'cell-select'));
const check = (coll, i, key, val, label) =>
  `<label class="checkline"><input type="checkbox" data-coll="${coll}" data-index="${i}" data-key="${key}" ${val ? 'checked' : ''}/>${esc(label)}</label>`;

function blankProduct() {
  return {
    id: '',
    name: '',
    center: 'Workshop 1',
    qty: '',
    unit: 'pieces',
    machineHours: '',
    area: '',
    weight: '',
    batches: '',
    custom: '',
    materialsConfirmed: false,
    laborConfirmed: false,
    wipMode: 'manual',
    openWIP: '',
    closeWIP: '',
    openMat: '',
    openConv: '',
    endQty: '',
    endMatPct: '',
    endConvPct: ''
  };
}

const ROW_DEFAULTS = {
  materials:
    { product: '', name: '', unit: 'kg', issued: '', returned: 0, abnormal: 0, unitCost: '' },
  labor: { product: '', name: '', hours: '', rate: '' },
  extras: { product: '', name: '', category: 'power', amount: '' },
  pools: {
    name: '',
    center: 'ALL',
    type: 'variable',
    amount: '',
    driver: 'machineHours',
    normalCapacity: ''
  }
};

const COLUMNS = {
  products: [
    'productRef',
    'id',
    'name',
    'center',
    'qty',
    'unit',
    'machineHours',
    'area',
    'weight',
    'batches',
    'custom',
    'materialsConfirmed',
    'laborConfirmed',
    'wipMode',
    'openWIP',
    'closeWIP',
    'openMat',
    'openConv',
    'endQty',
    'endMatPct',
    'endConvPct'
  ],
  materials:
    ['productRef', 'product', 'name', 'unit', 'issued', 'returned', 'abnormal', 'unitCost'],
  labor: ['productRef', 'product', 'name', 'hours', 'rate'],
  extras: ['productRef', 'product', 'name', 'category', 'amount'],
  pools: ['name', 'center', 'type', 'amount', 'driver', 'normalCapacity']
};

function renderNav() {
  $('nav').innerHTML =
    PAGES
      .map(
        (t, i) => `<button class="navbtn ${t.id === active ? 'active' : ''}" data-step="${t.id}"><span class="navnum">0${i + 1}</span><span><b>${esc(tr(t.subtitle))}</b><small>${
          t.id === 'setup'       ? tr('确定核算口径') :
            t.id === 'products'  ? tr('登记完工及在产') :
            t.id === 'materials' ? tr('耗用与异常损失') :
            t.id === 'labor'     ? tr('人工工时与电费') :
            t.id === 'overheads' ? tr('多种动因分配') :
                                   tr('成本勾稽与导出')}</small></span></button>`)
      .join('');
}

function renderSetup() {
  const m = state.meta;
  $('step-setup').innerHTML =
    ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">▤</span> 基本核算信息</h2><p>一套账对应一个核算期间；跨月、跨车间的成本请按相同口径归集。</p></div><span class="flag">第 1 / 6 步</span></div>
<div class="fieldgrid">${fullInput('meta', 0, 'company', m.company, tr('企业名称'), {
      placeholder: tr('例：XX机械制造有限公司')
    })}${fullInput('meta', 0, 'period', m.period, tr('核算期间'), { placeholder: '2026-10' })}${
      fullSelect('meta',
        0,
        'method',
        m.method,
        Object.entries(E.METHODS).map(([key, label]) => [key, tr(label)]),
        tr('产品成本核算方式'))}${
      fullSelect(
        'meta', 0, 'currency', m.currency, [['CNY', tr('人民币 CNY')]], tr('核算货币'))}</div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">◈</span> 自定义成本动因</h2><p>常见动因已内置工时、机器工时、平方米、重量、件数和批次数；这里可以额外定义一个工厂特有指标。</p></div></div><div class="fieldgrid">${
      fullInput('meta', 0, 'customName', m.customName, tr('自定义动因名称'), {
        placeholder: tr('例：焊缝长度')
      })}${fullInput('meta', 0, 'customUnit', m.customUnit, tr('自定义动因单位'), {
      placeholder: tr('例：米')
    })}</div><div class="info" style="margin-top:17px"><b>如何选择核算方法？</b> 大批连续生产、按同种产品归集通常采用品种法；订单型、小批量生产通常采用分批法。复杂的多步骤生产可建立不同成本对象进行管理分析，但本版<b>尚不支持多步骤逐步结转分步法</b>，不能将其当作已实现的财务结账功能。</div></div>
<div class="panel"><div class="panel-header"><h2>计算口径及隐私</h2></div><div class="info">直接材料按「实际领用 − 退料 − 单列的非正常耗用」乘以材料单价归集；直接人工按工时 × 含用工成本的小时费率计；制造费用按每个费用池指定的动因分摊。核算在浏览器内完成；本机草稿保存在当前浏览器。登录后可手动保存到个人云端或读取云端数据，不会自动上传。</div><div class="toolbar-row" style="margin-top:14px"><button class="btn danger" data-action="clear">清空当前核算数据</button><button class="btn soft" data-action="clearSaved">删除本机已保存的草稿</button></div></div>`;
}

function renderProducts() {
  let cards =
    state.products
      .map((p, i) => {
        const index = i + 1;
        const isEq = p.wipMode === 'equivalent';
        return ui`<article class="product-card"><div class="product-head"><div><b>成本对象 #${String(index).padStart(2, '0')}</b><span class="prod-tag">${esc(p.name || tr('未命名产品'))}</span></div><button class="btn danger small" data-remove="products" data-i="${i}">删除对象</button></div>
<div class="fieldgrid four">${fullInput('products', i, 'id', p.id, tr('产品 / 批次唯一编号'), {
          placeholder: tr('例：SKU-001')
        })}${fullInput('products', i, 'name', p.name, tr('产品 / 批次名称'), {
          placeholder: tr('例：零件A')
        })}${fullInput('products', i, 'center', p.center, tr('成本中心 / 车间'))}${fullInput('products', i, 'qty', p.qty, tr('本期完工数量'), { type: 'number' })}${
          fullInput(
            'products', i, 'unit', p.unit, tr('完工数量单位'), { placeholder: tr('件/米/㎡/吨') })}${
          fullSelect('products',
            i,
            'wipMode',
            p.wipMode,
            [['manual', tr('手工已核定期末在产')], ['equivalent', tr('加权平均约当产量')]],
            tr('在产品计算方法'))}</div>
<details class="subdetails"><summary>展开分配动因（按选用的费用分摊依据填写）</summary><div class="fieldgrid four">${
          fullInput('products', i, 'machineHours', p.machineHours, tr('机器工时 / h'), {
            type: 'number'
          })}${fullInput('products', i, 'area', p.area, tr('面积 / ㎡'), { type: 'number' })}${fullInput('products', i, 'weight', p.weight, tr('加工重量 / kg'), { type: 'number' })}${
          fullInput('products', i, 'batches', p.batches, tr('生产批次 / 次'), { type: 'number' })}${
          fullInput('products',
            i,
            'custom',
            p.custom,
            `${state.meta.customName || tr('自定义动因')} / ${state.meta.customUnit || tr('单位')}`,
            {
              type: 'number'
            })}</div><div class="hint" style="margin-top:10px">这些数字代表当前成本中心、当前期间该产品对应的实际作业量；不是单件用量。</div></details>
<div class="subsection">在产品成本（WIP）</div><div class="fieldgrid four">${
          isEq ?
            fullInput(
              'products', i, 'openMat', p.openMat, tr('期初在产品材料成本'), { type: 'number' }) +
              fullInput(
                'products', i, 'openConv', p.openConv, tr('期初在产品加工成本'), { type: 'number' }) +
              fullInput('products', i, 'endQty', p.endQty, tr('期末在产品数量'), { type: 'number' }) +
              fullInput(
                'products', i, 'endMatPct', p.endMatPct, tr('材料完工程度 %'), { type: 'number' }) +
              fullInput(
                'products', i, 'endConvPct', p.endConvPct, tr('加工完工程度 %'), { type: 'number' }) :
            fullInput('products', i, 'openWIP', p.openWIP, tr('期初在产品成本'), { type: 'number' }) +
              fullInput('products', i, 'closeWIP', p.closeWIP, tr('期末在产品成本（已核定）'), {
                type: 'number'
              })}</div>
<div class="prod-checks">${
          check('products',
            i,
            'materialsConfirmed',
            p.materialsConfirmed,
            tr('已核对该产品全部材料台账（无材料也需确认）'))}${
          check('products',
            i,
            'laborConfirmed',
            p.laborConfirmed,
            tr('已核对该产品全部直接人工（无人工也需确认）'))}</div></article>`;
      })
      .join('');
  $('step-products').innerHTML =
    ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">▦</span> 成本核算对象</h2><p>每个对象单独计算完工成本；不同产品的计量单位可以不同，不会直接相加计算单位成本。</p></div><div class="toolbar-row"><button class="btn soft small" data-export-csv="products">下载 CSV</button><label class="btn soft small file-btn">导入 CSV <input type="file" class="sr-only" data-import-csv="products" accept=".csv,text/csv" /></label><button class="btn primary small" data-add="products">+ 添加产品</button></div></div>
${cards || tr('<div class="empty">还没有产品。请添加第一个产品或导入 CSV。</div>')}<div class="info">约当产量法按<b>加权平均法</b>计算材料与加工两类约当单位成本。仅适用于所选成本对象的单阶段、合适的工艺与完工程度口径；材料可一次投入、加工费逐步发生。跨工序转入/转出、联副产品、返工成本需单独建模。</div></div>`;
}

function productOptions(row) {
  const opts = state.products.map(
    p => [p.productRef, `${p.id || tr('（未填编号）')} · ${p.name || tr('未命名')}`]);
  if (row.productRef && !opts.some(o => o[0] === row.productRef))
    opts.unshift([row.productRef, ui`⚠ 未关联 ${row.product || ''}`, true]);
  const placeholder = !row.productRef && row.product ? ui`⚠ 未关联 ${row.product}` : tr('选择产品');
  return [['', placeholder], ...opts];
}

function centerOptions(value) {
  const centers = Array.from(new Set(state.products.map(p => p.center).filter(Boolean)));
  const opts = [['ALL', tr('全厂 / 全成本中心')], ...centers.map(c => [c, c])];
  if (value && !opts.some(o => o[0] === value)) opts.push([value, ui`⚠ 无产品 ${value}`]);
  return opts;
}

function listTable(type, cols) {
  const rows = state[type];
  if (!rows.length)
    return ui`<div class="empty">尚无${
      type === 'materials' ? tr('材料耗用') :
        type === 'labor'   ? tr('人工工时') :
        type === 'extras'  ? tr('直接费用') :
                             tr('制造费用池')}记录。没有该项业务也必须在核对项中明确确认。</div>`;
  let headers = cols.map(c => `<th>${esc(c[1])}</th>`).join('');
  const rowHtml = rows.map((row, index) => {
    let cells = cols.map(([key, label, kind]) => {
      let html;
      if (key === 'product') {
        html = select(type, index, 'productRef', row.productRef, productOptions(row));
      } else if (key === 'center') {
        html = select(type, index, key, row[key], centerOptions(row[key]));
      } else if (key === 'category') {
        html = select(type, index, key, row[key], [
          ['power', tr('直接燃料动力')],
          ['other', tr('其他直接费用')]
        ]);
      } else if (key === 'type') {
        html = select(type, index, key, row[key], [
          ['variable', tr('变动制造费用')],
          ['fixed', tr('固定制造费用')]
        ], 'cell-select short');
      } else if (key === 'driver') {
        html = select(type, index, key, row[key], Object.entries(E.DRIVERS).map(
          ([driver, description]) => [
            driver,
            driver === 'custom'
              ? `${state.meta.customName || tr('自定义作业量')} (${state.meta.customUnit || tr('单位')})`
              : tr(description)
          ]
        ));
      } else {
        html = input(type, index, key, row[key], {
          type: kind === 'number' ? 'number' : 'text',
          wide: kind === 'wide',
          narrow: kind === 'number',
          label
        });
      }
      return `<td>${html}</td>`;
    }).join('');

    if (type === 'materials') {
      // This row preview is independent of the engine's full validation.
      const issuedQty = Number(row.issued);
      const returnedQty = Number(row.returned);
      const abnormalQty = Number(row.abnormal);
      const unitCost = Number(row.unitCost);
      const canPreview =
        !(row.issued === '' || row.unitCost === '') &&
        [issuedQty, returnedQty, abnormalQty, unitCost].every(Number.isFinite) &&
        issuedQty >= returnedQty + abnormalQty;
      const costPreview = canPreview
        ? money((issuedQty - returnedQty - abnormalQty) * unitCost)
        : tr('待核对');
      cells += `<td class="numeric min-num">${costPreview}</td>`;
    }
    return ui`<tr>${cells}<td><button class="btn danger small" data-remove="${type}" data-i="${index}" aria-label="删除第${index + 1}行">×</button></td></tr>`;
  }).join('');

  if (type === 'materials') headers += tr('<th>计入材料成本</th>');
  headers += tr('<th>操作</th>');
  return `<div class="table-scroller"><table class="table"><thead><tr>${headers}</tr></thead><tbody>${rowHtml}</tbody></table></div>`;
}

const actionBar = (type) =>
  ui`<div class="toolbar-row no-print"><button class="btn soft small" data-export-csv="${type}">下载 CSV 模板/数据</button><label class="btn soft small file-btn">导入 CSV <input type="file" class="sr-only" data-import-csv="${type}" accept=".csv,text/csv" /></label><button class="btn primary small" data-add="${type}">+ 添加一行</button></div>`;

function renderMaterials() {
  const cols = [
    ['product', tr('产品编号')],
    ['name', tr('材料名称'), 'wide'],
    ['unit', tr('计量单位')],
    ['issued', tr('领用量'), 'number'],
    ['returned', tr('退料量'), 'number'],
    ['abnormal', tr('非正常耗用量'), 'number'],
    ['unitCost', tr('单价(元/单位)'), 'number']
  ];
  $('step-materials').innerHTML =
    ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">◫</span> 材料领退料记录</h2><p>逐产品、逐材料输入不同单位：公斤、米、平方米、张、件均可；费用自动按对应单价计算。</p></div>${actionBar('materials')}</div>${listTable('materials', cols)}<div class="info" style="margin-top:16px"><b>核心公式：</b>可资本化材料成本 =（领用量 − 退料量 − 单列的非正常耗用量）× 单价。正常生产损耗仍包含在实际耗用中；非正常耗用另列为损失候选项，不能再次计入产品成本。单价必须来自企业已确定的存货计价政策（如先进先出、加权平均），<b>本版不自动重算原材料出库单价</b>。</div></div>`;
}

function renderLabor() {
  const lab = [
    ['product', tr('产品编号')],
    ['name', tr('工序/岗位'), 'wide'],
    ['hours', tr('人工工时(h)'), 'number'],
    ['rate', tr('含附加用工成本/小时'), 'number']
  ];
  const extra = [
    ['product', tr('产品编号')],
    ['name', tr('直接费用项目'), 'wide'],
    ['category', tr('归集类别')],
    ['amount', tr('本期实际金额(元)'), 'number']
  ];
  $('step-labor').innerHTML =
    ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">◷</span> 直接人工工时台账</h2><p>按产品实际工时 × 综合人工小时费率归集，费率应包含企业所采用口径下的工资及相关人工成本。</p></div>${actionBar('labor')}</div>${listTable('labor', lab)}<div class="info" style="margin-top:16px">例：A 产品组装工时 180 小时 × ¥42/小时 = ¥7,560。人工工时也可以用于多个费用池的动因分摊，但<b>分摊机器/管理费用不等于重复计入直接工资</b>。</div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">⌁</span> 可直接归属的燃料、动力及其他费用</h2><p>只填可以直接追溯到某个产品的费用；共同生产电费、厂房租金等填在下一步制造费用池。</p></div>${actionBar('extras')}</div>${listTable('extras', extra)}<div class="prod-checks">${
      check('meta',
        0,
        'extraConfirmed',
        state.meta.extraConfirmed,
        tr('已核对所有可直接归属的燃料动力及其他生产费用（没有填报项也需确认）'))}</div></div>`;
}

function renderOverheads() {
  const cols = [
    ['name', tr('费用池名称'), 'wide'],
    ['center', tr('所属车间/成本中心')],
    ['type', tr('费用性质')],
    ['amount', tr('费用金额(元)'), 'number'],
    ['driver', tr('分摊动因')],
    ['normalCapacity', tr('固定费正常产能(动因单位)'), 'number']
  ];
  $('step-overheads').innerHTML =
    ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">⟁</span> 多费用池分摊规则</h2><p>同一个产品可以承担多个费用池；不同费用池可以使用面积、机器工时、人工工时、批次数等不同动因。</p></div>${actionBar('pools')}</div>${listTable('pools', cols)}<div class="prod-checks">${
      check('meta',
        0,
        'overheadConfirmed',
        state.meta.overheadConfirmed,
        tr('已确认本期间所有应分配的生产制造费用池均已登记（没有也需确认）'))}</div></div>
<div class="panel"><div class="panel-header"><h2>两种分配公式</h2></div><div class="fieldgrid"><div class="info"><b>变动制造费用</b><p>费用池总额 ÷ 受益产品实际动因合计 × 各产品动因值。</p><p>例如电费 ¥12,000，A 产品机器工时 130、B 产品 90，则 A 分配 ¥7,090.91。</p></div><div class="info"><b>固定制造费用</b><p>费用池总额 ÷ max(实际动因总量，正常产能动因总量) × 各产品实际动因。</p><p>正常产能不足时未分配部分单列为期间费用，不自动计入存货。</p></div></div><div class="info warn" style="margin-top:14px">注意：面积可作为共享场地费用的受益依据，但固定厂房费用使用的“正常产能”与面积是否可比需要企业会计政策核定；不同工序、不同生产线及联产品共同成本，需要根据真实工艺决定受益对象。此版不自动优化或判断分摊标准是否合理。</div></div>`;
}

function renderReport() {
  const report = I.engineResult(E.calculate(state), state);
  const main = $('step-report');
  if (!report.valid) {
    const issues = [
      ...report.errors.map(x => ({ text: x, err: true })),
      ...report.questions.map(x => ({ text: x.text, step: x.step, err: false }))
    ];
    main.innerHTML =
      ui`<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">!</span> 成本暂不能出具</h2><p>为防止把缺少的数字当作0，本系统在必要数据缺失或账目异常时停止出具结果。</p></div><span class="flag gold">需补充 ${issues.length} 项</span></div><ul class="warnlist">${
        issues.slice(0, 35)
          .map(x => `<li class="${x.err ? 'error' : ''}">${esc(x.text)} ${
                 x.step ? ui`<button class="btn soft small" data-step="${x.step}" style="margin-left:6px">去补数</button>` :
                          ''}</li>`)
          .join('')}</ul>${
        issues.length > 35 ?
          ui`<div class="hint">另有 ${issues.length - 35} 项未显示，请逐步补充。</div>` :
          ''}</div>`;
    return;
  }
  const totals = report.totals;
  const maxUnitCost = Math.max(...report.products.map(p => p.unitCost), 1);
  main.innerHTML = ui`<div class="report-top"><div class="metric important"><div class="k">本期完工产品总成本</div><div class="v">${money(totals.finished)}</div><div class="sub">各产品成本相加，不混合单位成本</div></div><div class="metric"><div class="k">本期直接材料成本</div><div class="v">${money(totals.material)}</div><div class="sub">不含单列非正常耗用</div></div><div class="metric"><div class="k">本期制造费用已分配</div><div class="v">${money(totals.overheadAllocated)}</div><div class="sub">共 ${report.poolReports.length} 个费用池</div></div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">▤</span> 各产品完工成本明细</h2><p>不同计量单位采用各自的完工量计算单位成本；不出具无意义的“全厂平均单价”。</p></div><div class="toolbar-row"><button class="btn soft small" id="exportResult">导出成本结果 CSV</button><button class="btn soft small" id="printReport">打印 / 存为 PDF</button></div></div>
<div class="table-scroller"><table class="table"><thead><tr><th>产品 / 批次</th><th>车间</th><th>本期完工</th><th class="numeric">材料</th><th class="numeric">人工</th><th class="numeric">其他直接费</th><th class="numeric">分配制造费</th><th class="numeric">期初在产</th><th class="numeric">期末在产</th><th class="numeric">完工成本</th><th class="numeric">单位成本</th></tr></thead><tbody>${
    report.products
      .map(
        p => `<tr><td><strong>${esc(p.name)}</strong><div class="muted">${esc(p.id)}</div></td><td>${esc(p.center)}</td><td>${fmt(p.qty, 2)} ${esc(p.unit)}</td>${
            [p.material, p.labor, p.extra, p.overhead, p.opening, p.closing, p.finished]
              .map(x => `<td class="numeric">${fmt(x)}</td>`)
              .join('')}<td class="numeric"><b>${fmt(p.unitCost, 4)} /${esc(p.unit)}</b></td></tr>`)
      .join('')}</tbody></table></div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">⇄</span> 生产成本勾稽</h2><p>各项目是成本流转汇总。两处差额必须为 0（允许浮点显示误差）。</p></div><span class="flag">✓ 平衡检查通过</span></div><div class="callout"><div><div class="label">可供分配的本期生产成本</div><div class="value">${money(totals.available)}</div></div><div><div class="label">期末在产品成本</div><div class="value">${money(totals.closing)}</div></div><div><div class="label">完工入库产品成本</div><div class="value">${money(totals.finished)}</div></div></div><div class="info" style="margin-top:14px"><b>公式</b> = 期初在产品 ${fmt(totals.opening)} + 直接材料 ${fmt(totals.material)} + 直接人工 ${fmt(totals.labor)} + 其他直接费 ${fmt(totals.extra)} + 分配制造费 ${fmt(totals.overheadAllocated)} − 期末在产品 ${fmt(totals.closing)} = 完工成本 ${fmt(totals.finished)}。<br/><b>勾稽差额：</b>${fmt(totals.diff, 6)} 元。<b>费用池平衡：</b>费用总额 ${fmt(totals.overheadPool)} = 已分配 ${fmt(totals.overheadAllocated)} + 未分配 ${fmt(totals.idle)}；差额 ${fmt(totals.poolDiff, 6)} 元。</div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">◉</span> 共享制造费用池分摊明细</h2><p>分配依据、分配率、成本中心及未分配固定费用都可逐条追溯。</p></div></div><div class="table-scroller"><table class="table"><thead><tr><th>费用池</th><th>成本中心</th><th>分摊依据</th><th class="numeric">费用总额</th><th class="numeric">实际动因总量</th><th class="numeric">分摊率</th><th class="numeric">已分配</th><th class="numeric">未分配</th></tr></thead><tbody>${
    report.poolReports
      .map(
        p => `<tr><td><strong>${esc(p.name)}</strong><div class="muted">${p.type === 'fixed' ? tr('固定') : tr('变动')}</div></td><td>${esc(p.center === 'ALL' ? tr('全厂') : p.center)}</td><td>${esc(p.driver === 'custom' ? state.meta.customName : tr(E.DRIVERS[p.driver]))}</td><td class="numeric">${fmt(p.amount)}</td><td class="numeric">${fmt(p.totalDriver, 3)}</td><td class="numeric">${fmt(p.rate, 4)}</td><td class="numeric">${fmt(p.allocated)}</td><td class="numeric">${fmt(p.idle)}</td></tr>`)
      .join('')}</tbody></table></div>${
    report.poolReports
      .map(
        p => ui`<details class="subdetails"><summary>${esc(p.name)} · 产品分配详情（${p.rows.length}项）</summary><div class="table-scroller"><table class="table"><thead><tr><th>受益产品</th><th class="numeric">动因使用量</th><th class="numeric">费用分配</th></tr></thead><tbody>${
          p.rows
            .map(x => `<tr><td>${esc(x.name)}</td><td class="numeric">${fmt(x.driverValue, 3)}</td><td class="numeric">${money(x.amount)}</td></tr>`)
            .join('')}</tbody></table></div></details>`)
      .join('')}</div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">◇</span> 非正常消耗与闲置产能</h2><p>不直接构成上述产品存货成本的金额单列，需结合会计政策和凭证核对。</p></div></div><div class="callout"><div><div class="label">材料非正常耗用（单列）</div><div class="value">${money(totals.abnormalMaterial)}</div></div><div><div class="label">固定制造费用未分配</div><div class="value">${money(totals.idle)}</div></div><div><div class="label">成本对象数量</div><div class="value">${totals.objects}</div></div></div></div>
<div class="panel"><div class="panel-header"><div><h2><span class="section-icon">≡</span> 核算说明、警示与追溯公式</h2><p>导出前请由熟悉企业生产过程的成本会计复核。</p></div></div>${
    report.warnings.length ?
      `<ul class="warnlist">${report.warnings.map(w => `<li>${esc(w)}</li>`).join('')}</ul>` :
      tr(
        '<div class="info">当前输入未触发额外警示。</div>')}<details class="subdetails" open><summary>展开逐条计算追溯 (${report.traces.length} 条)</summary><div class="audit">${
    report.traces.map(x => `<div>${esc(x)}</div>`).join('')}</div></details><div class="source" style="margin-top:15px">这是一份管理核算报告，不自动生成总账凭证，不包含存货跌价测试、各批次产成品发出计价、税务处理或复杂多步骤成本结转。</div></div>`;
}

function guide() {
  const report = I.engineResult(E.calculate(state), state);
  let issues = [...report.errors.map(text => ({ text, step: active, err: true })), ...report.questions];
  if (report.valid) issues = [];
  const count = issues.length;
  if (!count) {
    $('guideContent').innerHTML = tr(
      '<div class="okicon">✓</div><div class="guide-ask" style="margin-top:8px">数据已通过当前规则校验</div><div class="guide-note">可以进入「核算报告」查看成本明细与费用分摊。注意：系统无法替代企业对原始凭证真实性的核对。</div>');
    $('guideGo').disabled = false;
    $('guideGo').textContent = tr('查看报表');
    $('guideNext').disabled = true;
    return;
  }
  questionIndex = ((questionIndex % count) + count) % count;
  const issue = issues[questionIndex];
  $('guideContent').innerHTML = ui`<div class="guide-kicker">待确认 ${questionIndex + 1} / ${count} ${issue.err ? tr('· 数据错误') : tr('· 缺失或未确认')}</div><div class="guide-ask">${esc(issue.text)}</div><div class="guide-note">没发生的金额请明确填 0；不清楚的金额先保持空白，防止系统给出虚假的准确结果。</div>`;
  $('guideGo').disabled = false;
  $('guideGo').textContent = issue.err ? tr('检查当前数据') : tr('前往补充');
  $('guideNext').disabled = count === 1;
}

function render() {
  if (rendering) return;
  rendering = true;
  try {
    const page = PAGES.find(p => p.id === active);
    $('pageTitle').textContent = tr(page.title);
    $('pageDesc').textContent = tr(page.desc);
    $('crumbActive').textContent = tr(page.title);
    renderNav();
    PAGES.forEach(p => $('step-' + p.id).classList.toggle('hidden', p.id !== active));
    if (active === 'setup') renderSetup();
    else if (active === 'products') renderProducts();
    else if (active === 'materials') renderMaterials();
    else if (active === 'labor') renderLabor();
    else if (active === 'overheads') renderOverheads();
    else renderReport();

    let result = E.calculate(state);
    $('globalStatus').textContent =
      result.valid ? tr('✓ 核算完成 · 可复核') : ui`待核对 ${result.errors.length + result.questions.length} 项`;
    $('globalStatus').classList.toggle('alert', !result.valid);
    $('prevStep').disabled = active === 'setup';
    $('nextStep').disabled = active === 'report';
    $('nextStep').textContent = active === 'overheads' ? tr('生成成本报告 →') : tr('下一步 →');
    guide();
  } finally {
    rendering = false;
  }
}

function go(page) {
  if (!PAGES.some(p => p.id === page)) return;
  active = page;
  questionIndex = 0;
  render();
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function findQuestionStep() {
  const result = E.calculate(state);
  const question = result.questions[questionIndex % Math.max(1, result.questions.length)];
  return result.valid ? 'report' : question ? question.step : active;
}

function put(coll, index, key, value) {
  if (coll === 'meta') {
    state.meta[key] = value;
    return;
  }
  if (!state[coll] || !state[coll][index]) return;
  const row = state[coll][index];
  if (coll === 'products' && key === 'id') {
    L.rename(state, row, value);
    return;
  }
  if (['materials', 'labor', 'extras'].includes(coll) && key === 'productRef') {
    L.bind(row, value, state.products);
    return;
  }
  row[key] = value;
}

function download(filename, text, mime = 'text/plain;charset=utf-8') {
  const blob = new Blob([text], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 2000);
}

const csvValue = v => {
  if (v === null || v === undefined) return '';
  let s = String(v);
  if (typeof v === 'string' && /^[\t\r\n ]*[=+@-]/.test(s)) s = "'" + s;
  return '"' + s.replace(/"/g, '""') + '"';
};
const csv = (headers, rows) =>
  '\ufeff' + [headers, ...rows].map(row => row.map(csvValue).join(',')).join('\r\n') + '\r\n';

function exportCsv(type) {
  const fields = COLUMNS[type];
  const rows =
    state[type].length ? state[type] : [type === 'products' ? blankProduct() : ROW_DEFAULTS[type]];
  download(`UCost_${type}_${state.meta.period || 'template'}.csv`,
    csv(fields, rows.map(r => fields.map(k => r[k] ?? ''))),
    'text/csv;charset=utf-8');
}

function parseCsv(data) {
  const source = data.replace(/^\ufeff/, '');
  let rows = [], row = [], field = '', quoted = false;
  for (let i = 0; i < source.length; i++) {
    let character = source[i];
    if (quoted) {
      if (character === '"' && source[i + 1] === '"') {
        field += '"';
        i++;
      } else if (character === '"') {
        quoted = false;
      } else {
        field += character;
      }
    } else if (character === '"') {
      quoted = true;
    } else if (character === ',') {
      row.push(field);
      field = '';
    } else if (character === '\n') {
      row.push(field.replace(/\r$/, ''));
      field = '';
      if (row.some(x => x.trim() !== '')) rows.push(row);
      row = [];
    } else {
      field += character;
    }
  }
  if (quoted) throw Error(tr('CSV 引号未闭合'));
  if (field !== '' || row.length) {
    row.push(field.replace(/\r$/, ''));
    if (row.some(x => x.trim() !== '')) rows.push(row);
  }

  if (!rows.length) throw Error(tr('文件为空'));
  const headers = rows.shift().map(x => x.trim());
  if (new Set(headers).size !== headers.length) throw Error(tr('CSV 表头重复'));
  return { headers, rows: rows.map(r => Object.fromEntries(headers.map((h, i) => [h, r[i] ?? '']))) };
}

function importCsv(type, file) {
  if (!file) return;
  if (file.size > 20 * 1024 * 1024) {
    alert(tr('CSV 文件超过 20 MB，请拆分后重试。'));
    return;
  }
  const reader = new FileReader();
  reader.onload = () => {
    try {
      const { headers, rows } = parseCsv(String(reader.result));
      const wanted = COLUMNS[type];
      const required = wanted.filter(k => k !== 'productRef');
      if (!required.every(k => headers.includes(k))) {
        throw Error(tr('缺少必要表头：') + required.filter(k => !headers.includes(k)).join(', '));
      }
      if (!rows.length) throw Error(tr('没有数据行'));

      const typed = rows.map(raw => {
        const row = type === 'products' ? blankProduct() : { ...ROW_DEFAULTS[type] };
        for (const key of wanted) {
          let value = raw[key] ?? '';
          if (['materialsConfirmed', 'laborConfirmed'].includes(key)) {
            value = String(value).toLowerCase() === 'true' || value === '1';
          }
          row[key] = value;
        }
        return row;
      });

      if (!window.confirm(ui`导入 ${rows.length} 行 ${type} 数据？将替换当前页面该类记录；请先导出 JSON 备份。`)) {
        return;
      }
      const imported = L.importRows(type, typed, headers.includes('productRef'), uuid);
      const candidate = L.normalize({ ...state, [type]: imported }, uuid);
      state = candidate;
      questionIndex = 0;
      render();
      alert(
        tr('已导入 ') + rows.length + tr(' 行。请检查页面的待确认问题。') +
        (!headers.includes('productRef') && ['materials', 'labor', 'extras'].includes(type)
          ? ' ' + tr('旧版明细需要重新选择产品。')
          : '')
      );
    } catch (e) {
      alert(tr('CSV 导入失败：') + I.message(e.message));
    }
  };
  reader.onerror = () => alert(tr('CSV 文件读取失败'));
  reader.readAsText(file, 'utf-8');
}

function exportResults() {
  const result = E.calculate(state);
  if (!result.valid) {
    alert(tr('仍有缺失或错误项目，不能导出结果。'));
    return;
  }
  const headers = [
    'id',
    'name',
    'center',
    'qty',
    'unit',
    'material',
    'abnormalMaterial',
    'labor',
    'extra',
    'overhead',
    'openingWIP',
    'closingWIP',
    'finishedCost',
    'unitCost'
  ];
  download(
    ui`UCost_制造业成本核算_${state.meta.period || 'result'}.csv`,
    csv(headers, result.products.map(p => [
      p.id, p.name, p.center, p.qty, p.unit,
      p.material, p.abnormalMaterial, p.labor, p.extra, p.overhead,
      p.opening, p.closing, p.finished, p.unitCost
    ])),
    'text/csv;charset=utf-8'
  );
}

function validateImported(obj) {
  const record = value => value !== null && typeof value === 'object' && !Array.isArray(value);
  const types = ['products', 'materials', 'labor', 'extras', 'pools'];
  if (!record(obj) || !record(obj.meta) || types.some(key => !Array.isArray(obj[key]))) {
    throw Error(tr('不是有效的 UCost 数据结构'));
  }
  if (
    obj.products.length > 5000 ||
    obj.materials.length > 100000 ||
    obj.labor.length > 100000 ||
    obj.extras.length > 100000 ||
    obj.pools.length > 5000
  ) {
    throw Error(tr('记录数量超过限制'));
  }

  const scalar = value => value === null || ['string', 'number', 'boolean'].includes(typeof value);
  if (
    Object.values(obj.meta).some(value => !scalar(value)) ||
    types.some(key =>
      obj[key].some(row => !record(row) || Object.values(row).some(value => !scalar(value)))
    )
  ) {
    throw Error(tr('数据行格式无效'));
  }

  for (const key of ['overheadConfirmed', 'extraConfirmed']) {
    if (key in obj.meta && typeof obj.meta[key] !== 'boolean') throw Error(tr('核对状态必须是布尔值'));
  }
  for (const row of obj.products) {
    for (const key of ['materialsConfirmed', 'laborConfirmed']) {
      if (key in row && typeof row[key] !== 'boolean') throw Error(tr('产品核对状态必须是布尔值'));
    }
  }

  return L.normalize(
    {
      meta: { ...blankWorkspace().meta, ...obj.meta },
      products: obj.products,
      materials: obj.materials,
      labor: obj.labor,
      extras: obj.extras,
      pools: obj.pools
    },
    uuid
  );
}

function loadJson(file) {
  if (!file) return;
  if (file.size > 20 * 1024 * 1024) {
    alert(tr('JSON 文件超过 20 MB，请拆分后重试。'));
    return;
  }
  const fr = new FileReader();
  fr.onload = () => {
    try {
      const imported = validateImported(JSON.parse(fr.result));
      if (!window.confirm(tr('使用该 JSON 替换当前工作台的所有数据？'))) return;
      state = imported;
      go('setup');
    } catch (e) {
      alert(tr('JSON 导入失败：') + I.message(e.message));
    }
  };
  fr.readAsText(file, 'utf-8');
}

function saveDraft() {
  try {
    window.localStorage.setItem('costpilot-mfg-v02', JSON.stringify(state));
    alert(tr('已将草稿保存在本机这个浏览器中。公共电脑或共用账号不建议保存敏感财务数据。'));
  } catch (e) {
    alert(tr('无法保存到浏览器，请使用导出 JSON：') + I.message(e.message));
  }
}

function add(type) {
  if (type === 'products') {
    state = L.normalize(
      { ...state, products: [...state.products, { ...blankProduct(), productRef: uuid() }] },
      uuid
    );
  } else {
    const newRow = { ...ROW_DEFAULTS[type] };
    if (['materials', 'labor', 'extras'].includes(type)) {
      newRow.productRef = '';
      if (state.products.length === 1) L.bind(newRow, state.products[0].productRef, state.products);
    }
    state[type].push(newRow);
  }
  render();
}

function clickAction(ev) {
  const btn = ev.target.closest('button');
  if (!btn) return;
  if (btn.dataset.step) {
    go(btn.dataset.step);
    return;
  }
  if (btn.dataset.add) {
    add(btn.dataset.add);
    return;
  }
  if (btn.dataset.remove) {
    const type = btn.dataset.remove, i = Number(btn.dataset.i);
    if (!window.confirm(tr('确认删除这一条记录？'))) return;
    state[type].splice(i, 1);
    render();
    return;
  }
  if (btn.dataset.exportCsv) {
    exportCsv(btn.dataset.exportCsv);
    return;
  }
  if (btn.dataset.action === 'clear') {
    if (!window.confirm(tr('清空当前会话的所有成本核算数据？此操作无法撤销。'))) return;
    state = L.normalize(blankWorkspace(), uuid);
    go('setup');
    return;
  }
  if (btn.dataset.action === 'clearSaved') {
    if (!window.confirm(tr('删除此浏览器中 UCost 保存的草稿？'))) return;
    try {
      window.localStorage.removeItem('costpilot-mfg-v02');
      alert(tr('本机保存的草稿已清除。'));
    } catch (e) {
      alert(tr('浏览器存储无法访问：') + I.message(e.message));
    }
    return;
  }
  if (btn.id === 'exportResult') {
    exportResults();
    return;
  }
  if (btn.id === 'printReport') {
    window.print();
    return;
  }
}

document.addEventListener('click', clickAction);

document.addEventListener('change', e => {
  const t = e.target;
  if (t.matches('[data-import-csv]')) {
    importCsv(t.dataset.importCsv, t.files[0]);
    t.value = '';
    return;
  }
  if (t.matches('[data-coll]')) {
    const val = t.type === 'checkbox' ? t.checked : t.value;
    put(t.dataset.coll, Number(t.dataset.index), t.dataset.key, val);
    setTimeout(render, 0);
    return;
  }
});

document.addEventListener('input', e => {
  const t = e.target;
  if (t.matches('[data-coll]')) {
    const val = t.type === 'checkbox' ? t.checked : t.value;
    // Update the row without re-rendering so the input keeps focus.
    put(t.dataset.coll, Number(t.dataset.index), t.dataset.key, val);
  }
});

$('prevStep')
  .addEventListener(
    'click', () => go(PAGES[Math.max(0, PAGES.findIndex(p => p.id === active) - 1)].id));

$('nextStep')
  .addEventListener('click',
    () => go(PAGES[Math.min(PAGES.length - 1, PAGES.findIndex(p => p.id === active) + 1)].id));

$('guideNext').addEventListener('click', () => {
  questionIndex++;
  guide();
});

$('guideGo').addEventListener('click', () => {
  const result = E.calculate(state);
  if (result.valid) {
    go('report');
    return;
  }
  const issues = [...result.errors.map(text => ({ text, step: active })), ...result.questions];
  go(issues[questionIndex % issues.length]?.step || active);
});

$('loadDemo').addEventListener('click', () => {
  if (state.products.length && !window.confirm(tr('载入演示数据将覆盖当前工作台，是否继续？')))
    return;
  state = demoWorkspace();
  go('report');
});

$('exportJson')
  .addEventListener('click',
    () => download(ui`UCost_制造业数据_${state.meta.period || 'draft'}.json`,
      JSON.stringify({ format: 'costpilot-mfg-v0.2', ...state }, null, 2),
      'application/json;charset=utf-8'));

$('importJson').addEventListener('change', e => {
  loadJson(e.target.files[0]);
  e.target.value = '';
});

$('saveDraft').addEventListener('click', saveDraft);

$('loadDraft').addEventListener('click', () => {
  try {
    const raw = window.localStorage.getItem('costpilot-mfg-v02');
    if (!raw) {
      alert(tr('没有找到此浏览器保存的 CostPilot 草稿。'));
      return;
    }
    const loaded = validateImported(JSON.parse(raw));
    if (!window.confirm(tr('读取本机草稿将覆盖当前工作台，是否继续？'))) return;
    state = loaded;
    go('setup');
  } catch (e) {
    alert(tr('无法读取草稿：') + I.message(e.message));
  }
});

let currentUser = null;
let currentUserRef = null;
let csrfToken = null;
let cloudRevision = null;
let clusterReady = false;
let cloudWorking = false;
const CLUSTER_FAILURE = 'The server is unavailable. Please wait for recovery.';

function clusterState(ready) {
  clusterReady = ready;
  $('clusterFailure').classList.toggle('hidden', ready);
  $('cloudSave').disabled = !ready || !currentUser || cloudWorking;
  $('cloudLoad').disabled = !ready || !currentUser || cloudWorking;
  // Checking a receipt remains available during a reported outage.
  $('cloudCheck').disabled = !currentUser || cloudWorking;
  document.querySelectorAll('#accountForm button,#passwordForm button,#passwordButton')
    .forEach(button => {
      button.disabled = !ready || !csrfToken || cloudWorking;
    });
}

function showReplication(mode) {
  if (mode === 'dual' || mode === 'single')
    $('replicationWarning').classList.toggle('hidden', mode !== 'single');
}

async function refreshClusterHealth() {
  try {
    const response = await fetch('api/cluster-health',
      { cache: 'no-store', credentials: 'same-origin', signal: AbortSignal.timeout(5000) });
    const result = await response.json();
    clusterState(response.ok && result.status === 'ready');
    showReplication(result.replicationMode);
  } catch {
    clusterState(false);
  }
}

const networkMessages = {
  sending: 'Sending request…',
  waiting: 'Still waiting for the server. Please wait before submitting again.',
  unknown:
    'The outcome is unknown. Check the previous result. The original operation ID and content are retained.',
  read: 'The read timed out or the service is unavailable. Try again later.'
};
let networkWorking = 0, networkStage = 'sending';

function renderNetwork() {
  const el = $('requestProgress');
  el.hidden = networkWorking === 0;
  el.classList.toggle('hidden', networkWorking === 0);
  el.textContent = networkWorking ? networkMessages[networkStage] : '';
}

async function boundedRequest(path, options, mutation = false) {
  networkWorking++;
  networkStage = 'sending';
  renderNetwork();
  try {
    return await window.UCostRequestDeadline.run(async signal => {
      const response = await fetch(path, { ...options, signal });
      const body = await response.json();
      return { response, body };
    }, {
      mutation,
      deadlineMillis: mutation ? 30000 : 15000,
      progress: stage => {
        if (stage === 'waiting') {
          networkStage = 'waiting';
          renderNetwork();
        }
      }
    });
  } catch (error) {
    error.message =
      error.outcomeUnknown && (path.includes('cookie/disable') || path.endsWith('/logout')) ?
      'The session operation outcome is unknown. Check the account state before submitting again.' :
      networkMessages[error.outcomeUnknown ? 'unknown' : 'read'];
    throw error;
  } finally {
    networkWorking--;
    renderNetwork();
  }
}
renderNetwork();

const COOKIE_CHOICE_KEY = 'ucost-cookie-choice-v1';
let cookieChoice = null;
try {
  cookieChoice = localStorage.getItem(COOKIE_CHOICE_KEY);
} catch {}
if (!['necessary', 'all', 'local'].includes(cookieChoice)) cookieChoice = null;
const cookiesEnabled = () => cookieChoice === 'necessary' || cookieChoice === 'all';
I.setPreferencesAllowed?.(cookieChoice === 'all');

function rememberCookieChoice(value) {
  cookieChoice = value;
  try {
    localStorage.setItem(COOKIE_CHOICE_KEY, value);
  } catch {}
  I.setPreferencesAllowed?.(value === 'all');
}

function showCookieMessage(message = '') {
  $('cookieMessage').textContent = I.message(message);
}

let cookieReturnFocus = null, cookieBusy = false;

function cookieCategories(expanded) {
  $('cookieCategories').hidden = !expanded;
  $('cookiesCustomize').setAttribute('aria-expanded', String(expanded));
  if (expanded) $('optionalCookies').checked = cookieChoice === 'all';
}

function cookieSettings(message = '', expanded = false) {
  cookieReturnFocus = document.activeElement;
  showCookieMessage(message);
  cookieCategories(expanded);
  $('cookieNotice').classList.remove('hidden');
}

function closeCookieSettings() {
  const restore = $('cookieNotice').contains(document.activeElement);
  $('cookieNotice').classList.add('hidden');
  if (restore &&
    (cookieReturnFocus?.id === 'accountButton' || cookieReturnFocus?.id === 'cookieSettings'))
    cookieReturnFocus.focus();
}

function setCookieBusy(busy) {
  cookieBusy = busy;
  for (const id of [
    'cookiesNecessary', 'cookiesAll', 'cookiesCustomize', 'optionalCookies', 'cookiesSave', 'cookiesLocal'
  ]) {
    $(id).disabled = busy;
  }
}

let clock = null, clockTimer = 0, sessionExpired = false, sessionRequest;

function clearAccount(expired = false) {
  currentUser = null;
  currentUserRef = null;
  csrfToken = null;
  cloudRevision = null;
  clock = null;
  sessionExpired = expired;
  accountUI();
}

function updateSessionClock() {
  clearTimeout(clockTimer);
  const badge = $('sessionClock'), detail = $('sessionDetail');
  badge.hidden = detail.hidden = !currentUser;
  if (!currentUser) return;
  if (!clock) {
    badge.textContent = detail.textContent = tr('会话有效');
    badge.removeAttribute('datetime');
    badge.removeAttribute('title');
    return;
  }
  const timeLeft =
    Math.min(clock.wallDeadline - Date.now(), clock.monotonicDeadline - performance.now());
  if (timeLeft <= 0) {
    clearAccount(true);
    showAccountMessage(tr('当前会话已到期，请重新登录。'));
    return;
  }
  const seconds = Math.ceil(timeLeft / 1000);
  const minutes = String(Math.floor(seconds / 60)).padStart(2, '0');
  const remainder = String(seconds % 60).padStart(2, '0');
  const localTime = new Intl.DateTimeFormat(
    I.getLanguage?.() === 'zh' ? 'zh-CN' : 'en-GB',
    { hour: '2-digit', minute: '2-digit', second: '2-digit' }
  ).format(clock.expiresAt);
  badge.textContent = tr('会话剩余') + ' ' + minutes + ':' + remainder;
  badge.dateTime = new Date(clock.expiresAt).toISOString();
  detail.textContent = badge.title = tr('会话到期时间') + ' ' + localTime;
  clockTimer = setTimeout(updateSessionClock, timeLeft - (seconds - 1) * 1000 + 5);
}

function applySession(data) {
  if (!cookiesEnabled()) return;
  sessionExpired = !data.username && (sessionExpired || Boolean(currentUser));
  currentUser = data.username;
  currentUserRef = data.userRef || null;
  csrfToken = data.csrf;
  cloudRevision = null;
  const remaining = data.expiresAt - data.serverTime;
  clock =
    currentUser && Number.isSafeInteger(data.expiresAt) && Number.isSafeInteger(data.serverTime)
      ? {
          expiresAt: data.expiresAt,
          wallDeadline: Date.now() + remaining,
          monotonicDeadline: performance.now() + remaining
        }
      : null;
  accountUI();
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) updateSessionClock();
});

function accountUI() {
  $('accountLabel').textContent =
    currentUser ? tr('已登录：') + currentUser : tr(sessionExpired ? '会话已到期' : '未登录');
  $('accountButton').textContent = currentUser ? tr('账号') : tr('登录 / 注册');
  clusterState(clusterReady);
  $('accountForm').classList.toggle('hidden', !!currentUser);
  $('accountSignedIn').classList.toggle('hidden', !currentUser);
  $('passwordForm').classList.add('hidden');
  $('signedInAs').textContent = currentUser ? tr('当前账号：') + currentUser : '';
  updateSessionClock();
}

async function refreshSession(){
  if (sessionRequest) return sessionRequest;
  sessionRequest = (async () => {
    let response, body;
    try {
      const result =
        await boundedRequest('api/session', { cache: 'no-store', credentials: 'same-origin' });
      response = result.response;
      body = result.body;
    } catch (error) {
      clusterState(false);
      throw error;
    }
    if (!response.ok) {
      if (response.status === 503) clusterState(false);
      if (response.status === 429 && body.code === 'SERVER_BUSY' && body.dispatchState === 'NOT_STARTED')
        throw Error(tr('请求未开始，请稍后重试；如有先前未确认的操作，请先查询结果。'));
      throw Error(CLUSTER_FAILURE);
    }
    applySession(body);
  })();
  try {
    await sessionRequest;
  } finally {
    sessionRequest = null;
  }
}

let pendingAccountOperation=null;

async function api(path, data) {
  const options = { credentials: 'same-origin', cache: 'no-store', headers: {} };
  let accountAttempt = null;
  if (data !== undefined && ['register', 'login', 'password'].includes(path)) {
    const actor = path === 'password'
      ? (currentUserRef?.generation || 'unknown-session')
      : String(data.username || '').trim().toLowerCase();
    const id =
      window.UCostAuthOperations.reserve(sessionStorage, path, actor, () => crypto.randomUUID());
    data = { ...data, operationId: id };
    accountAttempt =
      { path, actor, id, username: typeof data.username === 'string' ? data.username : '' };
    pendingAccountOperation = accountAttempt;
  }
  if (currentUserRef) options.headers['X-UCost-User-Generation'] = currentUserRef.generation;
  if (data !== undefined) {
    options.method = 'POST';
    options.headers['Content-Type'] = 'application/json';
    options.headers['X-CSRF-Token'] = csrfToken;
    options.body = JSON.stringify(data);
  }
  let response, result;
  try {
    const reply = await boundedRequest('api/' + path,
      options,
      data !== undefined && ['data', 'login', 'register', 'password', 'logout'].includes(path));
    response = reply.response;
    result = reply.body;
  } catch (error) {
    if (accountAttempt) $('checkPendingAccount').classList.remove('hidden');
    clusterState(false);
    throw error;
  }
  if (response.status >= 500) {
    if (accountAttempt) $('checkPendingAccount').classList.remove('hidden');
    clusterState(false);
    throw Error(tr('尚未确认请求结果；请查询上次结果或保留原内容重试。'));
  }
  showReplication(result.replicationMode);
  if (accountAttempt && result.operationId === accountAttempt.id &&
    result.operationStatus === 'completed') {
    window.UCostAuthOperations.complete(
      sessionStorage, path, accountAttempt.actor, accountAttempt.id);
    if (pendingAccountOperation?.id === accountAttempt.id) {
      pendingAccountOperation = null;
      $('checkPendingAccount').classList.add('hidden');
    }
  } else if (accountAttempt && !response.ok)
    $('checkPendingAccount').classList.remove('hidden');
  if (!response.ok) {
    const shouldRefreshSession =
      response.status === 401 &&
      cookiesEnabled() &&
      (path !== 'password' ||
        result.message==='请先登录' ||
        result.message==='登录已失效，请重新登录' ||
        result.message==='登录身份已改变，请重新登录');
    if (shouldRefreshSession) {
      clearAccount(Boolean(currentUser) || sessionExpired);
      await refreshSession();
    }
    const failure = Error(result.message || tr('操作失败'));
    failure.status = response.status;
    failure.code = result.code;
    failure.dispatchState = result.dispatchState;
    failure.operationId = result.operationId;
    throw failure;
  }
  return result;
}

function showAccountMessage(s) {
  $('accountMessage').textContent = I.message(s);
}

$('checkPendingAccount').addEventListener('click', async () => {
  const pending = pendingAccountOperation;
  if (!pending) return;
  try {
    const result = await api('account-operation-status',
      { operationId: pending.id, action: pending.path, username: pending.username });
    if (result.state !== 'COMPLETED') {
      showAccountMessage(tr('尚未取得明确结果，请稍后查询，或使用原内容重试。'));
      return;
    }
    window.UCostAuthOperations.complete(sessionStorage, pending.path, pending.actor, pending.id);
    if (pendingAccountOperation?.id === pending.id) {
      pendingAccountOperation = null;
      $('checkPendingAccount').classList.add('hidden');
    }
    if (pending.path === 'register' && result.httpStatus === 201)
      showAccountMessage(tr('注册已完成，请登录。'));
    else if (pending.path === 'password' && result.httpStatus === 200) {
      clearAccount();
      await refreshSession();
      showAccountMessage(tr('密码修改已完成，请使用新密码登录。'));
    } else
      showAccountMessage(result.httpStatus >= 400 ?
          tr('上次请求未成功；可以核对或更改输入后再试。') :
          tr('上次请求已完成，请核对当前账号状态后继续。'));
  } catch (error) {
    showAccountMessage(I.message(error.message));
  }
});

function cloudBusy(busy) {
  cloudWorking = busy;
  $('accountButton').disabled = busy;
  clusterState(clusterReady);
}

$('accountButton').addEventListener('click', async () => {
  if (!cookiesEnabled()) {
    cookieSettings(tr('登录和云端保存需要启用必要 Cookie。'));
    return;
  }
  showAccountMessage(sessionExpired ? tr('当前会话已到期，请重新登录。') : '');
  $('accountDialog').showModal();
  if (!csrfToken) try {
      await refreshSession();
    } catch (error) {
      showAccountMessage(I.message(error.message));
    }
});

$('accountClose').addEventListener('click', () => $('accountDialog').close());

$('accountForm').addEventListener('submit', async e => {
  e.preventDefault();
  showAccountMessage(tr('正在登录…'));
  try {
    const r = await api(
      'login', { username: $('accountUsername').value, password: $('accountPassword').value });
    applySession(r);
    $('accountPassword').value = '';
    $('accountDialog').close();
  } catch (err) {
    showAccountMessage(I.message(err.message));
  }
});

$('registerButton').addEventListener('click', async () => {
  if (!$('accountForm').reportValidity()) return;
  if ($('confirmPasswordLabel').classList.contains('hidden')) {
    $('confirmPasswordLabel').classList.remove('hidden');
    $('confirmPassword').required = true;
    $('registerButton').textContent = tr('确认注册');
    $('confirmPassword').focus();
    showAccountMessage(tr('请再次输入密码后确认注册。'));
    return;
  }
  if ($('accountPassword').value !== $('confirmPassword').value) {
    showAccountMessage(tr('两次输入的密码不一致。'));
    return;
  }
  showAccountMessage(tr('正在注册…'));
  try {
    const r = await api(
      'register', { username: $('accountUsername').value, password: $('accountPassword').value });
    $('accountPassword').value = '';
    $('confirmPassword').value = '';
    $('confirmPassword').required = false;
    $('confirmPasswordLabel').classList.add('hidden');
    $('registerButton').textContent = tr('注册账号');
    showAccountMessage(r.message);
  } catch (err) {
    showAccountMessage(I.message(err.message));
  }
});

$('logoutButton').addEventListener('click', async () => {
  if (!confirm(tr('退出登录将清空当前工作台；未保存的数据请先保存或导出。继续吗？'))) return;
  try {
    await api('logout', {});
    clearAccount();
    state = L.normalize(blankWorkspace(), uuid);
    go('setup');
    await refreshSession();
    $('accountDialog').close();
  } catch (err) {
    showAccountMessage(I.message(err.message));
  }
});

$('passwordButton').addEventListener('click', () => {
  $('passwordForm').classList.toggle('hidden');
  showAccountMessage(tr('修改密码后所有设备需重新登录。'));
});

$('passwordForm').addEventListener('submit', async e => {
  e.preventDefault();
  try {
    const r = await api(
      'password', { currentPassword: $('oldPassword').value, newPassword: $('newPassword').value });
    $('oldPassword').value = '';
    $('newPassword').value = '';
    clearAccount();
    await refreshSession();
    showAccountMessage(r.message);
  } catch (err) {
    showAccountMessage(I.message(err.message));
  }
});

$('cloudLoad').addEventListener('click', async () => {
  cloudBusy(true);
  try {
    const snapshot = await api('data');
    if (!snapshot.data) {
      cloudRevision = 0;
      alert(tr('云端还没有保存的数据。'));
      return;
    }
    const loaded = validateImported(snapshot.data);
    if (!confirm(tr('读取云端数据会替换当前工作台。建议先导出 JSON 备份，是否继续？'))) return;
    state = loaded;
    cloudRevision = snapshot.revision;
    go('setup');
    alert(tr('已读取云端数据。'));
  } catch (err) {
    alert(tr('读取失败：') + I.message(err.message));
  } finally {
    cloudBusy(false);
  }
});

$('cloudCheck').addEventListener('click', async () => {
  const owner = currentUserRef;
  cloudBusy(true);
  try {
    const pending = window.UCostCloudOperations.read(sessionStorage, owner);
    if (!pending) {
      alert('No pending save to check.');
      return;
    }
    const result = await api('operations?operationId=' + encodeURIComponent(pending.operationId));
    const ownerChanged =
      currentUserRef?.generation !== owner?.generation ||
      currentUserRef?.id !== owner?.id ||
      currentUserRef?.shardId !== owner?.shardId;
    if (ownerChanged) throw Error(tr('登录身份已改变，请重新核对。'));
    if (result.operationId !== pending.operationId || result.state !== 'COMPLETED' ||
      !Number.isSafeInteger(result.result?.revision)) {
      alert(networkMessages.unknown);
      return;
    }
    cloudRevision = result.result.revision;
    window.UCostCloudOperations.clear(sessionStorage, owner, pending.operationId);
    alert(tr('上次保存已确认；当前修改若有变化，请另行保存。'));
  } catch (error) {
    alert(I.message(error.message));
  } finally {
    cloudBusy(false);
  }
});

$('cloudSave').addEventListener('click',async()=>{
  cloudBusy(true);
  let pending;
  const owner = currentUserRef;
  try {
    pending = window.UCostCloudOperations.read(sessionStorage, owner);
    // Reconcile a legacy save before deciding whether to send its original payload.
    if (pending && pending.data?.meta?.productLinksVersion !== 1) {
      const prior = await api('operations?operationId=' + encodeURIComponent(pending.operationId));
      const ownerChanged =
        currentUserRef?.generation !== owner?.generation ||
        currentUserRef?.id !== owner?.id ||
        currentUserRef?.shardId !== owner?.shardId;
      if (ownerChanged) throw Error(tr('登录身份已改变，请重新核对。'));
      if (prior.operationId !== pending.operationId)
        throw Error(tr('结果尚未确认，请查询上次结果；原操作编号与内容已保留。'));
      if (prior.state === 'COMPLETED' && Number.isSafeInteger(prior.result?.revision)) {
        cloudRevision = prior.result.revision;
        window.UCostCloudOperations.clear(sessionStorage, owner, pending.operationId);
        alert(tr('上次保存已确认；当前修改若有变化，请另行保存。'));
        return;
      }
      if (prior.state !== 'UNKNOWN')
        throw Error(tr('结果尚未确认，请查询上次结果；原操作编号与内容已保留。'));
    }
    if (!pending) {
      if (cloudRevision === null) {
        const cloud = await api('data');
        if (cloud.data &&
          !confirm(
            tr('该账号已有云端数据。保存将替换云端数据；如需保留，请先读取或备份。继续吗？')))
          return;
        cloudRevision = cloud.revision;
      }
      pending = window.UCostCloudOperations.prepare(
        sessionStorage, owner, cloudRevision, state, () => crypto.randomUUID());
    }

    const hasUnsavedChanges = JSON.stringify(pending.data) !== JSON.stringify(state);
    const saved = await api('data', pending);
    cloudRevision = saved.revision;
    window.UCostCloudOperations.clear(sessionStorage, owner, pending.operationId);
    alert(hasUnsavedChanges
      ? tr('上一笔保存已确认；当前修改尚未保存，请再次点击保存。')
      : tr('已保存到个人云端。'));
  } catch (err) {
    // Only a matching refusal proves that this save did not start.
    const saveDidNotStart =
      pending &&
      err.operationId === pending.operationId &&
      err.dispatchState === 'NOT_STARTED' &&
      ['PRODUCT_LINKS_UPGRADE_REQUIRED', 'PRODUCT_LINKS_INVALID', 'SNAPSHOT_REVISION_CONFLICT']
        .includes(err.code);
    if (saveDidNotStart) {
      window.UCostCloudOperations.clear(sessionStorage, owner, pending.operationId);
      alert(err.code === 'PRODUCT_LINKS_UPGRADE_REQUIRED'
        ? tr('旧版保存未开始，请重新保存当前数据。')
        : tr('保存未开始，请先读取并核对云端数据。'));
    } else {
      alert(tr('保存失败：') + I.message(err.message));
    }
  } finally {
    cloudBusy(false);
  }
});

$('cookieSettings').addEventListener('click', () => cookieSettings('', true));

$('cookiesCustomize').addEventListener('click', () => {
  cookieCategories($('cookieCategories').hidden);
  if (!$('cookieCategories').hidden)
    ($('cookiePreferences').hidden ? $('cookiesSave') : $('optionalCookies')).focus();
});

$('cookieNotice').addEventListener('keydown', event => {
  if (event.key === 'Escape' && cookieChoice !== null && !cookieBusy) {
    event.preventDefault();
    closeCookieSettings();
  }
});

async function chooseOnlineCookies(choice) {
  if (cookieBusy) return;
  setCookieBusy(true);
  const needsSession = !cookiesEnabled() || !csrfToken;
  try {
    rememberCookieChoice(choice);
    closeCookieSettings();
    if (needsSession) await refreshSession();
  } catch (error) {
    showAccountMessage(I.message(error.message));
  } finally {
    setCookieBusy(false);
  }
}

$('cookiesNecessary').addEventListener('click', () => chooseOnlineCookies('necessary'));

$('cookiesAll').addEventListener('click', () => chooseOnlineCookies('all'));

$('cookiesSave')
  .addEventListener(
    'click', () => chooseOnlineCookies($('optionalCookies').checked ? 'all' : 'necessary'));

$('cookiesLocal').addEventListener('click',async()=>{
  if (cookieBusy) return;
  setCookieBusy(true);
  try {
    if (sessionRequest) await sessionRequest.catch(() => {});
    const { response, body } = await boundedRequest('api/cookie/disable',
      {
        method: 'POST',
        credentials: 'same-origin',
        headers: { 'Content-Type': 'application/json' },
        body: '{}',
        cache: 'no-store'
      },
      true);
    if (response.status >= 500) {
      clusterState(false);
      throw Error(CLUSTER_FAILURE);
    }
    if (response.status === 429 && body.code === 'SERVER_BUSY' &&
      body.dispatchState === 'NOT_STARTED')
      throw Error(tr('请求未开始，请稍后重试；如有先前未确认的操作，请先查询结果。'));
    if (!response.ok) throw Error(tr('无法关闭 Cookie，请检查连接后重试。'));
    rememberCookieChoice('local');
    clearAccount();
    closeCookieSettings();
  } catch (err) {
    showCookieMessage(err.message);
  } finally {
    setCookieBusy(false);
  }
});

render();accountUI();
refreshClusterHealth();
setInterval(refreshClusterHealth, 15000);
window.addEventListener('online', refreshClusterHealth);
if (cookiesEnabled())
  refreshSession().catch(error => {
    showAccountMessage(I.message(error.message));
  });
else if (cookieChoice === null)
  cookieSettings();
})();
