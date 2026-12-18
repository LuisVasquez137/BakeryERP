/**
 * Trenzas navideñas a 7.5 oz de masa (18 dic 2026), el peso que el dueño les dio a los panaderos.
 * La receta (4,695 g) da 22, no 20: el relleno por pieza se reparte entre 22 y media receta son 11.
 * Uso: node fix-trenzas-peso-2026-12-18.js [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const pRef = c.collection('products').doc('bbdb84f301418d4cc5822eba2f012a47');
const rRef = c.collection('recipes').doc('cb0743c1da4cccdab95167557d55cc93');
const RAW = 7.5 * 28.3495;
const OLD = 20;
const PIECES = 22;
(async () => {
  const product = (await pRef.get()).data();
  const recipe = (await rRef.get()).data();
  if (product.rawWeightGrams !== 234.75) throw new Error('El peso ya cambió');
  const sumPct = (await rRef.collection('components').get()).docs.reduce((s, d) => s + d.data().percentage, 0);
  const grams = product.decorationGramsPerUnit.map((g) => Math.round(((g * OLD) / PIECES) * 100) / 100);
  const flour11 = (11 * RAW * 100) / sumPct;
  const min = 1245; // 11 trenzas mojan 1,245.4 g: media receta sin exigir una 12.ª
  if (flour11 < min) throw new Error('11 no llegan al mínimo');
  console.log(`masa ${RAW} g · la receta da ${((2500 * sumPct) / 100 / RAW).toFixed(2)} · 11 trenzas = ${flour11.toFixed(1)} g harina, mínimo ${min}`);
  product.decorationIngredientNames.forEach((n, i) => console.log(`  ${n}: ${product.decorationGramsPerUnit[i]} → ${grams[i]} g`));
  if (!process.argv.includes('--apply')) return console.log('Vista previa.');
  fs.writeFileSync(path.join(__dirname, `backup_trenzas_peso_${Date.now()}.json`), JSON.stringify({ product, recipe }, null, 1));
  const now = Date.now();
  const b = db.batch();
  b.update(pRef, { rawWeightGrams: RAW, rawWeightUnit: 'oz', decorationGramsPerUnit: grams, updatedAt: now });
  b.update(rRef, {
    minBatchFlourGrams: min, updatedAt: now,
    notes: 'Pesar cada trenza a 7.5 oz de masa. Una receta = 22 trenzas: dividir el relleno en 22. Mínimo media receta (11).',
  });
  await b.commit();
  const p = (await pRef.get()).data(); const r = (await rRef.get()).data();
  console.log('Guardado:', p.rawWeightGrams, p.decorationGramsPerUnit.join(', '), '|', r.minBatchFlourGrams, r.notes);
})().catch((e) => { console.error(e.message); process.exit(1); });
