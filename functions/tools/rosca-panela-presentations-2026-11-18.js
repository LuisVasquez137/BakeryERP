/**
 * Rosca de panela por receta (18 nov 2026). De una receta salen 300 roscas grandes o 600
 * rosquitas; después se embolsan. Hasta hoy la rosca grande era un producto en "bolsa" (Q15) y
 * la receta listaba 4 "tipos de producto" cuando son 2 panes y 2 bolsas.
 *
 * Qué hace:
 *  - Rosca de panela (grande): pasa a UNIDADES (como las presentaciones del 9 nov). No se vende
 *    suelta (soldOnlyInPacks). Su existencia SÍ se convierte: todas sus ventas eran de 1 a Q15,
 *    o sea que lo que hay contado son bolsas de 14 → ×14, y el costo promedio ÷14. Queda un
 *    AJUSTE en el Kardex con la diferencia. El mínimo de la planta (5 bolsas) pasa a 70.
 *  - Bolsas nuevas de la grande: "Rosca de panela (bolsa x14)" a Q15 y
 *    "Rosca de panela (bolsa x16)" a Q14 (la del mayorista). En la lista "roscas" la de 16
 *    lleva precio fijo Q14: sin él, el escalón Q14 → Q10.50 de esa lista se la bajaría.
 *  - Rosquitas de panela (pequeña): "para existencia" y asignada a Calvario, igual que la
 *    grande, para que salga en el pedido de Calvario junto a la grande (½ + ½ receta).
 *    "Roca De Panela Bolsa 16 Unidades" se renombra a "Rosquitas de panela (bolsa x16)".
 *  - Receta "Rosca De Panela": quita las 2 bolsas de "Tipos de productos que genera"
 *    (las bolsas no salen del horno, salen del pan suelto) y deja 300 / 600.
 *
 * Correrlo con las cajas cerradas: una caja que venda "Rosca de panela" en medio del cambio le
 * bajaría 1 rosca en vez de una bolsa.
 *
 * Uso: node rosca-panela-presentations-2026-11-18.js            (solo muestra lo que haría)
 *      node rosca-panela-presentations-2026-11-18.js --apply    (respalda y escribe)
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const base = db.collection('companies').doc(COMPANY);
const NOW = Date.now();

const RETAIL_LIST = { id: 'piPwgHAmu5wkj8CSBgQR', name: 'Cliente final' };
const ROSCAS_LIST = { id: 'ae738b5e9e6f08374ea46fd60314b3a9', name: 'roscas' };
const CALVARIO = '53c294ebcae3b67508c3ddb786c01324';
const RECIPE = 'dd1f1c6de7c12112bd7b57cc09290965';

const GRANDE = '8daefe90edfd80cc3b12534c26f3f012';
const ROSQUITAS = 'f6cOhdQd4G7IUSXgbEEL';
const ROSQUITAS_X16 = '066f4d9971a6c078a2ab93a202c4fc46';
const ROSQUITAS_X5 = '4d5a31eb3e3a1b0a419626df877a4a98';

const BAG = 14; // lo que hoy está contado como 1 "Rosca de panela" son 14 roscas
const LOOSE_PRICE = Math.round((15 / BAG) * 100) / 100; // referencia; no se vende suelta
const NEW_BAGS = [
  { name: 'Rosca de panela (bolsa x14)', units: 14, price: 15 },
  { name: 'Rosca de panela (bolsa x16)', units: 16, price: 14, fixedIn: ROSCAS_LIST },
];

const CLEAR_PRODUCTION = {
  unitsPerTray: 0, rawWeightGrams: null, isMadeForStock: false, plantStockMinimum: 0,
  decorationPreparationIds: [], decorationPreparationNames: [], decorationIngredientIds: [],
  decorationIngredientNames: [], decorationGramsPerUnit: [],
  doughFillingRecipeIds: [], doughFillingRecipeNames: [], doughFillingRawWeightGrams: [],
  transformFromProductId: '', transformFromProductName: '', transformYield: 0,
  portionOfProductId: '', portionOfProductName: '', portionsPerWhole: 0, barcode: '',
  soldOnlyInPacks: false, productionArea: '',
};

const round = (v, d = 6) => Math.round(v * 10 ** d) / 10 ** d;
const backup = { products: {}, finishedStocks: {}, productPrices: {}, recipeYields: {}, recipe: null, calvarioAssigned: null };
const ops = []; // { ref, data, merge?, delete?, label }
const log = (...a) => console.log(...a);

async function product(id) {
  const s = await base.collection('products').doc(id).get();
  if (!s.exists) throw new Error(`No existe el producto ${id}`);
  backup.products[id] = s.data();
  return s.data();
}

async function setPrice(productId, productName, price, list) {
  const id = `${productId}_${list.id}`;
  const prev = await base.collection('productPrices').doc(id).get();
  if (prev.exists) backup.productPrices[id] = prev.data();
  ops.push({
    ref: base.collection('productPrices').doc(id),
    data: { id, productId, priceListId: list.id, priceListName: list.name, unitPrice: price, updatedAt: NOW },
    merge: true, label: `precio ${productName} en «${list.name}» → Q${price}`,
  });
}

(async () => {
  const grande = await product(GRANDE);
  const rosquitas = await product(ROSQUITAS);
  await product(ROSQUITAS_X16);
  await product(ROSQUITAS_X5);
  if (grande.unit !== 'bolsa') throw new Error(`«${grande.name}» ya no está en bolsa (${grande.unit}): ¿ya se corrió?`);

  // 1. Rosca grande a unidades.
  ops.push({
    ref: base.collection('products').doc(GRANDE),
    data: {
      unit: 'unidad', salePrice: LOOSE_PRICE, soldOnlyInPacks: true,
      plantStockMinimum: (grande.plantStockMinimum || 0) * BAG, updatedAt: NOW,
    },
    merge: true,
    label: `«${grande.name}»: bolsa Q${grande.salePrice} → unidad (Q${LOOSE_PRICE} de referencia, solo en bolsa), mínimo ${grande.plantStockMinimum} → ${(grande.plantStockMinimum || 0) * BAG}`,
  });
  await setPrice(GRANDE, grande.name, LOOSE_PRICE, RETAIL_LIST);

  // 2. Existencia y costo de la grande: bolsas → roscas (en transacción al aplicar).
  const stocks = (await base.collection('finishedStocks').where('productId', '==', GRANDE).get()).docs;
  stocks.forEach((d) => { backup.finishedStocks[d.id] = d.data(); });
  const stockPlan = stocks.map((d) => ({ ref: d.ref, ...d.data() }));
  stockPlan.forEach((s) => log(`  existencia ${s.branchName}: ${s.currentStock} bolsas → ${round((s.currentStock || 0) * BAG)} roscas, costo Q${round(s.avgUnitCost || 0, 2)} → Q${round((s.avgUnitCost || 0) / BAG, 4)}`));

  // 3. Bolsas nuevas de la grande.
  for (const b of NEW_BAGS) {
    const ref = base.collection('products').doc();
    ops.push({
      ref,
      data: {
        ...grande, ...CLEAR_PRODUCTION, id: ref.id, name: b.name, unit: 'bolsa', salePrice: b.price,
        active: true, stockFromProductId: GRANDE, stockFromProductName: grande.name,
        stockUnitsPerSale: b.units, createdAt: NOW, updatedAt: NOW,
      },
      label: `crear «${b.name}» = ${b.units} roscas a Q${b.price}`,
    });
    await setPrice(ref.id, b.name, b.price, RETAIL_LIST);
    if (b.fixedIn) await setPrice(ref.id, b.name, b.price, b.fixedIn);
  }

  // 4. Rosquitas: para existencia + Calvario; renombrar la bolsa de 16.
  ops.push({
    ref: base.collection('products').doc(ROSQUITAS),
    data: { isMadeForStock: true, updatedAt: NOW }, merge: true,
    label: `«${rosquitas.name}»: para existencia`,
  });
  const calvario = (await base.collection('branches').doc(CALVARIO).get()).data();
  backup.calvarioAssigned = calvario.assignedProductIds || [];
  if (!(calvario.assignedProductIds || []).includes(ROSQUITAS)) {
    ops.push({
      ref: base.collection('branches').doc(CALVARIO),
      data: { assignedProductIds: FieldValue.arrayUnion(ROSQUITAS), updatedAt: NOW }, merge: true,
      label: `Calvario: asignar «${rosquitas.name}»`,
    });
  }
  ops.push({
    ref: base.collection('products').doc(ROSQUITAS_X16),
    data: { name: 'Rosquitas de panela (bolsa x16)', updatedAt: NOW }, merge: true,
    label: 'renombrar «Roca De Panela Bolsa 16 Unidades» → «Rosquitas de panela (bolsa x16)»',
  });

  // 5. Receta: solo los dos panes.
  const recipeRef = base.collection('recipes').doc(RECIPE);
  backup.recipe = (await recipeRef.get()).data();
  const yields = (await recipeRef.collection('yields').get()).docs;
  yields.forEach((y) => { backup.recipeYields[y.id] = y.data(); });
  let kept = 0;
  for (const y of yields) {
    const v = y.data();
    if (v.productId === ROSQUITAS_X16 || v.productId === ROSQUITAS_X5) {
      ops.push({ ref: y.ref, delete: true, label: `receta: quitar «${v.productName}»` });
    } else if (v.productId === GRANDE) {
      kept++;
      ops.push({ ref: y.ref, data: { unitsPerBatch: 300 }, merge: true, label: 'receta: Rosca de panela = 300 por receta' });
    } else {
      kept++;
    }
  }
  ops.push({ ref: recipeRef, data: { yieldCount: kept, updatedAt: NOW }, merge: true, label: `receta: yieldCount ${backup.recipe.yieldCount} → ${kept}` });

  ops.forEach((o) => log(`- ${o.label}`));
  if (!APPLY) { log('\nVista previa: no se escribió nada. Con --apply respalda y escribe.'); return; }

  const file = `${__dirname}/backup_rosca_panela_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  log(`respaldo: ${file}`);

  const batch = db.batch();
  ops.forEach((o) => {
    if (o.delete) batch.delete(o.ref);
    else if (o.merge) batch.set(o.ref, o.data, { merge: true });
    else batch.set(o.ref, o.data);
  });
  await batch.commit();
  log('productos, precios, receta y Calvario: escrito');

  // Existencia: se lee y escribe dentro de la transacción (una venta en medio no se pierde).
  for (const s of stockPlan) {
    await db.runTransaction(async (tx) => {
      const cur = (await tx.get(s.ref)).data();
      const before = cur.currentStock || 0;
      const after = round(before * BAG);
      const unitCost = round((cur.avgUnitCost || 0) / BAG);
      tx.update(s.ref, { currentStock: after, avgUnitCost: unitCost, updatedAt: NOW });
      if (before !== 0) {
        const mref = base.collection('finishedMovements').doc(`rosca_unidades_${s.branchId}`);
        tx.set(mref, {
          id: mref.id, productId: GRANDE, productName: grande.name, branchId: s.branchId, branchName: s.branchName,
          type: 'AJUSTE', quantity: round(after - before), unitPriceAtMovement: unitCost,
          referenceType: 'ADJUSTMENT', referenceId: '',
          reason: `Cambio a unidades: ${before} bolsas x${BAG} = ${after} roscas`,
          createdByUserId: 'script', createdByUserName: 'Rosca por unidad', createdAt: NOW,
        });
      }
      log(`  ${s.branchName}: ${before} → ${after}`);
    });
  }
  log('listo');
})().catch((e) => { console.error(e); process.exit(1); });
