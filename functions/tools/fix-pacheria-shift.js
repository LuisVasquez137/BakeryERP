// Lotes de paches armados antes del "turno" Pachería: les pone shiftId=pacheria (lote y sus notas
// de despacho) para que salgan en Despacho. Solo toca docs con shiftId vacío; no cambia cantidades.
// Uso: cd functions && node tools/fix-pacheria-shift.js
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';

(async () => {
  const lots = await db.collection(`${C}/productionLots`).where('productionArea', '==', 'PACHERIA').get();
  let changed = 0;
  for (const d of lots.docs) {
    const lot = d.data();
    if (lot.shiftId) continue;
    await d.ref.update({ shiftId: 'pacheria', shiftName: 'Pachería' });
    console.log('lote', d.id);
    changed++;
    const notes = await db.collection(`${C}/dispatchNotes`).where('originBranchId', '==', lot.producingBranchId).get();
    for (const n of notes.docs) {
      const x = n.data();
      if (x.shiftId || !JSON.stringify(x).includes(d.id)) continue;
      await n.ref.update({ shiftId: 'pacheria', shiftName: 'Pachería' });
      console.log('  nota', n.id, x.destinationBranchName);
    }
  }
  console.log(changed ? 'Listo.' : 'No había nada que cambiar.');
})();
