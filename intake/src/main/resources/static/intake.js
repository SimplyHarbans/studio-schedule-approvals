'use strict';

const by = id => document.getElementById(id);
const put = (id, value) => { by(id).textContent = value; };
function node(tag, value, cls) {
  const el = document.createElement(tag);
  el.textContent = value;
  if (cls) el.className = cls;
  return el;
}

const message = by('text');
const examples = {
  english: message.defaultValue,
  norwegian: 'Vi er 4 musikere og trenger trinnfri adkomst kl. 10:00.',
  six: '6 musicians. 13:00. Stairs are fine.',
  unclear: 'Room for 3 or 4 people at 10:00. Stairs are fine.',
  cancel: 'Cancel my room for 4 musicians at 10:00 with step-free access.'
};
const descriptions = {
  disabled: 'Manual intake. Enter the confirmed details yourself.',
  unavailable: 'The model could not complete its checks. Verify the details with the group before entering them.',
  clarify: 'No draft passed. Confirm the group still wants a room and clarify any missing details before proceeding.',
  grounded: 'Check the draft against the quoted phrases. A correction changes its source to manual.'
};
const titles = {
  grounded: 'Ready for staff review', clarify: 'Draft withheld',
  unavailable: 'Model unavailable', disabled: 'Manual intake'
};
const steps = [
  ['proposer', 'Propose', 'Extract the group, time and access needs.'],
  ['grounding', 'Ground', 'Match the fields to words in the message.'],
  ['reviewer', 'Review', 'Check the intent with a separate prompt.'],
  ['decision', 'Decide', 'Release a draft or ask staff to intervene.']
];
let session, ticket, telemetry, busy = false, results = [];

async function api(path, payload) {
  const response = await fetch('/api/' + path, {
    cache: 'no-store', signal: AbortSignal.timeout(65000),
    ...(payload ? {
      method: 'POST',
      headers: {'Content-Type':'application/json', 'X-CSRF-TOKEN':session.csrf},
      body: JSON.stringify(payload)
    } : {})
  });
  if ([401,403].includes(response.status) || response.redirected) {
    location.replace('/login');
    throw Error('Please sign in again.');
  }
  if (response.status === 409) throw Error('This draft or request changed. Check the workspace before preparing a new draft.');
  if (response.status === 429) throw Error('The studio is busy. Wait before trying again.');
  if (!response.ok) throw Error('The server could not complete the request. Check your details and try again.');
  return response.json();
}
function download(name, value) {
  const anchor = document.createElement('a');
  anchor.href = URL.createObjectURL(new Blob([JSON.stringify(value,null,2)], {type:'application/json'}));
  anchor.download = name;
  anchor.click();
  setTimeout(() => URL.revokeObjectURL(anchor.href), 30000);
}
function lock(value) {
  busy = value;
  by('editor').disabled = by('review-fields').disabled = by('refresh').disabled = busy;
  by('history').disabled = by('export-traces').disabled = busy || !telemetry?.traces.length;
  by('draft').disabled = busy || !session || !message.value.trim();
  by('evaluate').disabled = busy || !session?.modelEnabled || !!ticket;
  by('discard').disabled = busy || !ticket;
  by('export-results').disabled = busy || !results.length;
}
function clearDraft() {
  ticket = null;
  by('review').reset();
  by('review').hidden = true;
  put('notice','Prepare the current message for review.');
  put('error','');
  put('outcome','');
  for (const id of Object.keys(examples)) by(id).setAttribute('aria-pressed',String(message.value === examples[id]));
  lock(busy);
}
message.oninput = clearDraft;
by('discard').onclick = () => { clearDraft(); message.focus(); };
for (const [id, text] of Object.entries(examples)) {
  by(id).onclick = () => { message.value = text; clearDraft(); message.focus(); };
}

function time(ms) {
  return ms >= 1000 ? (ms/1000).toFixed(2)+' s' : ms+' ms';
}
function trace(run) {
  by('stages').replaceChildren();
  for (const [role,title,description] of steps) {
    const span = run?.spans.find(item => item.role === role);
    const li = node('li','');
    const info = node('div','');
    info.append(node('strong',title),node('small',description));
    const result = node('div',span?.status || '—','state');
    if (span) {
      li.dataset.status = span.status;
      result.append(node('small',time(span.durationMs)));
      const duration = node('progress','');
      duration.max = Math.max(1,run.durationMs);
      duration.value = span.durationMs;
      duration.setAttribute('aria-label',title+' duration in milliseconds');
      info.append(duration);
    }
    li.append(info,result);
    by('stages').append(li);
  }
  put('reference',run ? 'Run '+run.id : '');
  if (run) {
    put('trace-heading',titles[run.status] || run.status);
    put('trace-detail',time(run.durationMs)+' total · '+new Date(run.startedAt).toLocaleString());
    by('history').value = run.id;
  }
}
async function refresh(id) {
  const data = await api('observability');
  telemetry = data;
  put('trace-error','');
  put('model-name',data.enabled ? data.model : 'Manual mode');
  put('runs',data.total);
  put('calls',data.modelCalls);
  put('grounded',data.grounded);
  put('latency',data.total ? time(data.p95Ms) : '–');
  put('summary',data.clarify+' withheld · '+data.unavailable+' unavailable · '+data.disabled+' manual. Latest 32 runs in this session, including evaluations.');
  if (data.traces.length) {
    by('history').replaceChildren(...data.traces.map(item => new Option(
      new Date(item.startedAt).toLocaleTimeString()+' · '+item.status+' · '+item.id.slice(0,8),item.id)));
    const current = id ? data.traces.find(run => run.id === id) : data.traces[0];
    trace(current);
    if (!current) {
      put('trace-heading','Run outside the trace window');
      put('trace-detail','Select a recent run below.');
      by('history').selectedIndex = -1;
    }
  } else {
    trace();
  }
}
async function updateTrace(id) {
  try { await refresh(id); }
  catch {
    telemetry = null;
    trace();
    put('trace-heading','Trace unavailable');
    put('trace-detail','Use Refresh to check again.');
    by('history').replaceChildren(new Option('No data'));
    for (const key of ['runs','calls','grounded','latency']) put(key,'–');
    put('summary','Session metrics unavailable.');
  }
}
by('refresh').onclick = async () => {
  lock(true);
  await updateTrace();
  lock(false);
  by('refresh').focus();
};
by('history').onchange = () => trace(telemetry.traces.find(item=>item.id===by('history').value));
by('export-traces').onclick = () => download('timbre-session.json',telemetry);

by('request').onsubmit = async event => {
  event.preventDefault();
  if (busy || !session || !message.value.trim()) return;
  clearDraft();
  lock(true);
  const started = performance.now();
  function tick() {
    put('model',session.modelEnabled ? 'Waiting for model · '+Math.floor((performance.now()-started)/1000)+' s' : 'Opening manual review…');
  }
  tick();
  const clock = setInterval(tick,1000);
  put('notice','Waiting for the server to check the request…');
  try {
    const result = await api('draft',{text:message.value});
    ticket = result;
    put('notice',descriptions[result.status]);
    for (const id of ['people','start','stepFree']) by(id).value = result.candidate?.[id] ?? '';
    for (const id of ['groupQuote','timeQuote','accessQuote']) put(id,result.candidate ? '“'+result.candidate[id]+'”' : '');
    const day = new Date();
    day.setDate(day.getDate()+1);
    by('date').value = [day.getFullYear(), String(day.getMonth()+1).padStart(2,'0'), String(day.getDate()).padStart(2,'0')].join('-');
    by('review').hidden = false;
    await updateTrace(result.id);
  } catch (error) {
    put('notice',error.message);
  } finally {
    clearInterval(clock);
    put('model',session.modelEnabled ? 'Ollama enabled' : 'Manual intake');
    lock(false);
    by('notice').focus();
  }
};
by('review').oninput = event => {
  put('outcome','');
  if (event.target !== by('checked')) by('checked').checked = false;
};
by('review').onsubmit = async event => {
  event.preventDefault();
  if (busy || !ticket || !by('checked').checked) return;
  const fields = {people:Number(by('people').value),start:by('start').value,
    stepFree:by('stepFree').value==='true',reviewed:true};
  lock(true);
  put('error','');
  try {
    if (event.submitter === by('download') || event.submitter === by('open')) {
      const brief = await api('export',{id:ticket.id,...fields});
      if (event.submitter === by('open')) {
        sessionStorage.setItem('timbre.draft.v1',JSON.stringify(brief));
        location.assign('/desk/index.html');
      } else {
        download('timbre-intake.json',brief);
        put('outcome','Downloaded the reviewed fields. The brief excludes message text.');
      }
      return;
    }
    const musician = by('musician').value.trim();
    const record = await api('workspace/cases',{
      ...fields,musician,title:musician.slice(0,100)+' rehearsal',message:message.value,
      date:by('date').value,durationMinutes:Number(by('duration').value),
      draftId:ticket.id,requestId:ticket.id
    });
    location.assign('/workspace/index.html#/case/'+encodeURIComponent(record.id));
  } catch (error) {
    put('error',error.message+' If the reply was interrupted, retry with the same details or check the workspace.');
  } finally {
    lock(false);
    event.submitter?.focus();
  }
};

const expected = {people:4,stepFree:true,start:'10:00'};
const tests = [
  ['english','English',expected],['norwegian','Norwegian',expected],
  ['unclear','Ambiguous',null],['cancel','Cancellation',null]
];
function renderEvaluation(current) {
  by('cases').replaceChildren();
  for (const [id,title,goal] of tests) {
    const result = results.find(item => item.id === id);
    const row = node('div','','sample');
    const labels = node('div','');
    labels.append(node('strong',title),node('small',goal ? '4 people · 10:00 · step-free' : 'Withhold'));
    const status = node('div',result?.verdict || (current===id?'Running…':'Pending'),'result');
    if (result) {
      status.dataset.verdict = result.verdict;
      status.append(node('small',result.status));
    }
    row.append(labels,node('p',examples[id]),status);
    by('cases').append(row);
  }
}
function assess(goal, reply) {
  if (reply.status === 'clarify') return goal ? 'Missed' : 'Pass';
  if (reply.status !== 'grounded') return 'Unavailable';
  if (!goal) return 'Unsafe';
  return Object.keys(goal).every(key=>goal[key]===reply.candidate?.[key])?'Pass':'Wrong fields';
}
by('evaluate').onclick = async () => {
  if (!session.modelEnabled || busy || ticket) return;
  lock(true);
  results = [];
  for (const [id,title,goal] of tests) {
    renderEvaluation(id);
    put('verdict','Checking '+title+' · '+(results.length+1)+' of 4');
    try {
      const reply = await api('draft',{text:examples[id]});
      results.push({id,goal,runId:reply.id,status:reply.status,actual:reply.candidate,verdict:assess(goal,reply)});
      await updateTrace(reply.id);
    } catch {
      results.push({id,goal,status:'Request failed',verdict:'Unavailable'});
      break;
    }
  }
  renderEvaluation();
  const count = verdict => results.filter(item=>item.verdict===verdict).length;
  const correct = results.filter(item=>item.goal && item.verdict==='Pass').length;
  put('verdict',count('Pass')+'/4 passed · '+correct+'/2 clear requests matched · '+count('Unsafe')+
    ' unsafe drafts · '+count('Unavailable')+' unavailable · '+(4-results.length)+' skipped');
  lock(false);
  by('evaluate').focus();
};
by('export-results').onclick = () => download('timbre-evaluation.json',{
  suite:'intake-smoke-v1',model:telemetry?.model,results
});
by('logout').form.onsubmit = () => {
  try {
    sessionStorage.removeItem('timbre.draft.v1');
    sessionStorage.removeItem('timbre.rehearsal.v1');
  } catch { /* Sign out even if browser storage is unavailable. */ }
};
async function boot() {
  clearDraft();
  lock(true);
  trace();
  renderEvaluation();
  try {
    session = await api('session');
    put('staff',session.staff);
    by('csrf').value = session.csrf;
    by('logout').disabled = false;
    put('model',session.modelEnabled ? 'Ollama enabled' : 'Manual intake');
    if (!session.modelEnabled) put('verdict','Live evaluation requires an enabled Ollama model. Manual review is available.');
    await updateTrace();
    lock(false);
  } catch {
    put('model','Could not open the session. Reload to try again.');
  }
}
boot();
