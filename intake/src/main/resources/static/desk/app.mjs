import {blank,parseNote,validateIntake} from './domain.mjs';
import {change,empty,metrics,done} from './shift.mjs';
import {small,large} from './inference.mjs';
const portfolio='https://simplyharbans.github.io/';
const studio='https://github.com/SimplyHarbans/';
const intakeUrl=studio+'studio-schedule-approvals/tree/main/intake';
const verifier=studio+'timbre-acceptance/tree/master/case-review';
const hosted=document.querySelector('meta[name=runtime]')?.content==='hosted';
const localSpring=document.querySelector('meta[name=runtime]')?.content==='spring';
const hostedURL=document.querySelector('meta[name=saved]')?.content;
const $=id=>document.getElementById(id);
const node=$('main'), guestKey='timbre.rehearsal.v1';
const notes=[
  'We need a room for four at 10:00, step-free access.',
  'Seks musikere. Trinnfri adkomst kl. 13:00.',
  'Can we book for three musicians at 13:00?'
];
const esc=v=>String(v).replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const money=v=>'NOK '+(v/100).toLocaleString('en-GB',{minimumFractionDigits:v%100?2:0,maximumFractionDigits:2});
const pair=(title,value)=>`<div class="pair"><dt>${title}</dt><dd>${esc(value)}</dd></div>`;
const btn=(key,label,style='')=>`<button type="button" data-act="${key}" class="btn ${style}">${label}</button>`;
const link=(url,label,style='lite')=>`<a class="btn ${style}" href="${esc(url)}" target="_blank" rel="noopener noreferrer">${label}</a>`;
const logNote=text=>{$('live').textContent=text};
let shift=empty(),mode=null,page='welcome',busy=false,source='manual',useMemory=false;
const current=()=>shift.active?.state??blank();
const signIn=()=>hosted?`<a class="btn" href="/signin-with-chatgpt?return_to=/" target="_top">Sign in with ChatGPT</a>`:
   hostedURL?`<a class="btn" href="${esc(hostedURL)}">Open saved desk</a>`:'';
function sound(){
  const curves=Array.from({length:52},(_,i)=>{
    const k=i/51, h=18+Math.sin(k*Math.PI)*147;
    return `<path d="M0 222 C225 220 210 ${255-h*1.6} 355 ${230-1.1*h} S495 ${380+0.6*h} 649 ${206+0.85*h} S784 145 990 ${185-63*k}" />`;
  }).join('');
  return `<svg class="wave" viewBox="0 0 990 600" fill="none" stroke="#d8b372" stroke-width=".85" aria-hidden="true">${curves}</svg>`;
}
function welcome(){
  return `<section class="start">${sound()}<div>
    <p class="eyebrow">Rehearsal desk · Oslo</p>
    <h1>One booking.<br><i>Which price?</i></h1>
    <p class="lede">A band agrees to pay NOK 330. The room goes to someone else. Can you book a replacement and catch a billing error before the invoice goes out?</p>
    <div class="actions">${signIn()}${btn('guest','Try as guest',signIn()?'lite':'')}</div>
    <small>${signIn()?'Sign in to save trials across devices. ':''}Guest trials stay in this tab. No real charges or reservations.</small>
    </div>
    <article class="slip">
      <div class="row"><span class="tiny">Studio inbox</span><span class="tiny">10:00</span></div>
      <blockquote>“There are four of us. We need step-free access for the instruments.”</blockquote>
      <dl>${pair('Birch · first offer','NOK 330')}${pair('Cedar · replacement','NOK 540')}</dl>
      <hr><div class="tiny">Extra cost to approve</div><div class="price">NOK 210</div>
    </article>
  </section>
  <section class="strip" aria-label="What to try">
    <article><h3>Read a musician’s request</h3><p>Try English or Norwegian. Clarify missing details before offering a room.</p></article>
    <article><h3>Interrupt the confirmation</h3><p>Recover the original booking after a lost reply. Replay it and check the ID.</p></article>
    <article><h3>Check the invoice</h3><p>Compare the agreed price with two billing records. Export the decision for an independent check.</p></article>
  </section>`;
}
function modelTrial(){
  const clear=[0,1,2,3,8,9];
  const sample=large[1];
  const cell=(r)=>r.status==='grounded'?'Draft':'Withhold';
  const total=rows=>rows.filter((r,i)=>clear.includes(i)&&r.status==='grounded').length;
  const guard=rows=>rows.filter((r,i)=>!clear.includes(i)&&r.status!=='grounded').length;
  const rules=large.map(row=>({status:parseNote(row.text).review.length?'clarify':'grounded'}));
  const score=(title,set)=>`<div class="metric"><div class="figure">${total(set)} / 6</div><strong>${title}</strong><span>${guard(set)} of 5 unsuitable drafts withheld</span></div>`;
  const canReplay=!shift.active;
  return `<article class="field stack">
    <p class="eyebrow">Spring AI 2.1.0 · Recorded evaluation</p>
    <h1>Would you switch on AI?</h1>
    <p>Two local Qwen2.5 models read the same 11 English and Norwegian messages through Spring AI and Ollama. Six requests had enough information for a draft. Five needed clarification or a different action. The evaluation simulated staff review against expected answers before export.</p>
    <section class="metrics">${score('Local rules',rules)}${score('Qwen 0.5B',small)}${score('Qwen 1.5B',large)}</section>
    <p class="safe"><strong>My rollout decision</strong><br>Keep rules as the default. The larger model improved on the smaller one, but missed a clear Norwegian request. Test against new, consented messages in parallel before changing the staff workflow.</p>
    <div class="card stack">
      <p class="eyebrow">Reviewed draft · Qwen2.5 1.5B</p>
      <h2 lang="no">“${esc(sample.text)}”</h2>
      <dl>${pair('Group size',sample.candidate.groupQuote)}${pair('Start',sample.candidate.timeQuote)}${pair('Accessibility',sample.candidate.accessQuote)}</dl>
      <p>The model proposed the fields. Java copied the supporting phrases directly from the message. A change to any field needs staff review.</p>
      ${canReplay?btn('replay','Review this draft at the desk'):'<p class="hint">Close your current trial and open a new one to use this draft.</p>'}
      <p class="hint">This replays the saved result. No model call runs in the browser.</p>
    </div>
    <h2>Where did the models disagree?</h2>
    <p>Each result includes the service checks. Timings are for one CPU run, including first-use costs. Expand a row to inspect each decision.</p>
    ${large.map((r,i)=>`<details><summary>${esc(r.text)}</summary>
      <dl>${pair('Expected',clear.includes(i)?'Draft':'Withhold')}${pair('Current rules',cell(rules[i]))}${pair('Qwen 0.5B',cell(small[i])+' · '+small[i].duration.toFixed(2)+' s')}${pair('Qwen 1.5B',cell(r)+' · '+r.duration.toFixed(2)+' s')}</dl>
      ${r.export&&canReplay?`<br>${btn('load'+i,'Review this draft','lite')}`:''}</details>`).join('')}
    <h2>What changed after testing?</h2>
    <p>The first model sometimes invented quotes. The service now checks the proposed values against phrases it finds in the original message. The first rules also mistook a cancellation and a policy question for new requests. I added explicit checks for those cases.</p>
    <p class="hint">The rules were tuned on these examples. This is a regression check on synthetic data. It cannot establish accuracy, adoption or cost savings on a studio’s real inbox.</p>
    <div class="actions">${link(intakeUrl+'/checks/eval','Reproduce the evaluation')}${btn(mode?'desk':'welcome','Back to Timbre','lite')}</div>
  </article>`;
}
function brief(){
  return `<article class="field stack">
    <p class="eyebrow">Field brief · Forward deployed engineering</p>
    <h1>When the calendar and the invoice disagree</h1>
    <p>A rehearsal coordinator reads messages in two languages. The calendar can change while a band decides. Finance copies the original offer into a separate register. If the band moves to Cedar, both the register and the invoice can still show Birch’s lower price.</p>
    <p class="safe"><strong>The rule to agree with the studio</strong><br>Only the last offer the musician accepted can authorise a booking. Finance checks that offer, even when its own records agree.</p>
    <h2>Where I’d work with the customer</h2>
    <p>I’d follow a coordinator through a shift, then sit with finance to trace a disputed charge. The first question is who can confirm a changed price. The second is which record survives if the calendar stops responding.</p>
    <h2>Run the acceptance test</h2>
    <ol>
      <li>Use the four-person request and accept Birch. Let another band take the room. Check that a second approval is required for Cedar.</li>
      <li>Lose the confirmation, reload and recover. A second attempt must return the same booking ID.</li>
      <li>Copy the other room’s price into both billing records. The invoice must stay on hold until the NOK 210 gap is resolved.</li>
      <li>Close the case. Send the synthetic snapshot to React and Angular for comparison. Download the full case for the independent Python check.</li>
    </ol>
    <h2>Decide what to automate</h2>
    <p>In this desk, local rules recognise a few English and Norwegian phrases. You can also <a href="${intakeUrl}" target="_blank" rel="noopener">run the Spring AI intake service</a> and import its reviewed fields. The model has no access to the calendar or prices. An incomplete suggestion goes back to staff.</p>
    <p>The <a href="${portfolio}#routing-cost" target="_blank" rel="noopener">separate routing study</a> shows why that boundary matters. On 24 synthetic requests, a wider margin still missed three escalations.</p>
    <h2>What would justify a rollout?</h2>
    <p>Start in parallel with the existing desk. Ask staff to record handling time, repeat contacts and unresolved exceptions for comparable shifts. Reconcile distinct bookings against approved terms. Stop on a duplicate, a wrong price or missing consent. Expand only after staff and finance review the exceptions and measure an improvement over their baseline.</p>
    <p class="notice">This is a synthetic pilot. The musician, calendar disruption and billing feed are simulated. Each trial starts with a fresh calendar. The trial log measures your runs. It cannot establish adoption or savings at a real studio.</p>
    ${btn(mode?'desk':'welcome',mode?'Return to desk':'Open Timbre')}
  </article>`;
}
const progress=s=>{
  const step={intake:0,quote:1,approved:2,recover:2,booked:3,exception:3,matched:3,closed:4,declined:4,cancelled:4}[s.stage];
  return `<ol class="progress" aria-label="Case progress">${['Request','Offer','Booking','Invoice','Outcome'].map((label,i)=>`<li ${i===step?'aria-current="step"':i<step?'class="before"':''}>${label}</li>`).join('')}</ol>`;
};
function select(id,name,values){
  return `<label>${name}<select id="${id}" required><option value="">Choose</option>${values.map(([k,v])=>`<option value="${k}">${v}</option>`).join('')}</select></label>`;
}
function requestCard(){
  return `<h2>Read the request</h2>
  <div class="choiceGroup">${['English','Norsk','Missing detail'].map((label,i)=>`<button class="choice" data-act="sample${i}" aria-pressed="${i===0}">${label}</button>`).join('')}</div>
  <label>Musician’s message<textarea id="note" rows="2" maxlength="1500" aria-describedby="privacy">${notes[0]}</textarea></label>
  <p class="hint" id="privacy">Use fictional requests only. The message stays on this device.</p>
  <div class="actions">${btn('read','Read message','lite')}<span class="hint">English and Norwegian rules</span></div>
  <div id="draft" role="status"></div>
  <form class="stack" id="review">
  <div class="fields">${select('people','Musicians',Array.from({length:8},(_,i)=>[i+1,i+1]))}${select('time','Start · Oslo',[['10:00','10:00'],['13:00','13:00']])}${select('access','Step-free access',[['yes','Required'],['no','Stairs OK']])}</div>
  <button class="btn" type="submit">Confirm details &amp; find a room</button></form>
  <details><summary>Import a Spring AI intake</summary>
    <p class="hint">Use the <a href="${intakeUrl}" target="_blank" rel="noopener">local Spring Boot service</a> to sign in, review an extraction and download the five-field JSON. This desk checks the file and lets you correct the draft. Imported source labels are unverified.</p>
    <label>Reviewed request<input id="file" type="file" accept=".json,application/json"></label>
    <div id="importStatus" role="status"></div>
  </details>`;
}
function rooms(s){
  const row=(room,size,price,blocked)=>`<div class="studio ${s.quote?.room===room?'chosen':''}">
  <div class="row"><strong>${room}</strong><b>${money(price)}</b></div>
  <div class="hint">${size} places · Step-free${blocked?' · Taken':s.intake?.people>size?' · Too small':''}</div></div>`;
  return `<h3>Studio availability</h3><p class="hint">One rehearsal · Oslo time</p>${row('Birch',4,33000,s.conflict)}${row('Cedar',8,54000,false)}
  <p>Offer the least expensive room that fits the group. A change of room or price needs a fresh decision.</p>
  <p class="hint">The demo uses two step-free rooms. Ask about access even when both rooms qualify.</p>`;
}
function audit(s){
  const events=s.stage==='recover'?s.history.slice(0,-2):s.history;
  return `<h3>Decision log</h3><ol class="history">${events.map(e=>`<li><div><time datetime="${esc(e.at)}">${esc(e.at.slice(11,19))} UTC</time>${esc(e.label)}</div></li>`).join('')}</ol>`;
}
function offer(s){
  const q=s.quote;
  return `<div class="row"><h2>${esc(q.room)} at ${esc(q.start)}</h2><span class="pill">Offer ${q.version}</span></div>
    <div class="price">${money(q.ore)}</div>
    ${s.conflict?'<p class="warn"><strong>Birch is taken.</strong> Cedar adds NOK 210. The earlier approval expired. No booking has been made.</p>':''}
    <p>${s.intake.people} musicians · ${s.intake.stepFree?'Step-free access required':'Stairs acceptable'}</p>
    <h3>Musician’s response</h3><p class="hint">Choose a simulated reply. The coordinator cannot carry a previous approval forward.</p>
    <div class="actions">${btn('approve',`Accept ${esc(q.room)} for ${money(q.ore)}`)}${btn('decline','Decline offer','lite')}</div>`;
}
function body(s){
  const q=s.quote,b=s.booking,i=s.invoice;
  const same=`${esc(q?.room)} at ${esc(q?.start)} · ${money(q?.ore||0)}`;
  switch(s.stage){
    case 'intake':return requestCard();
    case 'quote':return offer(s);
    case 'approved':return `<h2>${esc(q.room)} approved</h2>
      <p class="safe">The simulated musician accepted ${same}.</p>
      <h3>Check the calendar and confirm</h3>
      <div class="actions">${btn('book','Book the room')}${btn('cancel','Cancel request','lite')}</div>
      <hr><h3>Test a failure</h3>
      <div class="actions">${q.room==='Birch'?btn('conflict','Another band takes Birch','quiet'):''}${btn('lost','Book and lose the reply','lite')}</div>
      <p class="hint">${q.room==='Birch'?'The first option changes the price. ':''}Losing the reply interrupts confirmation after a successful booking.</p>`;
    case 'recover':return `<h2>Did the booking go through?</h2>
      <p class="warn">No confirmation arrived for ${same}.</p>
      <p>Reload this page if you like. Look up the original request before reserving anything else.</p>${btn('recover','Recover confirmation')}`;
    case 'booked':return `<h2>${s.journalRecovery?'Booking recovered':'Room booked'}</h2>
      <p class="safe">${same}<br><strong>${esc(b.id)}</strong></p>
      <div class="actions">${btn('retry','Retry same booking','lite')}</div>
      <hr><h3>Compare the billing feed</h3><p>Load a simulated register and invoice for this booking.</p>
      <div class="actions">${btn('exact','Use agreed price')}${btn('stale','Use the other room’s price for both','quiet')}${btn('penny','Add NOK 0.01 to invoice','lite')}</div>
      <p class="hint">The register and invoice must both match the price the band approved.</p>`;
    case 'exception':case 'matched':case 'closed':{
      const hold=s.stage==='exception', closed=s.stage==='closed',delta=i.ore-s.approved.ore;
      const href=portfolio+'studio-workspace/?desk=1#handoff='+btoa(JSON.stringify(shift.active.handoff)).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'');
      return `<h2>${hold?'Hold the invoice':closed?'Rehearsal confirmed':'Ready for sign-off'}</h2>
      <p class="${hold?'warn':'safe'}">${hold?`<strong>${money(Math.abs(delta))} ${delta>0?'over':'under'} the agreed price.</strong> ${i.ore===i.recordedOre?'The register and invoice agree with each other. Both use the wrong price.':'The invoice differs from the register.'}`:closed?`One booking and one checked invoice for ${money(i.ore)}. No payment was taken.`:'The booking, register and invoice match the last approved offer.'}</p>
      <dl>${pair('Booking',b.id)}${pair('Approved · '+q.room+' at '+q.start,money(q.ore))}${pair('Billing register',money(i.recordedOre))}${pair('Invoice · '+i.id,money(i.ore))}</dl>
      <div class="actions">${hold?btn('correct','Correct to '+money(q.ore)):closed?btn('export','Download case JSON'):btn('close','Sign off & close')}${mode==='guest'&&!hosted?'<a class="btn lite" href="'+esc(href)+'">Compare in React &amp; Angular</a>':link(href,'Compare in React & Angular')}</div>
      <p class="hint">The panels show a read-only snapshot. Return here to finish the case or open an updated copy.</p>
      ${closed?`<hr><h3>Check the outcome independently</h3><p>Run the <a href="${verifier}" target="_blank" rel="noopener">Python verifier</a> on the downloaded file. It reconstructs each decision from the journal.</p>
      <div class="actions">${btn('next','New trial','lite')}${btn('log','View trial log','lite')}</div>`:''}`;
    }
    case 'declined':case 'cancelled':return `<h2>Request ${s.stage}</h2><p>${same}</p><p class="safe">No booking. No invoice. No charge.</p><div class="actions">${btn('next','New trial')}${btn('export','Download case','lite')}</div>`;
  }
}
function desk(){
  const s=current();
  const title={intake:'New rehearsal',quote:'Review the offer',approved:'Confirm the room',recover:'Recover the booking',booked:'Check billing',matched:'Review the invoice',exception:'Resolve the difference',closed:'Case closed',declined:'Case closed',cancelled:'Case closed'}[s.stage];
  const aside=s.stage==='intake'?rooms(s):audit(s);
  return `<div class="top"><div><p class="eyebrow">Rehearsal desk${s.id?' · '+esc(s.id):''}</p><h1>${title}</h1></div>
    <span class="hint">${mode==='saved'?'Saved to this account':mode==='spring'?'Signed in · This tab only':useMemory?'Temporary · Keep this page open':'Guest · Saved in this tab'}</span></div>
    ${progress(s)}
    <div class="grid"><section class="card stack">${body({...s,journalRecovery:shift.active?.journal.some(e=>e.action.type==='recover')})}<div id="feedback" role="status"></div></section><aside class="card stack">${aside}</aside></div>`;
}
function log(){
  const m=metrics(shift),runs=[shift.active,...shift.past].filter(Boolean);
  const metric=(k,v)=>`<div class="metric"><div class="figure">${esc(v)}</div><span>${k}</span></div>`;
  return `<div class="top"><div><p class="eyebrow">Your synthetic trials</p><h1>Trial log</h1></div>${btn('desk',shift.active?'Open current case':'Start a request','lite')}</div>
  <p>Each trial starts with a fresh calendar. The log keeps the last 20 cases, including the current one. Figures reflect this demo only.</p>
  <section class="metrics">${metric('Cases closed with a booking',m.closed+' / '+m.runs)}${metric('Approved total at closure',money(m.closedOre))}${metric('Billing discrepancies observed',money(m.exposedOre))}${metric('Confirmations recovered',m.recovered)}${metric('Invoices corrected',m.corrections)}${metric('Invoices on hold',m.held)}</section>
  <p class="hint">Discrepancies add up absolute differences on initial invoices, including corrected ones. They measure exposure in your tests, not actual savings.</p>
  ${runs.length?`<section aria-label="Individual trials">${runs.map((c,i)=>`<div class="record"><p><strong>${esc(c.state.quote.room)} · ${esc(c.state.quote.start)} · ${esc(c.state.stage)}</strong><br><span class="num">${esc(c.state.id)} · ${esc(c.journal[0].at.slice(0,10))}</span></p>
    <span>${c.state.booking?esc(c.state.booking.id):'No booking'}</span>${btn('save'+i,'Export JSON','lite')}</div>`).join('')}</section>
    <details><summary>Clear my trial history</summary><p>This will remove all demo records, including the active case. Download any cases you want to keep first.</p><br>${btn('clear','Confirm clear history','quiet')}</details>`:'<div class="record">No cases yet. Confirm a request to begin.</div>'}`;
}
function populate(values,hint,origin='manual'){
  $('people').value=values.people??'';
  $('time').value=values.start??'';
  $('access').value=values.stepFree===true?'yes':values.stepFree===false?'no':'';
  $('draft').textContent=hint;
  $('draft').className=values.review?.length?'warn':'notice';
  source=origin;
}
function readNote(){
  const pick=parseNote($('note').value);
  populate(pick,pick.review.length?pick.review.join(' ')+' Ask the musician before filling missing fields.':'Draft from local rules. Check all three fields with the message.');
  $('importStatus').textContent='';
}
function intakeForm(){
  readNote();
  if(localSpring){
    const raw=sessionStorage.getItem('timbre.draft.v1');
    if(raw){
      try{
        const draft=validateIntake(JSON.parse(raw));
        document.querySelectorAll('.choice').forEach(b=>b.setAttribute('aria-pressed','false'));
        $('note').value='';
        populate(draft,'Received a reviewed '+(draft.source==='spring-ai'?'Spring AI':'manual')+' request. Check these details before offering a room.',draft.source);
      }catch{populate({},'Open a reviewed request from the intake page.')}
    }
  }
  const note=$('note');
  note.oninput=()=>{
    note.readOnly=false;
    document.querySelectorAll('.choice').forEach(b=>b.setAttribute('aria-pressed','false'));
    populate({},'Read the edited message or fill in the reviewed fields.');
    $('importStatus').textContent='';
  };
  const form=$('review');
  form.onchange=()=>{if(source==='spring-ai'){
    source='manual';$('draft').textContent='A field was changed. The case will record a manual review.';
  }};
  form.onsubmit=e=>{
    e.preventDefault();
    send({type:'intake',intake:{schema:'timbre.intake.v1',people:Number($('people').value),start:$('time').value,stepFree:$('access').value==='yes',source}});
  };
  $('file').onchange=async e=>{
    const file=e.target.files[0];if(!file)return;
    e.target.value='';
    note.value='';note.oninput();
    const status=$('importStatus');
    try{
      if(file.size>2048)throw Error('Select a reviewed intake file under 2 KB.');
      const values=validateIntake(JSON.parse(await file.text()));
      if(!form.isConnected)return;
      populate(values,'Imported '+(values.source==='spring-ai'?'Spring AI':'manual')+' draft. Check the fields against the original request.',values.source);
      status.textContent='Loaded. Review all three fields above.';$('people').focus();
    }catch(err){
      if(!form.isConnected)return;
      populate({},'Import stopped. Select a valid request or review a new message.');
      status.textContent=err instanceof SyntaxError?'Invalid JSON. Choose an intake file.':err.message;
    }
  };
}
function render(where,focus=true){
  page=where;
  $('nav').innerHTML=[[mode?'desk':'welcome',mode?'Desk':'Overview'],...(mode?[['log','Trial log']]:[]),['brief','Field brief'],['model','AI trial']].map(([k,n])=>`<button data-act="${k}" ${k===page?'aria-current="page"':''}>${n}</button>`).join('');
  $('session').innerHTML=mode==='spring'?'<a class="link" href="/">Intake &amp; sign out</a>':mode==='saved'?'<span class="pill">Signed in</span><a class="link" href="/signout-with-chatgpt?return_to=/" target="_top">Sign out</a>':mode==='guest'?'<span class="pill">Guest</span><button class="link" data-act="exit">Exit</button>':'<a class="link" href="'+portfolio+'">Portfolio</a>';
  node.innerHTML=`<div role="alert" id="error"></div>`+({desk,log,brief,welcome,model:modelTrial}[page])();
  if($('review'))intakeForm();
  if(focus){
    node.focus({preventScroll:true});window.scrollTo(0,0);
    logNote(node.querySelector('h1')?.textContent||'Updated');
  }
}
function save(doc){
  const url=URL.createObjectURL(new Blob([JSON.stringify(doc,null,2)+'\n'],{type:'application/json'}));
  const a=document.createElement('a');a.href=url;a.download='timbre-'+doc.state.id+'.json';a.click();setTimeout(()=>URL.revokeObjectURL(url),5000);
}
function guest(){
  mode='guest';shift=empty();
  try{
    const record=sessionStorage.getItem(guestKey);
    if(record)shift=JSON.parse(record);
    sessionStorage.setItem(guestKey,JSON.stringify(shift));
    sessionStorage.setItem(guestKey+'.active','yes');
  }catch{useMemory=true}
  render('desk');
}
function error(text){
  const div=$('error');if(!div)return;
  div.textContent=text+' ';
  const reload=document.createElement('button');reload.className='link';reload.textContent='Reload desk';reload.onclick=()=>location.reload();
  div.append(reload);div.scrollIntoView({block:'center'});
}
async function send(action,retry=false){
  if(busy)return;
  busy=true;
  const buttons=Array.from(document.querySelectorAll('button'));buttons.forEach(b=>b.disabled=true);
  try{
    const before=shift.active?.state.booking?.id;
    if(mode==='saved'){
      const result=await fetch('/api/desk',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({revision:shift.revision,action})});
      const next=await result.json();
      if(!result.ok)throw Error(next.error);
      shift=next;
    }else if(mode==='guest'||mode==='spring'){
      const next=change(shift,action,{now:new Date().toISOString(),id:crypto.randomUUID().slice(0,8).toUpperCase()});
      if(!useMemory)sessionStorage.setItem(guestKey,JSON.stringify(next));
      if(localSpring&&['clear','intake'].includes(action.type))sessionStorage.removeItem('timbre.draft.v1');
      shift=next;
    }else throw Error('Open a desk first.');
    render(action.type==='clear'?'log':'desk',!retry);
    if(retry){
      if(!before||current().booking?.id!==before)throw Error('The original booking could not be matched.');
      const f=$('feedback');f.className='safe';f.textContent='Same booking '+before+' returned. One reservation, no duplicate.';
      $('main').querySelector('[data-act=retry]').focus();
      f.scrollIntoView({block:'nearest'});
    }
  }catch(e){error(e.message||'Could not confirm the outcome. Reload to check the saved case.')}
  finally{buttons.forEach(b=>b.disabled=false);busy=false}
}
document.addEventListener('click',e=>{
  const b=e.target.closest('button[data-act]');if(!b||busy)return;
  const k=b.dataset.act;
  if(location.hash)history.replaceState(null,'',location.pathname+location.search);
  if(['desk','log','brief','welcome','model'].includes(k))return render(k);
  if(k==='guest')return guest();
  if(k==='replay'||k.startsWith('load')){
    if(!mode)guest();
    else render('desk');
    if(shift.active)return;
    const evidence=large[k==='replay'?1:Number(k.slice(4))];
    $('note').value=evidence.text;
    $('note').oninput();
    populate(validateIntake(evidence.export),'Recorded Spring AI draft. Check the request before offering a room.','spring-ai');
    $('people').focus();return;
  }
  if(k==='exit'){
    try{sessionStorage.removeItem(guestKey+'.active')}catch{}
    mode=null;shift=empty();return render('welcome');
  }
  if(k==='read'){readNote();$('people').focus();return}
  if(k.startsWith('sample')){
    document.querySelectorAll('.choice').forEach(el=>el.setAttribute('aria-pressed',String(el===b)));
    $('note').value=notes[Number(k.slice(-1))];readNote();return;
  }
  if(k==='export')return save(shift.active);
  if(k.startsWith('save'))return save([shift.active,...shift.past].filter(Boolean)[Number(k.slice(4))]);
  if(['exact','penny','stale'].includes(k))return send({type:'invoice',mode:k});
  if(k==='approve')return send({type:k,version:current().quote.version});
  if(['book','lost','retry'].includes(k))return send({type:'book',version:current().quote.version,lost:k==='lost'},k==='retry');
  return send({type:k});
});
function initial(){
  if(location.hash==='#ai')render('model');
  if(location.hash==='#field')render('brief');
}
async function start(){
  if(localSpring){
    mode='spring';
    const last=sessionStorage.getItem(guestKey);
    if(last)shift=JSON.parse(last);
    const incoming=sessionStorage.getItem('timbre.draft.v1');
    if(incoming&&shift.active&&done(current())){
      shift=change(shift,{type:'next'});
      sessionStorage.setItem(guestKey,JSON.stringify(shift));
    }
    render('desk',false);
    if(incoming&&shift.active)error('Finish the current case first. The incoming draft will open in the next trial.');
    return;
  }
  if(hosted){
    try{
      const res=await fetch('/api/desk',{cache:'no-store'});
      if(res.ok){
        shift=await res.json();mode='saved';return render('desk',false);
      }
      if(res.status!==401)throw Error();
    }catch{
      render('welcome',false);error('Could not load a saved desk. Guest mode is separate.');return;
    }
  }
  try{if(sessionStorage.getItem(guestKey+'.active')==='yes')return guest()}catch{}
  render('welcome',false);
}
window.addEventListener('pageshow',event=>{if(event.persisted&&(hosted||localSpring))location.reload()});
start().then(initial);
