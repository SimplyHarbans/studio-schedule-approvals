'use strict';

const by = id => document.getElementById(id);
const text = by('text'), review = by('review'), notice = by('notice');
const examples = {
  english: text.value,
  norwegian: 'Vi er 4 musikere og trenger trinnfri adkomst kl. 10:00.',
  six: '6 musicians. 13:00. Stairs are fine.',
  unclear: 'Can we rehearse at 10:00 or 13:00?'
};
const explanations = {
  disabled: 'Manual review. Read the request and enter the three confirmed details.',
  unavailable: 'No usable model reply. Check the request with the group and fill in the details.',
  clarify: 'The evidence is incomplete or ambiguous. Ask the group for clarification before continuing.',
  grounded: 'Spring AI draft. Compare each value with the quoted phrase. Any correction makes the brief manual.'
};
let ticket, generation = 0, session;
async function api(path, payload) {
  const response = await fetch('/api/' + path, payload ? {
    method: 'POST',
    headers: {'Content-Type': 'application/json', 'X-CSRF-TOKEN': session.csrf},
    body: JSON.stringify(payload)
  } : {});
  if ([401, 403].includes(response.status)) {
    location.replace('/login');
    throw Error('Please sign in again.');
  }
  if (response.status === 409) throw Error('A different draft is open. Prepare this request again.');
  if (!response.ok) throw Error('Could not complete the request. Check the details and try again.');
  return response.json();
}
function clearDraft() {
  generation++;
  ticket = null;
  review.reset();
  review.hidden = by('next').hidden = true;
  by('error').textContent = '';
  notice.textContent = 'Prepare the current message for review.';
}
text.oninput = clearDraft;
for (const [id, message] of Object.entries(examples)) {
  by(id).onclick = () => { text.value = message; clearDraft(); text.focus(); };
}
by('request').onsubmit = async event => {
  event.preventDefault();
  clearDraft();
  const current = generation;
  by('draft').disabled = true;
  notice.textContent = session.modelEnabled ? 'Reading with local Ollama…' : 'Opening review…';
  try {
    const result = await api('draft', {text: text.value});
    if (generation !== current) return;
    ticket = result;
    notice.textContent = explanations[result.status];
    for (const field of ['people', 'start', 'stepFree']) by(field).value = result.candidate?.[field] ?? '';
    for (const field of ['groupQuote', 'timeQuote', 'accessQuote']) {
      by(field).textContent = result.candidate ? '“' + result.candidate[field] + '”' : '';
    }
    review.hidden = false;
    notice.focus();
  } catch (err) {
    if (generation === current) notice.textContent = err.message;
  } finally {
    by('draft').disabled = false;
  }
};
review.oninput = event => {
  by('next').hidden = true;
  if (event.target !== by('checked')) by('checked').checked = false;
  generation++;
};
review.onsubmit = async event => {
  event.preventDefault();
  if (!ticket) return;
  const current = generation;
  by('download').disabled = by('open').disabled = true;
  by('error').textContent = '';
  try {
    const brief = await api('export', {id: ticket.id, people: Number(by('people').value),
      stepFree: by('stepFree').value === 'true', start: by('start').value, reviewed: by('checked').checked});
    if (generation !== current) return;
    if (event.submitter !== by('download')) {
      try {
        sessionStorage.setItem('timbre.draft.v1', JSON.stringify(brief));
      } catch {
        throw Error('Session storage is unavailable. Download the reviewed brief instead.');
      }
      location.assign('/desk/index.html');
      return;
    }
    const anchor = document.createElement('a');
    anchor.href = URL.createObjectURL(new Blob([JSON.stringify(brief)], {type:'application/json'}));
    anchor.download = 'timbre-intake.json';
    anchor.click();
    setTimeout(() => URL.revokeObjectURL(anchor.href), 30000);
    by('next').hidden = false;
    by('outcome').textContent = (brief.source === 'manual' ? 'Manual' : 'Spring AI') +
      ' brief · Import timbre-intake.json at the desk. Check the quote there before booking.';
    by('next').scrollIntoView({block:'nearest'});
  } catch (err) {
    if (generation === current) by('error').textContent = err.message;
  } finally {
    by('download').disabled = by('open').disabled = false;
  }
};
by('logout').form.onsubmit = () => {
  // Do not let disabled browser storage prevent server sign-out.
  try {
    sessionStorage.removeItem('timbre.draft.v1');
    sessionStorage.removeItem('timbre.rehearsal.v1');
  } catch {}
};
api('session').then(result => {
  session = result;
  by('csrf').value = result.csrf;
  by('model').textContent = result.modelEnabled
    ? 'Local Ollama enabled · The message goes to the local model when you prepare a draft.'
    : 'Manual intake · Local Ollama is off. Review the message yourself.';
  by('draft').disabled = by('logout').disabled = false;
}).catch(err => { by('model').textContent = err.message; });
