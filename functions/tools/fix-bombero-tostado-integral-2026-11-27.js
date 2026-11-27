/**
 * Una vez (27 nov 2026), pedido del dueño. 4 moldes integrales se tostaron en el lote
 * U88ciix5SgQmZQvM0UQu (Bombero, 26 nov) y se trasladaron a Calvario (VLOUXL), pero nadie hizo
 * "Embolsar pan tostado" en la caja: los moldes nunca bajaron en Bombero y el traslado viajó a
 * costo Q0 (Bombero no tenía tostados; el conteo de la noche tapó el −4 con un +4).
 *
 * Corrige:
 *  1. Bombero, Pan molde integral: TRANSFORMACION −4 a su costo (id fijo: no se duplica).
 *  2. Traslado VLOUXL: costo de la línea = costo del molde (rentabilidad lo lee de aquí).
 *  3. Los dos movimientos TRANSFERENCIA del traslado: unitPriceAtMovement = ese costo.
 *  4. Calvario, Pan Tostado Molde Integral: avgUnitCost = ese costo (era 0 por el traslado).
 * Uso (desde functions/): node tools/fix-bombero-tostado-integral-2026-11-27.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const BOMBERO = '47824fd8d75f146b360080b66951ae99';
const CALVARIO = '53c294ebcae3b67508c3ddb786c01324';
const MOLDE = 'ee0f123bdca8503d50c028dce97f39e2';
const TOSTADO = '077ec043e6fe5f03738ce8c63b103eb7';
const LOT = 'U88ciix5SgQmZQvM0UQu';
const TRANSFER = '47qMOy5pERIVSavlouxl';
const MOVE_ID = 'fix_tostado_integral_U88ciix5_2026-11-27';
const QTY = 4;

(async () => {
  const moldeRef = c.collection('finishedStocks').doc(`${BOMBERO}_${MOLDE}`);
  const tostCalRef = c.collection('finishedStocks').doc(`${CALVARIO}_${TOSTADO}`);
  const moveRef = c.collection('finishedMovements').doc(MOVE_ID);
  const trRef = c.collection('stockTransfers').doc(TRANSFER);
  const trMoves = (await c.collection('finishedMovements').where('referenceId', '==', TRANSFER).get()).docs;

  await db.runTransaction(async (tx) => {
    const [molde, tostCal, move, tr] = await Promise.all([tx.get(moldeRef), tx.get(tostCalRef), tx.get(moveRef), tx.get(trRef)]);
    const cost = molde.get('avgUnitCost') || 0;
    if (!(cost > 0)) throw new Error('El molde integral no tiene costo en Bombero');
    const before = molde.get('currentStock') || 0;
    console.log(`Costo del molde integral en Bombero: Q${cost}`);
    console.log(`1. Molde integral Bombero: ${before} → ${before - QTY}` + (move.exists ? '  (YA APLICADO, se salta)' : ''));
    console.log(`2. Traslado ${TRANSFER}: lineUnitCosts ${JSON.stringify(tr.get('lineUnitCosts'))} → [${cost}], sentValue ${tr.get('sentValue')} → ${cost * QTY}`);
    console.log(`3. Movimientos del traslado: ${trMoves.map((m) => `${m.id} ${m.get('unitPriceAtMovement')}`).join(', ')} → ${cost}`);
    console.log(`4. Tostado integral Calvario: avgUnitCost ${tostCal.get('avgUnitCost')} → ${cost} (stock ${tostCal.get('currentStock')})`);
    if (!APPLY) { console.log('\nVista previa. Correr con --apply.'); return; }

    const now = Date.now();
    if (!move.exists) {
      tx.update(moldeRef, { currentStock: before - QTY, updatedAt: now });
      tx.set(moveRef, {
        id: MOVE_ID, productId: MOLDE, productName: 'Pan molde integral',
        branchId: BOMBERO, branchName: 'Bombero', type: 'TRANSFORMACION', quantity: -QTY,
        referenceType: 'PRODUCTION_LOT', referenceId: LOT,
        reason: 'Tostado en el lote (4 Pan Tostado Molde Integral a Calvario). Corrección 27 nov: no se embolsó en caja',
        unitPriceAtMovement: cost, balanceBefore: before, balanceAfter: before - QTY,
        createdByUserId: '', createdByUserName: 'Corrección del sistema', createdAt: now
      });
    }
    tx.update(trRef, { lineUnitCosts: [cost], sentValue: cost * QTY });
    trMoves.forEach((m) => tx.update(m.ref, { unitPriceAtMovement: cost }));
    tx.update(tostCalRef, { avgUnitCost: cost, updatedAt: now });
    console.log('\nAplicado.');
  });
})().catch((e) => { console.error(e); process.exit(1); });
