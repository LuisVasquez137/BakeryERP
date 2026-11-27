/**
 * Receta de chocolate para magdalenas y zepelines (Calvario), en el mismo modo por peso que la de
 * vainilla ("Premezcla Zeplin/Magdalena Mi"): 5 lb Dark Value (base), 9 oz aceite, 7.5 oz margarina
 * Capullo Batidos, 15 huevos, 25 oz agua, 0.8 oz sorbato (1%). Mínimo 2.5 lb de premezcla. Sin pasos.
 *  - Productos que genera: Magdalena de chocolate y Zepelin de chocolate (ya existen y ya están
 *    asignados a Calvario). Al zepelín de chocolate le faltaba el peso en crudo: 16 oz como los demás.
 *  - Marmoleados (siguen en la receta de vainilla): la mitad del peso en crudo queda de vainilla y la
 *    otra mitad sale de la masa de chocolate como `doughFillings` (el mismo camino del Pan de Capa:
 *    la hoja muestra las dos recetas y se descuentan y costean las dos).
 * Respaldo en backup_magdalena_chocolate_*.json. Uso: node setup-magdalena-zepelin-chocolate-2026-11-24.js [--apply]
 */
const fs = require('fs');
const crypto = require('crypto');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const CALVARIO = '53c294ebcae3b67508c3ddb786c01324';
const MAGD_CHOCO = 'd3a8070fe177b49d691c2eca56d1573e';
const ZEP_CHOCO = '4999a0f87e1013bf8069f1b812e79eed';
const MAGD_MARM = 'a5b845838359ed6525827daf0b359e7c';
const ZEP_MARM = '9d03628e452b33587202a8d988570078';
const OZ = 28.349523125;
const LB = 453.59237;
const EGG_G = 50; // unitWeightGrams del insumo Huevos
const RECIPE_NAME = 'Premezcla Zeplin/Magdalena Chocolate';
const hex = (n) => crypto.randomBytes(n).toString('hex');

// [ingredientId, nombre, unidad, cantidad, gramos, esBase]
const LINES = [
  ['2c772eb97db9728d0b7c451830a58525', 'Premezcla De Chocolate Dark Value', 'lb', 5, 5 * LB, true],
  ['3347514cffa253bce6b7c56ecbc4505a', 'Margarina Capullo Batidos', 'oz', 7.5, 7.5 * OZ, false],
  ['8943c25efe494f81562a3a9858a2fe2e', 'Agua Potable', 'oz', 25, 25 * OZ, false],
  ['e8d022e20207c7c3f2bfac97ffe65d73', 'Aceite Aureola', 'oz', 9, 9 * OZ, false],
  ['2fcb5d9a3fc01bfaffd01e89745dc440', 'Huevos', 'unidad', 15, 15 * EGG_G, false],
  ['23f16394091c2480b1d18a6154d4c9bb', 'Sorbatobde Potasio', 'oz', 0.8, 0.8 * OZ, false], // 1%, igual que la vainilla
];

(async () => {
  const dup = (await c.collection('recipes').get()).docs.filter((d) => /zep.*magd.*choc|magd.*choc/i.test(d.data().name));
  if (dup.length) { console.log('Ya existe receta:', dup.map((d) => d.data().name)); process.exit(1); }
  const ids = [MAGD_CHOCO, ZEP_CHOCO, MAGD_MARM, ZEP_MARM];
  const snaps = await Promise.all(ids.map((id) => c.collection('products').doc(id).get()));
  const prod = Object.fromEntries(snaps.map((s) => [s.id, s.data()]));
  const calvario = (await c.collection('branches').doc(CALVARIO).get()).data();
  const missing = ids.filter((id) => !(calvario.assignedProductIds || []).includes(id));

  const now = Date.now();
  const baseG = LINES.filter((l) => l[5]).reduce((s, l) => s + l[4], 0);
  const recipeId = hex(16);
  const root = {
    id: recipeId, name: RECIPE_NAME, description: null, category: 'Pan Principal', inputMode: 'WEIGHT',
    stageCount: 0, yieldCount: 2, notes: null, minBatchFlourGrams: 2.5 * LB, kneadingTimeSeconds: 0, batchYield: 0,
    batchUnitName: '', batchProportional: false, orderByBatch: false, active: true, createdAt: now, updatedAt: now,
  };
  const components = LINES.map(([ingredientId, ingredientName, unit, qty, grams, isBase], order) => ({
    id: hex(8), stageId: '', ingredientId, ingredientName, ingredientUnit: unit, percentage: (grams / baseG) * 100,
    inputQuantity: qty, productId: '', productName: '', section: '', deductsFromStock: true, eggPart: '', isBase, order,
  }));
  const yields = [MAGD_CHOCO, ZEP_CHOCO].map((id) => ({ id: hex(8), productId: id, productName: prod[id].name, unitsPerBatch: 0 }));

  // Marmoleado: mitad vainilla (peso propio) + mitad chocolate (relleno de masa).
  const marbled = [MAGD_MARM, ZEP_MARM].map((id) => {
    const half = prod[id].rawWeightGrams / 2;
    return { id, half, update: {
      rawWeightGrams: half, rawWeightUnit: 'oz',
      doughFillingRecipeIds: [recipeId], doughFillingRecipeNames: [RECIPE_NAME], doughFillingRawWeightGrams: [half],
      updatedAt: now,
    } };
  });

  console.log(`Receta nueva "${RECIPE_NAME}" (por peso, sin pasos):`);
  components.forEach((k) => console.log(`  ${k.inputQuantity} ${k.ingredientUnit} ${k.ingredientName} → ${k.percentage.toFixed(2)}%${k.isBase ? ' (base)' : ''}`));
  console.log('  Productos que genera:', yields.map((y) => y.productName).join(', '));
  console.log(`  Zepelin de chocolate peso en crudo: ${prod[ZEP_CHOCO].rawWeightGrams ?? 'sin peso'} → 16 oz`);
  console.log(`  Magdalena de chocolate peso en crudo: ${(prod[MAGD_CHOCO].rawWeightGrams / OZ).toFixed(1)} oz (sin cambio)`);
  marbled.forEach((m) => console.log(`  ${prod[m.id].name}: ${(prod[m.id].rawWeightGrams / OZ).toFixed(1)} oz vainilla → ${(m.half / OZ).toFixed(1)} oz vainilla + ${(m.half / OZ).toFixed(1)} oz chocolate`));
  console.log(missing.length ? `  Se asignan a Calvario: ${missing.map((id) => prod[id].name).join(', ')}` : '  Los 4 ya están asignados a Calvario.');
  if (!APPLY) { console.log('Vista previa. --apply para aplicar.'); return; }

  const file = `backup_magdalena_chocolate_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ products: prod }, null, 2));
  const b = db.batch();
  const ref = c.collection('recipes').doc(recipeId);
  b.set(ref, root);
  components.forEach((k) => b.set(ref.collection('components').doc(k.id), k));
  yields.forEach((y) => b.set(ref.collection('yields').doc(y.id), y));
  b.update(c.collection('products').doc(ZEP_CHOCO), { rawWeightGrams: 16 * OZ, rawWeightUnit: 'oz', updatedAt: now });
  marbled.forEach((m) => b.update(c.collection('products').doc(m.id), m.update));
  if (missing.length) b.update(c.collection('branches').doc(CALVARIO), { assignedProductIds: FieldValue.arrayUnion(...missing) });
  await b.commit();
  console.log(`Respaldo: ${file}\nAplicado. Receta ${recipeId}`);
})().catch((e) => { console.error(e); process.exit(1); });
