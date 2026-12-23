// Suma los 3 paches de ANT-0191 (Magaly Yax) al pedido de Calvario del 24 dic. Aborta si ya hay lote, si
// el pedido cambió desde la revisión o si el encargo ya no es el mismo. Uso: node ... [--apply]
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore(), C = 'companies/tiO54slG1n9sk6k2ePCD', APPLY = process.argv.includes('--apply');
const ref = db.doc(`${C}/productionOrders/pache_53c294ebcae3b67508c3ddb786c01324_2026-12-24`);
const EXPECT = { '32a85669901b10f8c7d588ad04720c24': [1, 1], '4d51d6cbf2718f078134ffb68eb3109d': [5, 5], 'fbb8e857f8e8ecf1d49ae38d7b321b74': null };
db.runTransaction(async t => {
  if ((await t.get(db.doc(`${C}/productionLots/pache_47824fd8d75f146b360080b66951ae99_2026-12-24`))).exists) throw new Error('Ya hay lote');
  const o = (await t.get(ref)).data(), docs = (await t.get(ref.collection('lines'))).docs;
  const dep = (await t.get(db.collection(`${C}/customerDeposits`).where('folio', '==', 'ANT-0191'))).docs[0].data();
  const same = dep.status === 'OPEN' && dep.itemProductIds.length === 3 && dep.itemProductIds.every((id, i) => id in EXPECT && dep.itemQuantities[i] === 1);
  if (o.status !== 'PENDING' || !same) throw new Error('El pedido o el encargo cambió');
  const now = Date.now(), w = [];
  for (const [id, e] of Object.entries(EXPECT)) {
    const d = docs.find(x => x.data().productId === id), x = d && d.data();
    if (e ? !x || x.requestedQuantity !== e[0] || x.depositUnits !== e[1] : x) throw new Error('Línea cambió: ' + id);
    if (e) w.push(() => t.update(d.ref, { requestedQuantity: e[0] + 1, depositUnits: e[1] + 1 }));
    else {
      const p = (await t.get(db.doc(`${C}/products/${id}`))).data(), r = ref.collection('lines').doc(id);
      w.push(() => t.create(r, { ...docs[0].data(), id, productId: id, productName: p.name, requestedQuantity: 1, depositUnits: 1 }));
      console.log('plantilla', JSON.stringify(docs[0].data()), docs[0].id);
    }
  }
  if (APPLY) { w.forEach(f => f()); t.update(ref, { lineCount: docs.length + 1, updatedAt: now }); }
}).then(async () => {
  const l = (await ref.collection('lines').get()).docs.map(d => d.data());
  l.forEach(x => console.log(x.requestedQuantity, x.productName, 'encargo', x.depositUnits));
  console.log(APPLY ? 'APLICADO' : 'VISTA PREVIA', 'total', l.reduce((s, x) => s + x.requestedQuantity, 0));
}).catch(e => { console.error('ABORTADO', e.message); process.exit(1); });
