// Solo lectura: productos de pachería, precios, asignación por sucursal y yields de recetas.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
(async () => {
  const prods = (await c.collection('products').get()).docs.map(d => d.data());
  const paches = prods.filter(p => p.productionArea === 'PACHERIA' || /pache|tamal|molde/i.test(p.name));
  const lists = (await c.collection('priceLists').get()).docs.map(d => d.data());
  console.log('LISTAS', lists.map(l => `${l.id} ${l.name} ${l.type} default=${l.isDefault} f=${l.priceFactor}`).join('\n'));
  const prices = (await c.collection('productPrices').get()).docs.map(d => d.data());
  const branches = (await c.collection('branches').get()).docs.map(d => d.data());
  console.log('SUCURSALES', branches.map(b => `${b.id} ${b.name} plant=${b.isProductionPlant}`).join('\n'));
  for (const p of paches) {
    const pr = prices.filter(x => x.productId === p.id).map(x => `${x.priceListName}:${x.unitPrice}`).join(',');
    const br = branches.filter(b => (b.assignedProductIds || []).includes(p.id)).map(b => b.name).join(',');
    console.log('\n---', p.name, '|', p.id, '| active', p.active, '| area', p.productionArea, '| Q', p.salePrice, '| prices', pr, '| branches', br);
    if (p.productionArea === 'PACHERIA') console.log(JSON.stringify(p));
  }
})();
