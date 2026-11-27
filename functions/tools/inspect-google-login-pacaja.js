/**
 * Diagnóstico de solo lectura: por qué una cuenta Google "no está registrada".
 * Cruza Firebase Auth (último ingreso) con users/{uid} (orgId, sucursales).
 * Uso: node inspect-google-login-pacaja.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getAuth } = require('firebase-admin/auth');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
(async () => {
  const branches = Object.fromEntries((await db.collection('companies').doc(COMPANY).collection('branches').get()).docs.map((d) => [d.id, d.data().name]));
  const pacaja = Object.entries(branches).filter(([, n]) => /pacaj/i.test(n || '')).map(([id]) => id);
  console.log('Sucursal Pacajá:', pacaja);
  const all = [];
  let tok;
  do { const r = await getAuth().listUsers(1000, tok); all.push(...r.users); tok = r.pageToken; } while (tok);
  const docs = Object.fromEntries((await db.collection('users').get()).docs.map((d) => [d.id, d.data()]));
  const rows = all.map((u) => ({ u, d: docs[u.uid] }));
  const fmt = (s) => s ? new Date(s).toISOString().replace('T', ' ').slice(0, 16) : '—';
  console.log('\nCUENTAS DE PACAJÁ (por sucursal del perfil):');
  for (const { u, d } of rows) {
    if (!d || !(d.branchIds || []).some((b) => pacaja.includes(b))) continue;
    console.log(`- ${u.email} uid=${u.uid} proveedores=${u.providerData.map((p) => p.providerId)} disabled=${u.disabled} últimoIngreso=${fmt(u.metadata.lastSignInTime)} | perfil orgId=${d.orgId || '(VACÍO)'} rol=${d.role} activo=${d.isActive} aprobado=${d.isApproved}`);
  }
  console.log('\nCUENTAS SIN EMPRESA O SIN PERFIL, ordenadas por último ingreso (más recientes primero):');
  rows.filter(({ d }) => !d || !d.orgId)
    .sort((a, b) => new Date(b.u.metadata.lastSignInTime || 0) - new Date(a.u.metadata.lastSignInTime || 0))
    .slice(0, 15)
    .forEach(({ u, d }) => console.log(`- ${u.email} uid=${u.uid} creada=${fmt(u.metadata.creationTime)} últimoIngreso=${fmt(u.metadata.lastSignInTime)} perfil=${d ? 'orgId vacío, nombre=' + d.displayName : 'NO EXISTE'}`));
  console.log('\nÚLTIMOS 10 INGRESOS EN GENERAL:');
  rows.sort((a, b) => new Date(b.u.metadata.lastSignInTime || 0) - new Date(a.u.metadata.lastSignInTime || 0)).slice(0, 10)
    .forEach(({ u, d }) => console.log(`- ${fmt(u.metadata.lastSignInTime)} ${u.email} orgId=${d?.orgId || '(vacío)'} sucursales=${(d?.branchIds || []).map((b) => branches[b] || b).join(',')}`));
})().catch((e) => { console.error(e); process.exit(1); });
