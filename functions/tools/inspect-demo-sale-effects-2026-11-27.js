/** 27 nov 2026: qué dejó escrito la venta de prueba vrUF54vefe5moca3m9vc. Solo lee. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const SALE = 'vrUF54vefe5moca3m9vc';
(async () => {
  const s = await db.doc(`${C}/sales/${SALE}`).get();
  console.log('VENTA', JSON.stringify(s.data(), null, 1).slice(0, 2500));
  const subs = await s.ref.listCollections();
  for (const c of subs) { const q = await c.get(); console.log('SUBCOL', c.id, q.size); q.docs.forEach((d) => console.log('  ', JSON.stringify(d.data()).slice(0, 300))); }
  for (const col of ['finishedMovements', 'cashMovements', 'treasuryMovements', 'creditMovements', 'saleVoids', 'notifications']) {
    for (const f of ['referenceId', 'saleId']) {
      const q = await db.collection(`${C}/${col}`).where(f, '==', SALE).get().catch(() => null);
      if (q && !q.empty) { console.log(col, f, q.size); q.docs.forEach((d) => console.log('  ', d.id, JSON.stringify(d.data()).slice(0, 300))); }
    }
  }
  const all = await db.listCollections ? null : null;
  const cols = await db.doc(C).listCollections();
  console.log('COLECCIONES', cols.map((c) => c.id).join(','));
})();
