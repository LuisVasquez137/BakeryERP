/**
 * Solo lectura: reconstruye la caja general como la arma la tesorería (TreasuryLedger.kt) y lista
 * cada renglón por día, más los retiros "en camino" y los turnos con faltante/sobrante, para
 * buscar de dónde sale una diferencia contra lo contado.
 * Uso (desde functions/): node tools/inspect-treasury-cash-ledger.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const r2 = (v) => Math.round((v || 0) * 100) / 100;
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ') : '-';
const SIGN = { SALE: 1, FUND_ADDITION: 1, OTHER_IN: 1, INCOME: 1, CORRECTION_IN: 1 };
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const accounts = (await c.collection('moneyAccounts').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const cash = accounts.find((a) => (a.kind || 'CASH') === 'CASH' && a.active !== false);
  const since = Math.min(...accounts.filter((a) => a.active !== false).map((a) => ms(a.openingDate)));
  const cashOpen = ms(cash.openingDate);
  console.log('Caja general', cash.id, 'apertura', cash.openingBalance, gt(cashOpen), '| tesorería cuenta desde', gt(since));
  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs;
  const owners = new Set(users.filter((u) => u.get('role') === 'OWNER').map((u) => u.id));
  console.log('Dueños:', users.filter((u) => owners.has(u.id)).map((u) => u.get('displayName') || u.get('email')).join(', '));
  const rows = [];
  const add = (date, amount, kind, label) => rows.push({ date, amount: r2(amount), kind, label });

  // Manuales
  const manual = (await c.collection('treasuryMovements').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const received = new Set(manual.filter((m) => m.type === 'DRAWER_PICKUP').map((m) => m.id.replace(/^retiro_/, '')));
  manual.filter((m) => m.accountId === cash.id).forEach((m) => add(ms(m.date), m.amount, 'MANUAL ' + m.type, `${m.description || ''} (${m.createdByUserName || ''}, anotado ${gt(ms(m.createdAt))})`));

  // Turnos
  const sessions = (await c.collection('cashSessions').get()).docs.map((d) => ({ id: d.id, ...d.data() }))
    .filter((s) => s.deleted !== true);
  const pending = []; const diffs = [];
  for (const s of sessions) {
    const closed = s.status === 'CLOSED';
    const date = closed ? (ms(s.closedAt) || ms(s.openedAt)) : Date.now();
    if (date < since) continue;
    const where = `${s.branchName} · ${s.registerName || ''}`;
    if (closed && Math.abs(s.difference || 0) > 0.009) diffs.push({ where, date, diff: r2(s.difference), expected: r2(s.expectedCash), counted: r2(s.countedCash), auto: !!s.autoClosed, by: s.closedByUserName });
    const w = s.closingWithdrawal || 0;
    if (closed && w > 0.009 && !s.closingBankDepositId) {
      if (owners.has(s.closedByUserId)) add(date, w, 'RETIRO CIERRE (dueño)', `${where} contó ${r2(s.countedCash)} esp ${r2(s.expectedCash)} dif ${r2(s.difference)} dejó ${r2(s.carriedOutCash)}`);
      else if (!received.has(s.id)) pending.push({ where, date, w: r2(w), by: s.closedByUserName || s.cashierName });
    }
    if ((s.totalMovementsIn || 0) > 0.009 || (s.totalMovementsOut || 0) > 0.009) {
      const movs = (await c.collection('cashSessions').doc(s.id).collection('movements').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
      const isAdj = (m) => (m.reason || '').startsWith('Eliminado:') || (m.reason || '').startsWith('Corrección:');
      for (const m of movs) {
        if (!['WITHDRAWAL', 'FUND_ADDITION'].includes(m.type) || isAdj(m)) continue;
        if (m.transferId || m.spotCheckId || m.sourceCreditMovementId || m.sourceDepositId || m.sourcePurchaseId || m.sourceBankDepositId) continue;
        const adj = movs.filter((a) => isAdj(a) && a.sourceMovementId === m.id);
        const net = -((m.type === 'FUND_ADDITION' ? 1 : -1) * m.amount + adj.reduce((t, a) => t + (['FUND_ADDITION', 'SALE'].includes(a.type) ? 1 : -1) * a.amount, 0));
        if (Math.abs(net) < 0.009 || ms(m.createdAt) < since) continue;
        if (net < 0) add(ms(m.createdAt), net, 'FONDO A GAVETA', `${where} ${m.reason || ''}`);
        else if (owners.has(m.createdByUserId)) add(ms(m.createdAt), net, 'RETIRO MEDIO TURNO (dueño)', `${where} ${m.reason || ''}`);
        else if (!received.has(m.id)) pending.push({ where, date: ms(m.createdAt), w: r2(net), by: m.createdByUserName, mid: true });
      }
    }
  }

  // Compras y abonos
  const purchases = (await c.collection('purchases').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const isCash = (id) => id === 'caja_general' || id === cash.id;
  for (const p of purchases) {
    if (p.paidFrom === 'CASH_DRAWER') continue;
    const pays = ms(p.lastPaymentAt) >= since ? (await c.collection('purchases').doc(p.id).collection('payments').get()).docs.map((d) => d.data()) : [];
    if (isCash(p.paidFromAccountId || '') && ms(p.date) >= since) {
      const upfront = (p.paidAmount || 0) - pays.reduce((t, x) => t + (x.amount || 0), 0);
      if (upfront > 0.009) add(ms(p.date), -upfront, 'COMPRA', `${p.supplierName || ''} total ${r2(p.total)} fecha ${gt(ms(p.date))} creada ${gt(ms(p.createdAt))}`);
    }
    pays.filter((x) => ms(x.date) >= since && isCash(x.accountId || '')).forEach((x) => add(ms(x.date), -x.amount, 'ABONO', `${p.supplierName || ''}`));
  }
  // Gastos
  const expenses = (await c.collection('expenses').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  expenses.filter((e) => !e.sourcePurchaseId && e.paidFrom === 'GENERAL' && isCash(e.paidFromAccountId || '')).forEach((e) => {
    const d = ms(e.paidAt) || ms(e.createdAt);
    if (d >= since) add(d, -e.amount, 'GASTO', `${e.name} periodo ${e.period}`);
  });
  // Planilla
  const emps = (await c.collection('employees').get()).docs;
  for (const e of emps) {
    (await e.ref.collection('payroll').get()).docs.map((d) => d.data())
      .filter((r) => r.status === 'PAID' && ms(r.paymentDate) >= since && r.totalNet > 0 && isCash(r.paidFromAccountId || ''))
      .forEach((r) => add(ms(r.paymentDate), -r.totalNet, 'PLANILLA', e.get('name') || e.get('fullName') || e.id));
  }

  rows.sort((a, z) => a.date - z.date);
  let bal = cash.openingBalance;
  const byKind = {};
  for (const r of rows) {
    if (r.date < cashOpen) { console.log('  (antes de apertura, NO cuenta)', gt(r.date), r.kind, r.amount, r.label); continue; }
    bal += r.amount; byKind[r.kind] = r2((byKind[r.kind] || 0) + r.amount);
    console.log(gt(r.date), r.kind.padEnd(28), String(r.amount).padStart(10), String(r2(bal)).padStart(11), r.label);
  }
  console.log('\nSaldo caja general según sistema:', r2(bal));
  console.log('Por tipo:', byKind);
  console.log('\n== En camino (no suman a la caja general hasta "Recibí"):');
  pending.sort((a, z) => a.date - z.date).forEach((p) => console.log(' ', gt(p.date), p.where, p.w, p.by, p.mid ? '(medio turno)' : ''));
  console.log('  total en camino', r2(pending.reduce((t, p) => t + p.w, 0)));
  console.log('\n== Turnos con faltante/sobrante desde apertura:');
  diffs.sort((a, z) => a.date - z.date).forEach((d) => console.log(' ', gt(d.date), d.where, 'dif', d.diff, 'esp', d.expected, 'contó', d.counted, d.auto ? 'AUTOCERRADA' : '', d.by));
  console.log('  suma diferencias', r2(diffs.reduce((t, d) => t + d.diff, 0)));
})();
