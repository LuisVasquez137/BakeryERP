/**
 * Relleno real de las trenzas (18 dic 2026): solo jamón, queso americano y mozzarella; encima
 * ajonjolí descortezado. Salen mostaza, queso crema y perejil; el barniz (huevo y leche) se queda.
 * "Queso cheddar" (sin compras ni uso) pasa a ser "Queso americano (planta)", con sus mismos gramos.
 * Uso: node fix-trenzas-relleno-2026-12-18.js [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const pRef = c.collection('products').doc('bbdb84f301418d4cc5822eba2f012a47');
const ing = (id) => c.collection('ingredients').doc(id);
const CHEESE = '4b545c0d34480a3a33b87ae95cad9699';
const MOSTAZA = 'd4cf413532019212f62366afd61ac0b6';
const PEREJIL = '6143932f1003fd712d45b2ccee322b9c';
const REMOVE = [MOSTAZA, PEREJIL, '793382bad391f0ef2cd5c89f60569c95'];
const NAME = 'Queso americano (planta)';
(async () => {
  const product = (await pRef.get()).data();
  const ings = [];
  for (const id of [CHEESE, MOSTAZA, PEREJIL]) {
    ings.push((await ing(id).get()).data());
    if (!(await ing(id).collection('movements').limit(1).get()).empty) throw new Error(`${id} ya tiene movimientos`);
  }
  for (const d of (await c.collection('products').get()).docs) {
    if (d.id !== pRef.id && (d.data().decorationIngredientIds || []).some((x) => [CHEESE, MOSTAZA, PEREJIL].includes(x))) throw new Error(`Lo usa ${d.data().name}`);
  }
  for (const id of [CHEESE, MOSTAZA, PEREJIL]) for (const r of (await c.collection('recipes').get()).docs) {
    if (!(await r.ref.collection('components').where('ingredientId', '==', id).limit(1).get()).empty) throw new Error(`Lo usa ${r.data().name}`);
  }
  const keep = product.decorationIngredientIds.map((id, i) => i).filter((i) => !REMOVE.includes(product.decorationIngredientIds[i]));
  const patch = { updatedAt: Date.now() };
  for (const k of ['PreparationIds', 'PreparationNames', 'IngredientIds', 'IngredientNames', 'GramsPerUnit', 'UnitsPerProduct', 'PiecesPerUnit']) {
    patch[`decoration${k}`] = keep.map((i) => product[`decoration${k}`][i]);
  }
  patch.decorationIngredientNames = patch.decorationIngredientNames.map((n, i) => (patch.decorationIngredientIds[i] === CHEESE ? NAME : n));
  patch.decorationIngredientNames.forEach((n, i) => console.log(`  ${n}: ${patch.decorationGramsPerUnit[i]} g`));
  if (!process.argv.includes('--apply')) return console.log('Vista previa.');
  fs.writeFileSync(path.join(__dirname, `backup_trenzas_relleno_${Date.now()}.json`), JSON.stringify({ product, ingredients: ings }, null, 1));
  const b = db.batch();
  b.update(pRef, patch);
  b.update(ing(CHEESE), { name: NAME, updatedAt: patch.updatedAt });
  for (const id of [MOSTAZA, PEREJIL]) b.update(ing(id), { active: false, updatedAt: patch.updatedAt });
  await b.commit();
  const p = (await pRef.get()).data();
  console.log('Guardado:', p.decorationIngredientNames.map((n, i) => `${n} ${p.decorationGramsPerUnit[i]}`).join(' | '), p.decorationPreparationIds.length, p.decorationPiecesPerUnit.length);
})().catch((e) => { console.error(e.message); process.exit(1); });
