package space.p314b.tallercito

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream

/* ── Ajustes de la app (quedan en el teléfono) ── */

class Ajustes(ctx: Context) {
    private val p = ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    /** "telefono" (el reconocedor de Android) o "propio" (Vosk, sin conexión). */
    var motor by mutableStateOf(p.getString("motor", "telefono") ?: "telefono")
    var guardarAudio by mutableStateOf(p.getBoolean("audio", true))
    var contador by mutableStateOf(p.getBoolean("contador", false))
    /** Tamaño de la letra en pantalla (no cambia el posteo). */
    var letra by mutableStateOf(p.getFloat("letra", 15f))
    /** Foco: "no", "frase" o "parrafo". */
    var foco by mutableStateOf(p.getString("foco", "parrafo") ?: "parrafo")
    /** Carpeta del teléfono donde se copian los borradores como archivos (uri del árbol). */
    var carpeta by mutableStateOf(p.getString("carpeta", null))
    /** Modo de la pantalla principal: "taller" (textos y notas) o "cielo" (estrellas y poemas). */
    var modo by mutableStateOf(p.getString("modo", "taller") ?: "taller")

    fun guardar() {
        p.edit().putString("motor", motor).putBoolean("audio", guardarAudio).putBoolean("contador", contador)
            .putFloat("letra", letra).putString("foco", foco).putString("carpeta", carpeta).putString("modo", modo).apply()
    }
}

/* ── Escucha: lo común a los dos reconocedores ── */

interface Escucha {
    val activo: Boolean
    var estado: String
    fun empezar()
    fun detener()
    fun cerrar()
}

/** El reconocedor que corresponde según los ajustes. Con el motor propio
 *  y «guardar audio», lo que se dice queda también en un .wav del borrador. */
fun crearEscucha(ctx: Context, borradorId: String, alFinal: (String) -> Unit, alParcial: (String) -> Unit): Escucha {
    val aj = Ajustes(ctx)
    // El modelo se carga recién al empezar a escuchar, y fuera de la pantalla (tarda unos segundos).
    if (aj.motor == "propio" && MotorPropio.listo(ctx))
        return OidoPropio(ctx.applicationContext, if (aj.guardarAudio) { { Audios.nuevo(ctx, borradorId) } } else null, alFinal, alParcial)
    return Oido(ctx, alFinal, alParcial)
}

/* ── Motor propio: Vosk, sin conexión y sin Google ── */

object MotorPropio {
    const val URL_MODELO = "https://alphacephei.com/vosk/models/vosk-model-small-es-0.42.zip"
    const val PESO = "39 MB"
    @Volatile private var modelo: Model? = null

    private fun dir(ctx: Context) = File(ctx.filesDir, "vosk-es")
    fun listo(ctx: Context) = File(dir(ctx), "listo").exists()

    private fun ruta(ctx: Context): File? =
        dir(ctx).listFiles()?.firstOrNull { it.isDirectory && File(it, "conf").exists() } ?: dir(ctx).takeIf { File(it, "conf").exists() }

    fun cargar(ctx: Context): Model? {
        modelo?.let { return it }
        if (!listo(ctx)) return null
        val r = ruta(ctx) ?: return null
        return runCatching { Model(r.absolutePath) }.getOrNull()?.also { modelo = it }
    }

    /** Baja y descomprime el modelo en español. Bloqueante: llamar desde Dispatchers.IO. */
    fun bajar(ctx: Context, progreso: (Int) -> Unit): String? {
        val d = dir(ctx)
        d.deleteRecursively(); d.mkdirs()
        val zip = File(ctx.cacheDir, "vosk-es.zip")
        try {
            val con = URL(URL_MODELO).openConnection() as HttpURLConnection
            con.connectTimeout = 20000; con.readTimeout = 60000
            val total = con.contentLengthLong.coerceAtLeast(1)
            con.inputStream.use { ent ->
                zip.outputStream().use { sal ->
                    val buf = ByteArray(64 * 1024); var n: Int; var hecho = 0L; var ult = -1
                    while (ent.read(buf).also { n = it } > 0) {
                        sal.write(buf, 0, n); hecho += n
                        val pc = (hecho * 90 / total).toInt()
                        if (pc != ult) { ult = pc; progreso(pc) }
                    }
                }
            }
            val raiz = d.canonicalPath + File.separator
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                var e = z.nextEntry
                while (e != null) {
                    val f = File(d, e.name)
                    if (!f.canonicalPath.startsWith(raiz)) throw SecurityException("ruta inválida en el zip")
                    if (e.isDirectory) f.mkdirs() else { f.parentFile?.mkdirs(); f.outputStream().use { z.copyTo(it) } }
                    e = z.nextEntry
                }
            }
            File(d, "listo").writeText("ok")
            progreso(100)
            return null
        } catch (e: Exception) {
            d.deleteRecursively()
            return "No se pudo bajar el modelo: ${e.message ?: "sin conexión"}"
        } finally { zip.delete() }
    }

    fun borrar(ctx: Context) { modelo?.close(); modelo = null; dir(ctx).deleteRecursively() }
}

class OidoPropio(
    private val ctx: Context,
    /** Da el archivo nuevo para cada grabación (null = no grabar). */
    private val grabarEn: (() -> File)?,
    private val alFinal: (String) -> Unit,
    private val alParcial: (String) -> Unit,
) : Escucha {
    override var activo by mutableStateOf(false)
        private set
    override var estado by mutableStateOf("detenido")
    @Volatile private var corriendo = false
    private var hilo: Thread? = null
    private val h = Handler(Looper.getMainLooper())

    @SuppressLint("MissingPermission") // el permiso se pide antes de empezar
    override fun empezar() {
        if (activo) return
        activo = true; corriendo = true
        estado = "preparando el micrófono…"
        val previo = hilo
        hilo = Thread {
            // Si la grabación anterior todavía se está cerrando, se espera acá (no en la pantalla).
            runCatching { previo?.join(5000) }
            val modelo = MotorPropio.cargar(ctx)
            if (modelo == null) { h.post { estado = "no se pudo cargar el modelo de voz"; activo = false }; return@Thread }
            if (!corriendo) return@Thread
            h.post { if (activo) estado = if (grabarEn != null) "escuchando y grabando" else "escuchando" }
            val tasa = 16000
            var rec: AudioRecord? = null
            var rz: Recognizer? = null
            var wav: Wav? = null
            try {
                val min = AudioRecord.getMinBufferSize(tasa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                // MIC (no VOICE_RECOGNITION): en la mayoría de los teléfonos trae la ganancia
                // automática prendida, como el dictado del teclado; así agarra voz baja o lejana.
                rec = AudioRecord(MediaRecorder.AudioSource.MIC, tasa, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 16384))
                if (android.media.audiofx.AutomaticGainControl.isAvailable())
                    runCatching { android.media.audiofx.AutomaticGainControl.create(rec.audioSessionId)?.enabled = true }
                val ganancia = Ganancia()
                rz = Recognizer(modelo, tasa.toFloat())
                wav = grabarEn?.let { Wav(it(), tasa) }
                var ultParcial = ""
                val buf = ShortArray(2048)
                rec.startRecording()
                while (corriendo) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    ganancia.aplicar(buf, n)
                    wav?.escribir(buf, n)
                    if (rz.acceptWaveForm(buf, n)) {
                        val t = JSONObject(rz.result).optString("text")
                        h.post { alParcial(""); if (t.isNotBlank()) alFinal(t) }
                    } else {
                        val p = JSONObject(rz.partialResult).optString("partial")
                        // Solo cuando cambia: si no, la pantalla se redibuja muchas veces por segundo.
                        if (p != ultParcial) { ultParcial = p; h.post { alParcial(p) } }
                    }
                }
                val t = JSONObject(rz.finalResult).optString("text")
                h.post { alParcial(""); if (t.isNotBlank()) alFinal(t) }
            } catch (e: Exception) {
                h.post { estado = "el micrófono no respondió"; activo = false }
            } finally {
                runCatching { rec?.stop() }; runCatching { rec?.release() }
                runCatching { rz?.close() }
                runCatching { wav?.cerrar() }
            }
        }.apply { start() }
    }

    override fun detener() {
        corriendo = false
        activo = false
        estado = if (grabarEn != null) "detenido · audio guardado" else "detenido"
        // No se espera al hilo: termina solo (cierra el audio y manda lo último que oyó).
    }

    override fun cerrar() = detener()
}

/** Ganancia automática por software: sube la voz baja (hasta ×10) sin saturar la fuerte.
 *  Sigue el pico de los últimos instantes y lo lleva a ~60 % del máximo. */
class Ganancia {
    private var pico = 3000f
    private var g = 1f
    fun aplicar(b: ShortArray, n: Int) {
        var p = 0
        for (k in 0 until n) { val v = kotlin.math.abs(b[k].toInt()); if (v > p) p = v }
        // el pico sube rápido y baja despacio (no amplifica el silencio entre palabras de golpe)
        pico = if (p > pico) p.toFloat() else pico * 0.995f + p * 0.005f
        pico = pico.coerceAtLeast(400f) // por debajo de esto es ruido de fondo: no se sigue subiendo
        val objetivo = (19000f / pico).coerceIn(1f, 10f)
        g += (objetivo - g) * 0.2f
        if (g <= 1.01f) return
        for (k in 0 until n) b[k] = (b[k] * g).toInt().coerceIn(-32767, 32767).toShort()
    }
}

/** Archivo WAV (PCM 16 bits, mono) que se escribe mientras se graba. */
class Wav(f: File, private val tasa: Int) {
    private val raf = RandomAccessFile(f, "rw").apply { setLength(0); write(ByteArray(44)) }
    private var bytes = 0L

    fun escribir(b: ShortArray, n: Int) {
        val out = ByteArray(n * 2)
        for (k in 0 until n) { out[2 * k] = (b[k].toInt() and 0xFF).toByte(); out[2 * k + 1] = ((b[k].toInt() shr 8) and 0xFF).toByte() }
        raf.write(out); bytes += out.size
    }

    fun cerrar() {
        fun le32(v: Long) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte())
        fun le16(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        raf.seek(0)
        raf.write("RIFF".toByteArray()); raf.write(le32(36 + bytes)); raf.write("WAVE".toByteArray())
        raf.write("fmt ".toByteArray()); raf.write(le32(16)); raf.write(le16(1)); raf.write(le16(1))
        raf.write(le32(tasa.toLong())); raf.write(le32(tasa * 2L)); raf.write(le16(2)); raf.write(le16(16))
        raf.write("data".toByteArray()); raf.write(le32(bytes))
        raf.close()
    }
}

/* ── Audios de cada borrador: files/audios/<id>/<fecha>.wav ── */

object Audios {
    private val NOMBRE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")
    fun dir(ctx: Context, id: String) = File(ctx.filesDir, "audios/$id")
    fun nuevo(ctx: Context, id: String): File = dir(ctx, id).apply { mkdirs() }.let { File(it, LocalDateTime.now().format(NOMBRE) + ".wav") }
    fun de(ctx: Context, id: String): List<File> =
        dir(ctx, id).listFiles()?.filter { it.name.endsWith(".wav") && it.length() > 44 }?.sortedByDescending { it.name } ?: emptyList()
    fun todos(ctx: Context): List<Pair<String, File>> =
        File(ctx.filesDir, "audios").listFiles()?.flatMap { d -> de(ctx, d.name).map { d.name to it } }?.sortedByDescending { it.second.name } ?: emptyList()
    /** Duración en segundos (16 kHz, 16 bits, mono). */
    fun segundos(f: File) = ((f.length() - 44) / 32000L).toInt()
}

/* ── Escuchar el texto leído por la voz del teléfono ── */

class Lector(private val ctx: Context) {
    var hablando by mutableStateOf(false)
        private set
    private var listo = false
    private var pendiente: List<String>? = null
    /** La voz del teléfono se prende recién la primera vez que se usa. */
    private var tts: TextToSpeech? = null

    private fun motor(): TextToSpeech = tts ?: TextToSpeech(ctx.applicationContext) { ok ->
        listo = ok == TextToSpeech.SUCCESS
        if (listo) {
            tts?.let { t ->
                val r = t.setLanguage(Locale("es", "AR"))
                if (r < TextToSpeech.LANG_AVAILABLE) t.setLanguage(Locale("es"))
            }
            pendiente?.let { pendiente = null; leer(it) }
        } else { hablando = false; pendiente = null }
    }.also { tts = it }

    /** Lee cada renglón con una pausa corta entre uno y otro. */
    fun leer(renglones: List<String>) {
        val tts = motor()
        if (!listo) { pendiente = renglones; hablando = true; return }
        tts.stop()
        hablando = true
        renglones.forEachIndexed { i, r ->
            if (r.isBlank()) tts.playSilentUtterance(600, TextToSpeech.QUEUE_ADD, "p$i")
            else tts.speak(r, TextToSpeech.QUEUE_ADD, null, "r$i")
        }
        tts.playSilentUtterance(10, TextToSpeech.QUEUE_ADD, "fin")
        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { if (id == "fin") hablando = false }
            @Deprecated("") override fun onError(id: String?) { hablando = false }
        })
    }

    fun parar() { pendiente = null; tts?.stop(); hablando = false }
    fun cerrar() { pendiente = null; tts?.stop(); tts?.shutdown(); tts = null }
}
