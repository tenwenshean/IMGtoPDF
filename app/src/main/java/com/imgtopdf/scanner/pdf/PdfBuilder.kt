package com.imgtopdf.scanner.pdf

import android.graphics.Paint
import android.graphics.Typeface
import com.imgtopdf.scanner.data.ScanPage
import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.util.Locale

/**
 * Minimal PDF writer.
 *  - Embeds each page's JPEG directly (DCTDecode) – no re-encoding, small files.
 *  - Adds the OCR text as an invisible layer (text render mode 3) so the PDF is
 *    searchable and text can be selected / copied.
 *  - "Digital" mode re-typesets the OCR text as real vector text on a clean page.
 */
object PdfBuilder {

    data class Options(val searchable: Boolean = true, val digital: Boolean = false)

    private const val PAGE_WIDTH_PT = 595f // A4 width in points
    private const val BACKSLASH = 92.toChar()

    private class Counting(out: OutputStream) : OutputStream() {
        private val o = BufferedOutputStream(out, 1 shl 16)
        var count = 0L
        override fun write(b: Int) { o.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { o.write(b, off, len); count += len }
        override fun flush() = o.flush()
        fun w(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
    }

    private val measurePaint = Paint().apply { typeface = Typeface.SANS_SERIF; textSize = 100f }
    private fun f(v: Float) = String.format(Locale.US, "%.2f", v)

    fun write(pages: List<ScanPage>, out: OutputStream, opt: Options) {
        val c = Counting(out)
        val offsets = HashMap<Int, Long>()
        var nextId = 4 // 1 catalog, 2 pages, 3 font
        val pageIds = mutableListOf<Int>()

        fun obj(id: Int, body: () -> Unit) {
            offsets[id] = c.count
            c.w("$id 0 obj\n"); body(); c.w("\nendobj\n")
        }

        c.w("%PDF-1.4\n%âãÏÓ\n")
        obj(3) { c.w("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>") }

        for (p in pages) {
            val path = p.processedPath ?: continue
            val imgW = p.width.toFloat(); val imgH = p.height.toFloat()
            val pw = PAGE_WIDTH_PT
            val ph = pw * imgH / imgW
            val s = pw / imgW

            val imgId = if (!opt.digital) nextId++ else -1
            if (imgId > 0) {
                val jpeg = File(path).readBytes()
                obj(imgId) {
                    c.w("<< /Type /XObject /Subtype /Image /Width ${p.width} /Height ${p.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
                    c.write(jpeg)
                    c.w("\nendstream")
                }
            }

            val sb = StringBuilder()
            if (imgId > 0) sb.append("q ${f(pw)} 0 0 ${f(ph)} 0 0 cm /Im1 Do Q\n")
            val lines = p.ocrLines
            if (lines != null && (opt.searchable || opt.digital)) {
                sb.append("BT\n").append(if (opt.digital) "0 Tr 0 g\n" else "3 Tr\n")
                for (l in lines) {
                    val text = l.text.trim()
                    if (text.isEmpty()) continue
                    val boxH = (l.bottom - l.top) * s
                    val boxW = (l.right - l.left) * s
                    if (boxH <= 0f || boxW <= 0f) continue
                    val size = boxH * (if (opt.digital) 0.78f else 0.9f)
                    val natural = measurePaint.measureText(text) / 100f * size
                    val tz = if (natural > 0) (boxW / natural * 100f).coerceIn(30f, 300f) else 100f
                    val x = l.left * s
                    val y = ph - l.bottom * s + boxH * 0.2f
                    sb.append("/F1 ${f(size)} Tf ${f(tz)} Tz 1 0 0 1 ${f(x)} ${f(y)} Tm (")
                        .append(escape(text)).append(") Tj\n")
                }
                sb.append("ET\n")
            }
            val content = sb.toString().toByteArray(Charsets.ISO_8859_1)
            val contentId = nextId++
            obj(contentId) {
                c.w("<< /Length ${content.size} >>\nstream\n"); c.write(content); c.w("\nendstream")
            }

            val pageId = nextId++
            pageIds += pageId
            val xobj = if (imgId > 0) "/XObject << /Im1 $imgId 0 R >> " else ""
            obj(pageId) {
                c.w("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${f(pw)} ${f(ph)}] /Resources << /Font << /F1 3 0 R >> $xobj>> /Contents $contentId 0 R >>")
            }
        }

        obj(2) { c.w("<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pageIds.size} >>") }
        obj(1) { c.w("<< /Type /Catalog /Pages 2 0 R >>") }
        val infoId = nextId++
        obj(infoId) { c.w("<< /Producer (IMGtoPDF Scanner) /Creator (IMGtoPDF Scanner) >>") }

        val xref = c.count
        val size = nextId
        c.w("xref\n0 $size\n0000000000 65535 f \n")
        for (id in 1 until size) {
            val off = offsets[id]
            c.w(if (off != null) String.format(Locale.US, "%010d 00000 n \n", off) else "0000000000 65535 f \n")
        }
        c.w("trailer\n<< /Size $size /Root 1 0 R /Info $infoId 0 R >>\nstartxref\n$xref\n%%EOF\n")
        c.flush()
    }

    /** PDF literal string in WinAnsi; unsupported characters become '?'. */
    private fun escape(s: String): String {
        val sb = StringBuilder()
        for (ch in s) {
            when {
                ch == BACKSLASH || ch == '(' || ch == ')' -> sb.append(BACKSLASH).append(ch)
                ch == '‘' || ch == '’' -> sb.append('\'')
                ch == '“' || ch == '”' -> sb.append('"')
                ch == '–' || ch == '—' -> sb.append('-')
                ch.code in 32..126 || ch.code in 160..255 -> sb.append(ch)
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }
}
