package space.p314b.tallercito
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
// Copia de Verso.kt (líneas 95-120): lo que Datos.kt necesita, sin Compose.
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
}
