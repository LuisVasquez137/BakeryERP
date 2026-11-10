/**
 * 9 nov 2026: Bombero no pudo contar el sábado 7 nov (el conteo salió con 416 renglones
 * repetidos y se anuló). Fernando pasó lo que sobró del pan de Q0.50 (y francés con ajo).
 *
 * Crea un conteo del 7 nov YA CONTADO y en "Terminé de contar", con la ventana de ventas
 * congelada (cierre del 6 nov → fin del sábado). NO toca stock: el cierre lo hace la app
 * (Conteo de pan → historial → abrirlo → Cerrar), o lo termina sola al abrir el conteo de
 * esta noche (settleStaleCounts). Así el reparto de la venta de grupo y la merma salen con
 * el código real, y el conteo de esta noche arranca desde el sábado.
 *
 * Esperado = existencia de hoy − movimientos posteriores al sábado (el cierre aplica
 * contado − esperado sobre la existencia de hoy).
 *
 * Uso (desde functions/): node tools/load-bombero-group-count-2026-11-07.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const B = '47824fd8d75f146b360080b66951ae99';
const COUNT_ID = `${B}_2026-11-07_q050`;
const PREV_COUNT = 'kdDOlU5kMosrGnRcfhRp'; // Bombero 6 nov, cerrado
const END_SAT = Date.parse('2026-11-08T00:00:00-06:00') - 1;
const CREATED = Date.parse('2026-11-07T21:30:00-06:00');
const COUNTED = { // productId → sobró
  '09c57262692e83a80a3c8ac02fbd0036': 69,  // Tostada tipo Champurrada
  '2374dbcc3ba9c70fa171b30940dfe68b': 183, // Tostada tipo azucarada
  '069ec8e88ca930deded465296001a6a4': 22,  // Frances integral
  '31e31295849e5feee03ebdc9f6429a82': 12,  // Frances con ajo y queso (Q0.75, fuera del grupo)
};
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));

(async () => {
  if ((await c.collection('breadCounts').doc(COUNT_ID).get()).exists) { console.log('Ya existe', COUNT_ID); return; }
  const prev = await c.collection('breadCounts').doc(PREV_COUNT).get();
  const from = ms(prev.get('salesWindowUntil')) + 1;
  const group = (await c.collection('saleQuickGroups').doc('S7lflnZmIaw8k2Ewv6R1').get()).get('productIds');
  const pids = [...new Set([...group, ...Object.keys(COUNTED)])];
  const moves = (await c.collection('finishedMovements').where('branchId', '==', B).get()).docs
    .filter((d) => ms(d.get('createdAt')) > END_SAT);
  const branchName = (await c.collection('branches').doc(B).get()).get('name') || 'Bombero';
  const header = (await c.collection('breadCounts').doc('47824fd8d75f146b360080b66951ae99_2026-11-07').get()).data();
  const lines = [];
  for (const pid of pids) {
    const s = await c.collection('finishedStocks').doc(`${B}_${pid}`).get();
    const name = (await c.collection('products').doc(pid).get()).get('name');
    const now = s.exists ? (s.get('currentStock') || 0) : 0;
    const later = moves.filter((d) => d.get('productId') === pid).reduce((a, d) => a + (d.get('quantity') || 0), 0);
    const expected = now - later;
    const counted = COUNTED[pid] || 0;
    if (expected === 0 && counted === 0) continue;
    lines.push({ pid, name, expected, counted, cost: s.exists ? (s.get('avgUnitCost') || 0) : 0, now });
  }
  console.log('Ventana', new Date(from).toISOString(), '→', new Date(END_SAT).toISOString());
  lines.forEach((l) => console.log(l.name.padEnd(28), 'hoy', String(l.now).padStart(5), ' esperado sáb', String(l.expected).padStart(5),
    ' sobró', String(l.counted).padStart(4), ' diferencia', l.counted - l.expected));
  if (!APPLY) { console.log('\nVista previa. Correr con --apply.'); return; }

  const batch = db.batch();
  const ref = c.collection('breadCounts').doc(COUNT_ID);
  batch.set(ref, {
    id: COUNT_ID, branchId: B, branchName, countDate: '2026-11-07',
    countedByUserId: header.countedByUserId, countedByUserName: header.countedByUserName,
    status: 'DRAFT', totalShortageValue: 0, totalSurplusValue: 0, lineCount: lines.length,
    notes: 'Pan de Q0.50 cargado el 9 nov con lo que sobró el sábado (el conteo de la app salió repetido)',
    groupSalesAllocated: 0, unexplainedGroupUnits: 0,
    salesWindowFrom: from, salesWindowUntil: END_SAT,
    createdAt: CREATED, closedAt: null, voidReason: null, blind: true, countsLockedAt: CREATED,
  });
  lines.forEach((l) => {
    const lr = ref.collection('lines').doc();
    batch.set(lr, {
      id: lr.id, productId: l.pid, productName: l.name, expectedStock: l.expected, countedStock: l.counted,
      difference: 0, reason: '', reasonNote: '', unitCostSnapshot: l.cost, valueImpact: 0,
      soldAsGroup: 0, staffBread: 0, wasteQuantity: null, counted: true, pickReason: 'GROUP',
    });
  });
  await batch.commit();
  console.log('\nCreado', COUNT_ID, 'con', lines.length, 'renglones (sin tocar stock).');
})();
