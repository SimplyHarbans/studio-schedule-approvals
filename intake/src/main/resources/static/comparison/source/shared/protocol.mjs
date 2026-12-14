export const CHANNEL = 'timbre.workspace.v1';
export const bookingId = id => typeof id === 'string' && id.length === 32 && /^[a-f0-9]+$/.test(id);
export const message = (type, payload = {}) => ({ channel: CHANNEL, type, ...payload });

export function panelBridge(main, receive) {
  const embedded = window.parent !== window && new URLSearchParams(location.search).get('embedded') === '1';
  if (!embedded) return { select() {}, close() {} };

  document.documentElement.classList.add('embedded');
  const send = (type, payload) => window.parent.postMessage(message(type, payload), location.origin);
  const height = () => send('size', { height: Math.ceil(main.getBoundingClientRect().height) });
  const ready = () => { send('ready'); height(); };
  const handle = event => {
    if (event.origin !== location.origin || event.source !== window.parent || event.data?.channel !== CHANNEL) return;
    if (event.data.type === 'hello') ready();
    if (event.data.type === 'selection' && bookingId(event.data.id)) receive(event.data.id);
  };
  window.addEventListener('message', handle);
  const observer = new ResizeObserver(height);
  observer.observe(main);
  ready();
  return {
    select(id) { if (bookingId(id)) send('select', { id }); },
    close() { observer.disconnect(); window.removeEventListener('message', handle); },
  };
}

