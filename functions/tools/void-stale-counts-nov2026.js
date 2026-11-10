/**
 * 7 nov 2026: conteos de pan que se quedaron en BORRADOR (ver arquitectura/distribucion.md,
 * "Conteos sin cerrar del 3 al 6 nov"). Sin --apply solo muestra lo que haría.
 *
 * Cada conteo cierra con "contado − esperado" de SU noche. Si una noche no se cerró, el conteo
 * siguiente ya trae ese faltante adentro: cerrar los viejos ahora lo descontaría dos veces.
 * Por eso los viejos se ANULAN (CLOSED + voidReason, como repair-counts-nov2026.js), sin tocar
 * stock: el conteo de esta noche deja la existencia igual a lo contado.
 *
 *  - Pacajá 3, 4, 5 y 6 nov (y el 6 nov repetido): terminados pero nunca cerrados (el botón
 *    Cerrar pide la razón de los faltantes que no son de grupo).
 *  - Bombero 4 nov: cierre cortado a la mitad; el del 5 nov ya contó encima.
 *  - Calvario 5 nov: sin terminar; el del 6 nov ya se cerró.
 *  - Borradores viejos de ago-oct (antes del arranque del POS).
 *
 * NO se anula Bombero 6 nov (kdDOlU…): es el último, su cierre se cortó a la mitad y se
 * termina desde la app (Conteo de pan → historial → abrirlo → Cerrar). Repetir el cierre es
 * seguro: los movimientos tienen id fijo y la ventana de ventas ya quedó congelada.
 *
 * Los movimientos que ya escribieron los cierres a medias se quedan (el stock ya los tiene y
 * el conteo siguiente partió de ahí); solo se les agrega una nota.
 *
 * Uso (desde functions/): node tools/void-stale-counts-nov2026.js [--apply]
 */
const fs = require('fs');
const { initializeApp } = require('firebase-admin/app');
const { getFirestore } = require('firebase-admin/firestore');
initializeApp({ projectId: 'bakery-erp-saas' });
const db = getFirestore();
const COMPANY = 'tiO54slG1n9sk6k2ePCD';
const c = db.collection('companies').doc(COMPANY);
const APPLY = process.argv.includes('--apply');
// --before=AAAA-MM-DD: anula borradores de antes de esa fecha (9 nov: el de Bombero 7 nov,
// que salió con 416 renglones repetidos por la creación en varios pasos).
const BEFORE = (process.argv.find((a) => a.startsWith('--before=')) || '--before=2026-11-07').slice(9);
const KEEP_OPEN = ['kdDOlU5kMosrGnRcfhRp']; // Bombero 6 nov: se termina de cerrar en la app
const NOTE = ' · Cierre a medias de un conteo anulado; el conteo siguiente ya lo corrigió';
const ms = (v) => v == null ? 0 : (typeof v === 'number' ? v : (v.toMillis ? v.toMillis() : 0));

(async () => {
  const backup = { at: new Date().toISOString(), counts: {}, lines: {}, moves: {} };
  const writes = [];
  const drafts = (await c.collection('breadCounts').where('status', '==', 'DRAFT').get()).docs
    .filter((d) => d.get('countDate') < BEFORE && !KEEP_OPEN.includes(d.id) && !d.get('voidReason'))
    .sort((a, b) => a.get('countDate').localeCompare(b.get('countDate')));

  for (const h of drafts) {
    const id = h.id;
    backup.counts[id] = h.data();
    const moves = (await c.collection('finishedMovements').where('referenceId', '==', id).get()).docs;
    const last = Math.max(ms(h.get('countsLockedAt')), ms(h.get('createdAt')), ...moves.map((m) => ms(m.get('createdAt'))));
    console.log(`Anular ${h.get('branchName')} ${h.get('countDate')} (${id}) · ${h.get('countsLockedAt') ? 'terminado' : 'sin terminar'} · ${moves.length} movimientos ya escritos`);
    writes.push([h.ref, {
      status: 'CLOSED', closedAt: last, totalShortageValue: 0, totalSurplusValue: 0,
      voidReason: moves.length
        ? 'Cierre a medias; el conteo siguiente ya contó encima. Anulado el 7 nov 2026.'
        : 'Nunca se cerró; el conteo siguiente ya trae ese faltante. Anulado el 7 nov 2026.',
    }]);
    const lines = (await h.ref.collection('lines').get()).docs;
    lines.forEach((l) => {
      backup.lines[id + '/' + l.id] = l.data();
      writes.push([l.ref, { wasteQuantity: 0, soldAsGroup: 0, staffBread: 0, valueImpact: 0 }]);
    });
    moves.forEach((m) => {
      if ((m.get('reason') || '').includes(NOTE)) return;
      backup.moves[m.id] = m.data();
      writes.push([m.ref, { reason: (m.get('reason') || '') + NOTE }]);
    });
  }

  console.log(`\n${drafts.length} conteos · ${writes.length} escrituras. No se toca inventario.`);
  if (!APPLY) { console.log('Simulación. Para escribir: --apply'); return; }
  const file = `tools/backup_void_counts_${backup.at.replace(/[:.]/g, '-')}.json`;
  fs.writeFileSync(file, JSON.stringify(backup, null, 1));
  console.log('Respaldo:', file);
  for (let i = 0; i < writes.length; i += 400) {
    const b = db.batch();
    writes.slice(i, i + 400).forEach(([ref, data]) => b.set(ref, data, { merge: true }));
    await b.commit();
  }
  console.log('Listo.');
})();
