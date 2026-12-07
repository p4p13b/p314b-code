package space.p314b.tallercito

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/* ── Versiones de un borrador (guardado continuo) y comparar ── */

/** Texto de un borrador, párrafo por párrafo (para comparar). */
fun parrafosDe(b: Borrador): List<String> =
    b.versos?.map { it.t } ?: b.partes.flatMap { Formato.textoPlano(it.html).split('\n') }

/** Comparación por párrafos: (tipo, texto) con tipo "=", "+" o "−". */
fun comparar(antes: List<String>, ahora: List<String>): List<Pair<String, String>> {
    val n = antes.size; val m = ahora.size
    val t = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) for (j in m - 1 downTo 0)
        t[i][j] = if (antes[i] == ahora[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
    val r = mutableListOf<Pair<String, String>>()
    var i = 0; var j = 0
    while (i < n && j < m) {
        when {
            antes[i] == ahora[j] -> { r.add("=" to antes[i]); i++; j++ }
            t[i + 1][j] >= t[i][j + 1] -> { r.add("−" to antes[i]); i++ }
            else -> { r.add("+" to ahora[j]); j++ }
        }
    }
    while (i < n) r.add("−" to antes[i++])
    while (j < m) r.add("+" to ahora[j++])
    return r
}

@Composable
fun ColumnScope.Versiones(est: Estado, ed: Edicion) {
    val actual = remember { est.armar(ed) }
    val lista = remember { est.almacen.versiones(ed.base.id) }
    var abierta by remember { mutableStateOf<Borrador?>(null) }
    val volver = { est.pantalla = if (ed.versos != null) Pantalla.VERSO else Pantalla.EDITOR }
    Arriba("← volver", "versiones", alIzq = volver)
    val a = abierta
    if (a == null) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Hueco(12)
            Serif("Se guarda solo mientras escribís. Cada 10 minutos queda una versión fija; se conservan las últimas 40.", 14.sp, c.muted)
            Hueco(10)
            if (lista.isEmpty()) Serif("Todavía no hay versiones de este borrador.", 15.sp, c.muted)
            LazyColumn(Modifier.weight(1f)) {
                items(lista) { v ->
                    val pal = parrafosDe(v).sumOf { p -> p.split(Regex("\\s+")).count { it.isNotBlank() } }
                    Row(Modifier.fillMaxWidth().clickable { abierta = v }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Serif(v.titulo.ifBlank { "(sin título)" }, 17.sp, c.ink, italic = true)
                            Mono("${fecha(v.modificado)} · $pal pal.", 11.sp)
                        }
                        Mono("ver ›", 11.sp, c.red, mayus = true)
                    }
                    Linea()
                }
            }
        }
    } else {
        val dif = remember(a) { comparar(parrafosDe(a), parrafosDe(actual)) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
            Mono("versión del ${fecha(a.modificado)} → ahora", 11.sp, c.ink, mayus = true)
            Hueco(4)
            Mono("tachado: lo que tenía esa versión · rojo: lo que hay ahora", 10.5.sp, c.ghost)
            Hueco(12)
            dif.forEach { (tipo, txt) ->
                if (txt.isBlank() && tipo == "=") { Hueco(8); return@forEach }
                when (tipo) {
                    "=" -> Serif(txt, 15.sp, c.muted)
                    "+" -> Serif("＋ $txt", 15.sp, c.red)
                    else -> Serif("− $txt", 15.sp, c.ghost, italic = true)
                }
                Hueco(4)
            }
            if (dif.none { it.first != "=" }) Serif("Sin diferencias de texto (puede haber cambios de formato).", 14.sp, c.muted)
        }
        Abajo {
            Boton("← lista", Modifier, primario = false) { abierta = null }
            Boton("volver a esta versión", Modifier.weight(1f)) { est.restaurar(a) }
        }
    }
}

/* ── Semillero: frases sueltas que después van a un borrador ── */

@Composable
fun ColumnScope.Semillero(est: Estado) {
    var nueva by remember { mutableStateOf("") }
    val ed = est.ed
    Arriba(if (ed != null) "← editor" else "← principal", "semillero · ${est.semillas.size}",
        alIzq = { est.pantalla = if (ed != null) Pantalla.EDITOR else Pantalla.PRINCIPAL })
    Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
        Hueco(12)
        Box(Modifier.fillMaxWidth().background(c.bg2).border(1.dp, c.rule).padding(10.dp)) {
            BasicTextField(nueva, { nueva = it }, Modifier.fillMaxWidth().heightIn(min = 60.dp),
                textStyle = TextStyle(color = c.ink, fontSize = 17.sp, fontFamily = Garamond), cursorBrush = SolidColor(c.red),
                decorationBox = { inner -> Box { if (nueva.isEmpty()) Serif("Una frase, una imagen, algo oído…", 17.sp, c.ghost, italic = true); inner() } })
        }
        Hueco(8)
        Boton("＋ al semillero", Modifier.fillMaxWidth(), habilitado = nueva.isNotBlank()) { est.sumarSemilla(nueva); nueva = "" }
        Hueco(14)
        Mono(if (ed != null) "tocá «al texto» para ponerla donde está el cursor" else "cada semilla puede volverse una nota", 10.sp, mayus = true)
        LazyColumn(Modifier.weight(1f)) {
            items(est.semillas, key = { it.id }) { s ->
                Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Serif(s.texto, 16.sp, c.soft)
                    Hueco(4)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Mono(fecha(s.fecha), 10.5.sp, c.ghost, modifier = Modifier.weight(1f))
                        if (ed != null && ed.versos == null) Mono("al texto", 11.sp, c.red, mayus = true, modifier = Modifier.clickable {
                            ed.pendiente = (ed.pendiente ?: "") + s.texto
                            est.quitarSemilla(s.id); est.pantalla = Pantalla.EDITOR
                        }.padding(8.dp))
                        if (ed == null) Mono("nota nueva", 11.sp, c.red, mayus = true, modifier = Modifier.clickable { est.quitarSemilla(s.id); est.nuevoCon(s.texto) }.padding(8.dp))
                        Mono("borrar", 11.sp, c.muted, mayus = true, modifier = Modifier.clickable { est.quitarSemilla(s.id) }.padding(8.dp))
                    }
                }
                Linea()
            }
        }
    }
}

/** Lo que llegó con «compartir»: nota nueva o semillero. */
@Composable
fun DialogoCompartido(est: Estado) {
    val t = est.compartido ?: return
    Dialogo(
        "Llegó un texto",
        "«${t.take(140)}${if (t.length > 140) "…" else ""}»",
        listOf(
            opc("nota nueva", true) { est.compartido = null; est.ed?.let { e -> e.sucio = true; est.autoguardar(); est.cerrarEdicion() }; est.nuevoCon(t) },
            opc("al semillero", false) { est.compartido = null; est.sumarSemilla(t); est.aviso = "✓ guardado en el semillero" },
            opc("cancelar", false) { est.compartido = null },
        ),
    ) { est.compartido = null }
}

private fun opc(t: String, primario: Boolean, f: () -> Unit): Triple<String, Boolean, () -> Unit> = Triple(t, primario, f)
