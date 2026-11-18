/**
 * Descuenta lo que la pachería usó el miércoles 11 nov 2026 sin sistema (hoja escrita a mano),
 * y corrige la compra de chile pimiento del 12 nov que entró como 18 g en vez de 18 unidades.
 *
 * Corregir = escribir la diferencia: cada insumo lleva un AJUSTE en su Kardex; la línea de la
 * compra se actualiza y el stock recibe la diferencia (+3,024 g) como AJUSTE con referencia a la compra.
 * Se guarda respaldo del saldo previo en tools/backup_pacheria_miercoles_<fecha>.json.
 *
 * Uso (desde functions/): node tools/discount-pacheria-wed-2026-11-11.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const BRANCH = { id: '47824fd8d75f146b360080b66951ae99', name: 'Bombero' };
const OZ = 28.3495, LB = 453.592, CUP_ML = 236.588, CUP_SUGAR_G = 200;
const PURCHASE_ID = '8443d78e2da81eb613ed3d4b01246f7a', PIMIENTO_LINE = '4oz8fcsmNkdu5CyBw5xl';
const PIMIENTO = 'bfe56fb5ed755fe2eb024c6f74992aee';

// [ingredientId, nombre esperado, unidad base esperada, cantidad en unidad base, lo que dice la hoja]
const ITEMS = [
  ['f03ec069cc43c629f3144375fd5a7634', 'Bijol', 'gr', 3 * OZ, '3 onzas'],
  ['c75af046b4548d2c2ac48d18a38582b3', 'Azúcar', 'lb', 6 * CUP_SUGAR_G / LB, '6 tazas (1 taza ≈ 200 g)'],
  ['e8d022e20207c7c3f2bfac97ffe65d73', 'Aceite Aureola', 'lt', 6 * CUP_ML / 1000, '6 tazas (1 taza ≈ 237 ml)'],
  ['5d8aa6a30f626e4543cd3022dc73c333', 'Sal', 'oz', 5, '2½ oz + 2½ oz (otra masa)'],
  ['28037eaffbb42c5671d04a0e865febef', 'Consome De Pollo', 'oz', 1.25, '1.25 onzas'],
  ['69d079bff0fd74f73cfd9eff0adf876a', 'Tomate', 'gr', 8.5 * LB, '2 lb paches de arroz + 6½ lb paches de papa'],
  ['821df4d50010f552cba6f3dc7850b729', 'Arroz Molido', 'lb', 7, '7 libras'],
  ['9c6eadb4f4c72ba0e22e2a55d9149209', 'Pepitoria', 'oz', 14, '14 onzas'],
  ['aef07b5c6f174e4383b9658376f9b9dc', 'Ajonjolí', 'oz', 14, '14 onzas'],
  ['08c654457b5747911273f9b8ff87d636', 'Clavo', 'oz', 5 * 0.21 / OZ, '5 clavos'],
  ['2625f4c6736ccdf51b6a83ef7faf9048', 'Pimienta Castilla', 'oz', 42 * 0.25 / OZ, '42 pimientas'],
  ['c3ad230c8776bd0bd9512a2cba1b312e', 'Canela En Raja', 'unidad', 7, '7 rajas'],
  ['814c75457006f67751c2c6fb0e2d1844', 'Miltomate', 'gr', 13 * OZ, '13 onzas'],
  ['21496e2d3967f61bf78ee37d41665765', 'Cebolla', 'oz', 18, '18 onzas'],
  ['dc05ca2bd3868fd9360643dc55ce7440', 'Chile Pasa', 'oz', 5 * 11 / OZ, '5 chiles'],
  ['e2533b46a7e6dc25a00c477105966969', 'Chile Guaque', 'gr', 3.5 * 8, '3½ chiles'],
  ['3b9dc616f403c6bf9299078ef68e6cfd', 'Ajo (Diente)', 'oz', 27 * 3.4 / OZ, '27 dientes'],
  [PIMIENTO, 'Chile Pimiento', 'gr', 5 * 169, '5 chiles'],
];

(async () => {
  const now = Date.now();
  // Mismo usuario que hizo el inventario (para que el Kardex diga quién).
  const sample = (await db.collection(`${C}/ingredients/f03ec069cc43c629f3144375fd5a7634/movements`).get()).docs[0].data();
  const who = { createdByUserId: sample.createdByUserId || '', createdByUserName: sample.createdByUserName || '', createdByEmployeeId: sample.createdByEmployeeId || '' };
  const backup = [];
  console.log(APPLY ? 'APLICANDO' : 'EN SECO', '· usuario', who.createdByUserName, '\n');

  // Validación antes de escribir nada.
  for (const [id, name, unit] of ITEMS) {
    const ing = (await db.doc(`${C}/ingredients/${id}`).get()).data();
    const base = (ing?.allowedUnits || [])[0];
    if (!ing || ing.name !== name || base !== unit) throw new Error(`No coincide ${name}: ${ing?.name} / ${base}`);
  }

  // 1) Corrección de la compra del chile pimiento (18 unidades = 3,042 g).
  const lineRef = db.doc(`${C}/purchases/${PURCHASE_ID}/lines/${PIMIENTO_LINE}`);
  const line = (await lineRef.get()).data();
  const fixedQty = 18 * 169;
  if (line.quantityReceived !== fixedQty) {
    const diff = fixedQty - line.quantityReceived;
    await applyDelta(PIMIENTO, 'Chile Pimiento', diff, `Corrección compra Magda Verduras 12 nov: 18 unidades entraron como 18 g (18 × 169 g = 3,042 g)`, PURCHASE_ID, async (tx) => {
      tx.update(lineRef, { quantityReceived: fixedQty });
    });
  } else console.log('Compra de chile pimiento ya corregida');

  // 2) Descuento de la hoja.
  for (const [id, name, unit, qty, sheet] of ITEMS) {
    await applyDelta(id, name, -qty, `Consumo pachería miércoles 11 nov (sin sistema, hoja a mano): ${sheet}`, '', null, unit);
  }

  if (APPLY) {
    const file = `tools/backup_pacheria_miercoles_${new Date(now).toISOString().replace(/[:.]/g, '-')}.json`;
    fs.writeFileSync(file, JSON.stringify(backup, null, 2));
    console.log('\nRespaldo:', file);
  }

  async function applyDelta(id, name, delta, notes, reference, extra, unit = 'gr') {
    const stockRef = db.doc(`${C}/branchStocks/${BRANCH.id}_${id}`);
    const movRef = db.collection(`${C}/ingredients/${id}/movements`).doc();
    await db.runTransaction(async (tx) => {
      const snap = await tx.get(stockRef);
      const before = snap.exists ? Number(snap.data().currentStock) || 0 : 0;
      const after = Math.max(0, before + delta);
      console.log(`${name.padEnd(20)} ${before.toFixed(3).padStart(12)} ${delta >= 0 ? '+' : ''}${delta.toFixed(3).padStart(10)} → ${after.toFixed(3).padStart(12)} ${unit}${before + delta < 0 ? '  ⚠ quedaría negativo' : ''}`);
      if (!APPLY) return;
      backup.push({ ingredientId: id, name, before, delta, after, movementId: movRef.id });
      if (extra) await extra(tx);
      tx.set(stockRef, { id: `${BRANCH.id}_${id}`, branchId: BRANCH.id, branchName: BRANCH.name, ingredientId: id, ingredientName: name, currentStock: after, updatedAt: now }, { merge: true });
      tx.set(movRef, { id: movRef.id, type: 'AJUSTE', quantity: delta, balanceBefore: before, balanceAfter: after, branchId: BRANCH.id, branchName: BRANCH.name, reference, date: now, notes, ...who });
    });
    // Lotes FEFO después del saldo, igual que updateBranchStock (salida = consume del que vence primero).
    if (delta < 0) await consumeFefo(id, name, -delta);
  }

  async function consumeFefo(id, name, qty) {
    const lots = (await db.collection(`${C}/stockLots`).where('branchIngredientKey', '==', `${BRANCH.id}_${id}`).get()).docs
      .map((d) => ({ ref: d.ref, ...d.data() }))
      .filter((l) => l.status === 'ACTIVE' && Number(l.remainingQuantity) > 1e-6)
      .sort((a, b) => ((a.expiryDate > 0 ? a.expiryDate : Infinity) - (b.expiryDate > 0 ? b.expiryDate : Infinity)) || (a.receivedAt - b.receivedAt) || (a.ref.id < b.ref.id ? -1 : 1));
    let pending = qty;
    for (const l of lots) {
      if (pending <= 1e-6) break;
      const take = Math.min(pending, Number(l.remainingQuantity));
      const remaining = Math.max(0, Number(l.remainingQuantity) - take);
      console.log(`   lote ${l.ref.id} ${Number(l.remainingQuantity).toFixed(3)} → ${remaining.toFixed(3)}`);
      if (APPLY) await l.ref.update({ remainingQuantity: remaining, status: remaining <= 1e-6 ? 'DEPLETED' : 'ACTIVE' });
      pending -= take;
    }
  }
})().catch((e) => { console.error(e.message); process.exit(1); });
