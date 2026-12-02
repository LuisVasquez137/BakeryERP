/**
 * 2 dic 2026: compra de Dos Pinos en Democracia (1 dic) — líneas vs. lo que entró al
 * inventario de tienda (finishedMovements / finishedStocks). Solo lee.
 * Uso (desde functions/): node tools/inspect-dos-pinos-democracia-2026-12-02.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const iso = (v) => { const n = Number(v && v.toMillis ? v.toMillis() : v); return n ? new Date(n - 6 * 3600e3).toISOString().replace('Z', ' GT') : '-'; };
(async () => {
  const since = new Date('2026-11-29T00:00:00-06:00').getTime();
  const all = (await C.collection('purchases').where('createdAt', '>=', since).get()).docs;
  console.log('compras desde 29 nov:', all.length);
  const dp = all.filter((d) => /pino/i.test(d.get('supplierName') || ''));
  for (const p of dp) {
    const x = p.data();
    console.log(`\n=== COMPRA ${p.id} ${x.supplierName} | ${x.branchName}(${x.branchId}) | kind=${x.kind} status=${x.status} total=${x.totalAmount} | date=${iso(x.date)} created=${iso(x.createdAt)} updated=${iso(x.updatedAt)} by=${x.createdByName || x.createdBy}`);
    console.log('   header extra:', JSON.stringify(Object.fromEntries(Object.entries(x).filter(([k]) => !['lineKinds'].includes(k)))).slice(0, 1500));
    const lines = (await p.ref.collection('lines').get()).docs;
    for (const l of lines) console.log('   LINE', l.id, JSON.stringify(l.data()));
    const mv = (await C.collection('finishedMovements').where('referenceId', '==', p.id).get()).docs;
    console.log('   MOVS terminado:', mv.length);
    mv.map((m) => m.data()).sort((a, b) => Number(a.createdAt || 0) - Number(b.createdAt || 0))
      .forEach((m) => console.log(`     ${iso(m.createdAt)} ${m.branchName} ${m.productName}(${m.productId}) ${m.type} q=${m.quantity} before=${m.balanceBefore} after=${m.balanceAfter} cost=${m.unitCost} note=${m.notes || m.note || ''} id=${m.id}`));
  }
  if (!dp.length) console.log('proveedores:', [...new Set(all.map((d) => d.get('supplierName')))]);
})().catch((e) => { console.error(e); process.exit(1); });
