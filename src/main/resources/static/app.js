import { NOTES } from './notes.js';
import { Rosette } from './rosette.js';

const $ = id => document.getElementById(id);
const rosette = new Rosette($('rosette'));
const FINAL = ['PAID', 'FAILED', 'NEEDS_REVIEW'];
let note = NOTES[0];
let startedAt = 0;

const rupees = paise => '₹' + (paise / 100).toLocaleString('en-IN');
const wait = ms => new Promise(done => setTimeout(done, ms));
const plural = (n, word) => `${n} ${word}${n === 1 ? '' : 's'}`;

// --- Talking to the API ---

async function call(method, path, body, key) {
  const response = await fetch(path, {
    method,
    headers: { 'Content-Type': 'application/json', ...(key && { 'Idempotency-Key': key }) },
    body: body && JSON.stringify(body),
  });
  return { status: response.status, body: await response.json() };
}

async function must(...request) {
  const { status, body } = await call(...request);
  if (status >= 400) throw new Error(body.detail || `The server answered ${status}`);
  return body;
}

// randomUUID only exists on https and localhost, so this also works when the page is opened over plain http.
const newKey = () => Array.from(crypto.getRandomValues(new Uint8Array(16)), b => b.toString(16).padStart(2, '0')).join('');

// --- Running a failure ---

async function run() {
  setBusy(true);
  clearRecord();
  rosette.tween('fray', 0, 300);
  rosette.setAll(note.requests > 1 ? 'waiting' : 'idle');
  $('state').textContent = 'Opening an account';
  if (matchMedia('(max-width: 820px)').matches) $('rosette').scrollIntoView({ block: 'center', behavior: 'smooth' });
  try {
    const account = await must('POST', '/accounts', { ownerName: 'Demo' });
    await must('POST', `/accounts/${account.id}/deposits`, { amountPaise: note.balance }, newKey());
    startedAt = performance.now();
    log(`Account opened with ${rupees(note.balance)}`);
    const payouts = await sendRequests(account.id);
    await showLedger(account.id);
    await follow(account.id, payouts);
  } catch (error) {
    $('state').textContent = 'Stopped';
    say(error instanceof TypeError
      ? 'The server can’t be reached. It may be waking up, so try again in a minute.'
      : `${error.message}. Try again.`);
  }
  setBusy(false);
}

/** Really sends every request at once, and returns the payouts they created. */
async function sendRequests(accountId) {
  const total = note.requests;
  const sharedKey = newKey();
  const created = new Map();
  const tally = { 201: 0, 200: 0, 409: 0, other: 0 };
  let answered = 0;
  $('state').textContent = total > 1 ? `0 of ${total} answered` : 'Requested';

  await Promise.all(Array.from({ length: total }, async (_, i) => {
    let status = 'other';
    try {
      const reply = await call('POST', `/accounts/${accountId}/payouts`,
        { amountPaise: note.amount, destination: note.destination }, note.sameKey ? sharedKey : newKey());
      if (reply.status in tally) status = reply.status;
      if (reply.status === 201 || reply.status === 200) created.set(reply.body.id, reply.body);
    } catch { /* counted below as a request that got no answer */ }
    tally[status]++;
    answered++;
    if (total > 1) {
      rosette.mark(i, total, { 201: 'created', 200: 'repeated' }[status] || 'rejected');
      $('state').textContent = `${answered} of ${total} answered`;
    }
  }));

  if (total === 1 && !created.size) throw new Error('The payout wasn’t accepted');
  if (total > 1) {
    const parts = [`${plural(tally[201], 'request')} created a payout`];
    if (tally[200]) parts.push(`${tally[200]} got the same payout back`);
    if (tally[409]) parts.push(`${tally[409]} ${tally[409] === 1 ? 'was' : 'were'} turned away: not enough money`);
    if (tally.other) parts.push(`${tally.other} got no usable answer`);
    log(parts.join(', '));
    say(`${plural(created.size, 'payout')} from ${total} requests.`);
  }
  log(`${rupees(note.amount * created.size)} set aside from the balance`);
  return [...created.keys()];
}

/** Watches the payouts until each one is finished. */
async function follow(accountId, ids) {
  const giveUpAt = performance.now() + 120_000;
  let triesSeen = 0;
  $('state').textContent = 'Waiting for the bank';
  while (true) {
    const payouts = await Promise.all(ids.map(id => must('GET', `/payouts/${id}`)));
    const single = note.requests === 1 && payouts[0];
    if (single) {
      // Every try but the last one got no clear answer. A payout waiting to be retried had none at all.
      const unanswered = single.attempts - (['PENDING', 'NEEDS_REVIEW'].includes(single.status) ? 0 : 1);
      for (; triesSeen < unanswered; triesSeen++) {
        log(`Try ${triesSeen + 1}: no answer from the bank`);
        rosette.tween('fray', Math.min(1, 0.45 + triesSeen * 0.2), 700);
        $('state').textContent = 'No answer yet';
      }
    }
    if (payouts.every(p => FINAL.includes(p.status))) return finish(accountId, payouts);
    if (performance.now() > giveUpAt) throw new Error('This is taking longer than expected');
    await wait(500);
  }
}

async function finish(accountId, payouts) {
  const { status, attempts } = payouts[0];
  const ledger = await showLedger(accountId);
  const balance = rupees(ledger.at(-1).balanceAfterPaise);
  const amount = rupees(note.amount);

  if (note.id === 'race') {
    log(`${plural(payouts.length, 'payout')} paid. Balance ${balance}`);
    $('state').textContent = `Paid to ${payouts.length} of ${note.requests}`;
    say(`${payouts.length} were paid and the rest were turned away. The balance is ${balance} and never went below zero.`);
  } else if (status === 'PAID') {
    if (attempts > 1) log(`Try ${attempts}: the bank says it already paid this one`);
    log(`${amount} paid, once`);
    rosette.tween('fray', 0, 900);
    if (note.requests === 1) rosette.mark(0, 100, 'created');
    $('state').textContent = 'Paid once';
    say(note.requests > 1
      ? `${note.requests} requests, and ${amount} left the account once.`
      : `Asked ${attempts} times, paid once. ${amount} left the account and the balance is ${balance}.`);
  } else if (status === 'FAILED') {
    log(`The bank refused. ${amount} went back to the balance`);
    $('state').textContent = 'Refunded once';
    say(`The bank said no, so the ${amount} went back. The balance is ${balance} again.`);
  } else {
    log('Left for a person to check. No refund, no more tries');
    rosette.setAll('repeated');
    $('state').textContent = 'Needs a person';
    say(`No answer after ${attempts} tries. The ${amount} stays set aside until someone checks with the bank.`);
  }
}

// --- Showing it ---

function log(text) {
  $('no-events').hidden = true;
  const item = document.createElement('li');
  const time = document.createElement('time');
  time.textContent = `${((performance.now() - startedAt) / 1000).toFixed(1)}s`;
  item.append(time, text);
  $('events').append(item);
}

function say(text) { $('result').textContent = text; }

async function showLedger(accountId) {
  const entries = await must('GET', `/accounts/${accountId}/ledger`);
  const names = { DEPOSIT: 'Deposit', PAYOUT: 'Payout', REFUND: 'Refund' };
  for (const entry of entries.slice($('ledger').rows.length)) {
    const money = rupees(Math.abs(entry.amountPaise));
    const row = $('ledger').insertRow();
    for (const text of [names[entry.type], entry.amountPaise < 0 ? money : '', entry.amountPaise > 0 ? money : '',
      rupees(entry.balanceAfterPaise)]) row.insertCell().textContent = text;
  }
  const link = document.createElement('a');
  link.href = `/accounts/${accountId}/ledger`;
  link.textContent = 'Open the raw ledger';
  $('ledger-note').replaceChildren('This comes straight from the API. ', link);
  return entries;
}

function clearRecord() {
  $('events').replaceChildren();
  $('ledger').replaceChildren();
  $('no-events').hidden = false;
  $('ledger-note').textContent = 'Every change to the balance gets a line. Nothing is ever edited or removed.';
  say('');
}

function setBusy(busy) {
  $('run').disabled = busy;
  $('notes').disabled = busy;
  $('run').textContent = busy ? 'Running' : note.button;
}

function show(next) {
  note = next;
  document.documentElement.dataset.note = note.id;
  $('headline').textContent = note.headline;
  $('story').textContent = note.story;
  $('run').textContent = note.button;
  $('amount').textContent = rupees(note.amount);
  $('state').textContent = 'Not sent yet';
  $('rule-title').textContent = note.rule.title;
  $('rule-text').textContent = note.rule.text;
  $('rule-code').innerHTML = note.rule.code; // written by hand in notes.js, never from a visitor or the API
  $('rule-link').href = note.rule.link;
  clearRecord();
}

for (const option of NOTES) {
  const label = document.createElement('label');
  label.className = 'note';
  label.dataset.note = option.id;
  const input = Object.assign(document.createElement('input'), { type: 'radio', name: 'note', value: option.id, checked: option === note });
  const face = document.createElement('span');
  face.append(Object.assign(document.createElement('b'), { textContent: rupees(option.amount) }),
    Object.assign(document.createElement('i'), { textContent: option.name }));
  const seal = document.createElement('canvas');
  face.append(seal);
  label.append(input, face);
  input.addEventListener('change', () => { show(option); rosette.become(option.shape); });
  $('notes').append(label);
  new Rosette(seal, 24).print(option.shape);
}

$('run').addEventListener('click', run);
show(note);
rosette.weave(note.shape);
