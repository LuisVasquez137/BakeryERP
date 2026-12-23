// Solo lectura: vuelca pedidos y lotes de pachería y todos los anticipos vivos, para la entrega del 24 dic.
const { initializeApp, applicationDefault } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ credential: applicationDefault(), projectId: 'bakery-erp-saas' });
const c = getFirestore().doc('companies/tiO54slG1n9sk6k2ePCD');
const { FieldPath } = require('firebase-admin/firestore');
const out = {};
const pack = async (d, subs = []) => {
  const r = { id: d.id, ...d.data() };
  for (const s of subs) r['_' + s] = (await d.ref.collection(s).get()).docs.map(x => ({ id: x.id, ...x.data() }));
  return r;
};
(async () => {
  out.branches = (await c.collection('branches').get()).docs.map(d => ({ id: d.id, name: d.data().name }));
  out.products = (await c.collection('products').get()).docs.map(d => ({ id: d.id, ...d.data() }))
    .filter(p => p.productionArea === 'PACHERIA' || /pache|tamal/i.test(p.name || ''))
    .map(p => ({ id: p.id, name: p.name, area: p.productionArea, active: p.isActive, price: p.price }));
  for (const col of ['productionOrders', 'productionLots']) {
    const q = await c.collection(col).orderBy(FieldPath.documentId()).startAt('pache_').endAt('pache_\uf8ff').get();
    out[col] = [];
    for (const d of q.docs) if (/2026-12-(19|2\d|3\d)/.test(d.id)) out[col].push(await pack(d, ['lines']));
  }
  const cols = (await c.listCollections()).map(x => x.id);
  out.collections = cols;
  for (const col of cols.filter(x => /deposit|customerOrder/i.test(x))) {
    const s = await c.collection(col).get();
    out[col] = s.docs.map(d => ({ id: d.id, ...d.data() }));
  }
  require('fs').writeFileSync(process.argv[2], JSON.stringify(out, null, 1));
  console.log(Object.entries(out).map(([k, v]) => k + ': ' + v.length).join('\n'));
  console.log(cols.join(' '));
})();
