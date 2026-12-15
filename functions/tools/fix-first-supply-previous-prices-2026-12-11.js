// Primera factura de cada suministro con precio congelado: su "antes" es el precio del catálogo
// previo a la reparación (respaldo backup_supply_prices_2026-12-11T15-41-24-616Z.json), porque
// no hay factura anterior con qué comparar. Costilla (Q764.72) se omite: era un error de captura.
// Uso: node tools/fix-first-supply-previous-prices-2026-12-11.js [--apply]
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const EPS = 0.005;
const backup = require('./backup_supply_prices_2026-12-11T15-41-24-616Z.json');
const SKIP = new Set(['69452d432728e855f67f55d1']);
const ms = v => (typeof v === 'number' ? v : v?.toMillis?.() || 0);
(async () => {
  const oldPrice = new Map(Object.entries(backup.formats)
    .map(([path, f]) => [path.split('/').pop(), Number(f.packageCost)]).filter(([id]) => !SKIP.has(id)));
  const purchases = (await c.collection('purchases').get()).docs
    .sort((a, b) => ms(a.get('date')) - ms(b.get('date')) || ms(a.get('createdAt')) - ms(b.get('createdAt')));
  const done = new Set(), touched = new Map();
  for (const p of purchases) {
    for (const l of (await p.ref.collection('lines').get()).docs) {
      const fid = l.get('formatId');
      if (!oldPrice.has(fid) || done.has(fid)) continue;
      done.add(fid);
      if (Number(l.get('previousPackageCost') || 0) > 0) continue;
      console.log(`${p.id.slice(0, 8)} ${p.get('supplierName')} · ${l.get('ingredientName')}: antes Q${oldPrice.get(fid)} → ahora Q${l.get('packageCost')}`);
      touched.set(p.id, p);
      if (APPLY) await l.ref.set({ previousPackageCost: oldPrice.get(fid) }, { merge: true });
    }
  }
  for (const p of touched.values()) {
    const lines = (await p.ref.collection('lines').get()).docs;
    const n = lines.filter(l => {
      const prev = Number(l.get('previousPackageCost') || 0), cur = Number(l.get('packageCost') || 0);
      return prev > 0 && cur > 0 && Math.abs(cur - prev) >= EPS;
    }).length;
    console.log(`  factura ${p.id.slice(0, 8)}: priceChangedCount → ${n}`);
    if (APPLY) await p.ref.set({ priceChangedCount: n }, { merge: true });
  }
  if (!APPLY) console.log('Simulación. Para escribir: --apply');
})();
