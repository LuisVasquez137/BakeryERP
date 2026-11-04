/**
 * Cajas ABIERTAS cuyo turno nació de una entrega hecha desde otro equipo: la sesión nueva
 * quedó con cashierId = cuenta de quien cerró (p. ej. el dueño en su celular) en vez de la
 * cuenta de la tablet que operaba la caja. La tablet la ve "ajena" (botón "Cerrar caja").
 * Con --apply devuelve cashierId/cashierName a los de la sesión anterior (respaldo antes).
 * Uso (desde functions/): node tools/inspect-misowned-sessions.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
(async () => {
  const col = db.collection(`companies/${COMPANY}/cashSessions`);
  const open = await col.where('status', '==', 'OPEN').get();
  const fixes = [];
  for (const d of open.docs) {
    const s = d.data();
    if (s.deleted) continue;
    const prevId = s.previousSessionId;
    if (!prevId) continue;
    const prev = (await col.doc(prevId).get()).data();
    if (!prev) continue;
    const mark = prev.cashierId !== s.cashierId ? '  <-- DISTINTA CUENTA' : '';
    console.log(`${s.branchName} / ${s.registerName}: abierta ${new Date(Number(s.openedAt)).toLocaleString('es-GT')} ` +
      `cuenta=${s.cashierName} (${s.cashierId}) persona=${s.openedByEmployeeName} | anterior cuenta=${prev.cashierName} (${prev.cashierId})${mark}`);
    if (prev.cashierId !== s.cashierId) fixes.push({ id: d.id, before: { cashierId: s.cashierId, cashierName: s.cashierName }, after: { cashierId: prev.cashierId, cashierName: s.openedByEmployeeName || prev.cashierName } });
  }
  console.log(`\n${fixes.length} por corregir`);
  if (APPLY && fixes.length) {
    fs.writeFileSync(`tools/backup_misowned_sessions_${new Date().toISOString().replace(/[:.]/g, '-')}.json`, JSON.stringify(fixes, null, 2));
    for (const f of fixes) await col.doc(f.id).update(f.after);
    console.log('Corregidas.');
  }
})();
