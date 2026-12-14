export class WorkspaceError extends Error {
  constructor(message, status = 400, code = 'invalid') { super(message); this.status = status; this.code = code; }
}

export const catalog = [
  {id:'alder',name:'Alder',capacity:3,stepFree:false,hourlyOre:12000},
  {id:'birch',name:'Birch',capacity:6,stepFree:true,hourlyOre:16500},
  {id:'cedar',name:'Cedar',capacity:8,stepFree:true,hourlyOre:27000}
];
const key = 'timbre.workspace.guest.v2';
const uuid = () => crypto.randomUUID();
const now = () => new Date().toISOString();
const minutes = value => Number(value.slice(0,2))*60 + Number(value.slice(3));
const activeBooking = c => c.booking && c.status !== 'CANCELLED';
const overlap = (a,b) => a.date === b.date && minutes(a.start) < minutes(b.start)+b.durationMinutes && minutes(b.start) < minutes(a.start)+a.durationMinutes;
const copy = x => structuredClone(x);
const empty = () => ({version:2,started:false,cases:[],conflicts:[]});
const failure = (condition, message, status=400,code='invalid') => { if(condition) throw new WorkspaceError(message,status,code); };
function load() {
  try { const raw=localStorage.getItem(key); if(!raw)return empty(); const db=JSON.parse(raw); if(db.version!==2||!Array.isArray(db.cases)||!Array.isArray(db.conflicts))throw Error();return db; }
  catch { throw new WorkspaceError('This browser could not read the saved guest workspace. Use another browser or clear this site’s stored data.',503,'storage'); }
}
function save(db) {
  try { localStorage.setItem(key,JSON.stringify(db)); }
  catch { throw new WorkspaceError('This browser could not save the guest workspace. Enable site storage before continuing.',503,'storage'); }
}
const transaction = async fn => {
  const execute = () => { const db=load();const result=fn(db);save(db);return result; };
  return navigator.locks ? navigator.locks.request(key,execute) : execute();
};
function roomsFor(db,c) {
  return catalog.map(room => ({...room,amountOre:room.hourlyOre*c.durationMinutes/60,
    eligible:room.capacity>=c.people&&(!c.stepFree||room.stepFree),
    available:!db.cases.some(other=>other.id!==c.id&&activeBooking(other)&&other.booking.roomId===room.id&&overlap(c,other))&&!db.conflicts.some(slot=>slot.roomId===room.id&&overlap(c,slot))
  }));
}
function view(db,c,replayed=false){const {requestId,...publicCase}=copy(c);return {...publicCase,replayed,rooms:roomsFor(db,c)};}
function event(c,type,detail){c.events.push({id:uuid(),at:now(),actor:'Guest coordinator',type,detail});}
function validate(input) {
  const {title,musician,message,date,start,durationMinutes,people,stepFree,reviewed}=input;
  failure(typeof title!=='string'||title.trim().length<2||title.trim().length>120||title.includes('\0'),'Give the rehearsal a title between 2 and 120 characters.');
  failure(typeof musician!=='string'||musician.trim().length<2||musician.trim().length>100||musician.includes('\0'),'Enter the musician or group name.');
  failure(typeof message!=='string'||!message.trim()||message.length>500||message.includes('\0'),'Enter a request of up to 500 characters.');
  failure(!/^\d{4}-\d{2}-\d{2}$/.test(date)||!Number.isFinite(Date.parse(date+'T12:00:00Z'))||new Date(date+'T12:00:00Z').toISOString().slice(0,10)!==date||Number(date.slice(0,4))<2020||Number(date.slice(0,4))>2100,'Choose a valid rehearsal date from 2020 to 2100.');
  failure(!/^(0[8-9]|1\d|2[0-2]):(00|30)$/.test(start)||![60,90,120,180].includes(durationMinutes)||minutes(start)+durationMinutes>1380,'Choose a start and duration between 08:00 and 23:00.');
  failure(!Number.isInteger(people)||people<1||people>8,'The studio supports groups of one to eight people.');
  failure(typeof stepFree!=='boolean','Confirm whether the group needs step-free access.');
  failure(reviewed!==true,'Check the request details before saving.');
}
function create(db,input) {
  validate(input);
  const existing=db.cases.find(c=>c.requestId===input.requestId);
  if(existing){
    const fields=['title','musician','message','date','start','durationMinutes','people','stepFree'];
    failure(fields.some(f=>existing[f]!==input[f]),'This save belongs to an earlier request. Open that request before creating another.',409,'request_reused');
    return view(db,existing);
  }
  failure(db.cases.length>=100,'This guest desk holds up to 100 requests. Export the cases you need before starting a fresh demonstration.');
  const createdAt=now();
  const c={id:uuid(),requestId:input.requestId||uuid(),revision:1,status:'REQUESTED',title:input.title.trim(),musician:input.musician.trim(),message:input.message.trim(),date:input.date,start:input.start,durationMinutes:input.durationMinutes,people:input.people,stepFree:input.stepFree,source:'manual',createdAt,updatedAt:createdAt,quote:null,approval:null,booking:null,billing:null,events:[]};
  event(c,'request_created','Guest coordinator reviewed the rehearsal request. Intake source: manual.');c.updatedAt=now();db.cases.unshift(c);db.started=true;return view(db,c);
}
function calculate(db) {
  return {total:db.cases.length,active:db.cases.filter(c=>!['CLOSED','CANCELLED'].includes(c.status)).length,awaitingApproval:db.cases.filter(c=>c.status==='QUOTED').length,booked:db.cases.filter(activeBooking).length,onHold:db.cases.filter(c=>c.status==='BILLING_HOLD').length,closed:db.cases.filter(c=>c.status==='CLOSED').length,approvedOre:db.cases.filter(c=>c.status==='CLOSED').reduce((a,c)=>a+c.booking.amountOre,0)};
}
class GuestAdapter {
  mode='guest';
  async session(){return {staff:'Guest coordinator',modelEnabled:false,mode:'guest'};}
  async workspace(){const db=load();return {cases:db.cases.map(c=>view(db,c)),metrics:calculate(db),rooms:catalog,mode:'guest',started:db.started,currency:'NOK'};}
  async getCase(id){const db=load();const c=db.cases.find(c=>c.id===id);failure(!c,'That rehearsal could not be found. Return to your request list.',404,'not_found');return view(db,c);}
  async createCase(input){return transaction(db=>create(db,input));}
  async startGuest(samples){
    return transaction(db=>{
      if(db.started)return;
      db.started=true;
      if(samples){
        const day=new Date();day.setDate(day.getDate()+3);const date=day.toLocaleDateString('en-CA');
        create(db,{title:'Northbound rehearsal',musician:'Northbound quartet',message:'We are 4 musicians. Could we rehearse at 10:00 for two hours? We need step-free access for our instruments.',date,start:'10:00',durationMinutes:120,people:4,stepFree:true,reviewed:true,requestId:uuid()});
        create(db,{title:'Afternoon songwriting',musician:'Maja & Jonas',message:'Two of us need a room at 13:00 for 90 minutes to work on new songs. Stairs are fine.',date,start:'13:00',durationMinutes:90,people:2,stepFree:false,reviewed:true,requestId:uuid()});
      }
    });
  }
  async action(id,input){
    let lost=false;
    const result=await transaction(db=>{
      const c=db.cases.find(c=>c.id===id);failure(!c,'That request is no longer available.',404,'not_found');
      if(input.type==='book'){
        const other=db.cases.find(o=>o.booking?.operationId===input.operationId);
        if(other){failure(other.id!==id||other.booking.quoteId!==input.quoteId,'This booking attempt belongs to another offer.',409,'operation_reused');return view(db,other,true);}
      }
      failure(c.revision!==input.revision,'This request changed in another tab. Review the latest version before continuing.',409,'stale_revision');
      const type=input.type;
      failure(['CANCELLED','CLOSED'].includes(c.status),'This case is closed. Its final record cannot be changed.',409,'closed');
      if(type==='quote'){
        failure(!!c.booking,'A room is already booked for this request.',409,'booked');
        const room=roomsFor(db,c).find(r=>r.id===input.roomId);
        failure(!room||!room.eligible||!room.available,'This room is unavailable or does not meet the group’s needs.',409,'room_unavailable');
        const revised=c.events.some(e=>e.type==='quote_created'||e.type==='quote_revised');
        c.quote={id:uuid(),roomId:room.id,roomName:room.name,amountOre:room.amountOre,date:c.date,start:c.start,durationMinutes:c.durationMinutes,createdAt:now()};c.approval=null;c.status='QUOTED';
        event(c,revised?'quote_revised':'quote_created','Offered '+room.name+' for NOK '+(room.amountOre/100)+'. Earlier approval, if any, no longer applies.');
      }else if(type==='approve'){
        failure(c.status!=='QUOTED'||c.quote?.id!==input.quoteId,'This offer has changed. Check its details before recording approval.',409,'quote_changed');
        failure(typeof input.acceptedBy!=='string'||input.acceptedBy.trim().length<2||input.acceptedBy.length>100,'Record the name of the person who accepted.');
        c.approval={quoteId:c.quote.id,recordedBy:'Guest coordinator',acceptedBy:input.acceptedBy.trim(),at:now()};c.status='APPROVED';event(c,'approval_recorded',input.acceptedBy.trim()+' accepted the current offer. Recorded by the coordinator.');
      }else if(type==='book'){
        failure(!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(input.operationId||''),'The booking attempt is missing its recovery reference.');
        failure(c.status!=='APPROVED'||c.approval?.quoteId!==input.quoteId||c.quote?.id!==input.quoteId,'The current offer must be approved before booking.',409,'approval_required');
        const room=roomsFor(db,c).find(r=>r.id===c.quote.roomId);failure(!room?.available,'Another band has taken this room. Select a replacement and record its approval.',409,'room_unavailable');
        let bookingId;do{bookingId='B-'+uuid().slice(0,8).toUpperCase();}while(db.cases.some(o=>o.booking?.id===bookingId));
        c.booking={id:bookingId,operationId:input.operationId,quoteId:c.quote.id,roomId:c.quote.roomId,roomName:c.quote.roomName,date:c.date,start:c.start,durationMinutes:c.durationMinutes,amountOre:c.quote.amountOre,at:now()};
        c.billing={registerOre:null,invoiceOre:null,approvedOre:c.quote.amountOre,invoiceId:'I-'+bookingId.slice(2),deltaOre:null,decision:'unreviewed'};c.status='BOOKED';
        event(c,'booking_committed',c.quote.roomName+' reserved at the approved price. Booking '+bookingId+'.');lost=Boolean(input.loseReply);
        if(lost)event(c,'reply_interrupted','Demonstration of a reply lost after commit. The reservation is saved and can be recovered.');
      }else if(type==='reconcile'){
        failure(!c.booking,'Book the accepted room before reviewing its invoice.',409,'booking_required');
        failure(![input.registerOre,input.invoiceOre].every(v=>Number.isSafeInteger(v)&&v>=0&&v<=99999999),'Enter valid nonnegative amounts with up to two decimal places.');
        c.billing.registerOre=input.registerOre;c.billing.invoiceOre=input.invoiceOre;c.billing.deltaOre=input.invoiceOre-c.booking.amountOre;
        c.billing.decision=input.registerOre===c.booking.amountOre&&input.invoiceOre===c.booking.amountOre?'matched':'hold';c.status=c.billing.decision==='matched'?'READY':'BILLING_HOLD';
        event(c,c.status==='READY'?'billing_matched':'billing_held',c.status==='READY'?'Both billing records match the approved booking price.':'Held the invoice. One or both billing records differ from the approved booking price.');
      }else if(type==='correct'){
        failure(!c.booking,'There is no booking to reconcile.',409,'booking_required');failure(c.status!=='BILLING_HOLD','Compare the billing records before applying a correction.',409,'no_billing_hold');c.billing.registerOre=c.billing.invoiceOre=c.billing.approvedOre=c.booking.amountOre;c.billing.deltaOre=0;c.billing.decision='matched';c.status='READY';event(c,'billing_corrected','Corrected both synthetic billing records to the approved price.');
      }else if(type==='close'){
        failure(c.status!=='READY'||c.billing?.decision!=='matched','The booking, register and invoice must agree before sign-off.',409,'invoice_hold');c.status='CLOSED';event(c,'case_closed','Coordinator signed off the matching booking and invoice.');
      }else if(type==='cancel'){
        failure(!!c.booking,'A booked rehearsal needs a separate cancellation process.',409,'booked');failure(typeof input.reason!=='string'||input.reason.trim().length<3,'Give a short reason for closing the request.');c.status='CANCELLED';c.approval=null;event(c,'request_cancelled',input.reason.trim());
      }else if(type==='simulate-conflict'){
        failure(!c.quote||c.booking,'A quoted, unbooked room is needed for this test.',409,'quote_required');db.conflicts.push({roomId:c.quote.roomId,date:c.date,start:c.start,durationMinutes:c.durationMinutes});event(c,'room_conflict','Another synthetic band took '+c.quote.roomName+'. A new room and fresh approval are required.');c.status='REQUESTED';c.approval=null;c.quote=null;
      }else{throw new WorkspaceError('This action is not available.');}
      c.revision++;c.updatedAt=now();return view(db,c);
    });
    if(lost)throw new WorkspaceError('The booking was saved, but its reply was deliberately interrupted. Recover or retry this same attempt.',503,'reply_lost');
    return result;
  }
  async exportCase(id){return this.getCase(id);}
  async signOut(){return;}
}
class ServerAdapter {
  mode='server';
  auth=null;
  async request(path,body){
    const response=await fetch('/api/'+path,{credentials:'same-origin',headers:body?{'Content-Type':'application/json','X-CSRF-TOKEN':this.auth?.csrf||''}:{Accept:'application/json'},...(body?{method:'POST',body:JSON.stringify(body)}:{})});
    if(response.status===401||response.status===403)throw new WorkspaceError('Your staff session ended. Sign in again to continue with the saved request.',401,'session_ended');
    let result;try{result=await response.json();}catch{throw new WorkspaceError('The server returned an incomplete response. Check the saved case before repeating a booking.',response.ok?503:(response.status||503),'incomplete');}
    if(!response.ok)throw new WorkspaceError(result.message||'The request could not be completed. Open the saved case and try again.',response.status,result.code||'server_error');
    return result;
  }
  async session(){this.auth=await this.request('session');return {...this.auth,mode:'server'};}
  workspace(){return this.request('workspace');}
  getCase(id){return this.request('workspace/cases/'+encodeURIComponent(id));}
  createCase(data){return this.request('workspace/cases',data);}
  action(id,data){return this.request('workspace/cases/'+encodeURIComponent(id)+'/actions',data);}
  exportCase(id){return this.request('workspace/cases/'+encodeURIComponent(id)+'/export');}
  draft(text){return this.request('draft',{text});}
  async signOut(){
    const form=document.createElement('form');form.action='/logout';form.method='post';
    const token=document.createElement('input');token.type='hidden';token.name='_csrf';token.value=this.auth.csrf;form.append(token);document.body.append(form);form.submit();
  }
}
export function makeAdapter(mode){return mode==='guest'?new GuestAdapter():new ServerAdapter();}
