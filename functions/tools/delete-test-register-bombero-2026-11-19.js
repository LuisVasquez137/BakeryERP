/**
 * Borra la "caja prueba" de Bombero (19 nov 2026) con su turno y sus 2 ventas de prueba, y
 * devuelve lo que esas ventas sacaron: existencias (+1 Sheca con queso, +3 Torta de leche, por
 * incremento porque la sucursal está vendiendo) y el resumen del día (salesDaily), restando el
 * mismo aporte que sumó el cobro (misma fórmula que `contributionOf`/`SalesDaily.minus`).
 *
 * Simula por defecto. `--apply` respalda en tools/backup_caja_prueba_bombero_*.json y escribe
 * todo en UN WriteBatch. Uso (desde functions/): node tools/delete-test-register-bombero-2026-11-19.js [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const base = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');

const REGISTER_ID = 'bXfcV2T3fKYZZImkxtnT';
const SESSION_ID = '2WQBnri89mMTeCMbwbPN';
const SALE_IDS = ['Cq18AMCQ8bfBjdvoAbTd', 'ZZFv4e60O4pKrhXZuIHC'];

const ms = (v) => (v == null ? 0 : typeof v === 'number' ? v : v.toMillis ? v.toMillis() : Number(v) || 0);
const gtParts = (t) => {
  const f = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'America/Guatemala', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', hourCycle: 'h23'
  });
  const p = Object.fromEntries(f.formatToParts(new Date(t)).map((x) => [x.type, x.value]));
  return { date: `${p.year}-${p.month}-${p.day}`, hour: String(Number(p.hour)) };
};

(async () => {
  const backup = {};
  const batch = db.batch();
  const ops = [];

  const reg = await base.collection('cashRegisters').doc(REGISTER_ID).get();
  const ses = await base.collection('cashSessions').doc(SESSION_ID).get();
  if (!reg.exists || !ses.exists) throw new Error('No está la caja o el turno: ¿ya se borró?');
  if (!/prueba/i.test(reg.data().name) || ses.data().registerId !== REGISTER_ID) throw new Error('La caja/turno no es la de prueba');
  const otherSessions = (await base.collection('cashSessions').where('registerId', '==', REGISTER_ID).get())
    .docs.filter((d) => d.id !== SESSION_ID);
  if (otherSessions.length) throw new Error(`La caja tiene otros turnos: ${otherSessions.map((d) => d.id)}`);
  const sessionSales = (await base.collection('sales').where('sessionId', '==', SESSION_ID).get()).docs.map((d) => d.id).sort();
  if (JSON.stringify(sessionSales) !== JSON.stringify([...SALE_IDS].sort())) throw new Error(`El turno tiene otras ventas: ${sessionSales}`);
  const terminals = (await base.collection('posTerminals').get()).docs.filter((d) => JSON.stringify(d.data()).includes(REGISTER_ID));
  if (terminals.length) throw new Error(`Terminales POS apuntan a la caja: ${terminals.map((d) => d.id)}`);
  for (const c of ['heldCarts', 'cashTransfers', 'spotCashChecks', 'bankDeposits', 'counterRemovals', 'treasuryMovements', 'customerDeposits']) {
    const n = (await base.collection(c).where('sessionId', '==', SESSION_ID).get()).size;
    if (n) throw new Error(`El turno tiene ${n} en ${c}: revisar a mano`);
  }

  backup.register = { id: reg.id, ...reg.data() };
  backup.session = { id: ses.id, ...ses.data() };
  backup.sales = [];

  const stockDelta = {};
  const daily = {};
  const add = (docId, field, v) => {
    daily[docId] = daily[docId] || {};
    daily[docId][field] = (daily[docId][field] || 0) + v;
  };
  const touched = {};

  for (const id of SALE_IDS) {
    const ref = base.collection('sales').doc(id);
    const sale = (await ref.get()).data();
    const lines = (await ref.collection('lines').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
    const moves = (await base.collection('finishedMovements').where('referenceId', '==', id).get()).docs;
    for (const c of ['dtes', 'creditMovements', 'notifications']) {
      const f = c === 'notifications' ? 'targetId' : 'saleId';
      const n = (await base.collection(c).where(f, '==', id).get()).size;
      if (n) throw new Error(`La venta ${id} tiene ${n} en ${c}: revisar a mano`);
    }
    if (sale.status !== 'COMPLETED' || sale.invoiceStatus || sale.depositId || sale.creditAccountId) {
      throw new Error(`Venta ${id} con factura/anticipo/crédito o anulada`);
    }
    if (lines.some((l) => l.promotionId || l.linkedIngredientId || l.stockProductId)) {
      throw new Error(`Venta ${id} con oferta/insumo/presentación`);
    }
    backup.sales.push({ id, sale, lines, movements: moves.map((m) => ({ id: m.id, ...m.data() })) });

    // Existencias: lo que bajó cada línea con stock.
    for (const l of lines.filter((x) => x.stockDeducted && x.productId)) {
      const k = `${sale.branchId}_${l.productId}`;
      stockDelta[k] = (stockDelta[k] || 0) + Number(l.quantity);
    }

    // Resumen del día: el aporte de contributionOf, con signo contrario.
    const { date, hour } = gtParts(ms(sale.createdAt));
    const dId = `${sale.branchId}_${date}`;
    const cashier = sale.cashierEmployeeId || sale.cashierId || sale.externalUserId;
    const channel = sale.salesChannel || 'BAKERY';
    const units = lines.filter((l) => !l.packagingItemId && !l.cardSurcharge).reduce((a, l) => a + Number(l.quantity), 0);
    const bd = sale.paymentBreakdown || {};
    const parts = Object.keys(bd).length > 1 && Math.abs(Object.values(bd).reduce((a, b) => a + b, 0) - sale.total) < 0.01
      ? bd : { [sale.paymentMethod]: sale.total };
    add(dId, 'revenue', -sale.total);
    add(dId, 'transactionCount', -1);
    add(dId, 'unitsSold', -units);
    for (const [m, v] of Object.entries(parts)) {
      add(dId, `paymentTotal.${m}`, -v);
      add(dId, `paymentCount.${m}`, -1);
    }
    add(dId, `cashierTotal.${cashier}`, -sale.total);
    add(dId, `cashierCount.${cashier}`, -1);
    add(dId, `hourTotal.${hour}`, -sale.total);
    add(dId, `channelRevenue.${channel}`, -sale.total);
    add(dId, `channelCount.${channel}`, -1);
    add(dId, `channelUnits.${channel}`, -units);
    touched[dId] = touched[dId] || { products: new Set(), cashiers: new Set() };
    touched[dId].cashiers.add(cashier);
    for (const l of lines) {
      const key = l.productId
        || (l.quickGroupId && `grp_${l.quickGroupId}`)
        || (l.packagingItemId && `pkg_${l.packagingItemId}`)
        || (l.cardSurcharge && 'srg_card');
      if (!key) continue;
      add(dId, `productQty.${key}`, -Number(l.quantity));
      add(dId, `productRevenue.${key}`, -Number(l.subtotal));
      touched[dId].products.add(key);
    }

    lines.forEach((l) => batch.delete(ref.collection('lines').doc(l.id)));
    moves.forEach((m) => batch.delete(m.ref));
    batch.delete(ref);
    ops.push(`borrar venta ${id} (Q${sale.total}, ${lines.length} líneas, ${moves.length} Kardex)`);
  }

  backup.stocks = [];
  for (const [k, q] of Object.entries(stockDelta)) {
    const s = await base.collection('finishedStocks').doc(k).get();
    backup.stocks.push({ id: k, ...s.data() });
    batch.update(s.ref, { currentStock: FieldValue.increment(q), updatedAt: Date.now() });
    ops.push(`existencia ${s.data().productName}: ${s.data().currentStock} → ${s.data().currentStock + q} (+${q})`);
  }

  backup.salesDaily = [];
  for (const [dId, deltas] of Object.entries(daily)) {
    const snap = await base.collection('salesDaily').doc(dId).get();
    const cur = snap.data();
    backup.salesDaily.push({ id: dId, ...cur });
    const get = (f) => f.split('.').reduce((o, k) => (o || {})[k], cur) || 0;
    const update = { updatedAt: Date.now() };
    for (const [f, v] of Object.entries(deltas)) {
      const after = Math.round((get(f) + v) * 100) / 100;
      // Lo que queda en cero porque solo lo trajeron estas ventas se quita: no queda un
      // cajero "Fernando: Q0" ni un "Recargo tarjeta: 0" en el reporte de hoy.
      update[f] = f.includes('.') && Math.abs(after) < 0.005 ? FieldValue.delete() : FieldValue.increment(v);
      ops.push(`salesDaily ${f}: ${get(f)} → ${after}`);
    }
    for (const key of touched[dId].products) {
      if (Math.abs(get(`productQty.${key}`) + (deltas[`productQty.${key}`] || 0)) < 0.005) {
        update[`productName.${key}`] = FieldValue.delete();
      }
    }
    for (const c of touched[dId].cashiers) {
      if (Math.abs(get(`cashierCount.${c}`) + (deltas[`cashierCount.${c}`] || 0)) < 0.005) {
        update[`cashierName.${c}`] = FieldValue.delete();
      }
    }
    batch.update(snap.ref, update);
  }

  const audits = (await base.collection('cashAuditEvents').where('sessionId', '==', SESSION_ID).get()).docs;
  backup.audits = audits.map((d) => ({ id: d.id, ...d.data() }));
  audits.forEach((d) => batch.delete(d.ref));
  ops.push(`borrar ${audits.length} eventos de bitácora del turno`);
  batch.delete(ses.ref);
  ops.push(`borrar turno ${SESSION_ID}`);
  batch.delete(reg.ref);
  ops.push(`borrar caja "${reg.data().name}" ${REGISTER_ID}`);

  console.log(APPLY ? 'APLICANDO:' : 'SIMULACIÓN (nada se escribe; usar --apply):');
  ops.forEach((o) => console.log('  ' + o));
  if (!APPLY) return;
  const file = path.join(__dirname, `backup_caja_prueba_bombero_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log('respaldo:', file);
  await batch.commit();
  console.log('Listo.');
})().catch((e) => {
  console.error('ERROR:', e.message);
  process.exit(1);
});
