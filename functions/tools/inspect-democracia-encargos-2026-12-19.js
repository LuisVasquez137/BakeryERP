// Solo lectura: encargos de paches de Democracia vs pedido, lote y nota del 19 dic 2026.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', LOT = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-19';
const ms = v => v && v.toMillis ? v.toMillis() : v;
const f = v => ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
(async () => {
  const lot = (await db.doc(`${C}/productionLots/${LOT}`).get()).data();
  console.log('LOTE', lot.status, 'creado', f(lot.createdAt), 'inicio', f(lot.startedAt), 'act', f(lot.updatedAt));
  (await db.collection(`${C}/productionLots/${LOT}/lines`).get()).docs.forEach(d => console.log('  LL', d.id, JSON.stringify(d.data())));
  const os = (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get()).docs.filter(d => ms(d.data().requestedDate) > Date.now() - 4 * 864e5);
  for (const o of os) { const x = o.data();
    console.log('PEDIDO', o.id, x.sellingBranchName, x.customerName || '', x.status, 'ent', f(x.requestedDate), 'creado', f(x.createdAt), 'act', f(x.updatedAt), x.createdByUserName, 'enLote', lot.sourceOrderIds.includes(o.id));
    (await o.ref.collection('lines').get()).docs.forEach(l => { const y = l.data(); console.log('   ', y.productName, y.requestedQuantity, 'encargo', y.depositUnits, l.updateTime.toDate().toLocaleString('es-GT', { timeZone: 'America/Guatemala' })); }); }
  for (const n of (await db.collection(`${C}/dispatchNotes`).where('lotId', '==', LOT).get()).docs) { const x = n.data();
    console.log('NOTA', n.id, x.destinationBranchName, x.status, 'creada', f(x.createdAt), 'act', f(x.updatedAt), x.sourceOrderId);
    (await n.ref.collection('lines').get()).docs.forEach(l => { const y = l.data(); console.log('   ', y.productName, 'ped', y.requestedQuantity, 'emp', y.packedQuantity, f(y.lineCheckedAt)); }); }
  for (const d of (await db.collection(`${C}/customerDeposits`).get()).docs) { const x = d.data(), s = JSON.stringify(x);
    if (/amal|ache|avide|rroz/.test(s) && ms(x.createdAt) > Date.now() - 12 * 864e5) console.log('ANT', f(x.createdAt), 'act', f(x.updatedAt), s); }
})();
