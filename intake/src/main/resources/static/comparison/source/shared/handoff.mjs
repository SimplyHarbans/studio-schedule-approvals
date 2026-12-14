import { reconcile } from './invoice.mjs';
import { nok } from './money.mjs';

const legacyKeys = ['schema', 'bookingId', 'room', 'start', 'approvedOre', 'recordedOre', 'invoiceOre', 'invoiceId'];
const currentKeys = [...legacyKeys, 'date', 'durationMinutes'];
const hourlyOre = {Alder:12000, Birch:16500, Cedar:27000};
const prefix = '#handoff=';
const amount = value => Number.isSafeInteger(value) && value >= 0 && value <= 99999999;
const minutes = value => Number(value.slice(0,2)) * 60 + Number(value.slice(3));
const validDate = value => typeof value === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(value)
  && Number.isFinite(Date.parse(value + 'T12:00:00Z'))
  && new Date(value + 'T12:00:00Z').toISOString().slice(0,10) === value;

function validate(raw) {
  const current = raw?.schema === 'timbre.handoff.v2';
  const keys = current ? currentKeys : legacyKeys;
  const financeValid = (current && raw.recordedOre === null && raw.invoiceOre === null)
    || (amount(raw?.recordedOre) && amount(raw?.invoiceOre));
  const timingValid = current
    ? validDate(raw.date) && [60,90,120,180].includes(raw.durationMinutes)
      && typeof raw.start === 'string' && /^(0[8-9]|1\d|2[0-2]):(00|30)$/.test(raw.start)
      && minutes(raw.start) + raw.durationMinutes <= 1380
      && Object.hasOwn(hourlyOre, raw.room)
      && raw.approvedOre === hourlyOre[raw.room] * raw.durationMinutes / 60
    : ['10:00', '13:00'].includes(raw?.start) && ['Birch', 'Cedar'].includes(raw?.room)
      && raw.approvedOre === (raw.room === 'Birch' ? 33000 : 54000);
  if ((!current && raw?.schema !== 'timbre.handoff.v1') || !raw ||
      Object.keys(raw).length !== keys.length || !keys.every(key => Object.hasOwn(raw, key)) ||
      typeof raw.bookingId !== 'string' || !/^B-[0-9A-F]{8}$/.test(raw.bookingId) ||
      raw.invoiceId !== 'I-' + raw.bookingId.slice(2) || !timingValid || !financeValid) {
    throw Error('Invalid synthetic handoff.');
  }
  return raw;
}

export function handoffSchedule(input) {
  const item = validate(input);
  return {
    date: item.schema === 'timbre.handoff.v2'
      ? new Date(item.date + 'T12:00:00Z').toLocaleDateString('en-GB', {timeZone:'UTC', weekday:'short', day:'numeric', month:'long', year:'numeric'})
      : 'Not included in this legacy snapshot',
    duration: (item.durationMinutes || 120) + ' minutes',
    start: item.start,
  };
}

// Hash values never enter server requests. Links, downloaded files and fields
// are unsigned, so even a matching comparison grants no authority to invoice.
function toBase64url(bytes) {
  return btoa(bytes).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

export function encodeHandoff(record) {
  // The schema permits only ASCII and integer amounts.
  return prefix + toBase64url(JSON.stringify(validate(record)));
}

export function readHandoff(hash, expected = false) {
  if (!expected && ['', '#workspace', '#invoice-panel'].includes(hash)) {
    return { record: null, error: false };
  }
  try {
    if (!hash.startsWith(prefix) || hash.length > 1024) throw Error();
    const token = hash.slice(prefix.length);
    if (!/^[a-zA-Z0-9_-]+$/.test(token)) throw Error();
    const bytes = atob(token.replaceAll('-', '+').replaceAll('_', '/'));
    const text = new TextDecoder('utf-8', {fatal:true}).decode(Uint8Array.from(bytes, c => c.charCodeAt(0)));
    const record = validate(JSON.parse(text));
    // Allow formatted JSON while rejecting duplicate keys and noncanonical
    // base64url. No valid string in this schema contains whitespace.
    if (text.replace(/[ \r\n\t]/g, '') !== JSON.stringify(record) ||
        toBase64url(bytes) !== token) throw Error();
    return { record, error:false };
  } catch {
    return { record:null, error:true };
  }
}

export function compareHandoff(input) {
  const item = validate(input);
  if (item.recordedOre === null && item.invoiceOre === null) {
    return {reviewed:false, matched:false, rowsAgree:false, reason:'No finance amounts have been reviewed for this reservation. Compare them in the studio workspace first.', difference:'Not reviewed', matchedOre:0};
  }
  // Adapt one register row and one invoice to the same pairwise checker as
  // the original export. There is no customer identity in this projection.
  const common = {booking_id:item.bookingId, currency:'NOK', customer_id:'SYNTHETIC'};
  const pair = reconcile({
    schema:'timbre.pilot.v1', events:[],
    bookings:[{...common, request_id:item.bookingId, room:item.room, slot:item.start,
      amount_minor:item.recordedOre}],
    invoices:[{...common, invoice_id:item.invoiceId, amount_minor:item.invoiceOre}]
  });
  const rowsAgree = pair.status === 'matched';
  const matched = rowsAgree && item.invoiceOre === item.approvedOre;
  const delta = item.invoiceOre - item.approvedOre;
  const reason = matched ? 'The register and invoice both match the approved quote.'
    : rowsAgree ? 'Both rows agree, but they differ from the approved quote.'
    : 'The register and invoice disagree. Check both against the approved quote.';
  return {
    reviewed:true, matched, rowsAgree, reason,
    difference: delta === 0 ? 'Invoice equals quote' : nok(Math.abs(delta)) + (delta < 0 ? ' below quote' : ' above quote'),
    matchedOre: matched ? pair.matched_minor : 0,
  };
}

