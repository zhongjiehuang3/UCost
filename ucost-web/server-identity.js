/* Identity comes from the responding application, never hostname guesses. */
(function () {
  'use strict';
  const badge = document.getElementById('serverIdentity');
  if (!badge) return;
  const header = document.querySelector('.workspace > .topbar');
  if (header) header.prepend(badge);
  let state = 'connecting', serverId = null, requestSequence = 0;
  function render() {
    const chinese = /^zh(?:-|$)/i.test(document.documentElement.lang);
    const confirmed = state === 'connected' && (serverId === 1 || serverId === 2 || serverId === 3 || serverId === 4);
    badge.textContent = confirmed
      ? (chinese ? '当前连接服务器 ' : 'Connected to server ') + serverId
      : state === 'connecting'
        ? (chinese ? '正在连接服务器' : 'Connecting to server')
        : (chinese ? '服务器暂不可用' : 'Server unavailable');
    badge.classList.toggle('is-connected', confirmed);
    if (confirmed) badge.dataset.serverId = String(serverId);
    else delete badge.dataset.serverId;
  }
  async function refresh() {
    const request = ++requestSequence;
    state = 'connecting'; serverId = null; render();
    try {
      const response = await fetch('api/server', {cache: 'no-store', credentials: 'same-origin', signal: AbortSignal.timeout(5000)});
      if (!response.ok) throw new Error('Unavailable');
      const result = await response.json();
      if (result.serverId !== 1 && result.serverId !== 2 && result.serverId !== 3 && result.serverId !== 4) throw new Error('Invalid identity');
      if (request !== requestSequence) return;
      serverId = result.serverId; state = 'connected';
    } catch {
      if (request !== requestSequence) return;
      state = 'unavailable'; serverId = null;
    }
    render();
  }
  document.addEventListener('languagechange', render);
  document.addEventListener('ucost:languagechanged', render);
  if (typeof MutationObserver !== 'undefined') new MutationObserver(render).observe(document.documentElement, {attributes: true, attributeFilter: ['lang']});
  refresh();
  window.addEventListener('pageshow', event => { if (event.persisted) refresh(); });
})();
