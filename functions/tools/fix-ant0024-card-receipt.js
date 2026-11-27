/**
 * Una vez (27 nov 2026): el anticipo ANT-0024 (Q170 tarjeta, Bombero caja 2, 25 nov) se cobró
 * antes de que los anticipos con tarjeta sumaran a la caja. Le suma totalCardReceipts al turno
 * para que Tesorería cuente el dinero que llegó al banco. Idempotente: no hace nada si ya está.
 * Uso (desde functions/): node tools/fix-ant0024-card-receipt.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const APPLY = process.argv.includes('--apply');
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const SESSION = '6JbqF22Zila00ffM63sH_siguiente';
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const dep = (await c.collection('customerDeposits').where('folio', '==', 'ANT-0024').get()).docs[0];
  if (!dep || dep.get('sessionId') !== SESSION || dep.get('method') !== 'CARD') throw new Error('El anticipo no es el esperado');
  const ref = c.collection('cashSessions').doc(SESSION);
  await db.runTransaction(async (tx) => {
    const s = await tx.get(ref);
    if (!s.exists) throw new Error('No existe el turno');
    const cur = s.get('totalCardReceipts') || 0;
    console.log(`Turno ${SESSION} ${s.get('branchName')} · ${s.get('registerName')} totalCardSales=${s.get('totalCardSales')} totalCardReceipts=${cur}`);
    if (cur > 0.004) { console.log('Ya tiene el anticipo sumado: nada que hacer.'); return; }
    if (!APPLY) { console.log(`Vista previa: totalCardReceipts quedaría en ${dep.get('amount')}. Correr con --apply.`); return; }
    tx.update(ref, { totalCardReceipts: dep.get('amount') });
    console.log(`Aplicado: totalCardReceipts = ${dep.get('amount')}`);
  });
})().catch((e) => { console.error(e); process.exit(1); });
