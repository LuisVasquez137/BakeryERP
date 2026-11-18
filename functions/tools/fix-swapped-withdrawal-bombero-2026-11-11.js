/**
 * Bombero, caja 1, miércoles 11 nov 2026: al cuadrar a media jornada se anotó retiro Q528 / deja
 * Q2,050, pero fue al revés (se retiró Q2,050 y quedaron Q528). Corrige el turno cuadrado
 * (closingWithdrawal/carriedOutCash) y el siguiente, que heredó el fondo equivocado
 * (openingBalance/openingExpected/expectedCash/difference). Lo contado no se toca.
 * La Tesorería deriva el retiro de closingWithdrawal (lo cerró el dueño), así que se corrige sola.
 * Uso (desde functions/): node tools/fix-swapped-withdrawal-bombero-2026-11-11.js [--apply]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const SQUARED = 'pjFN2EjOb9l5iLLF4Ogg_siguiente';
const NEXT = 'pjFN2EjOb9l5iLLF4Ogg_siguiente_siguiente';
const WITHDRAWN = 2050;
const apply = process.argv.includes('--apply');
const r2 = (v) => Math.round(v * 100) / 100;
const addNote = (old, note) => [old, note].filter(Boolean).join(' · ');
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const aRef = c.collection('cashSessions').doc(SQUARED);
  const bRef = c.collection('cashSessions').doc(NEXT);
  const a = (await aRef.get()).data();
  const b = (await bRef.get()).data();
  if (!a || !b || a.status !== 'CLOSED' || b.status !== 'CLOSED' || b.previousSessionId !== SQUARED) throw new Error('Los turnos no están como se esperaba');
  const later = (await c.collection('cashSessions').where('registerId', '==', b.registerId).get()).docs
    .filter((d) => (d.get('openedAt') || 0) > (b.closedAt || 0));
  if (later.length) throw new Error('Ya abrió un turno después en esa caja; revisar su openingExpected a mano');

  const left = r2(a.countedCash - WITHDRAWN);
  const expected = r2(left + (b.totalCashSales || 0) + (b.totalMovementsIn || 0) - (b.totalMovementsOut || 0));
  const difference = r2(b.countedCash - expected);
  const aPatch = {
    closingWithdrawal: WITHDRAWN, carriedOutCash: left,
    notes: addNote(a.notes, `Corregido 12 nov: el retiro fue Q ${WITHDRAWN.toFixed(2)} y quedaron Q ${left.toFixed(2)} (se había anotado al revés: retiro Q ${r2(a.closingWithdrawal).toFixed(2)}, deja Q ${r2(a.carriedOutCash).toFixed(2)}).`),
  };
  const bPatch = {
    openingBalance: left, openingExpected: left, expectedCash: expected, difference,
    notes: addNote(b.notes, `Corregido 12 nov: recibió Q ${left.toFixed(2)}, no Q ${r2(b.openingBalance).toFixed(2)} (retiro anotado al revés en el turno anterior). Diferencia antes: Q ${r2(b.difference).toFixed(2)}.`),
  };
  console.log(SQUARED, { antes: { closingWithdrawal: a.closingWithdrawal, carriedOutCash: a.carriedOutCash }, despues: aPatch });
  console.log(NEXT, { antes: { openingBalance: b.openingBalance, expectedCash: b.expectedCash, countedCash: b.countedCash, difference: b.difference }, despues: bPatch });
  if (apply) {
    const batch = db.batch();
    batch.update(aRef, aPatch);
    batch.update(bRef, bPatch);
    await batch.commit();
  }
  console.log(apply ? 'Aplicado.' : 'Simulación: agrega --apply para guardar.');
})().catch((e) => { console.error(e.message); process.exit(1); });
