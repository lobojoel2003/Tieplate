package tieplate.server.export

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.documentinterchange.logicalstructure.PDMarkInfo
import org.apache.pdfbox.pdmodel.font.PDType1Font
import org.apache.pdfbox.pdmodel.font.Standard14Fonts
import java.awt.Color
import java.io.ByteArrayOutputStream
import java.util.Calendar

/**
 * A small flowing-layout writer on top of PDFBox: headings, paragraphs,
 * key/value grids and tables that break across pages, with a running
 * header and "page X of Y" footer added at the end.
 */
class PdfDoc(
    private val title: String,
    private val headerRight: String,
    private val footerLeft: String,
) {
    private val doc = PDDocument()
    private val regular = PDType1Font(Standard14Fonts.FontName.HELVETICA)
    private val bold = PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD)
    private val mono = PDType1Font(Standard14Fonts.FontName.COURIER)
    private val pageSize = PDRectangle.LETTER
    private val margin = 54f
    private val top = pageSize.height - margin - 22f
    private val bottom = margin + 24f
    private val width = pageSize.width - 2 * margin
    private var page: PDPage? = null
    private var cs: PDPageContentStream? = null
    private var y = 0f

    val navy = Color(0x0F, 0x2A, 0x3D)
    val amber = Color(0xF2, 0xA9, 0x00)
    val muted = Color(0x5B, 0x67, 0x70)
    val red = Color(0xB4, 0x23, 0x18)
    val green = Color(0x2E, 0x7D, 0x32)
    private val shade = Color(0xF3, 0xF5, 0xF7)
    private val line = Color(0xD5, 0xDA, 0xDF)

    init {
        doc.documentInformation.title = title
        doc.documentInformation.creator = "Tieplate"
        doc.documentInformation.producer = "Tieplate (Apache PDFBox)"
        doc.documentInformation.creationDate = Calendar.getInstance()
        doc.documentCatalog.markInfo = PDMarkInfo().apply { isMarked = true }
        newPage()
    }

    fun newPage() {
        cs?.close()
        val p = PDPage(pageSize)
        doc.addPage(p)
        page = p
        cs = PDPageContentStream(doc, p)
        y = top
    }

    private fun ensure(h: Float) {
        if (y - h < bottom) newPage()
    }

    fun space(h: Float = 8f) {
        y -= h
    }

    fun heading(
        text: String,
        size: Float = 15f,
        color: Color = navy,
    ) {
        ensure(size + 14f)
        space(4f)
        write(text, margin, y - size, bold, size, color)
        y -= size + 4f
        val c = cs!!
        c.setStrokingColor(amber)
        c.setLineWidth(1.5f)
        c.moveTo(margin, y)
        c.lineTo(margin + 46f, y)
        c.stroke()
        y -= 8f
    }

    fun subheading(
        text: String,
        size: Float = 11f,
    ) {
        ensure(size + 10f)
        space(3f)
        write(text, margin, y - size, bold, size, navy)
        y -= size + 5f
    }

    fun para(
        text: String,
        size: Float = 9.5f,
        color: Color = Color.BLACK,
        font: PDType1Font? = null,
        indent: Float = 0f,
    ) {
        val f = font ?: regular
        val lines = wrap(clean(text), f, size, width - indent)
        for (l in lines) {
            ensure(size + 3f)
            write(l, margin + indent, y - size, f, size, color)
            y -= size + 3f
        }
    }

    fun monoPara(
        text: String,
        size: Float = 8f,
    ) = para(text, size, muted, mono)

    /** Two-column label/value grid. */
    fun keyValues(
        pairs: List<Pair<String, String>>,
        labelWidth: Float = 130f,
        size: Float = 9f,
    ) {
        for ((k, v) in pairs) {
            val lines = wrap(clean(v), regular, size, width - labelWidth)
            ensure((size + 3f) * lines.size.coerceAtLeast(1))
            write(clean(k), margin, y - size, bold, size, muted)
            lines.forEachIndexed { i, l -> write(l, margin + labelWidth, y - size - i * (size + 3f), regular, size, Color.BLACK) }
            y -= (size + 3f) * lines.size.coerceAtLeast(1) + 1f
        }
    }

    /** A table with wrapped cells; the header repeats after a page break. Widths are fractions of the text width. */
    fun table(
        headers: List<String>,
        rows: List<List<String>>,
        widths: List<Float>,
        size: Float = 8f,
        emphasis: (Int) -> Color? = { null },
    ) {
        val cols = widths.map { it * width }
        val pad = 3f

        fun drawHeader() {
            val h = size + 2 * pad + 2f
            ensure(h + size + 8f)
            val c = cs!!
            c.setNonStrokingColor(navy)
            c.addRect(margin, y - h, width, h)
            c.fill()
            var x = margin
            headers.forEachIndexed { i, t ->
                write(clean(t), x + pad, y - h + pad + 2f, bold, size, Color.WHITE)
                x += cols[i]
            }
            y -= h
        }
        drawHeader()
        rows.forEachIndexed { r, row ->
            val wrapped = row.mapIndexed { i, t -> wrap(clean(t), regular, size, cols[i] - 2 * pad) }
            val n = wrapped.maxOf { it.size.coerceAtLeast(1) }
            val h = n * (size + 2.5f) + 2 * pad
            if (y - h < bottom) {
                newPage()
                drawHeader()
            }
            val c = cs!!
            if (r % 2 == 1) {
                c.setNonStrokingColor(shade)
                c.addRect(margin, y - h, width, h)
                c.fill()
            }
            var x = margin
            val color = emphasis(r) ?: Color.BLACK
            wrapped.forEachIndexed { i, lines ->
                lines.forEachIndexed { li, l -> write(l, x + pad, y - pad - size - li * (size + 2.5f) + 1f, regular, size, color) }
                x += cols[i]
            }
            c.setStrokingColor(line)
            c.setLineWidth(0.5f)
            c.moveTo(margin, y - h)
            c.lineTo(margin + width, y - h)
            c.stroke()
            y -= h
        }
        space(6f)
    }

    /** A coloured status box: a filled bar with a bold line of text and a detail line. */
    fun callout(
        headline: String,
        detail: String,
        color: Color,
    ) {
        val detailLines = wrap(clean(detail), regular, 8.5f, width - 24f)
        val h = 18f + detailLines.size * 11f + 8f
        ensure(h + 4f)
        val c = cs!!
        c.setNonStrokingColor(color)
        c.addRect(margin, y - h, 4f, h)
        c.fill()
        c.setNonStrokingColor(shade)
        c.addRect(margin + 4f, y - h, width - 4f, h)
        c.fill()
        write(clean(headline), margin + 14f, y - 15f, bold, 10.5f, color)
        detailLines.forEachIndexed { i, l -> write(l, margin + 14f, y - 28f - i * 11f, regular, 8.5f, Color.BLACK) }
        y -= h + 8f
    }

    fun toBytes(): ByteArray {
        cs?.close()
        cs = null
        val total = doc.numberOfPages
        doc.pages.forEachIndexed { i, p ->
            PDPageContentStream(doc, p, PDPageContentStream.AppendMode.APPEND, true, true).use { c ->
                val hy = pageSize.height - margin + 6f
                c.setNonStrokingColor(navy)
                c.addRect(margin, hy - 4f, 14f, 3f)
                c.fill()
                c.beginText()
                c.setFont(bold, 8.5f)
                c.setNonStrokingColor(navy)
                c.newLineAtOffset(margin + 20f, hy - 5f)
                c.showText(clean("TIEPLATE  ·  $title"))
                c.endText()
                val right = clean(headerRight)
                val rw = regular.getStringWidth(right) / 1000f * 8f
                c.beginText()
                c.setFont(regular, 8f)
                c.setNonStrokingColor(muted)
                c.newLineAtOffset(margin + width - rw, hy - 5f)
                c.showText(right)
                c.endText()
                c.setStrokingColor(line)
                c.setLineWidth(0.5f)
                c.moveTo(margin, margin + 10f)
                c.lineTo(margin + width, margin + 10f)
                c.stroke()
                val fl = clean(footerLeft)
                c.beginText()
                c.setFont(regular, 7f)
                c.setNonStrokingColor(muted)
                c.newLineAtOffset(margin, margin)
                c.showText(truncate(fl, regular, 7f, width - 80f))
                c.endText()
                val pn = "Page ${i + 1} of $total"
                val pw = regular.getStringWidth(pn) / 1000f * 7.5f
                c.beginText()
                c.setFont(regular, 7.5f)
                c.newLineAtOffset(margin + width - pw, margin)
                c.showText(pn)
                c.endText()
            }
        }
        val out = ByteArrayOutputStream()
        doc.save(out)
        doc.close()
        return out.toByteArray()
    }

    private fun write(
        text: String,
        x: Float,
        yy: Float,
        font: PDType1Font,
        size: Float,
        color: Color,
    ) {
        val c = cs!!
        c.beginText()
        c.setFont(font, size)
        c.setNonStrokingColor(color)
        c.newLineAtOffset(x, yy)
        c.showText(text)
        c.endText()
    }

    private fun wrap(
        text: String,
        font: PDType1Font,
        size: Float,
        max: Float,
    ): List<String> {
        val out = ArrayList<String>()
        for (rawLine in text.split('\n')) {
            var cur = StringBuilder()
            for (word in rawLine.split(' ')) {
                val candidate = if (cur.isEmpty()) word else "$cur $word"
                if (font.getStringWidth(candidate) / 1000f * size <= max) {
                    cur = StringBuilder(candidate)
                } else {
                    if (cur.isNotEmpty()) out += cur.toString()
                    var w = word
                    // Break words longer than the column (hashes, ids).
                    while (font.getStringWidth(w) / 1000f * size > max && w.length > 1) {
                        var n = w.length
                        while (n > 1 && font.getStringWidth(w.take(n)) / 1000f * size > max) n--
                        out += w.take(n)
                        w = w.drop(n)
                    }
                    cur = StringBuilder(w)
                }
            }
            out += cur.toString()
        }
        return out
    }

    private fun truncate(
        s: String,
        font: PDType1Font,
        size: Float,
        max: Float,
    ): String {
        if (font.getStringWidth(s) / 1000f * size <= max) return s
        var t = s
        while (t.isNotEmpty() && font.getStringWidth("$t...") / 1000f * size > max) t = t.dropLast(1)
        return "$t..."
    }

    companion object {
        private val replacements =
            mapOf(
                '′' to "'",
                '″' to "\"",
                '⅛' to " 1/8",
                '⅜' to " 3/8",
                '⅝' to " 5/8",
                '⅞' to " 7/8",
                '⁄' to "/",
                '−' to "-",
                '✓' to "OK",
                '→' to "->",
                '≤' to "<=",
                '≥' to ">=",
                ' ' to " ",
                '\t' to "  ",
                '\r' to "",
            )

        /** Makes text safe for the standard 14 fonts (WinAnsi encoding). */
        fun clean(s: String): String {
            val sb = StringBuilder()
            for (ch in s) {
                val r = replacements[ch]
                when {
                    r != null -> sb.append(r)
                    ch == '\n' -> sb.append(ch)
                    ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF || ch in "€‚ƒ„…†‡ˆ‰Š‹ŒŽ‘’“”•–—˜™š›œžŸ" -> sb.append(ch)
                    else -> sb.append('?')
                }
            }
            return sb.toString().replace(Regex("(\\d) (\\d/\\d)"), "$1 $2").replace("  1/", " 1/")
        }
    }
}
