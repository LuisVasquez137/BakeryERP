/**
 * Quita MANAGE_USERS a la cuenta (tablet) de Pacajá. Pedido del dueño 26 nov 2026.
 * Respaldo antes. Sin --apply solo muestra lo que haría.
 * Uso (desde functions/): node tools/revoke-pacaja-manage-users.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore, FieldValue } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');

(async () => {
  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs;
  const targets = users.filter((u) => u.get('role') !== 'OWNER' &&
    (u.get('permissions') || []).includes('MANAGE_USERS'));
  const backup = { at: new Date().toISOString(), users: {} };
  for (const u of targets) {
    console.log(u.get('email'), '| device:', !!u.get('isDeviceAccount'), '| ramas:', (u.get('branchIds') || []).join(','));
    backup.users[u.id] = { email: u.get('email'), permissions: u.get('permissions') };
  }
  const pacaja = targets.filter((u) => /pacaja/i.test(u.get('email') || ''));
  console.log(`\nCon MANAGE_USERS: ${targets.length}. De Pacajá: ${pacaja.length}`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const file = `tools/backup_revoke_pacaja_manage_users_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  for (const u of pacaja) await u.ref.update({ permissions: FieldValue.arrayRemove('MANAGE_USERS') });
  console.log(`Listo. Respaldo: ${file}`);
})();
