// Solo lectura: ventas de ComandaYa cuyas líneas no suman el total.
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const q = await db.collection(`${C}/sales`).where('source', '==', 'COMANDAYA').get();
  let bad = 0, inv = 0;
  for (const d of q.docs) {
    const s = d.data();
    const ls = await db.collection(`${C}/sales/${d.id}/lines`).get();
    const sum = ls.docs.reduce((a, l) => a + (Number(l.data().subtotal) || 0), 0);
    const expected = (Number(s.subtotal) || 0);
    const net = sum - (Number(s.discount)||0) + (Number(s.externalDeliveryFee)||0);
    if (Math.abs(net - (Number(s.total)||0)) > 0.01) {
      bad++;
      const facturada = ['CERTIFICADO','ANULADO','SOLICITADA','PENDIENTE','RECHAZADO'].includes(s.invoiceStatus);
      if (facturada) inv++;
      console.log(new Date(s.createdAt).toISOString().slice(0,16), d.id, s.branchName, 'orden', s.externalOrderNumber,
        'total', s.total, 'subtotal', expected, 'lineas', sum.toFixed(2), 'desc', s.discount, 'dom', s.externalDeliveryFee,
        'fact', s.invoiceStatus || '-', s.invoiceNumero || '', s.status);
    }
  }
  console.log('ventas COMANDAYA', q.size, 'descuadradas', bad, 'con factura', inv);
})();
