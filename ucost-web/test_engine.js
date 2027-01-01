const assert = require('node:assert/strict');
const { sample, blank, calculate } = require('./engine.js');

const near = (actual, expected, tag) =>
  assert(
    Math.abs(actual - expected) < 1e-6 * Math.max(1, Math.abs(expected)),
    `${tag || 'value'} ${actual} not near ${expected}`
  );

const demo = sample();
const report = calculate(demo);
assert.equal(report.valid, true, JSON.stringify(report.errors));
assert.equal(report.products.length, 2);
near(report.totals.material, 30080, 'capitalized materials');
near(report.totals.abnormalMaterial, 200, 'abnormal material');
near(report.totals.labor, 12960, 'labor');
near(report.totals.extra, 880, 'power');
near(report.totals.overheadPool, 31500, 'overhead pool');
near(report.totals.overheadAllocated, 29757.272727272728, 'OH allocation');
near(report.totals.idle, 1742.7272727272739, 'unallocated');
near(report.totals.finished, 70349.76430976432, 'finished');
near(report.totals.available, report.totals.closing + report.totals.finished, 'WIP reconciliation');
near(
  report.totals.overheadPool,
  report.totals.overheadAllocated + report.totals.idle,
  'OH reconciliation'
);

const door = report.products.find(p => p.id === 'DOOR-A');
const panel = report.products.find(p => p.id === 'PANEL-B');
near(door.material, (120 - 4 - 1) * 80 + 100 * 12, 'A materials');
near(panel.material, 340 * 30 + 158 * 60, 'B materials');
near(door.unitCost, 337.1885521885522, 'weighted-average unit cost');
near(panel.unitCost, 457.8863636363636, 'manual WIP unit cost');

// 100 completed units plus 20 in progress at 100% materials and 40% conversion.
const equivalent = door.equivalent;
near(equivalent.matEu, 120);
near(equivalent.convEu, 108);
near(equivalent.closingMat + equivalent.closingConv, door.closing);

assert.equal(report.poolReports.length, 4);
near(report.poolReports[0].rows.reduce((sum, row) => sum + row.amount, 0), 12000, 'variable OH');
near(report.poolReports[1].rate, 9000 / 440, 'fixed OH');

// Actual activity above normal capacity absorbs the entire fixed pool.
const aboveCapacity = sample();
aboveCapacity.pools[1].normalCapacity = 100;
const highUsageReport = calculate(aboveCapacity);
assert(highUsageReport.valid);
near(highUsageReport.poolReports[1].allocated, 9000);
near(highUsageReport.poolReports[1].idle, 0);

const excessReturns = sample();
excessReturns.materials[0].returned = 121;
assert.equal(calculate(excessReturns).valid, false);
assert(calculate(excessReturns).errors.some(x => x.includes('退料量')));

const missingHours = sample();
delete missingHours.products[0].machineHours;
const missingHoursReport = calculate(missingHours);
assert.equal(missingHoursReport.valid, false);
assert(missingHoursReport.questions.some(x => x.text.includes('机器工时')));

const unconfirmedOverhead = sample();
unconfirmedOverhead.meta.overheadConfirmed = false;
assert.equal(calculate(unconfirmedOverhead).valid, false);

const unconfirmedMaterials = sample();
unconfirmedMaterials.products[0].materialsConfirmed = false;
assert.equal(calculate(unconfirmedMaterials).valid, false);

const missingCapacity = sample();
missingCapacity.pools[1].normalCapacity = '';
assert.equal(calculate(missingCapacity).valid, false);
assert(calculate(missingCapacity).questions.some(q => q.text.includes('正常产能')));

const zeroDriver = sample();
zeroDriver.pools[0].driver = 'weight';
zeroDriver.products.forEach(p => (p.weight = 0));
assert.equal(calculate(zeroDriver).valid, false);

const noCenter = sample();
noCenter.pools[0].center = '不存在的二车间';
assert.equal(calculate(noCenter).valid, false);

const orphan = sample();
orphan.materials[0].product = 'MISSING';
assert.equal(calculate(orphan).valid, false);

const excessClosingWip = sample();
excessClosingWip.products[1].closeWIP = 500000;
assert.equal(calculate(excessClosingWip).valid, false);

const invalidConversionPct = sample();
invalidConversionPct.products[0].endConvPct = 110;
assert.equal(calculate(invalidConversionPct).valid, false);

const mixedUnits = sample();
mixedUnits.pools[0].driver = 'quantity';
assert.equal(calculate(mixedUnits).valid, true);
assert(calculate(mixedUnits).warnings.some(x => x.includes('数量')));

const noPools = sample();
noPools.pools = [];
const noPoolsReport = calculate(noPools);
assert.equal(noPoolsReport.valid, true);
near(noPoolsReport.totals.overheadAllocated, 0);

const empty = calculate(blank());
assert.equal(empty.valid, false);
assert(empty.questions.some(x => x.step === 'products'));

const negativeRate = sample();
negativeRate.labor[0].rate = -2;
assert.equal(calculate(negativeRate).valid, false);

const missingPrice = sample();
missingPrice.materials[0].unitCost = '';
assert.equal(calculate(missingPrice).valid, false);

const batch = sample();
batch.meta.method = 'batch';
assert.equal(calculate(batch).valid, true);

console.log(
  '✓ 25+ checks: manufacturing formulas, multi-pool allocation, fixed capacity, WIP, missing/invalid data, conservation'
);

const whitespaceNumber = sample();
whitespaceNumber.materials[0].unitCost = '  ';
assert.equal(calculate(whitespaceNumber).valid, false, '空白数字不能被当作零');

const overflow = sample();
overflow.materials[0].unitCost = 1e308;
assert.equal(calculate(overflow).valid, false, '超出数字范围不能生成有效报告');
