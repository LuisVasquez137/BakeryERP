/**
 * 20 nov 2026: en Planilla → Vacaciones se anotó por error que Viviana Raquel Gonzalez Ramos ya
 * gozó sus vacaciones. Se borra la planilla de id fijo vacaciones_N para que vuelva a
 * "pendiente". Solo borra si es "gozadas" (monto 0, sin cuenta): una pagada movió dinero.
 * Uso (desde functions/): node tools/undo-vacation-viviana-2026-11-20.js        (vista previa)
 *                         node tools/undo-vacation-viviana-2026-11-20.js --apply
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const norm = (s) => (s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();

(async () => {
  const emps = await db.collection(`companies/${COMPANY}/employees`).get();
  const matches = emps.docs.filter((d) => norm(d.get('name')).includes('viviana'));
  if (matches.length !== 1) {
    console.log('Coincidencias con "viviana":', matches.map((d) => `${d.id} ${d.get('name')}`));
    if (matches.length === 0) return;
    return console.log('Más de una; revisar antes de seguir.');
  }
  const emp = matches[0];
  console.log('Colaboradora:', emp.id, emp.get('name'));
  const recs = await emp.ref.collection('payroll').get();
  const vac = recs.docs.filter((d) => d.id.startsWith('vacaciones_'));
  vac.forEach((d) => console.log(' ', d.id, JSON.stringify({
    totalGross: d.get('totalGross'), vacationDays: d.get('vacationDays'),
    paidFromAccountId: d.get('paidFromAccountId'), notes: d.get('notes'),
    paymentDate: d.get('paymentDate'), createdAt: d.get('createdAt'), updatedAt: d.get('updatedAt'),
  })));
  const target = vac.filter((d) => (d.get('totalGross') || 0) === 0 && !d.get('paidFromAccountId'));
  if (target.length !== 1) return console.log(`Registros "gozadas" encontrados: ${target.length}; no se borra nada.`);
  if (!APPLY) return console.log('Vista previa. Se borraría', target[0].id, '— correr con --apply.');
  const file = `tools/backup_vacation_viviana_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify({ path: target[0].ref.path, data: target[0].data() }, null, 1));
  await target[0].ref.delete();
  console.log('Borrado', target[0].ref.path, '. Respaldo', file);
})();
