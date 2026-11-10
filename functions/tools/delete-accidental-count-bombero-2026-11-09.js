/**
 * 9 nov 2026: Fernando abrió "Contar pan de hoy" de Bombero por error a las 7:50 a.m. El
 * conteo guarda el esperado de esa hora; Gladys lo retomaría en la noche con una foto vieja.
 * Se borra (sin nada contado ni movimientos) para que el de la noche se cree fresco.
 * Uso (desde functions/): node tools/delete-accidental-count-bombero-2026-11-09.js
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const ID = '47824fd8d75f146b360080b66951ae99_2026-11-09';
const ref = db.doc(`companies/tiO54slG1n9sk6k2ePCD/breadCounts/${ID}`);
(async () => {
  const h = await ref.get();
  if (!h.exists) return console.log('No existe.');
  const lines = await ref.collection('lines').get();
  if (h.get('status') !== 'DRAFT' || h.get('countsLockedAt') || lines.docs.some((d) => d.get('counted')))
    return console.log('Ya tiene conteo, no se borra.');
  const moves = await db.collection('companies/tiO54slG1n9sk6k2ePCD/finishedMovements')
    .where('referenceId', '==', ID).get();
  if (!moves.empty) return console.log('Tiene movimientos, no se borra.');
  const file = `tools/backup_accidental_count_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ header: h.data(), lines: lines.docs.map((d) => d.data()) }, null, 1));
  const batch = db.batch();
  lines.docs.forEach((d) => batch.delete(d.ref));
  batch.delete(ref);
  await batch.commit();
  console.log('Borrado con', lines.size, 'renglones. Respaldo', file);
})();
