package com.bakery.erp.model

/**
 * El color de la pita que amarran en cada pache para saber el sabor (arroz-cerdo azul,
 * papa-pollo amarillo…). Es un dato del producto, no un color de la app: se guarda la clave
 * ("AZUL") y la pantalla la pinta con `ui/theme/PitaColors.kt`. Lista cerrada a propósito: dos
 * "azules" distintos confundirían a las pacheras igual que una pita mal amarrada.
 *
 * Los navideños (dic 2026) llevan dos colores o la pita cruzada: la clave los junta con "_"
 * ("AZUL_NEGRO", "AZUL_CRUZADO", "ROJO_NEGRO_CRUZADO").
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

    private const val CROSSED = "CRUZADO"

    /** Lo que no está en la lista se lee como "sin pita". */
    fun normalize(key: String?): String {
        val parts = key.orEmpty().split("_")
        val crossed = parts.last() == CROSSED
        val colors = if (crossed) parts.dropLast(1) else parts
        val valid = colors.size in 1..2 && colors.distinct().size == colors.size &&
            colors.all { c -> all.any { it.first == c } }
        return if (valid) parts.joinToString("_") else NONE
    }

    /** Los colores de la pita: uno o dos; vacío si no lleva. */
    fun colors(key: String?): List<String> =
        normalize(key).split("_").filter { it.isNotEmpty() && it != CROSSED }

    /** Va amarrada en cruz (los tamales grandes). */
    fun isCrossed(key: String?): Boolean = normalize(key).endsWith("_$CROSSED")

    /** Arma la clave; sin primer color no hay pita. */
    fun of(first: String, second: String = NONE, crossed: Boolean = false): String =
        if (first.isEmpty()) NONE
        else normalize(listOfNotNull(first, second.takeIf { it.isNotEmpty() && it != first }, CROSSED.takeIf { crossed }).joinToString("_"))

    /** "Azul", "Azul y negro", "Rojo y negro cruzado". */
    fun label(key: String): String {
        val names = colors(key).mapIndexed { i, c ->
            all.first { it.first == c }.second.let { if (i == 0) it else it.lowercase() }
        }
        return names.joinToString(" y ") + if (isCrossed(key)) " cruzado" else ""
    }
}
