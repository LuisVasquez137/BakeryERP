/**
 * Galletas de jengibre (2 dic 2026). Una sola masa, cuatro tamaños + la bolsita de pequeñas.
 * Mismo molde que "Galletas de mantequilla": la pequeña es la galleta suelta y la bolsita es una
 * presentación de venta que baja 5 pequeñas del inventario (stockFromProductId).
 *
 *  - Galleta de jengibre pequeña ......... unidad  Q1.25 (se vende suelta y en bolsita)
 *  - Galleta de jengibre (bolsita x5) .... bolsa   Q6.00 → baja 5 pequeñas
 *  - Galleta de jengibre mediana ......... unidad  Q4.00
 *  - Jengi (muñeco mediano) .............. unidad  Q6.00
 *  - Jengi grande (con gomitas) .......... unidad  Q7.00
 *
 * Categoría Repostería, para existencia, precio en "Cliente final" y asignadas a Calvario (como
 * las de mantequilla). Sin foto ni receta: eso se agrega desde la app.
 *
 * Uso: node create-galleta-jengibre-2026-12-02.js            (vista previa)
 *      node create-galleta-jengibre-2026-12-02.js --apply
 */
const crypto = require('crypto');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD'); // Sabropan
const RETAIL_LIST = { id: 'piPwgHAmu5wkj8CSBgQR', name: 'Cliente final' };
const CALVARIO = '53c294ebcae3b67508c3ddb786c01324';
const hex = (n) => crypto.randomBytes(n).toString('hex');
const now = Date.now();

const BASE = {
  category: 'Repostería', description: '', active: true, isInHouseProduced: true, decorations: [],
  unitsPerTray: 0, rawWeightGrams: null, isMadeForStock: true, plantStockMinimum: 0,
  decorationPreparationIds: [], decorationPreparationNames: [], decorationIngredientIds: [],
  decorationIngredientNames: [], decorationGramsPerUnit: [],
  doughFillingRecipeIds: [], doughFillingRecipeNames: [], doughFillingRawWeightGrams: [],
  transformFromProductId: '', transformFromProductName: '', transformYield: 0,
  portionOfProductId: '', portionOfProductName: '', portionsPerWhole: 0, barcode: '',
  soldOnlyInPacks: false, stockFromProductId: '', stockFromProductName: '', stockUnitsPerSale: 0,
  createdAt: now, updatedAt: now,
};

const smallId = hex(16);
const SMALL = 'Galleta de jengibre pequeña';
const products = [
  { ...BASE, id: smallId, name: SMALL, unit: 'unidad', salePrice: 1.25 },
  {
    ...BASE, id: hex(16), name: 'Galleta de jengibre (bolsita x5)', unit: 'bolsa', salePrice: 6,
    isMadeForStock: false, stockFromProductId: smallId, stockFromProductName: SMALL, stockUnitsPerSale: 5,
  },
  { ...BASE, id: hex(16), name: 'Galleta de jengibre mediana', unit: 'unidad', salePrice: 4 },
  { ...BASE, id: hex(16), name: 'Jengi (muñeco mediano)', unit: 'unidad', salePrice: 6 },
  { ...BASE, id: hex(16), name: 'Jengi grande (con gomitas)', unit: 'unidad', salePrice: 7 },
];
// La bolsita no se produce: sale de las pequeñas. Solo los panes del horno van a la planta.
const toCalvario = products.filter((p) => !p.stockFromProductId).map((p) => p.id);

(async () => {
  const existing = (await c.collection('products').get()).docs.map((d) => d.data())
    .filter((p) => /jengi/i.test(p.name));
  if (existing.length) {
    console.log('Ya existen:', existing.map((p) => p.name).join(', '));
    process.exit(1);
  }
  products.forEach((p) => console.log(`- ${p.name}: ${p.unit} Q${p.salePrice.toFixed(2)}${p.stockFromProductId ? ` (baja ${p.stockUnitsPerSale} × ${SMALL})` : ''}${toCalvario.includes(p.id) ? ', Calvario' : ''}`));
  if (!APPLY) { console.log('\nVista previa: no se escribió nada. Con --apply escribe.'); return; }

  const b = db.batch();
  for (const p of products) {
    b.set(c.collection('products').doc(p.id), p);
    const priceId = `${p.id}_${RETAIL_LIST.id}`;
    b.set(c.collection('productPrices').doc(priceId), {
      id: priceId, productId: p.id, priceListId: RETAIL_LIST.id, priceListName: RETAIL_LIST.name,
      unitPrice: p.salePrice, updatedAt: now,
    });
  }
  b.update(c.collection('branches').doc(CALVARIO), { assignedProductIds: FieldValue.arrayUnion(...toCalvario) });
  await b.commit();
  console.log('\nCreados:');
  products.forEach((p) => console.log(`  ${p.id}  ${p.name}`));
})().catch((e) => { console.error(e); process.exit(1); });
