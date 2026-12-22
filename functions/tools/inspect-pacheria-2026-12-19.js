// Solo lectura: lote de paches del sáb 19 dic 2026, pedidos, notas, y últimos pedidos de los clientes.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const fmt = (v) => { const ms = v && v.toMillis ? v.toMillis() : v; return ms ? new Date(ms).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-'; };
const ms = (v) => v && v.toMillis ? v.toMillis() : (v || 0);
(async () => {
  console.log('ahora', fmt(Date.now()));
  const lots = (await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get()).docs
    .filter(d => ms(d.data().productionDate) > Date.now() - 3 * 86400000);
  for (const d of lots) {
    console.log('\nLOTE', d.id, JSON.stringify(d.data()), 'creado', fmt(d.data().createdAt), 'inicio', fmt(d.data().startedAt), 'entrega', fmt(d.data().productionDate));
    for (const l of (await d.ref.collection('lines').get()).docs) console.log('  linea', l.id, JSON.stringify(l.data()));
    for (const n of (await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', d.id).get()).docs) {
      console.log('  NOTA', n.id, JSON.stringify(n.data()));
      for (const l of (await n.ref.collection('lines').get()).docs) console.log('     ', l.id, JSON.stringify(l.data()));
    }
  }
  const orders = (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get()).docs;
  console.log('\nPEDIDOS');
  for (const o of orders) {
    const x = o.data(); const rec = ms(x.requestedDate) > Date.now() - 2 * 86400000; const cust = o.id.startsWith('pache_c_');
    if (!rec && !cust) continue;
    const lines = (await o.ref.collection('lines').get()).docs.map(l => l.data());
    console.log(o.id, fmt(x.requestedDate), x.status, x.customerName || x.sellingBranchName, '|', lines.map(l => `${l.productName}:${l.quantity ?? l.requestedQuantity ?? JSON.stringify(l)}`).join(', '));
    if (rec) console.log('   HDR', JSON.stringify(x));
  }
  for (const c of (await db.collection(`${C}/externalCustomers`).where('ordersPaches', '==', true).get()).docs) console.log('CLIENTE', c.id, JSON.stringify(c.data()));
})();
