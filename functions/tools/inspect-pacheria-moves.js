// Solo lectura: movimientos de insumo de un lote, con saldo actual y lotes FEFO.
// Uso: cd functions && node tools/inspect-pacheria-moves.js <lotId>
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const lotId = process.argv[2];

(async () => {
  const ings = await db.collection(`${C}/ingredients`).get();
  for (const ing of ings.docs) {
    const mv = (await ing.ref.collection('movements').get()).docs.filter(m => JSON.stringify(m.data()).includes(lotId));
    for (const m of mv) {
      const x = m.data();
      console.log(JSON.stringify({ path: m.ref.path, ...x }));
      const st = await db.doc(`${C}/branchStocks/${x.branchId}_${ing.id}`).get();
      console.log('   saldo actual', st.exists ? st.data().currentStock : null, 'unidad', ing.data().unit, 'tracksStock', ing.data().tracksStock);
      const lots = await db.collection(`${C}/stockLots`).where('branchIngredientKey', '==', `${x.branchId}_${ing.id}`).get();
      if (lots.size) console.log('   lotes FEFO', lots.size);
    }
  }
})();
