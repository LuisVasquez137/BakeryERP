/** 2 dic 2026: compra de huevos de hoy en Bombero (Angélica) — encabezado, líneas, Kardex y presentación. Solo lee. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const iso = (v) => { const n = Number(v); return n ? new Date(n - 6 * 3600e3).toISOString().slice(0, 19) : '-'; };
(async () => {
  const since = new Date('2026-12-02T00:00:00-06:00').getTime();
  const ps = (await C.collection('purchases').where('createdAt', '>=', since).get()).docs;
  for (const p of ps) {
    const x = p.data();
    if (!/bombero/i.test(x.branchName || '') && !(x.itemNames || []).some((n) => /huevo/i.test(n))) continue;
    console.log(`\n=== ${p.id} ${x.supplierName} | ${x.branchName} | ${x.kind} ${x.status} total=${x.totalAmount} paid=${x.paidAmount} declared=${x.declaredTotal} tax=${x.taxAmount} | created=${iso(x.createdAt)} updated=${iso(x.updatedAt)} by=${x.receivedByName} | items=${JSON.stringify(x.itemNames)}`);
    console.log('   header:', JSON.stringify(x).slice(0, 1200));
    for (const l of (await p.ref.collection('lines').get()).docs) {
      const d = l.data();
      console.log(`   LINE ${l.id} ${d.lineKind} ${d.ingredientName || d.productName} pk=${d.packagesReceived} "${d.packageDescription}" pkCost=${d.packageCost} qty=${d.quantityReceived} ${d.ingredientUnit} unitCost=${d.unitCost} fmt=${d.formatId} branch=${d.branchId}`);
    }
    const pays = (await p.ref.collection('payments').get()).docs.map((d) => d.data());
    pays.forEach((y) => console.log(`   PAGO ${y.amount} ${iso(y.createdAt || y.date)} ${y.method || ''}`));
  }
  const ing = (await C.collection('ingredients').where('name', '==', 'Huevos').get()).docs[0];
  console.log('\nInsumo Huevos', ing.id);
  (await ing.ref.collection('purchaseFormats').get()).docs.forEach((f) => console.log('   FMT', f.id, JSON.stringify(f.data())));
  const mv = (await ing.ref.collection('movements').where('createdAt', '>=', since).get()).docs.map((d) => d.data());
  mv.forEach((m) => console.log(`   MOV ${iso(m.createdAt)} ${m.branchName} ${m.type} q=${m.quantity} cost=${m.unitCost} ref=${m.reference} ${m.notes || ''}`));
})().catch((e) => { console.error(e); process.exit(1); });
