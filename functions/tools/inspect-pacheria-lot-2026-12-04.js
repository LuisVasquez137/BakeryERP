// Solo lectura: lotes de paches recientes, sus pedidos y notas.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const fmt = (ms) => ms ? new Date(ms).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
(async () => {
  const lots = (await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get()).docs
    .filter(d => (d.data().createdAt || 0) > Date.now() - 4 * 86400000);
  for (const d of lots) {
    const x = d.data();
    console.log('LOTE', d.id, x.status, 'creado', fmt(x.createdAt), 'por', x.createdByUserName, 'entrega', fmt(x.productionDate), 'stockDeducted=', x.stockDeducted, 'startedAt', fmt(x.startedAt));
    const lines = await d.ref.collection('lines').get();
    console.log('  lineas', lines.size);
    for (const oid of x.sourceOrderIds || []) {
      const o = await db.doc(`${C}/productionOrders/${oid}`).get();
      console.log('  pedido', oid, o.exists ? o.data().status : 'NO EXISTE', o.exists ? (o.data().customerName || o.data().sellingBranchName || '') : '');
    }
    const notes = await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', d.id).get();
    notes.docs.forEach(n => console.log('  nota', n.id, n.data().status, n.data().destinationBranchName));
  }
  const day = new Date(); 
  const orders = (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get()).docs
    .filter(o => (o.data().requestedDate || 0) > Date.now() - 2 * 86400000);
  console.log('\nPedidos de paches con fecha reciente/futura:');
  orders.forEach(o => console.log(' ', o.id, o.data().status, 'para', fmt(o.data().requestedDate), 'act', fmt(o.data().updatedAt)));
})();
