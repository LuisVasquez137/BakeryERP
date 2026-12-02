/**
 * 2 dic 2026: repara la compra de Dos Pinos en Democracia (a70400cd…, 1 dic 2026).
 *
 *  R1  Yogurt manzana 125 g y Yogurt Melocotón 125 g: su presentación decía 3 unidades por
 *      vasito → 2 vasitos entraron como 6. Presentación a 1 unidad y Q3.10; inventario de
 *      Democracia −4 cada uno (AJUSTE); línea de la compra a 2 unidades a Q3.10.
 *  R2  Siete productos que el diálogo "subir precio de venta" regresó al costo viejo: su
 *      presentación y purchaseCost al precio pagado en esta factura.
 *  R3  "queso craft" es un duplicado de "Queso Craft La Granja 12 Rebanadas" (el que vende la
 *      caja). La compra metió 18 (6 paquetes × 3) al duplicado. Duplicado: −18 y desactivado;
 *      su presentación de Dos Pinos pasa al producto real con 1 por paquete; la línea de la
 *      compra apunta al real con 6. El +6 que se hizo a mano en el real queda como está.
 *      El saldo del duplicado en Bombero (3, sin existencia física) también va a 0.
 *
 * Uso (desde functions/): node tools/fix-dos-pinos-democracia-2026-12-02.js [--apply]
 * En seco por defecto. Con --apply deja respaldo en tools/backup_dos_pinos_*.json.
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const PURCHASE = 'a70400cd5c481b056107a2e33a49deb7';
const BR = '7c72132c7c97052f49228125523aa886';
const BR_NAME = 'Democracia';
const REF = `fix-dos-pinos-${PURCHASE}`;

const YOGURT_125 = { fa33564db060018b229724b499c4ca7a: 'FpkZ9yr8NhbsBKDc9Hzx', '1c20ad7619432d287072943f4a7cff77': 'GG8M05jYgvHUVOXgAJCp' };
const REVERTED = ['7467b991dc9e68387b0d5feb54f3a2fe', 'cf903bad6006fdb34e69cfd5bc0a4067', '2d691f04c803b28fc11eb08b82f1b01e',
  '24361e8531b5dc330d67a35dcb182a5f', '652d9be32d421daf03029c54999589e0', '5e9a2eeb61009ed33d980dd5e6c63f87',
  '1d841bf6ae41ea5eb420fd65387f5e82', '32f77ee24955782a9e326a4056449595'];
const DUP = '7e7d60c4028c5fbc57456eba004e2947';
const REAL = '0c8338594302ae93c90e46833cfe7da5';
const DUP_LINE = 'xEQN9cwfyglO1kdhSNDG';

const backup = { products: {}, lines: {}, stocks: {} };
(async () => {
  const pRef = c.collection('purchases').doc(PURCHASE);
  const lines = Object.fromEntries((await pRef.collection('lines').get()).docs.map((d) => [d.id, d.data()]));
  const prod = async (id) => { const s = await c.collection('products').doc(id).get(); backup.products[id] = s.data(); return s.data(); };
  const stock = async (id) => { const s = await c.collection('finishedStocks').doc(`${BR}_${id}`).get(); backup.stocks[id] = s.data() || null; return s.data(); };
  const ops = [];

  // R1
  for (const [pid, lineId] of Object.entries(YOGURT_125)) {
    const p = await prod(pid); const st = await stock(pid); const l = lines[lineId]; backup.lines[lineId] = l;
    const upp = p.purchaseFormatUnitsPerPackage.map(() => 1);
    const costs = p.purchaseFormatPackageCosts.map(() => l.packageCost);
    console.log(`R1 ${p.name}: upp ${JSON.stringify(p.purchaseFormatUnitsPerPackage)}→[1], costo ${p.purchaseFormatPackageCosts}→${l.packageCost}; stock ${st && st.currentStock} → ${st && st.currentStock - 4}; línea ${l.quantityReceived}→${l.packagesReceived} a Q${l.packageCost}`);
    if (!st || st.currentStock < 4) throw new Error(`stock insuficiente para restar 4 a ${p.name}`);
    ops.push({ kind: 'product', id: pid, data: { purchaseFormatUnitsPerPackage: upp, purchaseFormatPackageCosts: costs, purchaseCost: l.packageCost } });
    ops.push({ kind: 'line', id: lineId, data: { quantityReceived: l.packagesReceived, unitCost: l.packageCost } });
    ops.push({ kind: 'adjust', productId: pid, productName: p.name, qty: -(l.quantityReceived - l.packagesReceived), unitCost: l.packageCost,
      reason: `Compra Dos Pinos 1 dic: la presentación decía 3 por vasito; entraron ${l.quantityReceived} por ${l.packagesReceived} vasitos` });
  }
  // R2
  for (const pid of REVERTED) {
    const p = await prod(pid);
    const l = Object.values(lines).find((x) => x.productId === pid);
    const i = p.purchaseFormatIds.indexOf(l.formatId);
    if (i < 0) { console.log(`R2 ${p.name}: la presentación de la línea ya no existe, se salta`); continue; }
    const costs = [...p.purchaseFormatPackageCosts]; costs[i] = l.packageCost;
    const isDefault = p.purchaseFormatDefaults[i] || p.purchaseFormatIds.length === 1;
    const per = p.purchaseFormatUnitsPerPackage[i] || 1;
    console.log(`R2 ${p.name}: presentación ${p.purchaseFormatPackageCosts[i]}→${l.packageCost}` + (isDefault ? `, purchaseCost ${p.purchaseCost}→${l.packageCost / per}` : ''));
    ops.push({ kind: 'product', id: pid, data: { purchaseFormatPackageCosts: costs, ...(isDefault ? { purchaseCost: l.packageCost / per } : {}) } });
  }
  // R3
  const dup = await prod(DUP); const real = await prod(REAL); const dupSt = await stock(DUP); await stock(REAL);
  const dl = lines[DUP_LINE]; backup.lines[DUP_LINE] = dl;
  const otherStocks = (await c.collection('finishedStocks').where('productId', '==', DUP).get()).docs.map((d) => d.data()).filter((s) => s.branchId !== BR && Number(s.currentStock) !== 0);
  const dupMoves = (await c.collection('finishedMovements').where('productId', '==', DUP).get()).size;
  console.log(`R3 duplicado "${dup.name}": stock Democracia ${dupSt && dupSt.currentStock} → 0; movimientos totales ${dupMoves}; stock en otras sucursales: ${JSON.stringify(otherStocks.map((s) => [s.branchName, s.currentStock]))}`);
  console.log(`   real "${real.name}": presentaciones ${JSON.stringify(real.purchaseFormatIds)} → + "${dl.packageDescription}" 1 por paquete Q${dl.packageCost} Dos Pinos (predeterminada)`);
  console.log(`   línea ${DUP_LINE}: producto ${dl.productName} → ${real.name}, ${dl.quantityReceived} → ${dl.packagesReceived} a Q${dl.packageCost}`);
  // Decisión del dueño (2 dic): el saldo del duplicado en Bombero tampoco existe → a 0.
  otherStocks.forEach((s) => ops.push({ kind: 'adjust', branchId: s.branchId, branchName: s.branchName, productId: DUP, productName: dup.name,
    qty: -Number(s.currentStock), unitCost: Number(s.avgUnitCost) || 0,
    reason: 'Producto duplicado de "Queso Craft La Granja 12 Rebanadas": saldo sin existencia física, a 0 por decisión del dueño' }));
  const f = (k) => dup[k][0];
  const realFormats = {
    purchaseFormatIds: [...(real.purchaseFormatIds || []), f('purchaseFormatIds')],
    purchaseFormatDescriptions: [...(real.purchaseFormatDescriptions || []), f('purchaseFormatDescriptions')],
    purchaseFormatUnits: [...(real.purchaseFormatUnits || []), real.unit || 'unidad'],
    purchaseFormatSupplierIds: [...(real.purchaseFormatSupplierIds || []), f('purchaseFormatSupplierIds')],
    purchaseFormatSupplierNames: [...(real.purchaseFormatSupplierNames || []), f('purchaseFormatSupplierNames')],
    purchaseFormatUnitsPerPackage: [...(real.purchaseFormatUnitsPerPackage || []), 1],
    purchaseFormatPackageCosts: [...(real.purchaseFormatPackageCosts || []), dl.packageCost],
    purchaseFormatDefaults: [...(real.purchaseFormatDefaults || []).map(() => false), true],
    purchaseFormatSupplierItemNames: [...(real.purchaseFormatSupplierItemNames || []), f('purchaseFormatSupplierItemNames')],
    purchaseFormatBarcodes: [...(real.purchaseFormatBarcodes || []), ''],
    supplierId: f('purchaseFormatSupplierIds'), supplierName: f('purchaseFormatSupplierNames'), purchaseCost: dl.packageCost,
  };
  ops.push({ kind: 'product', id: REAL, data: realFormats });
  ops.push({ kind: 'product', id: DUP, data: { active: false, purchaseFormatIds: [], purchaseFormatDescriptions: [], purchaseFormatUnits: [], purchaseFormatSupplierIds: [],
    purchaseFormatSupplierNames: [], purchaseFormatUnitsPerPackage: [], purchaseFormatPackageCosts: [], purchaseFormatDefaults: [], purchaseFormatSupplierItemNames: [], purchaseFormatBarcodes: [] } });
  ops.push({ kind: 'line', id: DUP_LINE, data: { productId: REAL, productName: real.name, quantityReceived: dl.packagesReceived, unitCost: dl.packageCost } });
  if (dupSt && dupSt.currentStock) ops.push({ kind: 'adjust', productId: DUP, productName: dup.name, qty: -dupSt.currentStock, unitCost: dl.packageCost,
    reason: 'Producto duplicado de "Queso Craft La Granja 12 Rebanadas": la compra Dos Pinos del 1 dic entró aquí (el real se ajustó a mano)' });
  // Encabezado: itemIds/itemNames sin el duplicado.
  const head = (await pRef.get()).data(); backup.purchase = head;
  const idx = head.itemIds.indexOf(DUP);
  const itemIds = [...head.itemIds]; const itemNames = [...head.itemNames];
  if (idx >= 0) { itemIds[idx] = REAL; const n = itemNames.indexOf(dup.name); if (n >= 0) itemNames[n] = real.name; }
  ops.push({ kind: 'purchase', data: { itemIds, itemNames } });

  if (!APPLY) { console.log(`\nEn seco: ${ops.length} operaciones. Correr con --apply para escribir.`); return; }
  const file = path.join(__dirname, `backup_dos_pinos_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2)); console.log('respaldo', file);
  const now = Date.now();
  for (const op of ops) {
    if (op.kind === 'product') await c.collection('products').doc(op.id).update({ ...op.data, updatedAt: now });
    else if (op.kind === 'line') await pRef.collection('lines').doc(op.id).update(op.data);
    else if (op.kind === 'purchase') await pRef.update(op.data);
    else if (op.kind === 'adjust') {
      await db.runTransaction(async (tx) => {
        const sRef = c.collection('finishedStocks').doc(`${op.branchId || BR}_${op.productId}`);
        const s = (await tx.get(sRef)).data();
        const after = Number(s.currentStock) + op.qty;
        if (after < 0) throw new Error(`quedaría negativo: ${op.productName}`);
        const mRef = c.collection('finishedMovements').doc();
        tx.update(sRef, { currentStock: after, updatedAt: now });
        tx.set(mRef, { id: mRef.id, branchId: op.branchId || BR, branchName: op.branchName || BR_NAME, productId: op.productId, productName: op.productName,
          type: 'AJUSTE', quantity: op.qty, unitPriceAtMovement: op.unitCost, referenceType: 'ADJUSTMENT', referenceId: REF,
          reason: op.reason, createdAt: now, createdByUserId: '', createdByUserName: 'Corrección compra Dos Pinos' });
      });
    }
    console.log('ok', op.kind, op.id || op.productName || '');
  }
})().catch((e) => { console.error(e); process.exit(1); });
