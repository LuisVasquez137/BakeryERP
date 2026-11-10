// Solo lectura: cuánto pesan las fotos de productos (HEAD a la URL de descarga).
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const C = 'companies/tiO54slG1n9sk6k2ePCD';
(async () => {
  const snap = await getFirestore().collection(`${C}/products`).get();
  const urls = snap.docs.map(d => d.data()).filter(p => p.active !== false && p.imageUrl).map(p => p.imageUrl);
  const sizes = [];
  for (let i = 0; i < urls.length; i += 10) {
    const chunk = await Promise.all(urls.slice(i, i + 10).map(u =>
      fetch(u, { method: 'HEAD', signal: AbortSignal.timeout(15000) })
        .then(r => Number(r.headers.get('content-length') || 0)).catch(() => 0)));
    sizes.push(...chunk);
  }
  sizes.sort((a, b) => b - a);
  const total = sizes.reduce((a, b) => a + b, 0);
  const kb = v => (v / 1024).toFixed(0) + ' KB';
  console.log('productos activos con foto:', urls.length, '| total:', kb(total), '| promedio:', kb(total / (sizes.length || 1)));
  console.log('mediana:', kb(sizes[Math.floor(sizes.length / 2)] || 0), '| mayor:', kb(sizes[0] || 0));
  console.log('> 1 MB:', sizes.filter(s => s > 1048576).length, '| > 300 KB:', sizes.filter(s => s > 307200).length, '| < 150 KB:', sizes.filter(s => s < 153600).length);
})().catch(e => { console.error(e.message); process.exit(1); });
