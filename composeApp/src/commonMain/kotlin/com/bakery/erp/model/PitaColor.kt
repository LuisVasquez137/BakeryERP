package com.bakery.erp.model

/**
 * El color de la pita que amarran en cada pache para saber el sabor (arroz-cerdo azul,
 * papa-pollo amarillo…). Es un dato del producto, no un color de la app: se guarda la clave
 * ("AZUL") y la pantalla la pinta con `ui/theme/PitaColors.kt`. Lista cerrada a propósito: dos
 * "azules" distintos confundirían a las pacheras igual que una pita mal amarrada.
 */
object PitaColor {
    const val NONE = ""

    /** Clave → nombre, en el orden en que se ofrecen. */
    val all: List<Pair<String, String>> = listOf(
        "AZUL" to "Azul",
        "CELESTE" to "Celeste",
        "AMARILLO" to "Amarillo",
        "ROJO" to "Rojo",
        "VERDE" to "Verde",
        "MORADO" to "Morado",
        "ROSADO" to "Rosado",
        "NARANJA" to "Naranja",
        "CAFE" to "Café",
        "BLANCO" to "Blanco",
        "NEGRO" to "Negro"
    )

    /** Lo que no está en la lista se lee como "sin pita". */
    fun normalize(key: String?): String = all.firstOrNull { it.first == key }?.first ?: NONE

    fun label(key: String): String = all.firstOrNull { it.first == key }?.second.orEmpty()
}
