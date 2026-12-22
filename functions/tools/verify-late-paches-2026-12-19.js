// Solo lectura: comprueba que lote = suma de pedidos y que cada nota = su pedido.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', LOT = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-19';
(async () => {
  const ref = db.doc(`${C}/productionLots/${LOT}`), lot = (await ref.get()).data(), sum = {};
  const notes = (await db.collection(`${C}/dispatchNotes`).where('lotId', '==', LOT).get()).docs;
  console.log(lot.status, 'pedidos', lot.sourceOrderIds.length, 'notas', notes.length);
  for (const id of lot.sourceOrderIds) {
    const o = db.doc(`${C}/productionOrders/${id}`), ol = (await o.collection('lines').get()).docs.map(d => d.data());
    ol.forEach(l => sum[l.productName] = (sum[l.productName] || 0) + l.requestedQuantity);
    const ns = notes.filter(n => n.data().sourceOrderId === id), nl = ns.length === 1 ? (await ns[0].ref.collection('lines').get()).docs.map(d => d.data()) : [];
    const same = ol.length === nl.length && ol.every(l => nl.some(x => x.productId === l.productId && x.requestedQuantity === l.requestedQuantity));
    console.log(' ', ns.map(n => n.data().destinationBranchName + ' ' + n.data().status).join(), ol.reduce((s, l) => s + l.requestedQuantity, 0), same ? 'nota=pedido' : 'DIFERENTE');
  }
  (await ref.collection('lines').get()).docs.map(d => d.data()).forEach(l => console.log(' ', l.productName, 'plan', l.plannedQuantity, 'prod', l.producedQuantity, 'pedidos', sum[l.productName]));
})();
