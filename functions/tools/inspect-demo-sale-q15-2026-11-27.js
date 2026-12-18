/**
 * 27 nov 2026: busca la venta de prueba de Q15 (pago dividido) en la caja "demo prueba" abierta
 * hoy por Luis Fernando. Solo lee.
 * Uso (desde functions/): node tools/inspect-demo-sale-q15-2026-11-27.js
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const since = new Date('2026-11-27T00:00:00-06:00').getTime();
  const ses = await db.collection(`${C}/cashSessions`).where('status', '==', 'OPEN').get();
  const demo = ses.docs.filter((d) => /demo|prueba/i.test(d.get('registerName') || ''));
  for (const s of demo) {
    console.log('SESION', s.id, s.get('registerName'), '|', s.get('cashierName'), '|', s.get('branchName'), '| abierta', new Date(Number(s.get('openedAt') || 0)).toISOString());
    const sales = await db.collection(`${C}/sales`).where('sessionId', '==', s.id).get();
    sales.docs.forEach((d) => {
      const x = d.data();
      console.log('  VENTA', d.id, x.status, 'Q' + x.total, x.paymentMethod, JSON.stringify(x.paymentBreakdown || {}),
        'dio', x.tenderedAmount, 'vuelto', x.changeAmount, new Date(Number(x.createdAt || 0)).toISOString(),
        'lineas', (x.lines || []).map((l) => `${l.quantity}x ${l.productName}`).join(', '), 'checkout', x.checkoutId, 'fel', x.felStatus || '');
    });
  }
  if (!demo.length) console.log('Sin sesiones abiertas demo; abiertas:', ses.docs.map((d) => d.get('registerName')));
})();
