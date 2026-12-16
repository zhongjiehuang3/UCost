(function (root, factory) {
  'use strict';
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.UCostCloudOperations = api;
})(typeof globalThis === 'object' ? globalThis : this, function () {
  'use strict';
  const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
  function key(user) {
    if (!user || ![1, 2].includes(user.shardId) || !/^[1-9][0-9]*$/.test(user.id) || !uuid.test(user.generation))
      throw Error('登录身份不完整，请重新登录');
    return `ucost-pending-save:${user.shardId}:${user.id}:${user.generation}`;
  }
  function read(storage, user) {
    const raw = storage.getItem(key(user));
    if (!raw) return null;
    const pending = JSON.parse(raw);
    if (!uuid.test(pending.operationId) || !Number.isSafeInteger(pending.revision) || pending.revision < 0 || !pending.data || typeof pending.data !== 'object')
      throw Error('未完成的保存记录无效，请先导出本地数据并核对云端');
    return pending;
  }
  function prepare(storage, user, revision, data, newUuid) {
    const existing = read(storage, user);
    if (existing) return existing;
    const pending = {operationId: newUuid(), revision, data};
    if (!uuid.test(pending.operationId)) throw Error('无法创建保存操作编号');
    const serialized = JSON.stringify(pending);
    storage.setItem(key(user), serialized); // Must succeed before sending a mutation.
    return JSON.parse(serialized);
  }
  function clear(storage, user, operationId) {
    const pending = read(storage, user);
    if (pending && pending.operationId === operationId) storage.removeItem(key(user));
  }
  return {read, prepare, clear};
});
