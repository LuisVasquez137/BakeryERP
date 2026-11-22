/**
 * Cheesecake: nombre "Cheesecake de melocotón", receta proporcional (se escala a lo pedido, sin
 * sobrante) y por partes: Base (chiquiadores), Relleno, Decoración.
 * Respaldo en backup_cheesecake2_*.json. Uso: node cheesecake-proportional-2026-11-21.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const PRODUCT = '6c8be4e3e6a7640ed1b295e7d0ab14e6';
const RECIPE = 'f74804e18ed2d84e343185a254291403';
const NAME = 'Cheesecake de melocotón';
const PARTS = [ // [nombre del componente, parte, orden]
  ['Chiquiadores', 'Base', 0],
  ['Queso Crema Granel', 'Relleno', 1], ['Leche Condensada', 'Relleno', 2], ['Limon', 'Relleno', 3], ['Gelatina Sin Sabor', 'Relleno', 4],
  ['Melocoton', 'Decoración', 5], ['Glaseado de melocotón', 'Decoración', 6],
];
(async () => {
  const pRef = c.collection('products').doc(PRODUCT);
  const rRef = c.collection('recipes').doc(RECIPE);
  const product = (await pRef.get()).data();
  const recipe = (await rRef.get()).data();
  const comps = (await rRef.collection('components').get()).docs;
  const yields = (await rRef.collection('yields').get()).docs;
  console.log(`Producto: "${product.name}" → "${NAME}"`);
  console.log(`Receta: proporcional ${recipe.batchProportional} → true (salen ${recipe.batchYield} por receta)`);
  const plan = comps.map((d) => {
    const p = PARTS.find(([n]) => n === d.data().ingredientName);
    if (!p) throw new Error('Componente inesperado: ' + d.data().ingredientName);
    return { ref: d.ref, name: d.data().ingredientName, section: p[1], order: p[2] };
  }).sort((a, b) => a.order - b.order);
  plan.forEach((x) => console.log(`  ${x.section}: ${x.name}`));
  if (!APPLY) { console.log('Vista previa. --apply para aplicar.'); return; }
  const file = `backup_cheesecake2_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ product, recipe, comps: comps.map((d) => d.data()), yields: yields.map((d) => d.data()) }, null, 2));
  const now = Date.now();
  const b = db.batch();
  b.update(pRef, { name: NAME, updatedAt: now });
  yields.forEach((y) => { if (y.data().productId === PRODUCT) b.update(y.ref, { productName: NAME }); });
  b.update(rRef, { batchProportional: true, orderByBatch: false, updatedAt: now });
  plan.forEach((x) => b.update(x.ref, { section: x.section, order: x.order }));
  await b.commit();
  console.log(`Respaldo: ${file}\nAplicado.`);
})().catch((e) => { console.error(e); process.exit(1); });
