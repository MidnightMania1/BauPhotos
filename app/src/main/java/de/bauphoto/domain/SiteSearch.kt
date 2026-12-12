package de.bauphoto.domain

import java.util.Locale

/** Lower case, umlauts folded both ways (ü = ue = u), ß = ss – applied to text and query alike. */
private fun normalize(s: String): String =
    s.lowercase(Locale.ROOT)
        .replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
        .replace("ae", "a").replace("oe", "o").replace("ue", "u")

private val SPLIT = Regex("[^\\p{L}\\p{N}]+")

/**
 * How well a site matches a search text; 0 = no match. Any query word found anywhere in the name is enough,
 * more found words, matches at a word start and an exact name rank higher. The address counts, but less.
 */
fun searchScore(name: String, address: String?, query: String): Int {
    val n = normalize(name)
    val a = normalize(address.orEmpty())
    val q = normalize(query).trim()
    val words = q.split(SPLIT).filter { it.isNotEmpty() }
    if (words.isEmpty()) return 0
    val nameWords = n.split(SPLIT)

    var score = 0
    var matched = 0
    for (w in words) {
        when {
            w in n -> {
                matched++
                score += 10
                if (nameWords.any { it.startsWith(w) }) score += 5
            }
            w in a -> { matched++; score += 4 }
        }
    }
    if (matched == 0) return 0
    if (n.startsWith(q)) score += 20
    if (n.trim() == q) score += 100
    return score
}
