package tieplate.core.ledger

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Canonical JSON for hashing and signing, a strict subset of RFC 8785 (JCS):
 *
 * - object members sorted by key, compared as UTF-16 code units;
 * - no whitespace;
 * - strings escaped minimally (quote, backslash, control characters);
 * - numbers must be integers, so no float formatting question can arise.
 *
 * The same bytes come out on the Android device and on the server.
 */
public object CanonicalJson {
    public fun encode(element: JsonElement): String = StringBuilder().also { write(element, it) }.toString()

    public fun encodeToBytes(element: JsonElement): ByteArray = encode(element).toByteArray(Charsets.UTF_8)

    private fun write(
        e: JsonElement,
        out: StringBuilder,
    ) {
        when (e) {
            is JsonNull -> {
                out.append("null")
            }

            is JsonObject -> {
                out.append('{')
                e.keys.sortedWith(utf16Order).forEachIndexed { i, k ->
                    if (i > 0) out.append(',')
                    writeString(k, out)
                    out.append(':')
                    write(e.getValue(k), out)
                }
                out.append('}')
            }

            is JsonArray -> {
                out.append('[')
                e.forEachIndexed { i, v ->
                    if (i > 0) out.append(',')
                    write(v, out)
                }
                out.append(']')
            }

            is JsonPrimitive -> {
                when {
                    e.isString -> {
                        writeString(e.content, out)
                    }

                    e.content == "true" || e.content == "false" -> {
                        out.append(e.content)
                    }

                    else -> {
                        val n =
                            e.content.toLongOrNull()
                                ?: throw IllegalArgumentException("Canonical JSON allows integers only, found '${e.content}'")
                        out.append(n.toString())
                    }
                }
            }
        }
    }

    private val utf16Order =
        Comparator<String> { a, b ->
            val n = minOf(a.length, b.length)
            for (i in 0 until n) {
                val d = a[i].code - b[i].code
                if (d != 0) return@Comparator d
            }
            a.length - b.length
        }

    private fun writeString(
        s: String,
        out: StringBuilder,
    ) {
        out.append('"')
        for (ch in s) {
            when (ch) {
                '"' -> {
                    out.append("\\\"")
                }

                '\\' -> {
                    out.append("\\\\")
                }

                '\b' -> {
                    out.append("\\b")
                }

                '\u000C' -> {
                    out.append("\\f")
                }

                '\n' -> {
                    out.append("\\n")
                }

                '\r' -> {
                    out.append("\\r")
                }

                '\t' -> {
                    out.append("\\t")
                }

                else -> {
                    if (ch.code < 0x20) {
                        out.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
    }
}
