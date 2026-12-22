// Solo lectura: notas del lote del 19 dic, nota de cliente del 17 (plantilla), lista de mayoreo y productos de paches.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const P = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-';
(async () => {
  const lot = (await db.doc(`${C}/productionLots/${P}19`).get()).data();
  console.log('LOTE', lot.status, 'act', lot.updatedAt, lot.sourceOrderIds.length, 'stockDeducted', lot.stockDeducted);
  for (const n of (await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', P + '19').get()).docs) {
    const x = n.data(); console.log('NOTA19', n.id, x.status, x.destinationBranchName, x.packedUnits, x.lineCount);
  }
  for (const day of ['17', '12']) {
    const ns = (await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', P + day).get()).docs.filter(n => (n.data().sourceOrderId || '').startsWith('pache_c_'));
    for (const n of ns) {
      console.log('PLANTILLA', day, n.id, JSON.stringify(n.data()));
      (await n.ref.collection('lines').get()).docs.forEach(l => console.log('   ', l.id, JSON.stringify(l.data())));
    }
  }
  const o = db.doc(`${C}/productionOrders/pache_c_7JLNxER0JbqNZVQ27B7l_2026-12-17`);
  (await o.collection('lines').get()).docs.forEach(l => console.log('OL', l.id, JSON.stringify(l.data())));
  console.log('LISTA', JSON.stringify((await db.doc(`${C}/priceLists/LUYb7X1of6UTZTzKdlhM`).get()).data()));
  (await db.collection(`${C}/products`).where('productionArea', '==', 'PACHERIA').get()).docs.forEach(d => { const x = d.data(); console.log('PROD', d.id, x.name, x.price ?? x.basePrice, x.active); });
  for (const d of (await db.collection(`${C}/productPrices`).where('priceListId', '==', 'LUYb7X1of6UTZTzKdlhM').get()).docs) console.log('PRECIO', d.id, JSON.stringify(d.data()));
  for (const id of ['pache_c_7JLNxER0JbqNZVQ27B7l_2026-12-19', 'pache_c_ulIVxGcza4sEpkWxNUoR_2026-12-19']) console.log(id, (await db.doc(`${C}/productionOrders/${id}`).get()).exists);
})();
