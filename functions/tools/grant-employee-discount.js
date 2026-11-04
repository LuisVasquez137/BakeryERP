/**
 * Activa el derecho a descuento de colaborador (CreditAccount.cashDiscountEligible) en la cuenta de
 * cada colaborador ACTIVO. El % lo pone cada producto (pestaña Precios). Escritura parcial (update):
 * no toca saldo ni cargos. Guarda respaldo del valor anterior. Sin --apply solo muestra.
 * Uso (desde functions/): node tools/grant-employee-discount.js [--apply]
 * Usado el 4 nov 2026: 23 colaboradores activos de Sabropan (Luis Fernando ya lo tenía).
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
(async () => {
  const emps = new Map((await db.collection(`companies/${COMPANY}/employees`).get()).docs.map((d) => [d.id, d.data()]));
  const accs = (await db.collection(`companies/${COMPANY}/creditAccounts`).where('type', '==', 'EMPLOYEE').get()).docs;
  const todo = accs.filter((a) => emps.get(a.get('employeeId'))?.status === 'ACTIVE' && a.get('cashDiscountEligible') !== true);
  todo.forEach((a) => console.log('  +', a.get('name')));
  console.log(`${todo.length} cuentas por activar`);
  if (!APPLY || !todo.length) return;
  fs.writeFileSync(`tools/backup_employee_discount_${new Date().toISOString().replace(/[:.]/g, '-')}.json`,
    JSON.stringify(todo.map((a) => ({ id: a.id, name: a.get('name'), cashDiscountEligible: a.get('cashDiscountEligible') ?? null })), null, 2));
  const batch = db.batch();
  todo.forEach((a) => batch.update(a.ref, { cashDiscountEligible: true, updatedAt: Date.now() }));
  await batch.commit();
  console.log('Listo.');
})();
