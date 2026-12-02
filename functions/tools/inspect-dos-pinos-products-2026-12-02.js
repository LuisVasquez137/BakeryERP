/** 2 dic 2026: presentaciones de los productos de la compra Dos Pinos y su Kardex en Democracia. Solo lee. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const BR = '7c72132c7c97052f49228125523aa886';
const iso = (v) => { const n = Number(v && v.toMillis ? v.toMillis() : v); return n ? new Date(n - 6 * 3600e3).toISOString().replace('Z', '') : '-'; };
const IDS = process.argv.slice(2);
(async () => {
  const ids = IDS.length ? IDS : (await C.collection('purchases').doc('a70400cd5c481b056107a2e33a49deb7').get()).get('itemIds');
  for (const id of ids) {
    const p = (await C.collection('products').doc(id).get()).data() || {};
    console.log(`\n### ${p.name} (${id}) active=${p.active} saleUnit=${p.unit || p.saleUnit} stockFrom=${p.stockFromProductId || ''}`);
    const keys = Object.keys(p).filter((k) => /purchaseFormat|format/i.test(k));
    keys.forEach((k) => console.log(`   ${k} = ${JSON.stringify(p[k])}`));
    const st = (await C.collection('finishedStocks').doc(`${BR}_${id}`).get()).data();
    console.log(`   stock Democracia: ${st ? st.currentStock : 'sin doc'} updated=${st ? iso(st.updatedAt) : ''}`);
    const mv = (await C.collection('finishedMovements').where('productId', '==', id).get()).docs.map((d) => d.data())
      .filter((m) => m.branchId === BR).sort((a, b) => Number(a.createdAt || 0) - Number(b.createdAt || 0));
    mv.slice(-25).forEach((m) => console.log(`     ${iso(m.createdAt)} ${m.type} q=${m.quantity} ref=${m.referenceType}/${m.referenceId || ''} by=${m.userName || m.createdByName || ''} ${m.notes || m.reason || ''}`));
  }
})().catch((e) => { console.error(e); process.exit(1); });
