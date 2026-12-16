package tieplate.core.export

/**
 * RFC 4180 CSV. Text cells that a spreadsheet would treat as a formula are
 * prefixed with an apostrophe (CSV injection), except plain negative numbers.
 */
public class CsvWriter(
    private val out: Appendable,
) {
    public fun row(vararg cells: Any?): CsvWriter = row(cells.toList())

    public fun row(cells: List<Any?>): CsvWriter {
        cells.forEachIndexed { i, c ->
            if (i > 0) out.append(',')
            out.append(escape(c))
        }
        out.append("\r\n")
        return this
    }

    public companion object {
        private val numeric = Regex("""^-?\d+(\.\d+)?$""")

        public fun escape(cell: Any?): String {
            var s =
                when (cell) {
                    null -> ""
                    else -> cell.toString()
                }
            if (s.isNotEmpty() && s[0] in "=+-@\t\r" && !numeric.matches(s)) s = "'$s"
            val needsQuotes = s.any { it == ',' || it == '"' || it == '\n' || it == '\r' } || s != s.trim()
            return if (needsQuotes) "\"" + s.replace("\"", "\"\"") + "\"" else s
        }

        public fun write(
            header: List<String>,
            rows: List<List<Any?>>,
        ): String {
            val sb = StringBuilder()
            val w = CsvWriter(sb)
            w.row(header)
            rows.forEach { w.row(it) }
            return sb.toString()
        }
    }
}
