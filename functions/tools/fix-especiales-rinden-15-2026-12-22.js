// Los tamales especiales (Q16) son del tamaño del tradicional: 15 por receta, no 11 (dueño, 22 dic 2026).
// Los grandes (Q22) se quedan en 11. Aborta si ya hay lote del 24 o algo no está como se revisó. Uso: node ... [--apply]
const fs = require('fs'), path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore(), C = 'companies/tiO54slG1n9sk6k2ePCD', APPLY = process.argv.includes('--apply');
const IDS = ['fbb8e857f8e8ecf1d49ae38d7b321b74', 'ee23eb22ce1a210cdc1f191192b7ca50', '4d51d6cbf2718f078134ffb68eb3109d', '69e1565a59765387b0ebd7c9d163c6ad'];
(async () => {
  const found = [];
  for (const r of (await db.collection(`${C}/recipes`).get()).docs)
    for (const y of (await r.ref.collection('yields').get()).docs) if (IDS.includes(y.data().productId)) found.push([r, y]);
  if (found.length !== 4) throw new Error('Esperaba 4 rendimientos, hay ' + found.length);
  await db.runTransaction(async t => {
    if ((await t.get(db.doc(`${C}/productionLots/pache_47824fd8d75f146b360080b66951ae99_2026-12-24`))).exists) throw new Error('Ya hay lote del 24');
    const fresh = [];
    for (const [r, y] of found) {
      const rec = (await t.get(r.ref)).data(), d = (await t.get(y.ref)).data(), p = (await t.get(db.doc(`${C}/products/${d.productId}`))).data();
      if (rec.batchYield !== 15 || d.unitsPerBatch !== 11 || p.salePrice !== 16) throw new Error(`Cambió: ${d.productName} ${rec.batchYield} ${d.unitsPerBatch} ${p.salePrice}`);
      console.log(`${rec.name}: ${d.productName} 11 -> 15`); fresh.push({ path: y.ref.path, ...d });
    }
    if (!APPLY) return;
    fs.writeFileSync(path.join(__dirname, `backup_especiales_rinden_${Date.now()}.json`), JSON.stringify(fresh, null, 1));
    found.forEach(([, y]) => t.update(y.ref, { unitsPerBatch: 15 }));
  });
  console.log(APPLY ? 'APLICADO' : 'VISTA PREVIA');
})().catch(e => { console.error('ABORTADO', e.message); process.exit(1); });
