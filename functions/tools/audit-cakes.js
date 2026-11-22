/**
 * Solo lectura: cómo están cargados los pasteles y bizcochos (masa → molde → pastel).
 * Uso: node audit-cakes.js [--company=<id>]
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const companyArg = process.argv.find((a) => a.startsWith('--company='));
const COMPANY = companyArg ? companyArg.split('=')[1] : 'tiO54slG1n9sk6k2ePCD';
const c = db.collection('companies').doc(COMPANY);
(async () => {
  const preps = (await c.collection('preparations').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  const prepById = Object.fromEntries(preps.map((p) => [p.id, p]));
  console.log('=== PREPARACIONES de masa/bizcocho/adorno ===');
  for (const p of preps.filter((p) => ['BATTER', 'BASE', 'DECORATION'].includes(p.usage))) {
    console.log(`[${p.usage}] ${p.name} (${p.id}) active=${p.active} batter=${p.batterPreparationName || p.batterPreparationId || '-'} g/molde=${p.batterGramsPerUnit || 0} min=${p.stockMinimumUnits || 0} branches=${JSON.stringify(p.branchIds || [])} batchW=${p.batchWeightGrams || 0}`);
  }
  const recipes = (await c.collection('recipes').get()).docs;
  const yieldOf = {};
  for (const r of recipes) {
    for (const y of (await r.ref.collection('yields').get()).docs) {
      (yieldOf[y.data().productId] ||= []).push(r.data().name);
    }
  }
  const products = (await c.collection('products').get()).docs.map((d) => ({ id: d.id, ...d.data() }));
  console.log('\n=== PRODUCTOS (Pastelería/Repostería, o con bizcocho/adorno de preparación) ===');
  for (const p of products.sort((a, b) => (a.category || '').localeCompare(b.category || '') || a.name.localeCompare(b.name))) {
    const ids = p.decorationPreparationIds || [];
    const decos = ids.map((id, i) => ({
      prep: id ? (prepById[id]?.name || p.decorationPreparationNames?.[i] || id) : null,
      usage: id ? prepById[id]?.usage : 'INSUMO',
      ing: p.decorationIngredientNames?.[i],
      g: p.decorationGramsPerUnit?.[i] || 0,
      u: p.decorationUnitsPerProduct?.[i] || 0,
    }));
    const interesting = ['Pastelería', 'Repostería'].includes(p.category) || decos.some((d) => d.usage === 'BASE');
    if (!interesting) continue;
    const decoTxt = decos.map((d) => d.prep ? `${d.prep}[${d.usage}] ${d.u ? 'porc=' + Math.round(1 / d.u) : d.g + 'g'}` : `${d.ing}[insumo] ${d.g}g`).join('; ');
    console.log(`${p.active === false ? '(inactivo) ' : ''}${p.category} | ${p.name} (${p.id}) inHouse=${p.isInHouseProduced !== false} portionOf=${p.portionOfProductName || '-'} raw=${p.rawWeightGrams || 0} | recetas=${JSON.stringify(yieldOf[p.id] || [])} | adornos: ${decoTxt || '-'}`);
  }
})().catch((e) => { console.error(e); process.exit(1); });
