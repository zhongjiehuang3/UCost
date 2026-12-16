/* Identity comes from the responding application, never hostname guesses. */
(function () {
  'use strict';
  const badge = document.getElementById('serverIdentity');
  if (!badge) return;
  const header = document.querySelector('.workspace > .topbar');
  if (header) header.prepend(badge);
  let state = 'connecting', serverId = null, requestSequence = 0;
  function render() {
    const confirmed = state === 'connected' && (serverId === 1 || serverId === 2 || serverId === 3);
    badge.textContent = confirmed
      ? `Connected to server ${serverId}`
      : state === 'connecting' ? 'Connecting to server' : 'Server unavailable';
    badge.classList.toggle('is-connected', confirmed);
    if (confirmed) badge.dataset.serverId = String(serverId);
    else delete badge.dataset.serverId;
  }
  async function refresh() {
    const request = ++requestSequence;
    state = 'connecting'; serverId = null; render();
    try {
      const response = await fetch('api/server', {cache: 'no-store', credentials: 'omit', signal: AbortSignal.timeout(5000)});
      if (!response.ok) throw new Error('Unavailable');
      const result = await response.json();
      if (result.serverId !== 1 && result.serverId !== 2 && result.serverId !== 3) throw new Error('Invalid identity');
      if (request !== requestSequence) return;
      serverId = result.serverId; state = 'connected';
    } catch {
      if (request !== requestSequence) return;
      state = 'unavailable'; serverId = null;
    }
    render();
  }
  refresh();
  window.addEventListener('pageshow', event => { if (event.persisted) refresh(); });
})();
