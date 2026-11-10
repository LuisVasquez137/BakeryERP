/**
 * Achica sola cada foto de producto que se sube a Storage (`products/…`), venga de donde venga:
 * tablets con versiones viejas de la app (suben la foto tal cual de la cámara), la web (no
 * achica nada) o la app nueva (ya achica, entonces casi nunca hay trabajo).
 *
 * Solo el catálogo: facturas, boletas, fotos de merma, etc. viven en otras carpetas y no se tocan
 * (decisión del dueño, 10 nov 2026: esas tienen que poder leerse).
 *
 * - 1024 px de lado mayor, girada según EXIF.
 * - Con píxeles transparentes (PNG sin fondo) → WebP con alfa; si no → JPEG 80. JPEG no tiene
 *   transparencia: lo transparente sale NEGRO (pasó el 9 nov con el script de recompresión).
 * - Se sobrescribe en la MISMA ruta conservando el token de descarga: la URL que la app ya guardó
 *   en el producto sigue sirviendo, sin tocar Firestore ni competir con el formulario.
 * - La original queda en `backups/products_original/` por si hiciera falta.
 * - La propia escritura vuelve a disparar la función: la marca `bakeosShrunk` la corta.
 */
const { onObjectFinalized } = require("firebase-functions/v2/storage");
const { getStorage } = require("firebase-admin/storage");
const sharp = require("sharp");

const BUCKET = "bakery-erp-saas.firebasestorage.app";
const MIN_BYTES = 250 * 1024;
const MAX_SIDE_PX = 1024;

exports.achicarFotoProducto = onObjectFinalized(
  // El bucket está en us-east1: el disparador de Storage tiene que vivir en la misma región.
  { bucket: BUCKET, region: "us-east1", memory: "1GiB", timeoutSeconds: 120 },
  async (event) => {
    const obj = event.data;
    const path = obj.name || "";
    if (!path.startsWith("products/")) return;
    if (!(obj.contentType || "").startsWith("image/")) return;
    const custom = obj.metadata || {};
    if (custom.bakeosShrunk === "1") return;
    if (Number(obj.size || 0) <= MIN_BYTES) return;

    const file = getStorage().bucket(obj.bucket).file(path);
    const [original] = await file.download();

    const meta = await sharp(original).metadata();
    const transparent = meta.hasAlpha && !(await sharp(original).stats()).isOpaque;
    const pipeline = sharp(original).rotate()
      .resize({ width: MAX_SIDE_PX, height: MAX_SIDE_PX, fit: "inside", withoutEnlargement: true });
    const small = transparent
      ? await pipeline.webp({ quality: 82, alphaQuality: 100 }).toBuffer()
      : await pipeline.jpeg({ quality: 80, mozjpeg: true }).toBuffer();
    if (small.length >= original.length) return;

    await file.copy(getStorage().bucket(obj.bucket)
      .file(`backups/products_original/${path.slice("products/".length)}`));
    await file.save(small, {
      resumable: false,
      metadata: {
        contentType: transparent ? "image/webp" : "image/jpeg",
        // Mismo token: la URL guardada en el producto no cambia.
        metadata: { ...custom, bakeosShrunk: "1" },
      },
    });
    console.log(`${path}: ${Math.round(original.length / 1024)} KB → ${Math.round(small.length / 1024)} KB` +
      (transparent ? " (WebP, con transparencia)" : ""));
  }
);
