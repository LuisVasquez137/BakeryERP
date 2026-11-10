/** Solo lectura. ¿Hay paches (productos de área PACHERIA) dentro de pedidos o lotes de panadería? */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const day = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16) : '-';
(async () => {
  const prods = (await c.collection('products').get()).docs;
  const pache = new Map();
  prods.forEach((p) => { const n = (p.get('name') || ''); if (p.get('productionArea') === 'PACHERIA' || /pache|tamal/i.test(n)) pache.set(p.id, `${n} [area=${p.get('productionArea') || ''} active=${p.get('active')} recipe=${p.get('recipeId') || ''}]`); });
  console.log('== Productos pache'); pache.forEach((v, k) => console.log(' ', k, v));
  const since = Date.now() - 6 * 86400e3;
  const lots = (await c.collection('productionLots').get()).docs.filter((l) => ms(l.get('createdAt')) > since || ms(l.get('productionDate') || l.get('date')) > since);
  console.log('\n== Lotes ultimos 6 dias');
  for (const l of lots) {
    const lines = (await l.ref.collection('lines').get()).docs;
    const arr = l.get('lines') || [];
    const all = [...lines.map((x) => x.data()), ...arr];
    const hits = all.filter((x) => pache.has(x.productId));
    console.log(` ${l.id} area=${l.get('productionArea') || ''} st=${l.get('status')} branch=${l.get('branchName') || l.get('producingBranchName') || l.get('branchId')} shift=${l.get('shiftName') || l.get('shiftId')} created=${day(ms(l.get('createdAt')))} lineas=${all.length} paches=${hits.length}`);
    hits.forEach((h) => console.log('    PACHE', h.productName, h.plannedQuantity ?? h.quantity, JSON.stringify(Object.keys(h))));
  }
  const orders = (await c.collection('productionOrders').get()).docs.filter((o) => ms(o.get('createdAt')) > since);
  console.log('\n== Pedidos ultimos 6 dias con paches');
  for (const o of orders) {
    const lines = o.get('lines') || [];
    const sub = (await o.ref.collection('lines').get()).docs.map((x) => x.data());
    const hits = [...lines, ...sub].filter((x) => pache.has(x.productId));
    if (hits.length) console.log(` ${o.id} area=${o.get('productionArea') || ''} st=${o.get('status')} from=${o.get('requestingBranchName') || o.get('branchName')} lot=${o.get('lotId') || o.get('productionLotId') || ''} date=${day(ms(o.get('date') || o.get('deliveryDate')))} paches=${hits.map((h) => h.productName + ' ' + h.quantity).join(', ')}`);
  }
})().catch((e) => { console.error(e); process.exit(1); });
