package space.p314b.tallercito

import android.content.Context
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/*  Exportar un borrador a PDF, HTML, Word (.docx) o texto, respetando la
    disposición: sangrías, alineación, blancos entre estrofas y la posición
    de cada verso. Sin las notas al margen. */

object Exportar {
    val FORMATOS = listOf("pdf" to "PDF", "html" to "HTML", "docx" to "Word", "txt" to "texto")
    val MIME = mapOf("pdf" to "application/pdf", "html" to "text/html",
        "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "txt" to "text/plain")

    fun nombre(b: Borrador, ext: String) = b.titulo.ifBlank { "sin título" }.replace(Regex("[\\\\/:*?\"<>|\\n]"), "-").take(60) + "." + ext

    fun escribir(ctx: Context, b0: Borrador, ext: String, out: OutputStream) {
        val b = b0.paraSubir()
        when (ext) {
            "pdf" -> pdf(ctx, b, out)
            "html" -> out.write(html(b).toByteArray())
            "docx" -> docx(b, out)
            else -> out.write(Carpeta.texto(b).toByteArray())
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /* ── HTML ── */

    fun html(b: Borrador): String {
        val sb = StringBuilder()
        sb.append("<!DOCTYPE html>\n<html lang=\"es\"><head><meta charset=\"utf-8\"><title>").append(esc(b.titulo)).append("</title>\n")
        sb.append("<style>body{font-family:'EB Garamond',Garamond,Georgia,serif;font-size:19px;line-height:1.5;max-width:40em;margin:3em auto;padding:0 1.2em;color:#1a1a1a}")
        sb.append("h1{font-style:italic;font-weight:normal}h2{font-size:.8em;letter-spacing:.1em;text-transform:uppercase;color:#a33}.v{white-space:pre;min-height:1.5em}p{margin:0 0 .8em}</style></head><body>\n")
        sb.append("<h1>").append(esc(b.titulo.ifBlank { "(sin título)" })).append("</h1>\n")
        val vs = b.versos
        if (vs != null) {
            vs.forEach { v ->
                val est = mutableListOf<String>()
                if (v.b > 0) est.add("margin-top:${v.b * 1.5f}em")
                if (v.al == "left" && v.x > 0) est.add("padding-left:${v.x}em")
                if (v.al != "left") est.add("text-align:${v.al}")
                if (v.i) est.add("font-style:italic")
                sb.append("<div class=\"v\"").append(if (est.isEmpty()) "" else " style=\"${est.joinToString(";")}\"").append(">").append(esc(v.t)).append("</div>\n")
            }
        } else b.partes.forEach { p ->
            if (b.partes.size > 1 && p.titulo.isNotBlank()) sb.append("<h2>").append(esc(p.titulo)).append("</h2>\n")
            sb.append(p.html.replace("<font face=\"serif-monospace\">", "<font face=\"Courier New, Courier, monospace\">")).append("\n")
        }
        sb.append("</body></html>\n")
        return sb.toString()
    }

    /* ── PDF (A5) ── */

    private const val ANCHO = 420
    private const val ALTO = 595
    private const val MARGEN = 48

    private class Paginas(val doc: PdfDocument) {
        var n = 0
        var pagina: PdfDocument.Page? = null
        var y = 0f
        val c: Canvas get() = pagina!!.canvas
        fun nueva() {
            pagina?.let { doc.finishPage(it) }
            n++
            pagina = doc.startPage(PdfDocument.PageInfo.Builder(ANCHO, ALTO, n).create())
            y = MARGEN.toFloat()
        }
        fun lugar(h: Float) { if (pagina == null || y + h > ALTO - MARGEN) nueva() }
        fun cerrar() { pagina?.let { doc.finishPage(it) } }
    }

    private fun capa(t: CharSequence, p: TextPaint, w: Int, al: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) =
        StaticLayout.Builder.obtain(t, 0, t.length, p, w.coerceAtLeast(20)).setAlignment(al).setLineSpacing(0f, 1.35f).build()

    /** Dibuja un bloque de texto, cortándolo entre páginas por renglones. */
    private fun bloque(pg: Paginas, l: StaticLayout, x: Float) {
        var desde = 0
        while (desde < l.lineCount) {
            pg.lugar((l.getLineBottom(desde) - l.getLineTop(desde)).toFloat())
            var hasta = desde
            val top = l.getLineTop(desde)
            while (hasta < l.lineCount && pg.y + (l.getLineBottom(hasta) - top) <= ALTO - MARGEN) hasta++
            if (hasta == desde) hasta = desde + 1
            val bottom = l.getLineBottom(hasta - 1)
            pg.c.save()
            pg.c.translate(x, pg.y - top)
            pg.c.clipRect(0, top, l.width, bottom)
            l.draw(pg.c)
            pg.c.restore()
            pg.y += bottom - top
            desde = hasta
            if (desde < l.lineCount) pg.nueva()
        }
    }

    fun pdf(ctx: Context, b: Borrador, out: OutputStream) {
        val doc = PdfDocument()
        val pg = Paginas(doc)
        val cara = garamond(ctx)
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG).apply { typeface = cara; textSize = 11.5f; color = 0xFF111111.toInt() }
        val tituloP = TextPaint(paint).apply { textSize = 20f; typeface = Typeface.create(cara, Typeface.ITALIC) }
        val w = ANCHO - 2 * MARGEN
        pg.nueva()
        bloque(pg, capa(b.titulo.ifBlank { "(sin título)" }, tituloP, w), MARGEN.toFloat())
        pg.y += 18f
        val em = paint.textSize
        val vs = b.versos
        if (vs != null) {
            val linea = em * 1.45f
            vs.forEach { v ->
                pg.y += v.b * linea
                val p = if (v.i) TextPaint(paint).apply { typeface = Typeface.create(cara, Typeface.ITALIC) } else paint
                val dx = if (v.al == "left") v.x * em else 0f
                val al = when (v.al) { "center" -> Layout.Alignment.ALIGN_CENTER; "right" -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
                bloque(pg, capa(v.t.ifEmpty { " " }, p, (w - dx).toInt(), al), MARGEN + dx)
            }
        } else {
            val antes = TAM_EM_PX
            TAM_EM_PX = em
            try {
                b.partes.forEach { parte ->
                    if (b.partes.size > 1 && parte.titulo.isNotBlank()) {
                        pg.y += 10f
                        bloque(pg, capa(parte.titulo.uppercase(), TextPaint(paint).apply { textSize = 9f; color = 0xFFA33333.toInt(); letterSpacing = 0.1f }, w), MARGEN.toFloat())
                        pg.y += 6f
                    }
                    val t = Formato.aSpanned(parte.html)
                    val al = if (Formato.todoJustificado(t)) Layout.JUSTIFICATION_MODE_INTER_WORD else Layout.JUSTIFICATION_MODE_NONE
                    val l = StaticLayout.Builder.obtain(t, 0, t.length, paint, w).setLineSpacing(0f, 1.35f).setJustificationMode(al).build()
                    bloque(pg, l, MARGEN.toFloat())
                    pg.y += 8f
                }
            } finally { TAM_EM_PX = antes }
        }
        pg.cerrar()
        doc.writeTo(out)
        doc.close()
    }

    /* ── Word (.docx mínimo) ── */

    private fun runXml(t: Formato.Tramo): String {
        val pr = StringBuilder()
        when (t.cara) {
            "sans-serif" -> pr.append("<w:rFonts w:ascii=\"Arial\" w:hAnsi=\"Arial\"/>")
            "monospace" -> pr.append("<w:rFonts w:ascii=\"Consolas\" w:hAnsi=\"Consolas\"/>")
            "serif-monospace" -> pr.append("<w:rFonts w:ascii=\"Courier New\" w:hAnsi=\"Courier New\"/>")
        }
        if (t.b) pr.append("<w:b/>")
        if (t.i) pr.append("<w:i/>")
        if (t.s) pr.append("<w:strike/>")
        if (t.color != null) pr.append("<w:color w:val=\"%06X\"/>".format(t.color and 0xFFFFFF))
        if (t.tam != 0) pr.append("<w:sz w:val=\"${(24 * Math.pow(1.25, t.tam.toDouble())).toInt()}\"/>")
        if (t.u) pr.append("<w:u w:val=\"single\"/>")
        if (t.ind != null) pr.append("<w:vertAlign w:val=\"${if (t.ind == "sup") "superscript" else "subscript"}\"/>")
        return "<w:r>" + (if (pr.isEmpty()) "" else "<w:rPr>$pr</w:rPr>") + "<w:t xml:space=\"preserve\">" + esc(t.texto) + "</w:t></w:r>"
    }

    private fun parrafoXml(al: String, izq: Int, primera: Int, antes: Int, runs: String): String {
        val pr = StringBuilder()
        if (antes > 0) pr.append("<w:spacing w:before=\"$antes\"/>")
        if (izq > 0 || primera > 0) pr.append("<w:ind w:left=\"$izq\"" + (if (primera > 0) " w:firstLine=\"$primera\"" else "") + "/>")
        when (al) { "center" -> pr.append("<w:jc w:val=\"center\"/>"); "right" -> pr.append("<w:jc w:val=\"right\"/>"); "justify" -> pr.append("<w:jc w:val=\"both\"/>") }
        return "<w:p>" + (if (pr.isEmpty()) "" else "<w:pPr>$pr</w:pPr>") + runs + "</w:p>"
    }

    fun docx(b: Borrador, out: OutputStream) {
        val em = 240 // 1 em a 12 pt, en veinteavos de punto
        val cuerpo = StringBuilder()
        cuerpo.append(parrafoXml("left", 0, 0, 0, "<w:r><w:rPr><w:i/><w:sz w:val=\"40\"/></w:rPr><w:t xml:space=\"preserve\">${esc(b.titulo.ifBlank { "(sin título)" })}</w:t></w:r>"))
        val vs = b.versos
        if (vs != null) vs.forEach { v ->
            val t = Formato.Tramo(v.t, false, v.i, false, false, null, null, null, 0)
            cuerpo.append(parrafoXml(v.al, if (v.al == "left") (v.x * em).toInt() else 0, 0, v.b * 280, runXml(t)))
        } else b.partes.forEach { p ->
            if (b.partes.size > 1 && p.titulo.isNotBlank())
                cuerpo.append(parrafoXml("left", 0, 0, 240, "<w:r><w:rPr><w:caps/><w:color w:val=\"AA3333\"/><w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\">${esc(p.titulo)}</w:t></w:r>"))
            Formato.parrafosX(p.html).forEach { px ->
                cuerpo.append(parrafoXml(px.al, px.nivel * Sangria.EM * em, if (px.primera) Sangria.EM * em else 0, 0, px.tramos.joinToString("") { runXml(it) }))
            }
        }
        val documento = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\"><w:body>$cuerpo" +
            "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"1417\" w:right=\"1417\" w:bottom=\"1417\" w:left=\"1417\"/></w:sectPr></w:body></w:document>"
        val tipos = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">" +
            "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
            "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
            "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/></Types>"
        val rels = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>" +
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">" +
            "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/></Relationships>"
        val buf = ByteArrayOutputStream()
        ZipOutputStream(buf).use { z ->
            for ((n, t) in listOf("[Content_Types].xml" to tipos, "_rels/.rels" to rels, "word/document.xml" to documento)) {
                z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry()
            }
        }
        out.write(buf.toByteArray())
    }
}
