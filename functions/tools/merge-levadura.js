/**
 * Junta "Levadura" y "Levadura Fleishman" en UN insumo "Levadura" (nov 2026).
 *
 * Por qué así:
 *  - Sobrevive el documento de Fleishman (ad8e…): lo usan 22 recetas y 2 esponjas, tiene la
 *    historia larga del Kardex y sus unidades son oz/lb. El de "Levadura" (f660…) tiene como
 *    unidad base "unidad", con una presentación de 50 lb: la conversión no existe, así que
 *    cada caja entró como "1" y lo que bajaba producción no era ni cajas ni libras. Su stock
 *    no se puede pasar tal cual: no está en ninguna unidad que se pueda convertir.
 *  - Cada proveedor queda como una presentación con su marca. La de Domos conserva su id
 *    (cabdaabadcadf094), así las 3 compras viejas siguen apuntando a una presentación que existe.
 *  - El viejo NO se borra: queda inactivo con su Kardex cerrado en cero (un AJUSTE por sucursal)
 *    y sus lotes agotados. Compras y traslado viejos lo siguen nombrando.
 *  - El stock del que sobrevive se pone con el CONTEO FÍSICO, también como AJUSTE: el saldo de
 *    Bombero (99,034 oz) viene de dos "Ingreso manual" de prueba (110,000 oz) y no es real.
 *
 * Uso (ADC):
 *   node merge-levadura.js --marca-domos=Saf --bombero-lb=40 --calvario-lb=6        (dry run)
 *   node merge-levadura.js --marca-domos=Saf --bombero-lb=40 --calvario-lb=6 --apply
 * Sin --bombero-lb / --calvario-lb no toca el stock del que sobrevive (se ajusta luego en la app).
 * Idempotente: correrlo de nuevo no duplica movimientos (los ajustes se escriben por diferencia).
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const KEEP = 'ad8e038cf65944d058208bcc3ae9aaa4'; // Levadura Fleishman → "Levadura"
const OLD = 'f66001476b3d260c0e5787a23f4f6033';  // Levadura (unidad base "unidad")
const NEW_NAME = 'Levadura';
const OLD_NAME = 'Levadura (antigua, unida a Levadura)';
const BRANCHES = { bombero: '47824fd8d75f146b360080b66951ae99', calvario: '53c294ebcae3b67508c3ddb786c01324' };

const arg = (k) => process.argv.find((a) => a.startsWith(`--${k}=`))?.split('=')[1];
const APPLY = process.argv.includes('--apply');
const brandDomos = arg('marca-domos') ?? '';
const counts = { bombero: arg('bombero-lb'), calvario: arg('calvario-lb') };
const now = Date.now();
const NOTE = 'Unión de Levadura y Levadura Fleishman en un solo insumo';

(async () => {
  const c = db.collection('companies').doc(COMPANY);
  const ing = (id) => c.collection('ingredients').doc(id);
  const keepSnap = await ing(KEEP).get();
  const oldSnap = await ing(OLD).get();
  if (!keepSnap.exists || !oldSnap.exists) throw new Error('No encuentro alguno de los dos insumos');

  const backup = { keep: keepSnap.data(), old: oldSnap.data(), formats: {}, stocks: {}, lots: [], components: [], preps: [] };
  const writes = [];   // [descripción, fn]
  const plan = (desc, fn) => writes.push([desc, fn]);

  // 1. El que sobrevive
  plan(`ingredients/${KEEP}: name "${keepSnap.get('name')}" → "${NEW_NAME}", usage PRODUCTION`,
    () => ing(KEEP).update({ name: NEW_NAME, usage: 'PRODUCTION', updatedAt: now, formatsVersion: now }));

  // 2. Presentaciones: Obelias = Fleischmann (deja de ser la favorita); Domos se copia con su id
  for (const f of (await ing(KEEP).collection('purchaseFormats').get()).docs) {
    backup.formats[`${KEEP}/${f.id}`] = f.data();
    plan(`  formato ${f.id} (${f.get('supplierName')}): marca "Fleischmann", favorita=false`,
      () => f.ref.update({ brand: 'Fleischmann', isDefault: false }));
  }
  for (const f of (await ing(OLD).collection('purchaseFormats').get()).docs) {
    backup.formats[`${OLD}/${f.id}`] = f.data();
    const data = { ...f.data(), id: f.id, brand: brandDomos, isDefault: true };
    plan(`  formato ${f.id} (${f.get('supplierName')}) copiado al que sobrevive: ${data.description} · ${data.unitsPerPackage} ${data.unit} · Q${data.packageCost} · marca "${brandDomos}" · favorita`,
      () => ing(KEEP).collection('purchaseFormats').doc(f.id).set(data));
  }

  // 3. Recetas y esponjas: apuntan al que sobrevive y con el nombre nuevo
  for (const r of (await c.collection('recipes').get()).docs) {
    for (const comp of (await r.ref.collection('components').get()).docs) {
      const iid = comp.get('ingredientId');
      if (iid !== KEEP && iid !== OLD) continue;
      backup.components.push({ path: comp.ref.path, data: comp.data() });
      plan(`  receta "${r.get('name')}": ${iid === OLD ? 'repunta de Levadura vieja' : 'renombra'}`,
        () => comp.ref.update({ ingredientId: KEEP, ingredientName: NEW_NAME }));
    }
  }
  for (const p of (await c.collection('preparations').get()).docs) {
    for (const pi of (await p.ref.collection('ingredients').get()).docs) {
      const iid = pi.get('ingredientId');
      if (iid !== KEEP && iid !== OLD) continue;
      backup.preps.push({ path: pi.ref.path, data: pi.data() });
      plan(`  preparación "${p.get('name')}": ${iid === OLD ? 'repunta' : 'renombra'}`,
        () => pi.ref.update({ ingredientId: KEEP, ingredientName: NEW_NAME }));
    }
  }

  // 4. Stock: el viejo se cierra en cero; el que sobrevive va al conteo físico
  const stocks = (await c.collection('branchStocks').where('ingredientId', 'in', [KEEP, OLD]).get()).docs;
  const adjust = (iid, name, s, target, why) => {
    const before = s?.get('currentStock') ?? 0;
    const delta = target - before;
    const branchId = s?.get('branchId'), branchName = s?.get('branchName');
    if (Math.abs(delta) < 1e-9) { plan(`  ${name} ${branchName}: ya está en ${target}, sin movimiento`, async () => {}); return; }
    plan(`  ${name} ${branchName}: ${before} → ${target} (AJUSTE ${delta > 0 ? '+' : ''}${delta}) — ${why}`, async () => {
      const mv = ing(iid).collection('movements').doc();
      await mv.set({ id: mv.id, type: 'AJUSTE', quantity: delta, balanceBefore: before, balanceAfter: target,
        branchId, branchName, reference: '', date: now, notes: why,
        createdByUserId: '', createdByUserName: 'Ajuste de sistema', createdByEmployeeId: '' });
      await s.ref.update({ currentStock: target, ingredientName: name === 'vieja' ? OLD_NAME : NEW_NAME, updatedAt: now });
    });
  };
  for (const s of stocks) {
    backup.stocks[s.id] = s.data();
    if (s.get('ingredientId') === OLD) adjust(OLD, 'vieja', s, 0, `${NOTE}: su saldo estaba en "unidad" (sin conversión a lb); se cierra y el real se cuenta en Levadura`);
  }
  for (const [key, branchId] of Object.entries(BRANCHES)) {
    if (counts[key] == null) continue;
    const lb = Number(counts[key]);
    if (!Number.isFinite(lb) || lb < 0) throw new Error(`Conteo inválido para ${key}: ${counts[key]}`);
    let s = stocks.find((x) => x.id === `${branchId}_${KEEP}`);
    if (!s) throw new Error(`No hay branchStock de ${key} para el que sobrevive`);
    adjust(KEEP, 'Levadura', s, lb * 16, `${NOTE}: conteo físico ${lb} lb`);
  }

  // 5. Lotes del viejo: agotados (estaban en "unidad", no se pueden pasar)
  for (const l of (await c.collection('stockLots').where('ingredientId', '==', OLD).get()).docs) {
    backup.lots.push({ id: l.id, data: l.data() });
    if ((l.get('remainingQuantity') || 0) > 0 || l.get('status') !== 'DEPLETED') {
      plan(`  lote ${l.id}: restante ${l.get('remainingQuantity')} → 0, DEPLETED`,
        () => l.ref.update({ remainingQuantity: 0, status: 'DEPLETED' }));
    }
  }

  // 6. El viejo queda inactivo y con nombre que se explica solo en el historial
  plan(`ingredients/${OLD}: name → "${OLD_NAME}", active=false`,
    () => ing(OLD).update({ name: OLD_NAME, active: false, updatedAt: now, formatsVersion: now }));

  writes.forEach(([d]) => console.log(d));
  if (!brandDomos) console.log('\n(!) Falta --marca-domos: la presentación de Domos quedaría sin marca');
  if (!APPLY) { console.log(`\nDRY RUN — ${writes.length} pasos. Agregá --apply para escribir.`); return; }

  const file = `backup_merge_levadura_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log('\nRespaldo:', file);
  for (const [d, fn] of writes) { await fn(); }
  console.log('Listo:', writes.length, 'pasos aplicados');
})().catch((e) => { console.error(e); process.exit(1); });
