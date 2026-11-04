/**
 * Reparación del 3 nov 2026 (ver arquitectura/distribucion.md, "Conteo de cierre: cierres
 * repetidos"). Sin --apply solo muestra lo que haría.
 *
 *  1. Conteos de Almolonga que quedaron en BORRADOR (29 y 31 oct). El del 29 ya escribió
 *     movimientos dos veces; si alguien lo vuelve a cerrar, descuenta otra vez. Se marcan
 *     CLOSED + voidReason (ninguna versión de la app cierra un CLOSED) y la merma de sus líneas
 *     queda en 0 para que no salga en reportes. NO se toca stock: el conteo del 2 nov ya dejó
 *     la existencia igual a lo contado.
 *  2. Movimientos duplicados del cierre doble de Bombero (29 oct) y los del borrador de
 *     Almolonga: solo se les agrega una nota en `reason`. Tampoco se toca stock (el conteo
 *     siguiente ya lo absorbió; devolverlo dejaría el inventario mal).
 *  3. "Chile En Escabeche" repetido: se queda el que está en todas las sucursales (133e75),
 *     hereda proveedor, costo y presentación del otro (17abdb), el stock de 17abdb pasa a 133e75
 *     con un par de ajustes (ids fijos, se puede repetir) y 17abdb queda inactivo.
 *
 * Uso (desde functions/): node tools/repair-counts-nov2026.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const c = db.collection('companies').doc(COMPANY);
const APPLY = process.argv.includes('--apply');
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const gt = (t) => new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ');

const DRAFTS = ['qhn3wI9PpxC5qQUa23BQ', 'oT7kuWtGa2vFKCIx834I'];
const DOUBLE_CLOSE = '8WEXHcB2HbgsN7yLV4NQ';
const KEEP = '133e75cae18a6d56d3c94dbff1546f57';
const DROP = '17abdb389c4bfd518ae2c55814a3a18e';
const NOTE_DUP = ' · DUPLICADO: el cierre se aplicó dos veces; el conteo siguiente ya lo corrigió';
const NOTE_DRAFT = ' · Cierre a medias de un conteo anulado; el conteo del 2 nov ya lo corrigió';

(async () => {
  const backup = { at: new Date().toISOString(), counts: {}, lines: {}, moves: {}, products: {}, stocks: {} };
  const writes = [];

  // ── 1. Borradores de Almolonga
  for (const id of DRAFTS) {
    const ref = c.collection('breadCounts').doc(id);
    const h = await ref.get();
    if (!h.exists) { console.log('No existe', id); continue; }
    backup.counts[id] = h.data();
    if (h.get('voidReason')) { console.log('Ya anulado', id); continue; }
    if (h.get('status') !== 'DRAFT') { console.log('No es borrador, se salta', id, h.get('status')); continue; }
    const moves = (await c.collection('finishedMovements').where('referenceId', '==', id).get()).docs;
    const last = Math.max(ms(h.get('createdAt')), ...moves.map((m) => ms(m.get('createdAt'))));
    console.log(`Anular conteo ${h.get('branchName')} ${h.get('countDate')} (${id}) · ${moves.length} movimientos · closedAt ${gt(last)}`);
    writes.push([ref, {
      status: 'CLOSED', closedAt: last, totalShortageValue: 0, totalSurplusValue: 0,
      voidReason: 'Cierre a medias (se cayó a mitad y se reintentó). El conteo del 2 nov dejó la existencia correcta. Anulado el 3 nov 2026.'
    }]);
    const lines = (await ref.collection('lines').get()).docs;
    lines.forEach((l) => {
      backup.lines[id + '/' + l.id] = l.data();
      writes.push([l.ref, { wasteQuantity: 0, soldAsGroup: 0, staffBread: 0, valueImpact: 0 }]);
    });
    moves.forEach((m) => {
      if ((m.get('reason') || '').includes(NOTE_DRAFT)) return;
      backup.moves[m.id] = m.data();
      writes.push([m.ref, { reason: (m.get('reason') || '') + NOTE_DRAFT }]);
    });
  }

  // ── 2. Cierre doble de Bombero: el segundo de cada (pan, tipo) es el duplicado
  const dbl = (await c.collection('finishedMovements').where('referenceId', '==', DOUBLE_CLOSE).get()).docs;
  const groups = {};
  dbl.forEach((m) => { (groups[m.get('productId') + '|' + m.get('type')] ||= []).push(m); });
  let dupCount = 0;
  Object.values(groups).filter((l) => l.length > 1).forEach((l) => {
    l.sort((a, b) => a.id.localeCompare(b.id)).slice(1).forEach((m) => {
      if ((m.get('reason') || '').includes(NOTE_DUP)) return;
      dupCount++;
      backup.moves[m.id] = m.data();
      writes.push([m.ref, { reason: (m.get('reason') || '') + NOTE_DUP }]);
    });
  });
  console.log(`Marcar ${dupCount} movimientos duplicados del cierre doble de Bombero (29 oct)`);

  // ── 3. Chile en escabeche
  const keepRef = c.collection('products').doc(KEEP);
  const dropRef = c.collection('products').doc(DROP);
  const keep = (await keepRef.get()).data();
  const drop = (await dropRef.get()).data();
  backup.products[KEEP] = keep; backup.products[DROP] = drop;
  const chileMoves = [];
  if (drop.active !== false) {
    const fields = ['supplierId', 'supplierName', 'purchaseCost', 'purchaseFormatIds', 'purchaseFormatDescriptions',
      'purchaseFormatUnitsPerPackage', 'purchaseFormatSupplierIds', 'purchaseFormatSupplierNames',
      'purchaseFormatSupplierItemNames', 'purchaseFormatPackageCosts', 'purchaseFormatUnits', 'purchaseFormatDefaults'];
    const inherit = {};
    fields.forEach((f) => {
      const empty = keep[f] == null || (Array.isArray(keep[f]) && keep[f].length === 0);
      if (empty && drop[f] != null) inherit[f] = drop[f];
    });
    console.log('Chile: 133e75 hereda', Object.keys(inherit).join(', ') || '(nada)');
    writes.push([keepRef, { ...inherit, updatedAt: Date.now() }]);
    writes.push([dropRef, { active: false, name: drop.name + ' (unido)', updatedAt: Date.now() }]);
    const stocks = (await c.collection('finishedStocks').where('productId', '==', DROP).get()).docs;
    stocks.forEach((s) => {
      backup.stocks[s.id] = s.data();
      const qty = s.get('currentStock') || 0;
      if (qty === 0) return;
      console.log(`Chile: pasar ${qty} de 17abdb a 133e75 en ${s.get('branchName')}`);
      chileMoves.push({ branchId: s.get('branchId'), branchName: s.get('branchName'), qty, cost: s.get('avgUnitCost') || drop.purchaseCost || 0 });
    });
  } else console.log('Chile ya unido');

  const file = `tools/backup_repair_counts_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log(`\nRespaldo: ${file} · ${writes.length} escrituras parciales + ${chileMoves.length * 2} movimientos`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }

  for (let i = 0; i < writes.length; i += 400) {
    const b = db.batch();
    writes.slice(i, i + 400).forEach(([ref, data]) => b.set(ref, data, { merge: true }));
    await b.commit();
  }
  for (const mv of chileMoves) {
    await applyOnce(`fix_chile_out_${mv.branchId}`, mv, DROP, drop.name, -mv.qty);
    await applyOnce(`fix_chile_in_${mv.branchId}`, mv, KEEP, keep.name, mv.qty);
  }
  console.log('Listo.');
})();

/** Igual que FirebaseFinishedStockRepository.applyMovementOnce: id fijo, stock y Kardex juntos. */
async function applyOnce(moveId, mv, productId, productName, qty) {
  const moveRef = c.collection('finishedMovements').doc(moveId);
  const stockRef = c.collection('finishedStocks').doc(`${mv.branchId}_${productId}`);
  await db.runTransaction(async (tx) => {
    if ((await tx.get(moveRef)).exists) return;
    const s = await tx.get(stockRef);
    const cur = s.exists ? (s.get('currentStock') || 0) : 0;
    const avg = s.exists ? (s.get('avgUnitCost') || 0) : 0;
    const next = cur + qty;
    const newAvg = qty > 0 ? (next > 0 ? (cur * avg + qty * mv.cost) / next : mv.cost) : avg;
    const now = Date.now();
    tx.set(stockRef, {
      id: stockRef.id, branchId: mv.branchId, branchName: mv.branchName, productId, productName,
      currentStock: next, avgUnitCost: newAvg, updatedAt: now
    }, { merge: true });
    tx.set(moveRef, {
      id: moveId, productId, productName, branchId: mv.branchId, branchName: mv.branchName,
      type: 'AJUSTE', quantity: qty, unitPriceAtMovement: mv.cost,
      referenceType: 'ADJUSTMENT', referenceId: 'fix_chile_merge',
      reason: qty > 0 ? 'Unido desde "Chile En Escabeche" repetido' : 'Unido a "Chile en escabeche" (producto repetido)',
      createdByUserId: 'system', createdByUserName: 'Reparación 3 nov', createdAt: now
    });
  });
}
