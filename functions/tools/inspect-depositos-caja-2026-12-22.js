// Solo lectura: movimientos de caja de anticipos sin anticipo guardado, y pan de molde pedido para el 24.
const { initializeApp, applicationDefault } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ credential: applicationDefault(), projectId: 'bakery-erp-saas' });
const c = getFirestore().doc('companies/tiO54slG1n9sk6k2ePCD');
const ms = v => v && v.toMillis ? v.toMillis() : v;
const f = v => ms(v) ? new Date(ms(v)).toLocaleString('es-GT', { timeZone: 'America/Guatemala' }) : '-';
(async () => {
  const s = (await c.collection('cashSessions').where('openedAt', '>=', Date.parse('2026-12-10T06:00:00Z')).get()).docs;
  console.log('sesiones', s.length, 'campos', Object.keys(s[0]?.data() || {}).join(' '));
  for (const d of s.slice(0, 1)) console.log('sub', (await d.ref.listCollections()).map(x => x.id));
  const deps = (await c.collection('customerDeposits').get()).docs.map(d => ({ id: d.id, ...d.data() }));
  const folios = new Set(deps.map(d => d.folio));
  for (const d of s) for (const sub of await d.ref.listCollections()) for (const m of (await sub.get()).docs) {
    const x = m.data(), t = JSON.stringify(x);
    if (!/DEPOSIT|ANT-|anticipo|encargo|pache|tamal/i.test(t)) continue;
    const fo = t.match(/ANT-\d+/)?.[0];
    if (!fo || !folios.has(fo)) console.log('SIN ANTICIPO', d.data().branchName, d.data().registerName, sub.id, t.slice(0, 400));
  }
  const from = Date.parse('2026-12-22T06:00:00Z');
  for (const o of (await c.collection('productionOrders').where('requestedDate', '>=', from).get()).docs) {
    const x = o.data(); if (x.productionArea === 'PACHERIA') continue;
    const l = (await o.ref.collection('lines').get()).docs.map(y => y.data()).filter(y => /molde/i.test(y.productName));
    console.log('PAN', f(x.requestedDate), x.sellingBranchName, x.status, l.map(y => y.requestedQuantity + ' ' + y.productName).join('; '));
  }
  for (const l of (await c.collection('productionLots').where('productionArea', '==', 'PACHERIA').get()).docs) if (ms(l.data().productionDate) > from) console.log('LOTE', l.id, l.data().status);
  console.log('stock molde', (await c.collection('finishedStocks').get()).docs.map(d => d.data()).filter(x => /^pan de molde$/i.test(x.productName || '')).map(x => (x.branchName||x.branchId) + ':' + (x.quantity ?? x.currentStock)).join(' '));
})();
