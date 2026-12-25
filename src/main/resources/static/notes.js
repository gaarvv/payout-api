// The five things that can go wrong. Each is shown as a banknote, and each runs against the real API.

const SOURCE = 'https://github.com/gaarvv/payout-api/blob/main/src/main/java/io/github/gaarvv/payouts/';

export const NOTES = [
  {
    id: 'repeat',
    name: 'Sent 100 times',
    amount: 20000, balance: 100000, requests: 100, sameKey: true, destination: 'asha@bank',
    shape: { petals: 8, depth: 0.2, inner: 24, fine: 0.05 },
    headline: '100 requests. One payout.',
    story: 'Someone hammers the button, or an app keeps retrying. Your browser will send the same ₹200 payout 100 times, all at once.',
    button: 'Send it 100 times',
    rule: {
      title: 'One ID, one row',
      text: 'Every request carries an ID chosen by the sender. The database allows each ID once per account, so the first insert wins and the rest get that payout back.',
      code: 'INSERT INTO payouts (id, account_id, idempotency_key, …)\nVALUES (…)\n<mark>ON CONFLICT (account_id, idempotency_key) DO NOTHING</mark>\nRETURNING *',
      link: SOURCE + 'payout/PayoutRepository.java',
    },
  },
  {
    id: 'race',
    name: 'Racing for the balance',
    amount: 10000, balance: 30000, requests: 20, sameKey: false, destination: 'asha@bank',
    shape: { petals: 5, depth: 0.24, inner: 35, fine: 0.035 },
    headline: '20 payouts. Money for three.',
    story: 'The account holds ₹300. Twenty different payouts of ₹100 arrive together, and each one can see there is enough money.',
    button: 'Start the race',
    rule: {
      title: 'Check and take in one step',
      text: 'If checking the balance and taking the money were two steps, another payout could slip in between them. Here they are a single statement.',
      code: 'UPDATE accounts\nSET balance_paise = balance_paise - :amount\nWHERE id = :id\n  <mark>AND balance_paise >= :amount</mark>\nRETURNING balance_paise',
      link: SOURCE + 'account/AccountRepository.java',
    },
  },
  {
    id: 'lost',
    name: 'The reply gets lost',
    amount: 5000, balance: 100000, requests: 1, destination: 'lost-reply@bank',
    shape: { petals: 12, depth: 0.17, inner: 36, fine: 0.06 },
    headline: 'The bank pays, then goes silent.',
    story: 'The ₹50 has left the bank, but the reply never arrives. Give up and the records are wrong. Try again and it might be paid twice.',
    button: 'Lose the reply',
    rule: {
      title: 'Ask again with the same name',
      text: 'Every retry uses the payout’s own ID as its reference. The bank recognises it and answers “already paid” instead of paying again.',
      code: '// A retry can never look like a new transfer.\nbank.send(<mark>payout.id()</mark>,\n          payout.destination(),\n          payout.amountPaise());',
      link: SOURCE + 'payout/PayoutWorker.java',
    },
  },
  {
    id: 'refused',
    name: 'The bank says no',
    amount: 200000, balance: 500000, requests: 1, destination: 'refuse@bank',
    shape: { petals: 6, depth: 0.12, inner: 18, fine: 0.13 },
    headline: 'Refused, and refunded once.',
    story: 'The ₹2,000 has already been set aside when the bank turns the payout down. It has to go back to the account, and only once.',
    button: 'Get refused',
    rule: {
      title: 'Only the first answer counts',
      text: 'A payout can be finished once. If a second worker brings the same bad news, it changes no rows, so there is no second refund.',
      code: 'UPDATE payouts\nSET status = :status\nWHERE id = :id\n  <mark>AND status = \'PROCESSING\'</mark>',
      link: SOURCE + 'payout/PayoutSettlement.java',
    },
  },
  {
    id: 'down',
    name: 'The bank is down',
    amount: 50000, balance: 100000, requests: 1, destination: 'down@bank',
    shape: { petals: 16, depth: 0.1, inner: 48, fine: 0.09 },
    headline: 'No answer is not a no.',
    story: 'The bank never replies, so nobody knows whether the ₹500 moved. Refunding it now could pay it out twice. This one takes a little longer.',
    button: 'Call a dead bank',
    rule: {
      title: 'When in doubt, don’t guess',
      text: 'Each retry waits twice as long as the last. If there is still no answer, the money stays set aside and a person takes over.',
      code: 'catch (RuntimeException e) {\n    // The money may or may not have moved.\n    <mark>settlement.unclear(payout);</mark>\n    return;\n}',
      link: SOURCE + 'payout/PayoutWorker.java',
    },
  },
];
