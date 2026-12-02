/** 2 dic 2026: todos los productos tipo queso/yogurt y su stock + movimientos recientes en Democracia. Solo lee. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const BR = '7c72132c7c97052f49228125523aa886';
const iso = (v) => { const n = Number(v && v.toMillis ? v.toMillis() : v); return n ? new Date(n - 6 * 3600e3).toISOString().replace('Z', '') : '-'; };
(async () => {
  const prods = (await C.collection('products').get()).docs.filter((d) => /queso|kraft|craft|granj|yogurt/i.test(d.get('name') || ''));
  for (const d of prods) {
    const p = d.data();
    const st = (await C.collection('finishedStocks').doc(`${BR}_${d.id}`).get()).data();
    console.log(`\n${p.name} (${d.id}) active=${p.active} inHouse=${p.isInHouseProduced} created=${iso(p.createdAt)} updated=${iso(p.updatedAt)} upp=${JSON.stringify(p.purchaseFormatUnitsPerPackage)} fmt=${JSON.stringify(p.purchaseFormatDescriptions)} barcode=${JSON.stringify(p.purchaseFormatBarcodes)} sku=${p.barcode || p.sku || ''} | stock Demo=${st ? st.currentStock : '-'}`);
    const mv = (await C.collection('finishedMovements').where('productId', '==', d.id).get()).docs.map((x) => x.data())
      .filter((m) => m.branchId === BR && Number(m.createdAt) > new Date('2026-11-25T00:00:00-06:00').getTime())
      .sort((a, b) => Number(a.createdAt) - Number(b.createdAt));
    mv.forEach((m) => console.log(`     ${iso(m.createdAt)} ${m.type} q=${m.quantity} ref=${m.referenceType}/${m.referenceId || ''} ${m.notes || ''}`));
  }
})().catch((e) => { console.error(e); process.exit(1); });
