/**
 * Pan molde se pide por quintal (18 nov 2026): la receta "Pan Molde" pasa de % del panadero
 * (WEIGHT) a receta por tanda (BATCH): 1 quintal, salen 146, "Se pide por quintal entera".
 *
 * Las cantidades ya están escritas por quintal (inputQuantity en lb sobre 100 lb de harina), así
 * que los componentes no cambian; solo el encabezado. Se revisa que la harina base sume 100 lb.
 *
 * Uso: node pan-molde-by-quintal-2026-11-18.js           (vista previa)
 *      node pan-molde-by-quintal-2026-11-18.js --apply
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const base = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const RECIPE_ID = '3cff2d42c25d800c3e79ba2a2f90ecb4';
const YIELD = 146;

(async () => {
  const ref = base.collection('recipes').doc(RECIPE_ID);
  const recipe = (await ref.get()).data();
  const comps = (await ref.collection('components').get()).docs.map((d) => d.data()).sort((a, b) => a.order - b.order);
  console.log(`Receta: ${recipe.name} (modo ${recipe.inputMode})`);
  comps.forEach((c) => console.log(`  ${(c.isBase ? '[base] ' : '       ') + c.ingredientName.padEnd(32)} ${String(c.inputQuantity).padStart(6)} ${c.ingredientUnit}   (${(+c.percentage).toFixed(2)} %)`));
  const flourLb = comps.filter((c) => c.isBase && c.ingredientUnit === 'lb').reduce((s, c) => s + c.inputQuantity, 0);
  const mismatch = comps.filter((c) => Math.abs(c.inputQuantity - c.percentage) > 0.01 && c.ingredientUnit === 'lb');
  console.log(`\nHarina base: ${flourLb} lb`);
  if (Math.abs(flourLb - 100) > 0.01) { console.error('La harina base no suma 100 lb: no se aplica.'); process.exit(1); }
  if (mismatch.length) { console.error('Cantidades que no cuadran con su %:', mismatch.map((c) => c.ingredientName)); process.exit(1); }
  const change = { inputMode: 'BATCH', batchYield: YIELD, batchUnitName: 'quintal', batchProportional: false, orderByBatch: true, updatedAt: Date.now() };
  console.log('\nCambio en el encabezado:', JSON.stringify(change));
  console.log(`=> En el pedido: "Quintales − 1 +  = ${YIELD} bolsa"; el lote escala por quintal entero.`);
  if (!APPLY) { console.log('\nVista previa. Correr con --apply.'); return; }
  const backup = path.join(__dirname, `backup_pan_molde_receta_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(backup, JSON.stringify({ recipe, components: comps }, null, 2));
  await ref.update(change);
  console.log(`Aplicado. Respaldo: ${backup}`);
})().catch((e) => { console.error(e); process.exit(1); });
