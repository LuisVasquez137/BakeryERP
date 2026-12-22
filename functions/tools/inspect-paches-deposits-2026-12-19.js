// Solo lectura: anticipos con paches y entrega desde el 17 dic 2026, y otros pedidos/avisos de Democracia.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', DEM = '7c72132c7c97052f49228125523aa886';
const ms = v => v && v.toMillis ? v.toMillis() : v;
const f = v => ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
(async () => {
  const paches = new Set((await db.collection(`${C}/products`).where('productionArea', '==', 'PACHERIA').get()).docs.map(d => d.id));
  const all = (await db.collection(`${C}/customerDeposits`).where('deliveryAt', '>=', Date.parse('2026-12-17T06:00:00Z')).get()).docs.map(d => d.data())
    .sort((a, b) => (a.pickupBranchName || a.branchName).localeCompare(b.pickupBranchName || b.branchName) || a.deliveryAt - b.deliveryAt);
  if (all[0]) console.log('MUESTRA', JSON.stringify(all[0]));
  let items = x => { let r = x.items || []; return r; };
  for (const x of all) {
    const it = items(x), has = x.items ? it.some(i => paches.has(i.productId)) : false;
    const dem = (x.pickupBranchId || x.branchId) === DEM;
    if (!has && !dem && !/pache|tamal|combo|arroz|dulce|navid/i.test(x.description + JSON.stringify(x))) continue;
    console.log(x.folio, '|recoge', x.pickupBranchName || x.branchName, '|recibió', x.branchName, x.receivedByUserName, '|', x.status, '|entrega', f(x.deliveryAt), '|recibido', f(x.receivedAt), '|editado', f(x.editedAt), x.editedByUserName || '', '|rest', !!x.isRestaurant, '|paches', has, '|', x.description, '|', it.map(i => `${i.quantity} ${i.productName}`).join('; '));
  }
  for (const o of (await db.collection(`${C}/productionOrders`).where('sellingBranchId', '==', DEM).where('requestedDate', '>=', Date.parse('2026-12-18T06:00:00Z')).get().catch(e => (console.log(e.message), { docs: [] }))).docs) console.log('ORD DEM', o.id, f(o.data().requestedDate), o.data().status, o.data().productionArea, 'act', f(o.data().updatedAt));
  for (const o of (await db.collection(`${C}/customerOrders`).where('createdAt', '>=', Date.parse('2026-12-10T06:00:00Z')).get()).docs) { const s = JSON.stringify(o.data()); if (/navid|pache|tamal/i.test(s)) console.log('CO', s.slice(0, 700)); }
})();
