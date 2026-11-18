/**
 * Notas de despacho "recibidas" a las que les faltó subir el pan al inventario (la app se
 * cerró o falló entre guardar el encabezado y escribir los ingresos). Caso: Calvario →
 * Bombero 17 nov, 0 de 30 productos; y 3 notas a medias (30-31 oct Pacajá, 9 nov Bombero).
 *
 * Los conteos posteriores ya subieron ese pan como AJUSTE, así que el saldo NO se toca. Por
 * cada producto faltante se escriben dos movimientos que se anulan:
 *   - RECEPCION con el id fijo que usa la app (`recepcion_{nota}_{producto}`), a la hora de
 *     la recepción → la app ya no lo vuelve a intentar y el Kardex muestra el ingreso.
 *   - AJUSTE negativo igual, 1 ms después: "ya lo había cubierto el conteo".
 *
 * Uso: node fix-missing-dispatch-receptions-2026-11-18.js           (vista previa)
 *      node fix-missing-dispatch-receptions-2026-11-18.js --apply
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const base = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const NOTES = ['A65jAosvOZI8Mt8D1FVn', 'kwnxZ8FtOBFWiS6oZYJe', 'fPc84pt7l0KWqB3e7sbB', 'pCTypCpX3aZUB2Ui0QCm'];
const ms = (v) => v == null ? 0 : typeof v === 'number' ? v : v.toMillis ? v.toMillis() : 0;
const gt = (t) => new Date(t - 6 * 3600000).toISOString().slice(0, 16).replace('T', ' ');

(async () => {
  const writes = [];
  for (const noteId of NOTES) {
    const note = (await base.collection('dispatchNotes').doc(noteId).get()).data();
    const lines = (await base.collection('dispatchNotes').doc(noteId).collection('lines').get()).docs
      .map((d) => d.data()).filter((l) => l.receivedQuantity > 0 && l.productId);
    const moves = (await base.collection('finishedMovements').where('referenceId', '==', noteId).get()).docs;
    const byProduct = {};
    lines.forEach((l) => (byProduct[l.productId] = (byProduct[l.productId] || []).concat(l)));
    const receivedAt = ms(note.receivedAt);
    console.log(`\n${noteId} ${note.originBranchName} → ${note.destinationBranchName}, recibida ${gt(receivedAt)} por ${note.receivedByUserName}`);
    for (const [pid, ls] of Object.entries(byProduct)) {
      const fixedId = `recepcion_${noteId}_${pid}`;
      if (moves.some((m) => m.id === fixedId)) { console.log(`  ${ls[0].productName}: ya corregido`); continue; }
      const expected = ls.reduce((s, l) => s + l.receivedQuantity, 0);
      const applied = moves.filter((m) => m.get('type') === 'RECEPCION' && m.get('productId') === pid)
        .reduce((s, m) => s + (m.get('quantity') || 0), 0);
      const missing = expected - applied;
      if (missing <= 0) continue;
      const value = ls.reduce((s, l) => s + l.receivedQuantity * (l.unitWholesalePrice || 0), 0);
      const price = expected > 0 ? value / expected : 0;
      const common = {
        productId: pid, productName: ls[0].productName,
        branchId: note.destinationBranchId, branchName: note.destinationBranchName,
        unitPriceAtMovement: price, referenceType: 'DISPATCH', referenceId: noteId,
        createdByUserId: note.receivedByUserId || '', createdByUserName: note.receivedByUserName || '',
      };
      writes.push({ id: fixedId, data: { ...common, id: fixedId, type: 'RECEPCION', quantity: missing, reason: null, createdAt: receivedAt } });
      const offId = `${fixedId}_cubierto_conteo`;
      writes.push({ id: offId, data: { ...common, id: offId, type: 'AJUSTE', quantity: -missing,
        reason: 'Corrección: el ingreso de esta recepción no se registró al recibir y ya lo había cubierto el conteo',
        createdAt: receivedAt + 1 } });
      console.log(`  ${ls[0].productName.padEnd(45)} recibido ${expected}, ya entró ${applied} → RECEPCION +${missing} y AJUSTE -${missing}`);
    }
  }
  console.log(`\n${writes.length} movimientos por escribir. El saldo (finishedStocks) no cambia.`);
  if (!APPLY) { console.log('Vista previa. Correr con --apply.'); return; }
  const backup = path.join(__dirname, `backup_recepciones_faltantes_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(backup, JSON.stringify(writes, null, 2));
  for (let i = 0; i < writes.length; i += 400) {
    const batch = db.batch();
    writes.slice(i, i + 400).forEach((w) => batch.create(base.collection('finishedMovements').doc(w.id), w.data));
    await batch.commit();
  }
  console.log(`Aplicado. Respaldo de lo escrito: ${backup}`);
})().catch((e) => { console.error(e); process.exit(1); });
