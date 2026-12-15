package com.bakery.erp.model

/**
 * Búsqueda de productos que perdona errores de dedo ("cuernito" → "Cuernito", "conshas" → "Conchas").
 *
 * Todo en memoria sobre la lista que la caja ya tiene cargada: no hace lecturas a Firestore.
 *
 * Cada palabra de lo escrito debe parecerse a alguna palabra del nombre:
 * - contenida tal cual (sin tildes ni mayúsculas) → coincidencia exacta;
 * - si no, se compara contra la palabra completa y contra su inicio (para lo que se va escribiendo)
 *   con distancia de edición (cambiar, quitar, poner o voltear dos letras). Se permite 1 error en
 *   palabras de 3 a 5 letras y 2 en las de 6 o más; con menos de 3 letras solo cuenta lo exacto.
 */
data class ProductSearchResult<T>(
    /** Contienen lo escrito tal cual, en el orden en que llegaron. */
    val exact: List<T>,
    /** Parecidos por errores de letras, del más parecido al menos. */
    val similar: List<T>
)

fun <T> searchProductsFuzzy(items: List<T>, query: String, nameOf: (T) -> String): ProductSearchResult<T> {
    val words = searchWords(query)
    if (words.isEmpty()) return ProductSearchResult(items, emptyList())
    val exact = mutableListOf<T>()
    val similar = mutableListOf<Pair<T, Int>>()
    items.forEach { item ->
        when (val score = productMatchScore(nameOf(item), words)) {
            null -> Unit
            0 -> exact += item
            else -> similar += item to score
        }
    }
    return ProductSearchResult(exact, similar.sortedBy { it.second }.map { it.first })
}

/** null = no se parece; 0 = exacto; >0 = suma de errores de letras. */
internal fun productMatchScore(name: String, queryWords: List<String>): Int? {
    val normalizedName = normalizeForSearch(name)
    if (queryWords.all { normalizedName.contains(it) }) return 0
    val nameWords = searchWords(name)
    if (nameWords.isEmpty()) return null
    var total = 0
    for (w in queryWords) {
        if (normalizedName.contains(w)) continue
        if (w.length < 3) return null
        val allowed = if (w.length <= 5) 1 else 2
        val best = nameWords.minOf { n -> wordDistance(w, n) }
        if (best > allowed) return null
        total += best
    }
    return total
}

/**
 * Lo del catálogo que se parece a [name], para preguntar "¿Es alguno de estos?" antes de dar de
 * alta algo nuevo. Auditoría Sabropan 11 dic: "salchicha pavo CAM" ya existía como "Salchichas
 * Con Pavo Fud 500 Gr", "impack americano" como "Queso americano la villita 8 rodajas", y cada
 * par partía el inventario en dos.
 *
 * Más flojo que [searchProductsFuzzy] (que exige TODAS las palabras): basta con que la mitad de
 * las palabras que dicen algo del nombre nuevo se parezca a alguna del otro. No cuentan números,
 * unidades ("400gr", "ml") ni "de/con/la". Parecido = igual, una es el comienzo de la otra
 * ("philly"/"philadelphia", plurales) o 1-2 letras de diferencia. Del más parecido al menos.
 */
fun <T> findSimilarNames(items: List<T>, name: String, limit: Int = 5, nameOf: (T) -> String): List<T> {
    val words = keyWords(name)
    if (words.isEmpty()) return emptyList()
    return items.mapNotNull { item ->
        val other = keyWords(nameOf(item))
        if (other.isEmpty()) return@mapNotNull null
        val hits = words.count { w -> other.any { o -> wordsAlike(w, o) } }
        if (hits == 0 || hits * 2 < words.size) return@mapNotNull null
        // Cuánto del otro nombre explica también el nuevo: "Coca Cola" se parece más a
        // "Coca Cola Lata" que a "Coca Cola botella desechable 355 ml".
        val back = other.count { o -> words.any { w -> wordsAlike(w, o) } }
        item to (hits.toDouble() / words.size + back.toDouble() / other.size)
    }.sortedByDescending { it.second }.take(limit).map { it.first }
}

private val NOISE_WORDS = setOf(
    "de", "del", "la", "las", "el", "los", "con", "en", "para", "por", "al", "y",
    "gr", "grs", "g", "ml", "lt", "lts", "kg", "lb", "lbs", "oz", "onz", "und", "unidad", "unidades"
)

private fun keyWords(text: String): List<String> =
    searchWords(text).filter { w -> w.length >= 3 && w !in NOISE_WORDS && w.none { it.isDigit() } }.distinct()

private fun wordsAlike(a: String, b: String): Boolean {
    if (a == b) return true
    val short = if (a.length <= b.length) a else b
    val long = if (short === a) b else a
    if (short.length >= 4 && long.startsWith(short)) return true
    // Palabras cortas solo iguales: "coca" y "coco" están a una letra y no tienen nada que ver.
    val allowed = when {
        short.length <= 4 -> 0
        short.length <= 6 -> 1
        else -> 2
    }
    return osaDistance(a, b) <= allowed
}

private fun searchWords(text: String): List<String> =
    normalizeForSearch(text).split(' ', '-', '/', ',', '.', '(', ')').filter { it.isNotBlank() }

/** Lo menor entre comparar con la palabra entera o con su inicio (largo de lo escrito ±1). */
private fun wordDistance(typed: String, word: String): Int {
    var best = osaDistance(typed, word)
    for (len in (typed.length - 1)..(typed.length + 1)) {
        if (len in 1 until word.length) best = minOf(best, osaDistance(typed, word.substring(0, len)))
    }
    return best
}

/** Distancia de edición con trasposición de letras vecinas ("cnocha" = 1 error). */
internal fun osaDistance(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val d = Array(a.length + 1) { IntArray(b.length + 1) }
    for (i in 0..a.length) d[i][0] = i
    for (j in 0..b.length) d[0][j] = j
    for (i in 1..a.length) for (j in 1..b.length) {
        val cost = if (a[i - 1] == b[j - 1]) 0 else 1
        var v = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + cost)
        if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, d[i - 2][j - 2] + 1)
        d[i][j] = v
    }
    return d[a.length][b.length]
}
