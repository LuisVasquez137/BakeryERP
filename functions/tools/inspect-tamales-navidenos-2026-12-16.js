// Solo lectura: recetas, precios, permisos por sucursal, pedidos y ofertas que tocan a los paches.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const c = getFirestore().collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const prods = (await c.collection('products').get()).docs.map(d => d.data());
  const ids = new Set(prods.filter(p => p.productionArea === 'PACHERIA' || /pache|tamal|combo|molde/i.test(p.name)).map(p => p.id));
  console.log('PRODS', prods.filter(p => ids.has(p.id)).map(p => `${p.id} ${p.name} activo=${p.active} Q${p.salePrice}`).join('\n'));
  for (const r of (await c.collection('recipes').get()).docs) {
    const y = (await r.ref.collection('yields').get()).docs.map(d => d.data());
    if (!y.some(v => ids.has(v.productId)) && !/pache|tamal/i.test(r.data().name)) continue;
    console.log('\n### RECETA', r.id, JSON.stringify(r.data()));
    y.forEach(v => console.log('  Y', JSON.stringify(v)));
    (await r.ref.collection('components').get()).docs.forEach(d => { const k = d.data(); console.log('  C', k.section, '|', k.ingredientName || k.name || k.preparationName, '|', k.quantity, k.unit, '|', k.weightGrams ?? ''); });
  }
  console.log('\nPRECIOS');
  (await c.collection('productPrices').get()).docs.forEach(d => { if (ids.has(d.data().productId)) console.log(d.id, JSON.stringify(d.data())); });
  console.log('\nLISTAS'); (await c.collection('priceLists').get()).docs.forEach(d => console.log(d.id, JSON.stringify(d.data())));
  console.log('\nSUCURSALES'); (await c.collection('branches').get()).docs.forEach(d => { const b = d.data(); console.log(d.id, b.name, Object.keys(b).filter(k => /roduct/i.test(k)).map(k => `${k}:${Array.isArray(b[k]) ? b[k].filter(x => ids.has(x)).join(',') + '/' + b[k].length : JSON.stringify(b[k])}`).join(' ; ')); });
  console.log('\nPROMOS'); (await c.collection('promotions').get()).docs.forEach(d => { if (ids.has(d.data().productId)) console.log(d.id, JSON.stringify(d.data())); });
  console.log('\nEMPRESA', JSON.stringify((await c.get()).data()));
  console.log('\nINSUMOS'); (await c.collection('ingredients').get()).docs.forEach(d => { const i = d.data(); if (/aceitun|ciruel|pasa|almendr|espinaz|pollo|chulet|platano|plátano|pimiento|maxan|chile/i.test(i.name)) console.log(d.id, i.name, i.unit, 'costo', i.costPerUnit ?? i.averageCost, 'g/u', i.unitWeightGrams); });
  const po = (await c.collection('productionOrders').where('productionArea', '==', 'PACHERIA').get()).docs.map(d => d.data()).filter(o => o.status !== 'CONFIRMED').slice(-15);
  console.log('\nPEDIDOS', po.map(o => JSON.stringify({ id: o.id, s: o.status, b: o.branchName, d: o.orderDate || o.deliveryDate || o.requestedDate })).join('\n'));
})();
