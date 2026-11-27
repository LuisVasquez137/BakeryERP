// Masa de papa ajustada con lo que usó la pachera el sábado 21 nov 2026 (decisión del dueño, 25 nov).
// Lote del 21: 95 papa/cerdo + 75 papa/pollo + 18 espinazo (12 por receta = 24 normales) = 194 ÷ 16 = 12.125 recetas.
// Nuevo por receta = lo usado ÷ 12.125. Solo la sección Masa; el recado no se toca.
// Uso: node tools/fix-pache-papa-masa-2026-11-25.js [--apply]
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const PAPA = 'd56bb1b6cff1a558ba6ef3ec867f31ba';
const FACTOR = 12.125;
const r3 = v => Math.round(v * 1000) / 1000;
const changes = [
  // componente, nombre, antes (oz por receta), usado el 21 (oz)
  ['535085814455dbae', 'Masa · Aceite Aureola', 5.82, 18],
  ['c5c05e3242ed9067', 'Masa · Manteca De Cerdo', 3.53, 18],
  ['6deb76526f7dfa7d', 'Masa · Consomé De Pollo', 0.92, 10],
  ['baa900a5da1b9558', 'Masa · Sal', 0.56, 6],
  ['927c2e863eb8ea31', 'Masa · Saborín', 0.5, 10],
];
(async () => {
  const apply = process.argv.includes('--apply');
  const comps = await db.collection(`${C}/recipes/${PAPA}/components`).get();
  const backup = { recipe: (await db.doc(`${C}/recipes/${PAPA}`).get()).data(), components: comps.docs.map(d => ({ id: d.id, ...d.data() })) };
  for (const [cid, label, before, used] of changes) {
    const c = backup.components.find(x => x.id === cid);
    if (!c) throw new Error(`No existe ${label}`);
    if (c.section !== 'Masa' || c.ingredientUnit !== 'oz' || Math.abs(c.inputQuantity - before) > 1e-9)
      throw new Error(`${label} cambió desde la revisión: ${c.section} ${c.inputQuantity} ${c.ingredientUnit}`);
    console.log(`${label}: ${before} oz/receta (el 21 salía ${r3(before * FACTOR)} oz) → ${r3(used / FACTOR)} oz/receta (= ${used} oz el 21)`);
  }
  if (!apply) { console.log('\nVista previa. Agregar --apply para guardar.'); return; }
  const file = path.join(__dirname, `backup_pache_papa_masa_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', file);
  const batch = db.batch();
  for (const [cid, , , used] of changes) batch.update(db.doc(`${C}/recipes/${PAPA}/components/${cid}`), { inputQuantity: r3(used / FACTOR) });
  batch.update(db.doc(`${C}/recipes/${PAPA}`), { updatedAt: Date.now() });
  await batch.commit();
  console.log('Guardado.');
})().catch(e => { console.error(e.message); process.exit(1); });
