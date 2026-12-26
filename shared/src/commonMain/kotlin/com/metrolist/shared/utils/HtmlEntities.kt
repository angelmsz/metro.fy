package com.metrolist.shared.utils

private val htmlEntityPattern = Regex("""&(#[xX][0-9a-fA-F]+|#\d+|[a-zA-Z]+);""")

private val namedHtmlEntities =
    mapOf(
        "amp" to "&",
        "quot" to "\"",
        "apos" to "'",
        "lt" to "<",
        "gt" to ">",
        "nbsp" to " ",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "mdash" to "—",
        "ndash" to "–",
        "hellip" to "…",
        "lsquo" to "‘",
        "rsquo" to "’",
        "ldquo" to "“",
        "rdquo" to "”",
        "laquo" to "«",
        "raquo" to "»",
    )

/** Decodes HTML character references without stripping any surrounding markup. */
fun decodeHtmlEntities(value: String): String =
    if ('&' !in value) {
        value
    } else {
        htmlEntityPattern.replace(value) { match ->
            val entity = match.groupValues[1]
            if (entity[0] != '#') return@replace namedHtmlEntities[entity] ?: match.value
            val code = if (entity[1] in "xX") entity.drop(2).toIntOrNull(16) else entity.drop(1).toIntOrNull()
            when {
                code == null || code !in 1..0x10ffff || code in 0xd800..0xdfff -> {
                    match.value
                }

                code <= 0xffff -> {
                    code.toChar().toString()
                }

                else -> {
                    val offset = code - 0x10000
                    (0xd800 + offset / 0x400).toChar().toString() + (0xdc00 + offset % 0x400).toChar().toString()
                }
            }
        }
    }
