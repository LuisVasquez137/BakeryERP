package com.bakery.erp.model

/**
 * Escanear una factura: qué es un código y de qué proveedor puede ser.
 *
 * El código lo pone el fabricante, no el proveedor: la Coca de 500ml trae el mismo venga de la
 * distribuidora o de la tienda. Por eso "lo venden varios proveedores" no impide encontrar el
 * producto; lo único que cambia es que, si la factura todavía no tiene proveedor, hay que
 * preguntarlo (una vez por factura) — la factura es una deuda con alguien.
 *
 * Dónde vive el código: en la PRESENTACIÓN (`PurchaseFormat.barcode`), porque la caja de 24
 * trae otro que la lata suelta. El código del ítem (`Ingredient.barcode` / `Product.barcode`)
 * se sigue leyendo como respaldo: para un producto de reventa es la unidad suelta; para un
 * insumo no dice presentación y se usa la predeterminada del proveedor.
 */

/** Un ítem del catálogo que corresponde al código escaneado. */
data class BarcodeHit(
    val ingredient: Ingredient? = null,
    val product: Product? = null,
    /** La presentación que el código nombra; null = es el código del ítem. */
    val format: PurchaseFormat? = null
) {
    val itemId: String get() = ingredient?.id ?: product?.id.orEmpty()
    val itemName: String get() = ingredient?.name ?: product?.name.orEmpty()
    val isProduct: Boolean get() = product != null
}

private fun String.normalizedBarcode(): String = filterNot { it.isWhitespace() }

/**
 * Todo lo del catálogo que lleva [code]. Una presentación con el código gana sobre el código
 * del ítem: si la caja ya tiene el suyo, el del ítem no agrega información.
 */
fun findBarcodeHits(
    code: String,
    ingredients: List<Ingredient>,
    products: List<Product>
): List<BarcodeHit> {
    val c = code.normalizedBarcode()
    if (c.isEmpty()) return emptyList()
    val hits = mutableListOf<BarcodeHit>()
    ingredients.distinctBy { it.id }.forEach { ing ->
        val byFormat = ing.purchaseFormats.filter { it.barcode.normalizedBarcode() == c }
        if (byFormat.isNotEmpty()) byFormat.forEach { hits += BarcodeHit(ingredient = ing, format = it) }
        else if (ing.barcode.normalizedBarcode() == c) hits += BarcodeHit(ingredient = ing)
    }
    products.distinctBy { it.id }.forEach { p ->
        val byFormat = p.purchaseFormats.filter { it.barcode.normalizedBarcode() == c }
        if (byFormat.isNotEmpty()) byFormat.forEach { hits += BarcodeHit(product = p, format = it) }
        else if (p.barcode.normalizedBarcode() == c) hits += BarcodeHit(product = p)
    }
    return hits
}

/** Un proveedor al que se le puede atribuir la factura por el primer código escaneado. */
data class BarcodeSupplierOption(
    val supplierId: String,
    val supplierName: String,
    val hit: BarcodeHit,
    /** Presentación de ese proveedor con la que entraría; null = producto por unidad. */
    val format: PurchaseFormat?,
    /** Último precio registrado de esa presentación (0 = sin precio). */
    val price: Double
)

/**
 * Proveedores que venden lo escaneado, sin repetir. De una presentación con código, su
 * proveedor; del código del ítem, todos los que tienen alguna presentación de ese ítem.
 * Una presentación "de cualquier proveedor" no propone a nadie: no dice de quién es la factura.
 */
fun List<BarcodeHit>.supplierOptions(): List<BarcodeSupplierOption> {
    val out = mutableListOf<BarcodeSupplierOption>()
    forEach { hit ->
        val f = hit.format
        if (f != null) {
            if (f.supplierId.isNotEmpty()) {
                out += BarcodeSupplierOption(f.supplierId, f.supplierName, hit, f, f.packageCost)
            }
        } else {
            val formats = hit.ingredient?.purchaseFormats ?: hit.product?.purchaseFormats.orEmpty()
            formats.filter { it.supplierId.isNotEmpty() }
                .groupBy { it.supplierId }
                .forEach { (sid, list) ->
                    val chosen = list.firstOrNull { it.isDefault } ?: list.first()
                    if (hit.isProduct) {
                        // Código de la unidad suelta: entra por unidad, al costo unitario.
                        out += BarcodeSupplierOption(sid, chosen.supplierName, hit, null, chosen.costPerUnit)
                    } else {
                        out += BarcodeSupplierOption(sid, chosen.supplierName, hit, chosen, chosen.packageCost)
                    }
                }
            // Producto viejo sin presentaciones: su proveedor único de antes.
            val p = hit.product
            val legacySupplier = p?.supplierId.orEmpty()
            if (p != null && p.purchaseFormats.isEmpty() && legacySupplier.isNotEmpty()) {
                out += BarcodeSupplierOption(legacySupplier, p.supplierName.orEmpty(), hit, null, p.purchaseCost ?: 0.0)
            }
        }
    }
    // Una presentación con su propio código va antes que la deducida del código del ítem.
    return out.sortedByDescending { it.hit.format != null }.distinctBy { it.supplierId }
}

/** Qué hacer con un código en una factura que ya tiene proveedor. */
sealed interface BarcodeResolution {
    /** Se sabe qué es y en qué presentación: solo falta la cantidad. */
    data class Ready(val hit: BarcodeHit, val format: PurchaseFormat?) : BarcodeResolution

    /**
     * Es un ítem conocido, pero este proveedor no tiene la presentación con ese código.
     * [template] es la de otro proveedor, para no volver a teclear "Caja 24".
     */
    data class NeedsSupplierFormat(val hit: BarcodeHit, val template: PurchaseFormat?) : BarcodeResolution

    /** Nadie tiene este código: se da de alta o se liga a algo que ya existe. */
    data object Unknown : BarcodeResolution
}

fun resolveBarcodeForSupplier(hits: List<BarcodeHit>, supplierId: String): BarcodeResolution {
    if (hits.isEmpty()) return BarcodeResolution.Unknown
    // 1. Presentación con el código, de este proveedor (o de cualquiera).
    hits.firstOrNull { it.format != null && it.format.supplierId == supplierId }
        ?.let { return BarcodeResolution.Ready(it, it.format) }
    hits.firstOrNull { it.format != null && it.format.supplierId.isEmpty() }
        ?.let { return BarcodeResolution.Ready(it, it.format) }
    // 2. Código del ítem: la presentación de este proveedor.
    hits.filter { it.format == null }.forEach { hit ->
        val ing = hit.ingredient
        if (ing != null) {
            val own = ing.purchaseFormats.filter { it.supplierId == supplierId }
            if (own.isNotEmpty()) {
                return BarcodeResolution.Ready(hit, own.firstOrNull { it.isDefault } ?: own.first())
            }
        }
        val p = hit.product
        if (p != null && p.suppliedBy(supplierId)) return BarcodeResolution.Ready(hit, null)
    }
    // 3. Conocido pero no de este proveedor.
    val first = hits.first()
    val template = first.format
        ?: first.ingredient?.purchaseFormats?.firstOrNull { it.isDefault }
        ?: first.ingredient?.purchaseFormats?.firstOrNull()
    return BarcodeResolution.NeedsSupplierFormat(first, template)
}

/**
 * Empaques que quedan en la línea al escanear [addPackages] más. Mismo ítem y misma
 * presentación = se suman (escanear tres veces la misma caja son tres cajas). Otra presentación
 * del mismo ítem reemplaza la línea: una línea guarda UNA presentación, y mezclar caja y unidad
 * en ella haría mentir al precio de la presentación que se actualiza con la factura. La
 * pantalla lo avisa antes de confirmar.
 */
fun scannedPackagesAfter(existing: PurchaseLine?, formatId: String, addPackages: Double): Double {
    if (existing == null || existing.formatId != formatId) return addPackages
    val had = existing.packagesReceived.takeIf { it > 0.0 } ?: existing.quantityReceived
    return had + addPackages
}
