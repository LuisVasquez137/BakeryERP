/**
 * Huevo (10 nov 2026, ver revision-huevos-nov2026.md): D1 + D2 + D6.
 *
 *  D1  El huevo se compra solo como insumo "Huevos". Al producto "Carton De Huevos" se le quitan
 *      sus presentaciones de compra ("1caja y media") y el proveedor único (si quedara, `suppliedBy`
 *      lo seguiría ofreciendo en la factura de Granja Azul). Al insumo se le agrega "Caja 12
 *      cartones" (360 u, Q407) junto a la "media caja" que ya tiene.
 *  D2  El cartón no tiene inventario propio (vende del insumo). El saldo de terminado que le
 *      quedó del arranque del POS se pone en 0 con un AJUSTE por la diferencia; era el que el
 *      conteo de la noche anotaba como merma.
 *  D6  Ventas de huevo que quedaron con costo 0 (unidad, medio cartón y cartones viejos): se les
 *      pone el costo del huevo vigente a la fecha de la venta × huevos por venta.
 *      Solo toca líneas con costAtSale = 0; las que ya tienen costo no cambian.
 *
 * Uso (desde functions/):  node tools/fix-huevos-nov2026.js [--apply]
 * En seco por defecto. Con --apply deja respaldo en tools/backup_huevos_*.json.
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const ING = '2fcb5d9a3fc01bfaffd01e89745dc440';        // insumo Huevos
const CART = '96a00cfc94c0024aa9e73e77b31db047';       // Carton De Huevos
const GRANJA = 'fc335bd8a39c76085bae18eb82930e30';     // Granja Azul
const NEW_FORMAT_ID = 'caja12cartones_granjaazul';
const POS_START = Date.parse('2026-10-25T06:00:00Z');

// Costo por huevo según la factura vigente a la fecha (compras de huevo registradas):
//   14 y 20 oct  media caja Q203.50 / 180  → caja Q407
//   30 oct       caja y media Q601.56 / 540 → caja Q401
//   10 nov       2 cajas Q814 → caja Q407 (sube Q6)
const EGG_COST = [
  { from: Date.parse('2026-10-30T23:59:00Z'), perEgg: 601.56 / 540 },
  { from: 0, perEgg: 203.5 / 180 },
];
const perEggAt = (t) => EGG_COST.find((x) => t >= x.from).perEgg;
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const day = (t) => new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ');
const q = (n) => 'Q' + n.toFixed(2);

(async () => {
  const backup = { products: {}, finishedStocks: {}, saleLines: {} };
  const now = Date.now();

  // ---------- D1
  const cartRef = c.collection('products').doc(CART);
  const cart = (await cartRef.get()).data();
  backup.products[CART] = cart;
  console.log('== D1 presentaciones');
  console.log(`  Cartón: quitar ${JSON.stringify(cart.purchaseFormatDescriptions)} (Q${cart.purchaseFormatPackageCosts}) y proveedor "${cart.supplierName}"`);
  const fmtRef = c.collection('ingredients').doc(ING).collection('purchaseFormats').doc(NEW_FORMAT_ID);
  const fmtExists = (await fmtRef.get()).exists;
  console.log(`  Huevos: ${fmtExists ? 'ya tiene' : 'agregar'} "Caja 12 cartones" · 360 unidad · Q407 · Granja Azul`);
  console.log(`  Cartón purchaseCost: ${cart.purchaseCost} → ${(407 / 12).toFixed(4)} (respaldo si la caja no lee el insumo)`);

  // ---------- D2
  console.log('\n== D2 inventario fantasma del cartón');
  const stocks = (await c.collection('finishedStocks').where('productId', '==', CART).get()).docs
    .filter((d) => Math.abs(Number(d.get('currentStock')) || 0) > 1e-9);
  stocks.forEach((d) => {
    backup.finishedStocks[d.id] = d.data();
    console.log(`  ${d.get('branchName')}: ${d.get('currentStock')} → 0`);
  });

  // ---------- D6
  console.log('\n== D6 ventas de huevo sin costo');
  const sales = (await c.collection('sales').where('createdAt', '>=', POS_START).get()).docs;
  console.log(`  revisando ${sales.length} ventas…`);
  const fixes = [];
  for (let i = 0; i < sales.length; i += 50) {
    const chunk = sales.slice(i, i + 50);
    const res = await Promise.all(chunk.map((s) => s.ref.collection('lines').where('linkedIngredientId', '==', ING).get()));
    res.forEach((snap, k) => snap.docs.forEach((l) => {
      if ((Number(l.get('costAtSale')) || 0) > 0) return;
      const t = ms(chunk[k].get('createdAt'));
      const per = Number(l.get('ingredientUnitsPerSale')) || 1;
      fixes.push({ ref: l.ref, t, branch: chunk[k].get('branchName') || chunk[k].get('branchId'),
        name: l.get('productName'), qty: Number(l.get('quantity')) || 0, cost: perEggAt(t) * per });
      backup.saleLines[l.ref.path] = l.data();
    }));
  }
  let total = 0;
  fixes.sort((a, b) => a.t - b.t).forEach((f) => {
    total += f.cost * f.qty;
    console.log(`  ${day(f.t)} ${f.branch} · ${f.qty} × ${f.name} · costo ${q(f.cost)} c/u`);
  });
  console.log(`  ${fixes.length} líneas, costo agregado ${q(total)}`);

  if (!APPLY) { console.log('\nEn seco. Correr con --apply para aplicar.'); return; }

  const file = path.join(__dirname, `backup_huevos_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log(`\nRespaldo: ${file}`);

  await cartRef.update({
    purchaseFormatIds: [], purchaseFormatDescriptions: [], purchaseFormatUnits: [],
    purchaseFormatSupplierIds: [], purchaseFormatSupplierNames: [], purchaseFormatUnitsPerPackage: [],
    purchaseFormatPackageCosts: [], purchaseFormatDefaults: [], purchaseFormatSupplierItemNames: [],
    purchaseFormatBarcodes: [],
    supplierId: null, supplierName: null, purchaseCost: 407 / 12, updatedAt: now,
  });
  if (!fmtExists) {
    await fmtRef.set({
      id: NEW_FORMAT_ID, description: 'Caja 12 cartones', unit: 'unidad',
      supplierId: GRANJA, supplierName: 'Granja Azul', unitsPerPackage: 360, packageCost: 407,
      isDefault: false, supplierItemName: 'Huevo Grande Blanco', brand: '', barcode: '',
    });
  }
  // Las presentaciones viven en subcolección: la marca avisa a la factura abierta (observeIngredients).
  await c.collection('ingredients').doc(ING).update({ formatsVersion: now, updatedAt: now });
  console.log('D1 listo');

  const refId = `huevo-sin-inventario-propio-${now}`;
  for (const d of stocks) {
    await db.runTransaction(async (tx) => {
      const s = (await tx.get(d.ref)).data();
      const qty = Number(s.currentStock) || 0;
      if (Math.abs(qty) < 1e-9) return;
      const moveRef = c.collection('finishedMovements').doc();
      tx.update(d.ref, { currentStock: 0, updatedAt: now });
      tx.set(moveRef, {
        id: moveRef.id, branchId: s.branchId, branchName: s.branchName,
        productId: s.productId, productName: s.productName,
        type: 'AJUSTE', quantity: -qty, unitPriceAtMovement: Number(s.avgUnitCost) || 0,
        referenceType: 'ADJUSTMENT', referenceId: refId,
        reason: 'El cartón vende del insumo Huevos: este saldo de terminado no era real',
        createdAt: now, createdByUserId: '', createdByUserName: 'Corrección huevo',
      });
    });
  }
  console.log('D2 listo');

  for (let i = 0; i < fixes.length; i += 400) {
    const batch = db.batch();
    fixes.slice(i, i + 400).forEach((f) => batch.update(f.ref, { costAtSale: f.cost }));
    await batch.commit();
  }
  console.log('D6 listo');
})().catch((e) => { console.error(e); process.exit(1); });
