import { bookingId, CHANNEL, message } from './source/shared/protocol.mjs';
import { readHandoff } from './source/shared/handoff.mjs?snapshot=2';

const staffViewer = document.querySelector('meta[name="comparison-runtime"]')?.content === 'staff';
const desk = readHandoff(location.hash, new URLSearchParams(location.search).has('desk'));
const fragment = desk.record ? location.hash : '';
let selected = desk.record?.bookingId;

// A fragment is a whole snapshot. A new one must replace both panels together.
window.addEventListener('hashchange', () => {
  if (desk.record || desk.error || !['', '#workspace', '#invoice-panel'].includes(location.hash)) {
    location.reload();
  }
});
if (desk.record || desk.error) {
  document.querySelector('#return').hidden = false;
  document.querySelector('.release-case').hidden = true;
  document.querySelector('footer span').textContent = 'Unsigned synthetic snapshot';
  const summary = document.querySelector('#summary');
  if (desk.error) {
    document.querySelector('.workspace').hidden = true;
    summary.setAttribute('role', 'alert');
    summary.textContent = 'This link is incomplete or invalid. Open the comparison again from the desk.';
  } else {
    summary.textContent = 'Booking ' + selected + ' · Read-only snapshot. Close this comparison to return to your original workspace. Reopen after any correction.';
    if (staffViewer || desk.record.schema === 'timbre.handoff.v2') {
      const back = document.querySelector('#return a');
      back.href = '../workspace/';
      back.textContent = staffViewer ? 'Return to staff workspace' : 'Open public studio workspace';
    }
  }
  // Keep the snapshot in the URL when moving keyboard focus or using a skip link.
  for (const link of document.querySelectorAll('a[href^="#"]')) {
    link.addEventListener('click', event => {
      event.preventDefault();
      const target = document.querySelector(link.hash);
      target.focus({preventScroll:true});
      target.scrollIntoView({block:'start'});
    });
  }
} else {
  document.querySelector('#summary').textContent = 'Trace a recorded rehearsal booking from the calendar to its invoice.';
}

const panels = [...document.querySelectorAll('[data-panel]')].map(region => ({
  region,
  path: region.dataset.panel,
  fallback: region.querySelector('.fallback'),
  mount: region.querySelector('.embedding'),
  retry: region.querySelector('button'),
  status: region.querySelector('[role="status"]'),
  title: region.querySelector('h2').textContent,
}));

function updateJump() {
  document.getElementById('jump').hidden = !selected || !panels.find(panel => panel.path === 'invoice').ready;
}

function send(panel, type, payload) {
  panel.frame.contentWindow?.postMessage(message(type, payload), location.origin);
}

function start(panel) {
  clearTimeout(panel.timer);
  panel.ready = false;
  updateJump();
  panel.region.classList.remove('ready');
  panel.fallback.hidden = false;
  panel.retry.hidden = true;
  panel.status.textContent = 'Loading ' + panel.title.toLowerCase() + '…';

  const frame = document.createElement('iframe');
  frame.title = panel.title;
  frame.src = './' + panel.path + '/index.html?embedded=1' + (fragment ? '&desk=1' + fragment : '');
  panel.frame = frame;
  frame.addEventListener('load', () => {
    if (panel.frame === frame) send(panel, 'hello');
  });
  panel.mount.replaceChildren(frame);

  panel.timer = setTimeout(() => {
    if (panel.ready) return;
    panel.status.textContent = panel.title + ' is unavailable. Try again or use the other panel.';
    panel.retry.hidden = false;
  }, 3500);
}

window.addEventListener('message', event => {
  if (event.origin !== location.origin || event.data?.channel !== CHANNEL) return;
  const panel = panels.find(item => item.frame?.contentWindow === event.source);
  if (!panel) return;
  const data = event.data;
  if (data.type === 'ready') {
    panel.ready = true;
    clearTimeout(panel.timer);
    panel.region.classList.add('ready');
    panel.fallback.hidden = true;
    if (!fragment && selected) send(panel, 'selection', { id: selected });
    updateJump();
  } else if (data.type === 'size' && Number.isInteger(data.height) && data.height >= 0) {
    panel.frame.style.height = Math.max(180, Math.min(3000, data.height + 2)) + 'px';
  } else if (!fragment && data.type === 'select' && panel.ready && bookingId(data.id)) {
    selected = data.id;
    updateJump();
    for (const peer of panels) {
      if (peer !== panel && peer.ready) send(peer, 'selection', { id: selected });
    }
  }
});

for (const panel of panels) {
  if (desk.error) break;
  if (fragment) panel.region.querySelector('.standalone').href = './' + panel.path + '/index.html?desk=1' + fragment;
  panel.retry.onclick = () => {
    start(panel);
    panel.region.querySelector('.standalone').focus();
  };
  start(panel);
}

