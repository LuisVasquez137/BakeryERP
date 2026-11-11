/**
 * Corrige el turno duplicado de Democracia · caja demo 1 del 7 nov 2026.
 *
 * El cierre de Vilma (uPFr5I…) abrió DOS turnos siguientes con el mismo fondo de Q2,712.05
 * (SiSP1N… y ZUcqX4…). Glendy cobró en los dos y el dueño cerró los dos: retiros Q1,978.65 +
 * Q1,897.35 = Q3,876.00, pero en la gaveta solo había fondo + ventas de los dos turnos =
 * Q3,099.05, y amaneció con Q1,019.20 (lo que dejó ZUcqX4). Retiro real = Q2,079.85.
 *
 * Se deja ZUcqX4 como el turno bueno (de él sigue la cadena del 9 nov) y a SiSP1N se le quita el
 * fondo repetido: su retiro queda en sus ventas (Q182.50), así la tesorería suma Q2,079.85.
 * Lo original queda guardado en el mismo documento (campos *Original) y en un respaldo.
 *
 * Uso (desde functions/): node tools/fix-duplicate-shift-democracia-2026-11-07.js [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const DUP = 'SiSP1NeHpmewtCMnpM0b';
const GOOD = 'ZUcqX4YTd4b4w8ezMu0u';
const APPLY = process.argv.includes('--apply');
const r2 = (v) => Math.round((v || 0) * 100) / 100;
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const dupRef = c.collection('cashSessions').doc(DUP);
  const [dup, good] = await Promise.all([dupRef.get(), c.collection('cashSessions').doc(GOOD).get()]);
  const d = dup.data();
  if (d.duplicateOfSessionId) { console.log('Ya estaba corregido:', d.correctionNote); return; }
  if (d.previousSessionId !== good.get('previousSessionId')) throw new Error('Los turnos no salen del mismo cierre');
  const sales = r2(d.totalCashSales);
  const patch = {
    openingBalance: 0,
    openingExpected: 0,
    expectedCash: sales,
    countedCash: sales,
    difference: 0,
    closingWithdrawal: sales,
    carriedOutCash: 0,
    duplicateOfSessionId: GOOD,
    openingBalanceOriginal: d.openingBalance,
    expectedCashOriginal: d.expectedCash,
    countedCashOriginal: d.countedCash,
    differenceOriginal: d.difference,
    closingWithdrawalOriginal: d.closingWithdrawal,
    carriedOutCashOriginal: d.carriedOutCash,
    correctionNote: `Turno duplicado de ${GOOD} (mismo cierre anterior y mismo fondo Q${r2(d.openingBalance)}). ` +
      `Se quitó el fondo repetido: retiro Q${r2(d.closingWithdrawal)} → Q${sales} (sus ventas en efectivo). Corregido 10 nov 2026.`,
    correctedAt: Date.now()
  };
  console.log('Antes:', { fondo: d.openingBalance, esperado: d.expectedCash, contado: d.countedCash, retiro: d.closingWithdrawal, deja: d.carriedOutCash });
  console.log('Después:', { fondo: 0, esperado: sales, contado: sales, retiro: sales, deja: 0 });
  console.log('Retiros del 7 nov en la caja:', r2(d.closingWithdrawal + good.get('closingWithdrawal')), '→', r2(sales + good.get('closingWithdrawal')));
  if (!APPLY) { console.log('\nVista previa. Correr con --apply para escribir.'); return; }
  const backup = path.join(__dirname, `backup_turno_duplicado_${new Date().toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(backup, JSON.stringify({ [DUP]: d, [GOOD]: good.data() }, null, 2));
  await dupRef.update(patch);
  console.log('Corregido. Respaldo en', backup);
})();
