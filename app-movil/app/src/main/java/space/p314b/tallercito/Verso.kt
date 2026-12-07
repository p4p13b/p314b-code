package space.p314b.tallercito

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/*  Apartado «Verso»: escribir poesía con disposición espacial.

    Cada verso guarda su lugar: a cuántos em del margen arranca (x, de a
    medio em), su alineación, cuántas líneas en blanco tiene arriba (b) y si
    va en itálica. Nada mide sílabas ni sugiere formas.

    Al subir, el poema se vuelve el HTML que ya entiende el taller en modo
    verso: un <p data-verso> por estrofa, versos separados por <br>, la
    sangría con espacios largos (U+2003 = 1 em, U+2002 = ½ em). El taller ve
    data-verso y enciende el modo verso del capítulo (ch.poesia). */

data class Verso(
    val id: String = UUID.randomUUID().toString().take(8),
    val t: String = "",
    val x: Float = 0f,
    val al: String = "left",
    val b: Int = 0,
    val i: Boolean = false,
)

fun Verso.json(): JSONObject = JSONObject().put("id", id).put("t", t).put("x", x.toDouble()).put("al", al).put("b", b).put("i", i)

fun versoDe(o: JSONObject) = Verso(
    o.optString("id").ifEmpty { UUID.randomUUID().toString().take(8) },
    o.optString("t"), o.optDouble("x", 0.0).toFloat(), o.optString("al", "left"), o.optInt("b"), o.optBoolean("i"),
)

object Poema {
    val TOPES = listOf(0f, 2f, 4f, 8f, 12f)
    const val TAB = "  "
    /** Tamaño de la letra del verso en pantalla, en sp. */
    const val TAM = 15f

    fun versosJson(l: List<Verso>) = JSONArray(l.map { it.json() })
    fun versosDe(a: JSONArray?): List<Verso>? = a?.let { (0 until it.length()).map { k -> versoDe(it.getJSONObject(k)) } }
    fun topesJson(l: List<Float>) = JSONArray(l.map { it.toDouble() })
    fun topesDe(a: JSONArray?): List<Float>? = a?.let { (0 until it.length()).map { k -> it.getDouble(k).toFloat() } }

    private fun blancos(x: Float): String {
        val n = x.toInt()
        return " ".repeat(n) + if (x - n >= 0.5f) " " else ""
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun html(vs: List<Verso>): String {
        val sb = StringBuilder()
        var abierto = false
        var alActual = ""
        vs.forEachIndexed { k, v ->
            if (k == 0 || v.b > 0 || v.al != alActual) {
                if (abierto) sb.append("</p>")
                sb.append("<p data-verso=\"1\"")
                if (v.al != "left") sb.append(" style=\"text-align:${v.al}\"")
                sb.append(">")
                repeat((v.b - 1).coerceAtLeast(0)) { sb.append("<br>") }
                abierto = true
                alActual = v.al
            } else sb.append("<br>")
            val linea = (if (v.al == "left") blancos(v.x) else "") + esc(v.t)
            sb.append(if (v.i && v.t.isNotEmpty()) "<i>$linea</i>" else linea)
        }
        if (abierto) sb.append("</p>")
        return sb.toString()
    }

    fun siguiente(topes: List<Float>, x: Float) = topes.sorted().firstOrNull { it > x + 0.01f } ?: (x + 4f)
    fun anterior(topes: List<Float>, x: Float) = topes.sorted().lastOrNull { it < x - 0.01f } ?: 0f
    fun medio(x: Float) = (x * 2).roundToInt() / 2f
}

/* ── Oído: reconocimiento de voz del teléfono, que no se apaga solo ──
   En Android 13 o más nuevo se abre UNA sesión segmentada: el micrófono
   queda abierto y las frases llegan de a trozos, sin cerrarse entre una y
   otra. En teléfonos más viejos (o si el reconocedor no acepta la sesión
   segmentada) se vuelve a abrir después de cada frase, con los sonidos de
   aviso silenciados y esperas que crecen si el reconocedor falla seguido,
   para que no quede abriendo y cerrando. */

class Oido(private val ctx: Context, private val alFinal: (String) -> Unit, private val alParcial: (String) -> Unit) : Escucha {
    override var activo by mutableStateOf(false)
        private set
    override var estado by mutableStateOf("detenido")
    private var sr: SpeechRecognizer? = null
    private val h = Handler(Looper.getMainLooper())
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var segmentado = Build.VERSION.SDK_INT >= 33
    private var sinConexion = true
    private var errores = 0
    private var silenciado = false
    private var abierto = 0L

    fun disponible() = SpeechRecognizer.isRecognitionAvailable(ctx)

    private fun intent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-AR")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, ctx.packageName)
        if (sinConexion) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        if (segmentado && Build.VERSION.SDK_INT >= 33) {
            // La sesión dura hasta 10 minutos de silencio total.
            putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 600_000L)
        } else {
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 8000L)
        }
    }

    /** Los «bip» del reconocedor al abrir y cerrar: callados mientras se dicta. */
    private fun silenciar(on: Boolean) {
        if (on == silenciado) return
        silenciado = on
        val dir = if (on) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE
        listOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM).forEach { st ->
            runCatching { audio.adjustStreamVolume(st, dir, 0) }
        }
    }

    override fun empezar() {
        if (!disponible()) { estado = "este teléfono no tiene reconocimiento de voz"; return }
        activo = true
        errores = 0
        estado = "escuchando"
        silenciar(true)
        escuchar()
    }

    private fun escuchar() {
        if (!activo) return
        if (sr == null) sr = SpeechRecognizer.createSpeechRecognizer(ctx).apply { setRecognitionListener(oyente) }
        abierto = SystemClock.elapsedRealtime()
        runCatching { sr?.startListening(intent()) }.onFailure { volver(800, true) }
    }

    private fun volver(espera: Long, rehacer: Boolean) {
        h.removeCallbacksAndMessages(null)
        h.postDelayed({
            if (rehacer) { runCatching { sr?.destroy() }; sr = null }
            escuchar()
        }, espera)
    }

    override fun detener() {
        activo = false
        estado = "detenido"
        h.removeCallbacksAndMessages(null)
        runCatching { sr?.stopListening() }
        runCatching { sr?.cancel() }
        alParcial("")
        silenciar(false)
    }

    override fun cerrar() {
        detener()
        runCatching { sr?.destroy() }
        sr = null
    }

    private fun llego(b: Bundle?) {
        val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        alParcial("")
        if (t.isNotBlank()) alFinal(t)
        errores = 0
        if (activo) estado = "escuchando"
    }

    private val oyente = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { if (activo) estado = "escuchando" }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let(alParcial)
        }
        // Sesión de una sola frase (teléfonos viejos): llegó el resultado, se vuelve a abrir.
        override fun onResults(results: Bundle?) {
            llego(results)
            if (activo) volver(60, false)
        }
        // Sesión segmentada: cada trozo llega sin cerrar el micrófono.
        override fun onSegmentResults(segmentResults: Bundle) { llego(segmentResults) }
        override fun onEndOfSegmentedSession() { if (activo) volver(60, false) }
        override fun onError(error: Int) {
            if (!activo) return
            val rapido = SystemClock.elapsedRealtime() - abierto < 1500
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { activo = false; estado = "sin permiso de micrófono"; silenciar(false) }
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Silencio: se sigue escuchando, sin cambiar el cartel.
                    errores = 0
                    volver(60, false)
                }
                12, 13 -> { // idioma no disponible sin conexión
                    if (sinConexion) { sinConexion = false; volver(300, true) }
                    else { activo = false; estado = "falta el español en el reconocimiento de voz"; silenciar(false) }
                }
                else -> {
                    errores++
                    // Si la sesión segmentada falla enseguida, este teléfono no la acepta.
                    if (segmentado && rapido && errores >= 2) segmentado = false
                    if (errores > 8) { activo = false; estado = "el micrófono falla (código $error): tocá grabar"; silenciar(false); return }
                    volver((300L * errores).coerceAtMost(3000L), true)
                }
            }
        }
    }
}

/* ── Piezas ── */

@Composable
private fun Ficha(t: String, on: Boolean = false, color: Color? = null, ancho: Boolean = false, alto: Int = 38, tam: Float = 13f, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.heightIn(min = alto.dp).then(if (ancho) Modifier else Modifier.width(42.dp))
            .border(1.dp, if (on) (color ?: c.red) else c.rule)
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Mono(t, tam.sp, if (on) (color ?: c.red) else (color ?: c.soft)) }
}

@Composable
private fun estiloVerso(v: Verso, color: Color) = TextStyle(
    color = color, fontSize = Poema.TAM.sp, fontFamily = Garamond, lineHeight = (Poema.TAM * 1.45f).sp,
    fontStyle = if (v.i) FontStyle.Italic else FontStyle.Normal,
    textAlign = when (v.al) { "center" -> TextAlign.Center; "right" -> TextAlign.End; else -> TextAlign.Start },
)

/** Regla con los topes de tabulación: tocar agrega un tope (de a medio em) o quita el que está cerca. */
@Composable
private fun Regla(ed: Edicion, emPx: Float) {
    val col = c
    Box(
        Modifier.fillMaxWidth().height(24.dp)
            .pointerInput(emPx) {
                detectTapGestures { p ->
                    val em = Poema.medio(p.x / emPx)
                    val cerca = ed.topes.firstOrNull { abs(it - em) <= 0.5f }
                    ed.topes = if (cerca != null) ed.topes - cerca else (ed.topes + em).sorted()
                    ed.sucio = true
                }
            }
            .drawBehind {
                drawLine(col.rule, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), 2f)
                var x = 0f
                var k = 0
                while (x < size.width) {
                    val alto = if (k % 2 == 0) 8f else 4f
                    drawLine(col.ghost, Offset(x, size.height - alto), Offset(x, size.height), 1f)
                    x += emPx / 2; k++
                }
                ed.topes.forEach { t ->
                    val px = t * emPx
                    val p = Path().apply { moveTo(px - 12f, size.height); lineTo(px + 12f, size.height); lineTo(px, size.height - 20f); close() }
                    drawPath(p, col.amb)
                }
            },
    )
}

/* ── Editor espacial ── */

@Composable
fun ColumnScope.EditorVerso(est: Estado, ed: Edicion) {
    val ctxVerso = androidx.compose.ui.platform.LocalContext.current
    val versos = ed.versos ?: return
    val col = c
    val dens = LocalDensity.current
    val emPx = with(dens) { Poema.TAM.sp.toPx() }
    val emDp = with(dens) { Poema.TAM.sp.toDp() }
    val lineaDp = with(dens) { (Poema.TAM * 1.45f).sp.toDp() }
    val medidor = rememberTextMeasurer()
    val focos = remember { mutableMapOf<String, FocusRequester>() }
    var enfocar by remember { mutableStateOf<String?>(null) }
    var cursor by remember { mutableStateOf(0) }
    LaunchedEffect(enfocar) { enfocar?.let { id -> runCatching { focos[id]?.requestFocus() }; enfocar = null } }

    val sel = ed.sel.coerceIn(0, versos.lastIndex)
    fun cambiar(k: Int = sel, f: (Verso) -> Verso) { if (k in versos.indices) { versos[k] = f(versos[k]); ed.sucio = true; ed.tocado = System.currentTimeMillis() } }
    fun anchoEm(v: Verso): Float = medidor.measure(v.t, TextStyle(fontSize = Poema.TAM.sp, fontFamily = Garamond,
        fontStyle = if (v.i) FontStyle.Italic else FontStyle.Normal)).size.width / emPx

    Arriba2("← principal", "verso · borrador", { ed.volcar(); est.pedirVolver() })
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        BasicTextField(
            ed.titulo, { ed.titulo = it; ed.sucio = true },
            Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
            textStyle = TextStyle(color = c.ink, fontSize = 22.sp, fontFamily = Garamond, fontStyle = FontStyle.Italic),
            singleLine = true, cursorBrush = SolidColor(c.red),
            decorationBox = { inner -> Box { if (ed.titulo.isEmpty()) Serif("Título", 22.sp, c.ghost, italic = true); inner() } },
        )
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Ficha("ancho: ${if (ed.anchoSitio) "sitio" else "celular"}", ed.anchoSitio, ancho = true, alto = 32, tam = 11f) { ed.anchoSitio = !ed.anchoSitio }
            Ficha("rejilla", ed.rejilla, c.amb, ancho = true, alto = 32, tam = 11f) { ed.rejilla = !ed.rejilla }
            Box(Modifier.weight(1f))
            Ficha("● dictar", true, ancho = true, alto = 32, tam = 11f) { ed.volcar(); est.pantalla = Pantalla.DICTAR }
        }
        val anchoHoja = if (ed.anchoSitio) 640.dp else (LocalConfiguration.current.screenWidthDp - 32).dp
        Box(Modifier.weight(1f).fillMaxWidth().horizontalScroll(rememberScrollState())) {
            Column(Modifier.width(anchoHoja)) {
                Regla(ed, emPx)
                Mono("topes: " + ed.topes.joinToString(" ") { if (it % 1f == 0f) it.toInt().toString() else it.toString() } + " em · tocá la regla para poner o sacar", 9.sp, c.ghost,
                    modifier = Modifier.padding(vertical = 3.dp))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                        .drawBehind {
                            if (ed.rejilla) {
                                var x = 0f
                                while (x < size.width) { drawLine(col.amb.copy(alpha = 0.14f), Offset(x, 0f), Offset(x, size.height), 1f); x += emPx / 2 }
                            }
                            val bx = size.width - 1f
                            drawLine(col.rule, Offset(bx, 0f), Offset(bx, size.height), 1f)
                        }
                        .padding(bottom = 80.dp),
                ) {
                    versos.forEachIndexed { k, v ->
                        key(v.id) {
                            val fr = focos.getOrPut(v.id) { FocusRequester() }
                            var tfv by remember { mutableStateOf(TextFieldValue(v.t, TextRange(v.t.length))) }
                            if (tfv.text != v.t) tfv = TextFieldValue(v.t, TextRange(v.t.length))
                            Box(Modifier.fillMaxWidth().padding(top = lineaDp * v.b)
                                .background(if (k == sel) col.red.copy(alpha = 0.08f) else Color.Transparent)) {
                                BasicTextField(
                                    tfv,
                                    { nv ->
                                        val n = nv.text.indexOf('\n')
                                        if (n >= 0) {
                                            val antes = nv.text.substring(0, n)
                                            val despues = nv.text.substring(n + 1).replace("\n", " ")
                                            versos[k] = v.copy(t = antes)
                                            val nuevo = Verso(t = despues, x = v.x, al = v.al, i = v.i)
                                            versos.add(k + 1, nuevo)
                                            ed.sel = k + 1
                                            enfocar = nuevo.id
                                        } else {
                                            tfv = nv
                                            cursor = nv.selection.start
                                            if (nv.text != v.t) versos[k] = v.copy(t = nv.text)
                                        }
                                        ed.sucio = true
                                    },
                                    Modifier.fillMaxWidth()
                                        .padding(start = if (v.al == "left") emDp * v.x else 0.dp)
                                        .focusRequester(fr)
                                        .onFocusChanged { if (it.isFocused) { ed.sel = k; cursor = tfv.selection.start } }
                                        .onPreviewKeyEvent { e ->
                                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                            when {
                                                e.key == Key.Tab -> {
                                                    cambiar(k) { it.copy(x = if (e.isShiftPressed) Poema.anterior(ed.topes, it.x) else Poema.siguiente(ed.topes, it.x), al = "left") }
                                                    true
                                                }
                                                e.key == Key.Backspace && k > 0 && tfv.selection.start == 0 && tfv.selection.end == 0 -> {
                                                    val prev = versos[k - 1]
                                                    versos[k - 1] = prev.copy(t = prev.t + v.t)
                                                    versos.removeAt(k)
                                                    ed.sel = k - 1
                                                    enfocar = prev.id
                                                    ed.sucio = true
                                                    true
                                                }
                                                else -> false
                                            }
                                        },
                                    textStyle = estiloVerso(v, c.ink),
                                    cursorBrush = SolidColor(c.red),
                                    decorationBox = { inner ->
                                        Box(Modifier.fillMaxWidth(), contentAlignment = when (v.al) { "center" -> Alignment.TopCenter; "right" -> Alignment.TopEnd; else -> Alignment.TopStart }) {
                                            if (v.t.isEmpty() && versos.size == 1) Serif("Escribí. Enter: verso nuevo.", Poema.TAM.sp, c.ghost)
                                            inner()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    // Herramientas del verso elegido
    val vs = versos[sel]
    Linea()
    Column(Modifier.fillMaxWidth().background(c.bg2).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Mono("verso ${sel + 1} · a ${if (vs.x % 1f == 0f) vs.x.toInt() else vs.x} em · ${mapOf("left" to "izquierda", "center" to "centro", "right" to "derecha")[vs.al]}" +
            if (vs.b > 0) " · ${vs.b} blanco${if (vs.b > 1) "s" else ""} arriba" else "", 10.sp, c.muted)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Ficha("⇤") { cambiar { it.copy(x = Poema.anterior(ed.topes, it.x), al = "left") } }
            Ficha("‹") { cambiar { it.copy(x = (it.x - 0.5f).coerceAtLeast(0f), al = "left") } }
            Ficha("›") { cambiar { it.copy(x = it.x + 0.5f, al = "left") } }
            Ficha("⇥") { cambiar { it.copy(x = Poema.siguiente(ed.topes, it.x), al = "left") } }
            Ficha("↳") { if (sel > 0) { val p = versos[sel - 1]; cambiar { it.copy(x = Poema.medio(p.x + anchoEm(p)), al = "left") } } }
            Ficha("↕ ${vs.b}", vs.b > 0, ancho = true) { cambiar { it.copy(b = (it.b + 1) % 4) } }
            Ficha("⇥ adentro", ancho = true, color = c.amb) {
                cambiar { val p = cursor.coerceIn(0, it.t.length); it.copy(t = it.t.substring(0, p) + Poema.TAB + it.t.substring(p)) }
                enfocar = vs.id
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Ficha("izq", vs.al == "left", ancho = true) { cambiar { it.copy(al = "left") } }
            Ficha("centro", vs.al == "center", ancho = true) { cambiar { it.copy(al = "center") } }
            Ficha("der", vs.al == "right", ancho = true) { cambiar { it.copy(al = "right") } }
            Ficha("I", vs.i) { cambiar { it.copy(i = !it.i) } }
            Ficha("✕ verso", ancho = true, color = c.red) {
                if (versos.size > 1) { versos.removeAt(sel); ed.sel = (sel - 1).coerceAtLeast(0); ed.sucio = true }
                else cambiar { it.copy(t = "") }
            }
        }
    }
    val lector = remember { Lector(ctxVerso) }
    DisposableEffect(Unit) { onDispose { lector.cerrar() } }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Mono(if (lector.hablando) "■ parar" else "▷ escuchar", 11.sp, c.red, mayus = true, modifier = Modifier.clickable {
            if (lector.hablando) lector.parar() else lector.leer(versos.map { it.t }.filter { !it.trimStart().startsWith("%") })
        }.padding(vertical = 6.dp))
        Mono("versiones", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { lector.parar(); ed.volcar(); est.pantalla = Pantalla.VERSIONES }.padding(vertical = 6.dp))
        Mono("audios", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { lector.parar(); est.audiosDe = ed.base.id; est.pantalla = Pantalla.AUDIOS }.padding(vertical = 6.dp))
        Mono("exportar", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { ed.volcar(); est.exportando = est.armar(ed) }.padding(vertical = 6.dp))
        Mono("% = nota al margen", 11.sp, c.ghost, mayus = true, modifier = Modifier.padding(vertical = 6.dp))
    }
    Abajo2 {
        Mono(if (ed.sucio) "guardando…" else "guardado", 10.sp, if (ed.sucio) c.amb else c.muted, mayus = true, modifier = Modifier.weight(1f))
        Boton("siguiente →") { lector.parar(); ed.volcar(); est.pantalla = Pantalla.DESTINO }
    }
}

/* ── Dictar: la voz escribe, los dedos cortan y ubican ── */

private val OTROS = listOf(";", ":", "¿", "?", "¡", "!", "—", "…")

private fun palabras(s: String) = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Lo que queda de t después de quitar las primeras palabras que ya se asentaron. */
private fun quitarPrefijo(t: String, p: String): String {
    val pp = palabras(p)
    if (pp.isEmpty()) return t.trim()
    val tt = palabras(t)
    return tt.drop(pp.size.coerceAtMost(tt.size)).joinToString(" ")
}

private fun pegar(base: String, nuevo: String): String {
    if (nuevo.isBlank()) return base
    val sinEspacio = base.isEmpty() || base.endsWith(" ") || base.endsWith(" ") || base.endsWith(" ") || base.endsWith("¿") || base.endsWith("¡")
    return base + (if (sinEspacio) "" else " ") + nuevo.trim()
}

@Composable
fun ColumnScope.Dictar(est: Estado, ed: Edicion) {
    val versos = ed.versos ?: return
    val ctx = LocalContext.current
    val vista = LocalView.current
    val dens = LocalDensity.current
    val emPx = with(dens) { Poema.TAM.sp.toPx() }
    val emDp = with(dens) { Poema.TAM.sp.toDp() }
    val lineaDp = with(dens) { (Poema.TAM * 1.45f).sp.toDp() }
    val medidor = rememberTextMeasurer()
    var parcial by remember { mutableStateOf("") }
    var consumido by remember { mutableStateOf("") }
    var gesto by remember { mutableStateOf("tocá mientras decís") }
    var otro by remember { mutableStateOf(0) }
    var ultimoToque by remember { mutableLongStateOf(0L) }
    val historial = remember { mutableStateListOf<List<Verso>>() }

    fun ultimo() = versos.lastIndex
    fun guardarHist() { historial.add(versos.toList()); if (historial.size > 40) historial.removeAt(0) }
    fun cambiarUltimo(f: (Verso) -> Verso) { versos[ultimo()] = f(versos[ultimo()]); ed.sucio = true }
    /** Pasa al verso lo que se oyó hasta ahora, antes de un gesto. */
    fun asentar() {
        val nuevo = quitarPrefijo(parcial, consumido)
        if (nuevo.isNotBlank()) { cambiarUltimo { it.copy(t = pegar(it.t, nuevo)) }; consumido = parcial }
    }
    val oido = remember {
        crearEscucha(ctx, ed.base.id,
            alFinal = { t ->
                val resto = quitarPrefijo(t, consumido)
                consumido = ""
                if (resto.isNotBlank()) cambiarUltimo { it.copy(t = pegar(it.t, resto)) }
            },
            alParcial = { parcial = it },
        )
    }
    DisposableEffect(Unit) {
        vista.keepScreenOn = true
        onDispose { vista.keepScreenOn = false; oido.cerrar() }
    }
    LaunchedEffect(Unit) { est.pedirMicrofono { ok -> if (ok) oido.empezar() else oido.estado = "sin permiso de micrófono" } }

    fun anchoEm(v: Verso): Float = medidor.measure(v.t, TextStyle(fontSize = Poema.TAM.sp, fontFamily = Garamond,
        fontStyle = if (v.i) FontStyle.Italic else FontStyle.Normal)).size.width / emPx

    fun hacer(g: String) {
        val u = versos[ultimo()]
        when (g) {
            "toque" -> { asentar(); guardarHist(); versos.add(Verso(x = u.x)); gesto = "verso nuevo" }
            "doble" -> { cambiarUltimo { it.copy(b = it.b + 1) }; gesto = "estrofa" }
            "der" -> { guardarHist(); cambiarUltimo { it.copy(x = Poema.siguiente(ed.topes, it.x), al = "left") }; gesto = "→ tope ${Poema.siguiente(ed.topes, u.x)} em" }
            "izq" -> { guardarHist(); cambiarUltimo { it.copy(x = Poema.anterior(ed.topes, it.x), al = "left") }; gesto = "← tope ${Poema.anterior(ed.topes, u.x)} em" }
            "abajo" -> { asentar(); guardarHist(); val w = versos[ultimo()]; versos.add(Verso(x = Poema.medio(w.x + anchoEm(w)))); gesto = "escalón" }
            "arriba" -> { asentar(); guardarHist(); cambiarUltimo { it.copy(t = it.t.replace(Regex("\\s*\\S+\\s*$"), "")) }; gesto = "palabra borrada" }
            "largo" -> { if (oido.activo) { asentar(); oido.detener() } else oido.empezar(); gesto = if (oido.activo) "sigo escuchando" else "micrófono detenido" }
            "tab" -> { asentar(); guardarHist(); cambiarUltimo { it.copy(t = it.t.trimEnd(' ') + Poema.TAB) }; gesto = "⇥ dentro del verso" }
            "destab" -> { guardarHist(); cambiarUltimo { it.copy(t = it.t.trimEnd(' ', ' ')) }; gesto = "tab quitado" }
            "deshacer" -> if (historial.isNotEmpty()) {
                val h = historial.removeAt(historial.lastIndex)
                versos.clear(); versos.addAll(h); ed.sucio = true; gesto = "deshecho"
            }
            else -> if (g.startsWith("signo")) {
                val s = g.removePrefix("signo")
                asentar(); guardarHist()
                cambiarUltimo { it.copy(t = if (s == "¿" || s == "¡") pegar(it.t, s) else it.t.trimEnd(' ') + s) }
                gesto = "signo $s"
            }
        }
    }

    Arriba2("← escribir", oido.estado, { asentar(); oido.cerrar(); est.pantalla = Pantalla.VERSO },
        if (oido.activo) c.red else c.muted)
    // El poema, con su disposición
    val scroll = rememberScrollState()
    LaunchedEffect(versos.size, versos.lastOrNull()?.t, parcial) { scroll.animateScrollTo(scroll.maxValue) }
    val gris = c.ghost
    val rojo = c.red
    Column(Modifier.fillMaxWidth().weight(0.9f).verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 10.dp)) {
        versos.forEachIndexed { k, v ->
            val esUlt = k == versos.lastIndex
            val resto = if (esUlt) quitarPrefijo(parcial, consumido) else ""
            val texto = buildAnnotatedString {
                append(v.t)
                if (resto.isNotBlank()) withStyle(SpanStyle(color = gris)) { append((if (v.t.isEmpty()) "" else " ") + resto) }
                if (esUlt && oido.activo) withStyle(SpanStyle(color = rojo)) { append(" ▍") }
            }
            BasicText(
                texto,
                Modifier.fillMaxWidth().padding(top = lineaDp * v.b).padding(start = if (v.al == "left") emDp * v.x else 0.dp).heightIn(min = lineaDp),
                style = estiloVerso(v, if (esUlt) c.ink else c.soft),
            )
        }
    }
    Linea()
    // Superficie de gestos
    Box(
        Modifier.fillMaxWidth().weight(1f).padding(12.dp).border(1.dp, c.rule).background(c.bg2)
            .pointerInput(Unit) {
                val umbral = 40.dp.toPx()
                awaitEachGesture {
                    val d = awaitFirstDown(requireUnconsumed = false)
                    val t0 = System.currentTimeMillis()
                    val p0 = d.position
                    var fin = p0
                    var dos = false
                    var c0: Offset? = null
                    var c1: Offset? = null
                    while (true) {
                        val ev = awaitPointerEvent()
                        val apretados = ev.changes.filter { it.pressed }
                        if (apretados.size >= 2) {
                            dos = true
                            val cx = apretados.map { it.position.x }.average().toFloat()
                            val cy = apretados.map { it.position.y }.average().toFloat()
                            if (c0 == null) c0 = Offset(cx, cy)
                            c1 = Offset(cx, cy)
                        }
                        ev.changes.firstOrNull { it.id == d.id }?.let { if (it.pressed) fin = it.position }
                        ev.changes.forEach { it.consume() }
                        if (apretados.isEmpty()) break
                    }
                    if (dos) {
                        val dx = (c1?.x ?: 0f) - (c0?.x ?: 0f)
                        hacer(if (dx > umbral) "tab" else if (dx < -umbral) "destab" else "deshacer")
                        return@awaitEachGesture
                    }
                    val dx = fin.x - p0.x
                    val dy = fin.y - p0.y
                    val dt = System.currentTimeMillis() - t0
                    when {
                        abs(dx) > umbral || abs(dy) > umbral ->
                            hacer(if (abs(dx) > abs(dy)) (if (dx > 0) "der" else "izq") else (if (dy > 0) "abajo" else "arriba"))
                        dt > 550 -> hacer("largo")
                        else -> {
                            val ahora = System.currentTimeMillis()
                            if (ahora - ultimoToque < 320) { ultimoToque = 0L; hacer("doble") } else { ultimoToque = ahora; hacer("toque") }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Serif(gesto, 20.sp, c.soft, italic = true)
            listOf(
                "toque · verso nuevo" to "doble · estrofa",
                "→ · próximo tope" to "← · tope anterior",
                "↓ · escalón" to "↑ · borra palabra",
                "mantener · micrófono" to "2 dedos · deshacer",
                "2 dedos → · tab adentro" to "2 dedos ← · quita tab",
            ).forEach { (a, b) ->
                Row(Modifier.width(300.dp)) { Mono(a, 10.sp, c.muted, modifier = Modifier.weight(1f)); Mono(b, 10.sp, c.muted, modifier = Modifier.weight(1f)) }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Ficha("⇥ adentro", ancho = true, color = c.amb, alto = 52, tam = 12f, modifier = Modifier.weight(1.3f)) { hacer("tab") }
        Ficha(",", ancho = true, alto = 52, tam = 22f, modifier = Modifier.weight(1f)) { hacer("signo,") }
        Ficha(".", ancho = true, alto = 52, tam = 22f, modifier = Modifier.weight(1f)) { hacer("signo.") }
        Ficha(OTROS[otro] + " ↻", ancho = true, alto = 52, tam = 16f, modifier = Modifier.weight(1f)) { hacer("signo" + OTROS[otro]); otro = (otro + 1) % OTROS.size }
    }
    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Mono("el micrófono no se apaga solo · la pantalla queda prendida", 9.sp, c.ghost, modifier = Modifier.weight(1f))
        Boton(if (oido.activo) "■ detener" else "● grabar", primario = !oido.activo) {
            if (oido.activo) { asentar(); oido.detener() } else oido.empezar()
        }
    }
}

/* Barras propias (las de Pantallas.kt son privadas). */
@Composable
private fun Arriba2(izq: String, der: String, alIzq: () -> Unit, derColor: Color = c.muted) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Mono(izq, 14.sp, c.muted, modifier = Modifier.clickable(onClick = alIzq))
        Box(Modifier.weight(1f))
        Mono(der, 10.sp, derColor, mayus = true)
    }
    Linea()
}

@Composable
private fun Abajo2(contenido: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
    Linea()
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = contenido)
}
