package space.p314b.tallercito

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import android.provider.DocumentsContract
import android.util.TypedValue
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.widget.TextView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/* ── Carpeta: cada borrador también como .txt en una carpeta del teléfono ── */

object Carpeta {
    private val cola = Executors.newSingleThreadExecutor()

    /** El texto plano de un borrador: título, y renglones (los versos con su sangría en espacios). */
    fun texto(b: Borrador): String {
        val cuerpo = b.versos?.joinToString("\n") { " ".repeat((it.x * 2).toInt().coerceAtLeast(0)) + it.t }
            ?: b.partes.joinToString("\n\n") { p -> (if (b.partes.size > 1 && p.titulo.isNotBlank()) "— ${p.titulo}\n" else "") + Formato.textoPlano(p.html) }
        return (b.titulo.ifBlank { "(sin título)" }) + "\n\n" + cuerpo + "\n"
    }

    fun nombre(b: Borrador) = b.titulo.ifBlank { "sin título" }.replace(Regex("[\\\\/:*?\"<>|\\n]"), "-").take(60) + " · " + b.id.take(6) + ".txt"

    fun copiar(ctx: Context, arbol: String, b: Borrador) = cola.execute {
        runCatching {
            val cr = ctx.contentResolver
            val tree = Uri.parse(arbol)
            val dir = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val prefs = ctx.getSharedPreferences("carpeta", Context.MODE_PRIVATE)
            val nom = nombre(b)
            var uri = prefs.getString(b.id, null)?.let(Uri::parse)
            val existe = uri != null && runCatching { cr.query(uri!!, null, null, null, null)?.use { it.count > 0 } ?: false }.getOrDefault(false)
            if (!existe) {
                uri = DocumentsContract.createDocument(cr, dir, "text/plain", nom)
            } else if (prefs.getString(b.id + ":n", "") != nom) {
                uri = DocumentsContract.renameDocument(cr, uri!!, nom) ?: uri
            }
            val u = uri ?: return@runCatching
            cr.openOutputStream(u, "wt")?.use { it.write(texto(b).toByteArray()) }
            prefs.edit().putString(b.id, u.toString()).putString(b.id + ":n", nom).apply()
        }
    }
}

/* ── Ajustes ── */

@Composable
fun ColumnScope.AjustesPantalla(est: Estado) {
    val ctx = LocalContext.current
    val aj = est.ajustes
    val alcance = rememberCoroutineScope()
    var bajando by remember { mutableIntStateOf(-1) }
    var listo by remember { mutableStateOf(MotorPropio.listo(ctx)) }
    fun cambiar(f: () -> Unit) { f(); aj.guardar() }
    Arriba("← principal", "ajustes", alIzq = { est.pantalla = Pantalla.PRINCIPAL })
    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
        Mono("dictado", 10.sp, c.red, mayus = true)
        Hueco(6)
        Fila("reconocedor del teléfono", aj.motor == "telefono") { cambiar { aj.motor = "telefono" } }
        Fila("motor propio (sin conexión, sin Google)", aj.motor == "propio") { if (listo) cambiar { aj.motor = "propio" } }
        Hueco(4)
        Serif(
            when {
                bajando >= 0 -> "Bajando el modelo en español… $bajando %"
                listo -> "Modelo en español instalado. El micrófono queda abierto hasta que lo detengas."
                else -> "El motor propio necesita bajar una vez el modelo en español (${MotorPropio.PESO}). Después funciona sin conexión."
            }, 14.sp, c.muted,
        )
        Hueco(6)
        if (!listo && bajando < 0) Boton("bajar el modelo (${MotorPropio.PESO})", Modifier.fillMaxWidth(), habilitado = est.enLinea) {
            bajando = 0
            alcance.launch {
                val err = withContext(Dispatchers.IO) { MotorPropio.bajar(ctx) { p -> bajando = p } }
                bajando = -1
                listo = MotorPropio.listo(ctx)
                if (err != null) est.aviso = err else cambiar { aj.motor = "propio" }
            }
        }
        if (listo) Boton("borrar el modelo", Modifier.fillMaxWidth(), primario = false) {
            MotorPropio.borrar(ctx); listo = false; cambiar { aj.motor = "telefono" }
        }
        Hueco(10)
        Fila("guardar el audio de lo que dicto (motor propio)", aj.guardarAudio) { cambiar { aj.guardarAudio = !aj.guardarAudio } }
        Serif("Queda un .wav por cada vez que grabás, dentro del borrador. Vos decidís después si lo bajás al teléfono o lo borrás.", 13.sp, c.ghost)
        Hueco(18)
        Mono("escritura", 10.sp, c.red, mayus = true)
        Hueco(6)
        Fila("contador de palabras y tiempo", aj.contador) { cambiar { aj.contador = !aj.contador } }
        Hueco(6)
        Mono("modo foco: atenuar todo menos", 10.sp, mayus = true)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("parrafo" to "el párrafo", "frase" to "la frase", "no" to "nada").forEach { (k, t) ->
                Tecla(t, aj.foco == k, ancho = true) { cambiar { aj.foco = k } }
            }
        }
        Hueco(10)
        Mono("letra en pantalla · ${aj.letra.toInt()}", 10.sp, mayus = true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(13f, 15f, 17f, 19f, 22f).forEach { t ->
                Tecla("${t.toInt()}", aj.letra == t) { cambiar { aj.letra = t }; TAM_PANTALLA = t }
            }
        }
        Serif("Solo cambia cómo se ve en el celular; el posteo no cambia.", 13.sp, c.ghost)
        Hueco(18)
        Mono("carpeta", 10.sp, c.red, mayus = true)
        Hueco(6)
        Serif(
            if (aj.carpeta != null) "Cada borrador se copia como .txt en la carpeta elegida (sirve para sincronizar con Drive o Syncthing). La copia va de la app a la carpeta: lo que cambies en la carpeta no vuelve."
            else "Elegí una carpeta del teléfono y cada borrador se copia ahí como .txt mientras escribís.", 14.sp, c.muted,
        )
        Hueco(6)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Boton(if (aj.carpeta != null) "cambiar carpeta" else "elegir carpeta", Modifier.weight(1f)) { est.pedirCarpeta() }
            if (aj.carpeta != null) Boton("dejar de copiar", Modifier.weight(1f), primario = false) { cambiar { aj.carpeta = null } }
        }
        Hueco(18)
        Mono("audios", 10.sp, c.red, mayus = true)
        Hueco(6)
        Boton("ver todos los audios guardados", Modifier.fillMaxWidth(), primario = false) { est.audiosDe = null; est.pantalla = Pantalla.AUDIOS }
    }
}

@Composable
private fun Fila(t: String, on: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Serif(t, 16.sp, c.soft, modifier = Modifier.weight(1f))
        Interruptor(on, onClick)
    }
}

/* ── Audios: escuchar, bajar al teléfono o borrar ── */

@Composable
fun ColumnScope.AudiosPantalla(est: Estado) {
    val ctx = LocalContext.current
    var lista by remember { mutableStateOf(est.audiosDe?.let { id -> Audios.de(ctx, id).map { id to it } } ?: Audios.todos(ctx)) }
    var sonando by remember { mutableStateOf<String?>(null) }
    val mp = remember { MediaPlayer() }
    DisposableEffect(Unit) { onDispose { runCatching { mp.release() } } }
    fun tocar(f: File) {
        runCatching { mp.reset() }
        if (sonando == f.path) { sonando = null; return }
        runCatching { mp.setDataSource(f.path); mp.prepare(); mp.start(); sonando = f.path; mp.setOnCompletionListener { sonando = null } }
    }
    Arriba("← volver", "audios · ${lista.size}", alIzq = {
        est.pantalla = when { est.ed?.versos != null -> Pantalla.VERSO; est.ed != null -> Pantalla.EDITOR; else -> Pantalla.AJUSTES }
    })
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Hueco(10)
        Serif("Lo que grabaste dictando con el motor propio. Quedan solo en el celular hasta que los bajes.", 14.sp, c.muted)
        if (lista.isEmpty()) { Hueco(12); Serif("No hay audios.", 15.sp, c.ghost) }
        LazyColumn(Modifier.weight(1f)) {
            items(lista, key = { it.second.path }) { (id, f) ->
                val tit = est.borradores.find { it.id == id }?.titulo?.ifBlank { null } ?: est.ed?.takeIf { it.base.id == id }?.titulo ?: "(sin título)"
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Serif(tit, 16.sp, c.ink, italic = true)
                    val s = Audios.segundos(f)
                    Mono("${f.name.removeSuffix(".wav").replace('_', ' ')} · ${s / 60}:${"%02d".format(s % 60)}", 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Mono(if (sonando == f.path) "■ parar" else "▶ escuchar", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { tocar(f) }.padding(vertical = 8.dp))
                        Mono("bajar al teléfono", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { est.pedirGuardarAudio(f, tit) }.padding(vertical = 8.dp))
                        Mono("borrar", 11.sp, c.muted, mayus = true, modifier = Modifier.clickable {
                            est.pedirDesbloqueo("Borrar el audio") { f.delete(); lista = lista.filter { it.second != f } }
                        }.padding(vertical = 8.dp))
                    }
                }
                Linea()
            }
        }
    }
}

/* ── Tus textos sin conexión: leer y citar ── */

object Corpus {
    private fun archivo(ctx: Context) = File(ctx.filesDir, "corpus-local.json")
    fun hay(ctx: Context) = archivo(ctx).exists()

    /** Baja el texto de lo publicado (busqueda.json del sitio). Bloqueante. */
    fun bajar(ctx: Context): String? = try {
        val con = URL(Red.BASE + "/busqueda.json").openConnection() as HttpURLConnection
        con.connectTimeout = 15000; con.readTimeout = 60000
        val txt = con.inputStream.bufferedReader().use { it.readText() }
        JSONObject(txt)
        archivo(ctx).writeText(txt)
        null
    } catch (e: Exception) { "No se pudieron bajar los textos." }

    /** (clave de la obra, capítulos (título, texto)). */
    fun obras(ctx: Context): List<Pair<String, List<Pair<String, String>>>> = try {
        val o = JSONObject(archivo(ctx).readText()).getJSONObject("obras")
        o.keys().asSequence().mapNotNull { k ->
            val a = o.optJSONArray(k) ?: return@mapNotNull null
            if (a.length() == 0) null
            else k to (0 until a.length()).map { a.getJSONObject(it).let { c -> c.optString("titulo") to c.optString("texto") } }
        }.toList()
    } catch (e: Exception) { emptyList() }
}

@Composable
fun ColumnScope.CorpusPantalla(est: Estado) {
    val ctx = LocalContext.current
    val alcance = rememberCoroutineScope()
    var obras by remember { mutableStateOf(Corpus.obras(ctx)) }
    var abierta by remember { mutableStateOf<Pair<String, List<Pair<String, String>>>?>(null) }
    var bajando by remember { mutableStateOf(false) }
    val col = c
    val ed = est.ed
    fun titulo(k: String) = est.obras.find { k.removeSuffix(".html") == it.slug }?.titulo ?: k.removeSuffix(".html").replace('-', ' ')
    Arriba(if (abierta != null) "← lista" else "← volver", "tus textos", alIzq = {
        if (abierta != null) abierta = null
        else est.pantalla = when { ed?.versos != null -> Pantalla.VERSO; ed != null -> Pantalla.EDITOR; else -> Pantalla.PRINCIPAL }
    })
    val a = abierta
    if (a == null) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Hueco(10)
            Serif(if (obras.isEmpty()) "Bajá una vez el texto de lo que está publicado y queda para leer sin conexión." else "Seleccioná un tramo y elegí «citar» para llevarlo a la nota abierta.", 14.sp, c.muted)
            Hueco(6)
            Boton(if (bajando) "bajando…" else if (obras.isEmpty()) "bajar mis textos" else "actualizar", Modifier.fillMaxWidth(), primario = obras.isEmpty(), habilitado = est.enLinea && !bajando) {
                bajando = true
                alcance.launch {
                    val err = withContext(Dispatchers.IO) { Corpus.bajar(ctx) }
                    bajando = false
                    if (err != null) est.aviso = err else obras = Corpus.obras(ctx)
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                items(obras.sortedBy { titulo(it.first) }, key = { it.first }) { o ->
                    Row(Modifier.fillMaxWidth().clickable { abierta = o }.padding(vertical = 12.dp)) {
                        Serif(titulo(o.first), 17.sp, c.ink, italic = true, modifier = Modifier.weight(1f))
                        Mono("${o.second.size} ›", 11.sp, c.red)
                    }
                    Linea()
                }
            }
        }
    } else {
        val nombre = titulo(a.first)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Serif(nombre, 24.sp, c.ink, italic = true)
            a.second.forEach { (tc, texto) ->
                Hueco(14)
                if (a.second.size > 1) Mono("— $tc", 11.sp, c.red, mayus = true)
                AndroidView(factory = { cx ->
                    TextView(cx).apply {
                        setTextColor(col.soft.toArgb())
                        typeface = garamond(cx)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, TAM_PANTALLA + 1)
                        setLineSpacing(0f, 1.4f)
                        setTextIsSelectable(true)
                        text = texto
                        // «citar» en la barra de selección: va a la nota abierta, o a una nota nueva.
                        customSelectionActionModeCallback = object : ActionMode.Callback {
                            override fun onCreateActionMode(m: ActionMode, menu: Menu): Boolean { menu.add(0, 7, 0, "citar"); return true }
                            override fun onPrepareActionMode(m: ActionMode, menu: Menu) = false
                            override fun onActionItemClicked(m: ActionMode, item: MenuItem): Boolean {
                                if (item.itemId != 7) return false
                                val t = text.subSequence(selectionStart.coerceAtLeast(0), selectionEnd.coerceAtLeast(0)).toString().trim()
                                m.finish()
                                if (t.isBlank()) return true
                                val cita = "«$t»\n— $nombre" + (if (a.second.size > 1) ", $tc" else "")
                                val e = est.ed
                                if (e != null && e.versos == null) { e.pendiente = (e.pendiente ?: "") + "\n" + cita + "\n"; est.pantalla = Pantalla.EDITOR }
                                else if (e == null) est.nuevoCon(cita)
                                else est.aviso = "Las citas van a las notas (en Verso no)."
                                return true
                            }
                            override fun onDestroyActionMode(m: ActionMode) {}
                        }
                    }
                }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/* ── Anclar un tramo a un texto del sitio ── */

@Composable
fun ColumnScope.AnclaPantalla(est: Estado, ed: Edicion) {
    var buscar by remember { mutableStateOf("") }
    val tramo = est.tramo
    Arriba("← editor", "anclar", alIzq = { est.pantalla = Pantalla.EDITOR })
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Hueco(10)
        if (tramo.isNotBlank()) {
            Mono("tramo", 10.sp, mayus = true)
            Serif("«$tramo»", 16.sp, c.ink, italic = true)
            Hueco(10)
            Mono("¿hacia qué texto del sitio?", 10.sp, mayus = true)
            Box(Modifier.fillMaxWidth().border(1.dp, c.rule).padding(10.dp)) {
                BasicTextField(buscar, { buscar = it }, Modifier.fillMaxWidth(), singleLine = true,
                    textStyle = TextStyle(color = c.ink, fontSize = 15.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                    decorationBox = { inner -> Box { if (buscar.isEmpty()) Serif("buscar…", 15.sp, c.ghost, italic = true); inner() } })
            }
            val q = sinTildes(buscar.trim())
            LazyColumn(Modifier.weight(1f)) {
                items(est.obras.filter { q.isEmpty() || sinTildes(it.titulo).contains(q) }, key = { it.slug }) { o ->
                    Row(Modifier.fillMaxWidth().clickable {
                        ed.anclas.add(Ancla(tramo, ed.idx, o.slug, o.titulo)); ed.sucio = true
                        est.tramo = ""; est.aviso = "✓ anclado a «${o.titulo}»: llega al taller como diagonal pendiente"
                        est.pantalla = Pantalla.EDITOR
                    }.padding(vertical = 12.dp)) {
                        Serif(o.titulo, 16.sp, c.soft, modifier = Modifier.weight(1f))
                        Mono(o.tipo, 10.sp, c.ghost, mayus = true)
                    }
                    Linea()
                }
            }
        } else {
            Serif("Seleccioná un tramo en el editor y elegí «anclar» en la barra de selección.", 14.sp, c.muted)
            Hueco(14)
            Mono("anclas de este borrador · ${ed.anclas.size}", 10.sp, mayus = true)
            LazyColumn(Modifier.weight(1f)) {
                itemsIndexed(ed.anclas.toList()) { i, an ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Serif("«${an.texto}»", 15.sp, c.soft, italic = true)
                            Mono("→ ${an.titulo}", 11.sp, c.red)
                        }
                        Mono("quitar", 11.sp, c.muted, mayus = true, modifier = Modifier.clickable { ed.anclas.removeAt(i); ed.sucio = true }.padding(8.dp))
                    }
                    Linea()
                }
            }
        }
    }
}

/* ── Esquema de un acumulado: partes, resúmenes y orden ── */

@Composable
fun ColumnScope.EsquemaPantalla(est: Estado, ed: Edicion) {
    Arriba("← editor", "esquema · ${ed.partes.size} partes", alIzq = { est.pantalla = Pantalla.EDITOR })
    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        items(ed.partes.indices.toList()) { i ->
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mono("${i + 1}", 12.sp, c.red, modifier = Modifier.padding(end = 10.dp))
                    BasicTextField(ed.titulosPartes.getOrElse(i) { "" }, { v -> if (i < ed.titulosPartes.size) { ed.titulosPartes[i] = v; ed.sucio = true } },
                        Modifier.weight(1f), singleLine = true,
                        textStyle = TextStyle(color = c.ink, fontSize = 17.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                        decorationBox = { inner -> Box { if (ed.titulosPartes.getOrElse(i) { "" }.isEmpty()) Serif("título de la parte", 17.sp, c.ghost, italic = true); inner() } })
                    Mono("↑", 16.sp, if (i > 0) c.red else c.ghost, modifier = Modifier.clickable(enabled = i > 0) { ed.mover(i, i - 1) }.padding(8.dp))
                    Mono("↓", 16.sp, if (i < ed.partes.size - 1) c.red else c.ghost, modifier = Modifier.clickable(enabled = i < ed.partes.size - 1) { ed.mover(i, i + 1) }.padding(8.dp))
                }
                Serif(Formato.textoPlano(ed.partes[i]).lineSequence().firstOrNull { it.isNotBlank() }?.take(90) ?: "(vacía)", 13.sp, c.muted)
                Box(Modifier.fillMaxWidth().background(c.bg2).padding(8.dp)) {
                    BasicTextField(ed.resumenes.getOrElse(i) { "" }, { v -> if (i < ed.resumenes.size) { ed.resumenes[i] = v; ed.sucio = true } },
                        Modifier.fillMaxWidth(),
                        textStyle = TextStyle(color = c.soft, fontSize = 14.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                        decorationBox = { inner -> Box { if (ed.resumenes.getOrElse(i) { "" }.isEmpty()) Serif("resumen (solo para vos; no se publica)", 14.sp, c.ghost, italic = true); inner() } })
                }
                Mono("ir a esta parte ›", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { ed.idx = i; ed.cursor = 0; ed.historial.limpiar(); est.pantalla = Pantalla.EDITOR }.padding(vertical = 6.dp))
            }
            Linea()
        }
    }
}

/** Elegir formato para exportar. */
@Composable
fun DialogoExportar(est: Estado) {
    val b = est.exportando ?: return
    Dialogo(
        "Exportar «${b.titulo.ifBlank { "sin título" }}»",
        "Respeta sangrías, alineación y la disposición de los versos. Las notas al margen no se exportan.",
        Exportar.FORMATOS.map { (ext, t) -> Triple<String, Boolean, () -> Unit>(t, ext == "pdf") { est.exportando = null; est.pedirExportarBorrador(b, ext) } } +
            listOf(Triple<String, Boolean, () -> Unit>("cancelar", false) { est.exportando = null }),
    ) { est.exportando = null }
}
