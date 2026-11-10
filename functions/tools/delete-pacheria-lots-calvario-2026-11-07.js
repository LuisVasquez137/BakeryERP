/**
 * Borra los lotes de paches del 12 y 14 nov 2026 que se armaron por error el sáb 7 nov (uno desde
 * la cuenta de Calvario). No descontaron insumos ni crearon notas: solo existen el lote y sus
 * líneas. Los pedidos (PENDING) no se tocan. Respaldo JSON antes de borrar; se niega si algún
 * lote ya arrancó, descontó o tiene notas.
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const IDS = ['pache_47824fd8d75f146b360080b66951ae99_2026-11-12', 'pache_47824fd8d75f146b360080b66951ae99_2026-11-14'];
(async () => {
  const backup = [];
  for (const id of IDS) {
    const ref = db.doc(`${C}/productionLots/${id}`);
    const s = await ref.get();
    if (!s.exists) { console.log('no existe', id); continue; }
    const x = s.data();
    const notes = (await db.collection(`${C}/dispatchNotes`).where('productionLotId', '==', id).get()).size;
    if (x.status !== 'OPEN' || x.stockDeducted || x.startedAt || notes > 0) {
      console.error('El lote', id, 'ya avanzó (status', x.status, ', notas', notes, '): no se borra nada.'); process.exit(1);
    }
    const lines = (await ref.collection('lines').get()).docs;
    backup.push({ path: ref.path, data: x, lines: lines.map(l => ({ path: l.ref.path, data: l.data() })) });
  }
  const file = path.join(__dirname, `backup_pacheria_lotes_calvario_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log('Respaldo:', path.basename(file));
  for (const b of backup) {
    const batch = db.batch();
    b.lines.forEach(l => batch.delete(db.doc(l.path)));
    batch.delete(db.doc(b.path));
    await batch.commit();
    console.log('borrado', b.path, `(${b.lines.length} líneas)`);
  }
})();
