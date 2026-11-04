/**
 * Da un permiso a la cuenta de tablet de cada sucursal y a su encargada de turno general. En una
 * tablet los permisos efectivos son cuenta ∩ colaborador (ver arquitectura/seguridad-accesos.md),
 * por eso van los dos. Solo SUMA el permiso (arrayUnion): no toca los demás. Sin --apply solo
 * muestra lo que haría.
 *
 * Uso (desde functions/):
 *   node tools/grant-branch-permission.js --permission=MANAGE_PROMOTIONS [--branches=bombero,calvario] [--apply]
 * Usado el 3 nov 2026: MANAGE_PROMOTIONS (las 5) y WITHDRAW_AT_CLOSE (bombero, democracia, salida, pacaja).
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

// Cuenta de la tablet de la sucursal y su encargada de turno general.
const BRANCHES = {
  bombero:    { account: 'sabropanbombero2@gmail.com',  manager: 'Gladys Ivonne Calderon Puac' },
  calvario:   { account: 'sabropancalvario2@gmail.com', manager: 'Debora Elizabeth Hernandez Giron' },
  democracia: { account: 'sabropanzona3@gmail.com',     manager: 'Vilma Zoraida Pérez Méndez' },
  salida:     { account: 'sabropansalida2@gmail.com',   manager: 'Ingrid Lisseth López Gramajo Vda. De De León' },
  pacaja:     { account: 'sabropanpacaja@gmail.com',    manager: 'Astrid Fabiola Morales Cifuentes' },
};
const chosen = (arg('branches') || Object.keys(BRANCHES).join(',')).split(',').map((b) => b.trim());
const unknown = chosen.filter((b) => !BRANCHES[b]);
if (unknown.length) { console.log('Sucursal desconocida:', unknown.join(', ')); process.exit(1); }
const DEVICE_ACCOUNTS = chosen.map((b) => BRANCHES[b].account);
const MANAGERS = chosen.map((b) => BRANCHES[b].manager);

(async () => {
  const backup = { at: new Date().toISOString(), users: {}, employees: {} };
  const targets = [];

  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs;
  for (const email of DEVICE_ACCOUNTS) {
    const u = users.find((d) => d.get('email') === email);
    if (!u) { console.log('NO ENCONTRADA cuenta', email); continue; }
    const perms = u.get('permissions') || [];
    backup.users[u.id] = { email, permissions: perms };
    if (perms.includes(PERMISSION)) { console.log('ya tiene   ', email); continue; }
    if (u.get('isDeviceAccount') !== true) console.log('  ojo: no está marcada como equipo', email);
    console.log('dar a cuenta', email, `(${(u.get('branchIds') || []).length} sucursal)`);
    targets.push(u.ref);
  }

  const emps = (await db.collection(`companies/${COMPANY}/employees`).get()).docs;
  for (const name of MANAGERS) {
    const e = emps.find((d) => d.get('name') === name && d.get('active') !== false);
    if (!e) { console.log('NO ENCONTRADA colaboradora', name); continue; }
    const perms = e.get('permissions') || [];
    backup.employees[e.id] = { name, permissions: perms };
    if (perms.includes(PERMISSION)) { console.log('ya tiene   ', name); continue; }
    console.log('dar a      ', name, '·', e.get('branchName'), '· PIN', e.get('pinStatus') || 'NONE');
    targets.push(e.ref);
  }

  const file = `tools/backup_grant_${PERMISSION}_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log(`\nRespaldo: ${file} · ${targets.length} por actualizar`);
  if (!APPLY) { fs.unlinkSync(file); console.log('Simulación (sin respaldo). Para escribir: --apply'); return; }
  const batch = db.batch();
  targets.forEach((ref) => batch.update(ref, { permissions: FieldValue.arrayUnion(PERMISSION) }));
  await batch.commit();
  console.log('Listo.');
})();
