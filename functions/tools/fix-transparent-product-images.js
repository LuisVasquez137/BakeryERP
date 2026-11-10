/**
 * Arregla el fondo negro de las fotos de productos que eran PNG sin fondo.
 *
 * shrink-product-images.js (9 nov 2026) las pasó todas a JPEG, que no tiene transparencia: lo
 * transparente quedó negro. Este script toma la ORIGINAL del respaldo
 * (backups/products_original/<nombre>), y si tiene píxeles transparentes la vuelve a achicar como
 * WebP con transparencia (Android y navegadores la leen por contenido, la extensión .jpg de la
 * ruta no importa).
 *
 *   node fix-transparent-product-images.js          → SIMULA
 *   node fix-transparent-product-images.js --apply
 *
 * Con --apply sube la WebP en la MISMA ruta con token nuevo y actualiza SOLO `imageUrl`.
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getStorage } = require('firebase-admin/storage');
const crypto = require('crypto');
const sharp = require('sharp');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const BUCKET = 'bakery-erp-saas.firebasestorage.app';
const bucket = getStorage().bucket(BUCKET);
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const kb = v => (v / 1024).toFixed(0) + ' KB';

function storagePath(url) {
  const m = /\/o\/([^?]+)/.exec(url || '');
  return m ? decodeURIComponent(m[1]) : null;
}

(async () => {
  const snap = await db.collection(`${C}/products`).get();
  const byPath = new Map();
  snap.docs.forEach(d => {
    const p = storagePath(d.data().imageUrl);
    if (p && p.startsWith('products/')) byPath.set(p, [...(byPath.get(p) || []), d]);
  });
  console.log(APPLY ? 'MODO APLICAR' : 'SIMULACIÓN (agrega --apply para escribir)');

  let fixed = 0;
  for (const [path, docs] of byPath) {
    const backup = bucket.file(`backups/products_original/${path.slice('products/'.length)}`);
    const [exists] = await backup.exists();
    if (!exists) continue; // no la tocó el script de ayer
    const [orig] = await backup.download();
    const meta = await sharp(orig).metadata();
    if (!meta.hasAlpha) continue;
    const { isOpaque } = await sharp(orig).stats();
    if (isOpaque) continue; // tiene canal alfa pero sin un solo píxel transparente
    const small = await sharp(orig).rotate()
      .resize({ width: 1024, height: 1024, fit: 'inside', withoutEnlargement: true })
      .webp({ quality: 82, alphaQuality: 100 }).toBuffer();
    fixed++;
    console.log(`  ${docs.map(d => d.data().name).join(', ')}: original ${kb(orig.length)} → WebP ${kb(small.length)}`);
    if (!APPLY) continue;

    const token = crypto.randomUUID();
    await bucket.file(path).save(small, {
      resumable: false,
      metadata: { contentType: 'image/webp', metadata: { firebaseStorageDownloadTokens: token } }
    });
    const url = `https://firebasestorage.googleapis.com/v0/b/${BUCKET}/o/${encodeURIComponent(path)}?alt=media&token=${token}`;
    for (const d of docs) await d.ref.update({ imageUrl: url });
  }
  console.log(`\n${fixed} fotos con transparencia ${APPLY ? 'arregladas' : 'por arreglar'}.`);
})().catch(e => { console.error(e); process.exit(1); });
