package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Lo que se verifica: que un código lleve al ítem y la presentación correctos, y que los
 * proveedores propuestos sean los que de verdad venden ese código. Un error acá mete la caja
 * de 24 como 1 unidad, o le carga la factura al proveedor equivocado.
 */
class PurchaseBarcodeTest {

    private val cajaDist = PurchaseFormat(
        id = "caja-d", description = "Caja 24", unit = "unidad", supplierId = "dist",
        supplierName = "Distribuidora", unitsPerPackage = 24.0, packageCost = 96.0, barcode = "17501"
    )
    private val cajaMay = cajaDist.copy(
        id = "caja-m", supplierId = "may", supplierName = "Mayorista", packageCost = 90.0, isDefault = true
    )
    private val coca = Product(
        id = "coca", name = "Coca 500ml", unit = "unidad", barcode = "7501",
        isInHouseProduced = false, purchaseFormats = listOf(cajaDist, cajaMay)
    )
    private val sacoMolinos = PurchaseFormat(
        id = "saco", description = "Saco 50 lb", unit = "lb", supplierId = "molinos",
        supplierName = "Molinos", unitsPerPackage = 50.0, packageCost = 300.0, isDefault = true
    )
    private val harina = Ingredient(id = "harina", name = "Harina", barcode = "8888", purchaseFormats = listOf(sacoMolinos))

    @Test
    fun `el codigo de la caja lleva a la caja y no a la unidad`() {
        val hits = findBarcodeHits("17501", listOf(harina), listOf(coca))
        assertEquals(listOf("caja-d", "caja-m"), hits.map { it.format?.id })
        val r = resolveBarcodeForSupplier(hits, "may")
        assertIs<BarcodeResolution.Ready>(r)
        assertEquals("caja-m", r.format?.id)
    }

    @Test
    fun `el codigo de la unidad de un producto entra por unidad`() {
        val hits = findBarcodeHits(" 7501 ", emptyList(), listOf(coca))
        assertEquals(1, hits.size)
        assertNull(hits.single().format)
        val r = resolveBarcodeForSupplier(hits, "dist")
        assertIs<BarcodeResolution.Ready>(r)
        assertNull(r.format)
    }

    @Test
    fun `varios proveedores venden lo mismo y se ofrecen todos con su precio`() {
        val options = findBarcodeHits("17501", emptyList(), listOf(coca)).supplierOptions()
        assertEquals(setOf("dist", "may"), options.map { it.supplierId }.toSet())
        assertEquals(90.0, options.first { it.supplierId == "may" }.price)
    }

    @Test
    fun `el codigo del insumo usa la presentacion del proveedor`() {
        val hits = findBarcodeHits("8888", listOf(harina), emptyList())
        val options = hits.supplierOptions()
        assertEquals(listOf("molinos"), options.map { it.supplierId })
        assertEquals("saco", options.single().format?.id)
        val r = resolveBarcodeForSupplier(hits, "molinos")
        assertIs<BarcodeResolution.Ready>(r)
        assertEquals("saco", r.format?.id)
    }

    @Test
    fun `conocido pero de otro proveedor pide su presentacion con plantilla`() {
        val hits = findBarcodeHits("17501", emptyList(), listOf(coca))
        val r = resolveBarcodeForSupplier(hits, "tienda")
        assertIs<BarcodeResolution.NeedsSupplierFormat>(r)
        assertEquals("Caja 24", r.template?.description)
    }

    @Test
    fun `codigo que nadie tiene`() {
        assertTrue(findBarcodeHits("000", listOf(harina), listOf(coca)).isEmpty())
        assertEquals(BarcodeResolution.Unknown, resolveBarcodeForSupplier(emptyList(), "dist"))
    }

    @Test
    fun `escanear la misma caja suma y otra presentacion reemplaza`() {
        val linea = PurchaseLine(productId = "coca", formatId = "caja-d", packagesReceived = 2.0, quantityReceived = 48.0)
        assertEquals(3.0, scannedPackagesAfter(linea, "caja-d", 1.0))
        assertEquals(5.0, scannedPackagesAfter(linea, "", 5.0))
        assertEquals(1.0, scannedPackagesAfter(null, "caja-d", 1.0))
    }
}
