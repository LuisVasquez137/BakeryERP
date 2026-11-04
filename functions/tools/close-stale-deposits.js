/**
 * Cierra anticipos de cliente que siguen abiertos aunque el encargo ya se entregó (la caja cobró
 * sin aplicar el anticipo). NO los borra: el movimiento de entrada de la gaveta sigue apuntando a
 * ellos y explica el cuadre de ese día. Los marca APPLIED por su saldo, con una nota.
 * Solo toca los que se entregaban ANTES de --before (hora de Guatemala). Respaldo en JSON.
 * Uso (desde functions/): node tools/close-stale-deposits.js --before=2026-11-01 [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (n) => { const a = process.argv.find((x) => x.startsWith(`--${n}=`)); return a ? a.slice(n.length + 3) : null; };
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const BEFORE = Date.parse(`${arg('before')}T00:00:00-06:00`);
const APPLY = process.argv.includes('--apply');
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const r2 = (v) => Math.round((v || 0) * 100) / 100;
(async () => {
  if (!BEFORE) throw new Error('Falta --before=AAAA-MM-DD');
  const c = db.collection('companies').doc(COMPANY);
  const docs = (await c.collection('customerDeposits').where('status', '==', 'OPEN').get()).docs
    .filter((d) => ms(d.get('deliveryAt')) > 0 && ms(d.get('deliveryAt')) < BEFORE);
  console.log(`${docs.length} anticipos con entrega antes de ${arg('before')}:`);
  docs.forEach((d) => console.log(' ', d.get('folio'), d.get('customerName'), 'Q' + r2(d.get('amount'))));
  if (!APPLY) { console.log('Prueba: agrega --apply para cerrarlos.'); return; }
  const stamp = new Date().toISOString().replace(/[:.]/g, '-');
  fs.writeFileSync(`tools/backup_anticipos_${stamp}.json`, JSON.stringify(docs.map((d) => ({ id: d.id, ...d.data() })), null, 2));
  const now = Date.now();
  for (const d of docs) {
    const prev = (d.get('notes') || '').trim();
    await d.ref.update({
      status: 'APPLIED',
      appliedAmount: r2((d.get('amount') || 0) - (d.get('refundedAmount') || 0)),
      lastAppliedAt: now,
      notes: (prev ? prev + ' · ' : '') + 'Entregado sin aplicar el anticipo en caja; cerrado por el dueño el 02/11/2026.',
      updatedAt: now
    });
    console.log('  cerrado', d.get('folio'));
  }
})();
