/**
 * Devuelve al inventario lo que se descontó DOS veces por la esponja (25 nov 2026).
 *
 * Al cerrar un lote, lo que trae la esponja (harina, agua, levadura) no se descuenta de nuevo:
 * ya salió al hacer la esponja. Dos casos lo descontaban igual:
 *   - Receta por tanda (pan molde, rosca de panela): el cierre nunca restaba la esponja
 *     (arreglado en la app el 25 nov, `BatchUsage.minusSponge`).
 *   - El lote de esponja ya no existía al cerrar (se borró desde "Lotes de preparación"): el
 *     cierre no podía leer qué trae y descontaba la receta completa.
 *
 * Por cada lote cerrado con esponja se rehace el cierre (receta por %, rellenos de masa, adornos
 * de insumo y recetas por tanda, restando la esponja) y se compara con lo que el Kardex dice que
 * salió. Se devuelve la diferencia por insumo, como mucho lo que traía la esponja, y solo si es
 * al menos la mitad de eso (menos = ruido de redondeo; el lote sí la restó).
 *
 * Corregir = escribir la diferencia: AJUSTE positivo en el Kardex, id fijo
 * `esponja_{lote}_{insumo}` (correrlo dos veces no devuelve dos veces). Respaldo en tools/.
 *
 * Uso (desde functions/tools):  node fix-sponge-double-deduction-2026-11-25.js [--days=40] [--apply]
 */
const fs = require('fs');
const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const DAYS = Number((process.argv.find((a) => a.startsWith('--days=')) || '--days=40').split('=')[1]);
const G = { gr: 1, g: 1, oz: 28.3495, lb: 453.592, kg: 1000, ml: 1, lt: 1000 };
const COUNT = { unidad: 1, docena: 12, media_docena: 6 };

const toGrams = (q, unit, unitWeight) =>
  G[unit] != null ? q * G[unit] : COUNT[unit] != null && unitWeight > 0 ? q * COUNT[unit] * unitWeight : null;
const fromGrams = (g, unit, unitWeight) =>
  G[unit] != null ? g / G[unit] : COUNT[unit] != null && unitWeight > 0 ? g / (COUNT[unit] * unitWeight) : null;
const add = (m, k, v) => { m[k] = (m[k] || 0) + v; };
const kneadedOf = (l) => (l.producedQuantity > 0 ? l.producedQuantity : 0) + (l.wasteQuantity || 0) + (l.extraQuantity || 0);

(async () => {
  const now = Date.now();
  const preps = {};
  for (const p of (await db.collection(`${C}/preparations`).get()).docs) {
    preps[p.data().name] = (await p.ref.collection('ingredients').get()).docs.map((d) => d.data());
  }
  const ingredients = {};
  for (const d of (await db.collection(`${C}/ingredients`).get()).docs) ingredients[d.id] = d.data();
  const recipes = {};
  const recipe = async (id) => {
    if (!recipes[id]) {
      const r = db.doc(`${C}/recipes/${id}`);
      const data = (await r.get()).data();
      recipes[id] = data && {
        ...data,
        comps: (await r.collection('components').get()).docs.map((d) => d.data()),
        yields: (await r.collection('yields').get()).docs.map((d) => d.data()),
      };
    }
    return recipes[id];
  };
  const unitW = (id) => {
    const ing = ingredients[id] || {};
    return ing.unitWeightGrams > 0 ? ing.unitWeightGrams : 0;
  };
  const spongeOf = (line) => {
    const ings = preps[line.spongeBatchName];
    if (!ings || !(line.spongeGramsUsed > 0)) return {};
    const total = ings.reduce((s, i) => s + (toGrams(i.quantityPerBatch, i.unit, i.unitWeightGrams) || 0), 0);
    const out = {};
    if (total <= 0) return out;
    for (const i of ings) {
      const g = toGrams(i.quantityPerBatch, i.unit, i.unitWeightGrams);
      if (g != null && i.ingredientId) add(out, i.ingredientId, (line.spongeGramsUsed * g) / total);
    }
    return out;
  };

  const lots = (await db.collection(`${C}/productionLots`).where('createdAt', '>=', now - DAYS * 86400000).get()).docs
    .filter((d) => d.data().status === 'COMPLETED');
  const movCache = {};
  const countsAfter = async (ingId, branchId, after) => {
    movCache[ingId] ||= (await db.collection(`${C}/ingredients/${ingId}/movements`).get()).docs.map((d) => d.data());
    return movCache[ingId]
      .filter((m) => m.branchId === branchId && m.type === 'AJUSTE' && /conteo/i.test(m.notes || '') && (m.date || 0) > after)
      .sort((a, b) => a.date - b.date);
  };
  const plan = [];
  for (const lotDoc of lots) {
    const lot = lotDoc.data();
    const lines = (await lotDoc.ref.collection('lines').get()).docs.map((d) => d.data());
    const spongeLines = lines.filter((l) => l.spongeGramsUsed > 0);
    if (!spongeLines.length) continue;

    // Lo que trae la esponja en todo el lote (el tope de lo que se puede devolver).
    const contribution = {};
    for (const l of spongeLines) for (const [id, g] of Object.entries(spongeOf(l))) add(contribution, id, g);

    // Cierre correcto (lo que debió descontarse), solo para los insumos de la esponja.
    const correct = {};
    const batchGroups = {};
    for (const l of lines) {
      if (!l.recipeId) continue;
      const r = await recipe(l.recipeId);
      if (!r) continue;
      if (r.inputMode === 'BATCH') { (batchGroups[l.recipeId] ||= []).push(l); continue; }
      const raw = l.rawWeightGrams || 0;
      const sum = r.comps.reduce((s, c) => s + (+c.percentage || 0), 0);
      if (!(raw > 0) || !(sum > 0) || !r.comps.some((c) => c.isBase)) continue;
      const base = (kneadedOf(l) * raw * 100) / sum;
      const use = {};
      for (const c of r.comps) if (!c.eggPart) add(use, c.ingredientId, (c.percentage / 100) * base);
      for (const [id, g] of Object.entries(spongeOf(l))) if (use[id] != null) use[id] = Math.max(0, use[id] - g);
      for (const [id, g] of Object.entries(use)) add(correct, id, g);
    }
    for (const l of lines) {
      // Rellenos de masa de otra receta (Pan de capa → Suave).
      const ids = l.doughFillingRecipeIds || [];
      for (let i = 0; i < ids.length; i++) {
        const r = await recipe(ids[i]);
        const w = (l.doughFillingRawWeightGrams || [])[i] || 0;
        if (!r || !(w > 0)) continue;
        const sum = r.comps.reduce((s, c) => s + (+c.percentage || 0), 0);
        if (!(sum > 0)) continue;
        const base = (kneadedOf(l) * w * 100) / sum;
        for (const c of r.comps) if (!c.eggPart) add(correct, c.ingredientId, (c.percentage / 100) * base);
      }
      // Adornos comprados (gramos por unidad de un insumo).
      (l.decoIngredientIds || []).forEach((id, i) => {
        const g = (l.decoGramsPerUnit || [])[i] || 0;
        if (id && g > 0 && !(l.decoPreparationIds || [])[i]) add(correct, id, g * kneadedOf(l));
      });
    }
    for (const [rid, group] of Object.entries(batchGroups)) {
      const r = recipes[rid];
      const fullYield = r.batchYield || 0;
      if (!(fullYield > 0)) continue;
      const pieces = group.reduce((s, l) => {
        const own = r.orderByBatch || r.batchProportional
          ? (r.yields.find((y) => y.productId === l.productId) || {}).unitsPerBatch || fullYield : fullYield;
        return s + (kneadedOf(l) * fullYield) / own;
      }, 0);
      const exact = pieces / fullYield;
      const batches = r.batchProportional ? exact : Math.max(1, Math.floor(exact + 1e-9) + (exact - Math.floor(exact + 1e-9) >= 0.5 - 1e-9 ? 1 : 0));
      const use = {};
      for (const c of r.comps) {
        if (!c.ingredientId || c.productId || c.eggPart) continue;
        const g = toGrams(c.inputQuantity * batches, c.ingredientUnit, unitW(c.ingredientId));
        if (g != null) add(use, c.ingredientId, g);
      }
      for (const l of group) for (const [id, g] of Object.entries(spongeOf(l))) if (use[id] != null) use[id] = Math.max(0, use[id] - g);
      for (const [id, g] of Object.entries(use)) add(correct, id, g);
    }

    for (const [ingId, contribG] of Object.entries(contribution)) {
      const ing = ingredients[ingId];
      if (!ing) continue;
      const unit = (ing.allowedUnits || [])[0] || 'gr';
      const movs = (await db.collection(`${C}/ingredients/${ingId}/movements`).where('reference', '==', lotDoc.id).get()).docs.map((d) => d.data());
      const prodMovs = movs.filter((m) => m.type === 'PRODUCCION');
      const actual = -prodMovs.reduce((s, m) => s + m.quantity, 0);
      // Un conteo físico de ese insumo en esa planta DESPUÉS del cierre ya dejó el saldo en lo
      // real: lo descontado de más quedó absorbido ahí y devolverlo lo contaría dos veces.
      const closedAt = Math.max(0, ...prodMovs.map((m) => m.date || 0));
      const counts = await countsAfter(ingId, lot.producingBranchId, closedAt);
      const correctU = fromGrams(correct[ingId] || 0, unit, unitW(ingId));
      const contribU = fromGrams(contribG, unit, unitW(ingId));
      if (correctU == null || contribU == null || contribU <= 0) continue;
      const over = actual - correctU;
      const back = Math.min(Math.max(over, 0), contribU);
      if (back < 0.5 * contribU) continue;
      plan.push({
        skipped: counts.length ? `ya lo corrigió el conteo del ${new Date(counts[0].date).toISOString().slice(0, 10)}` : '',
        lotId: lotDoc.id, date: new Date(lot.productionDate).toISOString().slice(0, 10),
        branchId: lot.producingBranchId, branchName: lot.producingBranchName,
        ingredientId: ingId, name: ing.name, unit, actual, correct: correctU, contribution: contribU, back,
        sponges: [...new Set(spongeLines.map((l) => l.spongeBatchName))].join(', '),
      });
    }
  }

  if (!plan.length) { console.log('No hay lotes con esponja descontada doble.'); return; }
  let lastLot = '';
  for (const p of plan) {
    if (p.lotId !== lastLot) { console.log(`\n${p.date} ${p.branchName} lote ${p.lotId} (${p.sponges})`); lastLot = p.lotId; }
    console.log(`  ${p.name.padEnd(34)} salió ${p.actual.toFixed(2).padStart(8)} · debió ${p.correct.toFixed(2).padStart(8)} · esponja traía ${p.contribution.toFixed(2).padStart(6)} → ` +
      (p.skipped ? `(${p.back.toFixed(2)} ${p.unit}) no se devuelve: ${p.skipped}` : `devolver +${p.back.toFixed(2)} ${p.unit}`));
  }
  const toApply = plan.filter((p) => !p.skipped);
  const totals = {};
  toApply.forEach((p) => add(totals, `${p.branchName} · ${p.name} (${p.unit})`, p.back));
  console.log('\nTotal a devolver:');
  Object.entries(totals).forEach(([k, v]) => console.log(`  ${k.padEnd(52)} +${v.toFixed(2)}`));
  if (!APPLY || !toApply.length) { console.log('\nVista previa. Correr con --apply.'); return; }

  const sample = (await db.collection(`${C}/ingredients/${toApply[0].ingredientId}/movements`).where('reference', '==', toApply[0].lotId).get()).docs[0]?.data() || {};
  const who = { createdByUserId: sample.createdByUserId || '', createdByUserName: sample.createdByUserName || '', createdByEmployeeId: sample.createdByEmployeeId || '' };
  const backup = [];
  for (const p of toApply) {
    const stockRef = db.doc(`${C}/branchStocks/${p.branchId}_${p.ingredientId}`);
    const movRef = db.doc(`${C}/ingredients/${p.ingredientId}/movements/esponja_${p.lotId}_${p.ingredientId}`);
    const done = await db.runTransaction(async (tx) => {
      if ((await tx.get(movRef)).exists) return false;
      const snap = await tx.get(stockRef);
      const before = snap.exists ? Number(snap.data().currentStock) || 0 : 0;
      const after = before + p.back;
      tx.set(stockRef, { id: `${p.branchId}_${p.ingredientId}`, branchId: p.branchId, branchName: p.branchName, ingredientId: p.ingredientId, ingredientName: p.name, currentStock: after, updatedAt: now }, { merge: true });
      tx.set(movRef, {
        id: movRef.id, type: 'AJUSTE', quantity: p.back, balanceBefore: before, balanceAfter: after,
        branchId: p.branchId, branchName: p.branchName, reference: p.lotId, date: now,
        notes: `Devolución: la esponja (${p.sponges}) del lote del ${p.date} se descontó dos veces`, ...who,
      });
      backup.push({ ...p, before, after, movementId: movRef.id });
      return true;
    });
    if (!done) { console.log(`  ya devuelto: ${p.date} ${p.name}`); continue; }
    // Igual que updateBranchStock: un ingreso suelto entra como lote sin fecha solo si el insumo ya lleva lotes.
    const lotsQ = await db.collection(`${C}/stockLots`).where('branchIngredientKey', '==', `${p.branchId}_${p.ingredientId}`).limit(1).get();
    if (!lotsQ.empty) {
      const ref = db.collection(`${C}/stockLots`).doc();
      await ref.set({ id: ref.id, ingredientId: p.ingredientId, ingredientName: p.name, branchId: p.branchId, branchName: p.branchName,
        branchIngredientKey: `${p.branchId}_${p.ingredientId}`, expiryDate: 0, lotCode: '', receivedAt: now,
        initialQuantity: p.back, remainingQuantity: p.back, unitCost: 0, purchaseId: '', status: 'ACTIVE' });
    }
  }
  const file = path.join(__dirname, `backup_esponja_doble_${new Date(now).toISOString().replace(/[:.]/g, '-')}.json`);
  fs.writeFileSync(file, JSON.stringify(backup, null, 2));
  console.log(`\nAplicado (${backup.length} ajustes). Respaldo: ${file}`);
})().catch((e) => { console.error(e); process.exit(1); });
