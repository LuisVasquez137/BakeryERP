// Solo lectura: existencias actuales de paches por sucursal, notas, anticipos de hoy y relleno de cada pache.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', LOT = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-19';
const ms = v => v && v.toMillis ? v.toMillis() : v;
const f = v => ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
(async () => {
  console.log('AHORA', f(Date.now()));
  const br = {}; (await db.collection(`${C}/branches`).get()).docs.forEach(d => br[d.id] = d.data().name);
  const ps = (await db.collection(`${C}/products`).where('productionArea', '==', 'PACHERIA').get()).docs;
  for (const d of ps) {
    const x = d.data(), deco = Object.fromEntries(Object.entries(x).filter(([k]) => /deco/i.test(k)));
    console.log('\nPROD', x.name, 'Q' + x.salePrice, JSON.stringify(deco));
    for (const s of (await db.collection(`${C}/finishedStocks`).where('productId', '==', d.id).get()).docs) { const y = s.data(); const b = y.branchId || s.id.split('_')[0]; const q = y.currentStock ?? y.quantity ?? y.stock; console.log('  STOCK', br[b] || b, q, q === undefined ? JSON.stringify(y) : '', 'act', f(y.updatedAt)); }
    const mv = (await db.collection(`${C}/finishedMovements`).where('productId', '==', d.id).get()).docs.map(m => m.data()).filter(m => ms(m.createdAt ?? m.date ?? m.timestamp) > Date.parse('2026-12-19T06:00:00Z'));
    mv.forEach(m => console.log('  MOV', br[m.branchId] || m.branchId, m.type, m.quantity, m.reason || m.notes || '', f(m.createdAt ?? m.date ?? m.timestamp)));
  }
  for (const n of (await db.collection(`${C}/dispatchNotes`).where('lotId', '==', LOT).get()).docs) console.log('NOTA', n.data().destinationBranchName, n.data().status, 'act', f(n.data().updatedAt));
  for (const d of (await db.collection(`${C}/customerDeposits`).where('deliveryAt', '>=', Date.parse('2026-12-19T06:00:00Z')).where('deliveryAt', '<', Date.parse('2026-12-20T06:00:00Z')).get()).docs) { const x = d.data(); console.log('ANT', x.folio, x.pickupBranchName || x.branchName, x.status, f(x.deliveryAt), 'aplicado', f(x.lastAppliedAt), '|', x.description); }
})();
