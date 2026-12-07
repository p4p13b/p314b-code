package space.p314b.tallercito

import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.Html
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.text.style.AlignmentSpan
import android.text.style.ForegroundColorSpan
import android.text.style.LeadingMarginSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.SubscriptSpan
import android.text.style.SuperscriptSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import android.widget.EditText
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/*  El texto del editor se guarda como HTML simple, el mismo que entiende el
    taller (sitio/tallercito-taller.js):
      <p style="text-align:center|right; margin-left:2em; text-indent:2em"> … </p>
                                                    un párrafo por renglón, con alineación y sangrías
      <b> <i> <u> <s>                               negrita, itálica, subrayado, tachado
      <sup> <sub>                                   superíndice, subíndice
      <font face="sans-serif|monospace|serif-monospace">  tipografía (serif = la de siempre)
      <font color="#rrggbb">                        color (en el sitio: .color-autor)
      <big> <small> (anidados hasta 2)              tamaño: cada uno ×1,25 o ÷1,25      */

object Formato {
    const val PASO = 1.25f
    /** Familias que entiende el editor (y el taller las traduce a CSS). */
    val FAMILIAS = listOf("serif", "sans-serif", "monospace", "serif-monospace")
    val NOMBRE_FAMILIA = mapOf("serif" to "garamond", "sans-serif" to "sans", "monospace" to "mono", "serif-monospace" to "máquina")
    /** Los mismos colores rápidos del taller de escritorio. */
    val COLORES = listOf(0xFFC0392B, 0xFFD98324, 0xFFD4B106, 0xFF3FA66B, 0xFF4F8CFF, 0xFFA78BFA, 0xFF9A9A9A, 0xFFFFFFFF).map { it.toInt() }

    private fun recortar(sb: SpannableStringBuilder): SpannableStringBuilder {
        while (sb.isNotEmpty() && sb[sb.length - 1] == '\n') sb.delete(sb.length - 1, sb.length)
        return sb
    }

    private val PARRAFO = Regex("<p(\\s[^>]*)?>(.*?)</p>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val ALINEAR = Regex("text-align\\s*:\\s*([a-z]+)", RegexOption.IGNORE_CASE)
    private val MARGEN = Regex("margin-left\\s*:\\s*([0-9.]+)em", RegexOption.IGNORE_CASE)
    private val PRIMERA = Regex("text-indent\\s*:\\s*([0-9.]+)em", RegexOption.IGNORE_CASE)

    /** HTML → texto con formato. Los párrafos se arman acá (Html.fromHtml no
     *  entiende text-align:right ni justify). */
    fun aSpanned(html: String): SpannableStringBuilder {
        val ps = PARRAFO.findAll(html).toList()
        if (ps.isEmpty()) return normalizar(recortar(SpannableStringBuilder(Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT))))
        val sb = SpannableStringBuilder()
        val pendientes = mutableListOf<Triple<Any, Int, Int>>()
        ps.forEachIndexed { i, m ->
            if (i > 0) sb.append('\n')
            val ini = sb.length
            sb.append(recortar(SpannableStringBuilder(Html.fromHtml(m.groupValues[2], Html.FROM_HTML_MODE_COMPACT))))
            val fin = if (i < ps.size - 1) sb.length + 1 else sb.length
            val span: Any? = when (ALINEAR.find(m.groupValues[1])?.groupValues?.get(1)?.lowercase()) {
                "center" -> AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER)
                "right", "end" -> AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE)
                "justify" -> Justificado()
                else -> null
            }
            if (span != null) pendientes.add(Triple(span, ini, fin))
            val nivel = ((MARGEN.find(m.groupValues[1])?.groupValues?.get(1)?.toFloatOrNull() ?: 0f) / Sangria.EM).roundToInt()
            val primera = (PRIMERA.find(m.groupValues[1])?.groupValues?.get(1)?.toFloatOrNull() ?: 0f) > 0f
            if (nivel > 0 || primera) pendientes.add(Triple(Sangria(nivel.coerceIn(0, Sangria.MAX), primera), ini, fin))
        }
        normalizar(sb)
        // los spans de párrafo se ponen al final, cuando el texto ya está completo
        for ((span, a, b) in pendientes) runCatching { sb.setSpan(span, a, b.coerceAtMost(sb.length), Spanned.SPAN_PARAGRAPH) }
        return sb
    }


    /** Lo que trae Html.fromHtml → los spans propios del editor (para no
     *  confundirlos con el subrayado que pone el teclado al escribir). */
    private fun normalizar(sb: SpannableStringBuilder): SpannableStringBuilder {
        for (u in sb.getSpans(0, sb.length, UnderlineSpan::class.java)) {
            if (u is Subrayado) continue
            val a = sb.getSpanStart(u); val b = sb.getSpanEnd(u); sb.removeSpan(u)
            if (b > a) sb.setSpan(Subrayado(), a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
        for (x in sb.getSpans(0, sb.length, Any::class.java)) if (x is SuperscriptSpan || x is SubscriptSpan) {
            val a = sb.getSpanStart(x); val b = sb.getSpanEnd(x)
            if (b > a) sb.setSpan(Indice(), a, b, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
        return sb
    }

    /** Un tramo con su formato (para exportar a Word). */
    data class Tramo(val texto: String, val b: Boolean, val i: Boolean, val u: Boolean, val s: Boolean,
                     val ind: String?, val color: Int?, val cara: String?, val tam: Int)
    data class ParrafoX(val al: String, val nivel: Int, val primera: Boolean, val tramos: List<Tramo>)

    /** El HTML del editor en párrafos y tramos con formato. */
    fun parrafosX(html: String): List<ParrafoX> {
        val t = aSpanned(html); val texto = t.toString()
        val r = mutableListOf<ParrafoX>()
        var ini = 0
        while (ini <= texto.length) {
            var fin = texto.indexOf('\n', ini); if (fin < 0) fin = texto.length
            val tramos = mutableListOf<Tramo>()
            var i = ini
            while (i < fin) {
                val f = formatoEn(t, i); var j = i + 1
                while (j < fin && formatoEn(t, j) == f) j++
                tramos.add(Tramo(texto.substring(i, j), f.b, f.i, f.u, f.s, f.ind, f.color, f.cara, f.tam))
                i = j
            }
            val sg = sangriaEn(t, ini)
            r.add(ParrafoX(alineacionEn(t, ini), sg?.nivel ?: 0, sg?.primera ?: false, tramos))
            if (fin >= texto.length) break
            ini = fin + 1
        }
        return r
    }

    fun textoPlano(html: String): String = aSpanned(html).toString()

    /** Palabras, sin contar las notas al margen (renglones que empiezan con «%»). */
    fun palabras(html: String): Int = textoPlano(html).split('\n').filter { !it.trimStart().startsWith("%") }
        .sumOf { r -> r.split(Regex("\\s+")).count { it.isNotBlank() } }

    /** El HTML sin las notas al margen. */
    fun sinNotas(html: String): String = PARRAFO.replace(html) { m ->
        if (Html.fromHtml(m.groupValues[2], Html.FROM_HTML_MODE_COMPACT).toString().trimStart().startsWith("%")) "" else m.value
    }.replace(Regex("\n{2,}"), "\n").trim()

    /** Marca en gris las notas al margen del editor (solo se ve; no se guarda como formato). */
    fun marcarNotas(e: Editable) {
        val viejas = e.getSpans(0, e.length, NotaMargen::class.java)
        if (viejas.isEmpty() && e.indexOf('%') < 0) return
        viejas.forEach { e.removeSpan(it) }
        val t = e.toString(); var ini = 0
        while (ini <= t.length) {
            var fin = t.indexOf('\n', ini); if (fin < 0) fin = t.length
            if (t.substring(ini, fin).trimStart().startsWith("%") && fin > ini) e.setSpan(NotaMargen(), ini, fin, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (fin >= t.length) break
            ini = fin + 1
        }
    }

    /** Modo foco: atenúa todo menos la frase o el párrafo donde está el cursor. */
    fun atenuar(e: Editable, cursor: Int, modo: String) {
        e.getSpans(0, e.length, Atenuado::class.java).forEach { e.removeSpan(it) }
        if (modo == "no" || e.isEmpty()) return
        val t = e.toString(); val p = cursor.coerceIn(0, t.length)
        var a: Int; var b: Int
        if (modo == "frase") {
            a = p; while (a > 0 && t[a - 1] !in ".!?…\n") a--
            b = p; while (b < t.length && t[b] !in ".!?…\n") b++
            if (b < t.length && t[b] != '\n') b++
        } else {
            a = if (p == 0) 0 else t.lastIndexOf('\n', p - 1) + 1
            b = t.indexOf('\n', p).let { if (it < 0) t.length else it }
        }
        if (a > 0) e.setSpan(Atenuado(), 0, a, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (b < t.length) e.setSpan(Atenuado(), b, t.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    /** Formato de un carácter. tam: pasos de 1,25 (−2 … 2); ind: "sup", "sub" o null. */
    private data class F(
        val b: Boolean = false, val i: Boolean = false, val cara: String? = null, val tam: Int = 0,
        val u: Boolean = false, val s: Boolean = false, val ind: String? = null, val color: Int? = null,
    )

    private fun formatoEn(t: Spanned, pos: Int): F {
        var b = false; var i = false; var cara: String? = null; var factor = 1f
        var u = false; var tachado = false; var ind: String? = null; var color: Int? = null
        for (s in t.getSpans(pos, pos + 1, Any::class.java)) {
            if (t.getSpanStart(s) > pos || t.getSpanEnd(s) <= pos) continue
            when (s) {
                is StyleSpan -> when (s.style) {
                    Typeface.BOLD -> b = true
                    Typeface.ITALIC -> i = true
                    Typeface.BOLD_ITALIC -> { b = true; i = true }
                }
                is TypefaceSpan -> s.family?.let { f -> if (f in FAMILIAS && f != "serif") cara = f }
                is Indice -> {}
                is RelativeSizeSpan -> factor *= s.sizeChange
                is Subrayado -> u = true
                is StrikethroughSpan -> tachado = true
                is SuperscriptSpan -> ind = "sup"
                is SubscriptSpan -> ind = "sub"
                is ForegroundColorSpan -> color = s.foregroundColor or 0xFF000000.toInt()
            }
        }
        val tam = (ln(factor.toDouble()) / ln(PASO.toDouble())).roundToInt().coerceIn(-2, 2)
        return F(b, i, cara, tam, u, tachado, ind, color)
    }

    private fun escapar(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("  ", " &#160;")

    fun aHtml(t: Spanned): String {
        val texto = t.toString()
        if (texto.isBlank()) return ""
        val sb = StringBuilder()
        var ini = 0
        while (true) {
            var fin = texto.indexOf('\n', ini)
            if (fin < 0) fin = texto.length
            val estilo = mutableListOf<String>()
            alineacionEn(t, ini).takeIf { it != "left" }?.let { estilo.add("text-align:$it") }
            sangriaEn(t, ini)?.let { sg ->
                if (sg.nivel > 0) estilo.add("margin-left:${sg.nivel * Sangria.EM}em")
                if (sg.primera) estilo.add("text-indent:${Sangria.EM}em")
            }
            sb.append(if (estilo.isEmpty()) "<p>" else "<p style=\"${estilo.joinToString("; ")}\">")
            var i = ini
            while (i < fin) {
                val f = formatoEn(t, i)
                var j = i + 1
                while (j < fin && formatoEn(t, j) == f) j++
                val abre = mutableListOf<String>()
                if (f.cara != null) abre.add("font face=\"${f.cara}\"")
                if (f.color != null) abre.add("font color=\"#%06x\"".format(f.color and 0xFFFFFF))
                repeat(kotlin.math.abs(f.tam)) { abre.add(if (f.tam > 0) "big" else "small") }
                if (f.b) abre.add("b")
                if (f.i) abre.add("i")
                if (f.u) abre.add("u")
                if (f.s) abre.add("s")
                if (f.ind != null) abre.add(f.ind)
                abre.forEach { sb.append("<").append(it).append(">") }
                sb.append(escapar(texto.substring(i, j)))
                abre.asReversed().forEach { sb.append("</").append(it.substringBefore(' ')).append(">") }
                i = j
            }
            sb.append("</p>\n")
            if (fin >= texto.length) break
            ini = fin + 1
        }
        return sb.toString().trimEnd()
    }

    /* ── Operaciones sobre la selección ── */

    private fun copia(s: Any): Any = when (s) {
        is StyleSpan -> StyleSpan(s.style)
        is TypefaceSpan -> TypefaceSpan(s.family ?: "serif")
        is RelativeSizeSpan -> RelativeSizeSpan(s.sizeChange)
        is Justificado -> Justificado()
        is AlignmentSpan.Standard -> AlignmentSpan.Standard(s.alignment)
        is Indice -> Indice()
        is Subrayado -> Subrayado()
        is StrikethroughSpan -> StrikethroughSpan()
        is SuperscriptSpan -> SuperscriptSpan()
        is SubscriptSpan -> SubscriptSpan()
        is ForegroundColorSpan -> ForegroundColorSpan(s.foregroundColor)
        is Sangria -> Sangria(s.nivel, s.primera)
        else -> s
    }

    /** Saca de [ini, fin) los spans que cumplen [que], cortándolos si sobresalen. */
    private fun quitar(e: Editable, ini: Int, fin: Int, parrafo: Boolean = false, que: (Any) -> Boolean) {
        for (s in e.getSpans(ini, fin, Any::class.java)) {
            if (!que(s)) continue
            val a = e.getSpanStart(s); val b = e.getSpanEnd(s)
            if (ini != fin && (b <= ini || a >= fin)) continue
            e.removeSpan(s)
            val flag = if (parrafo) Spanned.SPAN_PARAGRAPH else Spanned.SPAN_EXCLUSIVE_INCLUSIVE
            // un span de párrafo mal cortado tira excepción: se pierde ese tramo, no la app
            if (a < ini) runCatching { e.setSpan(copia(s), a, ini, if (parrafo) Spanned.SPAN_PARAGRAPH else Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
            if (b > fin) runCatching { e.setSpan(copia(s), fin, b, flag) }
        }
    }

    private fun marcar(e: Editable, ini: Int, fin: Int, span: Any) =
        e.setSpan(span, ini, fin, if (ini == fin) Spanned.SPAN_INCLUSIVE_INCLUSIVE else Spanned.SPAN_EXCLUSIVE_INCLUSIVE)

    fun tiene(e: Spanned, ini: Int, fin: Int, estilo: Int): Boolean {
        if (ini == fin) return ini > 0 && formatoEn(e, ini - 1).let { if (estilo == Typeface.BOLD) it.b else it.i }
        return (ini until fin).all { formatoEn(e, it).let { f -> if (estilo == Typeface.BOLD) f.b else f.i } }
    }

    /** Para la barra: lo que rige en la selección o, sin selección, en el párrafo. */
    fun tieneEn(ed: EditText, estilo: Int): Boolean = rango(ed).let { (a, b) -> a < b && tiene(ed.text, a, b, estilo) }

    /** La selección; sin selección, el párrafo donde está el cursor. */
    private fun rango(ed: EditText): Pair<Int, Int> {
        val s = ed.selectionStart.coerceAtLeast(0); val f = ed.selectionEnd.coerceAtLeast(0)
        if (s != f) return minOf(s, f) to maxOf(s, f)
        val t = ed.text.toString()
        val ini = if (s == 0) 0 else t.lastIndexOf('\n', s - 1) + 1
        val n = t.indexOf('\n', s)
        return ini to (if (n < 0) t.length else n)
    }

    fun alternar(ed: EditText, estilo: Int) {
        val e = ed.text; val ini = ed.selectionStart; val fin = ed.selectionEnd
        val ya = tiene(e, ini, fin, estilo)
        quitar(e, ini, fin) { it is StyleSpan && (it.style == estilo) }
        if (!ya) marcar(e, ini, fin, StyleSpan(estilo))
    }

    fun normal(ed: EditText) {
        val e = ed.text; val (ini, fin) = rango(ed)
        quitar(e, ini, fin) { it is StyleSpan || it is TypefaceSpan || it is RelativeSizeSpan || it is Subrayado || it is StrikethroughSpan ||
            it is SuperscriptSpan || it is SubscriptSpan || it is ForegroundColorSpan }
    }

    /** Subrayado y tachado: se prenden o se apagan en la selección. */
    fun subrayar(ed: EditText) = alternarSpan(ed, { it is Subrayado }) { Subrayado() }
    fun tachar(ed: EditText) = alternarSpan(ed, { it is StrikethroughSpan }) { StrikethroughSpan() }

    private fun alternarSpan(ed: EditText, es: (Any) -> Boolean, nuevo: () -> Any) {
        val e = ed.text; val ini = ed.selectionStart; val fin = ed.selectionEnd
        val ya = cubre(e, ini, fin, es)
        quitar(e, ini, fin, que = es)
        if (!ya) marcar(e, ini, fin, nuevo())
    }

    private fun cubre(e: Spanned, ini: Int, fin: Int, es: (Any) -> Boolean): Boolean {
        fun en(p: Int) = e.getSpans(p, p + 1, Any::class.java).any { es(it) && e.getSpanStart(it) <= p && e.getSpanEnd(it) > p }
        return if (ini == fin) ini > 0 && en(ini - 1) else (ini until fin).all { en(it) }
    }

    /** "sup", "sub" o null (texto en la línea). */
    fun indice(ed: EditText, tipo: String?) {
        val e = ed.text; val ini = ed.selectionStart; val fin = ed.selectionEnd
        val ya = indiceEn(ed)
        quitar(e, ini, fin) { it is SuperscriptSpan || it is SubscriptSpan || it is Indice }
        if (tipo == null || ya == tipo) return
        marcar(e, ini, fin, if (tipo == "sup") SuperscriptSpan() else SubscriptSpan())
        marcar(e, ini, fin, Indice())
    }

    fun indiceEn(ed: EditText): String? {
        val a = ed.selectionStart; val b = ed.selectionEnd
        val p = if (a < b) a else (a - 1)
        return if (p < 0) null else formatoEn(ed.text, p).ind
    }

    fun subrayadoEn(ed: EditText) = cubre(ed.text, ed.selectionStart, ed.selectionEnd) { it is Subrayado }
    fun tachadoEn(ed: EditText) = cubre(ed.text, ed.selectionStart, ed.selectionEnd) { it is StrikethroughSpan }

    /** null = sin color. */
    fun colorear(ed: EditText, color: Int?) {
        val e = ed.text; val (ini, fin) = rango(ed)
        quitar(e, ini, fin) { it is ForegroundColorSpan }
        if (color != null) marcar(e, ini, fin, ForegroundColorSpan(color))
    }

    fun colorEn(ed: EditText): Int? = muestra(ed)?.let { formatoEn(ed.text, it).color }

    /** Mayúsculas → minúsculas → tipo oración, sobre la selección o la palabra del cursor. */
    fun cambiarCaja(ed: EditText) {
        val e = ed.text; var a = ed.selectionStart; var b = ed.selectionEnd
        val t = e.toString()
        if (a == b) { while (a > 0 && t[a - 1].isLetterOrDigit()) a--; while (b < t.length && t[b].isLetterOrDigit()) b++ }
        if (a >= b) return
        val trozo = t.substring(a, b)
        val nuevo = when {
            trozo == trozo.uppercase() && trozo != trozo.lowercase() -> trozo.lowercase()
            trozo == trozo.lowercase() -> trozo.lowercase().replaceFirstChar { it.uppercase() }
            else -> trozo.uppercase()
        }
        if (nuevo.length != trozo.length) return
        // Mismo largo: se arma el texto nuevo y se le copian los formatos tal cual.
        val selA = ed.selectionStart; val selB = ed.selectionEnd
        val sb = SpannableStringBuilder(t.substring(0, a) + nuevo + t.substring(b))
        for (x in e.getSpans(0, e.length, Any::class.java)) {
            val fl = e.getSpanFlags(x)
            if (fl and Spanned.SPAN_COMPOSING != 0) continue
            runCatching { sb.setSpan(x, e.getSpanStart(x), e.getSpanEnd(x), fl) }
        }
        ed.setText(sb)
        ed.setSelection(selA.coerceAtMost(sb.length), selB.coerceAtMost(sb.length))
    }

    /* ── Sangrías (por párrafo) ── */

    private fun parrafos(ed: EditText): Pair<Int, Int> {
        val t = ed.text.toString()
        val ini = if (ed.selectionStart == 0) 0 else t.lastIndexOf('\n', ed.selectionStart - 1) + 1
        val n = t.indexOf('\n', ed.selectionEnd)
        return ini to (if (n < 0) t.length else n + 1)
    }

    fun sangriaEn(e: Spanned, pos: Int): Sangria? {
        val t = e.toString()
        val ini = if (pos <= 0) 0 else t.lastIndexOf('\n', pos - 1) + 1
        return sangriasDe(e, ini).lastOrNull()
    }

    /** Las sangrías del párrafo que empieza en [ini] (no las del anterior, que terminan ahí). */
    private fun sangriasDe(e: Spanned, ini: Int) = e.getSpans(ini, ini, Sangria::class.java)
        .filter { e.getSpanStart(it) <= ini && (e.getSpanEnd(it) > ini || e.getSpanEnd(it) == e.length) }

    /** Suma o resta un nivel de sangría (2 em) a los párrafos de la selección. */
    fun sangrar(ed: EditText, delta: Int) = cambiarSangria(ed) { Sangria((it.nivel + delta).coerceIn(0, Sangria.MAX), it.primera) }

    /** Sangría de primera línea: se prende o se apaga. */
    fun primeraLinea(ed: EditText) {
        val actual = sangriaEn(ed.text, ed.selectionStart)?.primera ?: false
        cambiarSangria(ed) { Sangria(it.nivel, !actual) }
    }

    private fun cambiarSangria(ed: EditText, f: (Sangria) -> Sangria) {
        val e = ed.text; val t = e.toString()
        val (ini, fin) = parrafos(ed)
        var p = ini
        while (true) {
            val n = t.indexOf('\n', p); val finP = if (n < 0) t.length else n + 1
            val viejo = sangriaEn(e, p) ?: Sangria(0, false)
            for (x in sangriasDe(e, p)) e.removeSpan(x)
            val nuevo = f(viejo)
            if ((nuevo.nivel > 0 || nuevo.primera) && finP > p) runCatching { e.setSpan(nuevo, p, finP, Spanned.SPAN_PARAGRAPH) }
            if (n < 0 || finP >= fin) break
            p = finP
        }
    }

    /** "serif" (la de siempre), "sans-serif" o "monospace". */
    fun fuente(ed: EditText, familia: String) {
        val e = ed.text; val (ini, fin) = rango(ed)
        quitar(e, ini, fin) { it is TypefaceSpan }
        if (familia != "serif") marcar(e, ini, fin, TypefaceSpan(familia))
    }

    /** Pasos de 1,25: −2 (muy chico) … 0 (normal) … 2 (muy grande). */
    fun tamano(ed: EditText, nivel: Int) {
        val e = ed.text; val (ini, fin) = rango(ed)
        quitar(e, ini, fin) { it is RelativeSizeSpan && it !is Indice }
        val n = nivel.coerceIn(-2, 2)
        if (n != 0) marcar(e, ini, fin, RelativeSizeSpan(PASO.pow(n)))
    }

    /** "left", "center", "right" o "justify". */
    fun alinear(ed: EditText, modo: String) {
        val e = ed.text; val t = e.toString()
        val ini = t.lastIndexOf('\n', (ed.selectionStart - 1).coerceAtLeast(0)).let { if (ed.selectionStart == 0) 0 else it + 1 }
        val n = t.indexOf('\n', ed.selectionEnd)
        val fin = if (n < 0) t.length else n + 1
        quitar(e, ini, fin, parrafo = true) { it is AlignmentSpan }
        val span: Any? = when (modo) {
            "center" -> AlignmentSpan.Standard(Layout.Alignment.ALIGN_CENTER)
            "right" -> AlignmentSpan.Standard(Layout.Alignment.ALIGN_OPPOSITE)
            "justify" -> Justificado()
            else -> null
        }
        if (span != null && fin > ini) runCatching { e.setSpan(span, ini, fin, Spanned.SPAN_PARAGRAPH) }
    }

    fun alineacionEn(e: Spanned, pos: Int): String {
        val t = e.toString()
        val ini = if (pos <= 0) 0 else t.lastIndexOf('\n', pos - 1) + 1
        var al = "left"
        for (a in e.getSpans(ini, ini, AlignmentSpan::class.java)) al = when {
            a is Justificado -> "justify"
            a.alignment == Layout.Alignment.ALIGN_CENTER -> "center"
            a.alignment == Layout.Alignment.ALIGN_OPPOSITE -> "right"
            else -> "left"
        }
        return al
    }

    /** ¿Todos los párrafos con texto que no están centrados ni a la derecha están justificados? */
    fun todoJustificado(e: Spanned): Boolean {
        val t = e.toString()
        var ini = 0; var alguno = false
        while (ini <= t.length) {
            var fin = t.indexOf('\n', ini); if (fin < 0) fin = t.length
            if (fin > ini) {
                val a = alineacionEn(e, ini)
                if (a == "left") return false
                if (a == "justify") alguno = true
            }
            if (fin >= t.length) break
            ini = fin + 1
        }
        return alguno
    }

    /** Un carácter representativo de la selección o del párrafo del cursor. */
    private fun muestra(ed: EditText): Int? = rango(ed).let { (a, b) -> if (a < b) a else null }
    fun familiaEn(ed: EditText): String = muestra(ed)?.let { formatoEn(ed.text, it).cara } ?: "serif"
    fun tamanoEn(ed: EditText): Int = muestra(ed)?.let { formatoEn(ed.text, it).tam } ?: 0
}

/** Párrafo justificado. Android no justifica párrafo por párrafo: el editor
 *  justifica todo cuando todos los párrafos de texto corrido lo están. */
class Justificado : AlignmentSpan {
    override fun getAlignment(): Layout.Alignment = Layout.Alignment.ALIGN_NORMAL
}

/** Nota al margen: gris e itálica en el editor. */
class NotaMargen : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
    override fun updateDrawState(tp: android.text.TextPaint) { tp.color = 0xFF8A8A8A.toInt(); tp.textSkewX = -0.2f }
}

/** Lo que queda fuera del foco. */
class Atenuado : android.text.style.CharacterStyle(), android.text.style.UpdateAppearance {
    override fun updateDrawState(tp: android.text.TextPaint) { tp.alpha = 70 }
}

/** «Sin vuelta atrás»: no deja borrar (sí escribir). */
class SinBorrar : android.text.InputFilter {
    override fun filter(source: CharSequence, start: Int, end: Int, dest: Spanned, dstart: Int, dend: Int): CharSequence? =
        if (dend > dstart && end - start < dend - dstart) dest.subSequence(dstart, dend) else null
}

/** Subrayado propio (el del teclado, mientras se compone una palabra, no cuenta). */
class Subrayado : UnderlineSpan()

/** Achica el superíndice y el subíndice; no cuenta como tamaño. */
class Indice : RelativeSizeSpan(0.72f)

/** Sangría de un párrafo: [nivel] × 2 em a la izquierda y, si [primera], 2 em más en la primera línea. */
class Sangria(val nivel: Int, val primera: Boolean) : LeadingMarginSpan {
    companion object { const val EM = 2; const val MAX = 6 }
    override fun getLeadingMargin(first: Boolean): Int {
        val em = (TAM_EM_PX).toInt()
        return em * EM * nivel + (if (first && primera) em * EM else 0)
    }
    override fun drawLeadingMargin(c: Canvas, p: Paint, x: Int, dir: Int, top: Int, baseline: Int, bottom: Int,
                                   text: CharSequence, start: Int, end: Int, first: Boolean, layout: Layout?) {}
}

/** Ancho de 1 em en píxeles en el editor (lo fija la pantalla al crear el cuadro). */
var TAM_EM_PX = 40f

/** EditText que avisa cuando se mueve la selección (para la barra). */
class EditorTexto(ctx: Context) : EditText(ctx) {
    var alMoverSeleccion: (() -> Unit)? = null
    override fun onSelectionChanged(selStart: Int, selEnd: Int) {
        super.onSelectionChanged(selStart, selEnd)
        alMoverSeleccion?.invoke()
    }
}

/** Deshacer y rehacer del editor de notas: fotos del HTML con la selección. */
class Historial {
    private class Foto(val html: String, val a: Int, val b: Int)
    private val atras = ArrayDeque<Foto>()
    private val adelante = ArrayDeque<Foto>()
    private var ultimaTecla = 0L

    private fun foto(ed: EditText) = Foto(Formato.aHtml(ed.text), ed.selectionStart, ed.selectionEnd)

    /** Antes de un cambio de formato. */
    fun antes(ed: EditText) {
        atras.addLast(foto(ed))
        while (atras.size > 100) atras.removeFirst()
        adelante.clear()
    }

    /** Antes de tipear: una foto al empezar cada racha de escritura. */
    fun alTipear(ed: EditText) {
        val ahora = System.currentTimeMillis()
        if (ahora - ultimaTecla > 1500) antes(ed)
        ultimaTecla = ahora
    }

    val puedeDeshacer get() = atras.isNotEmpty()
    val puedeRehacer get() = adelante.isNotEmpty()

    fun deshacer(ed: EditText): Boolean {
        val f = atras.removeLastOrNull() ?: return false
        adelante.addLast(foto(ed)); poner(ed, f); return true
    }

    fun rehacer(ed: EditText): Boolean {
        val f = adelante.removeLastOrNull() ?: return false
        atras.addLast(foto(ed)); poner(ed, f); return true
    }

    fun limpiar() { atras.clear(); adelante.clear(); ultimaTecla = 0L }

    private fun poner(ed: EditText, f: Foto) {
        ed.tag = "cargando"
        ed.setText(Formato.aSpanned(f.html))
        ed.tag = null
        val n = ed.text.length
        ed.setSelection(f.a.coerceIn(0, n), f.b.coerceIn(0, n))
        ultimaTecla = 0L
    }
}
