/**
 * 13 nov 2026: "Libra"/"libras" no son unidades que el sistema reconozca (no se descontaban ni
 * costeaban). Pasa las dos carnes a "lb" (los números ya estaban en libras: no cambian) y el
 * Pache Dulce/platano lleva 1 Platano Prefrito (34 g) por unidad en vez del Platano suministro.
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const MEATS = ['8e52ac80823e3745ce1ec77afd5fd46f', 'c5d7dd6e0b5426c7b2131e86fea513b7'];
const PROD = 'f3ac17258b19b25c354f6b0679ade04d';
const OLD_PLATANO = '0b552859f84b6f81cc03f745cf8b4d93';
const PREFRITO = { id: '647f6a7bcaebb8dfa12c4e63a837c115', name: 'Platano Prefrito', grams: 34 };
const BAD = ['Libra', 'libra', 'Libras', 'libras'];
(async () => {
  const backup = { ingredients: {}, formats: {}, product: null };
  const now = Date.now();
  for (const id of MEATS) {
    const ref = db.doc(`${C}/ingredients/${id}`);
    const d = (await ref.get()).data();
    backup.ingredients[id] = d;
    const units = ['lb', ...d.allowedUnits.filter(u => !BAD.includes(u) && u !== 'lb')];
    await ref.update({ allowedUnits: units, updatedAt: now, formatsVersion: now });
    const fmts = await db.collection(`${C}/ingredients/${id}/purchaseFormats`).get();
    for (const f of fmts.docs) {
      backup.formats[`${id}/${f.id}`] = f.data();
      if (BAD.includes(f.data().unit) || id === 'c5d7dd6e0b5426c7b2131e86fea513b7') await f.ref.update({ unit: 'lb' });
    }
    console.log('ok', d.name, units);
  }
  const pref = db.doc(`${C}/products/${PROD}`);
  const p = (await pref.get()).data();
  backup.product = p;
  const i = p.decorationIngredientIds.indexOf(OLD_PLATANO);
  if (i < 0) throw new Error('no está el Platano en el adorno');
  const set = (arr, v, fill) => { const a = [...(arr || [])]; while (a.length < p.decorationIngredientIds.length) a.push(fill); a[i] = v; return a; };
  fs.writeFileSync(`backup_carnes_platano_${new Date().toISOString().replace(/[:.]/g, '-')}.json`, JSON.stringify(backup, null, 1));
  await pref.update({
    decorationIngredientIds: set(p.decorationIngredientIds, PREFRITO.id, ''),
    decorationIngredientNames: set(p.decorationIngredientNames, PREFRITO.name, ''),
    decorationGramsPerUnit: set(p.decorationGramsPerUnit, PREFRITO.grams, 0),
    decorationPiecesPerUnit: set(p.decorationPiecesPerUnit, 1, 0),
    updatedAt: now,
  });
  const after = (await pref.get()).data();
  console.log('ok', after.name, after.decorationIngredientNames, after.decorationGramsPerUnit, after.decorationPiecesPerUnit);
})();
