(function (root, factory) {
  const api = factory();
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.UCostRequestDeadline = api;
})(typeof globalThis === 'object' ? globalThis : this, function () {
  'use strict';

  async function run(
    task,
    { mutation = false, deadlineMillis = 15000, waitingMillis = 1500, progress = () => {} } = {}
  ) {
    const controller = new AbortController();
    let timeout, waiting;
    progress('sending');

    // Aborting a write cannot tell us whether the server committed it.
    const expired = new Promise((_, reject) => {
      timeout = setTimeout(() => {
        controller.abort();
        reject(
          Object.assign(new Error(mutation ? 'OUTCOME_UNKNOWN' : 'READ_TIMEOUT'), {
            code: mutation ? 'OUTCOME_UNKNOWN' : 'READ_TIMEOUT',
            outcomeUnknown: mutation,
          })
        );
      }, deadlineMillis);
    });
    waiting = setTimeout(() => progress('waiting'), waitingMillis);

    try {
      return await Promise.race([Promise.resolve().then(() => task(controller.signal)), expired]);
    } catch (error) {
      if (error.code === 'OUTCOME_UNKNOWN' || error.code === 'READ_TIMEOUT') throw error;
      throw Object.assign(new Error(mutation ? 'OUTCOME_UNKNOWN' : 'READ_UNAVAILABLE'), {
        code: mutation ? 'OUTCOME_UNKNOWN' : 'READ_UNAVAILABLE',
        outcomeUnknown: mutation,
      });
    } finally {
      clearTimeout(timeout);
      clearTimeout(waiting);
      progress('finished');
    }
  }

  return { run };
});
