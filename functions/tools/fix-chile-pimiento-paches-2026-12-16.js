/**
 * Chile pimiento de los paches de arroz (16 dic 2026): es 1 por RECETA (una tirita por pache), no
 * uno entero por pache. Se deja en la receta (1 unidad) y se quita del relleno de cada producto.
 * Uso: node fix-chile-pimiento-paches-2026-12-16.js [--apply]
 */
const fs = require('fs'); const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const CHILE = 'bfe56fb5ed755fe2eb024c6f74992aee';
const ARROZ = '7ec33a2ae5dd7f3c2ee22ce3211435ef';
const KEYS = ['decorationIngredientIds', 'decorationIngredientNames', 'decorationGramsPerUnit', 'decorationPiecesPerUnit', 'decorationUnitsPerProduct', 'decorationPreparationIds', 'decorationPreparationNames'];
(async () => {
  const comps = (await c.collection('recipes').doc(ARROZ).collection('components').where('ingredientId', '==', CHILE).get()).docs;
  comps.forEach((d) => console.log('RECETA', JSON.stringify(d.data())));
  const prods = (await c.collection('products').get()).docs.map((d) => d.data()).filter((p) => (p.decorationIngredientIds || []).includes(CHILE));
  const b = db.batch();
  for (const p of prods) {
    const keep = p.decorationIngredientIds.map((id, i) => i).filter((i) => p.decorationIngredientIds[i] !== CHILE);
    const upd = {};
    KEYS.forEach((k) => { if (Array.isArray(p[k])) upd[k] = keep.filter((i) => i < p[k].length).map((i) => p[k][i]); });
    console.log(p.name, '|', p.productionArea, '→', upd.decorationIngredientNames.join(', '));
    b.update(c.collection('products').doc(p.id), { ...upd, updatedAt: Date.now() });
  }
  if (!process.argv.includes('--apply')) return console.log('Vista previa.');
  if (comps.length !== 1 || prods.some((p) => p.productionArea !== 'PACHERIA')) throw new Error('No es lo esperado');
  fs.writeFileSync(path.join(__dirname, `backup_chile_pimiento_${Date.now()}.json`), JSON.stringify({ products: prods, component: comps[0].data() }, null, 1));
  if (comps[0].data().inputQuantity !== 1 || comps[0].data().ingredientUnit !== 'unidad') b.update(comps[0].ref, { inputQuantity: 1, ingredientUnit: 'unidad' });
  await b.commit(); console.log('Aplicado.');
})().catch((e) => { console.error(e); process.exit(1); });
