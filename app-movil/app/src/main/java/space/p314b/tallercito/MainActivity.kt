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

enum class Pantalla { PRINCIPAL, EDITOR, VISTA, DESTINO, VINCULAR, VERSO, DICTAR, VERSIONES, SEMILLERO }

/** Lo que se está editando: vive en memoria hasta «guardar borrador». */
class Edicion(val base: Borrador, val esNuevo: Boolean) {
    var titulo by mutableStateOf(base.titulo)
    val partes = base.partes.map { it.html }.toMutableStateList()
    val titulosPartes = base.partes.map { it.titulo }
    val origenes = base.partes.map { it.origenCapitulo }
    var idx by mutableIntStateOf(0)
    var sucio by mutableStateOf(false)
    var posteoNuevo by mutableStateOf(base.destino.tipo != "existente")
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

    fun json(): JSONObject = JSONObject().put("base", base.json()).put("nuevo", esNuevo).put("titulo", titulo)
        .put("partes", JSONArray(partes.toList())).put("idx", idx).put("sucio", sucio)
        .put("posteoNuevo", posteoNuevo).put("elegido", elegido ?: JSONObject.NULL)
        .also { o -> versos?.let { o.put("versos", Poema.versosJson(it)).put("topes", Poema.topesJson(topes)) } }

    companion object {
        fun de(o: JSONObject): Edicion {
            val ps = o.getJSONArray("partes")
            val b0 = borradorDe(o.getJSONObject("base"))
            val base = Poema.versosDe(o.optJSONArray("versos"))?.let { b0.copy(versos = it, topes = Poema.topesDe(o.optJSONArray("topes")) ?: b0.topes) } ?: b0
            val e = Edicion(base.copy(partes = base.partes.mapIndexed { i, p -> p.copy(html = ps.optString(i, p.html)) }), o.optBoolean("nuevo"))
            e.titulo = o.optString("titulo")
            e.idx = o.optInt("idx").coerceIn(0, e.partes.size - 1)
            e.sucio = o.optBoolean("sucio")
            e.posteoNuevo = o.optBoolean("posteoNuevo", true)
            e.elegido = o.optString("elegido").takeIf { it.isNotEmpty() && it != "null" }
            return e
        }
    }
}

class Estado(val almacen: Almacen, private val llaves: Llave) {
    var borradores by mutableStateOf(almacen.borradores())
    var obras by mutableStateOf(almacen.obras())
    var llave by mutableStateOf(llaves.leer())
    var enLinea by mutableStateOf(false)
    val seleccion = mutableStateListOf<String>()
    var pantalla by mutableStateOf(Pantalla.PRINCIPAL)
    var aviso by mutableStateOf<String?>(null)
    var ocupado by mutableStateOf(false)
    var ed by mutableStateOf<Edicion?>(null)
    var pedirDesbloqueo: (titulo: String, accion: () -> Unit) -> Unit = { _, a -> a() }
    var pedirMicrofono: (alResponder: (Boolean) -> Unit) -> Unit = { it(false) }
    var semillas by mutableStateOf(almacen.semillas())
    /** Texto que llegó con «compartir» desde otra app: se pregunta adónde va. */
    var compartido by mutableStateOf<String?>(null)
    var pedirExportar: () -> Unit = {}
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
        val partes = e.partes.indices.map { Parte(e.titulosPartes.getOrElse(it) { "" }, e.partes[it], e.origenes.getOrNull(it)) }
        val el = e.elegido
        val destino = when {
            e.base.esCopia -> e.base.destino
            e.posteoNuevo -> Destino()
            el != null && el.startsWith("sitio:") -> el.removePrefix("sitio:").let { slug -> Destino("existente", slug, obras.find { it.slug == slug }?.titulo ?: slug) }
            else -> e.base.destino
        }
        return e.base.copy(titulo = e.titulo.trim(), partes = partes, destino = destino, modificado = Instant.now().toString(),
            versos = e.versos?.toList(), topes = if (e.versos != null) e.topes else null)
    }

    /** Guardado continuo: cada pocos segundos, si hubo cambios, queda en la lista y en sus versiones. */
    fun autoguardar() {
        val e = ed ?: return
        if (!e.sucio) return
        val vacio = e.titulo.isBlank() && e.partes.all { Formato.textoPlano(it).isBlank() } && (e.versos?.all { it.t.isBlank() } ?: true)
        if (vacio) return
        val b = armar(e)
        val l = borradores.toMutableList()
        val pos = l.indexOfFirst { it.id == b.id }
        if (pos >= 0) l[pos] = b.copy(porSubir = l[pos].porSubir) else l.add(0, b)
        guardarLista(l)
        almacen.guardarVersion(b)
        almacen.guardarSesion(e.json())
        e.sucio = false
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
        val partes = e.partes.indices.map { Parte(e.titulosPartes.getOrElse(it) { "" }, e.partes[it], e.origenes.getOrNull(it)) }
        val elegido = e.elegido
        if (!e.base.esCopia && !e.posteoNuevo && elegido == null) return "Elegí a qué posteo se suma."
        val lista = borradores.toMutableList()
        val pos = lista.indexOfFirst { it.id == e.base.id }
        if (!e.base.esCopia && !e.posteoNuevo && elegido!!.startsWith("local:")) {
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
                e.posteoNuevo -> Destino()
                else -> elegido!!.removePrefix("sitio:").let { slug -> Destino("existente", slug, obras.find { it.slug == slug }?.titulo ?: slug) }
            }
            val b = e.base.copy(titulo = e.titulo.trim(), partes = partes, destino = destino, modificado = ahora,
                versos = e.versos?.toList(), topes = if (e.versos != null) e.topes else null)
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
            if (e.codigo == 401) { guardarLlave(null); aviso = "El taller revocó este celular: vinculalo de nuevo." }
        } catch (e: Exception) { /* sin red estable: se intenta la próxima vez */ }
    }

    /** Sube lo seleccionado a la bandeja: entra como borrador, no se publica. */
    suspend fun subir(ids: Set<String> = seleccion.toSet()) {
        val l = llave ?: run { pantalla = Pantalla.VINCULAR; return }
        val sel = borradores.filter { it.id in ids }
        if (sel.isEmpty()) return
        ocupado = true
        try {
            val cuerpo = JSONObject().put("borradores", JSONArray(sel.map { it.json().put("idLocal", it.id) }))
            val r = withContext(Dispatchers.IO) { Red.pedir("/api/tallercito/subir", cuerpo, l) }
            val ok = r.optJSONArray("ok") ?: JSONArray()
            val subidos = (0 until ok.length()).map { ok.getJSONObject(it).optString("idLocal") }.toSet()
            guardarLista(borradores.filter { it.id !in subidos })
            aviso = "✓ ${subidos.size} subido${if (subidos.size == 1) "" else "s"} a la bandeja, como borrador"
        } catch (e: ErrorRed) {
            if (e.codigo == 401) { guardarLlave(null); aviso = "El celular no está vinculado: vinculalo de nuevo." }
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
        est = Estado(Almacen(this), Llave(this))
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
    }

    override fun onDestroy() {
        runCatching { (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(red) }
        super.onDestroy()
    }
}
