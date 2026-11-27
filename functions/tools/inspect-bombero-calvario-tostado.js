/**
 * Solo lectura (27 nov 2026): qué pasó con 4 moldes integrales tostados en Bombero que se
 * trasladaron a Calvario el 26 nov. Traslados entre las dos sucursales desde --since, productos
 * "integral"/"tostad", sus saldos y su Kardex en las dos sucursales.
 * Uso (desde functions/): node tools/inspect-bombero-calvario-tostado.js [--since=2026-11-25T06:00:00Z]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const arg = (n) => { const a = process.argv.find((x) => x.startsWith(`--${n}=`)); return a ? a.slice(n.length + 3) : null; };
const COMPANY = arg('company') || 'tiO54slG1n9sk6k2ePCD';
const SINCE = Date.parse(arg('since') || '2026-11-25T06:00:00Z');
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().replace('T', ' ').slice(0, 16) + ' GT' : '-';
const r2 = (v) => Math.round((v || 0) * 100) / 100;
(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const branches = (await c.collection('branches').get()).docs;
  const bName = Object.fromEntries(branches.map((b) => [b.id, b.get('name')]));
  const bom = branches.find((b) => /bombero/i.test(b.get('name')));
  const cal = branches.find((b) => /calvario/i.test(b.get('name')));
  console.log('Bombero', bom.id, '| Calvario', cal.id);

  const products = (await c.collection('products').get()).docs
    .filter((p) => /integral|tostad|molde/i.test(p.get('name') || ''));
  console.log('\n== Productos');
  products.forEach((p) => console.log(p.id, '|', p.get('name'), '| activo', p.get('isActive'),
    '| transformFrom', p.get('transformSourceProductId') || p.get('madeFromProductId') || '-',
    '| producingBranch', bName[p.get('producingBranchId')] || '-', '| bagsAtCounter', p.get('bagsAtCounter')));

  console.log('\n== Traslados desde', gt(SINCE));
  const tr = (await c.collection('stockTransfers').get()).docs
    .filter((d) => Math.max(ms(d.get('createdAt')), ms(d.get('sentAt')), ms(d.get('receivedAt'))) >= SINCE)
    .filter((d) => [bom.id, cal.id].includes(d.get('fromBranchId')) || [bom.id, cal.id].includes(d.get('toBranchId')))
    .sort((a, z) => ms(a.get('createdAt')) - ms(z.get('createdAt')));
  for (const d of tr) {
    const x = d.data();
    console.log(`\n-- ${d.id} folio=${x.folio || '-'} ${bName[x.fromBranchId]} → ${bName[x.toBranchId]} status=${x.status}`);
    console.log('   creado', gt(ms(x.createdAt)), 'por', x.createdByUserName || x.sentByUserName || '-',
      '| enviado', gt(ms(x.sentAt)), '| recibido', gt(ms(x.receivedAt)), 'por', x.receivedByUserName || '-',
      '| pedido?', x.isRequest || x.kind || '-', '| stockPending', x.stockPending);
    (x.lineItemNames || []).forEach((n, i) => console.log(`   · ${x.lineKinds?.[i]} ${n} (${x.lineItemIds?.[i]}) envió=${x.lineQuantities?.[i]} recibió=${x.lineReceivedQuantities?.[i]} pidió=${x.lineRequestedQuantities?.[i]} costo=${x.lineUnitCosts?.[i]}`));
    const extra = Object.keys(x).filter((k) => !k.startsWith('line')).sort();
    console.log('   campos:', extra.join(','));
  }

  console.log('\n== Saldos y Kardex de producto terminado');
  for (const p of products) {
    for (const b of [bom, cal]) {
      const st = await c.collection('finishedStocks').doc(`${b.id}_${p.id}`).get();
      const mv = (await c.collection('finishedMovements').where('productId', '==', p.id).get()).docs
        .filter((m) => m.get('branchId') === b.id && ms(m.get('createdAt')) >= SINCE)
        .sort((a, z) => ms(a.get('createdAt')) - ms(z.get('createdAt')));
      if (!st.exists && mv.length === 0) continue;
      console.log(`\n${p.get('name')} @ ${b.get('name')}: saldo=${st.exists ? r2(st.get('quantity')) : '-'}`);
      mv.forEach((m) => console.log(`   ${gt(ms(m.get('createdAt')))} ${m.get('type')} ${m.get('quantity')} ref=${m.get('referenceType') || ''}:${m.get('referenceId') || ''} antes=${m.get('balanceBefore')} desp=${m.get('balanceAfter')} ${m.get('notes') || m.get('reason') || ''} ${m.get('createdByUserName') || ''}`));
    }
  }
})().catch((e) => { console.error(e); process.exit(1); });
