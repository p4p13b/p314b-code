package space.p314b.tallercito

import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.Layout
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.launch
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal val FECHA = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.systemDefault())
internal fun fecha(iso: String) = runCatching { FECHA.format(Instant.parse(iso)) }.getOrDefault("")
internal fun sinTildes(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

@Composable
fun App(est: Estado, atras: () -> Unit) {
    Column(Modifier.fillMaxSize().imePadding()) {
        when (est.pantalla) {
            Pantalla.PRINCIPAL -> Principal(est)
            Pantalla.EDITOR -> est.ed?.let { Editor(est, it) } ?: Principal(est)
            Pantalla.VISTA -> est.ed?.let { Vista(est, it) } ?: Principal(est)
            Pantalla.DESTINO -> est.ed?.let { DestinoPantalla(est, it) } ?: Principal(est)
            Pantalla.VINCULAR -> Vincular(est)
            Pantalla.VERSO -> est.ed?.let { EditorVerso(est, it) } ?: Principal(est)
            Pantalla.DICTAR -> est.ed?.let { Dictar(est, it) } ?: Principal(est)
            Pantalla.VERSIONES -> est.ed?.let { Versiones(est, it) } ?: Principal(est)
            Pantalla.SEMILLERO -> Semillero(est)
            Pantalla.AJUSTES -> AjustesPantalla(est)
            Pantalla.AUDIOS -> AudiosPantalla(est)
            Pantalla.CORPUS -> CorpusPantalla(est)
            Pantalla.ANCLA -> est.ed?.let { AnclaPantalla(est, it) } ?: Principal(est)
            Pantalla.ESQUEMA -> est.ed?.let { EsquemaPantalla(est, it) } ?: Principal(est)
        }
    }
    // Guardado continuo: cada 3 segundos, si hubo cambios.
    LaunchedEffect(est.ed) {
        // Guarda en una pausa al escribir (1,5 s sin teclas) o, si no hay pausa, cada 20 s.
        while (est.ed != null) {
            delay(1000)
            val e = est.ed ?: break
            val ahora = System.currentTimeMillis()
            if (e.sucio && (ahora - e.tocado > 1500 || ahora - e.guardadoEn > 20000)) est.autoguardar()
        }
    }
    DialogoCompartido(est)
    DialogoExportar(est)
    if (est.confirmarVolver) {
        Dialogo(
            "¿Querés descartar el contenido?",
            "Hay cambios sin guardar" + (est.ed?.titulo?.takeIf { it.isNotBlank() }?.let { " en «$it»" } ?: "") + ". Si volvés ahora, se pierden.",
            listOf(
                opcion("guardar y volver", true) { est.confirmarVolver = false; est.aviso = est.guardar() ?: "✓ borrador guardado" },
                opcion("descartar", false) { est.confirmarVolver = false; est.cerrarEdicion() },
                opcion("seguir editando", false) { est.confirmarVolver = false },
            ),
        ) { est.confirmarVolver = false }
    }
}

private fun opcion(t: String, primario: Boolean, f: () -> Unit): Triple<String, Boolean, () -> Unit> = Triple(t, primario, f)

/* ── Barra de arriba ── */

@Composable
internal fun Arriba(izq: String, der: String, derColor: Color = c.muted, alIzq: (() -> Unit)? = null, alDer: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (alIzq != null) Mono(izq, 14.sp, c.muted, modifier = Modifier.clickable(onClick = alIzq))
        else Row {
            Mono("p314b ", 14.sp, c.ink, peso = androidx.compose.ui.text.font.FontWeight.Medium)
            Mono("· ", 14.sp, c.red)
            Mono("tallercito", 14.sp, c.ink, peso = androidx.compose.ui.text.font.FontWeight.Medium)
        }
        Box(Modifier.weight(1f))
        Mono(der, 10.sp, derColor, mayus = true, modifier = if (alDer != null) Modifier.clickable(onClick = alDer) else Modifier)
    }
    Linea()
}

@Composable
internal fun Abajo(contenido: @Composable RowScope.() -> Unit) {
    Linea()
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = contenido)
}

/* ── A · Pantalla principal ── */

@Composable
fun ColumnScope.Principal(est: Estado) {
    val alcance = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var filtro by remember { mutableStateOf("todos") }
    var buscar by remember { mutableStateOf("") }
    val estadoRed = when {
        est.llave == null -> "vincular ›"
        est.enLinea -> "● en línea"
        else -> "● sin conexión"
    }
    Arriba("", estadoRed, if (est.llave == null) c.red else if (est.enLinea) c.ok else c.amb, alDer = { est.pantalla = Pantalla.VINCULAR })
    // Dos modos: «taller» (textos que bajan del sitio y borradores de texto o
    // nota, que van a la bandeja) y «estrellas y poemas» (las estrellas van
    // directo al sitio como «no teología»).
    val cielo = est.ajustes.modo == "cielo"
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Hueco(12)
        Row(Modifier.fillMaxWidth().border(1.dp, c.rule)) {
            listOf("taller" to "taller · textos y notas", "cielo" to "estrellas y poemas").forEach { (m, t) ->
                val on = est.ajustes.modo == m
                Box(Modifier.weight(1f).background(if (on) c.ink else Color.Transparent)
                    .clickable { est.cambiarModo(m); filtro = "todos"; menu = false }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Mono(t, 11.sp, if (on) c.bg else c.muted, mayus = true)
                }
            }
        }
        Hueco(12)
        Row(Modifier.fillMaxWidth().border(1.dp, c.red).clickable { menu = !menu }.padding(14.dp)) {
            Mono("＋ nuevo", 12.sp, c.red, mayus = true)
            Box(Modifier.weight(1f))
            Mono(if (menu) "▴" else "▾", 12.sp, c.red)
        }
        if (menu) {
            if (cielo) {
                Crear("Nueva estrella · prosa") { menu = false; est.nuevaEstrella(verso = false) }
                Crear("Nueva estrella · verso") { menu = false; est.nuevaEstrella(verso = true) }
                Crear("Nuevo poema · Verso (borrador)") { menu = false; est.nuevoPoema() }
            } else {
                Crear("Nuevo borrador · Nota") { menu = false; est.nuevo() }
            }
            Row(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.rule).clickable { menu = false; est.pantalla = Pantalla.SEMILLERO }.padding(14.dp)) {
                Serif("Semillero · ${est.semillas.size}", 17.sp, c.soft, italic = true)
                Box(Modifier.weight(1f))
                Mono("→", 13.sp, c.muted)
            }
            Row(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.rule).clickable { menu = false; est.pantalla = Pantalla.CORPUS }.padding(14.dp)) {
                Serif("Tus textos · leer y citar", 17.sp, c.soft, italic = true)
                Box(Modifier.weight(1f))
                Mono("→", 13.sp, c.muted)
            }
            Row(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.rule).clickable { menu = false; est.pantalla = Pantalla.AJUSTES }.padding(14.dp)) {
                Serif("Ajustes · dictado, audios, carpeta", 17.sp, c.soft, italic = true)
                Box(Modifier.weight(1f))
                Mono("→", 13.sp, c.muted)
            }
            Row(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.rule).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Mono("respaldo", 11.sp, c.muted, mayus = true, modifier = Modifier.weight(1f))
                Mono("guardar ↓", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { menu = false; est.pedirExportar() }.padding(6.dp))
                Mono("traer ↑", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { menu = false; est.pedirImportar() }.padding(6.dp))
            }
        }
        est.aviso?.let {
            Hueco(10)
            Row(Modifier.fillMaxWidth().border(1.dp, c.amb).clickable { est.aviso = null }.padding(10.dp)) {
                Mono(it, 12.sp, c.amb, modifier = Modifier.weight(1f))
                Mono("×", 13.sp, c.amb)
            }
        }
        Hueco(16)
        val delModo = est.borradores.filter { it.delCielo == cielo }
        Mono((if (cielo) "estrellas y poemas en el celular · " else "borradores en el celular · ") + delModo.size + (delModo.count { it.porSubir }.takeIf { it > 0 }?.let { " · $it en cola" } ?: ""), 10.sp, mayus = true)
        Hueco(6)
        Box(Modifier.fillMaxWidth().border(1.dp, c.rule).padding(horizontal = 10.dp, vertical = 8.dp)) {
            BasicTextField(buscar, { buscar = it }, Modifier.fillMaxWidth(), singleLine = true,
                textStyle = TextStyle(color = c.ink, fontSize = 15.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                decorationBox = { inner -> Box { if (buscar.isEmpty()) Serif("buscar en todos los borradores…", 15.sp, c.ghost, italic = true); inner() } })
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            ((if (cielo) listOf("todos", "estrellas", "verso", "en cola") else listOf("todos", "notas", "copias", "en cola")) + delModo.map { it.cuaderno }.filter { it.isNotBlank() }.distinct().map { "▣ $it" }).forEach { f ->
                Mono(f, 10.sp, if (filtro == f) c.red else c.ghost, mayus = true, modifier = Modifier.clickable { filtro = f }.padding(horizontal = 8.dp, vertical = 8.dp))
            }
        }
        if (delModo.isEmpty()) {
            Hueco(24)
            Serif(if (cielo) "Ninguna estrella ni poema por ahora. Las estrellas van directo al sitio cuando las subís; los poemas que no son estrella entran a la bandeja como borrador."
                else "Nada por ahora. Todo lo que escribas queda guardado acá hasta que lo subas.", 15.sp, c.muted)
        }
        LazyColumn(Modifier.weight(1f)) {
            val q = sinTildes(buscar.trim())
            val visibles = delModo.filter { b ->
                when (filtro) {
                    "estrellas" -> b.estrella
                    "notas" -> !b.esPoema && !b.esCopia
                    "verso" -> b.esPoema
                    "copias" -> b.esCopia
                    "en cola" -> b.porSubir
                    "todos" -> true
                    else -> b.cuaderno == filtro.removePrefix("▣ ")
                } && (q.isEmpty() || sinTildes(b.titulo + " " + parrafosDe(b).joinToString(" ")).contains(q))
            }
            items(visibles, key = { it.id }) { b ->
                val on = b.id in est.seleccion
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { est.abrir(b) }) {
                        Serif(b.titulo.ifBlank { "(sin título)" }, 18.sp, c.ink, italic = true)
                        Hueco(4)
                        val pal = b.partes.sumOf { Formato.palabras(it.html) }
                        val dest = when (b.destino.tipo) {
                            "existente" -> "→ suma a «${b.destino.titulo}»"
                            "copia" -> "copia del taller"
                            else -> null
                        }
                        val partes = if (b.partes.size > 1) "${b.partes.size} partes" else null
                        val poema = b.versos?.let { vs -> "verso · ${vs.count { it.t.isNotBlank() }} versos" }
                        Mono(listOfNotNull(if (b.porSubir) "↑ en cola" else null, if (b.estrella) "★ estrella" else null, if (b.nocturno) "horario protegido" else null, b.cuaderno.takeIf { it.isNotBlank() }?.let { "▣ $it" }, poema, dest, partes, "modificado ${fecha(b.modificado)}", "$pal pal.").joinToString(" · "), 11.sp,
                            if (b.esCopia) c.amb else c.muted)
                    }
                    Ancho(10)
                    Interruptor(on) { if (on) est.seleccion.remove(b.id) else est.seleccion.add(b.id) }
                }
                Linea()
            }
        }
    }
    val n = est.seleccion.size
    Mono(
        when {
            !est.enLinea -> "Sin conexión: lo que pongas en la cola sale solo cuando vuelva."
            cielo -> "Las estrellas van directo al sitio, publicadas, como no teología. Los poemas que no son estrella entran a la bandeja como borrador."
            else -> "Entran a la bandeja como borrador. No se publica nada."
        },
        11.sp, if (est.enLinea) c.muted else c.amb, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
    Abajo {
        Boton("descartar${if (n > 0) " $n" else ""}", Modifier, primario = false, habilitado = n > 0, color = c.red) {
            est.pedirDesbloqueo("Descartar $n borrador${if (n == 1) "" else "es"}") { est.descartarSeleccion() }
        }
        Boton(
            when {
                est.ocupado -> "subiendo…"
                est.llave == null -> "vincular para subir"
                !est.enLinea -> "a la cola${if (n > 0) " $n" else ""} ↑"
                cielo -> "subir${if (n > 0) " $n" else ""} ↑"
                else -> "subir${if (n > 0) " $n" else ""} a la bandeja ↑"
            },
            Modifier.weight(1f),
            habilitado = !est.ocupado && (est.llave == null || n > 0),
        ) {
            when {
                est.llave == null -> est.pantalla = Pantalla.VINCULAR
                !est.enLinea -> est.encolar()
                else -> alcance.launch { est.subir() }
            }
        }
    }
}

/** Una opción de «＋ nuevo». */
@Composable
private fun Crear(t: String, alTocar: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.red).clickable(onClick = alTocar).padding(14.dp)) {
        Serif(t, 17.sp, c.ink, italic = true)
        Box(Modifier.weight(1f))
        Mono("→", 13.sp, c.red)
    }
}

/* ── B · Editor ── */

@Composable
fun ColumnScope.Editor(est: Estado, ed: Edicion) {
    var tick by remember { mutableIntStateOf(0) }
    // Dictado en la nota: lo que se oye entra donde está el cursor.
    val ctx = LocalContext.current
    var parcial by remember { mutableStateOf("") }
    val oido = remember {
        crearEscucha(ctx, ed.base.id, alFinal = { t ->
            ed.vista?.let { v ->
                ed.historial.antes(v)
                val p = v.selectionStart.coerceAtLeast(0)
                val sp = if (p > 0 && !v.text[p - 1].isWhitespace()) " " else ""
                v.text.insert(p, sp + t)
                ed.sucio = true
            }
        }, alParcial = { parcial = it })
    }
    val lector = remember { Lector(ctx) }
    DisposableEffect(Unit) { onDispose { oido.cerrar(); lector.cerrar() } }
    val aj = est.ajustes
    fun salir(a: Pantalla) { oido.cerrar(); lector.parar(); ed.vista?.let { ed.cursor = it.selectionStart }; ed.volcar(); est.pantalla = a }
    val col = c
    // Con el teclado abierto y escribiendo en el cuadro, se esconde todo lo que no es el texto.
    var alto by remember { mutableIntStateOf(0) }
    var foco by remember { mutableStateOf(false) }
    val altoPantalla = LocalConfiguration.current.screenHeightDp
    val dens = LocalDensity.current.density
    val compacto = ed.foco || (foco && alto > 0 && alto / dens < altoPantalla * 0.65f)
    if (ed.foco) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Mono("× salir del foco", 11.sp, c.muted, mayus = true, modifier = Modifier.clickable { ed.foco = false; ed.sinBorrar = false; ed.vista?.let { v -> Formato.atenuar(v.text, 0, "no"); v.filters = arrayOf(); v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, v.paddingTop) } }.padding(4.dp))
            Box(Modifier.weight(1f))
            Mono(if (ed.sinBorrar) "● sin vuelta atrás" else "○ sin vuelta atrás", 11.sp, if (ed.sinBorrar) c.red else c.ghost, mayus = true, modifier = Modifier.clickable {
                ed.sinBorrar = !ed.sinBorrar
                ed.vista?.filters = if (ed.sinBorrar) arrayOf(SinBorrar()) else arrayOf()
            }.padding(4.dp))
        }
    } else
    Arriba("← principal", if (ed.base.esCopia) "copia · borrador" else if (ed.partes.size > 1) "acumulado · borrador" else "nota · borrador",
        alIzq = { oido.cerrar(); lector.parar(); ed.volcar(); est.pedirVolver() })
    Column(Modifier.weight(1f).onSizeChanged { alto = it.height }.padding(horizontal = 16.dp)) {
        if (!compacto) {
        Hueco(12)
        Mono("título", 10.sp, mayus = true)
        BasicTextField(
            ed.titulo, { ed.titulo = it; ed.sucio = true },
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            textStyle = TextStyle(color = c.ink, fontSize = 22.sp, fontFamily = Garamond, fontStyle = FontStyle.Italic),
            singleLine = true, cursorBrush = SolidColor(c.red),
            decorationBox = { inner -> Box { if (ed.titulo.isEmpty()) Serif("Título", 22.sp, c.ghost, italic = true); inner() } },
        )
        Linea()
        Hueco(6)
        Mono("creado ${fecha(ed.base.creado)}" + (if (!ed.esNuevo) " · modificado ${fecha(ed.base.modificado)}" else "") + (if (ed.estrella) " · ★ estrella · no teología" else " · sin categoría"), 10.5.sp, c.ghost)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Mono("cuaderno ", 10.5.sp, c.ghost)
            BasicTextField(ed.cuaderno, { ed.cuaderno = it; ed.sucio = true }, Modifier.weight(1f).padding(vertical = 4.dp), singleLine = true,
                textStyle = TextStyle(color = c.red, fontSize = 12.sp, fontFamily = Garamond, fontStyle = FontStyle.Italic), cursorBrush = SolidColor(c.red),
                decorationBox = { inner -> Box { if (ed.cuaderno.isEmpty()) Serif("ninguno (escribí un nombre para agrupar)", 12.sp, c.ghost, italic = true); inner() } })
        }
        val cuadernos = est.borradores.map { it.cuaderno }.filter { it.isNotBlank() && it != ed.cuaderno }.distinct()
        if (cuadernos.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState())) {
            cuadernos.forEach { k -> Mono(k, 10.sp, c.muted, mayus = true, modifier = Modifier.clickable { ed.cuaderno = k; ed.sucio = true }.padding(end = 10.dp, bottom = 4.dp)) }
        }
        }
        if (ed.partes.size > 1) {
            Hueco(if (compacto) 6 else 10)
            val pv = if (compacto) 2.dp else 8.dp
            Row(Modifier.fillMaxWidth().border(1.dp, c.rule), verticalAlignment = Alignment.CenterVertically) {
                Mono("‹", 20.sp, if (ed.idx > 0) c.red else c.ghost, modifier = Modifier.clickable(enabled = ed.idx > 0) { cambiarParte(ed, ed.idx - 1) }.padding(horizontal = 18.dp, vertical = pv))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Mono("parte ${ed.idx + 1} de ${ed.partes.size}", 12.sp, c.ink, mayus = true)
                    if (!compacto) ed.titulosPartes.getOrNull(ed.idx)?.takeIf { it.isNotBlank() }?.let { Mono("«$it»", 11.sp) }
                }
                Mono("›", 20.sp, if (ed.idx < ed.partes.size - 1) c.red else c.ghost, modifier = Modifier.clickable(enabled = ed.idx < ed.partes.size - 1) { cambiarParte(ed, ed.idx + 1) }.padding(horizontal = 18.dp, vertical = pv))
            }
            if (!compacto) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center) {
                repeat(ed.partes.size.coerceAtMost(12)) { i ->
                    Box(Modifier.padding(horizontal = 3.dp).size(7.dp).background(if (i == ed.idx) c.red else c.ghost, CircleShape))
                }
            }
        }
        Hueco(if (compacto) 4 else 8)
        if (!compacto) Linea()
        // Barra de formato: una fila que se desliza de costado; debajo, el panel abierto (letra, tamaño o color).
        val v = ed.vista
        val vuelta = tick // se vuelve a calcular la barra cuando se mueve el cursor
        val sel = v?.selectionStart ?: 0
        val al = v?.let { Formato.alineacionEn(it.text, sel) } ?: "left"
        val fam = v?.let { Formato.familiaEn(it) } ?: "serif"
        val tam = v?.let { Formato.tamanoEn(it) } ?: 0
        val bold = v?.let { Formato.tiene(it.text, it.selectionStart, it.selectionEnd, Typeface.BOLD) } ?: false
        val ital = v?.let { Formato.tiene(it.text, it.selectionStart, it.selectionEnd, Typeface.ITALIC) } ?: false
        val subr = v?.let { Formato.subrayadoEn(it) } ?: false
        val tach = v?.let { Formato.tachadoEn(it) } ?: false
        val ind = v?.let { Formato.indiceEn(it) }
        val colorAct = v?.let { Formato.colorEn(it) }
        val sg = v?.let { Formato.sangriaEn(it.text, sel) }
        var panel by remember { mutableStateOf<String?>(null) }
        fun op(f: (EditorTexto) -> Unit) { ed.vista?.let { ed.historial.antes(it); f(it); justificar(it); ed.sucio = true; tick++ } }
        fun volverA(f: (EditorTexto) -> Boolean) { ed.vista?.let { if (f(it)) { justificar(it); ed.sucio = true; tick++ } } }
        if (!ed.foco) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = if (compacto) 2.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tecla("◐ foco", false, ancho = true) { ed.foco = true; panel = null; ed.vista?.let { v -> enfocar(v, aj.foco) } }
            Tecla("↶", false, apagada = !ed.historial.puedeDeshacer) { volverA { ed.historial.deshacer(it) } }
            Tecla("↷", false, apagada = !ed.historial.puedeRehacer) { volverA { ed.historial.rehacer(it) } }
            Tecla(if (oido.activo) "■ dictado" else "🎙 dictar", oido.activo, ancho = true) {
                if (oido.activo) oido.detener() else est.pedirMicrofono { ok -> if (ok) oido.empezar() else est.aviso = "Sin permiso de micrófono." }
            }
            Tecla("B", bold) { op { Formato.alternar(it, Typeface.BOLD) } }
            Tecla("I", ital, italica = true) { op { Formato.alternar(it, Typeface.ITALIC) } }
            Tecla("U̲", subr) { op { Formato.subrayar(it) } }
            Tecla("S̶", tach) { op { Formato.tachar(it) } }
            Tecla("x²", ind == "sup") { op { Formato.indice(it, "sup") } }
            Tecla("x₂", ind == "sub") { op { Formato.indice(it, "sub") } }
            Tecla("letra ▾", fam != "serif" || panel == "letra", ancho = true) { panel = if (panel == "letra") null else "letra" }
            Tecla("tamaño ▾", tam != 0 || panel == "tamaño", ancho = true) { panel = if (panel == "tamaño") null else "tamaño" }
            Tecla("color ▾", colorAct != null || panel == "color", ancho = true) { panel = if (panel == "color") null else "color" }
            Tecla("⇤", al == "left") { op { Formato.alinear(it, "left") } }
            Tecla("⇔", al == "center") { op { Formato.alinear(it, "center") } }
            Tecla("⇥", al == "right") { op { Formato.alinear(it, "right") } }
            Tecla("☰", al == "justify") { op { Formato.alinear(it, "justify") } }
            Tecla("¶→", (sg?.nivel ?: 0) > 0) { op { Formato.sangrar(it, 1) } }
            Tecla("←¶", false, apagada = (sg?.nivel ?: 0) == 0) { op { Formato.sangrar(it, -1) } }
            Tecla("1ª línea", sg?.primera == true, ancho = true) { op { Formato.primeraLinea(it) } }
            Tecla("Aa", false) { op { Formato.cambiarCaja(it) } }
            Tecla("N", false) { op { Formato.normal(it) } }
            Tecla("semillas · ${est.semillas.size}", false, ancho = true) { salir(Pantalla.SEMILLERO) }
            Tecla(if (lector.hablando) "■ parar" else "▷ escuchar", lector.hablando, ancho = true) {
                if (lector.hablando) lector.parar() else ed.vista?.let { v -> lector.leer(v.text.toString().split('\n').filter { !it.trimStart().startsWith("%") }) }
            }
            if (ed.partes.size > 1) Tecla("esquema", false, ancho = true) { salir(Pantalla.ESQUEMA) }
            Tecla("anclas · ${ed.anclas.size}", false, ancho = true) { est.tramo = ""; salir(Pantalla.ANCLA) }
            Tecla("tus textos", false, ancho = true) { salir(Pantalla.CORPUS) }
            Tecla("exportar", false, ancho = true) { ed.volcar(); est.exportando = est.armar(ed) }
            Tecla("audios", false, ancho = true) { est.audiosDe = ed.base.id; salir(Pantalla.AUDIOS) }
            Tecla("% nota al margen", false, ancho = true) {
                ed.vista?.let { v ->
                    ed.historial.antes(v)
                    val t = v.text.toString(); val p = v.selectionStart.coerceAtLeast(0)
                    val ini = if (p == 0) 0 else t.lastIndexOf('\n', p - 1) + 1
                    if (t.startsWith("%", ini)) v.text.delete(ini, (ini + 1 + (if (t.startsWith("% ", ini)) 1 else 0)).coerceAtMost(t.length))
                    else v.text.insert(ini, "% ")
                    Formato.marcarNotas(v.text); ed.sucio = true
                }
            }
        }
        if (oido.activo) Mono(parcial.ifEmpty { oido.estado }, 11.sp, c.red, modifier = Modifier.padding(bottom = 4.dp))
        if (!ed.foco) when (panel) {
            "letra" -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Formato.FAMILIAS.forEach { f -> Tecla(Formato.NOMBRE_FAMILIA[f] ?: f, fam == f, ancho = true) { op { Formato.fuente(it, f) } } }
            }
            "tamaño" -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(-2 to "muy chico", -1 to "chico", 0 to "normal", 1 to "grande", 2 to "muy grande").forEach { (n, t) ->
                    Tecla(t, tam == n, ancho = true) { op { Formato.tamano(it, n) } }
                }
            }
            "color" -> Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Formato.COLORES.forEach { k ->
                    Box(Modifier.size(34.dp).border(2.dp, if (colorAct == k) c.ink else c.rule).padding(4.dp).background(Color(k)).clickable { op { Formato.colorear(it, k) } })
                }
                Tecla("sin color", false, ancho = true) { op { Formato.colorear(it, null) } }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(c.bg2).border(1.dp, c.rule)) {
            AndroidView(
                factory = { ctx ->
                    EditorTexto(ctx).apply {
                        background = null
                        setTextColor(col.soft.toArgb())
                        setHintTextColor(col.ghost.toArgb())
                        highlightColor = col.red.copy(alpha = 0.3f).toArgb()
                        hint = "Escribí…"
                        typeface = garamond(ctx)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, TAM_PANTALLA)
                        TAM_EM_PX = textSize
                        setLineSpacing(0f, 1.3f)
                        gravity = Gravity.TOP or Gravity.START
                        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        val px = resources.displayMetrics.density
                        setPadding((12 * px).toInt(), (10 * px).toInt(), (12 * px).toInt(), (10 * px).toInt())
                        setOnFocusChangeListener { _, f -> foco = f }
                        setText(Formato.aSpanned(ed.partes[ed.idx]))
                        justificar(this)
                        val n0 = text.length
                        val p0 = ed.cursor.coerceIn(0, n0)
                        ed.pendiente?.let { t ->
                            val sp = if (p0 > 0 && !text[p0 - 1].isWhitespace()) " " else ""
                            text.insert(p0, sp + t)
                            ed.pendiente = null
                            ed.sucio = true
                        }
                        runCatching { setSelection(ed.cursor.coerceIn(0, text.length)) }
                        addTextChangedListener(object : TextWatcher {
                            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) { if (tag != "cargando") ed.historial.alTipear(this@apply) }
                            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, d: Int) {}
                            override fun afterTextChanged(s: Editable?) {
                                if (tag != "cargando") { ed.sucio = true; ed.tocado = System.currentTimeMillis() }
                                s?.let { Formato.marcarNotas(it) }
                            }
                        })
                        Formato.marcarNotas(text)
                        if (ed.sinBorrar) filters = arrayOf(SinBorrar())
                        alMoverSeleccion = { tick++; if (ed.foco) enfocar(this, aj.foco) }
                        // «anclar» en la barra de selección: el tramo apunta a un texto del sitio.
                        customSelectionActionModeCallback = object : android.view.ActionMode.Callback {
                            override fun onCreateActionMode(m: android.view.ActionMode, menu: android.view.Menu): Boolean { menu.add(0, 8, 0, "anclar"); return true }
                            override fun onPrepareActionMode(m: android.view.ActionMode, menu: android.view.Menu) = false
                            override fun onActionItemClicked(m: android.view.ActionMode, item: android.view.MenuItem): Boolean {
                                if (item.itemId != 8) return false
                                val t = text.subSequence(selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0)).toString().trim()
                                m.finish()
                                if (t.isNotBlank()) { est.tramo = t; salir(Pantalla.ANCLA) }
                                return true
                            }
                            override fun onDestroyActionMode(m: android.view.ActionMode) {}
                        }
                        if (ed.foco) post { enfocar(this, aj.foco) }
                        ed.vista = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { ed.vista = it },
            )
        }
        Hueco(4)
    }
    if (aj.contador && compacto) Mono(contador(ed), 10.sp, c.ghost, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
    if (!compacto) Abajo {
        Column(Modifier.weight(1f)) {
            Mono(if (ed.sucio) "guardando…" else "guardado", 10.sp, if (ed.sucio) c.amb else c.muted, mayus = true)
            if (aj.contador) Mono(contador(ed), 10.sp, c.ghost)
        }
        Boton("versiones", primario = false) { salir(Pantalla.VERSIONES) }
        Boton("vista previa →") { salir(Pantalla.VISTA) }
    }
}

/** «N pal. · M min» (sin contar las notas al margen). */
private fun contador(ed: Edicion): String {
    val pal = ed.vista?.let { v -> v.text.split('\n').filter { !it.trimStart().startsWith("%") }.sumOf { r -> r.split(' ', '\t').count { it.isNotBlank() } } }
        ?: Formato.palabras(ed.partes[ed.idx])
    val min = ((System.currentTimeMillis() - ed.abierta) / 60000).toInt()
    return "$pal pal. · $min min"
}

/** Foco: atenúa y lleva la línea del cursor a la mitad de la pantalla (como en máquina de escribir). */
internal fun enfocar(v: EditorTexto, modo: String) {
    Formato.atenuar(v.text, v.selectionStart, modo)
    val alto = v.height
    if (alto > 0 && v.paddingBottom < alto / 2) v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, alto / 2)
    val l = v.layout ?: return
    val linea = l.getLineForOffset(v.selectionStart.coerceAtLeast(0))
    val y = l.getLineTop(linea) + v.paddingTop - alto / 2 + l.getLineBottom(linea).minus(l.getLineTop(linea)) / 2
    v.scrollTo(0, y.coerceAtLeast(0))
}

/** Tamaño de la letra en pantalla (solo se ve así en el celular; el posteo no cambia). */
internal var TAM_PANTALLA = 15f

/** Android justifica el cuadro entero: se activa cuando todo el texto corrido está justificado. */
internal fun justificar(v: TextView) {
    v.justificationMode = if (Formato.todoJustificado(v.text as? android.text.Spanned ?: return)) android.text.Layout.JUSTIFICATION_MODE_INTER_WORD else android.text.Layout.JUSTIFICATION_MODE_NONE
}

private fun cambiarParte(ed: Edicion, n: Int) {
    ed.volcar()
    ed.historial.limpiar()
    ed.idx = n
    ed.vista?.let {
        it.tag = "cargando"
        it.setText(Formato.aSpanned(ed.partes[n]))
        justificar(it)
        it.tag = null
    }
}

@Composable
internal fun Tecla(t: String, on: Boolean, italica: Boolean = false, ancho: Boolean = false, apagada: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 36.dp).then(if (ancho) Modifier else Modifier.width(40.dp))
            .border(1.dp, if (on) c.red else c.rule)
            .clickable(enabled = !apagada, onClick = onClick).padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (italica) Serif(t, 16.sp, if (on) c.red else c.soft, italic = true)
        else Mono(t, 13.sp, if (on) c.red else if (apagada) c.ghost else c.soft, peso = if (t == "B") androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal)
    }
}

/* ── B · Vista previa ── */

@Composable
fun ColumnScope.Vista(est: Estado, ed: Edicion) {
    val col = c
    Arriba("← editor", "vista previa", alIzq = { est.pantalla = Pantalla.EDITOR })
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 24.dp)) {
        Mono(if (ed.partes.size > 1) "texto" else "nota", 10.sp, c.red, mayus = true)
        Hueco(8)
        Serif(ed.titulo.ifBlank { "(sin título)" }, 30.sp, c.ink, italic = true)
        Hueco(6)
        Mono("${fecha(Instant.now().toString()).take(5)} · ${ed.partes.sumOf { Formato.palabras(it) }} palabras", 11.sp)
        Hueco(20)
        ed.partes.forEachIndexed { i, html ->
            if (ed.partes.size > 1) {
                Hueco(14)
                Mono("— ${ed.titulosPartes.getOrNull(i)?.ifBlank { null } ?: "${i + 1}"}", 11.sp, c.red, mayus = true)
                Hueco(6)
            }
            AndroidView(factory = { ctx ->
                TextView(ctx).apply {
                    setTextColor(col.soft.toArgb())
                    typeface = garamond(ctx)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, TAM_PANTALLA + 1)
                    setLineSpacing(0f, 1.4f)
                }
            }, update = { it.text = Formato.aSpanned(html); justificar(it) }, modifier = Modifier.fillMaxWidth())
        }
    }
    Abajo {
        Boton("← regresar", Modifier.weight(1f), primario = false) { est.pantalla = Pantalla.EDITOR }
        Boton("siguiente →", Modifier.weight(1f)) { est.pantalla = Pantalla.DESTINO }
    }
}

/* ── C · Destino ── */

@Composable
fun ColumnScope.DestinoPantalla(est: Estado, ed: Edicion) {
    var buscar by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    Arriba(if (ed.versos != null) "← poema" else "← vista previa", "destino", alIzq = { est.pantalla = if (ed.versos != null) Pantalla.VERSO else Pantalla.VISTA })
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Hueco(14)
        Serif(ed.titulo.ifBlank { "(sin título)" }, 20.sp, c.ink, italic = true)
        if (ed.base.esCopia) {
            Hueco(20)
            Box(Modifier.fillMaxWidth().border(1.dp, c.amb).padding(12.dp)) {
                Serif("Es una copia de «${ed.base.destino.titulo}». Al subirla, el taller compara los cambios y los incorpora en ese mismo posteo, sin duplicarlo (las acciones se conservan).", 15.sp, c.soft)
            }
        } else {
            Hueco(20)
            Mono("¿estrella? (no teología)", 10.sp, mayus = true)
            Hueco(8)
            SiNo(ed.estrella) { ed.estrella = it; ed.sucio = true }
            if (ed.estrella) {
                Hueco(14)
                Box(Modifier.fillMaxWidth().border(1.dp, c.red).padding(12.dp)) {
                    Serif("Al subirla va directo al sitio como estrella, con la categoría «no teología», ya publicada. No pasa por la bandeja del taller.", 15.sp, c.soft)
                }
                Hueco(16)
                Nocturno(ed)
            } else {
            Hueco(16)
            Mono("¿posteo nuevo?", 10.sp, mayus = true)
            Hueco(8)
            SiNo(ed.posteoNuevo) { ed.posteoNuevo = it; ed.sucio = true }
            if (ed.posteoNuevo) {
                Hueco(14)
                Serif("Entra a la bandeja como posteo nuevo, en borrador. Su fecha de creación será la de la subida a la bandeja.", 15.sp, c.muted)
                Hueco(16)
                Nocturno(ed)
            } else {
                Hueco(16)
                Mono("sumar a un posteo existente", 10.sp, mayus = true)
                Hueco(8)
                val q = sinTildes(buscar.trim())
                val ok = { t: String -> q.isEmpty() || sinTildes(t).contains(q) }
                val notas = est.obras.filter { it.tipo == "nota" && ok(it.titulo) }
                val textos = est.obras.filter { it.tipo != "nota" && ok(it.titulo) }
                val locales = est.borradores.filter { it.id != ed.base.id && !it.esCopia && ok(it.titulo) }
                Column(Modifier.fillMaxWidth().weight(1f).background(c.bg2).border(1.dp, c.rule)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Mono("⌕ ", 14.sp, c.ghost)
                        BasicTextField(buscar, { buscar = it }, Modifier.weight(1f), singleLine = true,
                            textStyle = TextStyle(color = c.soft, fontSize = 16.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                            decorationBox = { inner -> Box { if (buscar.isEmpty()) Serif("buscar", 16.sp, c.ghost); inner() } })
                    }
                    Linea()
                    LazyColumn(Modifier.weight(1f)) {
                        fun grupo(t: String) = item { Mono(t, 10.sp, mayus = true, modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp)) }
                        fun opcion(clave: String, titulo: String, tipo: String) = item {
                            val sel = ed.elegido == clave
                            Row(Modifier.fillMaxWidth().background(if (sel) c.red.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { ed.elegido = clave; ed.sucio = true }.padding(horizontal = 12.dp, vertical = 9.dp)) {
                                Serif(titulo, 16.sp, if (sel) c.red else c.ink, italic = true, modifier = Modifier.weight(1f))
                                Mono(tipo, 11.sp, c.ghost)
                            }
                        }
                        if (notas.isNotEmpty()) { grupo("notas del sitio"); notas.forEach { opcion("sitio:" + it.slug, it.titulo, "nota") } }
                        if (textos.isNotEmpty()) { grupo("textos del sitio"); textos.forEach { opcion("sitio:" + it.slug, it.titulo, "texto") } }
                        if (locales.isNotEmpty()) { grupo("borradores del tallercito"); locales.forEach { opcion("local:" + it.id, it.titulo.ifBlank { "(sin título)" }, if (it.partes.size > 1) "${it.partes.size} partes" else "borrador") } }
                        if (est.obras.isEmpty()) item { Mono("La lista de posteos se baja con conexión.", 11.sp, c.amb, modifier = Modifier.padding(12.dp)) }
                    }
                }
                val elegido = ed.elegido
                val nombre = when {
                    elegido == null -> null
                    elegido.startsWith("sitio:") -> est.obras.find { it.slug == elegido.removePrefix("sitio:") }?.titulo ?: elegido.removePrefix("sitio:")
                    else -> est.borradores.find { it.id == elegido.removePrefix("local:") }?.titulo?.ifBlank { "(sin título)" }
                }
                Hueco(8)
                Mono(nombre?.let { "se agrega al final (último lugar) de «$it»" } ?: "elegí a cuál", 11.sp, c.red)
            }
            }
        }
        error?.let { Hueco(8); Mono(it, 12.sp, c.red) }
        Hueco(8)
    }
    Linea()
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Boton("guardar borrador", Modifier.fillMaxWidth()) {
            val e = est.guardar()
            if (e != null) error = e else est.aviso = "✓ borrador guardado en el celular"
        }
        Boton("retornar a la pantalla principal", Modifier.fillMaxWidth(), primario = false) { est.pedirVolver() }
    }
}

/** Un sí / no del destino. */
@Composable
private fun SiNo(valor: Boolean, alCambiar: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().border(1.dp, c.rule)) {
        listOf(true to "sí", false to "no").forEach { (v, t) ->
            Box(Modifier.weight(1f).background(if (valor == v) c.red else Color.Transparent)
                .clickable { if (valor != v) alCambiar(v) }.padding(12.dp), contentAlignment = Alignment.Center) {
                Mono(t, 12.sp, if (valor == v) Color.White else c.muted, mayus = true)
            }
        }
    }
}

/** El horario de protección al menor (el mismo del taller: campo «nocturno» de la obra). */
@Composable
private fun Nocturno(ed: Edicion) {
    Row(Modifier.fillMaxWidth().clickable { ed.nocturno = !ed.nocturno; ed.sucio = true }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Mono("horario de protección al menor", 10.sp, mayus = true)
            Hueco(4)
            Serif("En el celular del lector aparece solo entre las 23 y las 6 (hora del lector).", 14.sp, c.muted)
        }
        Ancho(10)
        Interruptor(ed.nocturno) { ed.nocturno = !ed.nocturno; ed.sucio = true }
    }
}

/* ── Vincular con el taller ── */

@Composable
fun ColumnScope.Vincular(est: Estado) {
    val alcance = rememberCoroutineScope()
    var codigo by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var yendo by remember { mutableStateOf(false) }
    Arriba("← principal", if (est.llave != null) "vinculado" else "sin vincular", alIzq = { est.pantalla = Pantalla.PRINCIPAL })
    Column(Modifier.weight(1f).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Hueco(50)
        Mono("vincular con el taller", 10.sp, mayus = true)
        Hueco(14)
        Serif("En el taller de la computadora abrí «bandeja de cambios» → «vincular celular» y escribí acá el código que aparece.", 16.sp, c.soft, align = TextAlign.Center)
        Hueco(24)
        BasicTextField(
            codigo, { codigo = it.filter(Char::isDigit).take(6); error = null },
            Modifier.width(220.dp).border(1.dp, if (codigo.length == 6) c.red else c.rule).padding(12.dp),
            textStyle = TextStyle(color = c.ink, fontSize = 28.sp, fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center, letterSpacing = 8.sp),
            singleLine = true, cursorBrush = SolidColor(c.red),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        error?.let { Hueco(10); Mono(it, 12.sp, c.red, align = TextAlign.Center) }
        Hueco(30)
        Serif("Se hace una sola vez. El celular guarda una llave propia, cifrada, que solo sirve para dejar borradores en la bandeja y bajar copias del taller. Se puede revocar desde el taller.", 14.sp, c.muted, align = TextAlign.Center)
        if (est.llave != null) {
            Hueco(24)
            Mono("este celular ya está vinculado", 11.sp, c.ok)
            Hueco(10)
            Boton("desvincular", primario = false) { est.guardarLlave(null) }
        }
    }
    Abajo {
        Boton(if (yendo) "vinculando…" else "vincular", Modifier.weight(1f), habilitado = codigo.length == 6 && !yendo && est.enLinea) {
            yendo = true
            alcance.launch { error = est.vincular(codigo); yendo = false }
        }
    }
    if (!est.enLinea) Mono("Hace falta conexión para vincular.", 11.sp, c.amb, modifier = Modifier.padding(start = 16.dp, bottom = 12.dp))
}
