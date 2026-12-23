// Suma 50 paches tradicionales de mostrador al pedido de Bombero del 24 dic (dueño, 22 dic). No toca depositUnits.
// Aborta si ya hay lote o si el pedido ya no suma 295 (evita sumarlos dos veces). Uso: node ... [--apply]
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore(), C = 'companies/tiO54slG1n9sk6k2ePCD', P = '47824fd8d75f146b360080b66951ae99', APPLY = process.argv.includes('--apply');
const ref = db.doc(`${C}/productionOrders/pache_${P}_2026-12-24`);
const ADD = { '5a9930e04f1bf9d0a3b8e5cd5c12a713': 10, '81d013fec1fa469f31224e197c7b8ec5': 10, '32a85669901b10f8c7d588ad04720c24': 10,
  '2221a7b0ccfbd2dfd7bd235b335cb324': 10, 'f3ac17258b19b25c354f6b0679ade04d': 5, '09a7905aca16ccd5d276de42a6ededd0': 5 };
db.runTransaction(async t => {
  if ((await t.get(db.doc(`${C}/productionLots/pache_${P}_2026-12-24`))).exists) throw new Error('Ya hay lote');
  const o = (await t.get(ref)).data(), docs = (await t.get(ref.collection('lines'))).docs;
  const sum = docs.reduce((s, d) => s + d.data().requestedQuantity, 0);
  if (o.status !== 'PENDING' || sum !== 295) throw new Error(`El pedido cambió: ${o.status} ${sum}`);
  const w = Object.entries(ADD).map(([id, q]) => {
    const d = docs.find(x => x.data().productId === id); if (!d) throw new Error('Sin línea ' + id);
    const x = d.data(); console.log(`${x.productName}: ${x.requestedQuantity} -> ${x.requestedQuantity + q} (encargo ${x.depositUnits})`);
    return [d.ref, x.requestedQuantity + q];
  });
  if (APPLY) { w.forEach(([r, q]) => t.update(r, { requestedQuantity: q })); t.update(ref, { updatedAt: Date.now() }); }
}).then(async () => console.log(APPLY ? 'APLICADO' : 'VISTA PREVIA', 'total', (await ref.collection('lines').get()).docs.reduce((s, d) => s + d.data().requestedQuantity, 0)))
  .catch(e => { console.error('ABORTADO', e.message); process.exit(1); });
