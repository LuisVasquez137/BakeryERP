/**
 * Presentaciones de venta (7 nov 2026): el pan base queda en UNIDADES (se pide, se despacha, se
 * cuenta y se cuesta por unidad) y la bolsa/cajita es un producto aparte que solo vende: lleva
 * `stockFromProductId` + `stockUnitsPerSale` y al cobrarse descuenta N unidades del base.
 *
 * Qué hace por cada pan:
 *  - Base: unidad "unidad", precio suelto nuevo (también el override de "Cliente final").
 *    Su costo promedio por sucursal pasa a costo por UNIDAD (÷ N): el despacho ya entraba
 *    unidades valuadas como bolsa (8.80 cada pan). La EXISTENCIA no se toca: venía mezclada
 *    (la planta Calvario la tiene en unidades, otras tiendas contaban bolsas) y no hay forma
 *    honesta de convertirla; la corrige el conteo en unidades de esa noche.
 *  - Presentaciones nuevas: copia del base (foto, categoría) con su precio y sus unidades.
 *  - Productos que ya eran la cajita/caja/bolsa por separado: se vuelven presentación del base
 *    (conservan id e historial); su existencia queda en 0 con un AJUSTE (esas cajitas son
 *    chiquiadores en el estante: entran al base con el conteo).
 *  - "Pan De Hamburguesa Grande Unidad": se desactiva (el base ya se vende suelto).
 *
 * Después hay que contar esos panes EN UNIDADES (las bolsas y cajitas abiertas también) en cada
 * sucursal y ajustarlos desde Inventario de tienda → Ajustar: es un arranque, no una merma.
 *
 * Uso: node migrate-sale-presentations.js            (solo muestra lo que haría)
 *      node migrate-sale-presentations.js --apply    (respalda y escribe)
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const base = db.collection('companies').doc(COMPANY);
const RETAIL_LIST = 'piPwgHAmu5wkj8CSBgQR'; // Cliente final
const RETAIL_LIST_NAME = 'Cliente final';
const NOW = Date.now();

// unitsInStock = cuántas unidades representa hoy 1 en su inventario (la bolsa de 5 = 5).
const PLAN = [
  {
    baseId: 'e8d47cc6c46e7855e58dc8c2222a8bf9', loosePrice: 2.25, unitsInStock: 5,
    newPresentations: [{ name: 'Pan de hamburguesa grande (bolsa x5)', unit: 'bolsa', units: 5, price: 11 }],
    deactivate: ['51a04794ee9610e6592ddf3b7955d747'], // Pan De Hamburguesa Grande Unidad
  },
  {
    baseId: 'eaf378e85af527e8a22e88b05241ab06', loosePrice: 2.0, unitsInStock: 5,
    newPresentations: [{ name: 'Pan de hamburguesa pequeño (bolsa x5)', unit: 'bolsa', units: 5, price: 9.5 }],
  },
  {
    baseId: 'edfbba5616163114be7975b4ec0f1f0d', loosePrice: 2.25, unitsInStock: 5,
    newPresentations: [{ name: 'Torito grande (bolsa x5)', unit: 'bolsa', units: 5, price: 11 }],
  },
  {
    baseId: '0ca5068d47406ce7424c6d374aa4ff90', loosePrice: 2.0, unitsInStock: 5,
    newPresentations: [{ name: 'Torito pequeño (bolsa x5)', unit: 'bolsa', units: 5, price: 9.5 }],
  },
  {
    baseId: '150188c555145fbb151b7e608f596a6e', loosePrice: 0.6, unitsInStock: 5, onlyPacks: true,
    newPresentations: [{ name: 'Chiquiadores (bolsa x5)', unit: 'bolsa', units: 5, price: 3 }],
    convert: [{ id: '8bb9c2abb571829e6bf41e671af1b0e0', name: 'Chiquiadores (cajita x15)', unit: 'cajita', units: 15, price: 10 }],
  },
  {
    baseId: '779fdb82f6ad27b9bc79f7d81c008dda', loosePrice: 0.6, unitsInStock: 5, onlyPacks: true,
    newPresentations: [{ name: 'Galletas de mantequilla (bolsa x5)', unit: 'bolsa', units: 5, price: 3 }],
    convert: [{ id: 'ee40939d42d448993bdae48f3c94e9ef', name: 'Galletas de mantequilla (cajita x15)', unit: 'cajita', units: 15, price: 10 }],
  },
  {
    baseId: '7a47aec91c77f5a52bd79202ae273920', loosePrice: 0.6, unitsInStock: 5, onlyPacks: true,
    newPresentations: [
      { name: 'Espumillas (bolsa x5)', unit: 'bolsa', units: 5, price: 3 },
      { name: 'Espumillas (cajita x13)', unit: 'cajita', units: 13, price: 10 },
    ],
  },
  {
    // Ya se vende por unidad: solo se le agrega la bolsa con descuento.
    baseId: '7f78bc04e58b101e2be7abf57eef8415', loosePrice: 1.5, unitsInStock: 1,
    newPresentations: [{ name: 'Piedras (4 por Q5)', unit: 'bolsa', units: 4, price: 5 }],
  },
  {
    // No había rosquita suelta: se crea el base y la bolsa que existía pasa a ser su presentación.
    createBase: { fromId: '4d5a31eb3e3a1b0a419626df877a4a98', name: 'Rosquitas de panela', loosePrice: 1 },
    convert: [{ id: '4d5a31eb3e3a1b0a419626df877a4a98', name: 'Rosquitas de panela (bolsa x5)', unit: 'bolsa', units: 5, price: 5 }],
  },
];

const CLEAR_PRODUCTION = {
  unitsPerTray: 0, rawWeightGrams: null, isMadeForStock: false, plantStockMinimum: 0,
  decorationPreparationIds: [], decorationPreparationNames: [], decorationIngredientIds: [],
  decorationIngredientNames: [], decorationGramsPerUnit: [],
  doughFillingRecipeIds: [], doughFillingRecipeNames: [], doughFillingRawWeightGrams: [],
  transformFromProductId: '', transformFromProductName: '', transformYield: 0,
  portionOfProductId: '', portionOfProductName: '', portionsPerWhole: 0, barcode: '',
  soldOnlyInPacks: false,
};

const round = (v, d = 6) => Math.round(v * 10 ** d) / 10 ** d;
const backup = { products: {}, finishedStocks: {}, productPrices: {} };
const ops = [];
const log = (...a) => console.log(...a);

async function getProduct(id) {
  const snap = await base.collection('products').doc(id).get();
  if (!snap.exists) throw new Error(`No existe el producto ${id}`);
  backup.products[id] = snap.data();
  return snap.data();
}

async function stocksOf(productId) {
  const snaps = (await base.collection('finishedStocks').where('productId', '==', productId).get()).docs;
  snaps.forEach((d) => { backup.finishedStocks[d.id] = d.data(); });
  return snaps.map((d) => d.data());
}

function movement(stock, productId, productName, qty, unitCost, reason) {
  const ref = base.collection('finishedMovements').doc();
  return {
    ref,
    data: {
      id: ref.id, productId, productName, branchId: stock.branchId, branchName: stock.branchName,
      type: 'AJUSTE', quantity: round(qty), unitPriceAtMovement: round(unitCost),
      referenceType: 'ADJUSTMENT', referenceId: '', reason,
      createdByUserId: 'script', createdByUserName: 'Cambio a presentaciones', createdAt: NOW,
    },
  };
}

function setPrice(productId, productName, price) {
  const id = `${productId}_${RETAIL_LIST}`;
  ops.push({
    ref: base.collection('productPrices').doc(id),
    data: { id, productId, priceListId: RETAIL_LIST, priceListName: RETAIL_LIST_NAME, unitPrice: price, updatedAt: NOW },
    merge: true, label: `precio ${productName} → Q${price}`,
  });
}

(async () => {
  // Respaldar overrides de precio de todo lo que se toca.
  const allPrices = (await base.collection('productPrices').get()).docs;

  for (const step of PLAN) {
    let baseId = step.baseId;
    let baseDoc;
    let baseStocks;
    if (step.createBase) {
      const src = await getProduct(step.createBase.fromId);
      const ref = base.collection('products').doc();
      baseId = ref.id;
      baseDoc = {
        ...src, ...CLEAR_PRODUCTION, id: baseId, name: step.createBase.name, unit: 'unidad',
        salePrice: step.createBase.loosePrice, stockFromProductId: '', stockFromProductName: '',
        stockUnitsPerSale: 0, createdAt: NOW, updatedAt: NOW,
      };
      ops.push({ ref, data: baseDoc, label: `crear base «${baseDoc.name}» Q${baseDoc.salePrice}` });
      setPrice(baseId, baseDoc.name, step.createBase.loosePrice);
      baseStocks = [];
    } else {
      baseDoc = await getProduct(baseId);
      baseStocks = await stocksOf(baseId);
      ops.push({
        ref: base.collection('products').doc(baseId),
        data: { unit: 'unidad', salePrice: step.loosePrice, soldOnlyInPacks: !!step.onlyPacks, updatedAt: NOW }, merge: true,
        label: `base «${baseDoc.name}»: ${baseDoc.unit} Q${baseDoc.salePrice} → unidad Q${step.loosePrice}${step.onlyPacks ? ' (no se vende suelto)' : ''}`,
      });
      setPrice(baseId, baseDoc.name, step.loosePrice);
    }
    const n = step.unitsInStock || 1;

    // Lo que entra al base por sucursal (conversión propia + lo que traen las cajitas).
    const byBranch = new Map(); // branchId -> {branchId, branchName, qty, avg, addQty, reasons[]}
    baseStocks.forEach((s) => byBranch.set(s.branchId, {
      branchId: s.branchId, branchName: s.branchName, qty: s.currentStock || 0, avg: s.avgUnitCost || 0,
      exists: true, addQty: 0, reasons: [],
    }));
    const entry = (s) => {
      if (!byBranch.has(s.branchId)) {
        byBranch.set(s.branchId, { branchId: s.branchId, branchName: s.branchName, qty: 0, avg: 0, exists: false, addQty: 0, reasons: [] });
      }
      return byBranch.get(s.branchId);
    };
    if (n !== 1) {
      byBranch.forEach((e) => {
        e.newAvg = e.avg / n;
        e.reasons.push(`costo por unidad ÷${n}`);
      });
    }

    for (const p of step.newPresentations || []) {
      const ref = base.collection('products').doc();
      const data = {
        ...baseDoc, ...CLEAR_PRODUCTION, id: ref.id, name: p.name, unit: p.unit, salePrice: p.price,
        active: true, stockFromProductId: baseId, stockFromProductName: baseDoc.name,
        stockUnitsPerSale: p.units, createdAt: NOW, updatedAt: NOW,
      };
      ops.push({ ref, data, label: `crear presentación «${p.name}» = ${p.units} u. a Q${p.price}` });
      setPrice(ref.id, p.name, p.price);
    }

    for (const c of step.convert || []) {
      const old = await getProduct(c.id);
      ops.push({
        ref: base.collection('products').doc(c.id),
        data: {
          ...CLEAR_PRODUCTION, name: c.name, unit: c.unit, salePrice: c.price, active: true,
          stockFromProductId: baseId, stockFromProductName: baseDoc.name, stockUnitsPerSale: c.units, updatedAt: NOW,
        },
        merge: true, label: `«${old.name}» → presentación «${c.name}» = ${c.units} u. de ${baseDoc.name} a Q${c.price}`,
      });
      setPrice(c.id, c.name, c.price);
      for (const s of await stocksOf(c.id)) {
        const q = s.currentStock || 0;
        if (q === 0) continue;
        ops.push({
          ref: base.collection('finishedStocks').doc(`${s.branchId}_${c.id}`),
          data: { currentStock: 0, updatedAt: NOW }, merge: true,
          label: `  ${s.branchName}: ${old.name} ${q} → 0 (se cuentan como ${baseDoc.name} sueltos)`,
        });
        const mv = movement(s, c.id, c.name, -q, s.avgUnitCost || 0, `Ahora es presentación de ${baseDoc.name}: se cuenta en unidades`);
        ops.push({ ...mv, label: null });
      }
    }

    // Escribir el base por sucursal.
    byBranch.forEach((e) => {
      if (e.addQty === 0 && e.newAvg === undefined) return;
      const newQty = round(e.qty + e.addQty);
      const newAvg = round(e.newAvg !== undefined ? e.newAvg : e.avg);
      ops.push({
        ref: base.collection('finishedStocks').doc(`${e.branchId}_${baseId}`),
        data: {
          id: `${e.branchId}_${baseId}`, branchId: e.branchId, branchName: e.branchName, productId: baseId,
          productName: baseDoc.name, currentStock: newQty, avgUnitCost: newAvg, updatedAt: NOW,
        },
        merge: true,
        label: `  ${e.branchName}: ${baseDoc.name} existencia ${newQty} (sin tocar), costo Q${round(e.avg, 2)} → Q${round(newAvg, 2)}`,
      });
      if (e.addQty !== 0) {
        const mv = movement(e, baseId, baseDoc.name, e.addQty, newAvg, `Cambio a unidades: ${e.reasons.join(', ')}`);
        ops.push({ ...mv, label: null });
      }
    });

    for (const id of step.deactivate || []) {
      const d = await getProduct(id);
      ops.push({ ref: base.collection('products').doc(id), data: { active: false, updatedAt: NOW }, merge: true, label: `desactivar «${d.name}»` });
    }
  }

  const touched = new Set(Object.keys(backup.products));
  allPrices.filter((d) => touched.has(d.data().productId)).forEach((d) => { backup.productPrices[d.id] = d.data(); });

  ops.filter((o) => o.label).forEach((o) => log(o.label));
  log(`\n${ops.length} escrituras.`);

  const drafts = (await base.collection('breadCounts').where('status', '==', 'DRAFT').get()).docs
    .map((d) => d.data()).filter((c) => c.countDate >= '2026-11-05');
  if (drafts.length) log(`Ojo: conteos abiertos recientes: ${drafts.map((c) => `${c.branchName} ${c.countDate}`).join(', ')}`);

  if (!APPLY) { log('\nSolo vista previa. Con --apply se respalda y se escribe.'); return; }

  const file = `backup_presentaciones_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  log(`Respaldo: ${file}`);
  for (let i = 0; i < ops.length; i += 400) {
    const batch = db.batch();
    ops.slice(i, i + 400).forEach((o) => (o.merge ? batch.set(o.ref, o.data, { merge: true }) : batch.set(o.ref, o.data)));
    await batch.commit();
  }
  log('Listo.');
})().catch((e) => { console.error(e); process.exit(1); });
