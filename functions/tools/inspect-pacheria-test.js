// Solo lectura: qué dejó la prueba de paches de un día (pedidos, lote, notas, movimientos).
// Uso: cd functions && node tools/inspect-pacheria-test.js 2026-11-07
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const day = process.argv[2];

(async () => {
  const orders = await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get();
  const mine = orders.docs.filter(d => d.id.endsWith('_' + day));
  for (const o of mine) {
    const lines = await o.ref.collection('lines').get();
    console.log('pedido', o.id, o.data().status, o.data().sellingBranchName,
      lines.docs.map(l => `${l.data().productName}=${l.data().requestedQuantity}`).join(', '));
  }
  const lots = await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get();
  for (const l of lots.docs.filter(d => d.id.endsWith('_' + day))) {
    const x = l.data();
    const lines = await l.ref.collection('lines').get();
    console.log('lote', l.id, x.status, 'stockDeducted=', x.stockDeducted,
      lines.docs.map(d => `${d.data().productName} plan=${d.data().plannedQuantity} hecho=${d.data().producedQuantity}`).join(', '));
    const notes = (await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', x.producingBranchId).get())
      .docs.filter(n => JSON.stringify(n.data()).includes(l.id));
    notes.forEach(n => console.log('  nota', n.id, n.data().status, n.data().destinationBranchName));
    // Movimientos que citan el lote (terminado y de insumos).
    const fm = (await db.collection(`${C}/finishedMovements`).where('branchId', '==', x.producingBranchId).get())
      .docs.filter(m => JSON.stringify(m.data()).includes(l.id));
    fm.forEach(m => console.log('  terminado', m.id, m.data().type, m.data().productName, m.data().quantity));
    const ings = await db.collection(`${C}/ingredients`).get();
    let n = 0;
    for (const ing of ings.docs) {
      const mv = (await ing.ref.collection('movements').get()).docs.filter(m => JSON.stringify(m.data()).includes(l.id));
      mv.forEach(m => { n++; console.log('  insumo', ing.data().name, m.data().type, m.data().quantity, m.data().branchId); });
    }
    console.log('  movimientos de insumo:', n);
  }
})();
