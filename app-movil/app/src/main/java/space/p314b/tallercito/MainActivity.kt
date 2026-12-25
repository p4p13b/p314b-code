package space.p314b.tallercito

import android.Manifest
import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.toMutableStateList
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

enum class Pantalla { PRINCIPAL, EDITOR, VISTA, DESTINO, VINCULAR, VERSO, DICTAR, VERSIONES, SEMILLERO, AJUSTES, AUDIOS, CORPUS, ANCLA, ESQUEMA }

/** Lo que se está editando: vive en memoria hasta «guardar borrador». */
class Edicion(val base: Borrador, val esNuevo: Boolean) {
    var titulo by mutableStateOf(base.titulo)
    val partes = base.partes.map { it.html }.toMutableStateList()
    val titulosPartes = base.partes.map { it.titulo }.toMutableStateList()
    val origenes = base.partes.map { it.origenCapitulo }.toMutableStateList()
    val resumenes = base.partes.map { it.resumen }.toMutableStateList()
    val anclas = base.anclas.toMutableStateList()
    var cuaderno by mutableStateOf(base.cuaderno)
    /** Modo foco (pantalla sola con el texto) y «sin vuelta atrás» (no deja borrar). */
    var foco by mutableStateOf(false)
    var sinBorrar by mutableStateOf(false)
    /** Cuándo se abrió (para el contador de tiempo). */
    val abierta = System.currentTimeMillis()
    /** Última tecla y último guardado (el guardado continuo espera una pausa al escribir). */
    var tocado = 0L
    var guardadoEn = System.currentTimeMillis()
    var idx by mutableIntStateOf(0)
    var sucio by mutableStateOf(false)
    var posteoNuevo by mutableStateOf(base.destino.tipo != "existente")
    /** Estrella (va directo al sitio como «no teología») y horario de protección al menor. */
    var estrella by mutableStateOf(base.estrella)
    var nocturno by mutableStateOf(base.nocturno)
    /** Va como posteo nuevo: lo elegido, o siempre si es estrella. */
    val vaNuevo get() = posteoNuevo || estrella
    /** "sitio:<slug>" o "local:<id de borrador>". */
    var elegido by mutableStateOf<String?>(if (base.destino.tipo == "existente") "sitio:" + base.destino.slug else null)
    var vista: EditorTexto? = null
    /** Deshacer / rehacer del editor de notas (se vacía al cambiar de parte). */
    val historial = Historial()
    /** Dónde estaba el cursor al salir del editor, y un texto para poner ahí al volver (del semillero). */
    var cursor = 0
    var pendiente: String? = null
    /** Poemas (apartado Verso): los versos, los topes y el verso elegido. */
    val versos = base.versos?.toMutableStateList()
    var topes by mutableStateOf(base.topes ?: Poema.TOPES)
    var sel by mutableIntStateOf(0)
    var anchoSitio by mutableStateOf(false)
    var rejilla by mutableStateOf(true)

    /** Pasa lo que hay en el editor a la parte actual. */
    fun volcar() {
        if (versos != null) { partes[0] = Poema.html(versos); return }
        vista?.let { partes[idx] = Formato.aHtml(it.text) }
    }

    /** Las partes como están ahora (con títulos, resúmenes y orden). */
    fun partesActuales(): List<Parte> = partes.indices.map {
        Parte(titulosPartes.getOrElse(it) { "" }, partes[it], origenes.getOrNull(it), resumenes.getOrElse(it) { "" })
    }

    /** Intercambia dos partes (esquema). */
    fun mover(a: Int, b: Int) {
        if (a !in partes.indices || b !in partes.indices) return
        fun <T> MutableList<T>.cambiar() { val x = this[a]; this[a] = this[b]; this[b] = x }
        partes.cambiar(); titulosPartes.cambiar(); origenes.cambiar(); resumenes.cambiar()
        idx = when (idx) { a -> b; b -> a; else -> idx }
        for (k in anclas.indices) anclas[k] = anclas[k].let { an -> when (an.parte) { a -> an.copy(parte = b); b -> an.copy(parte = a); else -> an } }
        sucio = true
    }

    fun json(): JSONObject = JSONObject()
        .put("base", base.copy(titulo = titulo, partes = partesActuales(), anclas = anclas.toList(), cuaderno = cuaderno).json())
        .put("nuevo", esNuevo).put("titulo", titulo)
        .put("partes", JSONArray(partes.toList())).put("idx", idx).put("sucio", sucio)
        .put("posteoNuevo", posteoNuevo).put("elegido", elegido ?: JSONObject.NULL)
        .put("estrella", estrella).put("nocturno", nocturno)
        .also { o -> versos?.let { o.put("versos", Poema.versosJson(it)).put("topes", Poema.topesJson(topes)) } }

    companion object {
        fun de(o: JSONObject): Edicion {
            val ps = o.getJSONArray("partes")
            val b0 = borradorDe(o.getJSONObject("base"))
            val base = Poema.versosDe(o.optJSONArray("versos"))?.let { b0.copy(versos = it, topes = Poema.topesDe(o.optJSONArray("topes")) ?: b0.topes) } ?: b0
            val e = Edicion(base.copy(partes = base.partes.mapIndexed { i, p -> p.copy(html = ps.optString(i, p.html)) }), o.optBoolean("nuevo"))
            e.titulo = base.titulo
            e.titulo = o.optString("titulo")
            e.idx = o.optInt("idx").coerceIn(0, e.partes.size - 1)
            e.sucio = o.optBoolean("sucio")
            e.posteoNuevo = o.optBoolean("posteoNuevo", true)
            e.elegido = o.optString("elegido").takeIf { it.isNotEmpty() && it != "null" }
            e.estrella = o.optBoolean("estrella", base.estrella)
            e.nocturno = o.optBoolean("nocturno", base.nocturno)
            return e
        }
    }
}

class Estado(val almacen: Almacen, private val llaves: Llave, val ajustes: Ajustes) {
    var borradores by mutableStateOf(almacen.borradores())
    var obras by mutableStateOf(almacen.obras())
    var llave by mutableStateOf(llaves.leer())
    var enLinea by mutableStateOf(false)
    val seleccion = mutableStateListOf<String>()
    var pantalla by mutableStateOf(Pantalla.PRINCIPAL)
    var aviso by mutableStateOf<String?>(almacen.recuperado)
    var ocupado by mutableStateOf(false)
    var ed by mutableStateOf<Edicion?>(null)
    var pedirDesbloqueo: (titulo: String, accion: () -> Unit) -> Unit = { _, a -> a() }
    var pedirMicrofono: (alResponder: (Boolean) -> Unit) -> Unit = { it(false) }
    var semillas by mutableStateOf(almacen.semillas())
    /** Texto que llegó con «compartir» desde otra app: se pregunta adónde va. */
    var compartido by mutableStateOf<String?>(null)
    var pedirExportar: () -> Unit = {}
    var pedirCarpeta: () -> Unit = {}
    /** Exportar un borrador: (borrador, "pdf" | "html" | "docx" | "txt"). */
    var pedirExportarBorrador: (Borrador, String) -> Unit = { _, _ -> }
    /** El borrador al que se le está eligiendo formato para exportar. */
    var exportando by mutableStateOf<Borrador?>(null)
    var pedirGuardarAudio: (java.io.File, String) -> Unit = { _, _ -> }
    /** De qué borrador se listan los audios (null = todos). */
    var audiosDe by mutableStateOf<String?>(null)
    /** El tramo seleccionado que se va a anclar. */
    var tramo by mutableStateOf("")
    var pedirImportar: () -> Unit = {}
    /** Se muestra «¿Querés descartar el contenido?». */
    var confirmarVolver by mutableStateOf(false)

    /** Volver a la pantalla principal: si hay cambios sin guardar, pregunta. */
    fun pedirVolver() {
        ed ?: run { pantalla = Pantalla.PRINCIPAL; return }
        // Con el guardado continuo no hace falta preguntar: queda todo guardado.
        autoguardar()
        cerrarEdicion()
    }

    private fun guardarLista(l: List<Borrador>) {
        borradores = l
        almacen.guardarBorradores(l)
        seleccion.retainAll(l.map { it.id }.toSet())
    }

    fun nuevo() {
        ed = Edicion(Borrador(), esNuevo = true)
        pantalla = Pantalla.EDITOR
    }

    /** Nota nueva con un texto (de «compartir» o del semillero): un párrafo por renglón. */
    fun nuevoCon(texto: String) {
        val html = texto.trim().split('\n').joinToString("\n") { "<p>" + it.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</p>" }
        ed = Edicion(Borrador(partes = listOf(Parte(html = html))), esNuevo = true).also { it.sucio = true }
        pantalla = Pantalla.EDITOR
    }

    fun sumarSemilla(t: String) {
        if (t.isBlank()) return
        semillas = listOf(Semilla(texto = t.trim())) + semillas
        almacen.guardarSemillas(semillas)
    }

    fun quitarSemilla(id: String) {
        semillas = semillas.filter { it.id != id }
        almacen.guardarSemillas(semillas)
    }

    /** Lo que hay en el editor, como borrador (sin cerrar ni sumar a otro). */
    fun armar(e: Edicion): Borrador {
        e.volcar()
        val partes = e.partesActuales()
        val el = e.elegido
        val destino = when {
            e.base.esCopia -> e.base.destino
            e.vaNuevo -> Destino()
            el != null && el.startsWith("sitio:") -> el.removePrefix("sitio:").let { slug -> Destino("existente", slug, obras.find { it.slug == slug }?.titulo ?: slug) }
            else -> e.base.destino
        }
        return e.base.copy(titulo = e.titulo.trim(), partes = partes, destino = destino, modificado = Instant.now().toString(),
            versos = e.versos?.toList(), topes = if (e.versos != null) e.topes else null, anclas = e.anclas.toList(), cuaderno = e.cuaderno.trim(),
            estrella = e.estrella && !e.base.esCopia, nocturno = e.nocturno && e.vaNuevo && !e.base.esCopia)
    }

    /** Guardado continuo: cada pocos segundos, si hubo cambios, queda en la lista y en sus versiones. */
    fun autoguardar() {
        val e = ed ?: return
        if (!e.sucio) return
        val b = armar(e)
        val vacio = b.titulo.isBlank() && b.partes.all { Formato.textoPlano(it.html).isBlank() } && (b.versos?.all { it.t.isBlank() } ?: true)
        if (vacio) return
        val l = borradores.toMutableList()
        val pos = l.indexOfFirst { it.id == b.id }
        if (pos >= 0) l[pos] = b.copy(porSubir = l[pos].porSubir) else l.add(0, b)
        guardarLista(l)
        almacen.guardarVersion(b)
        almacen.guardarSesion(e.json())
        ajustes.carpeta?.let { Carpeta.copiar(almacen.ctx, it, b) }
        e.sucio = false
        e.guardadoEn = System.currentTimeMillis()
    }

    /** Vuelve a una versión anterior: lo de ahora queda guardado como versión. */
    fun restaurar(v: Borrador) {
        ed?.let { e -> e.sucio = true; autoguardar() }
        val b = v.copy(modificado = Instant.now().toString())
        ed = Edicion(b, esNuevo = false).also { it.sucio = true }
        autoguardar()
        pantalla = if (b.esPoema) Pantalla.VERSO else Pantalla.EDITOR
        aviso = "✓ volviste a la versión del ${fecha(v.modificado)}"
    }

    /** Respaldo que vuelve: suma lo que no está y reemplaza lo que es más nuevo. */
    fun importar(o: JSONObject): String {
        val a = o.optJSONArray("borradores") ?: return "Ese archivo no es un respaldo del tallercito."
        val l = borradores.toMutableList()
        var nuevos = 0; var cambiados = 0
        for (k in 0 until a.length()) {
            val b = runCatching { borradorDe(a.getJSONObject(k)) }.getOrNull() ?: continue
            val i = l.indexOfFirst { it.id == b.id }
            if (i < 0) { l.add(b); nuevos++ }
            else if (b.modificado > l[i].modificado) { l[i] = b; cambiados++ }
        }
        guardarLista(l.sortedByDescending { it.modificado })
        o.optJSONArray("semillero")?.let { sa ->
            val ids = semillas.map { it.id }.toSet()
            val mas = (0 until sa.length()).mapNotNull { sa.optJSONObject(it) }.map { Semilla(it.optString("id"), it.optString("texto"), it.optString("fecha")) }
                .filter { it.id !in ids && it.texto.isNotBlank() }
            if (mas.isNotEmpty()) { semillas = semillas + mas; almacen.guardarSemillas(semillas) }
        }
        o.optJSONObject("versiones")?.let { almacen.sumarVersiones(it) }
        return "✓ respaldo leído: $nuevos borrador${if (nuevos == 1) "" else "es"} nuevo${if (nuevos == 1) "" else "s"}, $cambiados actualizado${if (cambiados == 1) "" else "s"}"
    }

    /** Sin conexión: lo elegido queda en la cola y sale solo cuando vuelve la red. */
    fun encolar() {
        val sel = seleccion.toSet()
        guardarLista(borradores.map { if (it.id in sel) it.copy(porSubir = true) else it })
        aviso = "${sel.size} en la cola: se sube${if (sel.size == 1) "" else "n"} cuando vuelva la conexión"
        seleccion.clear()
    }

    fun nuevoPoema() {
        ed = Edicion(Borrador(versos = listOf(Verso()), topes = Poema.TOPES), esNuevo = true)
        pantalla = Pantalla.VERSO
    }

    /** Estrella nueva, en prosa (nota) o en verso: al subirla va directo al sitio. */
    fun nuevaEstrella(verso: Boolean) {
        ed = if (verso) Edicion(Borrador(versos = listOf(Verso()), topes = Poema.TOPES, estrella = true), esNuevo = true)
        else Edicion(Borrador(estrella = true), esNuevo = true)
        pantalla = if (verso) Pantalla.VERSO else Pantalla.EDITOR
    }

    /** Cambia el modo de la pantalla principal; lo elegido en el otro modo se suelta. */
    fun cambiarModo(m: String) {
        if (ajustes.modo == m) return
        ajustes.modo = m
        ajustes.guardar()
        seleccion.clear()
    }

    fun abrir(b: Borrador) {
        ed = Edicion(b, esNuevo = false)
        pantalla = if (b.esPoema) Pantalla.VERSO else Pantalla.EDITOR
    }

    fun cerrarEdicion() {
        ed = null
        almacen.guardarSesion(null)
        pantalla = Pantalla.PRINCIPAL
    }

    /** «Guardar borrador»: queda en el celular, con su fecha de modificación. */
    fun guardar(): String? {
        val e = ed ?: return null
        e.volcar()
        val ahora = Instant.now().toString()
        val partes = e.partesActuales()
        val elegido = e.elegido
        if (!e.base.esCopia && !e.vaNuevo && elegido == null) return "Elegí a qué posteo se suma."
        val lista = borradores.toMutableList()
        val pos = lista.indexOfFirst { it.id == e.base.id }
        if (!e.base.esCopia && !e.vaNuevo && elegido!!.startsWith("local:")) {
            // Sumar a un borrador del tallercito: se arma un texto por acumulación,
            // siempre al final.
            val destinoId = elegido.removePrefix("local:")
            val i = lista.indexOfFirst { it.id == destinoId }
            if (i < 0) return "Ese borrador ya no está."
            val t = lista[i]
            val suma = partes.map { it.copy(titulo = it.titulo.ifEmpty { e.titulo.trim() }, origenCapitulo = null) }
            lista[i] = t.copy(partes = t.partes + suma, modificado = ahora)
            if (pos >= 0) lista.removeAt(pos)
        } else {
            val destino = when {
                e.base.esCopia -> e.base.destino
                e.vaNuevo -> Destino()
                else -> elegido!!.removePrefix("sitio:").let { slug -> Destino("existente", slug, obras.find { it.slug == slug }?.titulo ?: slug) }
            }
            val b = e.base.copy(titulo = e.titulo.trim(), partes = partes, destino = destino, modificado = ahora,
                versos = e.versos?.toList(), topes = if (e.versos != null) e.topes else null, anclas = e.anclas.toList(), cuaderno = e.cuaderno.trim(),
                estrella = e.estrella && !e.base.esCopia, nocturno = e.nocturno && e.vaNuevo && !e.base.esCopia)
            if (pos >= 0) lista[pos] = b else lista.add(0, b)
        }
        guardarLista(lista)
        lista.firstOrNull { it.id == e.base.id }?.let { almacen.guardarVersion(it) }
        cerrarEdicion()
        return null
    }

    fun descartarSeleccion() {
        val sel = seleccion.toSet()
        guardarLista(borradores.filter { it.id !in sel })
        sel.forEach { almacen.borrarVersiones(it) }
        aviso = "${sel.size} borrador${if (sel.size == 1) "" else "es"} descartado${if (sel.size == 1) "" else "s"}"
    }

    fun guardarLlave(l: String?) { llaves.guardar(l); llave = l }

    /** Ante un 401, pregunta de nuevo antes de borrar la llave: solo la borra si el sitio confirma que no vale. */
    private suspend fun llaveSigueValiendo(l: String): Boolean = try {
        withContext(Dispatchers.IO) { Red.pedir("/api/tallercito/yo", null, l) }; true
    } catch (e: ErrorRed) { e.codigo != 401 } catch (e: Exception) { true }

    /** Baja las copias del taller y la lista de posteos del sitio. */
    suspend fun sincronizar() {
        if (!enLinea) return
        if (llave != null && !ocupado && borradores.any { it.porSubir }) subir(borradores.filter { it.porSubir }.map { it.id }.toSet())
        runCatching { withContext(Dispatchers.IO) { Red.obrasDelSitio() } }.onSuccess { o ->
            if (o.isNotEmpty()) { obras = o; almacen.guardarObras(o) }
        }
        val l = llave ?: return
        try {
            val r = withContext(Dispatchers.IO) { Red.pedir("/api/tallercito/salientes", null, l) }
            val a = r.optJSONArray("copias") ?: JSONArray()
            if (a.length() == 0) return
            val ids = mutableListOf<String>()
            val nuevos = (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
                ids.add(o.getString("id"))
                val ps = o.optJSONArray("partes") ?: JSONArray()
                Borrador(
                    id = "copia-" + o.getString("id"),
                    titulo = o.optString("titulo"),
                    partes = (0 until ps.length()).map { parteDe(ps.getJSONObject(it)) }.ifEmpty { listOf(Parte()) },
                    destino = destinoDe(o.optJSONObject("destino")),
                    creado = o.optString("enviado").ifEmpty { Instant.now().toString() },
                )
            }.filter { n -> borradores.none { it.id == n.id } }
            guardarLista(nuevos + borradores)
            withContext(Dispatchers.IO) { Red.pedir("/api/tallercito/salientes/recibido", JSONObject().put("ids", JSONArray(ids)), l) }
            if (nuevos.isNotEmpty()) aviso = "↓ llegó${if (nuevos.size == 1) " 1 copia" else "ron ${nuevos.size} copias"} desde el taller"
        } catch (e: ErrorRed) {
            if (e.codigo == 401 && !llaveSigueValiendo(l)) { guardarLlave(null); aviso = "El taller revocó este celular: vinculalo de nuevo." }
        } catch (e: Exception) { /* sin red estable: se intenta la próxima vez */ }
    }

    /** Sube lo seleccionado a la bandeja: entra como borrador, no se publica. */
    suspend fun subir(ids: Set<String> = seleccion.toSet()) {
        val l = llave ?: run { pantalla = Pantalla.VINCULAR; return }
        val sel = borradores.filter { it.id in ids }
        if (sel.isEmpty()) return
        ocupado = true
        try {
            val cuerpo = JSONObject().put("borradores", JSONArray(sel.map { it.paraSubir().json().put("idLocal", it.id) }))
            val r = withContext(Dispatchers.IO) { Red.pedir("/api/tallercito/subir", cuerpo, l) }
            val ok = r.optJSONArray("ok") ?: JSONArray()
            val res = (0 until ok.length()).map { ok.getJSONObject(it) }
            val subidos = res.map { it.optString("idLocal") }.toSet()
            guardarLista(borradores.filter { it.id !in subidos })
            aviso = avisoSubida(res.count { it.optString("estrella") == "directa" }, res.count { it.optString("estrella") == "taller" }, res.count { !it.has("estrella") })
        } catch (e: ErrorRed) {
            if (e.codigo == 401 && !llaveSigueValiendo(l)) { guardarLlave(null); aviso = "El celular no está vinculado: vinculalo de nuevo." }
            else aviso = "No se pudo subir: ${e.message}"
        } catch (e: Exception) {
            val ids2 = sel.map { it.id }.toSet()
            guardarLista(borradores.map { if (it.id in ids2) it.copy(porSubir = true) else it })
            aviso = "No se pudo subir (¿sin conexión?). Queda en la cola y sale solo cuando vuelva la red."
        } finally { ocupado = false }
    }

    suspend fun vincular(codigo: String): String? = try {
        val r = withContext(Dispatchers.IO) {
            Red.pedir("/api/tallercito/vincular", JSONObject().put("codigo", codigo).put("nombre", Build.MANUFACTURER + " " + Build.MODEL))
        }
        guardarLlave(r.getString("llave"))
        aviso = "✓ celular vinculado con el taller"
        pantalla = Pantalla.PRINCIPAL
        sincronizar()
        null
    } catch (e: ErrorRed) { e.message } catch (e: Exception) { "Sin conexión con el sitio." }
}

const val ACCION_NOTA = "space.p314b.tallercito.NOTA"
const val ACCION_POEMA = "space.p314b.tallercito.POEMA"
const val ACCION_DICTAR = "space.p314b.tallercito.DICTAR"
const val ACCION_SEMILLA = "space.p314b.tallercito.SEMILLA"
private val ATAJOS = setOf(ACCION_NOTA, ACCION_POEMA, ACCION_DICTAR, ACCION_SEMILLA)

class MainActivity : ComponentActivity() {
    private lateinit var est: Estado
    private var alDesbloquear: (() -> Unit)? = null

    private val confirmar = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == RESULT_OK) alDesbloquear?.invoke()
        alDesbloquear = null
    }

    private var alMicrofono: ((Boolean) -> Unit)? = null
    private val microfono = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        alMicrofono?.invoke(ok)
        alMicrofono = null
    }

    private val exportar = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) est.aviso = runCatching {
            contentResolver.openOutputStream(uri)?.use { it.write(est.almacen.respaldo().toString(1).toByteArray()) }
            "✓ respaldo guardado"
        }.getOrElse { "No se pudo guardar el respaldo." }
    }
    private val importar = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) est.aviso = runCatching {
            val txt = contentResolver.openInputStream(uri)?.use { it.bufferedReader().readText() } ?: ""
            est.importar(JSONObject(txt))
        }.getOrElse { "No se pudo leer ese archivo." }
    }

    private val carpeta = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            est.ajustes.carpeta = uri.toString(); est.ajustes.guardar()
            est.borradores.forEach { Carpeta.copiar(this, uri.toString(), it) }
            est.aviso = "✓ los borradores se copian en esa carpeta"
        }
    }
    private var aExportar: Pair<Borrador, String>? = null
    private val exportadores = Exportar.MIME.mapValues { (_, mime) ->
        registerForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
            val x = aExportar; aExportar = null
            if (uri != null && x != null) est.aviso = runCatching {
                contentResolver.openOutputStream(uri)?.use { Exportar.escribir(this, x.first, x.second, it) }
                "✓ exportado"
            }.getOrElse { "No se pudo exportar: ${it.message}" }
        }
    }
    private var audioAGuardar: java.io.File? = null
    private val guardarAudio = registerForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val f = audioAGuardar; audioAGuardar = null
        if (uri != null && f != null) est.aviso = runCatching {
            contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            "✓ audio guardado en el teléfono"
        }.getOrElse { "No se pudo guardar el audio." }
    }

    private val red = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { runOnUiThread { est.enLinea = true; lifecycleScope.launch { est.sincronizar() } } }
        override fun onLost(network: Network) { runOnUiThread { est.enLinea = hayRed() } }
    }

    private fun hayRed(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cap = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return cap.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        est = Estado(Almacen(this), Llave(this), Ajustes(this))
        TAM_PANTALLA = est.ajustes.letra
        est.almacen.sesion()?.let { runCatching { val e = Edicion.de(it); est.ed = e; est.pantalla = if (e.versos != null) Pantalla.VERSO else Pantalla.EDITOR } }
        est.enLinea = hayRed()
        // Descartar pide el desbloqueo del celular (PIN, patrón o huella).
        est.pedirDesbloqueo = { titulo, accion ->
            val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            val intent = if (km.isDeviceSecure) km.createConfirmDeviceCredentialIntent(titulo, "Desbloqueá el celular para confirmar.") else null
            if (intent != null) { alDesbloquear = accion; confirmar.launch(intent) } else accion()
        }
        // El dictado (apartado Verso) pide el micrófono la primera vez.
        est.pedirMicrofono = { responder ->
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) responder(true)
            else { alMicrofono = responder; microfono.launch(Manifest.permission.RECORD_AUDIO) }
        }
        est.pedirExportar = { exportar.launch("tallercito-respaldo-" + java.time.LocalDate.now() + ".json") }
        est.pedirCarpeta = { carpeta.launch(null) }
        est.pedirExportarBorrador = { b, ext -> aExportar = b to ext; exportadores[ext]?.launch(Exportar.nombre(b, ext)) }
        est.pedirGuardarAudio = { f, t -> audioAGuardar = f; guardarAudio.launch(t.ifBlank { "audio" }.replace(Regex("[\\/:*?\"<>|]"), "-").take(50) + " " + f.name) }
        est.pedirImportar = { importar.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).registerDefaultNetworkCallback(red)
        if (savedInstanceState == null) manejar(intent)
        setContent {
            Tema {
                BackHandler(enabled = est.pantalla != Pantalla.PRINCIPAL) { atras() }
                App(est, ::atras)
            }
        }
    }

    /** Atrás del celular: un paso hacia la pantalla principal. */
    private fun atras() {
        when (est.pantalla) {
            Pantalla.VISTA -> est.pantalla = Pantalla.EDITOR
            Pantalla.DESTINO -> est.pantalla = if (est.ed?.versos != null) Pantalla.VERSO else Pantalla.VISTA
            Pantalla.VERSO -> est.pedirVolver()
            Pantalla.DICTAR -> est.pantalla = Pantalla.VERSO
            Pantalla.VINCULAR -> est.pantalla = Pantalla.PRINCIPAL
            Pantalla.AJUSTES -> est.pantalla = Pantalla.PRINCIPAL
            Pantalla.AUDIOS, Pantalla.CORPUS -> est.pantalla = when { est.ed?.versos != null -> Pantalla.VERSO; est.ed != null -> Pantalla.EDITOR; else -> Pantalla.PRINCIPAL }
            Pantalla.ANCLA, Pantalla.ESQUEMA -> est.pantalla = Pantalla.EDITOR
            Pantalla.SEMILLERO -> est.pantalla = if (est.ed != null) Pantalla.EDITOR else Pantalla.PRINCIPAL
            Pantalla.VERSIONES -> est.pantalla = if (est.ed?.versos != null) Pantalla.VERSO else Pantalla.EDITOR
            Pantalla.EDITOR -> est.pedirVolver()
            Pantalla.PRINCIPAL -> finish()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        manejar(intent)
    }

    /** Lo que llega de afuera: «compartir», los atajos del ícono y el widget. */
    private fun manejar(i: Intent?) {
        val accion = i?.action ?: return
        if (accion == Intent.ACTION_SEND) {
            i.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }?.let { est.compartido = it }
            return
        }
        if (accion !in ATAJOS) return
        // Lo que se estaba editando queda guardado antes de abrir lo nuevo.
        est.ed?.let { e -> e.sucio = true; est.autoguardar(); est.cerrarEdicion() }
        when (accion) {
            ACCION_NOTA -> est.nuevo()
            ACCION_POEMA -> est.nuevoPoema()
            ACCION_DICTAR -> { est.nuevoPoema(); est.pantalla = Pantalla.DICTAR }
            ACCION_SEMILLA -> est.pantalla = Pantalla.SEMILLERO
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { est.sincronizar() }
    }

    override fun onStop() {
        super.onStop()
        est.autoguardar()
        est.ed?.let { it.volcar(); est.almacen.guardarSesion(it.json()) }
        est.almacen.esperar()
    }

    override fun onDestroy() {
        runCatching { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(red) }
        super.onDestroy()
    }
}
