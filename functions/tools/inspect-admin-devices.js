/**
 * Solo lectura: administradores (OWNER/ADMIN) de la empresa y qué aparatos reciben su push.
 * Sirve para saber si a alguien le va a sonar el código de entrega de efectivo
 * (functions/access/cashPickup.js).
 *
 * Uso: node inspect-admin-devices.js [--company=<id>]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (k, d) => (process.argv.find((a) => a.startsWith(`--${k}=`)) || '').split('=')[1] || d;
const COMPANY = arg('company', 'tiO54slG1n9sk6k2ePCD');

(async () => {
  const users = (await db.collection('users').where('orgId', '==', COMPANY).get()).docs
    .filter((u) => ['OWNER', 'ADMIN'].includes(u.get('role')));
  for (const u of users) {
    const tokens = (await db.collection(`companies/${COMPANY}/deviceTokens`).where('userId', '==', u.id).get()).docs
      .map((t) => `${t.get('platform')} ${new Date(Number(t.get('updatedAt'))).toISOString().slice(0, 10)}`);
    console.log(`- ${u.get('displayName')} | ${u.get('role')} | activo=${u.get('isActive')} aprobado=${u.get('isApproved')} equipo=${u.get('isDeviceAccount')} | ${tokens.join(', ') || 'SIN APARATOS'}`);
  }
})().catch((e) => { console.error(e); process.exit(1); });
