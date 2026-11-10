/** Solo lectura. Detalle de Kardex y de uso en recetas de las dos levaduras. */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const FL = 'ad8e038cf65944d058208bcc3ae9aaa4';
const LV = 'f66001476b3d260c0e5787a23f4f6033';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ') : '-';

(async () => {
  for (const [id, label] of [[LV, 'Levadura'], [FL, 'Levadura Fleishman']]) {
    const mv = (await c.collection('ingredients').doc(id).collection('movements').get()).docs.map((d) => d.data())
      .sort((a, b) => ms(a.date) - ms(b.date));
    console.log(`\n== Kardex ${label}`);
    const show = label === 'Levadura' ? mv : [...mv.filter((m) => m.type !== 'PRODUCCION'), ...mv.slice(-6)];
    show.forEach((m) => console.log(`  ${gt(ms(m.date))} ${m.type.padEnd(10)} ${m.branchName || m.branchId} qty=${m.quantity} ${m.unit || ''} antes=${m.balanceBefore} despues=${m.balanceAfter} costo=${m.unitCost ?? ''} ${m.notes || m.reference || ''}`));
    const sum = {};
    mv.forEach((m) => { const k = (m.branchName || m.branchId) + ' ' + m.type; sum[k] = (sum[k] || 0) + (m.quantity || 0); });
    console.log('  sumas:', JSON.stringify(sum));
  }
  console.log('\n== Componentes de receta');
  const recipes = (await c.collection('recipes').get()).docs;
  for (const r of recipes) {
    for (const comp of (await r.ref.collection('components').get()).docs) {
      const iid = comp.get('ingredientId');
      if (iid !== FL && iid !== LV) continue;
      const d = comp.data();
      console.log(`  ${(r.get('name') || '').padEnd(32)} ${iid === LV ? 'LEVADURA ' : 'FLEISHMAN'} ${JSON.stringify({ q: d.quantity, u: d.unit, pct: d.percentage ?? d.bakerPercentage, name: d.ingredientName })}`);
    }
  }
  for (const p of (await c.collection('preparations').get()).docs) {
    for (const ing of (await p.ref.collection('ingredients').get()).docs) {
      if (ing.get('ingredientId') !== FL && ing.get('ingredientId') !== LV) continue;
      console.log(`  PREP ${p.get('name')} ${JSON.stringify(ing.data())}`);
    }
  }
  const t = await c.collection('stockTransfers').doc('Ho2kCaoWjYAeTia7wwVb').get();
  console.log('\n== Traslado', JSON.stringify({ status: t.get('status'), from: t.get('fromBranchName'), to: t.get('toBranchName'), created: gt(ms(t.get('createdAt'))) }));
})().catch((e) => { console.error(e); process.exit(1); });
