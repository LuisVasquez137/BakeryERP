/**
 * Solo lectura: anticipos de clientes y abonos a crédito cobrados con tarjeta o transferencia
 * desde --since, con la caja donde se recibieron. Antes del 27 nov 2026 no sumaban al cuadre de
 * vouchers (totalCardReceipts/totalTransferReceipts) ni a tesorería.
 * Uso (desde functions/): node tools/inspect-noncash-deposits.js [--since=2026-10-26T06:00:00Z]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (n) => { const a = process.argv.find((x) => x.startsWith(`--${n}=`)); return a ? a.slice(n.length + 3) : null; };
const COMPANY = arg('company') || 'tiO54slG1n9sk6k2ePCD';
const SINCE = Date.parse(arg('since') || '2026-10-26T06:00:00Z');
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const r2 = (v) => Math.round((v || 0) * 100) / 100;
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const rows = [];
  for (const m of ['CARD', 'TRANSFER']) {
    (await c.collection('customerDeposits').where('method', '==', m).get()).docs
      .filter((d) => ms(d.get('receivedAt')) >= SINCE)
      .forEach((d) => rows.push({ kind: 'anticipo', id: d.id, folio: d.get('folio'), method: m, amount: d.get('amount'),
        at: ms(d.get('receivedAt')), sessionId: d.get('sessionId'), where: `${d.get('branchName')} · ${d.get('registerName')}`, who: d.get('customerName') }));
  }
  const credit = await c.collection('creditMovements').where('type', '==', 'PAYMENT').get().catch(() => null);
  (credit ? credit.docs : []).filter((d) => ['CARD', 'TRANSFER'].includes(d.get('method')) && ms(d.get('createdAt')) >= SINCE)
    .forEach((d) => rows.push({ kind: 'abono', id: d.id, folio: '', method: d.get('method'), amount: -(d.get('amount') || 0),
      at: ms(d.get('createdAt')), sessionId: d.get('sessionId'), where: `${d.get('branchName')} · ${d.get('registerName')}`, who: d.get('accountName') }));
  rows.sort((a, z) => a.at - z.at);
  for (const r of rows) {
    const s = r.sessionId ? await c.collection('cashSessions').doc(r.sessionId).get() : null;
    console.log(`${new Date(r.at).toISOString()} ${r.kind} ${r.folio} ${r.method} Q${r2(r.amount)} ${r.who} | ${r.where} | turno ${r.sessionId} ${s && s.exists ? s.get('status') : '?'} vouchers contados=${s && s.exists ? s.get('countedCardVouchers') : '-'} esperados=${s && s.exists ? s.get('expectedCardVouchers') : '-'}`);
  }
  console.log(`\n${rows.length} cobros; total Q${r2(rows.reduce((a, r) => a + r.amount, 0))}`);
})().catch((e) => { console.error(e); process.exit(1); });
