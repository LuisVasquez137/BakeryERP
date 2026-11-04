/**
 * Solo lectura: anticipos de cliente abiertos (con saldo), con su entrega y su pedido ligado.
 * Uso (desde functions/): node tools/inspect-open-deposits.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const r2 = (v) => Math.round((v || 0) * 100) / 100;
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ') : '-';
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const docs = (await c.collection('customerDeposits').get()).docs;
  const open = docs.map((d) => ({ id: d.id, ...d.data() }))
    .filter((d) => d.status === 'OPEN' && r2((d.amount || 0) - (d.appliedAmount || 0) - (d.refundedAmount || 0)) > 0.004)
    .sort((a, z) => ms(a.deliveryAt) - ms(z.deliveryAt));
  console.log(`Total anticipos: ${docs.length}; abiertos: ${open.length}`);
  for (const d of open) {
    let order = '';
    if (d.customerOrderId) {
      const o = await c.collection('customerOrders').doc(d.customerOrderId).get();
      order = o.exists ? `pedido ${o.get('status')}` : 'pedido NO EXISTE';
    }
    const rem = r2((d.amount || 0) - (d.appliedAmount || 0) - (d.refundedAmount || 0));
    console.log(`${d.folio} | ${d.customerName} | entrega ${gt(ms(d.deliveryAt))} ${d.deliveryLabel || ''} | Q${r2(d.amount)} saldo Q${rem} ${d.method} | dejó ${d.branchName} recoge ${d.pickupBranchName || '-'} | recibido ${gt(ms(d.receivedAt))} | ${order} | ${d.description || ''}`);
  }
})();
