// 18 dic 2026: La Esperanza pidió 5 papa/pollo, no 7. Baja 2 en pedido, nota y lote. Correr dos veces no resta doble.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', PP = '32a85669901b10f8c7d588ad04720c24';
const LOT = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-19', ORDER = 'pache_c_7JLNxER0JbqNZVQ27B7l_2026-12-19';
db.runTransaction(async (t) => {
  const lotRef = db.doc(`${C}/productionLots/${LOT}`), orderRef = db.doc(`${C}/productionOrders/${ORDER}`);
  const lot = (await t.get(lotRef)).data();
  const ol = await t.get(orderRef.collection('lines').doc(PP));
  const ll = (await t.get(lotRef.collection('lines').where('productId', '==', PP))).docs;
  const ns = (await t.get(db.collection(`${C}/dispatchNotes`).where('lotId', '==', LOT))).docs.filter(n => n.data().sourceOrderId === ORDER);
  if (ns.length !== 1 || ll.length !== 1) throw new Error('nota o línea inesperada');
  const nl = (await t.get(ns[0].ref.collection('lines'))).docs, n = nl.find(d => d.data().productId === PP), L = ll[0].data();
  console.log('antes', lot.status, 'pedido', ol.data().requestedQuantity, 'nota', ns[0].data().status, n.data().requestedQuantity, n.data().packedQuantity, n.data().lineCheckedAt, 'lote', L.plannedQuantity, L.producedQuantity, L.producedCountConfirmed);
  if (lot.status !== 'IN_PROGRESS' || ns[0].data().status !== 'DRAFT' || n.data().lineCheckedAt || L.producedCountConfirmed) throw new Error('ya avanzó');
  if (ol.data().requestedQuantity !== 7 || n.data().requestedQuantity !== 7 || n.data().packedQuantity !== 7 || L.plannedQuantity !== 78 || L.producedQuantity !== 78) throw new Error('cantidades distintas a las esperadas');
  const now = Date.now();
  t.update(ol.ref, { requestedQuantity: 5 }); t.update(orderRef, { updatedAt: now });
  t.update(n.ref, { requestedQuantity: 5, packedQuantity: 5 });
  t.update(ns[0].ref, { plannedUnits: nl.reduce((s, d) => s + d.data().requestedQuantity, 0) - 2, updatedAt: now });
  t.update(ll[0].ref, { plannedQuantity: 76, producedQuantity: 76 }); t.update(lotRef, { updatedAt: now });
}).then(() => console.log('Aplicado')).catch(e => { console.error('ABORTADO:', e.message); process.exit(1); });
