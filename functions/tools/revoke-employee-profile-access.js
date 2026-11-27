/**
 * Quita el acceso a las fichas de colaboradores a todos menos a los dueños (OWNER ya los tiene
 * implícitos). Decisión del dueño 26 nov 2026: solo él y Sindel ven las fichas. Quita de users y
 * de employees: MANAGE_EMPLOYEES y los VIEW_EMPLOYEE_* (pestañas de la ficha). Respaldo antes.
 * Sin --apply solo muestra lo que haría.
 *
 * Uso (desde functions/): node tools/revoke-employee-profile-access.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const REVOKE = ['MANAGE_EMPLOYEES', 'VIEW_EMPLOYEE_SALARY', 'VIEW_EMPLOYEE_ATTENDANCE', 'VIEW_EMPLOYEE_DOCUMENTS',
  'VIEW_EMPLOYEE_HISTORY', 'VIEW_EMPLOYEE_CREDIT', 'VIEW_EMPLOYEE_ACCESS'];

(async () => {
  const backup = { at: new Date().toISOString(), users: {}, employees: {} };
  const targets = [];
  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs;
  for (const u of users) {
    if (u.get('role') === 'OWNER') continue;
    const perms = u.get('permissions') || [];
    const has = perms.filter((p) => REVOKE.includes(p));
    if (!has.length) continue;
    backup.users[u.id] = { email: u.get('email'), permissions: perms };
    console.log('usuario    ', u.get('email'), '→ quitar', has.join(', '));
    targets.push([u.ref, has]);
  }
  const emps = (await db.collection(`companies/${COMPANY}/employees`).get()).docs;
  for (const e of emps) {
    const perms = e.get('permissions') || [];
    const has = perms.filter((p) => REVOKE.includes(p));
    if (!has.length) continue;
    backup.employees[e.id] = { name: e.get('name'), permissions: perms };
    console.log('colaborador', e.get('name'), '→ quitar', has.join(', '));
    targets.push([e.ref, has]);
  }
  console.log(`\n${targets.length} por actualizar`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const file = `tools/backup_revoke_employee_profile_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  const batch = db.batch();
  targets.forEach(([ref, has]) => batch.update(ref, { permissions: FieldValue.arrayRemove(...has) }));
  await batch.commit();
  console.log(`Listo. Respaldo: ${file}`);
})();
