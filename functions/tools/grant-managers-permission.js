/**
 * Da un permiso a TODOS los encargados (puesto que empieza con "Encargad": turno general, turno
 * a.m., cocina, planta), a su usuario personal si lo tienen ligado (employee.userId) y a todas las
 * cuentas de tablet (isDeviceAccount): en una tablet el permiso efectivo es cuenta ∩ colaborador.
 * Solo SUMA (arrayUnion). Sin --apply solo muestra lo que haría.
 *
 * Uso (desde functions/): node tools/grant-managers-permission.js --permission=CHARGE_EMPLOYEE_DEBTS [--apply]
 * Usado el 26 nov 2026: CHARGE_EMPLOYEE_DEBTS.
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const arg = (n) => { const a = process.argv.find((x) => x.startsWith(`--${n}=`)); return a ? a.slice(n.length + 3) : null; };
const PERMISSION = arg('permission');
const APPLY = process.argv.includes('--apply');
if (!PERMISSION) { console.log('Falta --permission=NOMBRE'); process.exit(1); }

(async () => {
  const backup = { at: new Date().toISOString(), users: {}, employees: {} };
  const targets = [];
  const emps = (await db.collection(`companies/${COMPANY}/employees`).get()).docs
    .filter((d) => d.get('active') !== false && !['FIRED', 'RESIGNED'].includes(d.get('status')))
    .filter((d) => /^encargad/i.test((d.get('positionTitle') || '').trim()));
  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs;
  const userIds = new Set();
  const emails = new Set(emps.map((e) => (e.get('email') || '').toLowerCase()).filter(Boolean));
  // Cuentas personales de encargadas que no están ligadas a su ficha (26 nov 2026).
  const EXTRA_EMAILS = ['as.fa4h@hmail.com']; // Astrid Morales, Pacajá

  for (const e of emps) {
    const perms = e.get('permissions') || [];
    backup.employees[e.id] = { name: e.get('name'), permissions: perms };
    if (e.get('userId')) userIds.add(e.get('userId'));
    if (perms.includes(PERMISSION)) { console.log('ya tiene    ', e.get('name')); continue; }
    console.log('colaborador ', e.get('name'), '·', e.get('branchName'), '·', e.get('positionTitle'));
    targets.push(e.ref);
  }
  for (const u of users) {
    const email = (u.get('email') || '').toLowerCase();
    const linked = userIds.has(u.id) || emails.has(email) || EXTRA_EMAILS.includes(email);
    const device = u.get('isDeviceAccount') === true;
    if (!linked && !device) continue;
    if (u.get('role') === 'OWNER') continue;
    const perms = u.get('permissions') || [];
    backup.users[u.id] = { email: u.get('email'), permissions: perms };
    if (perms.includes(PERMISSION)) { console.log('ya tiene    ', u.get('email')); continue; }
    console.log(device ? 'tablet      ' : 'usuario     ', u.get('email'));
    targets.push(u.ref);
  }

  const file = `tools/backup_grant_${PERMISSION}_${backup.at.replace(/[:.]/g, '-')}.json`;
  console.log(`\n${targets.length} por actualizar`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  const batch = db.batch();
  targets.forEach((ref) => batch.update(ref, { permissions: FieldValue.arrayUnion(PERMISSION) }));
  await batch.commit();
  console.log(`Listo. Respaldo: ${file}`);
})();
