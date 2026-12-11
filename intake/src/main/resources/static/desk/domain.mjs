// Single synthetic rehearsal. Callers own identity, optimistic writes and the clock.
// Only reviewed, bounded fields enter the journal. The inbox text stays on device.
const rooms = [
  {room: 'Birch', places: 4, stepFree: true, ore: 33000},
  {room: 'Cedar', places: 8, stepFree: true, ore: 54000}
];
const starts = ['10:00', '13:00'];
const intakeKeys = ['schema', 'people', 'stepFree', 'start', 'source'];

export function validateIntake(input) {
  if (!input || typeof input !== 'object' || Array.isArray(input) ||
      Object.keys(input).length !== intakeKeys.length ||
      !intakeKeys.every(k => Object.hasOwn(input, k)) ||
      input.schema !== 'timbre.intake.v1' || !['manual', 'spring-ai'].includes(input.source))
    throw Error('Use a Timbre intake v1 file with only the five reviewed fields.');
  const {schema, people, stepFree, start, source} = input;
  if (!Number.isInteger(people) || people < 1 || people > 8)
    throw Error('Confirm a group of 1 to 8 musicians.');
  if (typeof stepFree !== 'boolean') throw Error('Confirm the access requirement.');
  if (!starts.includes(start)) throw Error('Choose 10:00 or 13:00.');
  return {schema, people, stepFree, start, source};
}

// A conservative bilingual rules baseline. Never infer "no access needs" from silence.
// Even a complete draft requires the coordinator to submit the reviewed fields.
export function parseNote(text) {
  if (typeof text !== 'string' || text.length > 1500)
    throw Error('Use a synthetic note of up to 1,500 characters.');
  const note = text.normalize('NFKC').toLowerCase().replace(/[‐‑–—]/gu, '-').replace(/\s+/gu, ' ');
  // A request can contain a complete set of fields and still be a cancellation.
  if (/(?:^|[^\p{L}])(?:cancel\p{L}*|refund\p{L}*|polic(?:y|ies)|avbestill\p{L}*|regler|refusjon\p{L}*)(?!\p{L})/u.test(note))
    return {people:null,start:null,stepFree:null,review:['This may concern an existing booking or policy. Confirm intent with staff.']};
  const words = new Map([
    ['one',1],['two',2],['three',3],['four',4],['five',5],['six',6],['seven',7],['eight',8],
    ['en',1],['én',1],['to',2],['tre',3],['fire',4],['fem',5],['seks',6],['sju',7],['syv',7],['åtte',8]
  ]);
  const number = '(\\d+|' + Array.from(words.keys()).join('|') + ')';
  const expressions = [
    new RegExp('(?<![\\p{L}\\d])' + number + ' (?:people|persons?|musicians?|players?|guests?|of us|personer|musikere|gjester|stykker|stk)(?!\\p{L})','gu'),
    new RegExp("\\b(?:we are|we're|we’re|party of|group of|band of|for|vi er|gruppe på|vi blir) " + number + '(?![\\p{L}\\d]|[:.]\\d)','gu')
  ];
  const counts = new Set(expressions.flatMap(re => [...note.matchAll(re)].map(m => words.get(m[1]) ?? Number(m[1]))));
  const times = new Set([...note.matchAll(/(?<!\d)(\d{1,2})[:.](\d{2})(?!\d)/g)].map(m => m[1]+':'+m[2]));
  const yes = /step[ -]?free|wheelchair|no stairs|trinnfri|rullestol|uten trapper/;
  const no = /stairs (?:are )?(?:fine|ok|okay)|no access needs|trapper (?:er )?(?:ok|greit)|ingen (?:spesielle )?tilretteleggingsbehov/;
  const noNeed = /(?:no need for|(?:do not|don't|don’t) need|ikke behov for|trenger ikke) (?:step[ -]?free|trinnfri\w*|wheelchair|rullestol)(?: access)?|step[ -]?free(?: access)? (?:is )?not (?:required|needed)|no step[ -]?free(?: access)? (?:required|needed)/g;
  const rest = note.replace(noNeed, '');
  const positive = yes.test(rest);
  const negative = no.test(rest) || rest !== note;
  const [count] = counts;
  const [time] = times;
  const uncertain = /\b(?:maybe|possibly|about|or|eller|kanskje|rundt|ca|usikker|unsure|not|ikke|pm|uncertain|approximately|around|cirka)\b/.test(rest) || /(?:\dpm\b|\bno (?:step[ -]?free|wheelchair))/.test(rest) ||
    /\d\s*[-–/]\s*\d/.test(rest);
  const people = !uncertain && counts.size === 1 && count >= 1 && count <= 8 ? count : null;
  const start = !uncertain && times.size === 1 && starts.includes(time) ? time : null;
  const stepFree = !uncertain && positive !== negative ? positive : null;
  const review = [];
  if (people === null) review.push('Confirm group size.');
  if (start === null) review.push('Confirm the start time.');
  if (stepFree === null) review.push('Confirm step-free access.');
  return {people, start, stepFree, review};
}

export function blank() {
  return {stage:'intake', history:[], id:null, intake:null, quote:null, approved:null,
    conflict:false, booking:null, invoice:null};
}

function offer(request, conflict) {
  const available = rooms.find(r => r.places >= request.people && (!request.stepFree || r.stepFree)
    && !(conflict && r.room === 'Birch'));
  if (!available) throw Error('No suitable room available. Ask for another time.');
  return {room:available.room, start:request.start, ore:available.ore, version:conflict ? 2 : 1};
}
function terms(q) {
  return q.room + ' at ' + q.start + ' · NOK ' + (q.ore / 100).toFixed(2);
}
function assertTerms(s) {
  const expected = offer(s.intake, s.conflict);
  for (const key of ['room','start','ore','version']) {
    if (expected[key] !== s.approved?.[key] || expected[key] !== s.quote?.[key])
      throw Error('Customer approval does not match the current offer.');
  }
  if (s.booking && (s.booking.id !== 'B-'+s.id || s.booking.room !== expected.room ||
      s.booking.start !== expected.start || s.booking.ore !== expected.ore))
    throw Error('Booking differs from the approved terms.');
}
function matches(s, invoice) {
  return invoice.id === 'I-'+s.id && invoice.recordedOre === s.approved.ore && invoice.ore === s.approved.ore;
}

// Server-generated id is assigned once. A retry of this case and quote version
// returns its original commitment even if a later stage has already been reached.
export function transition(s, action, {now, id} = {}) {
  if (typeof now !== 'string' || !/^\d{4}-\d{2}-\d{2}T/.test(now) || !Number.isFinite(Date.parse(now)))
    throw Error('A timestamp is required.');
  const advance = (stage, changes, ...entries) => ({...s, ...changes, stage,
    history:[...s.history, ...entries.map(label => ({at:now, label}))]});
  const is = (...stages) => stages.includes(s.stage);
  const type = action?.type;
  if (type === 'intake' && is('intake')) {
    if (typeof id !== 'string' || !/^[A-F0-9]{8}$/.test(id)) throw Error('Invalid case ID.');
    const intake = validateIntake(action.intake);
    const quote = offer(intake, false);
    const channel = intake.source === 'spring-ai' ? 'Imported draft marked Spring AI' : 'Manual intake';
    const access = intake.stepFree ? 'step-free required' : 'stairs acceptable';
    return advance('quote', {id, intake, quote},
      channel + ' · staff confirmed ' + intake.people + ' at ' + intake.start + ' · ' + access,
      'Offered ' + terms(quote));
  }
  if (type === 'cancel' && is('quote','approved'))
    return advance('cancelled', {approved:null}, 'Staff cancelled before booking.');
  if (type === 'decline' && is('quote'))
    return advance('declined', {}, 'Simulated customer declined ' + terms(s.quote));
  if (type === 'approve' && is('quote')) {
    if (action.version !== s.quote.version) throw Error('Review the latest offer first.');
    const approved = {...s.quote};
    assertTerms({...s, approved});
    return advance('approved', {approved}, 'Simulated customer accepted ' + terms(approved));
  }
  if (type === 'conflict' && is('approved') && s.quote.room === 'Birch') {
    const quote = offer(s.intake, true);
    return advance('quote', {quote, approved:null, conflict:true},
      'Another group took Birch. Previous approval expired.', 'Offered ' + terms(quote));
  }
  if (type === 'book' && (is('approved') || s.booking)) {
    assertTerms(s);
    if (action.version !== s.approved.version) throw Error('Review the latest offer first.');
    if (action.lost !== undefined && typeof action.lost !== 'boolean') throw Error('Invalid confirmation option.');
    if (s.booking) return s;
    const {room,start,ore} = s.approved;
    const booking = {id:'B-'+s.id,room,start,ore};
    return advance(action.lost ? 'recover' : 'booked', {booking},
      booking.id + ' reserved · ' + terms(booking),
      action.lost ? 'Simulated interruption after calendar commit.' : 'Confirmation received.');
  }
  if (type === 'recover' && is('recover')) {
    assertTerms(s);
    return advance('booked', {}, 'Recovered the original confirmation · ' + s.booking.id);
  }
  if (type === 'invoice' && is('booked')) {
    assertTerms(s);
    if (!['exact','penny','stale'].includes(action.mode)) throw Error('Unknown invoice mode.');
    const recordedOre = action.mode === 'stale' ? rooms.find(r => r.room !== s.booking.room).ore : s.booking.ore;
    const invoice = {id:'I-'+s.id, recordedOre, ore:recordedOre + Number(action.mode === 'penny')};
    const ok = matches(s, invoice);
    return advance(ok ? 'matched' : 'exception', {invoice},
      invoice.id + ' · register NOK ' + (recordedOre/100).toFixed(2) + ' · invoice NOK ' + (invoice.ore/100).toFixed(2),
      ok ? 'Register and invoice match the approved quote.' : 'Held for review. Amounts differ from the approved quote.');
  }
  if (type === 'correct' && is('exception')) {
    assertTerms(s);
    const invoice = {...s.invoice, recordedOre:s.approved.ore, ore:s.approved.ore};
    if (!matches(s, invoice)) throw Error('Invoice belongs to a different case.');
    return advance('matched', {invoice}, 'Staff reconciled ' + invoice.id + ' against ' + terms(s.approved));
  }
  if (type === 'close' && is('matched')) {
    assertTerms(s);
    if (!matches(s, s.invoice)) throw Error('Billing is unresolved.');
    return advance('closed', {}, 'Staff signed off ' + s.invoice.id + ' · ' + terms(s.approved));
  }
  throw Error('That action is unavailable at this stage.');
}

export function handoff(s) {
  if (!['matched','exception','closed'].includes(s.stage) || !s.booking || !s.invoice)
    throw Error('Review the invoice first.');
  assertTerms(s);
  return {schema:'timbre.handoff.v1', bookingId:s.booking.id, room:s.booking.room, start:s.booking.start,
    approvedOre:s.approved.ore, recordedOre:s.invoice.recordedOre, invoiceOre:s.invoice.ore, invoiceId:s.invoice.id};
}
