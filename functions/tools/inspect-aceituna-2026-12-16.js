// Solo lectura: ficha de los insumos del relleno, ¿existe aceituna?, estado de los lotes 17/19.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const c = getFirestore().collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  for (const d of (await c.collection('ingredients').get()).docs) {
    const i = d.data();
    if (!/aceitun|oliva|^ciruela|^pasas|almendra en|platano prefrito/i.test(i.name)) continue;
    console.log('\n', d.id, JSON.stringify(i));
    console.log('  FORMATOS', JSON.stringify((await d.ref.collection('purchaseFormats').get()).docs.map((x) => x.data())));
    console.log('  STOCK', (await c.collection('branchStocks').where('ingredientId', '==', d.id).get()).docs.map((x) => `${x.id}=${JSON.stringify(x.data().currentStock)}`).join(' '));
  }
  for (const day of ['2026-12-17', '2026-12-19']) {
    const l = await c.collection('productionLots').doc(`pache_47824fd8d75f146b360080b66951ae99_${day}`).get();
    console.log(day, l.exists ? l.data().status : 'sin armar');
  }
  const esp = await c.collection('recipes').doc('d56bb1b6cff1a558ba6ef3ec867f31ba').collection('yields').where('productId', '==', 'cb6b50d8ed2582f2d22040378313c386').get();
  console.log('ESPINAZO', esp.docs.map((d) => d.data().unitsPerBatch));
})();
