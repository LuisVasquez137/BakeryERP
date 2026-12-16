/**
 * Relleno de los tamales navideños según el dueño (16 dic 2026):
 *  - arroz especial y grande: + 1 aceituna, + 1 ciruela. Dulce especial y grande: + almendra en
 *    lascas ("un poquito": 1 g, estimado).
 *  - grandes: pollo/cerdo 50 g, plátano 46 g (por peso, ya no por pieza). Espinazo no cambia.
 *  - Pache De Arroz Con Pollo: 30 pasas → 2.
 * Crea el insumo "Aceituna" (4 g por pieza, estimado; sin precio).
 * Uso: node fix-rellenos-navidenos-2026-12-16.js [--apply]
 */
const crypto = require('crypto'); const fs = require('fs'); const path = require('path');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const c = db.collection('companies').doc('tiO54slG1n9sk6k2ePCD');
const APPLY = process.argv.includes('--apply');
const ID = { ciruela: '307d41298a73d4383f3ed3904d628948', pasas: 'b21387a8ed657c54f7f6c3b023cefa80', almendra: '931cf87769c24812c17e345d0a822d2a',
  pollo: '8e52ac80823e3745ce1ec77afd5fd46f', chuleta: 'c5d7dd6e0b5426c7b2131e86fea513b7', platano: '647f6a7bcaebb8dfa12c4e63a837c115' };
(async () => {
  const now = Date.now();
  const ings = (await c.collection('ingredients').get()).docs.map((d) => d.data());
  if (ings.some((i) => /aceituna/i.test(i.name))) throw new Error('Ya existe Aceituna');
  const aceituna = { ...ings.find((i) => i.id === ID.ciruela), id: crypto.randomBytes(16).toString('hex'), name: 'Aceituna', unitWeightGrams: 4, createdAt: now, updatedAt: now };
  delete aceituna.formatsVersion;
  const prods = (await c.collection('products').get()).docs.map((d) => d.data()).filter((p) => p.productionArea === 'PACHERIA');
  const changed = [];
  for (const p of prods) {
    const nav = /navideño/.test(p.name); const grande = / grande$/.test(p.name);
    const n = p.decorationIngredientIds.length;
    const rows = p.decorationIngredientIds.map((id, i) => ({ id, name: p.decorationIngredientNames[i], g: p.decorationGramsPerUnit[i], pcs: (p.decorationPiecesPerUnit || [])[i] || 0 }));
    const put = (id, name, g, pcs) => { const r = rows.find((x) => x.id === id); if (r) Object.assign(r, { g, pcs }); else rows.push({ id, name, g, pcs }); };
    if (p.name.replace(/\s+/g, ' ') === 'Pache De Arroz Con Pollo') put(ID.pasas, 'Pasas', 1, 2);
    if (nav && /^Arroz/.test(p.name)) { put(aceituna.id, 'Aceituna', 4, 1); put(ID.ciruela, 'Ciruela', 4, 1); }
    if (nav && /^Dulce/.test(p.name)) put(ID.almendra, 'Almendra En Lascas', 1, 0);
    if (grande) for (const r of rows) {
      if (r.id === ID.pollo || r.id === ID.chuleta) { r.g = 50; r.pcs = 0; }
      if (r.id === ID.platano) { r.g = 46; r.pcs = 0; }
    }
    const pad = rows.length;
    const upd = {
      decorationIngredientIds: rows.map((r) => r.id), decorationIngredientNames: rows.map((r) => r.name),
      decorationGramsPerUnit: rows.map((r) => r.g), decorationPiecesPerUnit: rows.map((r) => r.pcs),
      decorationUnitsPerProduct: Array.from({ length: pad }, (_, i) => p.decorationUnitsPerProduct[i] || 0),
      decorationPreparationIds: Array.from({ length: pad }, (_, i) => p.decorationPreparationIds[i] || ''),
      decorationPreparationNames: Array.from({ length: pad }, (_, i) => p.decorationPreparationNames[i] || ''),
    };
    if (pad === n && rows.every((r, i) => r.g === p.decorationGramsPerUnit[i] && r.pcs === ((p.decorationPiecesPerUnit || [])[i] || 0))) continue;
    changed.push({ before: p, upd });
    console.log(`${p.name}: ${rows.map((r) => `${r.name} ${r.pcs ? `${r.pcs} u (${r.g} g)` : `${r.g} g`}`).join(', ')}`);
  }
  console.log('Cambian', changed.length, '(esperados 10)');
  if (changed.length !== 10) throw new Error('No son los 10 esperados');
  if (!APPLY) return console.log('Vista previa.');
  fs.writeFileSync(path.join(__dirname, `backup_rellenos_navidenos_${now}.json`), JSON.stringify({ aceitunaId: aceituna.id, products: changed.map((x) => x.before) }, null, 1));
  const b = db.batch();
  b.set(c.collection('ingredients').doc(aceituna.id), aceituna);
  changed.forEach(({ before, upd }) => b.update(c.collection('products').doc(before.id), { ...upd, updatedAt: now }));
  await b.commit(); console.log('Aplicado.');
})().catch((e) => { console.error(e); process.exit(1); });
