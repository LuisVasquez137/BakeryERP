// Historial de precios en facturas (11 dic 2026), Sabropan.
//  1. Rellena `previousPackageCost` en las líneas viejas: precio de la misma presentación
//     (formatId) en la factura anterior, recorriendo por fecha. No pisa lo que ya tenga.
//  2. Recalcula `priceChangedCount` del encabezado.
//  3. Suministros: el bug de `savePurchase` buscaba el precio solo en la materia prima, así que
//     la presentación de un suministro se quedaba con el precio viejo (Mayonesa Galón Q102.95
//     cuando la última factura dice Q109.95). Se pone el precio de la ÚLTIMA factura.
// Uso: node tools/backfill-previous-prices-2026-12-11.js [--apply]
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const fs = require('fs');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const EPS = 0.005;
const millis = v => (v == null ? 0 : typeof v === 'number' ? v : v.toMillis ? v.toMillis() : 0);

(async () => {
  const purchases = (await c.collection('purchases').get()).docs;
  const all = [];
  for (const p of purchases) {
    const lines = (await p.ref.collection('lines').get()).docs;
    all.push({ p, date: millis(p.get('date')) || millis(p.get('createdAt')), created: millis(p.get('createdAt')), lines });
  }
  all.sort((a, b) => a.date - b.date || a.created - b.created);

  const last = new Map(); // formatId → { price, date, purchaseId }
  const lineWrites = [], headerWrites = [];
  let changedLines = 0;
  for (const { p, lines } of all) {
    let changed = 0;
    for (const l of lines) {
      const fid = l.get('formatId') || '';
      const price = Number(l.get('packageCost') || 0);
      if (!fid || price <= 0) continue;
      const have = Number(l.get('previousPackageCost') || 0);
      const prev = have > 0 ? have : (last.get(fid)?.price || 0);
      if (have <= 0 && prev > 0) lineWrites.push([l.ref, { previousPackageCost: prev }]);
      if (prev > 0 && Math.abs(price - prev) >= EPS) changed++;
      last.set(fid, { price, purchaseId: p.id });
    }
    changedLines += changed;
    if ((p.get('priceChangedCount') || 0) !== changed) headerWrites.push([p.ref, { priceChangedCount: changed }]);
  }
  console.log(`Facturas: ${all.length} · líneas a rellenar: ${lineWrites.length} · encabezados: ${headerWrites.length} · líneas con cambio de precio: ${changedLines}`);

  // 3. Presentaciones de suministros con precio congelado.
  const backup = { at: new Date().toISOString(), formats: {} };
  const formatWrites = [];
  for (const ing of (await c.collection('ingredients').where('usage', '==', 'SUPPLY').get()).docs) {
    for (const f of (await ing.ref.collection('purchaseFormats').get()).docs) {
      const latest = last.get(f.id);
      if (!latest) continue;
      const cur = Number(f.get('packageCost') || 0);
      if (Math.abs(cur - latest.price) < EPS) continue;
      console.log(`SUMINISTRO ${ing.get('name')} · ${f.get('description')} (${f.get('supplierName')}): Q${cur} → Q${latest.price}`);
      backup.formats[f.ref.path] = f.data();
      formatWrites.push([f.ref, { packageCost: latest.price }]);
      formatWrites.push([ing.ref, { formatsVersion: Date.now(), updatedAt: Date.now() }]);
    }
  }

  const file = `tools/backup_supply_prices_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log(`Respaldo: ${file}`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const writes = [...lineWrites, ...headerWrites, ...formatWrites];
  for (let i = 0; i < writes.length; i += 400) {
    const b = db.batch();
    writes.slice(i, i + 400).forEach(([ref, data]) => b.set(ref, data, { merge: true }));
    await b.commit();
  }
  console.log(`Listo: ${writes.length} escrituras.`);
})();
