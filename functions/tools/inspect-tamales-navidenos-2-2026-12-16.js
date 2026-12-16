// Solo lectura: campos completos de componentes/yields, pedidos y lotes abiertos del 17/19 dic, existencias y encargos de paches.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const c = getFirestore().collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const PAD = { arroz: '7ec33a2ae5dd7f3c2ee22ce3211435ef', dulce: '29c8da243f5e34cb8f7c69e33d60bfc1', papa: 'd56bb1b6cff1a558ba6ef3ec867f31ba' };
const pachIds = ['09a7905aca16ccd5d276de42a6ededd0','2221a7b0ccfbd2dfd7bd235b335cb324','32a85669901b10f8c7d588ad04720c24','5a9930e04f1bf9d0a3b8e5cd5c12a713','81d013fec1fa469f31224e197c7b8ec5','cb6b50d8ed2582f2d22040378313c386','f3ac17258b19b25c354f6b0679ade04d'];
(async () => {
  for (const [n, id] of Object.entries(PAD)) {
    const k = await c.collection('recipes').doc(id).collection('components').get();
    console.log(n, JSON.stringify(k.docs[0].data()));
  }
  const orders = (await c.collection('productionOrders').where('productionArea', '==', 'PACHERIA').get()).docs.filter(d => /2026-12-(1[2-9]|2|3)/.test(d.id));
  for (const d of orders) {
    const l = (await d.ref.collection('lines').get()).docs.map(x => x.data());
    const o = d.data();
    console.log(d.id, o.status, o.sellingBranchName, o.customerName || '', l.map(x => `${x.productName}=${x.quantity ?? x.requestedQuantity}`).join(' | '));
  }
  const lots = (await c.collection('productionLots').where('productionArea', '==', 'PACHERIA').get()).docs.map(d => d.data()).sort((a, b) => b.createdAt - a.createdAt).slice(0, 4);
  lots.forEach(l => console.log('LOTE', l.id, l.status, new Date(l.productionDate || l.scheduledDate || l.createdAt).toISOString()));
  const st = (await c.collection('finishedStocks').where('productId', 'in', pachIds).get()).docs.map(d => d.data()).filter(s => s.quantity || s.currentStock);
  st.forEach(s => console.log('STOCK', s.branchName, s.productName, s.quantity ?? s.currentStock));
  const cats = (await c.collection('posCategories').get()).docs.map(d => d.data());
  cats.forEach(k => console.log('POSCAT', k.id, k.name, k.branchId || '', JSON.stringify(k).match(new RegExp(pachIds.join('|'), 'g'))?.length || 0));
  const cu = (await c.collection('externalCustomers').get()).docs.map(d => d.data()).filter(x => x.ordersPaches || x.priceListId);
  cu.forEach(x => console.log('CLIENTE', x.name, 'paches', x.ordersPaches, x.priceListId, x.priceListName));
  console.log('CATEGORIAS', [...new Set((await c.collection('products').get()).docs.map(d => d.data().category))].join(', '));
})();
