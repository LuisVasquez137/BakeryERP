/**
 * Recomprime las fotos de productos ya subidas (la app ahora las achica al subir, ver
 * composeApp/.../data/ImageCompressor.kt; esto arregla las de antes).
 *
 * Medido 9 nov 2026: 206 fotos = 386 MB (promedio 1.9 MB, la mayor 21 MB). El caché de disco de
 * la app es de 256 MB: no cabían y cada tablet las volvía a bajar.
 *
 *   npm install --no-save sharp          (una vez, dentro de functions/tools)
 *   node shrink-product-images.js        → SIMULA: muestra cuánto quedaría, no escribe nada
 *   node shrink-product-images.js --apply
 *
 * Con --apply, por cada foto de más de 250 KB:
 *   1. copia la original a backups/products_original/<nombre> en el mismo bucket,
 *   2. sube la achicada (1024 px de lado mayor, JPEG 80, girada según EXIF) en la MISMA ruta
 *      con un token de descarga nuevo — así las tablets la bajan de nuevo, ya chica,
 *   3. actualiza SOLO `imageUrl` de los productos que la usan (escritura parcial).
 * Además guarda un JSON local con los imageUrl anteriores para revertir.
 */
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
const { getStorage } = require('firebase-admin/storage');
const crypto = require('crypto');
const fs = require('fs');
const sharp = require('sharp');

initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const BUCKET = 'bakery-erp-saas.firebasestorage.app';
const bucket = getStorage().bucket(BUCKET);
const C = 'companies/tiO54slG1n9sk6k2ePCD';
const APPLY = process.argv.includes('--apply');
const MIN_BYTES = 250 * 1024;
const kb = v => (v / 1024).toFixed(0) + ' KB';

/** Ruta en el bucket desde la URL de descarga (…/o/<ruta codificada>?alt=media&token=…). */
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
  console.log(APPLY ? 'MODO APLICAR' : 'SIMULACIÓN (agrega --apply para escribir)', '—', byPath.size, 'fotos');

  const backup = [];
  let before = 0, after = 0, changed = 0;
  for (const [path, docs] of byPath) {
    const file = bucket.file(path);
    const [exists] = await file.exists();
    if (!exists) { console.log('  falta en Storage:', path); continue; }
    const [buf] = await file.download();
    before += buf.length;
    if (buf.length <= MIN_BYTES) { after += buf.length; continue; }
    const small = await sharp(buf).rotate()
      .resize({ width: 1024, height: 1024, fit: 'inside', withoutEnlargement: true })
      .jpeg({ quality: 80, mozjpeg: true }).toBuffer();
    if (small.length >= buf.length) { after += buf.length; continue; }
    after += small.length;
    changed++;
    console.log(`  ${docs.map(d => d.data().name).join(', ')}: ${kb(buf.length)} → ${kb(small.length)}`);
    if (!APPLY) continue;

    await file.copy(bucket.file(`backups/products_original/${path.slice('products/'.length)}`));
    const token = crypto.randomUUID();
    await file.save(small, {
      resumable: false,
      metadata: { contentType: 'image/jpeg', metadata: { firebaseStorageDownloadTokens: token } }
    });
    const url = `https://firebasestorage.googleapis.com/v0/b/${BUCKET}/o/${encodeURIComponent(path)}?alt=media&token=${token}`;
    for (const d of docs) {
      backup.push({ id: d.id, name: d.data().name, imageUrl: d.data().imageUrl });
      await d.ref.update({ imageUrl: url });
    }
  }
  console.log(`\n${changed} fotos achicadas. Total: ${kb(before)} → ${kb(after)}`);
  if (APPLY && backup.length) {
    const out = `backup_product_images_${new Date().toISOString().replace(/[:.]/g, '-')}.json`;
    fs.writeFileSync(out, JSON.stringify(backup, null, 2));
    console.log('imageUrl anteriores en', out);
  }
})().catch(e => { console.error(e); process.exit(1); });
