/**
 * Trenzas navideñas de jamón y queso (18 dic 2026). El producto ya existía ("Trenzas Navideñas
 * Medianas", Q18) pero sin receta ni planta: se hacía en Bombero y entraba por ajuste.
 *
 *  - Receta por peso: 2,500 g de harina → 4,695 g de masa → 20 trenzas. Mínimo = media receta.
 *  - Relleno y barniz como adornos de insumo del producto (total ÷ 20), igual que los demás panes.
 *  - Crea los insumos que faltaban, sin precio ni existencia: entran con la primera compra.
 *  - Asignada a Bombero (así la piden todas las sucursales) y excluida del Turno noche.
 *
 * Al terminar la temporada: desactivar el producto y la receta.
 *
 * Uso: node create-trenzas-navidenas-2026-12-18.js            (vista previa)
 *      node create-trenzas-navidenas-2026-12-18.js --apply    (respalda y escribe)
 */
const crypto = require('crypto');
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD'); // Sabropan
const TRENZA = 'bbdb84f301418d4cc5822eba2f012a47';
const BOMBERO = '47824fd8d75f146b360080b66951ae99';
const NOCHE = '9FsFlw9rRqv74Ysut4n6';
const DIA = 'sMp832r350VNXxszeDyQ';
const PIECES = 20;
const RECIPE_NAME = 'Trenzas navideñas de jamón y queso';
const G = { lb: 453.592, oz: 28.3495, gr: 1 };
const hex = (n) => crypto.randomBytes(n).toString('hex');
const now = Date.now();

// [insumo, gramos de una receta, unidad en que se escribe]
const DOUGH = [
  ['e6d49ab2af5ceb939c7c18dbd3d7fbd6', 2500, 'lb'], // Harina Dura Super Dama Naranja
  ['29d05a2f8dddb7877908d715b5e36e0c', 1250, 'oz'], // Leche entera Foremost
  ['c75af046b4548d2c2ac48d18a38582b3', 250, 'oz'], // Azucar
  ['93e744baa43a42a3a10e5b470cbba7d6', 300, 'oz'], // Margarina Capullo (la que usa Bombero)
  ['2fcb5d9a3fc01bfaffd01e89745dc440', 250, 'unidad'], // Huevos: 5 de 50 g
  ['ad8e038cf65944d058208bcc3ae9aaa4', 100, 'oz'], // Levadura
  ['5d8aa6a30f626e4543cd3022dc73c333', 45, 'oz'], // Sal
];
const newIng = (name, category, isPerishable) => ({
  id: hex(16), name, category, usage: 'PRODUCTION', barcode: '', allowedUnits: ['lb', 'oz', 'gr'],
  unitWeightGrams: 0, stockAlert: null, isPerishable, tracksStock: true, notes: null, active: true,
  createdAt: now, updatedAt: now,
});
const JAMON = newIng('Jamón (planta)', 'Otros', true);
// El "Queso mozarella" que ya existe es del restaurante: suministro por bolsa, sin existencias.
const MOZZA = newIng('Queso mozzarella (planta)', 'Lácteos', true);
const CHEDDAR = newIng('Queso cheddar', 'Lácteos', true);
const MOSTAZA = newIng('Mostaza suave', 'Otros', false);
const PEREJIL = newIng('Perejil seco', 'Especias y Saborizantes', false);
const CREATED = [JAMON, MOZZA, CHEDDAR, MOSTAZA, PEREJIL];
// [insumo, gramos para toda la receta]
const EXTRAS = [
  [JAMON.id, 1500], [MOZZA.id, 1200], [CHEDDAR.id, 400], [MOSTAZA.id, 100],
  ['793382bad391f0ef2cd5c89f60569c95', 300], // Queso Crema Granel
  ['2fcb5d9a3fc01bfaffd01e89745dc440', 150], // barniz: 3 huevos
  ['29d05a2f8dddb7877908d715b5e36e0c', 45], // barniz: leche
  ['7a6c41cd7f7be646a617533f9637f236', 30], // Ajonjolí descortezado (el que hay en Bombero)
  [PEREJIL.id, 10],
];

(async () => {
  const get = async (col, id) => (await c.collection(col).doc(id).get()).data();
  const ingredients = new Map((await c.collection('ingredients').get()).docs.map((d) => [d.id, d.data()]));
  const dup = [...ingredients.values()].filter((i) => CREATED.some((n) => n.name.toLowerCase() === i.name.trim().toLowerCase()));
  if (dup.length) throw new Error(`Ya existen: ${dup.map((i) => i.name).join(', ')}`);
  CREATED.forEach((i) => ingredients.set(i.id, i));
  const recipes = (await c.collection('recipes').get()).docs;
  for (const r of recipes) {
    if (r.data().name === RECIPE_NAME) throw new Error('La receta ya existe');
    if (!(await r.ref.collection('yields').where('productId', '==', TRENZA).get()).empty) throw new Error(`Ya sale de ${r.data().name}`);
  }
  const product = await get('products', TRENZA);
  const night = await get('productionShifts', NOCHE);
  const day = await get('productionShifts', DIA);
  const branch = await get('branches', BOMBERO);
  if (night.branchId !== BOMBERO || day.branchId !== BOMBERO) throw new Error('Turnos inesperados');
  if ((day.excludedProductIds || []).includes(TRENZA)) throw new Error('El turno de día la tiene excluida');

  const flour = DOUGH[0][1];
  const doughTotal = DOUGH.reduce((s, d) => s + d[1], 0);
  const rawWeight = doughTotal / PIECES;
  const components = DOUGH.map(([id, grams, unit], order) => {
    const ing = ingredients.get(id);
    if (!ing.allowedUnits.includes(unit)) throw new Error(`${ing.name} no admite ${unit}`);
    const qty = unit === 'unidad' ? grams / ing.unitWeightGrams : Math.round((grams / G[unit]) * 10000) / 10000;
    return {
      id: hex(8), stageId: '', ingredientId: id, ingredientName: ing.name, ingredientUnit: unit,
      percentage: (grams / flour) * 100, inputQuantity: qty, productId: '', productName: '', section: '',
      deductsFromStock: true, eggPart: '', isBase: order === 0, order,
    };
  });
  // 0.1 g menos que la mitad exacta: si no, pedir justo 10 podría avisar por redondeo.
  const minFlour = flour / 2 - 0.1;
  const flourFor10 = (10 * rawWeight * 100) / components.reduce((s, x) => s + x.percentage, 0);
  if (flourFor10 < minFlour) throw new Error('10 trenzas no llegan al mínimo');
  const recipeId = hex(16);
  const recipe = {
    id: recipeId, name: RECIPE_NAME, description: 'Producto de temporada navideña', category: 'Pan Principal',
    inputMode: 'WEIGHT', stageCount: 0, yieldCount: 1,
    notes: 'Una receta = 20 trenzas pequeñas: dividir la masa y el relleno en 20. Mínimo media receta (10).',
    minBatchFlourGrams: minFlour, kneadingTimeSeconds: 0, batchYield: 0, batchUnitName: '', batchProportional: false,
    orderByBatch: false, kneadInParts: false, maxKneadFlourGrams: 0, active: true, createdAt: now, updatedAt: now,
  };
  const n = EXTRAS.length;
  const productPatch = {
    rawWeightGrams: rawWeight,
    decorationPreparationIds: Array(n).fill(''), decorationPreparationNames: Array(n).fill(''),
    decorationIngredientIds: EXTRAS.map((e) => e[0]),
    decorationIngredientNames: EXTRAS.map((e) => ingredients.get(e[0]).name),
    decorationGramsPerUnit: EXTRAS.map((e) => e[1] / PIECES),
    decorationUnitsPerProduct: Array(n).fill(0), decorationPiecesPerUnit: Array(n).fill(0),
    updatedAt: now,
  };

  console.log(`RECETA ${recipe.name}: masa ${doughTotal} g, ${PIECES} trenzas, mínimo ${minFlour} g de harina (10 trenzas = ${flourFor10.toFixed(2)} g)`);
  components.forEach((x) => console.log(`  ${x.ingredientName}: ${x.inputQuantity} ${x.ingredientUnit} (${x.percentage.toFixed(2)}%)`));
  console.log(`PRODUCTO ${product.name}: masa por pieza ${product.rawWeightGrams} → ${rawWeight} g; adornos antes: ${(product.decorationIngredientIds || []).length}`);
  EXTRAS.forEach((e, i) => console.log(`  ${productPatch.decorationIngredientNames[i]}: ${productPatch.decorationGramsPerUnit[i]} g c/u`));
  console.log('INSUMOS NUEVOS:', CREATED.map((i) => i.name).join(', '));
  console.log(`ASIGNAR a ${branch.name}; EXCLUIR de ${night.name}; queda en ${day.name}`);
  if (!APPLY) { console.log('\nVista previa: no se escribió nada.'); return; }

  const file = path.join(__dirname, `backup_trenzas_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify({ product, night, branchAssigned: branch.assignedProductIds, createdRecipeId: recipeId, createdIngredientIds: CREATED.map((i) => i.id) }, null, 1));
  console.log('Respaldo:', file);
  const b = db.batch();
  CREATED.forEach((i) => b.set(c.collection('ingredients').doc(i.id), i));
  const rRef = c.collection('recipes').doc(recipeId);
  b.set(rRef, recipe);
  components.forEach((x) => b.set(rRef.collection('components').doc(x.id), x));
  const y = { id: hex(8), productId: TRENZA, productName: product.name, unitsPerBatch: 0 };
  b.set(rRef.collection('yields').doc(y.id), y);
  b.update(c.collection('products').doc(TRENZA), productPatch);
  b.update(c.collection('branches').doc(BOMBERO), { assignedProductIds: FieldValue.arrayUnion(TRENZA) });
  b.update(c.collection('productionShifts').doc(NOCHE), { excludedProductIds: FieldValue.arrayUnion(TRENZA), updatedAt: now });
  await b.commit();
  console.log('Aplicado. Receta', recipeId);
})().catch((e) => { console.error(e.message); process.exit(1); });
