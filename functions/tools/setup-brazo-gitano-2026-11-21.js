/**
 * Brazo gitano en dos sabores, cada uno con su receta por tanda (salen 2 brazos de 9 porciones;
 * siempre de dos en dos: al armar el lote lo pedido se completa a 2 y la planta reparte o se queda
 * el de más).
 *  - "Brazo gitano" → "Brazo gitano de vainilla" (unidad: brazo de 9 porciones). Su porción →
 *    "Brazo gitano de vainilla porción".
 *  - Nuevos: "Brazo gitano de chocolate" (asignado a Calvario, mismo precio) y su porción.
 *  - Recetas: aceite 1 oz, agua 10 oz, huevo 16 oz y premezcla 24 oz (Sponggy / Dark Pudding).
 * Respaldo en backup_brazo_*.json. Uso: node setup-brazo-gitano-2026-11-21.js [--apply]
 */
const fs = require('fs');
const crypto = require('crypto');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const BRAZO = '24d67f3db500aed9d2e397e4abc564eb';
const PORCION = '4932ebac013de9a604a15ccad157d9bf';
const CALVARIO = '53c294ebcae3b67508c3ddb786c01324';
const ACEITE = ['e8d022e20207c7c3f2bfac97ffe65d73', 'Aceite Aureola'];
const AGUA = ['8943c25efe494f81562a3a9858a2fe2e', 'Agua Potable'];
const HUEVOS = ['2fcb5d9a3fc01bfaffd01e89745dc440', 'Huevos'];
const SPONGGY = ['a6257066896f895e6a2a78ab577e11b4', 'Premezcla Sponggy'];
const DARK = ['1991e0b24cd238700bedd5b90bba707b', 'Premezcla De Chocolate Dark Pudding'];
const hex = (n) => crypto.randomBytes(n).toString('hex');

(async () => {
  const now = Date.now();
  const brazoRef = c.collection('products').doc(BRAZO);
  const porcionRef = c.collection('products').doc(PORCION);
  const brazo = (await brazoRef.get()).data();
  const porcion = (await porcionRef.get()).data();
  const prices = (await c.collection('productPrices').where('productId', 'in', [BRAZO, PORCION]).get()).docs.map((d) => d.data());
  const existing = (await c.collection('products').get()).docs.filter((d) => /brazo.*chocolate/i.test(d.data().name));
  if (existing.length) { console.log('Ya existe:', existing.map((d) => d.data().name)); process.exit(1); }
  const recipesNow = (await c.collection('recipes').get()).docs.filter((d) => /brazo/i.test(d.data().name));
  if (recipesNow.length) { console.log('Ya hay receta de brazo:', recipesNow.map((d) => d.data().name)); process.exit(1); }

  const VAI = 'Brazo gitano de vainilla';
  const CHO = 'Brazo gitano de chocolate';
  const chocoId = hex(16);
  const chocoPorcionId = hex(16);
  // El doc de la porción es completo (lo escribió la app nueva): sirve de molde para los nuevos.
  const choco = {
    ...porcion, id: chocoId, name: CHO, unit: 'unidad', salePrice: brazo.salePrice,
    portionOfProductId: '', portionOfProductName: '', portionsPerWhole: 0, createdAt: now, updatedAt: now,
  };
  const chocoPorcion = {
    ...porcion, id: chocoPorcionId, name: `${CHO} porción`, portionOfProductId: chocoId, portionOfProductName: CHO,
    createdAt: now, updatedAt: now,
  };

  const comp = (order, [id, name], qty) => ({
    id: hex(8), stageId: '', ingredientId: id, ingredientName: name, ingredientUnit: 'oz', percentage: 0, inputQuantity: qty,
    productId: '', productName: '', section: '', deductsFromStock: true, eggPart: '', isBase: false, order,
  });
  const recipe = (name, premix, productId, productName) => ({
    root: {
      id: hex(16), name, description: null, category: 'Pan Principal', inputMode: 'BATCH', stageCount: 0, yieldCount: 1,
      notes: null, minBatchFlourGrams: 0, kneadingTimeSeconds: 0, batchYield: 2, batchUnitName: 'Receta',
      batchProportional: false, orderByBatch: false, active: true, createdAt: now, updatedAt: now,
    },
    components: [comp(0, premix, 24), comp(1, HUEVOS, 16), comp(2, AGUA, 10), comp(3, ACEITE, 1)],
    yieldDoc: { id: hex(8), productId, productName, unitsPerBatch: 0 },
  });
  const recipes = [
    recipe(VAI, SPONGGY, BRAZO, VAI),
    recipe(CHO, DARK, chocoId, CHO),
  ];

  console.log(`"${brazo.name}" (${brazo.unit}) → "${VAI}" (unidad)`);
  console.log(`"${porcion.name}" → "${VAI} porción"`);
  console.log(`Nuevo: "${CHO}" Q${brazo.salePrice}, asignado a Calvario; "${CHO} porción" Q${porcion.salePrice}`);
  console.log('Precios por lista que se copian:', prices.map((p) => `${p.priceListName} Q${p.unitPrice}`).join(', '));
  recipes.forEach((r) => console.log(`Receta "${r.root.name}": salen 2 → ${r.components.map((k) => `${k.inputQuantity} oz ${k.ingredientName}`).join(', ')}`));
  if (!APPLY) { console.log('Vista previa. --apply para aplicar.'); return; }

  const file = `backup_brazo_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ brazo, porcion, prices }, null, 2));
  const b = db.batch();
  b.update(brazoRef, { name: VAI, unit: 'unidad', updatedAt: now });
  b.update(porcionRef, { name: `${VAI} porción`, portionOfProductName: VAI, updatedAt: now });
  b.set(c.collection('products').doc(chocoId), choco);
  b.set(c.collection('products').doc(chocoPorcionId), chocoPorcion);
  for (const p of prices) {
    const newId = p.productId === BRAZO ? chocoId : chocoPorcionId;
    const id = `${newId}_${p.priceListId}`;
    b.set(c.collection('productPrices').doc(id), { ...p, id, productId: newId, updatedAt: now });
  }
  b.update(c.collection('branches').doc(CALVARIO), { assignedProductIds: FieldValue.arrayUnion(chocoId) });
  for (const r of recipes) {
    const ref = c.collection('recipes').doc(r.root.id);
    b.set(ref, r.root);
    r.components.forEach((k) => b.set(ref.collection('components').doc(k.id), k));
    b.set(ref.collection('yields').doc(r.yieldDoc.id), r.yieldDoc);
  }
  await b.commit();
  console.log(`Respaldo: ${file}\nAplicado.`);
})().catch((e) => { console.error(e); process.exit(1); });
