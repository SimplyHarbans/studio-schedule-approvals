import {blank,transition,handoff,validateIntake} from './domain.mjs';

export function empty() { return {revision:0, active:null, past:[]}; }
const terminal = ['closed','cancelled','declined'];
export function done(s){return terminal.includes(s.stage)}
const allowed={intake:['intake'],approve:['version'],decline:[],conflict:[],book:['version','lost'],
  recover:[],cancel:[],invoice:['mode'],correct:[],close:[],next:[],clear:[]};

// Whitelist journal fields. No caller can supply a case ID, timestamp or price.
function clean(action) {
  if(!action || typeof action.type!=='string' || !Object.hasOwn(allowed,action.type))
    throw Error('Unrecognised action.');
  const type=action.type, keys=allowed[type];
  if(Object.keys(action).some(k=>k!=='type'&&!keys.includes(k))) throw Error('Unexpected fields.');
  if(type==='intake') return {type,intake:validateIntake(action.intake)};
  return action;
}

export function change(shift,input,ctx) {
  const action=clean(input), revision=shift.revision+1;
  const current=shift.active, state=current?.state ?? blank();
  if(action.type==='clear')return {...empty(),revision};
  if(action.type==='next'){
    if(!done(state))throw Error('Resolve the current request first.');
    return {active:null, revision, past:[current,...shift.past].slice(0,19)};
  }
  if(!current && shift.past.some(c=>c.state.id===ctx.id)) throw Error('Start this trial again.');
  const updated=transition(state,action,ctx);
  if(state===updated)return shift;
  const journal=[...(current?.journal??[]),{at:ctx.now,action}];
  const active={schema:'timbre.case.v1',revision,state:updated,journal,
    handoff:updated.invoice ? handoff(updated) : null};
  return {...shift,revision,active};
}

export function metrics(shift){
  const runs=[shift.active,...shift.past].filter(Boolean);
  const count=fn=>runs.filter(fn).length;
  const seen=type=>c=>c.journal.some(e=>e.action.type===type);
  const closed=runs.filter(c=>c.state.stage==='closed');
  const initial=c=>c.journal.find(e=>e.action.type==='invoice')?.action.mode;
  const distance=c=>initial(c)==='penny'?1:initial(c)==='stale'?21000:0;
  return {runs:runs.length, closed:closed.length,
    booked:count(c=>!!c.state.booking), declined:count(c=>['declined','cancelled'].includes(c.state.stage)),
    corrections:count(seen('correct')), changed:count(seen('conflict')), recovered:count(seen('recover')),
    held:count(c=>c.state.stage==='exception'), exposedOre:runs.reduce((n,c)=>n+distance(c),0),
    closedOre:closed.reduce((n,c)=>n+c.state.invoice.ore,0)};
}
