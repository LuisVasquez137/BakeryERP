/**
 * Solo lectura: de dónde salen los negativos y la merma del producto terminado.
 *  1. Conteos de cierre: cuánto se movió cada pan ENTRE que se abrió el conteo y que se cerró
 *     (ventas sueltas, recepciones, traslados). El cierre aplica contado − foto del inicio, así
 *     que eso se vuelve merma o sobrante falso.
 *  2. Stock con signo negativo hoy, con sus últimos movimientos.
 *  3. Saldo guardado vs suma del Kardex.
 * Uso (desde functions/): node tools/inspect-stock-integrity.js [desde=2026-10-25]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));
const gt = (t) => t ? new Date(t - 6 * 3600e3).toISOString().slice(0, 16).replace('T', ' ') : '-';
const q = (n) => 'Q' + (Math.round(n * 100) / 100).toFixed(2);
const since = Date.parse((process.argv[2] || '2026-10-25') + 'T06:00:00Z');

(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const moves = (await c.collection('finishedMovements').get()).docs.map((d) => ({ id: d.id, ...d.data(), t: ms(d.get('createdAt')) }));
  const byKey = {};
  moves.forEach((m) => { (byKey[m.branchId + '_' + m.productId] ||= []).push(m); });
  Object.values(byKey).forEach((l) => l.sort((a, b) => a.t - b.t));

  // ── 1. Conteos
  const counts = (await c.collection('breadCounts').get()).docs
    .map((d) => ({ id: d.id, ...d.data(), created: ms(d.get('createdAt')), closed: ms(d.get('closedAt')) }))
    .filter((x) => x.status === 'CLOSED' && x.closed >= since)
    .sort((a, b) => a.closed - b.closed);
  let totWaste = 0, totFalse = 0, totFalseSurplus = 0;
  const perBranch = {};
  console.log('== 1. Conteos cerrados desde', gt(since));
  for (const ct of counts) {
    const lines = (await c.collection('breadCounts').doc(ct.id).collection('lines').get()).docs.map((d) => d.data());
    let waste = 0, falseWaste = 0, falseSurplus = 0; const detail = [];
    for (const ln of lines) {
      const ms_ = (byKey[ct.branchId + '_' + ln.productId] || [])
        .filter((m) => m.t > ct.created && m.t < ct.closed && m.referenceId !== ct.id);
      const drift = ms_.reduce((s, m) => s + (m.quantity || 0), 0);
      const w = ln.wasteQuantity ?? (ln.difference < 0 ? -ln.difference : 0);
      const cost = ln.unitCostSnapshot || 0;
      waste += w * cost;
      if (drift < 0 && w > 0) { const f = Math.min(w, -drift); falseWaste += f * cost; detail.push(`${ln.productName}: merma ${w}, pero ${-drift} salieron por caja/traslado mientras el conteo estaba abierto`); }
      if (drift > 0 && ln.difference > 0) { const f = Math.min(ln.difference, drift); falseSurplus += f * cost; detail.push(`${ln.productName}: sobrante ${ln.difference}, pero entraron ${drift} mientras estaba abierto`); }
    }
    totWaste += waste; totFalse += falseWaste; totFalseSurplus += falseSurplus;
    const pb = (perBranch[ct.branchName] ||= { waste: 0, falseWaste: 0, n: 0 }); pb.waste += waste; pb.falseWaste += falseWaste; pb.n++;
    const openMin = Math.round((ct.closed - ct.created) / 60000);
    console.log(`\n ${ct.branchName} ${ct.countDate} abierto ${gt(ct.created)} → cerrado ${gt(ct.closed)} (${openMin} min) por ${ct.countedByUserName}`);
    console.log(`   merma ${q(waste)} · de eso falsa por foto vieja ${q(falseWaste)} · sobrante falso ${q(falseSurplus)}`);
    detail.slice(0, 8).forEach((d) => console.log('    -', d));
    if (detail.length > 8) console.log('    …', detail.length - 8, 'más');
  }
  console.log('\n== Resumen por sucursal');
  Object.entries(perBranch).forEach(([b, v]) => console.log(' ', b.padEnd(14), v.n, 'conteos · merma', q(v.waste), '· falsa', q(v.falseWaste)));
  console.log(`  TOTAL merma ${q(totWaste)} · falsa ${q(totFalse)} · sobrante falso ${q(totFalseSurplus)}`);

  // ── 2 y 3. Stock actual
  const stocks = (await c.collection('finishedStocks').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  console.log('\n== 2. Productos con stock negativo hoy');
  const neg = stocks.filter((s) => (s.currentStock || 0) < 0).sort((a, b) => a.currentStock - b.currentStock);
  neg.forEach((s) => {
    const l = byKey[s.branchId + '_' + s.productId] || [];
    console.log(` ${s.branchName} · ${s.productName}: ${s.currentStock}`);
    l.slice(-4).forEach((m) => console.log(`     ${gt(m.t)} ${m.type.padEnd(14)} ${String(m.quantity).padStart(6)}  ${m.createdByUserName || ''} ${(m.reason || '').slice(0, 50)}`));
  });
  console.log(' Total negativos:', neg.length);

  console.log('\n== 3. Saldo guardado distinto a la suma del Kardex (|dif| ≥ 1)');
  let bad = 0;
  stocks.forEach((s) => {
    const sum = (byKey[s.branchId + '_' + s.productId] || []).reduce((a, m) => a + (m.quantity || 0), 0);
    if (Math.abs(sum - (s.currentStock || 0)) >= 1) { bad++; if (bad <= 25) console.log(` ${s.branchName} · ${s.productName}: guardado ${s.currentStock}, Kardex ${Math.round(sum * 100) / 100}`); }
  });
  console.log(' Total descuadrados:', bad, 'de', stocks.length);
})();
