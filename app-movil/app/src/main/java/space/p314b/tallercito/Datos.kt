package space.p314b.tallercito

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/* ── Modelo ── */

/** Una parte del borrador: una nota, o un capítulo de una copia del taller. */
data class Parte(val titulo: String = "", val html: String = "", val origenCapitulo: String? = null, val resumen: String = "")

/** Un tramo marcado en el celular que apunta a un texto del sitio: llega al taller como diagonal pendiente. */
data class Ancla(val texto: String, val parte: Int, val slug: String, val titulo: String)

fun Ancla.json(): JSONObject = JSONObject().put("texto", texto).put("parte", parte).put("hacia", JSONObject().put("slug", slug).put("titulo", titulo))
fun anclaDe(o: JSONObject) = Ancla(o.optString("texto"), o.optInt("parte"), o.optJSONObject("hacia")?.optString("slug").orEmpty(), o.optJSONObject("hacia")?.optString("titulo").orEmpty())

/** Adónde va al subir: posteo nuevo, sumar a uno del sitio, o copia que vuelve. */
data class Destino(val tipo: String = "nuevo", val slug: String = "", val titulo: String = "")

data class Borrador(
    val id: String = UUID.randomUUID().toString(),
    val titulo: String = "",
    val partes: List<Parte> = listOf(Parte()),
    val destino: Destino = Destino(),
    val creado: String = Instant.now().toString(),
    val modificado: String = Instant.now().toString(),
    /** Solo en los poemas (apartado Verso): los versos con su disposición y los topes de tabulación. */
    val versos: List<Verso>? = null,
    val topes: List<Float>? = null,
    /** Quedó en la cola: se sube solo cuando vuelve la conexión. */
    val porSubir: Boolean = false,
    val anclas: List<Ancla> = emptyList(),
    /** Cuaderno (proyecto) al que pertenece; vacío = suelto. */
    val cuaderno: String = "",
    /** Estrella: al subirla va directo al sitio, publicada, con la categoría «no teología». */
    val estrella: Boolean = false,
    /** Horario de protección al menor: en el celular del lector aparece solo entre las 23 y las 6. */
    val nocturno: Boolean = false,
) {
    val esCopia get() = destino.tipo == "copia"
    val esPoema get() = versos != null
    /** Va en el modo «estrellas y poemas» (el otro es «taller»: textos y notas). */
    val delCielo get() = estrella || esPoema
}

/** Un posteo del sitio (de corpus.json), para «sumar a un posteo existente». */
data class ObraSitio(val slug: String, val titulo: String, val tipo: String)

fun Parte.json() = JSONObject().put("titulo", titulo).put("html", html)
    .put("origen", origenCapitulo?.let { JSONObject().put("capitulo", it) } ?: JSONObject.NULL)
    .also { if (resumen.isNotBlank()) it.put("resumen", resumen) }

fun Destino.json() = JSONObject().put("tipo", tipo).put("slug", slug).put("titulo", titulo)

fun Borrador.json() = JSONObject().put("id", id).put("titulo", titulo)
    .put("partes", JSONArray(partes.map { it.json() }))
    .put("destino", destino.json()).put("creado", creado).put("modificado", modificado)
    .put("porSubir", porSubir)
    .also { o -> if (anclas.isNotEmpty()) o.put("anclas", JSONArray(anclas.map { it.json() })); if (cuaderno.isNotBlank()) o.put("cuaderno", cuaderno) }
    .also { o -> if (estrella) o.put("estrella", true); if (nocturno) o.put("nocturno", true) }
    .also { o -> versos?.let { o.put("versos", Poema.versosJson(it)) }; topes?.let { o.put("topes", Poema.topesJson(it)) } }

fun parteDe(o: JSONObject) = Parte(
    o.optString("titulo"), o.optString("html"),
    o.optJSONObject("origen")?.optString("capitulo")?.takeIf { it.isNotEmpty() },
    o.optString("resumen"),
)

/** Lo que se sube: sin las notas al margen (párrafos o versos que empiezan con «%»). */
fun Borrador.paraSubir(): Borrador = copy(
    partes = partes.map { it.copy(html = Formato.sinNotas(it.html)) },
    versos = versos?.filter { !it.t.trimStart().startsWith("%") },
)

fun destinoDe(o: JSONObject?) = if (o == null) Destino() else Destino(o.optString("tipo", "nuevo"), o.optString("slug"), o.optString("titulo"))

fun borradorDe(o: JSONObject): Borrador {
    val ps = o.optJSONArray("partes") ?: JSONArray()
    return Borrador(
        id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
        titulo = o.optString("titulo"),
        partes = (0 until ps.length()).map { parteDe(ps.getJSONObject(it)) }.ifEmpty { listOf(Parte()) },
        destino = destinoDe(o.optJSONObject("destino")),
        creado = o.optString("creado").ifEmpty { Instant.now().toString() },
        modificado = o.optString("modificado").ifEmpty { Instant.now().toString() },
        versos = Poema.versosDe(o.optJSONArray("versos")),
        topes = Poema.topesDe(o.optJSONArray("topes")),
        porSubir = o.optBoolean("porSubir"),
        anclas = o.optJSONArray("anclas")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it)?.let(::anclaDe) } } ?: emptyList(),
        cuaderno = o.optString("cuaderno"),
        estrella = o.optBoolean("estrella"),
        nocturno = o.optBoolean("nocturno"),
    )
}

/** Qué pasó al subir: borradores a la bandeja y estrellas (directo al sitio, o a la bandeja si el sitio no las publica solo). */
fun avisoSubida(directas: Int, porTaller: Int, borradores: Int): String {
    fun n(k: Int, uno: String, varios: String) = "$k " + if (k == 1) uno else varios
    val partes = listOfNotNull(
        if (borradores > 0) n(borradores, "a la bandeja, como borrador", "a la bandeja, como borradores") else null,
        if (directas > 0) n(directas, "estrella directo al sitio: se publica sola", "estrellas directo al sitio: se publican solas") else null,
        if (porTaller > 0) n(porTaller, "estrella a la bandeja: se publica al incorporarla en el taller", "estrellas a la bandeja: se publican al incorporarlas en el taller") else null,
    )
    return if (partes.isEmpty()) "✓ 0 subidos" else "✓ subido: " + partes.joinToString(" · ")
}

/** Una frase suelta del semillero. */
data class Semilla(val id: String = UUID.randomUUID().toString(), val texto: String, val fecha: String = Instant.now().toString())

/* ── Memoria local: todo queda en el celular hasta que se sube ── */

class Almacen(val ctx: Context) {
    private val dir = ctx.filesDir

    private fun leer(nombre: String): String? = File(dir, nombre).takeIf { it.exists() }?.readText()
    private fun escribir(nombre: String, texto: String, respaldo: Boolean = false) {
        val f = File(dir, nombre)
        if (respaldo && f.exists()) runCatching { f.copyTo(File(dir, "$nombre.bak"), overwrite = true) }
        val tmp = File(dir, "$nombre.tmp")
        tmp.writeText(texto)
        tmp.renameTo(f)
    }

    /** Aviso para la pantalla si hubo que abrir la copia anterior de los borradores. */
    var recuperado: String? = null
        private set

    private fun listaDe(t: String): List<Borrador>? = try {
        val a = JSONArray(t)
        (0 until a.length()).map { borradorDe(a.getJSONObject(it)) }
    } catch (e: Exception) { null }

    /* Si borradores.json no se puede leer (p. ej. el celular se apagó mientras
       se escribía), no se devuelve una lista vacía que el próximo guardado
       pisaría: el archivo ilegible queda aparte (borradores.json.roto-<hora>)
       y se abre la copia anterior (borradores.json.bak). */
    fun borradores(): List<Borrador> {
        val f = File(dir, "borradores.json")
        val bak = { leer("borradores.json.bak")?.let(::listaDe) }
        val txt = leer("borradores.json") ?: return bak() ?: emptyList()
        listaDe(txt)?.let { return it }
        runCatching { f.renameTo(File(dir, "borradores.json.roto-" + System.currentTimeMillis())) }
        val l = bak()
        recuperado = if (l != null) "Los borradores no se podían leer: abrí la copia anterior. El archivo dañado quedó guardado aparte."
            else "Los borradores no se podían leer y no había copia anterior. El archivo dañado quedó guardado aparte."
        return l ?: emptyList()
    }

    /** Las escrituras a disco van de a una, fuera de la pantalla (así no se traba al escribir). */
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private fun despues(f: () -> Unit) { io.execute { runCatching(f) } }

    /** Espera a que termine lo pendiente (al salir de la app). */
    fun esperar() { runCatching { io.submit {}.get(3, java.util.concurrent.TimeUnit.SECONDS) } }

    fun guardarBorradores(l: List<Borrador>) { val copia = l.toList(); despues { escribir("borradores.json", JSONArray(copia.map { it.json() }).toString(), respaldo = true) } }

    fun obras(): List<ObraSitio> = try {
        val a = JSONArray(leer("obras.json") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it).let { o -> ObraSitio(o.getString("slug"), o.getString("titulo"), o.getString("tipo")) } }
    } catch (e: Exception) { emptyList() }

    fun guardarObras(l: List<ObraSitio>) = escribir("obras.json",
        JSONArray(l.map { JSONObject().put("slug", it.slug).put("titulo", it.titulo).put("tipo", it.tipo) }).toString())

    /* Versiones de cada borrador: versiones/<id>.json, de la más nueva a la más vieja (hasta 40).
       Mientras se escribe, la más nueva se va pisando; cada 10 minutos queda una fija. */
    fun versiones(id: String): List<Borrador> = try {
        val a = JSONArray(leer("versiones/$id.json") ?: "[]")
        (0 until a.length()).map { borradorDe(a.getJSONObject(it)) }
    } catch (e: Exception) { emptyList() }

    fun guardarVersion(b: Borrador) = despues { guardarVersionYa(b) }

    private fun guardarVersionYa(b: Borrador) {
        File(dir, "versiones").mkdirs()
        val hay = runCatching { JSONArray(leer("versiones/${b.id}.json") ?: "[]") }.getOrDefault(JSONArray())
        val o = b.copy(porSubir = false).json()
        val desde = hay.optJSONObject(0)?.optString("abierta")?.takeIf { it.isNotEmpty() }
        val reciente = desde != null && runCatching {
            java.time.Duration.between(Instant.parse(desde), Instant.parse(b.modificado)).toMinutes() < 10
        }.getOrDefault(false)
        val l = mutableListOf<JSONObject>()
        o.put("abierta", if (reciente) desde else b.modificado)
        l.add(o)
        for (k in (if (reciente) 1 else 0) until hay.length()) hay.optJSONObject(k)?.let { l.add(it) }
        escribir("versiones/${b.id}.json", JSONArray(l.take(40)).toString())
    }

    fun borrarVersiones(id: String) { File(dir, "versiones/$id.json").delete() }

    fun semillas(): List<Semilla> = try {
        val a = JSONArray(leer("semillero.json") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it).let { o -> Semilla(o.getString("id"), o.getString("texto"), o.optString("fecha")) } }
    } catch (e: Exception) { emptyList() }

    fun guardarSemillas(l: List<Semilla>) = escribir("semillero.json",
        JSONArray(l.map { JSONObject().put("id", it.id).put("texto", it.texto).put("fecha", it.fecha) }).toString())

    /** Todo en un solo JSON: borradores, semillero y versiones (para el respaldo). */
    fun respaldo(): JSONObject {
        val v = JSONObject()
        File(dir, "versiones").listFiles()?.forEach { f -> if (f.name.endsWith(".json")) runCatching { v.put(f.name.removeSuffix(".json"), JSONArray(f.readText())) } }
        return JSONObject().put("app", "tallercito").put("formato", 1).put("fecha", Instant.now().toString())
            .put("borradores", JSONArray(leer("borradores.json") ?: "[]"))
            .put("semillero", JSONArray(leer("semillero.json") ?: "[]"))
            .put("versiones", v)
    }

    /** Suma las versiones de un respaldo a las que hay (sin repetir). */
    fun sumarVersiones(v: JSONObject) {
        File(dir, "versiones").mkdirs()
        for (id in v.keys()) {
            if (id.contains('/') || id.contains("..")) continue
            val nuevas = v.optJSONArray(id) ?: continue
            val hay = JSONArray(leer("versiones/$id.json") ?: "[]")
            val vistas = (0 until hay.length()).map { hay.getJSONObject(it).optString("modificado") }.toMutableSet()
            for (k in 0 until nuevas.length()) nuevas.optJSONObject(k)?.let { o -> if (vistas.add(o.optString("modificado"))) hay.put(o) }
            escribir("versiones/$id.json", hay.toString())
        }
    }

    /** Lo que se estaba editando, por si Android cierra la app en el medio. */
    fun sesion(): JSONObject? = try { leer("sesion.json")?.let { JSONObject(it) } } catch (e: Exception) { null }
    fun guardarSesion(o: JSONObject?) {
        val t = o?.toString()
        despues { if (t == null) File(dir, "sesion.json").delete() else escribir("sesion.json", t) }
    }
}

/* ── La llave del celular, cifrada con el almacén de claves de Android ── */

class Llave(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("llave", Context.MODE_PRIVATE)
    private val alias = "tallercito"

    private fun clave(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return kg.generateKey()
    }

    fun guardar(llave: String?) {
        if (llave == null) { prefs.edit().remove("v").apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, clave())
        val ct = c.doFinal(llave.toByteArray())
        prefs.edit().putString("v", Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)).apply()
    }

    fun leer(): String? = try {
        val v = prefs.getString("v", null) ?: return null
        val (iv, ct) = v.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, clave(), GCMParameterSpec(128, iv))
        String(c.doFinal(ct))
    } catch (e: Exception) { null }
}

/* ── Red: el buzón del sitio (worker/tallercito.js) ── */

class ErrorRed(val codigo: Int, mensaje: String) : Exception(mensaje)

object Red {
    const val BASE = "https://www.p314b.space"

    /** Bloqueante: llamar desde Dispatchers.IO. */
    fun pedir(ruta: String, cuerpo: JSONObject? = null, llave: String? = null): JSONObject {
        val con = URL(BASE + ruta).openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15000
            con.readTimeout = 30000
            con.setRequestProperty("Accept", "application/json")
            con.setRequestProperty("User-Agent", "tallercito-android")
            if (llave != null) con.setRequestProperty("Authorization", "Tallercito $llave")
            if (cuerpo != null) {
                con.requestMethod = "POST"
                con.doOutput = true
                con.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                con.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
            }
            val cod = con.responseCode
            val txt = (if (cod in 200..299) con.inputStream else con.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val o = try { JSONObject(txt) } catch (e: Exception) { JSONObject() }
            if (cod !in 200..299) throw ErrorRed(cod, o.optString("error").ifEmpty { "el sitio respondió $cod" })
            return o
        } finally { con.disconnect() }
    }

    /** Los posteos de texto y nota publicados (para sumar a uno). */
    fun obrasDelSitio(): List<ObraSitio> {
        val con = URL("$BASE/corpus.json").openConnection() as HttpURLConnection
        try {
            con.connectTimeout = 15000
            con.readTimeout = 30000
            val o = JSONObject(con.inputStream.bufferedReader().use { it.readText() })
            val a = o.optJSONArray("obras") ?: JSONArray()
            return (0 until a.length()).map { a.getJSONObject(it) }
                .filter { it.optString("tipo_nodo") == "post" && it.optString("tipo") != "pdf" }
                .map { ObraSitio(it.getString("id"), it.optString("titulo").trim().ifEmpty { it.getString("id") }, if (it.optString("tipo") == "nota") "nota" else "texto") }
        } finally { con.disconnect() }
    }
}
