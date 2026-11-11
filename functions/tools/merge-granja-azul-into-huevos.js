/**
 * Une el insumo duplicado "Granja Azul" (cc65…) al insumo "Huevos" (10 nov 2026).
 *
 * "Granja Azul" se dio de alta el 14 oct como un insumo aparte (con la presentación "meida caja"
 * a Q200.50) y seis facturas de huevo entraron ahí. Las recetas descuentan de "Huevos", así que
 * "Granja Azul" acumulaba existencia que nadie consumía y "Huevos" se veía vacío o negativo.
 * En la factura de Granja Azul salían los dos renglones de huevo.
 *
 *  1. Las líneas de esas facturas pasan a apuntar a "Huevos" / "media caja". Montos y cantidades
 *     NO cambian: a Q200.50 la media caja (Q401 la caja) es lo que se pagó en esas fechas.
 *     El encabezado (itemIds / itemNames) se corrige igual.
 *  2. Existencia: la de "Granja Azul" se pasa a "Huevos" en cada sucursal con dos AJUSTES en el
 *     Kardex (sale de uno, entra al otro). No se reescribe ningún movimiento viejo.
 *  3. "Granja Azul" queda inactivo (deja de salir en la factura y en Insumos) y se borra su
 *     presentación "meida caja" (va en el respaldo).
 *
 * Uso (desde functions/):  node tools/merge-granja-azul-into-huevos.js [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');

const DUP = 'cc65eaaa7216ce556c8cce69beafd0ab';     // insumo "Granja Azul"
const DUP_FMT = '48cd201aa5960a02';                 // "meida caja" Q200.50
const ING = '2fcb5d9a3fc01bfaffd01e89745dc440';     // insumo "Huevos"
const ING_FMT = 'b5c86930811a8b06';                 // "media caja" Q203.50
const NOTE = 'Unión del insumo duplicado "Granja Azul" con "Huevos"';

(async () => {
  const backup = { lines: {}, headers: {}, ingredient: null, format: null, branchStocks: {} };
  const dupRef = c.collection('ingredients').doc(DUP);
  const ingRef = c.collection('ingredients').doc(ING);
  const dup = (await dupRef.get()).data();
  if (!dup) { console.log('No existe el insumo duplicado: nada que hacer.'); return; }
  backup.ingredient = dup;

  // ---- 1. Líneas de compra
  console.log('== 1. Líneas de compra');
  const purchases = await c.collection('purchases').get();
  const lineFixes = [];
  for (const p of purchases.docs) {
    const lines = await p.ref.collection('lines').get();
    const hits = lines.docs.filter((l) => l.data().ingredientId === DUP);
    if (!hits.length) continue;
    const h = p.data();
    backup.headers[p.id] = h;
    hits.forEach((l) => {
      backup.lines[`${p.id}/${l.id}`] = l.data();
      const x = l.data();
      console.log(`  ${p.id} ${h.branchName} ${h.status}: ${x.packagesReceived} × ${x.packageDescription} Q${x.packageCost} → Huevos / media caja (monto igual)`);
    });
    lineFixes.push({ p, hits });
  }

  // ---- 2. Existencia
  console.log('== 2. Existencia (AJUSTE en los dos Kardex)');
  const stocks = (await c.collection('branchStocks').get()).docs.filter((d) => d.id.endsWith('_' + DUP));
  const moves = [];
  for (const s of stocks) {
    const x = s.data();
    backup.branchStocks[s.id] = x;
    const qty = x.currentStock || 0;
    if (Math.abs(qty) < 1e-9) continue;
    const target = (await c.collection('branchStocks').doc(`${x.branchId}_${ING}`).get()).data();
    const before = target?.currentStock || 0;
    console.log(`  ${x.branchName}: Granja Azul ${qty} → 0 · Huevos ${before.toFixed(2)} → ${(before + qty).toFixed(2)}`);
    moves.push({ branchId: x.branchId, branchName: x.branchName, qty });
  }

  console.log('== 3. "Granja Azul" inactivo y sin la presentación "meida caja"');
  if (!APPLY) { console.log('\nEn seco. Correr con --apply para aplicar.'); return; }

  const fmtRef = dupRef.collection('purchaseFormats').doc(DUP_FMT);
  backup.format = (await fmtRef.get()).data() || null;
  const file = path.join(__dirname, `backup_granja_azul_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', file);

  // 1
  for (const { p, hits } of lineFixes) {
    const batch = db.batch();
    hits.forEach((l) => batch.update(l.ref, {
      ingredientId: ING, ingredientName: 'Huevos', formatId: ING_FMT, packageDescription: 'media caja',
    }));
    const h = p.data();
    batch.update(p.ref, {
      itemIds: [...new Set((h.itemIds || []).map((id) => (id === DUP ? ING : id)))],
      itemNames: [...new Set((h.itemNames || []).map((n) => (n === 'Granja Azul' ? 'Huevos' : n)))],
    });
    await batch.commit();
  }

  // 2 — saldo en transacción (como updateBranchStock), Kardex con el saldo previo.
  const now = Date.now();
  for (const m of moves) {
    for (const [ingId, ingName, delta] of [[DUP, 'Granja Azul', -m.qty], [ING, 'Huevos', m.qty]]) {
      const sRef = c.collection('branchStocks').doc(`${m.branchId}_${ingId}`);
      const before = await db.runTransaction(async (t) => {
        const cur = (await t.get(sRef)).data();
        const b = cur?.currentStock || 0;
        t.set(sRef, {
          id: sRef.id, branchId: m.branchId, branchName: m.branchName,
          ingredientId: ingId, ingredientName: ingName, currentStock: b + delta, updatedAt: now,
        }, { merge: true });
        return b;
      });
      const mRef = c.collection('ingredients').doc(ingId).collection('movements').doc();
      await mRef.set({
        id: mRef.id, type: 'AJUSTE', date: now, branchId: m.branchId, branchName: m.branchName,
        quantity: delta, balanceBefore: before, balanceAfter: before + delta,
        reference: '', notes: NOTE, createdByUserId: '', createdByUserName: 'Sistema', createdByEmployeeId: '',
      });
    }
  }

  // 3
  await fmtRef.delete();
  await dupRef.update({ active: false, name: 'Granja Azul (duplicado, usar Huevos)', updatedAt: now, formatsVersion: now });
  await ingRef.update({ formatsVersion: now, updatedAt: now });
  console.log('Listo.');
})();
