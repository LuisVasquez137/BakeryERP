// Ajuste de recetas de paches con lo que sobró en el lote del 14 nov 2026 (decisión del dueño, 18 nov).
// Cuenta: (lo que salió el 14 − lo que sobró) ÷ recetas del 14 (arroz 10.8, papa 14.2917).
// Aceite y manteca del papa NO se tocan (pendiente verificar con las pacheras). Chocolate ya era 6 oz.
// Uso: node tools/fix-pache-recipes-2026-11-18.js [--apply]
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const ARROZ = '7ec33a2ae5dd7f3c2ee22ce3211435ef', PAPA = 'd56bb1b6cff1a558ba6ef3ec867f31ba', DULCE = '29c8da243f5e34cb8f7c69e33d60bfc1';
const changes = [
  // receta, componente, nombre, unidad esperada, antes, después, unidad nueva
  [ARROZ, '9441b546dae047ae', 'Arroz · Masa · Sal', 'oz', 1, 0.907],
  [ARROZ, '08e0a9984afe1e3e', 'Arroz · Masa · Consomé', 'oz', 0.75, 0.657],
  [ARROZ, 'e06b5cc8960c6281', 'Arroz · Masa · Agua', 'lb', 6.87, 6.777],
  [ARROZ, 'fbeabc2ea9f93816', 'Arroz · Recado · Sal', 'oz', 0.5, 0.315],
  [ARROZ, 'df1316dcc1586e1e', 'Arroz · Recado · Consomé', 'oz', 0.25, 0.111],
  [ARROZ, '17b335aba3a72e73', 'Arroz · Recado · Agua', 'lb', 2.2, 1.552],
  [PAPA, 'baa900a5da1b9558', 'Papa · Masa · Sal', 'oz', 0.8, 0.56],
  [PAPA, '6deb76526f7dfa7d', 'Papa · Masa · Consomé', 'oz', 0.8, 0.92],
  [PAPA, '7336a2a3b5a93c14', 'Papa · Recado · Sal', 'oz', 0.4, 0.141],
  [PAPA, '2bfb93891b629bcc', 'Papa · Recado · Consomé', 'oz', 0.3, 0.18],
  [DULCE, 'da7b12cd4fae813a', 'Dulce · Masa · Sal', 'oz', 0.25, 0.5, 'gr'],
];
(async () => {
  const apply = process.argv.includes('--apply');
  const backup = {};
  for (const id of [ARROZ, PAPA, DULCE]) {
    const comps = await db.collection(`${C}/recipes/${id}/components`).get();
    backup[id] = { recipe: (await db.doc(`${C}/recipes/${id}`).get()).data(), components: comps.docs.map(d => ({ id: d.id, ...d.data() })) };
  }
  for (const [rid, cid, label, unit, before, after, newUnit] of changes) {
    const c = backup[rid].components.find(x => x.id === cid);
    if (!c) throw new Error(`No existe ${label}`);
    if (c.ingredientUnit !== unit || Math.abs(c.inputQuantity - before) > 1e-9)
      throw new Error(`${label} cambió desde la revisión: ${c.inputQuantity} ${c.ingredientUnit}`);
    console.log(`${label}: ${before} ${unit} → ${after} ${newUnit || unit}`);
  }
  if (!apply) { console.log('\nVista previa. Agregar --apply para guardar.'); return; }
  const file = path.join(__dirname, `backup_pache_recipes_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', file);
  const batch = db.batch();
  const now = Date.now();
  for (const [rid, cid, , , , after, newUnit] of changes) {
    const upd = { inputQuantity: after };
    if (newUnit) upd.ingredientUnit = newUnit;
    batch.update(db.doc(`${C}/recipes/${rid}/components/${cid}`), upd);
  }
  for (const id of [ARROZ, PAPA, DULCE]) batch.update(db.doc(`${C}/recipes/${id}`), { updatedAt: now });
  await batch.commit();
  console.log('Guardado.');
})().catch(e => { console.error(e.message); process.exit(1); });
