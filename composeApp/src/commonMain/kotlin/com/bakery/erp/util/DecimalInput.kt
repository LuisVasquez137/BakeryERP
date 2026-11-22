package com.bakery.erp.util

/**
 * Lee un número que escribió una persona (monto, peso, cantidad). Una sola regla para toda
 * la app: en Guatemala la coma es de MILES y el punto es el decimal.
 *
 * - Lo que `toDoubleOrNull()` ya entiende se devuelve igual ("12.5", "3", "-4").
 * - Coma de miles: "1,500" → 1500, "12,500.50" → 12500.5, "1,250,000" → 1250000. Solo
 *   cuenta como miles si TODOS los grupos después de la coma tienen tres dígitos y el número
 *   no empieza en cero.
 * - Cualquier otra coma única se lee como decimal, porque nadie escribe "2,5" queriendo decir
 *   veinticinco: "2,5" → 2.5, "12,75" → 12.75, "0,500" → 0.5. Así quien tiene un teclado con
 *   coma decimal no se queda sin poder escribir.
 * - Lo que no encaja en nada ("1,2,3", "12,50.5") → null, y el campo queda inválido.
 *
 * NO usar para coordenadas (latitud/longitud): ahí "14,834" es 14.834.
 */
fun String.toDecimalOrNull(): Double? {
    val text = trim()
    text.toDoubleOrNull()?.let { return it }
    if (',' !in text) return null
    val normalized = when {
        THOUSANDS.matches(text) -> text.replace(",", "")
        '.' in text -> return null
        text.count { it == ',' } == 1 -> text.replace(',', '.')
        else -> return null
    }
    return normalized.toDoubleOrNull()
}

/** "1,500" · "12,500.50" · "-1,250,000" · "1,500." (sin cero adelante). */
private val THOUSANDS = Regex("""^-?[1-9]\d{0,2}(,\d{3})+(\.\d*)?$""")
