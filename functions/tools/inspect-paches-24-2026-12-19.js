// Solo lectura: quién armó el lote del 19, y cómo van los pedidos de paches del 24 y 31 dic contra los encargos.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD', LOT = 'pache_47824fd8d75f146b360080b66951ae99_2026-12-19';
const ms = v => v && v.toMillis ? v.toMillis() : v;
const f = v => ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
const day = m => new Date(m - 6 * 36e5).toISOString().slice(0, 10);
(async () => {
  console.log('AHORA', f(Date.now()));
  console.log('LOTE', JSON.stringify((await db.doc(`${C}/productionLots/${LOT}`).get()).data()));
  for (const d of (await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get()).docs) if (ms(d.data().productionDate) > Date.now()) console.log('LOTE FUTURO', d.id, d.data().status);
  for (const o of (await db.collection(`${C}/productionOrders`).where('productionArea', '==', 'PACHERIA').get()).docs) {
    const x = o.data(); if (ms(x.requestedDate) < Date.now()) continue;
    console.log('PEDIDO', o.id, x.sellingBranchName, x.customerName || '', x.status, 'act', f(x.updatedAt), x.createdByUserName, (await o.ref.collection('lines').get()).docs.map(l => `${l.data().requestedQuantity} ${l.data().productName} [enc ${l.data().depositUnits}]`).join('; '));
  }
  const paches = {}; (await db.collection(`${C}/products`).where('productionArea', '==', 'PACHERIA').get()).docs.forEach(d => paches[d.id] = d.data().name);
  const sum = {}, text = [];
  for (const d of (await db.collection(`${C}/customerDeposits`).where('deliveryAt', '>=', Date.parse('2026-12-17T06:00:00Z')).get()).docs) {
    const x = d.data(); if (x.status !== 'OPEN') continue;
    const k = `${x.pickupBranchName || x.branchName} ${day(x.deliveryAt)}`; let n = 0;
    (x.itemProductIds || []).forEach((id, i) => { if (paches[id]) { n++; (sum[k] = sum[k] || {})[paches[id]] = (sum[k][paches[id]] || 0) + x.itemQuantities[i]; } });
    if (!n && /pache|tamal|combo|arroz|dulce/i.test(x.description)) text.push(`${k} ${x.folio}`);
  }
  console.log('ENCARGOS ABIERTOS CON PRODUCTOS', JSON.stringify(sum, null, 1)); console.log('SOLO TEXTO', text.sort().join('\n'));
})();
