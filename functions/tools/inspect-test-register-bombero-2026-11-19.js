/**
 * Solo lectura: la "caja prueba" de Bombero (19 nov 2026), sus turnos, ventas y todo lo que
 * esas ventas escribieron. Uso (desde functions/): node tools/inspect-test-register-bombero-2026-11-19.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const base = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const ms = (v) => (v == null ? 0 : typeof v === 'number' ? v : v.toMillis ? v.toMillis() : Number(v) || 0);
const iso = (v) => (ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '—');

(async () => {
  const regs = (await base.collection('cashRegisters').get()).docs.map((d) => ({ id: d.id, ...d.data() }))
    .filter((r) => /prueba/i.test(r.name || ''));
  console.log('Cajas con "prueba":');
  regs.forEach((r) => console.log(`  ${r.id} "${r.name}" suc=${r.branchName} (${r.branchId}) active=${r.active} deleted=${r.deleted} creada=${iso(r.createdAt)}`));
  for (const r of regs) {
    const sessions = (await base.collection('cashSessions').where('registerId', '==', r.id).get()).docs.map((d) => ({ id: d.id, ...d.data() }));
    console.log(`\nTurnos de ${r.name}: ${sessions.length}`);
    for (const s of sessions) {
      console.log(`  ${s.id} ${s.status} cajero=${s.cashierName} abre=${iso(s.openedAt)} cierra=${iso(s.closedAt)} apertura=${s.openingBalance} dailyClose=${s.dailyCloseId || ''}`);
      const totals = Object.fromEntries(Object.entries(s).filter(([k, v]) => typeof v === 'number' && /total|sales|cash|card|count/i.test(k)));
      console.log('    totales:', JSON.stringify(totals));
      const sales = (await base.collection('sales').where('sessionId', '==', s.id).get()).docs;
      for (const sd of sales) {
        const sale = sd.data();
        console.log(`  VENTA ${sd.id} ${iso(sale.createdAt)} total=${sale.total} método=${sale.paymentMethod} estado=${sale.status} factura=${sale.invoiceStatus || '-'} promo? credito=${sale.creditAccountId || '-'} anticipo=${sale.depositId || '-'}`);
        const lines = (await sd.ref.collection('lines').get()).docs.map((d) => d.data());
        lines.forEach((l) => console.log(`     línea ${l.quantity} x ${l.productName} prod=${l.productId} stockProd=${l.stockProductId || ''} desc=${l.stockDeducted} promo=${l.promotionId || ''} insumo=${l.linkedIngredientId || ''}`));
        const moves = (await base.collection('finishedMovements').where('referenceId', '==', sd.id).get()).docs;
        moves.forEach((m) => console.log(`     kardex ${m.id} ${m.data().type} ${m.data().quantity} ${m.data().productName}`));
        const dtes = (await base.collection('dtes').where('saleId', '==', sd.id).get()).docs;
        if (dtes.length) console.log(`     DTEs: ${dtes.map((d) => d.id + ' ' + d.data().estado).join(', ')}`);
        const credit = (await base.collection('creditMovements').where('saleId', '==', sd.id).get()).docs;
        if (credit.length) console.log(`     créditos: ${credit.length}`);
        const notif = (await base.collection('notifications').where('targetId', '==', sd.id).get()).docs;
        if (notif.length) console.log(`     avisos: ${notif.length}`);
      }
      for (const col of ['heldCarts', 'cashAuditEvents', 'cashTransfers', 'spotCashChecks', 'bankDeposits', 'counterRemovals', 'treasuryMovements', 'breadCounts', 'customerDeposits']) {
        const docs = (await base.collection(col).where('sessionId', '==', s.id).get()).docs;
        if (docs.length) console.log(`    ${col}: ${docs.length} → ${docs.map((d) => d.id).join(', ')}`);
      }
    }
    const byReg = {};
    for (const col of ['cashAuditEvents', 'cashTransfers', 'treasuryMovements']) {
      const docs = (await base.collection(col).where('registerId', '==', r.id).get()).docs;
      if (docs.length) byReg[col] = docs.map((d) => d.id);
    }
    console.log('  por registerId:', JSON.stringify(byReg));
  }
})().catch((e) => { console.error(e); process.exit(1); });
