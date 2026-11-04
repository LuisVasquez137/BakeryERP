/**
 * Solo lectura: qué parte de la merma de los conteos es real.
 *  A. Conteos aplicados dos veces (mismo conteo + mismo pan + mismo tipo repetido).
 *  B. Merma "que volvió": el conteo dio el pan por perdido y después se vendió igual (el saldo
 *     baja de cero antes del siguiente conteo de la sucursal) → pan que no se contó.
 *  C. Conteos que no están CLOSED pero sí escribieron movimientos.
 *  D. Merma por persona que contó.
 * Uso (desde functions/): node tools/inspect-merma-sources.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ') : '-';
const q = (n) => 'Q' + (Math.round(n * 100) / 100).toFixed(2);

(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const moves = (await c.collection('finishedMovements').get()).docs.map((d) => ({ id: d.id, ...d.data(), t: ms(d.get('createdAt')) }));
  const counts = Object.fromEntries((await c.collection('breadCounts').get()).docs.map((d) => [d.id, { id: d.id, ...d.data(), closed: ms(d.get('closedAt')) }]));
  const countMoves = moves.filter((m) => counts[m.referenceId] || /Conteo /.test(m.reason || ''));
  const cost = (m) => -(m.quantity || 0) * (m.unitPriceAtMovement || 0);

  // A
  console.log('== A. Conteos aplicados más de una vez');
  const g = {};
  countMoves.forEach((m) => { (g[[m.referenceId, m.productId, m.type].join('|')] ||= []).push(m); });
  let dupVal = 0; const dupCounts = {};
  Object.values(g).filter((l) => l.length > 1).forEach((l) => {
    l.slice(1).forEach((m) => { if (m.type === 'MERMA') dupVal += cost(m); (dupCounts[m.referenceId] ||= new Set()).add(m.type); });
  });
  Object.keys(dupCounts).forEach((id) => {
    const ct = counts[id] || {};
    const ts = [...new Set(countMoves.filter((m) => m.referenceId === id).map((m) => m.t))].sort();
    console.log(` ${ct.branchName} ${ct.countDate} (${id}) estado ${ct.status} · escrituras a las ${ts.map(gt).join(', ')}`);
  });
  console.log(' Merma duplicada:', q(dupVal));

  // C
  console.log('\n== C. Conteos con movimientos pero sin CLOSED');
  [...new Set(countMoves.map((m) => m.referenceId))].filter((id) => counts[id] && counts[id].status !== 'CLOSED')
    .forEach((id) => console.log(' ', counts[id].branchName, counts[id].countDate, id, counts[id].status));

  // B
  console.log('\n== B. Merma que después se vendió (pan no contado)');
  const byKey = {};
  moves.forEach((m) => { (byKey[m.branchId + '|' + m.productId] ||= []).push(m); });
  let backVal = 0; const backByBranch = {}; const rows = [];
  const closesByBranch = {};
  Object.values(counts).filter((x) => x.closed).forEach((x) => (closesByBranch[x.branchId] ||= []).push(x.closed));
  Object.entries(byKey).forEach(([k, l]) => {
    l.sort((a, b) => a.t - b.t);
    let bal = 0;
    const bals = l.map((m) => (bal += m.quantity || 0));
    l.forEach((m, i) => {
      if (m.type !== 'MERMA' || !counts[m.referenceId]) return;
      const next = (closesByBranch[m.branchId] || []).filter((t) => t > m.t + 1000).sort((a, b) => a - b)[0] || Infinity;
      let minBal = Infinity;
      for (let j = i + 1; j < l.length && l[j].t < next; j++) minBal = Math.min(minBal, bals[j]);
      if (minBal < 0) {
        const back = Math.min(-m.quantity, -minBal);
        const v = back * (m.unitPriceAtMovement || 0);
        backVal += v; backByBranch[m.branchName] = (backByBranch[m.branchName] || 0) + v;
        rows.push(`${m.branchName} · ${m.productName}: merma ${-m.quantity} el ${gt(m.t)}, luego bajó a ${minBal} → ${back} sí existían (${q(v)}) · contó ${m.createdByUserName}`);
      }
    });
  });
  rows.sort().forEach((r) => console.log(' ', r));
  console.log(' Por sucursal:', Object.entries(backByBranch).map(([b, v]) => `${b} ${q(v)}`).join(' · '));
  console.log(' Total merma que volvió:', q(backVal));

  // D
  console.log('\n== D. Merma de conteo por mes, sucursal y razón');
  const agg = {};
  countMoves.filter((m) => m.type === 'MERMA').forEach((m) => {
    const mon = gt(m.t).slice(0, 7); const r = (m.reason || '').split('·')[1]?.trim() || '?';
    const k = `${mon} ${m.branchName} · ${r}`; agg[k] = (agg[k] || 0) + cost(m);
  });
  Object.entries(agg).sort().forEach(([k, v]) => console.log(' ', k.padEnd(40), q(v)));
  const tot = {}; moves.filter((m) => m.t >= Date.parse('2026-11-01T06:00:00Z')).forEach((m) => { tot[m.type] = (tot[m.type] || 0) + cost(m); });
  console.log('\n== Noviembre: valor a costo por tipo de salida', JSON.stringify(Object.fromEntries(Object.entries(tot).map(([k, v]) => [k, Math.round(v)]))));
})();
